//! Reflog-derived branch history and automatic branch pruning.
//!
//! Mirrors `app/src/lib/git/reflog.ts` and `app/src/lib/stores/helpers/branch-pruner.ts`
//! from GitHub Desktop: recent branch checkouts populate the branch foldout's
//! "Recent" group, and merged branches that have not been checked out recently
//! are pruned in the background.

use std::collections::{HashMap, HashSet};
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};

use crate::branch_ops::{self, list_worktrees};
use crate::git_exec::{self, DEFAULT_TIMEOUT};
use crate::model::Result;

/// Default number of reflog entries to scan (`git log -g -n 2500` in GitHub Desktop).
pub const REFLOG_LIMIT: u32 = 2500;
/// Default number of recent branches shown in the foldout.
pub const RECENT_BRANCH_LIMIT: usize = 10;
/// Reflog window used by the branch pruner (14 days).
pub const BRANCH_PRUNER_DAYS: i64 = 14;
/// Interval between automatic prune runs (24 hours).
pub const BRANCH_PRUNER_INTERVAL_SECS: i64 = 24 * 60 * 60;

/// Reserved branch names the branch pruner never deletes.
pub const RESERVED_REFS: &[&str] = &[
    "HEAD",
    "main",
    "master",
    "gh-pages",
    "develop",
    "dev",
    "development",
    "trunk",
    "devel",
    "release",
];

/// A branch checkout recorded in `HEAD`'s reflog.
#[derive(Clone, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub struct BranchCheckout {
    pub commit_sha: String,
    pub timestamp: i64,
    pub branch: String,
    /// True when the branch came from a `checkout: moving from ... to ...` entry.
    pub is_reflog_checkout: bool,
}

/// One parsed line of `git (log -g|reflog) --date=unix --pretty='%H %gd %gs'`.
#[derive(Clone, Debug, PartialEq, Eq)]
struct ReflogEntry {
    sha: String,
    timestamp: i64,
    message: String,
}

fn parse_reflog_entry(line: &str, now: i64) -> Option<ReflogEntry> {
    let (sha, rest) = line.split_once(' ')?;
    if sha.len() != 40 || !sha.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    let (selector, message) = rest.split_once(' ')?;
    let raw_ts = selector
        .strip_prefix("HEAD@{")
        .and_then(|s| s.strip_suffix('}'))
        .and_then(|s| s.parse::<i64>().ok());
    let timestamp = raw_ts.filter(|ts| *ts > 0).unwrap_or(now);
    Some(ReflogEntry {
        sha: sha.to_string(),
        timestamp,
        message: message.trim().to_string(),
    })
}

/// Read `HEAD`'s reflog entries in reverse chronological order.
fn reflog_entries(
    repo_path: &Path,
    after: Option<i64>,
    limit: Option<u32>,
) -> Result<Vec<ReflogEntry>> {
    let mut args = vec![
        "log".to_string(),
        "-g".to_string(),
        "--date=unix".to_string(),
        "--pretty=%H %gd %gs".to_string(),
    ];
    if let Some(after) = after {
        args.push(format!("--after={after}"));
    }
    if let Some(limit) = limit {
        args.push("-n".to_string());
        args.push(limit.to_string());
    }
    args.push("HEAD".to_string());
    args.push("--".to_string());
    let refs: Vec<&str> = args.iter().map(String::as_str).collect();
    let output = git_exec::run_git_allow_fail(repo_path, &refs, DEFAULT_TIMEOUT)?;
    if output.exit_code != 0 {
        // A repository with no commits has no reflog yet.
        return Ok(Vec::new());
    }
    let now = unix_now();
    Ok(output
        .stdout_str()
        .lines()
        .filter_map(|line| parse_reflog_entry(line, now))
        .collect())
}

/// Parse a `checkout: moving from X to Y` reflog message.
fn parse_checkout(message: &str) -> Option<(String, String)> {
    let rest = message.strip_prefix("checkout: moving from ")?;
    let (from, to) = rest.split_once(" to ")?;
    if to.contains(" -> ") {
        return None;
    }
    Some((from.trim().to_string(), to.trim().to_string()))
}

/// Branches recently checked out, most recent first, with their checkout timestamps.
///
/// Excludes intermediate branches of renamed branches (`old -> new`) just as
/// GitHub Desktop's `getRecentBranches` does, and deduplicates by branch name.
pub fn get_recent_branches(repo_path: &Path, limit: usize) -> Result<Vec<BranchCheckout>> {
    let entries = reflog_entries(repo_path, None, Some(REFLOG_LIMIT))?;
    // Walk oldest to newest so renamed-branch exclusions accumulate correctly.
    let mut excluded: HashSet<String> = HashSet::new();
    let mut recent: Vec<BranchCheckout> = Vec::new();
    let mut seen: HashSet<String> = HashSet::new();

    for entry in entries.iter().rev() {
        if let Some((from, to)) = parse_checkout(&entry.message) {
            if let Some((old, new)) = from.split_once(" -> ") {
                excluded.insert(old.trim().to_string());
                excluded.insert(new.trim().to_string());
                continue;
            }
            if excluded.contains(&to) {
                continue;
            }
            if seen.insert(to.clone()) {
                recent.push(BranchCheckout {
                    commit_sha: entry.sha.clone(),
                    timestamp: entry.timestamp,
                    branch: to,
                    is_reflog_checkout: true,
                });
            }
        }
    }
    recent.reverse();
    recent.truncate(limit);
    Ok(recent)
}

/// Return the most recent checkout timestamp (unix seconds) for each branch in
/// `HEAD`'s reflog since `after` (unix seconds).
///
/// Uses `git reflog --date=unix --after=<after> --pretty='%H %gd %gs'
/// --grep-reflog=checkout: moving from .* to .*$ --`. An orphaned branch or a
/// repository without commits makes git exit 128; that is treated as "no
/// checkouts" rather than an error.
pub fn get_branch_checkouts(repo_path: &Path, after: i64) -> Result<HashMap<String, i64>> {
    let output = git_exec::run_git_allow_fail(
        repo_path,
        &[
            "reflog",
            "--date=unix",
            &format!("--after={after}"),
            "--pretty=%H %gd %gs",
            "--grep-reflog=checkout: moving from .* to .*$",
            "--",
        ],
        DEFAULT_TIMEOUT,
    )?;
    let mut checkouts = HashMap::new();
    if output.exit_code != 0 {
        return Ok(checkouts);
    }
    let now = unix_now();
    for line in output.stdout_str().lines() {
        let Some(entry) = parse_reflog_entry(line, now) else {
            continue;
        };
        if let Some((_, to)) = parse_checkout(&entry.message) {
            checkouts
                .entry(to)
                .and_modify(|ts: &mut i64| *ts = (*ts).max(entry.timestamp))
                .or_insert(entry.timestamp);
        }
    }
    Ok(checkouts)
}

fn current_branch(repo_path: &Path) -> Result<String> {
    let output = git_exec::run_git(
        repo_path,
        &["symbolic-ref", "--short", "-q", "HEAD"],
        DEFAULT_TIMEOUT,
    )?;
    Ok(output.stdout_str().trim().to_string())
}

fn unix_now() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

/// Result of a branch-pruning pass.
#[derive(Clone, Debug, Default, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub struct PruneResult {
    pub deleted: Vec<String>,
    pub skipped: Vec<String>,
}

/// Delete local branches merged into `default_branch` that have not been
/// checked out within `window_days` days.
///
/// Mirrors GitHub Desktop's `branch-pruner.ts`: never deletes reserved names,
/// the checked-out branch, branches checked out in another worktree, or
/// branches with an existing upstream remote ref.
pub fn prune_merged_branches(
    repo_path: &Path,
    default_branch: &str,
    window_days: i64,
) -> Result<PruneResult> {
    let mut result = PruneResult::default();
    let output = git_exec::run_git_allow_fail(
        repo_path,
        &["branch", "--merged", default_branch, "--format=%(refname)"],
        DEFAULT_TIMEOUT,
    )?;
    if output.exit_code != 0 {
        return Ok(result);
    }
    let merged: Vec<String> = output
        .stdout_str()
        .lines()
        .filter_map(|line| line.strip_prefix("refs/heads/").map(str::to_string))
        .collect();
    if merged.is_empty() {
        return Ok(result);
    }

    let current = current_branch(repo_path).ok().or_else(|| {
        git_exec::get_config(Some(repo_path), "init.defaultBranch")
            .or_else(|| Some("main".to_string()))
    });
    let worktrees = list_worktrees(repo_path).unwrap_or_default();
    let checked_out_elsewhere: HashSet<String> =
        worktrees.into_iter().filter_map(|w| w.branch).collect();
    let cutoff = unix_now() + 1 - window_days.max(0) * 24 * 60 * 60;
    let checkouts = get_branch_checkouts(repo_path, cutoff)?;
    let remote_refs = remote_branch_names(repo_path);

    for branch in merged {
        if RESERVED_REFS.contains(&branch.as_str())
            || current.as_deref() == Some(branch.as_str())
            || checked_out_elsewhere.contains(&branch)
            || remote_refs.contains(&branch)
        {
            continue;
        }
        // A branch never seen in the reflog within the window is old enough to prune;
        // a branch seen more recently is kept.
        if checkouts.contains_key(&branch) {
            result.skipped.push(branch);
            continue;
        }
        match branch_ops::delete_branch(repo_path, &branch, false, false) {
            Ok(()) => result.deleted.push(branch),
            Err(_) => result.skipped.push(branch),
        }
    }
    Ok(result)
}

fn remote_branch_names(repo_path: &Path) -> HashSet<String> {
    let output = git_exec::run_git_allow_fail(
        repo_path,
        &["branch", "-r", "--format=%(refname:short)"],
        DEFAULT_TIMEOUT,
    );
    let Ok(output) = output else {
        return HashSet::new();
    };
    if output.exit_code != 0 {
        return HashSet::new();
    }
    output
        .stdout_str()
        .lines()
        .filter_map(|line| {
            let name = line.trim();
            let name = name.strip_prefix("origin/").unwrap_or(name);
            (!name.ends_with("/HEAD")).then(|| name.to_string())
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_checkout_messages() {
        assert_eq!(
            parse_checkout("checkout: moving from main to feature/a"),
            Some(("main".into(), "feature/a".into()))
        );
        assert_eq!(parse_checkout("commit: something"), None);
        assert_eq!(
            parse_checkout("checkout: moving from old to renamed -> new"),
            None
        );
    }

    #[test]
    fn parses_reflog_lines() {
        let line = "48e385943fc7265f4e4de5832c90cd1404774616 HEAD@{1798769905} checkout: moving from main to feat";
        let entry = parse_reflog_entry(line, 0).expect("valid line");
        assert_eq!(entry.timestamp, 1798769905);
        assert_eq!(entry.sha.len(), 40);
        assert_eq!(
            parse_checkout(&entry.message),
            Some(("main".into(), "feat".into()))
        );
    }
}
