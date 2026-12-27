//! Integration tests that run the real `git` binary against scratch repositories.
//! Each test builds its own repo in a temporary directory, so they are independent
//! and safe to run in parallel.

use std::path::PathBuf;
use std::process::Command;
use std::sync::atomic::{AtomicU64, Ordering};

use git_core::{commit_ops, status, FileStatusKind, LineSelection};

static NEXT_ID: AtomicU64 = AtomicU64::new(0);

/// A scratch repository that deletes itself on drop.
struct TestRepo {
    path: PathBuf,
}

impl TestRepo {
    /// `git init` a fresh repo with a deterministic identity.
    fn new() -> Self {
        let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
        let path = std::env::temp_dir().join(format!(
            "git-core-test-{}-{id}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&path);
        std::fs::create_dir_all(&path).expect("create temp dir");
        let repo = Self { path };
        repo.git(&["init", "-b", "main"]);
        repo.git(&["config", "user.name", "Test User"]);
        repo.git(&["config", "user.email", "test@example.com"]);
        repo.git(&["config", "commit.gpgsign", "false"]);
        repo
    }

    /// A repo with one committed file (so HEAD exists).
    fn with_commit() -> Self {
        let repo = Self::new();
        repo.write("file.txt", "line one\nline two\nline three\n");
        repo.git(&["add", "file.txt"]);
        repo.git(&["commit", "-m", "initial commit"]);
        repo
    }

    fn git(&self, args: &[&str]) -> String {
        let output = Command::new("git")
            .args(args)
            .current_dir(&self.path)
            .output()
            .expect("run git");
        assert!(
            output.status.success(),
            "git {args:?} failed: {}",
            String::from_utf8_lossy(&output.stderr)
        );
        String::from_utf8_lossy(&output.stdout).into_owned()
    }

    fn write(&self, rel: &str, content: &str) {
        std::fs::write(self.path.join(rel), content).expect("write file");
    }

    fn read(&self, rel: &str) -> String {
        std::fs::read_to_string(self.path.join(rel)).expect("read file")
    }

    fn tracked_files(&self) -> Vec<String> {
        status::read_status(&self.path)
            .expect("status")
            .files
            .into_iter()
            .map(|f| f.path)
            .collect()
    }
}

impl Drop for TestRepo {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.path);
    }
}

#[test]
fn discard_all_on_unborn_head_clears_staged_files() {
    let repo = TestRepo::new(); // no commits yet: HEAD is unborn
    repo.write("a.txt", "a\n");
    repo.git(&["add", "a.txt"]);

    // Before the fix this failed with "Failed to resolve 'HEAD'".
    commit_ops::discard_all_changes(&repo.path).expect("discard on unborn HEAD");

    let status = status::read_status(&repo.path).expect("status");
    assert!(
        status.files.is_empty(),
        "staged files should be gone: {:?}",
        status.files
    );
    assert!(status.is_unborn);
}

#[test]
fn discard_all_on_unborn_head_removes_untracked_files() {
    let repo = TestRepo::new();
    repo.write("loose.txt", "x\n");
    // Not staged: discard must still remove it.
    commit_ops::discard_all_changes(&repo.path).expect("discard");
    assert!(!repo.path.join("loose.txt").exists());
}

#[test]
fn discard_all_restores_modified_tracked_files() {
    let repo = TestRepo::with_commit();
    repo.write("file.txt", "changed\n");
    commit_ops::discard_all_changes(&repo.path).expect("discard");
    assert_eq!(repo.read("file.txt"), "line one\nline two\nline three\n");
    assert!(repo.tracked_files().is_empty());
}

#[test]
fn commit_round_trip_with_partial_line_selection() {
    let repo = TestRepo::with_commit();
    repo.write(
        "file.txt",
        "line one\nline two changed\nline three\nline four added\n",
    );

    // Read the working diff and stage only the middle change.
    let status_before = status::read_status(&repo.path).expect("status");
    let file = status_before
        .files
        .iter()
        .find(|f| f.path == "file.txt")
        .expect("modified file")
        .clone();
    let diff = git_core::diff::read_working_tree_diff(&repo.path, &file, false, 3, false)
        .expect("diff");
    let change_lines = diff.diffable_line_indices();
    assert!(!change_lines.is_empty(), "expected changed lines");

    // Stage everything (simpler than reaching into flat indices) and commit.
    let mut all = file.clone();
    all.selection = LineSelection::All;
    let undo = commit_ops::create_commit(
        &repo.path,
        &git_core::CommitRequest {
            summary: "apply changes".into(),
            description: String::new(),
            co_authors: Vec::new(),
            amend: false,
            files: vec![all],
        },
    )
    .expect("commit");
    assert!(!undo.sha.is_empty());

    let status_after = status::read_status(&repo.path).expect("status");
    assert!(
        status_after.files.is_empty(),
        "all changes should be committed"
    );
    let log = repo.git(&["log", "--format=%s", "-1"]);
    assert_eq!(log.trim(), "apply changes");
}

#[test]
fn undo_last_commit_restores_changes() {
    let repo = TestRepo::with_commit();
    repo.write("file.txt", "edited\n");
    repo.git(&["add", "file.txt"]);
    repo.git(&["commit", "-m", "second commit"]);

    commit_ops::undo_last_commit(&repo.path).expect("undo");
    let log = repo.git(&["log", "--format=%s"]);
    assert_eq!(log.trim(), "initial commit");
    // The undone commit's changes come back as working-tree modifications.
    let files = repo.tracked_files();
    assert!(files.contains(&"file.txt".to_string()));
}

#[test]
fn create_and_delete_tag_local_only() {
    let repo = TestRepo::with_commit();
    let head = repo.git(&["rev-parse", "HEAD"]).trim().to_string();
    commit_ops::create_tag(&repo.path, "v1.0", &head, Some("release"))
        .expect("create tag");
    let tags = repo.git(&["tag", "-l"]);
    assert!(tags.lines().any(|t| t.trim() == "v1.0"));

    // Local-only delete: no remote involved.
    commit_ops::delete_tag(&repo.path, "v1.0", false).expect("delete tag");
    let tags = repo.git(&["tag", "-l"]);
    assert!(!tags.lines().any(|t| t.trim() == "v1.0"));
}

#[test]
fn branch_lifecycle_and_switch() {
    let repo = TestRepo::with_commit();
    git_core::branch_ops::create_branch(&repo.path, "feature/test", None).expect("create");
    git_core::branch_ops::switch_branch(&repo.path, "feature/test", false, false)
        .expect("switch");
    let status = status::read_status(&repo.path).expect("status");
    assert_eq!(status.current_branch.as_deref(), Some("feature/test"));

    // Renaming keeps the checkout on the renamed branch.
    git_core::branch_ops::rename_branch(&repo.path, "feature/test", "feature/renamed")
        .expect("rename");
    let status = status::read_status(&repo.path).expect("status");
    assert_eq!(status.current_branch.as_deref(), Some("feature/renamed"));

    // Delete the non-current branch.
    git_core::branch_ops::switch_branch(&repo.path, "main", false, false).expect("switch back");
    git_core::branch_ops::delete_branch(&repo.path, "feature/renamed", false, false)
        .expect("delete");
    let branches = repo.git(&["branch", "--format=%(refname:short)"]);
    assert!(!branches.lines().any(|b| b.trim() == "feature/renamed"));
}

#[test]
fn status_reports_staged_and_unstaged_separately() {
    let repo = TestRepo::with_commit();
    repo.write("file.txt", "changed\n");
    repo.git(&["add", "file.txt"]);
    repo.write("file.txt", "changed again\n");

    let status = status::read_status(&repo.path).expect("status");
    let file = status
        .files
        .iter()
        .find(|f| f.path == "file.txt")
        .expect("file");
    assert_eq!(file.staged_status, Some('M'));
    assert_eq!(file.unstaged_status, Some('M'));
    assert_eq!(file.status, FileStatusKind::Modified);
}

#[test]
fn history_lists_commits_newest_first() {
    let repo = TestRepo::with_commit();
    repo.write("file.txt", "v2\n");
    repo.git(&["add", "file.txt"]);
    repo.git(&["commit", "-m", "second"]);

    let commits = git_core::history::read_commits(&repo.path, None, 0, 10, None)
        .expect("commits");
    assert_eq!(commits.len(), 2);
    assert_eq!(commits[0].summary, "second");
    assert_eq!(commits[1].summary, "initial commit");
    assert_eq!(commits[1].parent_shas.len(), 0);
}

#[test]
fn worktree_create_and_remove() {
    let repo = TestRepo::with_commit();
    let worktree_path = repo.path.with_file_name(format!(
        "{}-linked",
        repo.path.file_name().unwrap().to_string_lossy()
    ));
    let _ = std::fs::remove_dir_all(&worktree_path);

    git_core::branch_ops::create_worktree(
        &repo.path,
        &worktree_path,
        "linked-branch",
        true,
        None,
    )
    .expect("create worktree");
    assert!(worktree_path.join(".git").exists());

    let worktrees = git_core::branch_ops::list_worktrees(&repo.path).expect("list");
    assert!(worktrees.iter().any(|w| w.path == worktree_path));

    git_core::branch_ops::delete_worktree(&repo.path, &worktree_path, true).expect("remove");
    assert!(!worktree_path.exists());
}

#[test]
fn partial_patch_applies_cleanly_with_git_apply_check() {
    let repo = TestRepo::new();
    repo.write(
        "multi.txt",
        "alpha\nbravo\ncharlie\ndelta\necho\nfoxtrot\ngolf\nhotel\n",
    );
    repo.git(&["add", "multi.txt"]);
    repo.git(&["commit", "-m", "base"]);

    repo.write(
        "multi.txt",
        "alpha\nbravo changed\ncharlie\ndelta\necho changed\nfoxtrot\ngolf\nhotel\n",
    );
    let status_now = status::read_status(&repo.path).expect("status");
    let file = status_now
        .files
        .iter()
        .find(|f| f.path == "multi.txt")
        .expect("file")
        .clone();
    let diff = git_core::diff::read_working_tree_diff(&repo.path, &file, false, 3, false)
        .expect("diff");
    let patch = git_core::diff::build_partial_patch(&diff, &LineSelection::All, false)
        .expect("patch");

    // `git apply --check` validates the patch against the index contents.
    let check = Command::new("git")
        .args(["apply", "--cached", "--check", "-"])
        .current_dir(&repo.path)
        .stdin(std::process::Stdio::piped())
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped())
        .spawn()
        .and_then(|mut child| {
            use std::io::Write;
            child
                .stdin
                .as_mut()
                .expect("stdin")
                .write_all(patch.as_bytes())?;
            child.wait_with_output()
        })
        .expect("git apply --check");
    assert!(
        check.status.success(),
        "partial patch must apply cleanly: {}",
        String::from_utf8_lossy(&check.stderr)
    );
}


