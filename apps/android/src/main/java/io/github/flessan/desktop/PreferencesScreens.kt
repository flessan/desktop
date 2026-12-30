package io.github.flessan.desktop

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
fun PreferencesScreen(
    viewModel: AppViewModel,
    state: UiState,
    onRequestNotifications: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = state.preferences
    var query by rememberSaveable { mutableStateOf("") }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            context.contentResolver.openInputStream(it)?.bufferedReader()?.use { reader ->
                viewModel.importPreferences(reader.readText())
            }
        }
    }

    fun matches(vararg values: String): Boolean {
        val search = query.trim()
        return search.isEmpty() || values.any { value -> value.contains(search, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenHeader("Preferences")
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search preferences") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        MessageCard(state.message, state.error, viewModel::clearMessage)

        if (matches("appearance", "theme", "color", "density", "text", "motion", "contrast")) {
            SectionTitle("Appearance")
            if (matches("theme", "system", "light", "dark")) {
                SettingsRow("Theme", "Choose System, Light, or Dark. The selection applies immediately.") {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val label = when (mode) {
                                ThemeMode.SYSTEM -> "System"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.DARK -> "Dark"
                            }
                            FilterChip(
                                selected = preferences.themeMode == mode,
                                onClick = { viewModel.updatePreferences { it.copy(themeMode = mode) } },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("theme-mode-${mode.name.lowercase()}"),
                            )
                        }
                    }
                }
            }
            if (matches("dynamic color")) SettingsRow(
                "Dynamic color",
                "Use Android wallpaper colors for surfaces while keeping your selected accent.",
            ) {
                Switch(checked = preferences.dynamicColor, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(dynamicColor = newValue) } })
            }
            if (matches("accent", "color")) {
                SettingsRow("Accent color", "Curated solid colors") {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        AppPreferences.ACCENT_COLORS.forEach { color ->
                            FilterChip(
                                selected = preferences.accentColor == color,
                                onClick = { viewModel.updatePreferences { it.copy(accentColor = color) } },
                                label = { Text(color.lowercase()) },
                                modifier = Modifier.heightIn(min = 48.dp).padding(end = 4.dp),
                            )
                        }
                    }
                }
            }
            if (matches("density")) SettingsRow("Compact density", "Tighter surfaces") {
                Switch(checked = preferences.compactDensity, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(compactDensity = newValue) } })
            }
            if (matches("text scale", "font")) {
                Column {
                    Text("Interface text scale: ${"%.2f".format(preferences.textScale)}×")
                    Slider(
                        value = preferences.textScale,
                        onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(textScale = newValue) } },
                        valueRange = 0.85f..1.30f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (matches("reduced motion")) SettingsRow("Reduced motion", "Minimize transitions") {
                Switch(checked = preferences.reducedMotion, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(reducedMotion = newValue) } })
            }
            if (matches("high contrast")) SettingsRow("High contrast", "Stronger text and accent contrast") {
                Switch(checked = preferences.highContrast, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(highContrast = newValue) } })
            }
        }

        if (matches("diff", "unified", "side", "context", "line numbers", "whitespace", "syntax")) {
            SectionTitle("Diff and source review")
            if (matches("diff mode", "unified", "side")) SettingsRow("Diff layout", "Presentation only; Git data is unchanged") {
                Row {
                    DiffMode.entries.forEach { mode ->
                        TextAction(mode.name.lowercase().replaceFirstChar { it.uppercase() }, {
                            viewModel.updatePreferences { it.copy(diffMode = mode) }
                        })
                    }
                }
            }
            if (matches("context")) {
                Column {
                    Text("Context lines: ${preferences.contextLines}")
                    Slider(
                        value = preferences.contextLines.toFloat(),
                        onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(contextLines = newValue.toInt()) } },
                        valueRange = 0f..20f,
                        steps = 19,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (matches("line numbers")) SettingsRow("Line numbers") {
                Switch(checked = preferences.showLineNumbers, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(showLineNumbers = newValue) } })
            }
            if (matches("whitespace")) SettingsRow("Whitespace visibility") {
                Switch(checked = preferences.showWhitespace, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(showWhitespace = newValue) } })
            }
            if (matches("syntax")) SettingsRow("Syntax highlighting") {
                Switch(checked = preferences.syntaxHighlighting, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(syntaxHighlighting = newValue) } })
            }
            if (matches("diff text", "text size")) {
                Column {
                    Text("Diff text size: ${"%.2f".format(preferences.diffTextScale)}×")
                    Slider(
                        value = preferences.diffTextScale,
                        onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(diffTextScale = newValue) } },
                        valueRange = 0.75f..1.50f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (matches("git", "clone", "branch", "pull", "fetch", "push", "author", "confirm")) {
            SectionTitle("Git behavior")
            if (matches("clone location")) {
                OutlinedTextField(
                    value = preferences.cloneLocation,
                    onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(cloneLocation = newValue) } },
                    label = { Text("Default clone location (blank = app-private)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (matches("default branch")) {
                OutlinedTextField(
                    value = preferences.defaultBranch,
                    onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(defaultBranch = newValue) } },
                    label = { Text("Default branch") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
            }
            if (matches("pull strategy")) SettingsRow("Pull strategy") {
                Row {
                    PullStrategy.entries.forEach { strategy ->
                        TextAction(strategy.name.lowercase(), { viewModel.updatePreferences { it.copy(pullStrategy = strategy) } })
                    }
                }
            }
            if (matches("automatic fetch", "fetch interval")) {
                Column {
                    Text("Automatic fetch interval: ${if (preferences.autoFetchIntervalMinutes == 0) "off" else "${preferences.autoFetchIntervalMinutes} min"}")
                    Slider(
                        value = preferences.autoFetchIntervalMinutes.toFloat(),
                        onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(autoFetchIntervalMinutes = newValue.toInt()) } },
                        valueRange = 0f..60f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (matches("prune")) SettingsRow("Prune stale remote branches") {
                Switch(checked = preferences.pruneStaleBranches, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(pruneStaleBranches = newValue) } })
            }
            if (matches("push tags")) SettingsRow("Push tags with push") {
                Switch(checked = preferences.pushTags, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(pushTags = newValue) } })
            }
            if (matches("confirmation", "destructive")) SettingsRow("Confirm destructive operations") {
                Switch(checked = preferences.confirmDestructive, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(confirmDestructive = newValue) } })
            }
            if (matches("author name")) {
                OutlinedTextField(
                    value = preferences.authorName,
                    onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(authorName = newValue) } },
                    label = { Text("Author name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (matches("author email")) {
                OutlinedTextField(
                    value = preferences.authorEmail,
                    onValueChange = { newValue -> viewModel.updatePreferences { value -> value.copy(authorEmail = newValue) } },
                    label = { Text("Author email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
            }
        }

        if (matches("notification", "haptic", "language", "english", "indonesian")) {
            SectionTitle("Notifications, interaction & language")
            if (matches("notification")) SettingsRow("Operation completion notifications") {
                Switch(
                    checked = preferences.operationNotifications,
                    onCheckedChange = { enabled ->
                        if (enabled) onRequestNotifications()
                        viewModel.updatePreferences { value -> value.copy(operationNotifications = enabled) }
                    },
                )
            }
            if (matches("haptic")) SettingsRow("Haptic feedback") {
                Switch(checked = preferences.hapticFeedback, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(hapticFeedback = newValue) } })
            }
            if (matches("language")) SettingsRow("Language", "English and Indonesian") {
                Row {
                    AppLanguage.entries.forEach { language ->
                        TextAction(if (language == AppLanguage.ENGLISH) "English" else "Indonesia", {
                            viewModel.updatePreferences { it.copy(language = language) }
                        })
                    }
                }
            }
        }

        SectionTitle("Data and reset")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Export non-sensitive settings", viewModel::exportPreferences, modifier = Modifier.weight(1f), outlined = true)
            AppButton("Import settings", { importLauncher.launch(arrayOf("application/json", "text/plain")) }, modifier = Modifier.weight(1f), outlined = true)
        }
        AppButton("Reset to defaults", { confirmReset = true }, outlined = true, modifier = Modifier.padding(vertical = 8.dp))
        Text("Exports never contain accounts, access tokens, or other secrets.", style = MaterialTheme.typography.bodySmall)
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset preferences?") },
            text = { Text("This restores defaults. Repositories and encrypted accounts are not deleted.") },
            confirmButton = { TextAction("Reset", { viewModel.resetPreferences(); confirmReset = false }) },
            dismissButton = { TextAction("Cancel", { confirmReset = false }) },
        )
    }
}
