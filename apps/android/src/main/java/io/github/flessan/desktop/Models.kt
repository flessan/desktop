package io.github.flessan.desktop

/** A persisted, non-sensitive repository descriptor. */
data class RepositoryItem(
    val id: String,
    val path: String,
    val name: String,
    val branch: String? = null,
    val remoteUrl: String? = null,
    val lastOpened: Long = 0L,
)

/** Index and working-tree states are kept separate so staging never changes file contents. */
data class ChangeItem(
    val path: String,
    val indexStatus: Char,
    val workingTreeStatus: Char,
) {
    val isStaged: Boolean get() = indexStatus != ' ' && indexStatus != '?'
    val isUnstaged: Boolean get() = workingTreeStatus != ' ' && workingTreeStatus != '?'
    val label: String get() = buildString {
        append(if (indexStatus == ' ') ' ' else indexStatus)
        append(if (workingTreeStatus == ' ') ' ' else workingTreeStatus)
    }
}

data class RepositorySnapshot(
    val repository: RepositoryItem,
    val changes: List<ChangeItem>,
    val branches: List<BranchItem>,
    val commits: List<CommitItem>,
    val worktrees: List<WorktreeItem>,
)

data class BranchItem(
    val name: String,
    val fullName: String,
    val current: Boolean = false,
    val remote: Boolean = false,
)

data class WorktreeItem(
    val path: String,
    val name: String,
    val branch: String?,
    val isMain: Boolean,
)

data class CommitItem(
    val sha: String,
    val shortSha: String,
    val summary: String,
    val author: String,
    val timestamp: Long,
)

enum class DiffLineKind { CONTEXT, ADDED, REMOVED, HEADER }

data class DiffLineItem(
    val kind: DiffLineKind,
    val oldLine: Int?,
    val newLine: Int?,
    val text: String,
)

data class FileDiffItem(
    val path: String,
    val lines: List<DiffLineItem> = emptyList(),
    val additions: Int = 0,
    val deletions: Int = 0,
    val truncated: Boolean = false,
    val imageBytes: ByteArray? = null,
)

data class AccountItem(
    val id: String,
    val login: String,
    val name: String,
    val email: String,
    val endpoint: String,
    val avatarUrl: String? = null,
    val isEnterprise: Boolean = false,
)

data class RemoteRepositoryItem(
    val fullName: String,
    val cloneUrl: String,
    val description: String?,
    val isPrivate: Boolean,
)

data class PullRequestItem(
    val number: Long,
    val title: String,
    val author: String,
    val headRef: String,
    val baseRef: String,
    val url: String,
    val ciStatus: String?,
    val headSha: String = "",
)

data class CheckRunItem(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val detailsUrl: String?,
)

/** Built-in themes, then Custom last. System, Light and Dark use Material palettes; the rest are fixed. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    NORD,
    DRACULA,
    SOLARIZED_DARK,
    SOLARIZED_LIGHT,
    GRUVBOX_DARK,
    HIGH_CONTRAST,
    CUSTOM,
}

/** The five colour tokens of a theme, each as `#RRGGBB`. Same defaults and named palettes as the PC app. */
data class ThemeColors(
    val background: String = "#111518",
    val surface: String = "#191E22",
    val text: String = "#F2F4F6",
    val primary: String = "#356AE6",
    val accent: String = "#5B9BFF",
) {
    fun isValid(): Boolean = listOf(background, surface, text, primary, accent).all(::isHexColor)

    /** The colours when all five are valid, otherwise the default palette, so a bad value never renders black. */
    fun usable(): ThemeColors = if (isValid()) this else ThemeColors()
}

private val HEX_COLOR = Regex("#[0-9A-Fa-f]{6}")

/** True for `#RRGGBB`, the only form the theme builder stores. */
fun isHexColor(value: String): Boolean = HEX_COLOR.matches(value)

/** The palette of a named theme, or the user's palette for Custom. Null for System, Light and Dark. */
fun ThemeMode.colors(custom: ThemeColors): ThemeColors? = when (this) {
    ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK -> null
    ThemeMode.NORD -> ThemeColors("#2E3440", "#3B4252", "#ECEFF4", "#5E81AC", "#88C0D0")
    ThemeMode.DRACULA -> ThemeColors("#282A36", "#44475A", "#F8F8F2", "#BD93F9", "#8BE9FD")
    ThemeMode.SOLARIZED_DARK -> ThemeColors("#002B36", "#073642", "#93A1A1", "#268BD2", "#2AA198")
    ThemeMode.SOLARIZED_LIGHT -> ThemeColors("#FDF6E3", "#EEE8D5", "#586E75", "#268BD2", "#2AA198")
    ThemeMode.GRUVBOX_DARK -> ThemeColors("#282828", "#3C3836", "#EBDBB2", "#D79921", "#83A598")
    ThemeMode.HIGH_CONTRAST -> ThemeColors("#000000", "#111111", "#FFFFFF", "#FFD400", "#00E5FF")
    ThemeMode.CUSTOM -> custom.usable()
}
enum class DiffMode { UNIFIED, SIDE_BY_SIDE }
enum class PullStrategy { MERGE, REBASE }
enum class AppLanguage { ENGLISH, INDONESIAN }

/** Versioned, typed preferences. No credential or token field belongs in this model. */
data class AppPreferences(
    val version: Int = CURRENT_VERSION,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentColor: String = "BLUE",
    val compactDensity: Boolean = false,
    val textScale: Float = 1f,
    val reducedMotion: Boolean = false,
    val highContrast: Boolean = false,
    val diffMode: DiffMode = DiffMode.UNIFIED,
    val contextLines: Int = 3,
    val showLineNumbers: Boolean = true,
    val showWhitespace: Boolean = false,
    val syntaxHighlighting: Boolean = true,
    val diffTextScale: Float = 1f,
    val cloneLocation: String = "",
    val defaultBranch: String = "main",
    val pullStrategy: PullStrategy = PullStrategy.MERGE,
    val autoFetchIntervalMinutes: Int = 0,
    val pruneStaleBranches: Boolean = true,
    val pushTags: Boolean = false,
    val confirmDestructive: Boolean = true,
    val authorName: String = "",
    val authorEmail: String = "",
    val language: AppLanguage = AppLanguage.ENGLISH,
    val operationNotifications: Boolean = true,
    val hapticFeedback: Boolean = true,
    /** Confetti after a successful commit or push. On by default; users can turn it off. */
    val celebrationAnimations: Boolean = true,
    val customTheme: ThemeColors = ThemeColors(),
    /** Optional package to open [customAppLink] with. Blank means any app that handles the link. */
    val customAppPackage: String = "",
    /** A URI or `intent:` link the Custom app opens. Never exported: it can carry tokens. */
    val customAppLink: String = "",
) {
    /** Whether a celebration burst plays. Reduced motion always suppresses it, and the toggle can turn it off too. */
    fun showsCelebrations(): Boolean = celebrationAnimations && !reducedMotion

    fun validated(): AppPreferences = copy(
        version = CURRENT_VERSION,
        accentColor = accentColor.uppercase().takeIf { it in ACCENT_COLORS } ?: "BLUE",
        textScale = textScale.coerceIn(0.85f, 1.30f),
        contextLines = contextLines.coerceIn(0, 20),
        diffTextScale = diffTextScale.coerceIn(0.75f, 1.50f),
        defaultBranch = defaultBranch.trim().ifBlank { "main" },
        autoFetchIntervalMinutes = autoFetchIntervalMinutes.coerceIn(0, 10_080),
        cloneLocation = cloneLocation.trim(),
        authorName = authorName.trim(),
        authorEmail = authorEmail.trim(),
        customTheme = customTheme.usable(),
        customAppPackage = customAppPackage.trim(),
        customAppLink = customAppLink.trim(),
    )

    companion object {
        const val CURRENT_VERSION = 2
        val ACCENT_COLORS = setOf("BLUE", "GREEN", "PURPLE", "ORANGE", "PINK", "TEAL")
    }
}

data class UiState(
    val repositories: List<RepositoryItem> = emptyList(),
    val selectedRepository: RepositoryItem? = null,
    val snapshot: RepositorySnapshot? = null,
    val selectedDiff: FileDiffItem? = null,
    val commitFiles: List<ChangeItem> = emptyList(),
    val accounts: List<AccountItem> = emptyList(),
    val remoteRepositories: List<RemoteRepositoryItem> = emptyList(),
    val pullRequests: List<PullRequestItem> = emptyList(),
    val checkRuns: List<CheckRunItem> = emptyList(),
    val preferences: AppPreferences = AppPreferences(),
    val loading: Boolean = false,
    val operationInProgress: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    /** Increments on each successful commit or push. The confetti overlay plays when it changes. */
    val celebrations: Int = 0,
)
