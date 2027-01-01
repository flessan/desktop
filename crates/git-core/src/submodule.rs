//! Git submodule inspection and updates.
//!
//! Mirrors `app/src/lib/git/submodule.ts` from GitHub Desktop: listing submodule
//! status, initializing/updating submodules after checkout or pull, and
//! resetting individual modified submodule paths.

use std::path::Path;

use crate::git_exec::{self, DEFAULT_TIMEOUT, NETWORK_TIMEOUT};
use crate::model::Result;

/// One entry of `git submodule status`.
#[derive(Clone, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub struct SubmoduleEntry {
    /// Object id currently recorded / checked out.
    pub sha: String,
    /// Path relative to the repository root.
    pub path: String,
    /// `git describe` output, if available.
    pub describe: Option<String>,
    pub status: SubmoduleStatus,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub enum SubmoduleStatus {
    #[default]
    Unchanged,
    Uninitialized,
    DifferentCommit,
    MergeConflict,
}

impl SubmoduleStatus {
    fn from_prefix(prefix: char) -> Self {
        match prefix {
            '-' => Self::Uninitialized,
            '+' => Self::DifferentCommit,
            'U' => Self::MergeConflict,
            _ => Self::Unchanged,
        }
    }
}

/// Quick check for a `.gitmodules` file or a `.git/modules` directory (which
/// also covers linked worktrees where modules live in the common git dir).
pub fn has_submodules(repo_path: &Path) -> bool {
    if repo_path.join(".gitmodules").exists() || repo_path.join(".git/modules").exists() {
        return true;
    }
    let commondir = repo_path.join(".git/commondir");
    if let Ok(relative) = std::fs::read_to_string(commondir) {
        let common = repo_path.join(".git").join(relative.trim());
        return common.join("modules").exists();
    }
    false
}

/// List top-level submodules with `git submodule status --`.
///
/// Returns an empty list when the repository has no submodules or when git
/// exits 128 (unparseable submodule state), matching GitHub Desktop.
pub fn list_submodules(repo_path: &Path) -> Result<Vec<SubmoduleEntry>> {
    if !has_submodules(repo_path) {
        return Ok(Vec::new());
    }
    let output =
        git_exec::run_git_allow_fail(repo_path, &["submodule", "status", "--"], DEFAULT_TIMEOUT)?;
    if output.exit_code != 0 {
        return Ok(Vec::new());
    }
    Ok(output
        .stdout_str()
        .lines()
        .filter_map(|line| {
            let mut chars = line.chars();
            let prefix = chars.next()?;
            let rest = chars.as_str().trim();
            let (sha, rest) = rest.split_once(' ')?;
            if sha.len() < 7 || !sha.bytes().all(|b| b.is_ascii_hexdigit()) {
                return None;
            }
            let (path, describe) = if let Some((path, desc)) = rest.rsplit_once(" (") {
                (path, desc.strip_suffix(')').map(str::to_string))
            } else {
                (rest, None)
            };
            Some(SubmoduleEntry {
                sha: sha.to_string(),
                path: path.to_string(),
                describe,
                status: SubmoduleStatus::from_prefix(prefix),
            })
        })
        .collect())
}

/// Initialize and update submodules (`git submodule update --init --recursive`).
///
/// `allow_file_protocol` corresponds to GitHub Desktop's `-c protocol.file.allow=always`
/// option, needed for local `file://` submodule URLs (e.g. tests or offline work).
pub fn update_submodules(repo_path: &Path, allow_file_protocol: bool) -> Result<()> {
    if !has_submodules(repo_path) {
        return Ok(());
    }
    let mut args: Vec<&str> = Vec::new();
    if allow_file_protocol {
        args.extend(["-c", "protocol.file.allow=always"]);
    }
    args.extend(["submodule", "update", "--init", "--recursive"]);
    git_exec::run_git(repo_path, &args, NETWORK_TIMEOUT)?;
    Ok(())
}

/// Reset specific submodule paths to the commits recorded in the index
/// (`git --literal-pathspecs submodule update --recursive --force -- <paths>`).
pub fn reset_submodule_paths(repo_path: &Path, paths: &[String]) -> Result<()> {
    if paths.is_empty() {
        return Ok(());
    }
    let mut args = vec![
        "--literal-pathspecs",
        "submodule",
        "update",
        "--recursive",
        "--force",
        "--",
    ];
    args.extend(paths.iter().map(String::as_str));
    git_exec::run_git(repo_path, &args, DEFAULT_TIMEOUT)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn no_submodules_in_empty_dir() {
        let dir = tempfile::tempdir().expect("temp dir");
        assert!(!has_submodules(dir.path()));
        assert!(list_submodules(dir.path()).expect("list").is_empty());
    }
}
