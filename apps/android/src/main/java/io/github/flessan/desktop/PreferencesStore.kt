package io.github.flessan.desktop

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

/** SharedPreferences is committed synchronously on the IO dispatcher: one atomic preference write. */
class PreferencesStore(context: Context) {
    private val preferences = context.getSharedPreferences("flessan.preferences.v2", Context.MODE_PRIVATE)

    fun load(): AppPreferences {
        val p = preferences
        return AppPreferences(
            themeMode = readEnum(p.getString("theme", ThemeMode.SYSTEM.name), ThemeMode::valueOf, ThemeMode.SYSTEM),
            dynamicColor = p.getBoolean("dynamicColor", true),
            accentColor = p.getString("accentColor", "BLUE") ?: "BLUE",
            compactDensity = p.getBoolean("compactDensity", false),
            textScale = p.getFloat("textScale", 1f),
            reducedMotion = p.getBoolean("reducedMotion", false),
            highContrast = p.getBoolean("highContrast", false),
            diffMode = readEnum(p.getString("diffMode", DiffMode.UNIFIED.name), DiffMode::valueOf, DiffMode.UNIFIED),
            contextLines = p.getInt("contextLines", 3),
            showLineNumbers = p.getBoolean("showLineNumbers", true),
            showWhitespace = p.getBoolean("showWhitespace", false),
            syntaxHighlighting = p.getBoolean("syntaxHighlighting", true),
            diffTextScale = p.getFloat("diffTextScale", 1f),
            cloneLocation = p.getString("cloneLocation", "") ?: "",
            defaultBranch = p.getString("defaultBranch", "main") ?: "main",
            pullStrategy = readEnum(p.getString("pullStrategy", PullStrategy.MERGE.name), PullStrategy::valueOf, PullStrategy.MERGE),
            autoFetchIntervalMinutes = p.getInt("autoFetchIntervalMinutes", 0),
            pruneStaleBranches = p.getBoolean("pruneStaleBranches", true),
            pushTags = p.getBoolean("pushTags", false),
            confirmDestructive = p.getBoolean("confirmDestructive", true),
            authorName = p.getString("authorName", "") ?: "",
            authorEmail = p.getString("authorEmail", "") ?: "",
            language = readEnum(p.getString("language", AppLanguage.ENGLISH.name), AppLanguage::valueOf, AppLanguage.ENGLISH),
            operationNotifications = p.getBoolean("operationNotifications", true),
            hapticFeedback = p.getBoolean("hapticFeedback", true),
            celebrationAnimations = p.getBoolean("celebrationAnimations", true),
            customTheme = loadCustomTheme(p),
            customAppPackage = p.getString("customAppPackage", "") ?: "",
            customAppLink = p.getString("customAppLink", "") ?: "",
        ).validated()
    }

    fun save(value: AppPreferences) {
        val v = value.validated()
        val changed = preferences.edit()
            .putString("theme", v.themeMode.name)
            .putBoolean("dynamicColor", v.dynamicColor)
            .putString("accentColor", v.accentColor)
            .putBoolean("compactDensity", v.compactDensity)
            .putFloat("textScale", v.textScale)
            .putBoolean("reducedMotion", v.reducedMotion)
            .putBoolean("highContrast", v.highContrast)
            .putString("diffMode", v.diffMode.name)
            .putInt("contextLines", v.contextLines)
            .putBoolean("showLineNumbers", v.showLineNumbers)
            .putBoolean("showWhitespace", v.showWhitespace)
            .putBoolean("syntaxHighlighting", v.syntaxHighlighting)
            .putFloat("diffTextScale", v.diffTextScale)
            .putString("cloneLocation", v.cloneLocation)
            .putString("defaultBranch", v.defaultBranch)
            .putString("pullStrategy", v.pullStrategy.name)
            .putInt("autoFetchIntervalMinutes", v.autoFetchIntervalMinutes)
            .putBoolean("pruneStaleBranches", v.pruneStaleBranches)
            .putBoolean("pushTags", v.pushTags)
            .putBoolean("confirmDestructive", v.confirmDestructive)
            .putString("authorName", v.authorName)
            .putString("authorEmail", v.authorEmail)
            .putString("language", v.language.name)
            .putBoolean("operationNotifications", v.operationNotifications)
            .putBoolean("hapticFeedback", v.hapticFeedback)
            .putBoolean("celebrationAnimations", v.celebrationAnimations)
            .putString("customBackground", v.customTheme.background)
            .putString("customSurface", v.customTheme.surface)
            .putString("customText", v.customTheme.text)
            .putString("customPrimary", v.customTheme.primary)
            .putString("customAccent", v.customTheme.accent)
            .putString("customAppPackage", v.customAppPackage)
            .putString("customAppLink", v.customAppLink)
            .putInt("version", AppPreferences.CURRENT_VERSION)
        if (!changed.commit()) error("Could not save preferences")
    }

    fun reset() {
        if (!preferences.edit().clear().commit()) error("Could not reset preferences")
    }

    /** Export deliberately has no account, token, credential, or secret field. */
    fun exportJson(): String {
        val v = load()
        return JSONObject()
            .put("version", AppPreferences.CURRENT_VERSION)
            .put("themeMode", v.themeMode.name)
            .put("dynamicColor", v.dynamicColor)
            .put("accentColor", v.accentColor)
            .put("compactDensity", v.compactDensity)
            .put("textScale", v.textScale)
            .put("reducedMotion", v.reducedMotion)
            .put("highContrast", v.highContrast)
            .put("diffMode", v.diffMode.name)
            .put("contextLines", v.contextLines)
            .put("showLineNumbers", v.showLineNumbers)
            .put("showWhitespace", v.showWhitespace)
            .put("syntaxHighlighting", v.syntaxHighlighting)
            .put("diffTextScale", v.diffTextScale)
            .put("cloneLocation", v.cloneLocation)
            .put("defaultBranch", v.defaultBranch)
            .put("pullStrategy", v.pullStrategy.name)
            .put("autoFetchIntervalMinutes", v.autoFetchIntervalMinutes)
            .put("pruneStaleBranches", v.pruneStaleBranches)
            .put("pushTags", v.pushTags)
            .put("confirmDestructive", v.confirmDestructive)
            .put("authorName", v.authorName)
            .put("authorEmail", v.authorEmail)
            .put("language", v.language.name)
            .put("operationNotifications", v.operationNotifications)
            .put("hapticFeedback", v.hapticFeedback)
            .put("celebrationAnimations", v.celebrationAnimations)
            .put("customTheme", themeToJson(v.customTheme))
            .put("customAppPackage", v.customAppPackage)
            .toString(2)
    }

    fun importJson(raw: String) {
        try {
            val objectValue = JSONObject(raw)
            if (objectValue.has("token") || objectValue.has("accessToken") || objectValue.has("accounts")) {
                throw IllegalArgumentException("Settings exports cannot contain accounts or tokens")
            }
            val current = load()
            fun string(key: String, fallback: String) = objectValue.optString(key, fallback)
            fun boolean(key: String, fallback: Boolean) = if (objectValue.has(key)) objectValue.getBoolean(key) else fallback
            fun int(key: String, fallback: Int) = if (objectValue.has(key)) objectValue.getInt(key) else fallback
            fun float(key: String, fallback: Float) = if (objectValue.has(key)) objectValue.getDouble(key).toFloat() else fallback
            val themeJson = objectValue.optJSONObject("customTheme")
            val customTheme = if (themeJson == null) {
                current.customTheme
            } else {
                val imported = ThemeColors(
                    background = themeJson.optString("background", current.customTheme.background),
                    surface = themeJson.optString("surface", current.customTheme.surface),
                    text = themeJson.optString("text", current.customTheme.text),
                    primary = themeJson.optString("primary", current.customTheme.primary),
                    accent = themeJson.optString("accent", current.customTheme.accent),
                )
                require(imported.isValid()) { "Custom theme colours must be #RRGGBB" }
                imported
            }
            save(current.copy(
                themeMode = readEnum(string("themeMode", current.themeMode.name), ThemeMode::valueOf, current.themeMode),
                dynamicColor = boolean("dynamicColor", current.dynamicColor),
                accentColor = string("accentColor", current.accentColor),
                compactDensity = boolean("compactDensity", current.compactDensity),
                textScale = float("textScale", current.textScale),
                reducedMotion = boolean("reducedMotion", current.reducedMotion),
                highContrast = boolean("highContrast", current.highContrast),
                diffMode = readEnum(string("diffMode", current.diffMode.name), DiffMode::valueOf, current.diffMode),
                contextLines = int("contextLines", current.contextLines),
                showLineNumbers = boolean("showLineNumbers", current.showLineNumbers),
                showWhitespace = boolean("showWhitespace", current.showWhitespace),
                syntaxHighlighting = boolean("syntaxHighlighting", current.syntaxHighlighting),
                diffTextScale = float("diffTextScale", current.diffTextScale),
                cloneLocation = string("cloneLocation", current.cloneLocation),
                defaultBranch = string("defaultBranch", current.defaultBranch),
                pullStrategy = readEnum(string("pullStrategy", current.pullStrategy.name), PullStrategy::valueOf, current.pullStrategy),
                autoFetchIntervalMinutes = int("autoFetchIntervalMinutes", current.autoFetchIntervalMinutes),
                pruneStaleBranches = boolean("pruneStaleBranches", current.pruneStaleBranches),
                pushTags = boolean("pushTags", current.pushTags),
                confirmDestructive = boolean("confirmDestructive", current.confirmDestructive),
                authorName = string("authorName", current.authorName),
                authorEmail = string("authorEmail", current.authorEmail),
                language = readEnum(string("language", current.language.name), AppLanguage::valueOf, current.language),
                operationNotifications = boolean("operationNotifications", current.operationNotifications),
                hapticFeedback = boolean("hapticFeedback", current.hapticFeedback),
                celebrationAnimations = boolean("celebrationAnimations", current.celebrationAnimations),
                customTheme = customTheme,
                customAppPackage = string("customAppPackage", current.customAppPackage),
                // customAppLink is never imported: exports omit it, so an imported file cannot set a link.
            ))
        } catch (error: JSONException) {
            throw IllegalArgumentException("Invalid preferences JSON", error)
        }
    }

    private fun loadCustomTheme(p: android.content.SharedPreferences): ThemeColors {
        val defaults = ThemeColors()
        return ThemeColors(
            background = p.getString("customBackground", defaults.background) ?: defaults.background,
            surface = p.getString("customSurface", defaults.surface) ?: defaults.surface,
            text = p.getString("customText", defaults.text) ?: defaults.text,
            primary = p.getString("customPrimary", defaults.primary) ?: defaults.primary,
            accent = p.getString("customAccent", defaults.accent) ?: defaults.accent,
        )
    }

    private fun themeToJson(colors: ThemeColors): JSONObject = JSONObject()
        .put("background", colors.background)
        .put("surface", colors.surface)
        .put("text", colors.text)
        .put("primary", colors.primary)
        .put("accent", colors.accent)

    private fun <T> readEnum(value: String?, parser: (String) -> T, fallback: T): T =
        try { value?.let(parser) ?: fallback } catch (_: IllegalArgumentException) { fallback }
}
