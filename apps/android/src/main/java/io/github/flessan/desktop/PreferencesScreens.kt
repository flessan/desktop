package io.github.flessan.desktop

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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

        if (matches("appearance", "theme", "color", "density", "text", "motion", "contrast", "custom", "nord", "dracula", "solarized", "gruvbox", "celebration", "confetti")) {
            SectionTitle("Appearance")
            if (matches("theme", "system", "light", "dark", "nord", "dracula", "solarized", "gruvbox", "contrast", "custom", "color", "colour", "background", "surface", "text", "primary", "accent")) {
                Text("Theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Built-in themes apply immediately. Custom is last: build your own below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ThemeMode.entries.forEach { mode ->
                    ThemeOptionRow(
                        mode = mode,
                        selected = preferences.themeMode == mode,
                        custom = preferences.customTheme,
                        onSelect = { viewModel.updatePreferences { it.copy(themeMode = mode) } },
                    )
                }
                CustomThemeEditor(viewModel = viewModel, saved = preferences.customTheme)
            }
            if (matches("dynamic color")) SettingsRow(
                "Dynamic color",
                "Use Android wallpaper colors for surfaces while keeping your selected accent.",
            ) {
                Switch(checked = preferences.dynamicColor, onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(dynamicColor = newValue) } })
            }
            if (matches("accent", "color")) {
                SettingsRow("Accent color", "Curated solid colors. System, Light and Dark use it; named themes set their own.") {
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
            if (matches("celebration", "confetti", "animation")) SettingsRow("Celebration animations", "Confetti after a successful commit or push. Suppressed while Reduced motion is on.") {
                Switch(
                    checked = preferences.celebrationAnimations,
                    onCheckedChange = { newValue -> viewModel.updatePreferences { value -> value.copy(celebrationAnimations = newValue) } },
                    modifier = Modifier.testTag("celebration-switch"),
                )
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

        if (matches("integration", "custom app", "external", "package", "link", "uri", "intent", "open")) {
            SectionTitle("Integrations")
            CustomAppEditor(viewModel = viewModel, preferences = preferences)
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

/** The label a theme shows in the list. */
private fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "System"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
    ThemeMode.NORD -> "Nord"
    ThemeMode.DRACULA -> "Dracula"
    ThemeMode.SOLARIZED_DARK -> "Solarized Dark"
    ThemeMode.SOLARIZED_LIGHT -> "Solarized Light"
    ThemeMode.GRUVBOX_DARK -> "Gruvbox Dark"
    ThemeMode.HIGH_CONTRAST -> "High Contrast"
    ThemeMode.CUSTOM -> "Custom"
}

/** The palette a theme row previews: a named palette, the Material dark palette, or the light one. */
private fun ThemeMode.preview(custom: ThemeColors): ThemeColors = colors(custom) ?: when (this) {
    ThemeMode.DARK -> ThemeColors()
    else -> ThemeColors("#F7F9FB", "#FFFFFF", "#111518", "#356AE6", "#5B9BFF")
}

/** One theme in the list: a radio, its name, and four swatches of its palette. */
@Composable
private fun ThemeOptionRow(mode: ThemeMode, selected: Boolean, custom: ThemeColors, onSelect: () -> Unit) {
    val palette = mode.preview(custom)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("theme-mode-${mode.name.lowercase()}")
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(mode.label(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(palette.background, palette.surface, palette.text, palette.primary, palette.accent).forEach { hex ->
                Swatch(hex)
            }
        }
    }
}

@Composable
private fun Swatch(hex: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(16.dp)
            .background(hex.toComposeColor(), CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

/** The Custom theme builder: five colour fields, a live preview, and Save. Saving also selects Custom. */
@Composable
private fun CustomThemeEditor(viewModel: AppViewModel, saved: ThemeColors) {
    val defaults = ThemeColors()
    var background by remember(saved) { mutableStateOf(saved.background) }
    var surface by remember(saved) { mutableStateOf(saved.surface) }
    var text by remember(saved) { mutableStateOf(saved.text) }
    var primary by remember(saved) { mutableStateOf(saved.primary) }
    var accent by remember(saved) { mutableStateOf(saved.accent) }
    val draft = ThemeColors(background, surface, text, primary, accent)
    val valid = draft.isValid()

    Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Custom theme")
        Text(
            "Set five colours as #RRGGBB. Primary fills buttons and selected rows; accent marks links and focus.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ColorField("Background", background) { background = it }
        ColorField("Surface", surface) { surface = it }
        ColorField("Text", text) { text = it }
        ColorField("Primary", primary) { primary = it }
        ColorField("Accent", accent) { accent = it }

        if (valid) {
            val bg = draft.background.toComposeColor()
            val fg = draft.text.toComposeColor()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(bg)
                    .padding(12.dp)
                    .testTag("theme-custom-preview"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Preview", style = MaterialTheme.typography.titleMedium, color = fg)
                Surface(color = draft.surface.toComposeColor(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("3 files changed", color = fg)
                        Text("Open the diff", color = draft.accent.toComposeColor())
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(draft.primary.toComposeColor())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    val primaryColor = draft.primary.toComposeColor()
                    Text(
                        "Commit",
                        color = if (primaryColor.isDarkBackground()) Color.White else Color.Black,
                    )
                }
            }
        } else {
            Text(
                "The preview appears when all five colours are valid.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(
                "Save and use",
                {
                    viewModel.updatePreferences { it.copy(customTheme = draft, themeMode = ThemeMode.CUSTOM) }
                },
                enabled = valid,
                modifier = Modifier.weight(1f),
            )
            AppButton(
                "Reset colours",
                {
                    background = defaults.background
                    surface = defaults.surface
                    text = defaults.text
                    primary = defaults.primary
                    accent = defaults.accent
                },
                outlined = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ColorField(label: String, value: String, onValueChange: (String) -> Unit) {
    val valid = isHexColor(value)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = !valid,
        supportingText = { Text(if (valid) "Valid colour" else "Use #RRGGBB, for example #1E2A38") },
        leadingIcon = { Swatch(if (valid) value else "#9E9E9E") },
        modifier = Modifier.fillMaxWidth().testTag("theme-color-${label.lowercase()}"),
    )
}

/** Integrations: one Custom app, opened by a link, optionally pinned to a package. */
@Composable
private fun CustomAppEditor(viewModel: AppViewModel, preferences: AppPreferences) {
    val context = LocalContext.current
    var packageName by remember(preferences.customAppPackage) { mutableStateOf(preferences.customAppPackage) }
    var link by remember(preferences.customAppLink) { mutableStateOf(preferences.customAppLink) }
    var launchError by remember { mutableStateOf<String?>(null) }

    val packageProblem = CustomApp.packageError(packageName)
    val linkProblem = if (link.isBlank()) null else CustomApp.linkError(link)
    val canSave = packageProblem == null && linkProblem == null
    val canOpen = link.isNotBlank() && linkProblem == null && packageProblem == null

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Open links in an app you choose. Leave the package blank to let Android pick any app that handles the link.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                launchError = null
            },
            label = { Text("Link or URI scheme") },
            singleLine = true,
            isError = linkProblem != null,
            supportingText = { Text(linkProblem ?: "For example vscode://file or an intent: link.") },
            modifier = Modifier.fillMaxWidth().testTag("custom-app-link"),
        )
        OutlinedTextField(
            value = packageName,
            onValueChange = {
                packageName = it
                launchError = null
            },
            label = { Text("Package name (optional)") },
            singleLine = true,
            isError = packageProblem != null,
            supportingText = { Text(packageProblem ?: "For example com.example.editor.") },
            modifier = Modifier.fillMaxWidth().testTag("custom-app-package"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(
                "Save",
                { viewModel.updatePreferences { it.copy(customAppPackage = packageName, customAppLink = link) } },
                enabled = canSave,
                modifier = Modifier.weight(1f),
            )
            AppButton(
                "Open",
                { launchError = CustomApp.launch(context, link, packageName) },
                enabled = canOpen,
                outlined = true,
                modifier = Modifier.weight(1f),
            )
        }
        launchError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
