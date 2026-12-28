package com.jonatanbengtsson.liftnotes.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.jonatanbengtsson.liftnotes.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.abs

private val HANDLE_SIZE = 48.dp

/** How close to the top or bottom of the list a handle is dragged before the list scrolls. */
private val SCROLL_ZONE = 48.dp

/** How far the list scrolls in a second with the handle dragged all the way to its top or bottom. */
private val MAX_SCROLL_SPEED = 900.dp

private const val SETTLE_MILLIS = 200

/**
 * Lets the items with [keys] in the list of [listState] be dragged to change places. They follow each other
 * in the list, each in a [ReorderableItem] with a [DragHandle]. [onMove] is called with an item's index in
 * [keys] and how many places to move it down, or up if it's negative.
 */
@Composable
internal fun rememberReorderState(
    listState: LazyListState,
    keys: List<Any>,
    onMove: (index: Int, by: Int) -> Unit
): ReorderState {
    val currentKeys by rememberUpdatedState(keys)
    val currentOnMove by rememberUpdatedState(onMove)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val state = remember(listState, scope, density, haptics) {
        ReorderState(listState, scope, density, haptics, { currentKeys }, { index, by -> currentOnMove(index, by) })
    }
    SideEffect { state.keepScrollPosition(keys) }
    LaunchedEffect(state) { state.moveAndScroll() }
    return state
}

/** Which item of a list is being dragged, and where to. Made by [rememberReorderState]. */
@Stable
internal class ReorderState(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    density: Density,
    private val haptics: HapticFeedback,
    private val keys: () -> List<Any>,
    private val onMove: (index: Int, by: Int) -> Unit
) {
    private val handleSize = with(density) { HANDLE_SIZE.toPx() }
    private val scrollZone = with(density) { SCROLL_ZONE.toPx() }
    private val maxScrollSpeed = with(density) { MAX_SCROLL_SPEED.toPx() }

    /** The key of the item that's dragged, until it has settled in its place, or null if there's none. */
    var draggedKey by mutableStateOf<Any?>(null)
        private set

    /** False once the dragged item has been let go of. */
    private var isHeld by mutableStateOf(false)

    /** Where the top of the dragged item is shown, in the same coordinates as [LazyListItemInfo.offset]. */
    private var draggedTop by mutableFloatStateOf(0f)

    /** What [draggedTop] was when the drag started. */
    private var startTop by mutableFloatStateOf(0f)

    /** The index the dragged item was last moved from, which it still has until the list has been laid out again. */
    private var movedFrom by mutableStateOf<Int?>(null)

    private var composedKeys = keys()

    private var settling: Job? = null

    private val draggedItem: LazyListItemInfo?
        get() = draggedKey?.let(::itemWith)

    /** How far below its place in the list the dragged item is shown. */
    val dragOffset: Float
        get() = draggedItem?.let { draggedTop - it.offset } ?: 0f

    /**
     * The dragged item's index in the list and how many places to move it to get to the one closest to where
     * it's shown, or null if that's its own.
     */
    private val dueMove: Pair<Int, Int>?
        get() {
            val item = draggedItem ?: return null
            if (item.index == movedFrom) return null
            val direction = if (dragOffset > 0) 1 else -1
            var remaining = abs(dragOffset)
            var by = 0
            while (canMove(item.key, by + direction)) {
                val next = listState.layoutInfo.visibleItemsInfo.find { it.index == item.index + by + direction } ?: break
                val distance = next.size + listState.layoutInfo.mainAxisItemSpacing
                if (remaining <= distance / 2f) break
                remaining -= distance
                by += direction
            }
            return if (by == 0) null else item.index to by
        }

    /** How many pixels to scroll in a second, which is negative for scrolling up. */
    private val scrollSpeed: Float
        get() {
            if (!isHeld) return 0f
            val above = draggedTop - listState.layoutInfo.viewportStartOffset
            val below = listState.layoutInfo.viewportEndOffset - (draggedTop + handleSize)
            return when {
                draggedTop < startTop && above < scrollZone && listState.canScrollBackward ->
                    -maxScrollSpeed * (1 - above / scrollZone).coerceAtMost(1f)
                draggedTop > startTop && below < scrollZone && listState.canScrollForward ->
                    maxScrollSpeed * (1 - below / scrollZone).coerceAtMost(1f)
                else -> 0f
            }
        }

    private fun itemWith(key: Any): LazyListItemInfo? = listState.layoutInfo.visibleItemsInfo.find { it.key == key }

    fun canMove(key: Any, by: Int): Boolean {
        val index = keys().indexOf(key)
        return index != -1 && index + by in keys().indices
    }

    fun move(key: Any, by: Int) {
        if (!canMove(key, by)) return
        onMove(keys().indexOf(key), by)
    }

    /**
     * Keeps the list from scrolling along with its first visible item when the items have changed places. It
     * has to be called after [newKeys] are composed and before they're laid out, as scrolling with the old
     * order in between would undo it.
     */
    fun keepScrollPosition(newKeys: List<Any>) {
        if (newKeys != composedKeys && newKeys.toSet() == composedKeys.toSet()) {
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
        composedKeys = newKeys
    }

    fun start(key: Any) {
        val item = itemWith(key) ?: return
        settling?.cancel()
        draggedTop = item.offset.toFloat()
        startTop = draggedTop
        movedFrom = null
        draggedKey = key
        isHeld = true
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    fun drag(distance: Float) {
        draggedTop += distance
    }

    /** Lets go of the item with [key], which slides to its place. Ignored if it isn't the one being dragged. */
    fun stop(key: Any) {
        if (draggedKey != key) return
        isHeld = false
        settling?.cancel()
        settling = scope.launch {
            val from = draggedTop
            animate(0f, 1f, animationSpec = tween(SETTLE_MILLIS)) { progress, _ ->
                draggedItem?.let { draggedTop = lerp(from, it.offset.toFloat(), progress) }
            }
            draggedKey = null
        }
    }

    /** Moves the dragged item as it passes others, and scrolls the list while it's held at the top or bottom. */
    suspend fun moveAndScroll() = coroutineScope {
        launch {
            snapshotFlow { dueMove }.filterNotNull().collect { (index, by) ->
                movedFrom = index
                draggedKey?.let { move(it, by) }
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
        launch {
            snapshotFlow { scrollSpeed != 0f }.collectLatest { shouldScroll -> if (shouldScroll) scroll() }
        }
    }

    private suspend fun scroll() {
        var lastFrame = withFrameNanos { it }
        while (true) {
            withFrameNanos { frame ->
                listState.dispatchRawDelta(scrollSpeed * (frame - lastFrame) / 1_000_000_000f)
                lastFrame = frame
            }
        }
    }
}

/** The [content] of the item with [key], shown where it's dragged to. The others slide out of its way. */
@Composable
internal fun LazyItemScope.ReorderableItem(state: ReorderState, key: Any, content: @Composable () -> Unit) {
    val modifier = when (state.draggedKey) {
        null -> Modifier
        key -> Modifier.zIndex(1f).graphicsLayer { translationY = state.dragOffset }
        else -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
    }
    Box(modifier) { content() }
}

/**
 * Drags the item with [key], and has actions for screen readers to move it a place at a time. It has to be at
 * the top of the item. [description] says what it moves.
 */
@Composable
internal fun DragHandle(state: ReorderState, key: Any, description: String, modifier: Modifier = Modifier) {
    val moveUp = stringResource(R.string.reorder_move_up)
    val moveDown = stringResource(R.string.reorder_move_down)

    Box(
        modifier = modifier
            .size(HANDLE_SIZE)
            .pointerInput(state, key) {
                try {
                    detectVerticalDragGestures(
                        onDragStart = { state.start(key) },
                        onDragEnd = { state.stop(key) },
                        onDragCancel = { state.stop(key) }
                    ) { change, distance ->
                        change.consume()
                        state.drag(distance)
                    }
                } finally {
                    // Neither callback is called if the item leaves the screen while it's dragged.
                    state.stop(key)
                }
            }
            .semantics {
                contentDescription = description
                customActions = listOf(moveUp to -1, moveDown to 1)
                    .filter { (_, by) -> state.canMove(key, by) }
                    .map { (label, by) ->
                        CustomAccessibilityAction(label) {
                            state.move(key, by)
                            true
                        }
                    }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(R.drawable.ic_drag_handle), contentDescription = null)
    }
}
