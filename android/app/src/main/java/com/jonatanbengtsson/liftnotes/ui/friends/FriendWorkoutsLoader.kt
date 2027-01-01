package com.jonatanbengtsson.liftnotes.ui.friends

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.ui.FetchStatus
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/**
 * Shows [content] once the workouts of the friend [friendId] are in memory, and how fetching them goes
 * until then. Without a [friendId] the content is about the user's own workouts, and shown right away.
 */
@Composable
fun FriendWorkoutsLoader(friendId: Int?, onBack: () -> Unit, content: @Composable () -> Unit) {
    if (friendId == null) {
        content()
        return
    }
    val viewModel: FriendWorkoutsViewModel = viewModel(factory = FriendWorkoutsViewModel.factory(friendId))
    if (viewModel.uiState.isLoaded) {
        content()
    } else {
        FriendWorkoutsLoading(errorMessage = viewModel.uiState.errorMessage, onRetry = viewModel::load, onBack = onBack)
    }
}

@Composable
private fun FriendWorkoutsLoading(errorMessage: Int?, onRetry: () -> Unit, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        IconButton(onClick = onBack, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.friend_back)
            )
        }
        FetchStatus(errorMessage, onRetry, Modifier.padding(horizontal = 24.dp))
    }
}

@Preview(showBackground = true)
@Composable
fun FriendWorkoutsLoadingPreview() {
    LiftnotesTheme {
        FriendWorkoutsLoading(errorMessage = null, onRetry = {}, onBack = {})
    }
}

@Preview(showBackground = true)
@Composable
fun FriendWorkoutsLoadingErrorPreview() {
    LiftnotesTheme {
        FriendWorkoutsLoading(errorMessage = R.string.friends_error_network, onRetry = {}, onBack = {})
    }
}
