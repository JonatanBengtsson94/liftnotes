package com.jonatanbengtsson.liftnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** Chooses whether the workout or measurement being logged or edited is hidden from the user's friends. */
@Composable
internal fun PrivateSwitch(isPrivate: Boolean, onPrivateChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = isPrivate, role = Role.Switch, onValueChange = onPrivateChange)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.private_title), style = MaterialTheme.typography.bodyLarge)
            SecondaryText(stringResource(R.string.private_explanation))
        }
        Switch(checked = isPrivate, onCheckedChange = null)
    }
}

@Preview(showBackground = true)
@Composable
fun PrivateSwitchPreview() {
    LiftnotesTheme {
        PrivateSwitch(isPrivate = true, onPrivateChange = {})
    }
}
