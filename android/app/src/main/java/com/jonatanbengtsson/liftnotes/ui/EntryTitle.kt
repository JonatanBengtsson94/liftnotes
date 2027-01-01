package com.jonatanbengtsson.liftnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jonatanbengtsson.liftnotes.R
import com.jonatanbengtsson.liftnotes.ui.theme.LiftnotesTheme

/** The title of a workout or measurement, followed by a lock if it [isPrivate]. */
@Composable
internal fun EntryTitle(text: String, isPrivate: Boolean, style: TextStyle) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text = text, style = style, modifier = Modifier.weight(1f, fill = false))
        if (isPrivate) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = stringResource(R.string.private_title),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun EntryTitlePreview() {
    LiftnotesTheme {
        EntryTitle(text = "Push Day", isPrivate = true, style = MaterialTheme.typography.titleMedium)
    }
}
