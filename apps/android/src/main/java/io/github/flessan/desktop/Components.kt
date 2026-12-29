package io.github.flessan.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
) {
    val mod = modifier.fillMaxWidth().heightIn(min = 48.dp)
    val click = hapticClick(onClick)
    if (outlined) {
        OutlinedButton(onClick = click, enabled = enabled, modifier = mod) { Text(text) }
    } else {
        Button(onClick = click, enabled = enabled, modifier = mod) { Text(text) }
    }
}

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val click = hapticClick(onClick)
    TextButton(onClick = click, modifier = modifier.heightIn(min = 48.dp)) { Text(text) }
}

@Composable
private fun hapticClick(onClick: () -> Unit): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val preferences = LocalAppPreferences.current
    return {
        if (preferences.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onClick()
    }
}

@Composable
fun LoadingRow(modifier: Modifier = Modifier) {
    Row(modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(modifier = Modifier.heightIn(min = 24.dp))
        Text("Working…", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun MessageCard(message: String?, error: String?, onDismiss: () -> Unit) {
    if (message == null && error == null) return
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        message?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
        TextAction("Dismiss", onDismiss)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(vertical = 8.dp))
}

@Composable
fun ColumnScope.SettingsRow(
    title: String,
    subtitle: String? = null,
    control: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        control()
    }
}
