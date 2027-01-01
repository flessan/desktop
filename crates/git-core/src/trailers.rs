//! Commit message trailers and diff conflict-marker checks.
//!
//! Mirrors `app/src/lib/git/interpret-trailers.ts` and `app/src/lib/git/diff-check.ts`
//! from GitHub Desktop.

use std::collections::HashMap;
use std::path::Path;

use crate::git_exec::{self, DEFAULT_TIMEOUT};
use crate::model::Result;

/// A `Token: value` commit message trailer.
#[derive(Clone, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub struct Trailer {
    pub token: String,
    pub value: String,
}

/// Whether a trailer is `Co-Authored-By` (case insensitive), matching
/// GitHub Desktop's `isCoAuthoredByTrailer`.
pub fn is_co_authored_by(trailer: &Trailer) -> bool {
    trailer.token.eq_ignore_ascii_case("co-authored-by")
}

/// Return the trailer separator characters configured in the repository
/// (`trailer.separators`), defaulting to `:`.
pub fn trailer_separators(repo_path: &Path) -> String {
    git_exec::get_config(Some(repo_path), "trailer.separators")
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| ":".to_string())
}

/// Parse unfolded trailer lines using `separators` as candidate token/value delimiters.
pub fn parse_raw_unfolded_trailers(trailers: &str, separators: &str) -> Vec<Trailer> {
    trailers
        .lines()
        .filter_map(|line| {
            for separator in separators.chars() {
                if let Some(ix) = line.find(separator)
                    && ix > 0
                {
                    return Some(Trailer {
                        token: line[..ix].trim().to_string(),
                        value: line[ix + separator.len_utf8()..].trim().to_string(),
                    });
                }
            }
            None
        })
        .collect()
}

/// Extract unfolded commit message trailers via `git interpret-trailers --parse`.
pub fn parse_trailers(repo_path: &Path, commit_message: &str) -> Result<Vec<Trailer>> {
    let output = git_exec::run_git_with_stdin_env(
        repo_path,
        &["interpret-trailers", "--parse"],
        Some(commit_message.as_bytes()),
        &[],
        DEFAULT_TIMEOUT,
    )?;
    let raw = output.stdout_str();
    if raw.trim().is_empty() {
        return Ok(Vec::new());
    }
    Ok(parse_raw_unfolded_trailers(
        &raw,
        &trailer_separators(repo_path),
    ))
}

/// Merge trailers into a commit message via `git interpret-trailers --no-divider`,
/// respecting the repository's trailer configuration.
pub fn merge_trailers(
    repo_path: &Path,
    commit_message: &str,
    trailers: &[Trailer],
    unfold: bool,
) -> Result<String> {
    let mut args = vec!["interpret-trailers".to_string(), "--no-divider".to_string()];
    if unfold {
        args.push("--unfold".to_string());
    }
    for trailer in trailers {
        args.push("--trailer".to_string());
        args.push(format!("{}={}", trailer.token, trailer.value));
    }
    let refs: Vec<&str> = args.iter().map(String::as_str).collect();
    let output = git_exec::run_git_with_stdin_env(
        repo_path,
        &refs,
        Some(commit_message.as_bytes()),
        &[],
        DEFAULT_TIMEOUT,
    )?;
    Ok(output.stdout_str().to_string())
}

/// Return paths with leftover conflict markers and their marker counts, using
/// `git diff --check` (exit code 2 is expected when markers are found).
pub fn get_files_with_conflict_markers(repo_path: &Path) -> Result<HashMap<String, usize>> {
    let output = git_exec::run_git_allow_fail(repo_path, &["diff", "--check"], DEFAULT_TIMEOUT)?;
    let mut files = HashMap::new();
    if output.exit_code != 0 && output.exit_code != 2 {
        return Ok(files);
    }
    for line in output.stdout_str().lines() {
        if line.contains("leftover conflict marker")
            && let Some((path, _)) = line.split_once(':')
        {
            *files.entry(path.to_string()).or_insert(0) += 1;
        }
    }
    Ok(files)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_unfolded_trailers() {
        let parsed = parse_raw_unfolded_trailers(
            "Co-Authored-By: Alice <a@b.c>\nSigned-off-by: Bob <b@b.c>",
            ":",
        );
        assert_eq!(parsed.len(), 2);
        assert!(is_co_authored_by(&parsed[0]));
        assert_eq!(parsed[0].value, "Alice <a@b.c>");
        assert!(!is_co_authored_by(&parsed[1]));
    }

    #[test]
    fn parses_trailers_with_custom_separator() {
        let parsed = parse_raw_unfolded_trailers("Reviewed-by=Carol", ":= ");
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].token, "Reviewed-by");
        assert_eq!(parsed[0].value, "Carol");
    }
}
