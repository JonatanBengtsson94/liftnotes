package com.jonatanbengtsson.liftnotes.ui.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.ui.SecondaryText
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** Says what logging in is needed for in the words of [text], above a button to do it. */
@Composable
internal fun LogInPrompt(text: String, onLogIn: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryText(text)
        Button(onClick = onLogIn, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.login_button))
        }
    }
}

@Preview(showBackground = true)
@Composable
fun LogInPromptPreview() {
    LiftnotesTheme {
        LogInPrompt(text = stringResource(R.string.friends_not_logged_in), onLogIn = {})
    }
}
