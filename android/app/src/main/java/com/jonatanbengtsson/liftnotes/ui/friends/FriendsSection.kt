package com.jonatanbengtsson.liftnotes.ui.friends

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.data.Friend
import com.jonatanbengtsson.liftnotes.data.Friends
import com.jonatanbengtsson.liftnotes.ui.FetchStatus
import com.jonatanbengtsson.liftnotes.ui.SecondaryText
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** The user's friends and friend requests, fetched each time this is shown. */
@Composable
fun FriendsSection(
    onLogIn: () -> Unit,
    onFriendClick: (Friend) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FriendsViewModel = viewModel(factory = FriendsViewModel.Factory)
) {
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    FriendsContent(
        uiState = viewModel.uiState,
        onLogIn = onLogIn,
        onRetry = viewModel::refresh,
        onAddFriend = viewModel::openAddFriend,
        onAcceptRequest = viewModel::acceptRequest,
        onRemoveRequest = viewModel::removeRequest,
        onFriendClick = onFriendClick,
        modifier = modifier
    )

    viewModel.uiState.addFriend?.let {
        AddFriendDialog(uiState = it, onSend = viewModel::sendRequest, onDismiss = viewModel::closeAddFriend)
    }
}

@Composable
fun FriendsContent(
    uiState: FriendsUiState,
    onLogIn: () -> Unit,
    onRetry: () -> Unit,
    onAddFriend: () -> Unit,
    onAcceptRequest: (Friend) -> Unit,
    onRemoveRequest: (Friend) -> Unit,
    onFriendClick: (Friend) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!uiState.isLoggedIn) {
            LogInPrompt(stringResource(R.string.friends_not_logged_in), onLogIn)
            return@Column
        }
        if (uiState.errorMessage != null || (uiState.friends == null && uiState.isUpdating)) {
            FetchStatus(uiState.errorMessage, onRetry)
        }
        if (uiState.friends != null) {
            FriendLists(uiState.friends, canChange = !uiState.isUpdating, onAcceptRequest, onRemoveRequest, onFriendClick)
        }
        Button(onClick = onAddFriend, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.friends_add))
        }
    }
}

/** The incoming requests, which wait for an answer, above the friends and the sent requests. */
@Composable
private fun FriendLists(
    friends: Friends,
    canChange: Boolean,
    onAcceptRequest: (Friend) -> Unit,
    onRemoveRequest: (Friend) -> Unit,
    onFriendClick: (Friend) -> Unit
) {
    if (friends == Friends()) SecondaryText(stringResource(R.string.friends_empty))

    friends.incomingRequests.forEach { friend ->
        key(friend.userId) {
            FriendRow(friend, status = stringResource(R.string.friends_incoming_request)) {
                TextButton(onClick = { onRemoveRequest(friend) }, enabled = canChange) {
                    Text(stringResource(R.string.friends_decline))
                }
                TextButton(onClick = { onAcceptRequest(friend) }, enabled = canChange) {
                    Text(stringResource(R.string.friends_accept))
                }
            }
        }
    }
    friends.friends.forEach { friend ->
        key(friend.userId) { FriendRow(friend, status = friend.username, onClick = { onFriendClick(friend) }) }
    }
    friends.sentRequests.forEach { friend ->
        key(friend.userId) {
            FriendRow(friend, status = stringResource(R.string.friends_sent_request)) {
                TextButton(onClick = { onRemoveRequest(friend) }, enabled = canChange) {
                    Text(stringResource(R.string.friends_cancel_request))
                }
            }
        }
    }
}

/** The friend's name above [status], with [actions] at the end. Without [onClick] only the actions can be tapped. */
@Composable
private fun FriendRow(friend: Friend, status: String, onClick: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = friend.fullName, style = MaterialTheme.typography.bodyLarge)
            SecondaryText(status)
        }
        actions()
    }
}

@Preview(showBackground = true)
@Composable
fun FriendsContentPreview() {
    LiftnotesTheme {
        FriendsContent(
            uiState = FriendsUiState(
                isLoggedIn = true,
                friends = Friends(
                    friends = listOf(Friend(2, "bob", "Bob", "Brown")),
                    incomingRequests = listOf(Friend(3, "carol", "Carol", "Clark")),
                    sentRequests = listOf(Friend(4, "dave", "Dave", "Davis"))
                )
            ),
            onLogIn = {},
            onRetry = {},
            onAddFriend = {},
            onAcceptRequest = {},
            onRemoveRequest = {},
            onFriendClick = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
fun FriendsContentEmptyPreview() {
    LiftnotesTheme {
        FriendsContent(
            uiState = FriendsUiState(isLoggedIn = true, friends = Friends()),
            onLogIn = {},
            onRetry = {},
            onAddFriend = {},
            onAcceptRequest = {},
            onRemoveRequest = {},
            onFriendClick = {}
        )
    }
}
