//! Core domain types for graft.
//! This file is the shared contract for git-core and the Rune desktop UI.

use std::collections::{BTreeMap, BTreeSet};
use std::ops::Range;
use std::path::PathBuf;

use serde::{Deserialize, Serialize};
use thiserror::Error;

/// Domain error for all Git, GitHub, and persistence operations.
#[derive(Debug, Error)]
pub enum GitError {
    #[error("git command failed ({code}): {stderr}")]
    CommandFailed {
        args: Vec<String>,
        code: i32,
        stderr: String,
    },
    #[error("git command timed out after {secs}s: {cmd}")]
    Timeout { cmd: String, secs: u64 },
    #[error("not a git repository: {0}")]
    NotARepository(PathBuf),
    #[error("repository path is missing: {0}")]
    MissingRepository(PathBuf),
    #[error("merge or rebase conflict in {count} file(s)")]
    Conflict {
        count: usize,
        files: Vec<ConflictFile>,
    },
    #[error("authentication required for {host}")]
    AuthRequired { host: String },
    #[error("remote rejected push (pull required)")]
    PushRejectedNeedsPull { stderr: String },
    #[error("github api error ({status}): {message}")]
    GitHubApi { status: u16, message: String },
    #[error("invalid input: {0}")]
    InvalidInput(String),
    #[error("i/o error: {0}")]
    Io(#[from] std::io::Error),
    #[error("json error: {0}")]
    Json(#[from] serde_json::Error),
}

pub type Result<T> = std::result::Result<T, GitError>;

/// Stable identifier for a tracked repository.
#[derive(Clone, Debug, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
pub struct RepoId(pub String);

/// Where a repository is hosted, used for grouping in the Repository List foldout.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum RepoHost {
    GitHub {
        owner: String,
        name: String,
        enterprise_host: Option<String>,
    },
    Other,
}

/// Fork workflow preference (mirrors GitHub Desktop Repository Settings -> Fork Behavior).
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum ForkBehavior {
    #[default]
    ContributeToParent,
    ForMyOwnPurposes,
}

/// A local repository entry tracked by the app.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Repository {
    pub id: RepoId,
    pub path: PathBuf,
    pub name: String,
    pub alias: Option<String>,
    pub host: RepoHost,
    pub remote_url: Option<String>,
    pub is_private: bool,
    pub is_fork: bool,
    pub parent_full_name: Option<String>,
    pub fork_behavior: ForkBehavior,
    pub default_branch: String,
    pub missing: bool,
    pub last_opened_epoch: i64,
    pub last_fetched_epoch: Option<i64>,
    /// Cached summary indicators for the repository list foldout.
    #[serde(default)]
    pub cached_dirty: bool,
    #[serde(default)]
    pub cached_branch: String,
    #[serde(default)]
    pub cached_ahead: u32,
    #[serde(default)]
    pub cached_behind: u32,
}

impl Repository {
    pub fn display_name(&self) -> &str {
        self.alias.as_deref().unwrap_or(&self.name)
    }

    pub fn group_name(&self) -> String {
        match &self.host {
            RepoHost::GitHub {
                enterprise_host: Some(h),
                ..
            } => h.clone(),
            RepoHost::GitHub {
                enterprise_host: None,
                ..
            } => "GitHub.com".to_string(),
            RepoHost::Other => "Other".to_string(),
        }
    }

    pub fn github_owner_repo(&self) -> Option<(&str, &str)> {
        match &self.host {
            RepoHost::GitHub { owner, name, .. } => Some((owner.as_str(), name.as_str())),
            RepoHost::Other => None,
        }
    }
}

/// Ahead / behind commit counts against upstream or another ref.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct AheadBehind {
    pub ahead: u32,
    pub behind: u32,
}

/// Local or remote branch reference.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum BranchKind {
    Local,
    Remote,
}

/// A Git branch entry.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Branch {
    pub name: String,
    pub short_name: String,
    pub kind: BranchKind,
    pub upstream: Option<String>,
    pub tip_sha: String,
    pub tip_timestamp: i64,
    pub tip_author: String,
    pub is_head: bool,
    pub is_default: bool,
    pub ahead_behind: Option<AheadBehind>,
}

/// A Git worktree entry (GitHub Desktop 3.5.13+ Worktree dropdown).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct WorktreeInfo {
    pub path: PathBuf,
    pub name: String,
    pub branch: Option<String>,
    pub head_sha: String,
    pub is_main: bool,
    pub is_bare: bool,
    pub is_detached: bool,
    pub is_locked: bool,
    pub lock_reason: Option<String>,
    pub is_prunable: bool,
    pub missing: bool,
}

/// Active multi-step Git operation detected in `.git/`.
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum RepoOperationState {
    #[default]
    None,
    Merging {
        source_branch: Option<String>,
        conflicts: Vec<ConflictFile>,
    },
    Rebasing {
        onto_branch: Option<String>,
        current_step: u32,
        total_steps: u32,
        conflicts: Vec<ConflictFile>,
    },
    CherryPicking {
        commits_remaining: u32,
        conflicts: Vec<ConflictFile>,
    },
    Reverting {
        conflicts: Vec<ConflictFile>,
    },
    Bisecting,
}

/// A file currently containing merge/rebase conflict markers.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConflictFile {
    pub path: String,
    pub conflict_markers: usize,
    pub our_status: String,
    pub their_status: String,
}

/// Dry-run merge preview computed via `git merge-tree`.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct MergeTreePreview {
    pub target_branch: String,
    pub source_branch: String,
    pub commits_to_merge: u32,
    pub conflicting_files: Vec<String>,
    pub is_already_up_to_date: bool,
}

/// Status of a changed file in the working tree or commit.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum FileStatusKind {
    New,
    Modified,
    Deleted,
    Renamed,
    Copied,
    Conflicted,
    Untracked,
}

impl FileStatusKind {
    pub fn short_label(self) -> &'static str {
        match self {
            Self::New | Self::Untracked => "A",
            Self::Modified => "M",
            Self::Deleted => "D",
            Self::Renamed => "R",
            Self::Copied => "C",
            Self::Conflicted => "!",
        }
    }
}

/// Partial staging selection for a single changed file.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum LineSelection {
    All,
    None,
    /// Indices of selected diff lines (flattened across hunks, only Added/Removed indices).
    Partial(BTreeSet<usize>),
}

impl LineSelection {
    pub fn is_all(&self) -> bool {
        matches!(self, Self::All)
    }

    pub fn is_none(&self) -> bool {
        matches!(self, Self::None)
    }

    pub fn is_line_selected(&self, flat_idx: usize) -> bool {
        match self {
            Self::All => true,
            Self::None => false,
            Self::Partial(set) => set.contains(&flat_idx),
        }
    }

    /// Toggle one diffable line index given total diffable line indices in the file.
    pub fn toggle_line(&mut self, flat_idx: usize, all_diffable: &[usize]) {
        let mut set: BTreeSet<usize> = match self {
            Self::All => all_diffable.iter().copied().collect(),
            Self::None => BTreeSet::new(),
            Self::Partial(s) => s.clone(),
        };
        if set.contains(&flat_idx) {
            set.remove(&flat_idx);
        } else {
            set.insert(flat_idx);
        }
        *self = Self::normalize(set, all_diffable);
    }

    /// Set a contiguous range of diffable line indices to `selected`.
    pub fn set_range(&mut self, indices: &[usize], selected: bool, all_diffable: &[usize]) {
        let mut set: BTreeSet<usize> = match self {
            Self::All => all_diffable.iter().copied().collect(),
            Self::None => BTreeSet::new(),
            Self::Partial(s) => s.clone(),
        };
        for &idx in indices {
            if selected {
                set.insert(idx);
            } else {
                set.remove(&idx);
            }
        }
        *self = Self::normalize(set, all_diffable);
    }

    pub fn normalize(set: BTreeSet<usize>, all_diffable: &[usize]) -> Self {
        if set.is_empty() {
            Self::None
        } else if !all_diffable.is_empty() && all_diffable.iter().all(|i| set.contains(i)) {
            Self::All
        } else {
            Self::Partial(set)
        }
    }
}

/// One changed file in the working tree (Changes tab) or in a commit (History tab).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct FileChange {
    pub path: String,
    pub old_path: Option<String>,
    pub status: FileStatusKind,
    pub staged_status: Option<char>,
    pub unstaged_status: Option<char>,
    pub is_submodule: bool,
    pub conflict_markers: usize,
    pub additions: u32,
    pub deletions: u32,
    pub selection: LineSelection,
}

impl FileChange {
    pub fn file_name(&self) -> &str {
        self.path.rsplit('/').next().unwrap_or(&self.path)
    }

    pub fn dir_name(&self) -> Option<&str> {
        self.path.rsplit_once('/').map(|(d, _)| d)
    }
}

/// Full working-tree status snapshot returned by `status::read_status`.
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct WorkingTreeStatus {
    pub current_branch: Option<String>,
    pub head_sha: Option<String>,
    pub is_detached: bool,
    pub is_unborn: bool,
    pub upstream: Option<String>,
    pub ahead_behind: AheadBehind,
    pub files: Vec<FileChange>,
    pub operation: RepoOperationState,
    pub has_stash_for_branch: bool,
    pub stashes: Vec<StashEntry>,
    pub repo_path: PathBuf,
}

/// Kind of line inside a diff hunk.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum DiffLineKind {
    Context,
    Added,
    Removed,
    HunkHeader,
}

/// One line in a parsed text diff.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct DiffLine {
    pub kind: DiffLineKind,
    pub old_line: Option<u32>,
    pub new_line: Option<u32>,
    pub text: String,
    pub no_newline: bool,
    /// Intra-line word-diff byte ranges inside `text`.
    pub word_highlights: Vec<Range<usize>>,
    /// Stable flat index inside the file's diff (used for partial line selection).
    pub flat_index: usize,
}

/// One hunk in a parsed text diff.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct DiffHunk {
    pub header: String,
    pub section_heading: String,
    pub old_start: u32,
    pub old_count: u32,
    pub new_start: u32,
    pub new_count: u32,
    pub lines: Vec<DiffLine>,
    /// True if there are hidden context lines immediately above this hunk.
    pub can_expand_up: bool,
    /// True if there are hidden context lines immediately below this hunk.
    pub can_expand_down: bool,
}

/// Image payload for visual image diffing (2-up, Swipe, Onion Skin, Diff).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ImageBlob {
    pub bytes: Vec<u8>,
    pub width: u32,
    pub height: u32,
    pub byte_len: u64,
    pub mime: String,
}

/// Submodule diff metadata.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct SubmoduleDiff {
    pub full_path: PathBuf,
    pub old_oid: Option<String>,
    pub new_oid: Option<String>,
    pub has_modified_changes: bool,
    pub has_untracked_changes: bool,
}

/// Structured diff content for one file.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum FileDiffKind {
    Text {
        hunks: Vec<DiffHunk>,
        max_line_number: u32,
        is_eof_newline_changed: bool,
        total_lines: usize,
    },
    Image {
        previous: Option<ImageBlob>,
        current: Option<ImageBlob>,
    },
    Binary {
        old_size: Option<u64>,
        new_size: Option<u64>,
    },
    Submodule(SubmoduleDiff),
    LargeText {
        byte_len: u64,
    },
    Empty,
}

/// Complete parsed diff for one selected file.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct FileDiffData {
    pub path: String,
    pub old_path: Option<String>,
    pub status: FileStatusKind,
    pub additions: u32,
    pub deletions: u32,
    pub kind: FileDiffKind,
    pub raw_patch: String,
}

impl FileDiffData {
    pub fn diffable_line_indices(&self) -> Vec<usize> {
        match &self.kind {
            FileDiffKind::Text { hunks, .. } => hunks
                .iter()
                .flat_map(|h| h.lines.iter())
                .filter(|l| matches!(l.kind, DiffLineKind::Added | DiffLineKind::Removed))
                .map(|l| l.flat_index)
                .collect(),
            _ => Vec::new(),
        }
    }
}

/// A Git commit in History.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Commit {
    pub sha: String,
    pub short_sha: String,
    pub parent_shas: Vec<String>,
    pub summary: String,
    pub body: String,
    pub author_name: String,
    pub author_email: String,
    pub author_timestamp: i64,
    pub committer_name: String,
    pub committer_email: String,
    pub committer_timestamp: i64,
    pub co_authors: Vec<CoAuthor>,
    pub tags: Vec<String>,
    pub is_unpushed: bool,
}

/// Co-author entry parsed from or written to `Co-authored-by:` trailers.
#[derive(Clone, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct CoAuthor {
    pub name: String,
    pub email: String,
    pub username: Option<String>,
}

/// Detailed view of a selected commit (or multi-commit range) in History.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct CommitDetails {
    pub commits: Vec<Commit>,
    pub files: Vec<FileChange>,
    pub total_additions: u32,
    pub total_deletions: u32,
}

/// A Git stash entry (GitHub Desktop surfaces one stash per branch plus full list).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct StashEntry {
    pub index: usize,
    pub ref_name: String,
    pub branch_name: String,
    pub message: String,
    pub timestamp: i64,
    pub files: Vec<FileChange>,
}

/// A Git tag entry.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct TagInfo {
    pub name: String,
    pub target_sha: String,
    pub is_annotated: bool,
    pub is_pushed: bool,
}

/// Branch comparison result (History -> Compare to Branch).
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct BranchCompare {
    pub base_branch: String,
    pub ahead: Vec<Commit>,
    pub behind: Vec<Commit>,
}

/// Undoable last local commit (drives the Undo Commit animated banner).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct UndoCommitInfo {
    pub sha: String,
    pub short_sha: String,
    pub summary: String,
    pub body: String,
    pub co_authors: Vec<CoAuthor>,
    pub timestamp: i64,
}

/// GitHub account (GitHub.com or GitHub Enterprise).
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GitAccount {
    pub id: String,
    pub login: String,
    pub name: String,
    pub email: String,
    pub endpoint: String,
    pub avatar_url: Option<String>,
    /// Token kept in memory / keychain; redacted in Debug.
    #[serde(default)]
    pub token: String,
    pub is_enterprise: bool,
}

impl std::fmt::Debug for GitAccount {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("GitAccount")
            .field("id", &self.id)
            .field("login", &self.login)
            .field("name", &self.name)
            .field("email", &self.email)
            .field("endpoint", &self.endpoint)
            .field("token", &"<redacted>")
            .field("is_enterprise", &self.is_enterprise)
            .finish()
    }
}

/// Remote repository returned by GitHub API for the Clone dialog.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct RemoteRepoInfo {
    pub full_name: String,
    pub owner: String,
    pub name: String,
    pub description: Option<String>,
    pub clone_url: String,
    pub ssh_url: String,
    pub html_url: String,
    pub is_private: bool,
    pub is_fork: bool,
    pub default_branch: String,
    pub updated_at: String,
}

/// CI check conclusion / status.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum CheckStatus {
    Success,
    Failure,
    Pending,
    Neutral,
    Skipped,
    Cancelled,
}

/// A single GitHub Actions / Check Run item.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct CheckRun {
    pub id: u64,
    pub name: String,
    pub app_name: String,
    pub status: CheckStatus,
    pub conclusion: Option<String>,
    pub details_url: Option<String>,
    pub duration_secs: Option<u64>,
    pub workflow_run_id: Option<u64>,
}

/// An open Pull Request on GitHub.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct PullRequest {
    pub number: u64,
    pub title: String,
    pub body: String,
    pub author_login: String,
    pub head_ref: String,
    pub head_sha: String,
    pub head_repo_clone_url: Option<String>,
    pub base_ref: String,
    pub draft: bool,
    pub html_url: String,
    pub updated_at: String,
    pub ci_status: Option<CheckStatus>,
    pub checks: Vec<CheckRun>,
}

/// GitHub Issue / Collaborator item for commit message `#` / `@` autocompletion.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct AutocompleteItem {
    pub key: String,
    pub label: String,
    pub subtitle: String,
    pub insert_text: String,
    pub is_issue: bool,
}

/// Diff display layout mode.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum DiffLayoutMode {
    #[default]
    Unified,
    Split,
}

/// Image diff comparison mode (mirrors GitHub Desktop 4 modes).
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum ImageDiffMode {
    #[default]
    TwoUp,
    Swipe,
    OnionSkin,
    Difference,
}

/// App theme preference. Dark, Light and System keep Rune's own palette; the rest are fixed
/// palettes of [`ThemeColors`], and Custom is the user's own.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum ThemePreference {
    #[default]
    Dark,
    Light,
    System,
    Nord,
    Dracula,
    SolarizedDark,
    SolarizedLight,
    GruvboxDark,
    HighContrast,
    /// The colours the user chose in the theme builder (`AppPrefs::custom_theme`).
    Custom,
}

impl ThemePreference {
    /// The colours of a named theme, or the user's palette for Custom. `None` for the base modes.
    pub fn colors(self, custom: &ThemeColors) -> Option<ThemeColors> {
        let (background, surface, text, primary, accent) = match self {
            Self::Dark | Self::Light | Self::System => return None,
            // A Custom palette with a bad token falls back to the default, rather than rendering black.
            Self::Custom if custom.is_valid() => return Some(custom.clone()),
            Self::Custom => return Some(ThemeColors::default()),
            Self::Nord => ("#2E3440", "#3B4252", "#ECEFF4", "#5E81AC", "#88C0D0"),
            Self::Dracula => ("#282A36", "#44475A", "#F8F8F2", "#BD93F9", "#8BE9FD"),
            Self::SolarizedDark => ("#002B36", "#073642", "#93A1A1", "#268BD2", "#2AA198"),
            Self::SolarizedLight => ("#FDF6E3", "#EEE8D5", "#586E75", "#268BD2", "#2AA198"),
            Self::GruvboxDark => ("#282828", "#3C3836", "#EBDBB2", "#D79921", "#83A598"),
            Self::HighContrast => ("#000000", "#111111", "#FFFFFF", "#FFD400", "#00E5FF"),
        };
        Some(ThemeColors {
            background: background.into(),
            surface: surface.into(),
            text: text.into(),
            primary: primary.into(),
            accent: accent.into(),
        })
    }
}

/// The five colour tokens that define a theme, each as a `#RRGGBB` hex string.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ThemeColors {
    pub background: String,
    pub surface: String,
    pub text: String,
    /// Buttons and selected rows.
    pub primary: String,
    /// Links, focus rings and highlights.
    pub accent: String,
}

impl ThemeColors {
    /// True when every token is a `#RRGGBB` colour.
    pub fn is_valid(&self) -> bool {
        [
            &self.background,
            &self.surface,
            &self.text,
            &self.primary,
            &self.accent,
        ]
        .iter()
        .all(|value| is_hex_color(value))
    }
}

impl Default for ThemeColors {
    fn default() -> Self {
        Self {
            background: "#111518".into(),
            surface: "#191E22".into(),
            text: "#F2F4F6".into(),
            primary: "#356AE6".into(),
            accent: "#5B9BFF".into(),
        }
    }
}

/// True for a `#RRGGBB` colour, the only form the theme builder stores.
pub fn is_hex_color(value: &str) -> bool {
    value.len() == 7 && value.starts_with('#') && value[1..].chars().all(|c| c.is_ascii_hexdigit())
}

/// Detected external editor on the host OS.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExternalEditor {
    pub id: String,
    pub name: String,
    pub command: String,
    pub bundle_id: Option<String>,
}

/// Detected external shell/terminal on the host OS.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExternalShell {
    pub id: String,
    pub name: String,
    pub command: String,
}

/// Git reset mode.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum ResetMode {
    Soft,
    Mixed,
    Hard,
}

/// Per-repository persisted UI preferences.
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct RepoUiPrefs {
    pub last_branch: Option<String>,
    pub last_worktree: Option<PathBuf>,
}

/// Global application preferences persisted to disk.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppPrefs {
    pub theme: ThemePreference,
    pub diff_mode: DiffLayoutMode,
    pub hide_whitespace_changes: bool,
    pub hide_whitespace_history: bool,
    pub show_diff_checkmarks: bool,
    pub prefer_absolute_dates: bool,
    pub confirm_discard_changes: bool,
    pub confirm_discard_changes_permanently: bool,
    pub confirm_force_push: bool,
    pub confirm_undo_commit: bool,
    pub confirm_branch_delete: bool,
    pub confirm_stash_overwrite: bool,
    pub confirm_repo_removal: bool,
    pub background_fetch_enabled: bool,
    pub background_fetch_interval_secs: u64,
    pub selected_editor_id: String,
    pub selected_shell_id: String,
    /// Command line for the Custom editor: a path, or a command on the PATH, then any arguments.
    #[serde(default)]
    pub custom_editor_command: String,
    /// Command line for the Custom shell, run in the repository's folder.
    #[serde(default)]
    pub custom_shell_command: String,
    /// Colours used by the Custom theme.
    #[serde(default)]
    pub custom_theme: ThemeColors,
    /// Confetti after a successful commit or push. On by default, including for older preference files.
    #[serde(default = "default_celebration_animations")]
    pub celebration_animations: bool,
    pub default_branch_name: String,
    pub git_user_name: String,
    pub git_user_email: String,
    pub clone_base_dir: PathBuf,
    pub sidebar_width: u32,
    pub commit_files_width: u32,
    pub repo_prefs: BTreeMap<String, RepoUiPrefs>,
}

fn default_celebration_animations() -> bool {
    true
}

impl Default for AppPrefs {
    fn default() -> Self {
        #[cfg(not(target_os = "android"))]
        let home = dirs::home_dir().unwrap_or_else(|| PathBuf::from("."));
        #[cfg(target_os = "android")]
        let clone_base_dir = PathBuf::from("/storage/emulated/0");
        #[cfg(not(target_os = "android"))]
        let clone_base_dir = home.join("dev");
        Self {
            theme: ThemePreference::Dark,
            diff_mode: DiffLayoutMode::Unified,
            hide_whitespace_changes: false,
            hide_whitespace_history: false,
            show_diff_checkmarks: true,
            prefer_absolute_dates: false,
            confirm_discard_changes: true,
            confirm_discard_changes_permanently: true,
            confirm_force_push: true,
            confirm_undo_commit: false,
            confirm_branch_delete: true,
            confirm_stash_overwrite: true,
            confirm_repo_removal: true,
            background_fetch_enabled: true,
            background_fetch_interval_secs: 300,
            selected_editor_id: "cursor".into(),
            selected_shell_id: "terminal".into(),
            custom_editor_command: String::new(),
            custom_shell_command: String::new(),
            custom_theme: ThemeColors::default(),
            celebration_animations: true,
            default_branch_name: "main".into(),
            git_user_name: String::new(),
            git_user_email: String::new(),
            clone_base_dir,
            sidebar_width: 260,
            commit_files_width: 240,
            repo_prefs: BTreeMap::new(),
        }
    }
}

/// Complete persisted app store saved atomically to disk.
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct PersistedStore {
    pub repositories: Vec<Repository>,
    pub selected_repo_id: Option<RepoId>,
    pub accounts: Vec<GitAccount>,
    pub prefs: AppPrefs,
}

/// Progress update emitted during long-running git operations (fetch, pull, push, clone).
#[derive(Clone, Debug, PartialEq)]
pub struct GitProgress {
    pub title: String,
    pub description: String,
    /// 0.0..=1.0, or None for indeterminate.
    pub fraction: Option<f32>,
}

/// Options for initializing a new repository.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct InitRepoOptions {
    pub path: PathBuf,
    pub name: String,
    pub description: String,
    pub init_readme: bool,
    pub gitignore_template: Option<String>,
    pub license_template: Option<String>,
    pub default_branch: String,
}

/// Options for publishing a local repository to GitHub.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct PublishRepoOptions {
    pub name: String,
    pub description: String,
    pub private: bool,
    pub org: Option<String>,
}

/// Commit options passed to `commit_ops::create_commit`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CommitRequest {
    pub summary: String,
    pub description: String,
    pub co_authors: Vec<CoAuthor>,
    pub amend: bool,
    pub files: Vec<FileChange>,
}

#[cfg(test)]
mod tests {
    use super::*;

    fn all() -> Vec<usize> {
        vec![0, 1, 2, 3, 4]
    }

    #[test]
    fn selection_toggle_normalizes_to_all_and_none() {
        let mut selection = LineSelection::All;
        selection.toggle_line(2, &all());
        assert!(matches!(selection, LineSelection::Partial(_)));
        assert!(!selection.is_line_selected(2));
        assert!(selection.is_line_selected(0));

        // Toggling the last line off empties the selection.
        let mut one = LineSelection::Partial([3].into_iter().collect());
        one.toggle_line(3, &all());
        assert!(one.is_none());

        // Toggling the missing line into a complete set becomes All.
        let mut almost = LineSelection::Partial([0, 1, 2, 3].into_iter().collect());
        almost.toggle_line(4, &all());
        assert!(almost.is_all());
    }

    #[test]
    fn selection_set_range_adds_and_removes() {
        let mut selection = LineSelection::None;
        selection.set_range(&[1, 2, 3], true, &all());
        assert!(selection.is_line_selected(1));
        assert!(selection.is_line_selected(3));
        assert!(!selection.is_line_selected(0));

        selection.set_range(&[2], false, &all());
        assert!(!selection.is_line_selected(2));
        assert!(selection.is_line_selected(1));
    }

    #[test]
    fn normalize_empty_is_none_full_is_all() {
        assert!(LineSelection::normalize(BTreeSet::new(), &all()).is_none());
        let full: BTreeSet<usize> = all().into_iter().collect();
        assert!(LineSelection::normalize(full, &all()).is_all());
        // An empty diffable set can never be "All".
        let one: BTreeSet<usize> = [7].into_iter().collect();
        assert!(matches!(
            LineSelection::normalize(one, &[]),
            LineSelection::Partial(_)
        ));
    }

    #[test]
    fn file_change_name_and_dir_split() {
        let change = FileChange {
            path: "apps/desktop/src/main.rs".to_string(),
            old_path: None,
            status: FileStatusKind::Modified,
            staged_status: None,
            unstaged_status: Some('M'),
            is_submodule: false,
            conflict_markers: 0,
            additions: 1,
            deletions: 0,
            selection: LineSelection::All,
        };
        assert_eq!(change.file_name(), "main.rs");
        assert_eq!(change.dir_name(), Some("apps/desktop/src"));

        let root = FileChange {
            path: "README.md".to_string(),
            ..change
        };
        assert_eq!(root.file_name(), "README.md");
        assert_eq!(root.dir_name(), None);
    }

    #[test]
    fn named_themes_have_palettes_and_base_modes_do_not() {
        let custom = ThemeColors::default();
        assert_eq!(ThemePreference::Dark.colors(&custom), None);
        assert_eq!(ThemePreference::Light.colors(&custom), None);
        assert_eq!(ThemePreference::System.colors(&custom), None);
        for theme in [
            ThemePreference::Nord,
            ThemePreference::Dracula,
            ThemePreference::SolarizedDark,
            ThemePreference::SolarizedLight,
            ThemePreference::GruvboxDark,
            ThemePreference::HighContrast,
        ] {
            let colors = theme.colors(&custom).expect("named themes have colours");
            assert!(colors.is_valid(), "{theme:?} has an invalid token");
        }
    }

    #[test]
    fn custom_theme_uses_saved_colours_or_falls_back_when_invalid() {
        let saved = ThemeColors {
            background: "#102030".into(),
            surface: "#203040".into(),
            text: "#EEEEEE".into(),
            primary: "#336699".into(),
            accent: "#FF8800".into(),
        };
        assert_eq!(ThemePreference::Custom.colors(&saved), Some(saved.clone()));

        let broken = ThemeColors {
            text: "not a colour".into(),
            ..saved
        };
        assert!(!broken.is_valid());
        assert_eq!(
            ThemePreference::Custom.colors(&broken),
            Some(ThemeColors::default())
        );
    }

    #[test]
    fn hex_colour_check_accepts_only_rrggbb() {
        assert!(is_hex_color("#1E2A38"));
        assert!(is_hex_color("#abcdef"));
        assert!(!is_hex_color("1E2A38"));
        assert!(!is_hex_color("#1E2A3"));
        assert!(!is_hex_color("#1E2A3G"));
        assert!(!is_hex_color("#1E2A380"));
        assert!(!is_hex_color("#fff"));
    }

    #[test]
    fn custom_app_commands_default_empty_and_old_prefs_still_load() {
        let defaults = AppPrefs::default();
        assert!(defaults.custom_editor_command.is_empty());
        assert!(defaults.custom_shell_command.is_empty());
        assert_eq!(defaults.custom_theme, ThemeColors::default());

        // Preferences saved before these fields existed must still parse.
        let mut value = serde_json::to_value(&defaults).expect("serialise prefs");
        let object = value.as_object_mut().expect("prefs are an object");
        object.remove("custom_editor_command");
        object.remove("custom_shell_command");
        object.remove("custom_theme");
        let parsed: AppPrefs = serde_json::from_value(value).expect("old prefs parse");
        assert_eq!(parsed, defaults);
    }

    #[test]
    fn celebration_animations_default_on_and_a_saved_choice_round_trips() {
        assert!(AppPrefs::default().celebration_animations);

        // Preference files saved before this option existed keep the confetti on.
        let mut value = serde_json::to_value(AppPrefs::default()).expect("serialise prefs");
        value
            .as_object_mut()
            .expect("prefs are an object")
            .remove("celebration_animations");
        let parsed: AppPrefs = serde_json::from_value(value).expect("old prefs parse");
        assert!(parsed.celebration_animations);

        let off = AppPrefs {
            celebration_animations: false,
            ..AppPrefs::default()
        };
        let json = serde_json::to_string(&off).expect("serialise prefs");
        let back: AppPrefs = serde_json::from_str(&json).expect("parse prefs");
        assert!(!back.celebration_animations);
    }
}
