package com.jonatanbengtsson.liftnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** That something is being fetched, or [errorMessage] if that failed. */
@Composable
internal fun FetchStatus(@StringRes errorMessage: Int?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (errorMessage == null) {
            CircularProgressIndicator()
        } else {
            Text(
                text = stringResource(errorMessage),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(onClick = onRetry) { Text(stringResource(R.string.fetch_retry)) }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun FetchStatusPreview() {
    LiftnotesTheme {
        FetchStatus(errorMessage = null, onRetry = {})
    }
}

@Preview(showBackground = true)
@Composable
fun FetchStatusErrorPreview() {
    LiftnotesTheme {
        FetchStatus(errorMessage = R.string.friends_error_network, onRetry = {})
    }
}
