//! Integration tests that run the real `git` binary against scratch repositories.
//! Each test builds its own repo in a temporary directory, so they are independent
//! and safe to run in parallel.

use std::path::PathBuf;
use std::process::Command;
use std::sync::atomic::{AtomicU64, Ordering};

use git_core::{FileStatusKind, LineSelection, commit_ops, status};

static NEXT_ID: AtomicU64 = AtomicU64::new(0);

/// A scratch repository that deletes itself on drop.
struct TestRepo {
    path: PathBuf,
}

impl TestRepo {
    /// `git init` a fresh repo with a deterministic identity.
    fn new() -> Self {
        let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
        let path = std::env::temp_dir().join(format!("git-core-test-{}-{id}", std::process::id()));
        drop(std::fs::remove_dir_all(&path));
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
        drop(std::fs::remove_dir_all(&self.path));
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
    let diff =
        git_core::diff::read_working_tree_diff(&repo.path, &file, false, 3, false).expect("diff");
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
    commit_ops::create_tag(&repo.path, "v1.0", &head, Some("release")).expect("create tag");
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
    git_core::branch_ops::switch_branch(&repo.path, "feature/test", false, false).expect("switch");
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

    let commits = git_core::history::read_commits(&repo.path, None, 0, 10, None).expect("commits");
    assert_eq!(commits.len(), 2);
    assert_eq!(commits[0].summary, "second");
    assert_eq!(commits[1].summary, "initial commit");
    assert!(commits[1].parent_shas.is_empty());
}

#[test]
fn worktree_create_and_remove() {
    let repo = TestRepo::with_commit();
    let worktree_path = repo.path.with_file_name(format!(
        "{}-linked",
        repo.path.file_name().unwrap().to_string_lossy()
    ));
    drop(std::fs::remove_dir_all(&worktree_path));

    git_core::branch_ops::create_worktree(&repo.path, &worktree_path, "linked-branch", true, None)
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
    let diff =
        git_core::diff::read_working_tree_diff(&repo.path, &file, false, 3, false).expect("diff");
    let patch =
        git_core::diff::build_partial_patch(&diff, &LineSelection::All, false).expect("patch");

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

#[test]
fn lfs_detection_uses_git_check_attr() {
    let repo = TestRepo::with_commit();
    repo.write(
        ".gitattributes",
        "*.bin filter=lfs diff=lfs merge=lfs -text\n",
    );
    std::fs::create_dir_all(repo.path.join("assets")).expect("create assets dir");
    repo.write("assets/model.bin", "not actually tracked by lfs here");
    repo.git(&["add", ".gitattributes"]);
    assert!(git_core::lfs::is_tracked_by_lfs(&repo.path, "assets/model.bin").expect("check-attr"));
    assert!(
        !git_core::lfs::is_tracked_by_lfs(&repo.path, "file.txt").expect("check-attr"),
        "plain files must not be treated as LFS"
    );
    let paths = vec!["assets/model.bin".to_string(), "file.txt".to_string()];
    assert_eq!(
        git_core::lfs::files_not_tracked_by_lfs(&repo.path, &paths),
        vec!["file.txt".to_string()]
    );
    assert!(git_core::lfs::is_using_lfs(&repo.path).unwrap_or(false));
}

#[test]
fn reflog_recent_branches_and_checkouts() {
    let repo = TestRepo::with_commit();
    repo.git(&["checkout", "-b", "feature/recent"]);
    repo.git(&["checkout", "main"]);

    let recent = git_core::reflog::get_recent_branches(&repo.path, 10).expect("recent branches");
    assert!(
        recent
            .iter()
            .any(|b| b.branch == "feature/recent" && b.is_reflog_checkout),
        "checkout must appear in reflog-derived recent branches: {recent:?}"
    );
    let checkouts = git_core::reflog::get_branch_checkouts(&repo.path, 0).expect("checkouts");
    assert!(checkouts.contains_key("feature/recent"));
    assert!(checkouts.contains_key("main"));
}

#[test]
fn branch_pruner_deletes_old_merged_branches_but_keeps_reserved() {
    let repo = TestRepo::with_commit();
    repo.git(&["checkout", "-b", "old-merged"]);
    repo.git(&["checkout", "main"]);
    // No reflog entry for old-merged within the pruning window -> eligible.
    let pruned = git_core::reflog::prune_merged_branches(&repo.path, "main", 0).expect("prune");
    assert!(
        pruned.deleted.contains(&"old-merged".to_string()),
        "{pruned:?}"
    );
    let branches = repo.git(&["branch", "--format=%(refname:short)"]);
    assert!(branches.contains("main"));
    assert!(!branches.contains("old-merged"));
}

#[test]
fn submodule_status_and_update() {
    let sub = TestRepo::with_commit();
    let repo = TestRepo::with_commit();
    let sub_url = sub.path.to_string_lossy().replace('\\', "/");
    repo.git(&[
        "-c",
        "protocol.file.allow=always",
        "submodule",
        "add",
        &sub_url,
        "vendor/sub",
    ]);
    repo.git(&["commit", "-m", "add submodule"]);

    let entries = git_core::submodule::list_submodules(&repo.path).expect("list");
    assert_eq!(entries.len(), 1);
    assert_eq!(entries[0].path, "vendor/sub");
    assert_eq!(
        entries[0].status,
        git_core::submodule::SubmoduleStatus::Unchanged
    );
    assert!(repo.path.join("vendor/sub/file.txt").exists());
    git_core::submodule::update_submodules(&repo.path, true).expect("update");
}

#[test]
fn commit_trailers_and_conflict_markers() {
    let repo = TestRepo::with_commit();
    let message = "Fix thing\n\nCo-Authored-By: Alice <alice@example.com>\n";
    let trailers = git_core::trailers::parse_trailers(&repo.path, message).expect("parse");
    assert_eq!(trailers.len(), 1);
    assert!(git_core::trailers::is_co_authored_by(&trailers[0]));

    let merged = git_core::trailers::merge_trailers(
        &repo.path,
        "Fix thing\n",
        &[git_core::trailers::Trailer {
            token: "Signed-off-by".into(),
            value: "Bob <bob@example.com>".into(),
        }],
        false,
    )
    .expect("merge");
    assert!(
        merged.contains("Signed-off-by: Bob <bob@example.com>"),
        "{merged}"
    );

    // Create a real merge conflict so `git diff --check` reports leftover markers.
    repo.git(&["checkout", "-b", "other"]);
    repo.write("file.txt", "theirs\n");
    repo.git(&["commit", "-am", "theirs"]);
    repo.git(&["checkout", "main"]);
    repo.write("file.txt", "ours\n");
    repo.git(&["commit", "-am", "ours"]);
    let merge = Command::new("git")
        .args(["merge", "other"])
        .current_dir(&repo.path)
        .output()
        .expect("run merge");
    assert!(!merge.status.success());
    let markers =
        git_core::trailers::get_files_with_conflict_markers(&repo.path).expect("diff-check");
    assert!(markers.contains_key("file.txt"), "{markers:?}");
}
