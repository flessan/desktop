//! Git Large File Storage (LFS) detection and hooks.
//!
//! Mirrors GitHub Desktop's `app/src/lib/git/lfs.ts` and the oversized-files
//! warning shown before committing files larger than 100 MiB.

use std::path::Path;

use crate::git_exec::{self, DEFAULT_TIMEOUT};
use crate::model::Result;

/// Header of a Git LFS pointer file.
pub const LFS_POINTER_VERSION: &str = "version https://git-lfs.github.com/spec/v1";
/// GitHub's large-file threshold (100 MiB), matching `OversizedFiles`.
pub const LARGE_FILE_THRESHOLD: u64 = 100 * 1024 * 1024;

/// Whether `rel_path` has `filter=lfs` in the repository's `.gitattributes`.
pub fn is_tracked_by_lfs(repo_path: &Path, rel_path: &str) -> Result<bool> {
    let output = git_exec::run_git(
        repo_path,
        &["check-attr", "filter", "--", rel_path],
        DEFAULT_TIMEOUT,
    )?;
    Ok(output
        .stdout_str()
        .lines()
        .any(|line| line.trim_end().ends_with(": filter: lfs")))
}

/// Return the subset of `paths` that are not covered by Git LFS attributes.
pub fn files_not_tracked_by_lfs(repo_path: &Path, paths: &[String]) -> Vec<String> {
    paths
        .iter()
        .filter(|path| !is_tracked_by_lfs(repo_path, path).unwrap_or(false))
        .cloned()
        .collect()
}

/// Return paths larger than [`LARGE_FILE_THRESHOLD`] that are not tracked by LFS.
pub fn oversized_files(repo_path: &Path, paths: &[String]) -> Vec<String> {
    paths
        .iter()
        .filter(|rel| {
            let Ok(meta) = std::fs::metadata(repo_path.join(rel)) else {
                return false;
            };
            meta.len() > LARGE_FILE_THRESHOLD && !is_tracked_by_lfs(repo_path, rel).unwrap_or(false)
        })
        .cloned()
        .collect()
}

/// Whether any path in the repository is configured to use Git LFS.
///
/// Prefers `git lfs track --json` (as GitHub Desktop does), falling back to
/// reading `.gitattributes` when the git-lfs extension is not installed.
pub fn is_using_lfs(repo_path: &Path) -> Result<bool> {
    let track = git_exec::run_git_with_stdin_env(
        repo_path,
        &["lfs", "track", "--json"],
        None,
        &[("GIT_LFS_TRACK_NO_INSTALL_HOOKS", "1")],
        DEFAULT_TIMEOUT,
    );
    if let Ok(output) = track
        && let Ok(value) = serde_json::from_slice::<serde_json::Value>(&output.stdout)
        && let Some(patterns) = value.get("patterns").and_then(|p| p.as_array())
    {
        return Ok(patterns
            .iter()
            .any(|pattern| pattern.get("tracked").and_then(|t| t.as_bool()) == Some(true)));
    }
    Ok(gitattributes_uses_lfs(repo_path))
}

/// Scan `.gitattributes` for `filter=lfs` rules.
fn gitattributes_uses_lfs(repo_path: &Path) -> bool {
    let Ok(attributes) = std::fs::read_to_string(repo_path.join(".gitattributes")) else {
        return false;
    };
    attributes.lines().any(|line| {
        let line = line.trim();
        !line.is_empty()
            && !line.starts_with('#')
            && line.split_whitespace().any(|attr| attr == "filter=lfs")
    })
}

/// Install the repository-local Git LFS hooks (and global filters if needed).
pub fn install_lfs_hooks(repo_path: &Path, force: bool) -> Result<()> {
    let mut args = vec!["lfs", "install"];
    if force {
        args.push("--force");
    }
    git_exec::run_git(repo_path, &args, DEFAULT_TIMEOUT)?;
    Ok(())
}

/// Detect a Git LFS pointer file from its contents.
pub fn is_lfs_pointer(content: &[u8]) -> bool {
    content.starts_with(LFS_POINTER_VERSION.as_bytes())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_lfs_pointer() {
        let pointer = format!("{LFS_POINTER_VERSION}\noid sha256:aaaa\nsize 12345\n");
        assert!(is_lfs_pointer(pointer.as_bytes()));
        assert!(!is_lfs_pointer(b"ordinary file contents"));
    }

    #[test]
    fn gitattributes_rules_are_recognized() {
        let dir = tempfile::tempdir().expect("temp dir");
        assert!(!gitattributes_uses_lfs(dir.path()));
        std::fs::write(dir.path().join(".gitattributes"), "# *.png filter=lfs\n")
            .expect("write attributes");
        assert!(!gitattributes_uses_lfs(dir.path()));
        std::fs::write(
            dir.path().join(".gitattributes"),
            "# comment\n*.png filter=lfs diff=lfs merge=lfs -text\n",
        )
        .expect("write attributes");
        assert!(gitattributes_uses_lfs(dir.path()));
    }
}
