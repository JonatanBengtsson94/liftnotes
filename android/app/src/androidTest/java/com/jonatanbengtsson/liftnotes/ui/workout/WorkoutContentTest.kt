package com.jonatanbengtsson.liftnotes.ui.workout

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.Exercise
import com.jonatanbengtsson.liftnotes.data.SetEntry
import com.jonatanbengtsson.liftnotes.data.WorkoutExerciseEntry
import com.jonatanbengtsson.liftnotes.data.testId
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class WorkoutContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val benchPress = Exercise(testId(1), "Bench Press (Barbell)")
    private val squat = Exercise(testId(2), "Squat (Barbell)")

    private val selectedExercises = mutableListOf<Exercise>()
    private val setEvents = mutableListOf<String>()

    // Holds what's typed like the view model does, since a text field reverts to the value it's given.
    private fun setContent(uiState: WorkoutUiState) {
        composeRule.setContent {
            var state by remember { mutableStateOf(uiState) }
            fun updateSet(exerciseId: Uuid, setIndex: Int, transform: (SetEntry) -> SetEntry) {
                state = state.copy(
                    workoutExercises = state.workoutExercises.map { entry ->
                        if (entry.exercise.id != exerciseId) entry
                        else entry.copy(sets = entry.sets.mapIndexed { index, set -> if (index == setIndex) transform(set) else set })
                    }
                )
            }
            LiftnotesTheme {
                WorkoutContent(
                    uiState = state,
                    onNameChange = {
                        setEvents += "name $it"
                        state = state.copy(name = it)
                    },
                    onExerciseSelected = { selectedExercises += it },
                    onCreateExercise = { setEvents += "create $it" },
                    onRenameExercise = { id, name -> setEvents += "rename $id $name" },
                    onDeleteExercise = { setEvents += "delete $it" },
                    onMoveExercise = { id, by ->
                        setEvents += "move $id $by"
                        state = state.copy(workoutExercises = state.workoutExercises.withMoved(id, by))
                    },
                    onRemoveExercise = { setEvents += "remove exercise $it" },
                    onAddSet = { setEvents += "add $it" },
                    onRemoveSet = { id, index -> setEvents += "remove $id $index" },
                    onToggleSetCompleted = { id, index -> setEvents += "complete $id $index" },
                    onWeightChange = { id, index, kg ->
                        setEvents += "weight $id $index $kg"
                        updateSet(id, index) { it.copy(weightKg = kg) }
                    },
                    onRepsChange = { id, index, reps ->
                        setEvents += "reps $id $index $reps"
                        updateSet(id, index) { it.copy(reps = reps) }
                    },
                    onPrivateChange = {
                        setEvents += "private $it"
                        state = state.copy(isPrivate = it)
                    },
                    onSave = { setEvents += "save" },
                    onDiscard = { setEvents += "discard" },
                    onExerciseClick = { setEvents += "open $it" }
                )
            }
        }
    }

    private fun str(@StringRes id: Int, vararg formatArgs: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *formatArgs)

    private fun openExercisePicker() {
        composeRule.onNodeWithText(str(R.string.workout_add_exercise)).performClick()
    }

    @Test
    fun exercisesAreHiddenUntilAddExerciseIsClicked() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))

        composeRule.onNodeWithText("Bench Press (Barbell)").assertDoesNotExist()

        openExercisePicker()

        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertIsDisplayed()
        composeRule.onNodeWithText("Bench Press (Barbell)").assertIsDisplayed()
        composeRule.onNodeWithText("Squat (Barbell)").assertIsDisplayed()
    }

    @Test
    fun tappingAnExercisesNameOpensIt() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithText("Squat (Barbell)").performClick()

        assertEquals(listOf("open ${squat.id}"), setEvents)
    }

    @Test
    fun anUnnamedWorkoutShowsAPlaceholder() {
        setContent(WorkoutUiState())

        composeRule.onNodeWithText(str(R.string.workout_name_placeholder)).assertIsDisplayed()
    }

    @Test
    fun typingANameReportsIt() {
        setContent(WorkoutUiState(name = "Push"))

        composeRule.onNodeWithContentDescription(str(R.string.workout_name_description)).assert(hasText("Push"))
        composeRule.onNodeWithContentDescription(str(R.string.workout_name_description)).performTextInputSelection(TextRange(4))
        composeRule.onNodeWithContentDescription(str(R.string.workout_name_description)).performTextInput(" day")

        assertEquals(listOf("name Push day"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_name_placeholder)).assertDoesNotExist()
    }

    @Test
    fun aStartedWorkoutShowsHowLongItHasRun() {
        setContent(WorkoutUiState(startedAt = Instant.now().minusSeconds(3600 + 5 * 60)))

        composeRule.onNodeWithText("1:05:", substring = true).assertIsDisplayed()
    }

    @Test
    fun aWorkoutStillLoadingShowsProgressInsteadOfAddExercise() {
        setContent(WorkoutUiState(isLoadingWorkout = true))

        composeRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.workout_add_exercise)).assertDoesNotExist()
    }

    @Test
    fun choosingAnExerciseReportsItAndClosesThePicker() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()

        composeRule.onNodeWithText("Squat (Barbell)").performClick()

        assertEquals(listOf(squat), selectedExercises)
        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertDoesNotExist()
    }

    @Test
    fun backArrowClosesThePickerWithoutChoosing() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()

        composeRule.onNodeWithContentDescription(str(R.string.workout_picker_back)).performClick()

        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertDoesNotExist()
        composeRule.onNodeWithText(str(R.string.workout_add_exercise)).assertIsDisplayed()
        assertEquals(emptyList<Exercise>(), selectedExercises)
    }

    @Test
    fun systemBackClosesThePickerWithoutChoosing() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()

        Espresso.pressBack()

        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertDoesNotExist()
        composeRule.onNodeWithText(str(R.string.workout_add_exercise)).assertIsDisplayed()
        assertEquals(emptyList<Exercise>(), selectedExercises)
    }

    @Test
    fun addedExercisesAreShownInTheWorkout() {
        setContent(
            WorkoutUiState(
                workoutExercises = listOf(WorkoutExerciseEntry(squat), WorkoutExerciseEntry(benchPress)),
                exercises = listOf(benchPress, squat)
            )
        )

        composeRule.onNodeWithText("Squat (Barbell)").assertIsDisplayed()
        composeRule.onNodeWithText("Bench Press (Barbell)").assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.workout_add_exercise)).assertIsDisplayed()
    }

    @Test
    fun exercisesAlreadyInTheWorkoutCannotBePickedAgain() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat)), exercises = listOf(benchPress, squat)))
        openExercisePicker()

        val pickerSquat = composeRule.onNode(hasText("Squat (Barbell)") and hasClickAction())
        pickerSquat.assertIsNotEnabled()
        pickerSquat.assert(hasContentDescription(str(R.string.workout_exercise_added)))
        composeRule.onNode(hasText("Bench Press (Barbell)") and hasClickAction()).assertIsEnabled()

        pickerSquat.performClick()

        assertEquals(emptyList<Exercise>(), selectedExercises)
        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertIsDisplayed()
    }

    @Test
    fun searchingNarrowsTheListOfExercises() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()

        composeRule.onNode(hasSetTextAction()).performTextInput("squ")

        composeRule.onNodeWithText("Squat (Barbell)").assertIsDisplayed()
        composeRule.onNodeWithText("Bench Press (Barbell)").assertDoesNotExist()
    }

    @Test
    fun searchWithoutMatchesSaysSo() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()

        composeRule.onNode(hasSetTextAction()).performTextInput("curl")

        composeRule.onNodeWithText(str(R.string.workout_search_no_results, "curl")).assertIsDisplayed()
    }

    @Test
    fun clearingTheSearchShowsAllExercisesAgain() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()
        composeRule.onNode(hasSetTextAction()).performTextInput("squ")

        composeRule.onNodeWithContentDescription(str(R.string.workout_search_clear)).performClick()

        composeRule.onNodeWithText("Bench Press (Barbell)").assertIsDisplayed()
        composeRule.onNodeWithText("Squat (Barbell)").assertIsDisplayed()
    }

    @Test
    fun reopeningThePickerStartsWithAnEmptySearch() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()
        composeRule.onNode(hasSetTextAction()).performTextInput("squ")
        composeRule.onNodeWithContentDescription(str(R.string.workout_picker_back)).performClick()

        openExercisePicker()

        composeRule.onNodeWithText("Bench Press (Barbell)").assertIsDisplayed()
    }

    private val nameDialogField = hasSetTextAction() and hasAnyAncestor(isDialog())

    @Test
    fun creatingAnExerciseStartsFromTheSearchAndClosesThePicker() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()
        composeRule.onNode(hasSetTextAction()).performTextInput("Zercher")

        composeRule.onNodeWithText(str(R.string.workout_create_exercise)).performClick()
        composeRule.onNode(nameDialogField).performTextInput(" Squat ")
        composeRule.onNodeWithText(str(R.string.create_exercise_confirm)).performClick()

        assertEquals(listOf("create Zercher Squat"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertDoesNotExist()
    }

    @Test
    fun anExerciseCannotBeCreatedWithoutANameOrWithOneThatIsTaken() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()
        composeRule.onNodeWithText(str(R.string.workout_create_exercise)).performClick()

        composeRule.onNodeWithText(str(R.string.create_exercise_confirm)).assertIsNotEnabled()

        composeRule.onNode(nameDialogField).performTextInput("squat (barbell)")

        composeRule.onNodeWithText(str(R.string.exercise_name_taken)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.create_exercise_confirm)).assertIsNotEnabled()
    }

    private fun openMenu(exercise: Exercise) =
        composeRule.onNodeWithContentDescription(str(R.string.exercise_menu, exercise.name)).performClick()

    @Test
    fun onlyTheUsersOwnExercisesHaveAMenu() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat), ownExerciseIds = setOf(squat.id)))
        openExercisePicker()

        composeRule.onNodeWithContentDescription(str(R.string.exercise_menu, squat.name)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(str(R.string.exercise_menu, benchPress.name)).assertDoesNotExist()
    }

    @Test
    fun renamingAnExerciseShowsItsNameWhichTypingReplaces() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat), ownExerciseIds = setOf(squat.id)))
        openExercisePicker()
        openMenu(squat)

        composeRule.onNodeWithText(str(R.string.exercise_menu_rename)).performClick()
        composeRule.onNode(nameDialogField).assertTextContains(squat.name)
        composeRule.onNode(nameDialogField).performTextInput("Front Squat")
        composeRule.onNodeWithText(str(R.string.rename_exercise_confirm)).performClick()

        assertEquals(listOf("rename ${squat.id} Front Squat"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_choose_exercise)).assertIsDisplayed()
    }

    @Test
    fun deletingAnExerciseAsksFirst() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat), ownExerciseIds = setOf(squat.id)))
        openExercisePicker()
        openMenu(squat)

        composeRule.onNodeWithText(str(R.string.exercise_menu_delete)).performClick()

        composeRule.onNodeWithText(str(R.string.delete_exercise_title, squat.name)).assertIsDisplayed()
        assertEquals(emptyList<String>(), setEvents)

        composeRule.onNode(hasText(str(R.string.delete_exercise_confirm)) and hasAnyAncestor(isDialog())).performClick()

        assertEquals(listOf("delete ${squat.id}"), setEvents)
        composeRule.onNodeWithText(str(R.string.delete_exercise_title, squat.name)).assertDoesNotExist()
    }

    @Test
    fun exerciseCardsShowTheirSets() {
        setContent(
            WorkoutUiState(
                workoutExercises = listOf(
                    WorkoutExerciseEntry(squat, listOf(SetEntry("100", "5"), SetEntry("102,5", "3", id = 1)))
                )
            )
        )

        composeRule.onNodeWithText("100").assertIsDisplayed()
        composeRule.onNodeWithText("102,5").assertIsDisplayed()
        composeRule.onNodeWithText("3").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(str(R.string.workout_remove_set, 2)).assertIsDisplayed()
    }

    @Test
    fun typingInASetReportsTheExerciseSetAndValue() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithContentDescription(str(R.string.workout_set_weight_description, 1)).performTextInput("100")
        composeRule.onNodeWithContentDescription(str(R.string.workout_set_reps_description, 1)).performTextInput("5")

        assertEquals(listOf("weight ${squat.id} 0 100", "reps ${squat.id} 0 5"), setEvents)
    }

    @Test
    fun tappingASetFieldSelectsItsValueSoTypingReplacesIt() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry("100", "5"))))))

        val weight = composeRule.onNodeWithContentDescription(str(R.string.workout_set_weight_description, 1))
        weight.performClick()
        composeRule.waitForIdle()
        weight.performTextInput("80")

        assertEquals(listOf("weight ${squat.id} 0 80"), setEvents)
    }

    @Test
    fun addAndRemoveSetReportTheExerciseAndSet() {
        setContent(
            WorkoutUiState(
                workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(), SetEntry(id = 1))))
            )
        )

        composeRule.onNodeWithText(str(R.string.workout_add_set)).performClick()
        composeRule.onNodeWithContentDescription(str(R.string.workout_remove_set, 2)).performClick()

        assertEquals(listOf("add ${squat.id}", "remove ${squat.id} 1"), setEvents)
    }

    @Test
    fun tickingASetReportsTheExerciseAndSet() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5"))))))

        composeRule.onNodeWithContentDescription(str(R.string.workout_complete_set, 1))
            .assertIsOff()
            .performClick()

        assertEquals(listOf("complete ${squat.id} 0"), setEvents)
    }

    @Test
    fun completedSetsShowAsTicked() {
        setContent(
            WorkoutUiState(
                workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true))))
            )
        )

        composeRule.onNodeWithContentDescription(str(R.string.workout_complete_set, 1)).assertIsOn()
    }

    @Test
    fun setsWithoutRepsCannotBeTicked() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithContentDescription(str(R.string.workout_complete_set, 1)).assertIsNotEnabled()
    }

    private fun handleOf(exercise: Exercise) =
        composeRule.onNodeWithContentDescription(str(R.string.workout_reorder_exercise, exercise.name))

    private fun topOf(exercise: Exercise) = handleOf(exercise).getUnclippedBoundsInRoot().top

    private fun drag(exercise: Exercise, distance: Dp) = handleOf(exercise).performTouchInput {
        down(center)
        repeat(10) { moveBy(Offset(0f, distance.toPx() / 10)) }
        up()
    }

    @Test
    fun draggingAnExercisePastAnotherSwapsThem() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(benchPress), WorkoutExerciseEntry(squat))))
        val (first, second) = topOf(benchPress) to topOf(squat)

        drag(benchPress, 150.dp)

        assertEquals(listOf("move ${benchPress.id} 1"), setEvents)
        assertEquals(first, topOf(squat))
        assertEquals(second, topOf(benchPress))

        drag(benchPress, (-150).dp)

        assertEquals("move ${benchPress.id} -1", setEvents.last())
        assertEquals(first, topOf(benchPress))
    }

    @Test
    fun draggingAnExercisePastSeveralMovesItPastAllOfThem() {
        val exercises = List(4) { Exercise(testId(it + 1), "Exercise ${it + 1}") }
        setContent(WorkoutUiState(workoutExercises = exercises.map { WorkoutExerciseEntry(it) }))
        val third = topOf(exercises[2])

        drag(exercises[0], third - topOf(exercises[0]))

        assertEquals(third, topOf(exercises[0]))
        assertTrue(topOf(exercises[1]) < topOf(exercises[2]))
        assertTrue(topOf(exercises[3]) > third)
    }

    @Test
    fun draggingAnExerciseLessThanHalfwayPastAnotherPutsItBack() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(benchPress), WorkoutExerciseEntry(squat))))
        val first = topOf(benchPress)

        drag(benchPress, 50.dp)

        assertEquals(emptyList<String>(), setEvents)
        assertEquals(first, topOf(benchPress))
    }

    /** Drags the exercise to [y] in the list and holds it there until the list has stopped scrolling. */
    private fun dragAndHold(exercise: Exercise, y: TouchInjectionScope.() -> Float) {
        val handle = handleOf(exercise).getUnclippedBoundsInRoot()
        composeRule.onRoot().performTouchInput {
            val start = Offset((handle.left + 24.dp).toPx(), (handle.top + 24.dp).toPx())
            down(start)
            repeat(10) { moveBy(Offset(0f, (y() - start.y) / 10)) }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput { up() }
    }

    @Test
    fun holdingADraggedExerciseAtTheEdgeScrollsAllTheWay() {
        val exercises = List(12) { Exercise(testId(it + 1), "Exercise ${it + 1}") }
        val dragged = exercises.first()
        setContent(
            WorkoutUiState(
                workoutExercises = exercises.map { WorkoutExerciseEntry(it, List(if (it == dragged) 4 else 1) { id -> SetEntry(id = id) }) }
            )
        )
        val top = topOf(dragged)

        dragAndHold(dragged) { bottom - 1 }

        assertTrue(topOf(dragged) > topOf(exercises.last()))
        assertEquals(11, setEvents.sumOf { it.substringAfterLast(' ').toInt() })
        assertTrue("Moved back up: $setEvents", setEvents.none { it.substringAfterLast(' ').toInt() < 0 })
        setEvents.clear()

        dragAndHold(dragged) { 1f }

        assertEquals(top, topOf(dragged))
        assertEquals(-11, setEvents.sumOf { it.substringAfterLast(' ').toInt() })
        assertTrue("Moved back down: $setEvents", setEvents.none { it.substringAfterLast(' ').toInt() > 0 })
    }

    @Test
    fun theListScrollsSteadilyWhileADraggedExerciseIsHeldAtTheTop() {
        val exercises = List(12) { Exercise(testId(it + 1), "Exercise ${it + 1}") }
        setContent(WorkoutUiState(workoutExercises = exercises.map { WorkoutExerciseEntry(it) }))
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(str(R.string.workout_add_exercise)))
        val handle = handleOf(exercises.last()).getUnclippedBoundsInRoot()
        composeRule.mainClock.autoAdvance = false

        composeRule.onRoot().performTouchInput {
            val start = Offset((handle.left + 24.dp).toPx(), (handle.top + 24.dp).toPx())
            down(start)
            repeat(10) { moveBy(Offset(0f, (1f - start.y) / 10)) }
        }
        // Where the button below the exercises is in each frame, which is null once it's off the screen.
        val buttonTops = List(200) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onAllNodesWithText(str(R.string.workout_add_exercise)).fetchSemanticsNodes().firstOrNull()?.positionInRoot?.y
        }

        assertEquals("Still on the screen: $buttonTops $setEvents", null, buttonTops.last())
        val shown = buttonTops.map { it ?: Float.MAX_VALUE }
        assertEquals("The list jumped back: $buttonTops", shown.sorted(), shown)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun screenReadersCanMoveAnExerciseAPlaceAtATime() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(benchPress), WorkoutExerciseEntry(squat))))
        fun actionsOf(exercise: Exercise) =
            handleOf(exercise).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }
        assertEquals(listOf(str(R.string.reorder_move_down)), actionsOf(benchPress))
        assertEquals(listOf(str(R.string.reorder_move_up)), actionsOf(squat))

        handleOf(squat).performCustomAccessibilityActionWithLabel(str(R.string.reorder_move_up))

        assertEquals(listOf("move ${squat.id} -1"), setEvents)
        assertEquals(listOf(str(R.string.reorder_move_down)), actionsOf(squat))
    }

    @Test
    fun aSingleExerciseCannotBeDragged() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        handleOf(squat).assertDoesNotExist()
    }

    @Test
    fun removingAnExerciseWithoutCompletedSetsDoesNotAsk() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(weightKg = "60", reps = "5"))))))

        composeRule.onNodeWithContentDescription(str(R.string.workout_remove_exercise, squat.name)).performClick()

        assertEquals(listOf("remove exercise ${squat.id}"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_remove_exercise_title, squat.name)).assertDoesNotExist()
    }

    @Test
    fun removingAnExerciseWithACompletedSetAsksFirst() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true), SetEntry(reps = "5", id = 1))))))

        composeRule.onNodeWithContentDescription(str(R.string.workout_remove_exercise, squat.name)).performClick()

        composeRule.onNodeWithText(str(R.string.workout_remove_exercise_title, squat.name)).assertIsDisplayed()
        assertEquals(emptyList<String>(), setEvents)

        composeRule.onNodeWithText(str(R.string.workout_remove_exercise_confirm)).performClick()

        assertEquals(listOf("remove exercise ${squat.id}"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_remove_exercise_title, squat.name)).assertDoesNotExist()
    }

    @Test
    fun cancellingTheRemovalKeepsTheExercise() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true), SetEntry(reps = "5", id = 1))))))

        composeRule.onNodeWithContentDescription(str(R.string.workout_remove_exercise, squat.name)).performClick()
        composeRule.onNodeWithText(str(R.string.workout_remove_exercise_cancel)).performClick()

        assertEquals(emptyList<String>(), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_remove_exercise_title, squat.name)).assertDoesNotExist()
    }

    @Test
    fun theExercisesShowInThePicker() {
        setContent(WorkoutUiState(exercises = listOf(benchPress, squat)))
        openExercisePicker()

        composeRule.onNodeWithText(benchPress.name).assertIsDisplayed()
    }

    @Test
    fun theWorkoutCanBeMadePrivate() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithText(str(R.string.private_title)).performScrollTo().assertIsOff().performClick()

        composeRule.onNodeWithText(str(R.string.private_title)).assertIsOn()
        assertEquals(listOf("private true"), setEvents)
    }

    @Test
    fun anEmptyWorkoutHasNoSaveButton() {
        setContent(WorkoutUiState())

        composeRule.onNodeWithText(str(R.string.workout_save)).assertDoesNotExist()
    }

    @Test
    fun savingReportsIt() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()

        assertEquals(listOf("save"), setEvents)
    }

    @Test
    fun savingWithEverySetCompletedDoesNotAsk() {
        setContent(
            WorkoutUiState(
                name = "Leg day",
                workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true))))
            )
        )

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()

        assertEquals(listOf("save"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_save_incomplete_title)).assertDoesNotExist()
        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertDoesNotExist()
    }

    private fun saveUnnamedWorkout(vararg sets: SetEntry = arrayOf(SetEntry(reps = "5", completed = true))) {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat, sets.toList()))))
        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()
    }

    @Test
    fun savingWithoutANameAsksForOneAndSavesUnderIt() {
        saveUnnamedWorkout()

        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.save_unnamed_confirm)).assertIsNotEnabled()
        assertEquals(emptyList<String>(), setEvents)

        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(" Leg day ")
        composeRule.onNodeWithText(str(R.string.save_unnamed_confirm)).performClick()

        assertEquals(listOf("name Leg day", "save"), setEvents)
        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertDoesNotExist()
    }

    @Test
    fun aWorkoutCanBeSavedWithoutATemplate() {
        saveUnnamedWorkout()

        composeRule.onNodeWithText(str(R.string.save_unnamed_without_template)).performClick()

        assertEquals(listOf("save"), setEvents)
        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertDoesNotExist()
    }

    @Test
    fun cancellingTheNameKeepsEditing() {
        saveUnnamedWorkout()

        composeRule.onNodeWithText(str(R.string.name_cancel)).performClick()

        assertEquals(emptyList<String>(), setEvents)
        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertDoesNotExist()
    }

    private val legDayWithSquats = WorkoutUiState(
        name = "leg day",
        workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true)))),
        replaceableTemplates = listOf("Leg Day")
    )

    @Test
    fun replacingATemplateAsksFirst() {
        setContent(legDayWithSquats)

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()
        composeRule.onNodeWithText(str(R.string.replace_template_title, "Leg Day")).assertIsDisplayed()
        assertEquals(emptyList<String>(), setEvents)

        composeRule.onNodeWithText(str(R.string.replace_template_confirm)).performClick()

        assertEquals(listOf("save"), setEvents)
        composeRule.onNodeWithText(str(R.string.replace_template_title, "Leg Day")).assertDoesNotExist()
    }

    @Test
    fun cancellingTheReplacementKeepsEditing() {
        setContent(legDayWithSquats)

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()
        composeRule.onNodeWithText(str(R.string.replace_template_cancel)).performClick()

        assertEquals(emptyList<String>(), setEvents)
        composeRule.onNodeWithText(str(R.string.replace_template_title, "Leg Day")).assertDoesNotExist()
    }

    @Test
    fun namingTheWorkoutLikeATemplateWhenSavingAsksFirst() {
        setContent(legDayWithSquats.copy(name = ""))

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Leg day")
        composeRule.onNodeWithText(str(R.string.save_unnamed_confirm)).performClick()

        composeRule.onNodeWithText(str(R.string.replace_template_title, "Leg Day")).assertIsDisplayed()
        assertEquals(listOf("name Leg day"), setEvents)
    }

    @Test
    fun theNameIsAskedForAfterTheSetsNotCompleted() {
        saveUnnamedWorkout(SetEntry(reps = "5", completed = true), SetEntry(reps = "5", id = 1))

        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertDoesNotExist()
        composeRule.onNode(hasText(str(R.string.workout_save_incomplete_confirm)) and hasAnyAncestor(isDialog())).performClick()

        composeRule.onNodeWithText(str(R.string.save_unnamed_title)).assertIsDisplayed()
        assertEquals(emptyList<String>(), setEvents)
    }

    @Test
    fun savingWithSetsNotCompletedSaysHowManyAndSavesOnceConfirmed() {
        setContent(
            WorkoutUiState(
                name = "Leg day",
                workoutExercises = listOf(
                    WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true), SetEntry(reps = "5", id = 1))),
                    WorkoutExerciseEntry(benchPress, listOf(SetEntry()))
                )
            )
        )

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()

        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        composeRule.onNodeWithText(resources.getQuantityString(R.plurals.workout_save_incomplete_text, 2, 2)).assertIsDisplayed()
        assertEquals(emptyList<String>(), setEvents)

        composeRule.onNode(hasText(str(R.string.workout_save_incomplete_confirm)) and hasAnyAncestor(isDialog())).performClick()

        assertEquals(listOf("save"), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_save_incomplete_title)).assertDoesNotExist()
    }

    @Test
    fun cancellingTheSaveKeepsEditing() {
        setContent(
            WorkoutUiState(
                workoutExercises = listOf(WorkoutExerciseEntry(squat, listOf(SetEntry(reps = "5", completed = true), SetEntry(id = 1))))
            )
        )

        composeRule.onNodeWithText(str(R.string.workout_save)).performClick()
        composeRule.onNodeWithText(str(R.string.workout_save_incomplete_cancel)).performClick()

        assertEquals(emptyList<String>(), setEvents)
        composeRule.onNodeWithText(str(R.string.workout_save_incomplete_title)).assertDoesNotExist()
    }

    @Test
    fun aWorkoutBeingSavedCannotBeSavedAgainOrDiscarded() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat)), isSaving = true))

        composeRule.onNodeWithText(str(R.string.workout_save)).assertDoesNotExist()
        composeRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.discard_workout)).assertIsNotEnabled()
    }

    @Test
    fun anEmptyWorkoutHasNoDiscardButton() {
        setContent(WorkoutUiState())

        composeRule.onNodeWithText(str(R.string.discard_workout)).assertDoesNotExist()
    }

    @Test
    fun discardingAsksFirstAndReportsItOnceConfirmed() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithText(str(R.string.discard_workout)).performClick()
        composeRule.onNodeWithText(str(R.string.discard_workout_title)).assertIsDisplayed()
        assertEquals(emptyList<String>(), setEvents)

        composeRule.onNode(hasText(str(R.string.discard_workout_confirm)) and hasAnyAncestor(isDialog())).performClick()

        assertEquals(listOf("discard"), setEvents)
        composeRule.onNodeWithText(str(R.string.discard_workout_title)).assertDoesNotExist()
    }

    @Test
    fun cancellingTheDiscardKeepsTheWorkout() {
        setContent(WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat))))

        composeRule.onNodeWithText(str(R.string.discard_workout)).performClick()
        composeRule.onNodeWithText(str(R.string.discard_workout_cancel)).performClick()

        assertEquals(emptyList<String>(), setEvents)
        composeRule.onNodeWithText(str(R.string.discard_workout_title)).assertDoesNotExist()
    }

    @Test
    fun aFailedSaveShowsWhy() {
        setContent(
            WorkoutUiState(workoutExercises = listOf(WorkoutExerciseEntry(squat)), saveErrorMessage = R.string.workout_save_error_no_sets)
        )

        composeRule.onNodeWithText(str(R.string.workout_save_error_no_sets)).assertIsDisplayed()
    }
}
