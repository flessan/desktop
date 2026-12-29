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

enum class ThemeMode { SYSTEM, LIGHT, DARK }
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
) {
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
)
