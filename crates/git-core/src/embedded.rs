//! Embedded libgit2 backend used by the Android frontend.
//!
//! The desktop crate continues to use `git_exec`. This module is compiled only when the
//! `embedded-git` feature is enabled and exposes a versioned JSON contract to the small JNI
//! adapter in `graft-android`. No Git command is duplicated in Kotlin.

use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use git2::build::{CheckoutBuilder, RepoBuilder};
use git2::{
    AutotagOption, Branch, BranchType, Cred, Diff, DiffFormat, DiffOptions, FetchOptions,
    FetchPrune, IndexAddOption, RemoteCallbacks, Repository, RepositoryInitOptions,
    RepositoryState, ResetType, Signature, Sort, Status, StatusOptions, WorktreeAddOptions,
    WorktreePruneOptions,
};
use serde::Deserialize;
use serde_json::{Value, json};

pub const PROTOCOL_VERSION: u32 = 1;
const MAX_DIFF_LINES: usize = 2_000;
const MAX_IMAGE_BYTES: usize = 1_048_576;
const NETWORK_TIMEOUT: Duration = Duration::from_secs(300);

/// Cooperative cancellation shared by JNI and libgit2 transfer callbacks.
#[derive(Debug)]
pub struct OperationControl {
    cancelled: AtomicBool,
    deadline: Instant,
}

impl OperationControl {
    pub fn new(timeout: Duration) -> Self {
        Self {
            cancelled: AtomicBool::new(false),
            deadline: Instant::now() + timeout,
        }
    }

    pub fn cancel(&self) {
        self.cancelled.store(true, Ordering::SeqCst);
    }

    pub fn check(&self) -> Result<(), String> {
        if self.cancelled.load(Ordering::SeqCst) {
            return Err("The operation was cancelled".to_string());
        }
        if Instant::now() >= self.deadline {
            return Err("The operation timed out".to_string());
        }
        Ok(())
    }
}

#[derive(Clone, Copy, Debug, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
enum Operation {
    Init,
    Open,
    Clone,
    Snapshot,
    Stage,
    StageAll,
    Commit,
    CreateBranch,
    SwitchBranch,
    RenameBranch,
    DeleteBranch,
    History,
    Diff,
    CommitDiff,
    CommitFiles,
    Fetch,
    Pull,
    Push,
    Worktrees,
    CreateWorktree,
    DeleteWorktree,
    Merge,
    Rebase,
    ContinueOperation,
    AbortOperation,
}

impl Default for Operation {
    fn default() -> Self {
        Self::Snapshot
    }
}

/// One request envelope. Unknown fields are rejected so a newer client cannot silently
/// change the meaning of an existing operation.
#[derive(Debug, Deserialize)]
#[serde(default, rename_all = "camelCase", deny_unknown_fields)]
struct NativeRequest {
    version: u32,
    operation: Operation,
    path: String,
    file: String,
    url: String,
    destination: String,
    default_branch: String,
    message: String,
    author_name: String,
    author_email: String,
    branch: String,
    sha: String,
    start_point: String,
    old_name: String,
    new_name: String,
    worktree_path: String,
    token: String,
    strategy: String,
    staged: bool,
    force: bool,
    prune: bool,
    push_tags: bool,
    create_branch: bool,
    context_lines: u32,
    limit: usize,
}

impl Default for NativeRequest {
    fn default() -> Self {
        Self {
            version: PROTOCOL_VERSION,
            operation: Operation::Snapshot,
            path: String::new(),
            file: String::new(),
            url: String::new(),
            destination: String::new(),
            default_branch: "main".to_string(),
            message: String::new(),
            author_name: String::new(),
            author_email: String::new(),
            branch: String::new(),
            sha: String::new(),
            start_point: String::new(),
            old_name: String::new(),
            new_name: String::new(),
            worktree_path: String::new(),
            token: String::new(),
            strategy: "merge".to_string(),
            staged: false,
            force: false,
            prune: true,
            push_tags: false,
            create_branch: false,
            context_lines: 3,
            limit: 100,
        }
    }
}

/// Execute one request and return only a success/error envelope. Tokens are never serialized
/// into a response, including error responses.
pub fn execute(request_json: &str) -> String {
    execute_with_control(request_json, &OperationControl::new(NETWORK_TIMEOUT))
}

pub fn execute_with_control(request_json: &str, control: &OperationControl) -> String {
    let request = match serde_json::from_str::<NativeRequest>(request_json) {
        Ok(request) => request,
        Err(error) => {
            tracing::debug!(?error, "rejected native request");
            return failure("Invalid native request", None);
        }
    };
    if request.version != PROTOCOL_VERSION {
        return failure("Unsupported native protocol version", None);
    }
    let token = request.token.clone();
    let result = dispatch(&request, control)
        .and_then(|value| {
            control.check()?;
            Ok(value)
        })
        .map_err(|error| {
            tracing::debug!(error = %redact(&error, &token), "native operation failed");
            redact(&error, &token)
        });
    match result {
        Ok(value) => json!({
            "version": PROTOCOL_VERSION,
            "ok": true,
            "result": value,
        })
        .to_string(),
        Err(error) => failure(&error, Some(&token)),
    }
}

fn failure(message: &str, token: Option<&str>) -> String {
    let message = token.map_or_else(|| message.to_string(), |token| redact(message, token));
    json!({
        "version": PROTOCOL_VERSION,
        "ok": false,
        "error": message,
    })
    .to_string()
}

fn redact(message: &str, token: &str) -> String {
    if token.is_empty() {
        message.to_string()
    } else {
        message.replace(token, "<redacted>")
    }
}

fn dispatch(request: &NativeRequest, control: &OperationControl) -> Result<Value, String> {
    control.check()?;
    match request.operation {
        Operation::Init => {
            let repository = init_repository(request)?;
            Ok(repository_json(&repository)?)
        }
        Operation::Open => {
            let repository = open_repository(&request.path)?;
            Ok(repository_json(&repository)?)
        }
        Operation::Clone => {
            let repository = clone_repository(request, control)?;
            Ok(repository_json(&repository)?)
        }
        Operation::Snapshot => {
            let repository = open_repository(&request.path)?;
            snapshot_json(&repository)
        }
        Operation::Stage => {
            let repository = open_repository(&request.path)?;
            stage_file(&repository, &request.file, request.staged)?;
            Ok(json!({}))
        }
        Operation::StageAll => {
            let repository = open_repository(&request.path)?;
            stage_all(&repository, request.staged)?;
            Ok(json!({}))
        }
        Operation::Commit => {
            let repository = open_repository(&request.path)?;
            let commit = commit_repository(request, &repository)?;
            Ok(commit_json(&commit)?)
        }
        Operation::CreateBranch => {
            let repository = open_repository(&request.path)?;
            create_branch(&repository, &request.branch, nonempty(&request.start_point))?;
            Ok(json!({}))
        }
        Operation::SwitchBranch => {
            let repository = open_repository(&request.path)?;
            checkout_branch(&repository, &request.branch)?;
            Ok(json!({}))
        }
        Operation::RenameBranch => {
            let repository = open_repository(&request.path)?;
            let mut branch = repository
                .find_branch(&request.old_name, BranchType::Local)
                .map_err(git_error)?;
            validate_branch_name(&request.new_name)?;
            branch.rename(&request.new_name, false).map_err(git_error)?;
            Ok(json!({}))
        }
        Operation::DeleteBranch => {
            let repository = open_repository(&request.path)?;
            delete_branch(&repository, &request.branch, request.force)?;
            Ok(json!({}))
        }
        Operation::History => {
            let repository = open_repository(&request.path)?;
            history_json(&repository, request.limit)
        }
        Operation::Diff => {
            let repository = open_repository(&request.path)?;
            working_diff_json(
                &repository,
                &request.file,
                request.staged,
                request.context_lines,
            )
        }
        Operation::CommitDiff => {
            let repository = open_repository(&request.path)?;
            commit_diff_json(
                &repository,
                &request.sha,
                &request.file,
                request.context_lines,
            )
        }
        Operation::CommitFiles => {
            let repository = open_repository(&request.path)?;
            commit_files_json(&repository, &request.sha)
        }
        Operation::Fetch => {
            let repository = open_repository(&request.path)?;
            fetch_repository(&repository, &request.token, request.prune, control)?;
            Ok(json!({}))
        }
        Operation::Pull => {
            let repository = open_repository(&request.path)?;
            pull_repository(&repository, request, control)?;
            Ok(json!({}))
        }
        Operation::Push => {
            let repository = open_repository(&request.path)?;
            push_repository(&repository, &request.token, request.push_tags, control)?;
            Ok(json!({}))
        }
        Operation::Worktrees => {
            let repository = open_repository(&request.path)?;
            worktrees_json(&repository)
        }
        Operation::CreateWorktree => {
            let repository = open_repository(&request.path)?;
            create_worktree(&repository, request)?;
            Ok(json!({}))
        }
        Operation::DeleteWorktree => {
            let repository = open_repository(&request.path)?;
            delete_worktree(&repository, &request.branch, request.force)?;
            Ok(json!({}))
        }
        Operation::Merge => {
            let repository = open_repository(&request.path)?;
            merge_branch(&repository, &request.branch)?;
            Ok(json!({}))
        }
        Operation::Rebase => {
            let repository = open_repository(&request.path)?;
            rebase_branch(&repository, &request.branch)?;
            Ok(json!({}))
        }
        Operation::ContinueOperation => {
            let repository = open_repository(&request.path)?;
            continue_operation(&repository, request)?;
            Ok(json!({}))
        }
        Operation::AbortOperation => {
            let repository = open_repository(&request.path)?;
            abort_operation(&repository, request)?;
            Ok(json!({}))
        }
    }
}

fn git_error(error: git2::Error) -> String {
    error.message().to_string()
}

fn io_error(error: std::io::Error) -> String {
    error.to_string()
}

fn nonempty(value: &str) -> Option<&str> {
    let value = value.trim();
    (!value.is_empty()).then_some(value)
}

fn required(value: &str, label: &str) -> Result<String, String> {
    nonempty(value)
        .map(str::to_string)
        .ok_or_else(|| format!("{label} is required"))
}

fn open_repository(input: &str) -> Result<Repository, String> {
    let path = PathBuf::from(required(input, "Repository path")?);
    Repository::discover(path).map_err(git_error)
}

fn init_repository(request: &NativeRequest) -> Result<Repository, String> {
    let path = PathBuf::from(required(&request.destination, "Repository folder")?);
    if path.join(".git").exists() {
        return Err("A Git repository already exists at this folder".to_string());
    }
    std::fs::create_dir_all(&path).map_err(io_error)?;
    let branch = required(&request.default_branch, "Default branch")?;
    if branch.chars().any(char::is_whitespace) {
        return Err("Default branch name cannot contain whitespace".to_string());
    }
    let mut options = RepositoryInitOptions::new();
    options.initial_head(&branch);
    Repository::init_opts(path, &options).map_err(git_error)
}

fn clone_repository(
    request: &NativeRequest,
    control: &OperationControl,
) -> Result<Repository, String> {
    let url = required(&request.url, "Repository URL")?;
    validate_remote_url(&url)?;
    let destination = PathBuf::from(required(&request.destination, "Destination folder")?);
    if destination.exists() && destination.read_dir().map_err(io_error)?.next().is_some() {
        return Err("Clone destination is not empty".to_string());
    }
    if let Some(parent) = destination.parent() {
        std::fs::create_dir_all(parent).map_err(io_error)?;
    }
    let callbacks = remote_callbacks(control, &request.token);
    let mut fetch = FetchOptions::new();
    fetch
        .remote_callbacks(callbacks)
        .prune(if request.prune {
            FetchPrune::On
        } else {
            FetchPrune::Off
        })
        .download_tags(AutotagOption::Auto);
    let mut builder = RepoBuilder::new();
    builder.fetch_options(fetch);
    let result = builder.clone(&url, &destination);
    control.check()?;
    result.map_err(git_error)
}

fn validate_remote_url(url: &str) -> Result<(), String> {
    if url.starts_with("file://") {
        return Ok(());
    }
    let rest = url
        .strip_prefix("https://")
        .ok_or_else(|| "Only HTTPS and local file remotes are supported".to_string())?;
    let authority = rest.split('/').next().unwrap_or_default();
    if authority.is_empty() || authority.contains('@') {
        return Err("Remote URL must be valid and cannot contain embedded credentials".to_string());
    }
    Ok(())
}

fn relative_path(input: &str) -> Result<String, String> {
    let path = Path::new(input.trim());
    if input.trim().is_empty() || path.is_absolute() {
        return Err("Invalid repository-relative path".to_string());
    }
    if path.components().any(|component| {
        matches!(
            component,
            Component::ParentDir | Component::RootDir | Component::Prefix(_)
        )
    }) {
        return Err("Path escapes the repository".to_string());
    }
    let normalized = path
        .components()
        .map(|component| component.as_os_str().to_string_lossy())
        .collect::<Vec<_>>()
        .join("/");
    if normalized.is_empty() || normalized == "." {
        return Err("Invalid repository-relative path".to_string());
    }
    Ok(normalized)
}

fn workdir(repository: &Repository) -> Result<PathBuf, String> {
    let path = repository
        .workdir()
        .ok_or_else(|| "This operation requires a non-bare repository".to_string())?;
    path.canonicalize().map_err(io_error)
}

fn repository_path(repository: &Repository) -> Result<PathBuf, String> {
    workdir(repository).or_else(|_| repository.path().canonicalize().map_err(io_error))
}

fn current_branch(repository: &Repository) -> Option<String> {
    if let Ok(head) = repository.head() {
        return head
            .is_branch()
            .then(|| head.shorthand().map(str::to_string))
            .flatten();
    }
    repository
        .find_reference("HEAD")
        .ok()?
        .symbolic_target()?
        .strip_prefix("refs/heads/")
        .map(str::to_string)
}

fn head_commit(repository: &Repository) -> Option<git2::Commit<'_>> {
    repository.head().ok()?.peel_to_commit().ok()
}

fn repository_json(repository: &Repository) -> Result<Value, String> {
    let path = repository_path(repository)?;
    let remote = repository
        .config()
        .ok()
        .and_then(|config| config.get_string("remote.origin.url").ok());
    Ok(json!({
        "id": path.to_string_lossy(),
        "path": path.to_string_lossy(),
        "name": path.file_name().map(|name| name.to_string_lossy()).unwrap_or_default(),
        "branch": current_branch(repository),
        "remoteUrl": remote,
        "lastOpened": std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default()
            .as_millis() as i64,
    }))
}

fn snapshot_json(repository: &Repository) -> Result<Value, String> {
    Ok(json!({
        "repository": repository_json(repository)?,
        "changes": changes_json(repository)?,
        "branches": branches_json(repository)?,
        "commits": history_json(repository, 100)?.get("commits").cloned().unwrap_or_else(|| json!([])),
        "worktrees": worktrees_json(repository)?
            .get("worktrees")
            .cloned()
            .unwrap_or_else(|| json!([])),
        "operation": operation_json(repository),
    }))
}

fn operation_json(repository: &Repository) -> Value {
    let kind = match repository.state() {
        RepositoryState::Clean => "none",
        RepositoryState::Merge => "merging",
        RepositoryState::Rebase
        | RepositoryState::RebaseInteractive
        | RepositoryState::RebaseMerge => "rebasing",
        RepositoryState::CherryPick | RepositoryState::CherryPickSequence => "cherry_picking",
        RepositoryState::Revert | RepositoryState::RevertSequence => "reverting",
        RepositoryState::Bisect => "bisecting",
        _ => "other",
    };
    json!({ "kind": kind })
}

fn changes_json(repository: &Repository) -> Result<Vec<Value>, String> {
    let mut options = StatusOptions::new();
    options.include_untracked(true).recurse_untracked_dirs(true);
    let statuses = repository.statuses(Some(&mut options)).map_err(git_error)?;
    let mut result = Vec::new();
    for entry in statuses.iter() {
        let status = entry.status();
        if status.is_empty() || status.contains(Status::IGNORED) {
            continue;
        }
        let path = entry
            .path()
            .ok_or_else(|| "Repository contains a non-UTF-8 path".to_string())?
            .to_string();
        let conflicted = status.contains(Status::CONFLICTED);
        let index = if conflicted {
            '!'
        } else if status.intersects(
            Status::INDEX_NEW
                | Status::INDEX_MODIFIED
                | Status::INDEX_DELETED
                | Status::INDEX_RENAMED
                | Status::INDEX_TYPECHANGE,
        ) {
            if status.contains(Status::INDEX_NEW) {
                'A'
            } else if status.contains(Status::INDEX_DELETED) {
                'D'
            } else if status.contains(Status::INDEX_RENAMED) {
                'R'
            } else {
                'M'
            }
        } else {
            ' '
        };
        let working = if conflicted {
            '!'
        } else if status.contains(Status::WT_NEW) {
            '?'
        } else if status.contains(Status::WT_DELETED) {
            'D'
        } else if status
            .intersects(Status::WT_MODIFIED | Status::WT_RENAMED | Status::WT_TYPECHANGE)
        {
            'M'
        } else {
            ' '
        };
        result.push(json!({
            "path": path,
            "indexStatus": index.to_string(),
            "workingTreeStatus": working.to_string(),
        }));
    }
    result.sort_by(|left, right| left["path"].as_str().cmp(&right["path"].as_str()));
    Ok(result)
}

fn branches_json(repository: &Repository) -> Result<Vec<Value>, String> {
    let current = current_branch(repository);
    let mut result = Vec::new();
    for branch in repository.branches(None).map_err(git_error)? {
        let branch = branch.map_err(git_error)?.0;
        let Some(name) = branch.name().map_err(git_error)? else {
            continue;
        };
        let full_name = branch
            .get()
            .name()
            .ok_or_else(|| "Repository contains a non-UTF-8 reference".to_string())?
            .to_string();
        let remote = branch
            .get()
            .name()
            .is_some_and(|name| name.starts_with("refs/remotes/"));
        result.push(json!({
            "name": name,
            "fullName": full_name,
            "current": !remote && current.as_deref() == Some(name),
            "remote": remote,
        }));
    }
    result.sort_by(|left, right| {
        left["remote"]
            .as_bool()
            .cmp(&right["remote"].as_bool())
            .then(left["name"].as_str().cmp(&right["name"].as_str()))
    });
    Ok(result)
}

fn commit_json(commit: &git2::Commit<'_>) -> Result<Value, String> {
    let sha = commit.id().to_string();
    let author = commit.author();
    Ok(json!({
        "sha": sha,
        "shortSha": sha.chars().take(7).collect::<String>(),
        "summary": commit.summary().unwrap_or_default(),
        "author": author.name().unwrap_or_default(),
        "timestamp": author.when().seconds() * 1000,
        "body": commit.body().unwrap_or_default(),
        "parents": commit.parent_ids().map(|id| id.to_string()).collect::<Vec<_>>(),
    }))
}

fn history_json(repository: &Repository, limit: usize) -> Result<Value, String> {
    let Some(head) = head_commit(repository) else {
        return Ok(json!({ "commits": [] }));
    };
    let mut walk = repository.revwalk().map_err(git_error)?;
    walk.set_sorting(Sort::TOPOLOGICAL | Sort::TIME)
        .map_err(git_error)?;
    walk.push(head.id()).map_err(git_error)?;
    let limit = limit.clamp(1, 500);
    let mut commits = Vec::new();
    for item in walk {
        let oid = item.map_err(git_error)?;
        let commit = repository.find_commit(oid).map_err(git_error)?;
        commits.push(commit_json(&commit)?);
        if commits.len() >= limit {
            break;
        }
    }
    Ok(json!({ "commits": commits }))
}

fn validate_branch_name(name: &str) -> Result<(), String> {
    let name = required(name, "Branch name")?;
    if !Branch::name_is_valid(&name).map_err(git_error)? {
        return Err("Branch name is invalid".to_string());
    }
    Ok(())
}

fn resolve_commit<'repo>(
    repository: &'repo Repository,
    revision: &str,
) -> Result<git2::Commit<'repo>, String> {
    let revision = required(revision, "Commit or branch")?;
    repository
        .revparse_single(&revision)
        .and_then(|object| object.peel_to_commit())
        .map_err(git_error)
}

fn create_branch(
    repository: &Repository,
    name: &str,
    start_point: Option<&str>,
) -> Result<(), String> {
    validate_branch_name(name)?;
    let commit = match start_point {
        Some(start) => resolve_commit(repository, start)?,
        None => head_commit(repository)
            .ok_or_else(|| "Cannot create a branch before the first commit".to_string())?,
    };
    repository.branch(name, &commit, false).map_err(git_error)?;
    Ok(())
}

fn checkout_branch(repository: &Repository, name: &str) -> Result<(), String> {
    validate_branch_name(name)?;
    repository
        .find_branch(name, BranchType::Local)
        .map_err(git_error)?;
    repository
        .set_head(&format!("refs/heads/{name}"))
        .map_err(git_error)?;
    let mut checkout = CheckoutBuilder::new();
    repository
        .checkout_head(Some(&mut checkout))
        .map_err(git_error)
}

fn delete_branch(repository: &Repository, name: &str, force: bool) -> Result<(), String> {
    if current_branch(repository).as_deref() == Some(name) {
        return Err("Switch branches before deleting the current branch".to_string());
    }
    let mut branch = repository
        .find_branch(name, BranchType::Local)
        .map_err(git_error)?;
    if !force {
        let branch_commit = branch.get().peel_to_commit().map_err(git_error)?;
        let head =
            head_commit(repository).ok_or_else(|| "Repository has no HEAD commit".to_string())?;
        let merged = branch_commit.id() == head.id()
            || repository
                .graph_descendant_of(head.id(), branch_commit.id())
                .map_err(git_error)?;
        if !merged {
            return Err(
                "Branch is not fully merged; confirmation and force are required".to_string(),
            );
        }
    }
    branch.delete().map_err(git_error)
}

fn stage_file(repository: &Repository, file: &str, staged: bool) -> Result<(), String> {
    let relative = relative_path(file)?;
    if !staged {
        if let Some(head) = head_commit(repository) {
            let object = head.into_object();
            repository
                .reset_default(Some(&object), [relative.as_str()])
                .map_err(git_error)?;
        } else {
            repository
                .reset_default(None, [relative.as_str()])
                .map_err(git_error)?;
        }
        // `reset_default` updates the repository index. Reopen it before writing so an
        // older Index handle cannot overwrite the reset with stale entries.
        return repository
            .index()
            .and_then(|mut index| index.write())
            .map_err(git_error);
    }

    let path = workdir(repository)?.join(&relative);
    let mut index = repository.index().map_err(git_error)?;
    if path.exists() {
        index.add_path(Path::new(&relative)).map_err(git_error)?;
    } else {
        index.remove_path(Path::new(&relative)).map_err(git_error)?;
    }
    index.write().map_err(git_error)
}

fn stage_all(repository: &Repository, staged: bool) -> Result<(), String> {
    let mut index = repository.index().map_err(git_error)?;
    if staged {
        index
            .add_all(["*"], IndexAddOption::DEFAULT, None)
            .map_err(git_error)?;
        index.update_all(["*"], None).map_err(git_error)?;
    } else if let Some(head) = head_commit(repository) {
        let tree = head.tree().map_err(git_error)?;
        index.read_tree(&tree).map_err(git_error)?;
    } else {
        index.clear().map_err(git_error)?;
    }
    index.write().map_err(git_error)
}

fn identity(
    repository: &Repository,
    name: &str,
    email: &str,
) -> Result<Signature<'static>, String> {
    let config = repository.config().map_err(git_error)?;
    let configured_name = config.get_string("user.name").ok();
    let configured_email = config.get_string("user.email").ok();
    let name = nonempty(name)
        .map(str::to_string)
        .or(configured_name)
        .unwrap_or_else(|| "Android User".to_string());
    let email = nonempty(email)
        .map(str::to_string)
        .or(configured_email)
        .unwrap_or_else(|| "android@localhost".to_string());
    Signature::now(&name, &email).map_err(git_error)
}

fn commit_repository<'repo>(
    request: &NativeRequest,
    repository: &'repo Repository,
) -> Result<git2::Commit<'repo>, String> {
    let message = required(&request.message, "Commit message")?;
    let mut index = repository.index().map_err(git_error)?;
    if index.has_conflicts() {
        return Err("Resolve merge conflicts before committing".to_string());
    }
    index.write().map_err(git_error)?;
    let tree_id = index.write_tree().map_err(git_error)?;
    let tree = repository.find_tree(tree_id).map_err(git_error)?;
    let head = head_commit(repository);
    if let Some(head) = &head {
        if head.tree_id() == tree_id {
            return Err("There are no staged changes to commit".to_string());
        }
    }
    let signature = identity(repository, &request.author_name, &request.author_email)?;
    let parents = head.iter().collect::<Vec<_>>();
    let oid = repository
        .commit(
            Some("HEAD"),
            &signature,
            &signature,
            &message,
            &tree,
            &parents,
        )
        .map_err(git_error)?;
    repository.find_commit(oid).map_err(git_error)
}

fn diff_options(file: &str, context_lines: u32, untracked: bool) -> Result<DiffOptions, String> {
    let mut options = DiffOptions::new();
    options.context_lines(context_lines.min(20));
    if untracked {
        options
            .include_untracked(true)
            .recurse_untracked_dirs(true)
            .show_untracked_content(true);
    }
    options.pathspec(relative_path(file)?);
    Ok(options)
}

fn working_diff_json(
    repository: &Repository,
    file: &str,
    staged: bool,
    context_lines: u32,
) -> Result<Value, String> {
    let relative = relative_path(file)?;
    let index = repository.index().map_err(git_error)?;
    let head_tree = head_commit(repository).and_then(|commit| commit.tree().ok());
    let mut options = diff_options(&relative, context_lines, !staged)?;
    let diff = if staged {
        repository
            .diff_tree_to_index(head_tree.as_ref(), Some(&index), Some(&mut options))
            .map_err(git_error)?
    } else {
        repository
            .diff_index_to_workdir(Some(&index), Some(&mut options))
            .map_err(git_error)?
    };
    diff_json(repository, &relative, diff, None)
}

fn commit_diff_json(
    repository: &Repository,
    sha: &str,
    file: &str,
    context_lines: u32,
) -> Result<Value, String> {
    let relative = relative_path(file)?;
    let commit = resolve_commit(repository, sha)?;
    let new_tree = commit.tree().map_err(git_error)?;
    let old_tree = if commit.parent_count() > 0 {
        Some(
            commit
                .parent(0)
                .map_err(git_error)?
                .tree()
                .map_err(git_error)?,
        )
    } else {
        None
    };
    let mut options = diff_options(&relative, context_lines, false)?;
    let diff = repository
        .diff_tree_to_tree(old_tree.as_ref(), Some(&new_tree), Some(&mut options))
        .map_err(git_error)?;
    diff_json(repository, &relative, diff, Some((sha, &relative)))
}

fn commit_files_json(repository: &Repository, sha: &str) -> Result<Value, String> {
    let commit = resolve_commit(repository, sha)?;
    let new_tree = commit.tree().map_err(git_error)?;
    let old_tree = if commit.parent_count() > 0 {
        Some(
            commit
                .parent(0)
                .map_err(git_error)?
                .tree()
                .map_err(git_error)?,
        )
    } else {
        None
    };
    let diff = repository
        .diff_tree_to_tree(old_tree.as_ref(), Some(&new_tree), None)
        .map_err(git_error)?;
    let mut files = Vec::new();
    for delta in diff.deltas() {
        let path = delta
            .new_file()
            .path()
            .or_else(|| delta.old_file().path())
            .ok_or_else(|| "Commit contains a non-UTF-8 path".to_string())?
            .to_string_lossy()
            .into_owned();
        let status = match delta.status() {
            git2::Delta::Added | git2::Delta::Untracked => 'A',
            git2::Delta::Deleted => 'D',
            git2::Delta::Renamed => 'R',
            git2::Delta::Copied => 'C',
            git2::Delta::Conflicted => '!',
            _ => 'M',
        };
        files.push(json!({
            "path": path,
            "indexStatus": status.to_string(),
            "workingTreeStatus": " ",
        }));
    }
    Ok(json!({ "files": files }))
}

fn diff_json(
    repository: &Repository,
    path: &str,
    diff: Diff<'_>,
    commit: Option<(&str, &str)>,
) -> Result<Value, String> {
    let mut lines = Vec::new();
    let mut additions = 0u32;
    let mut deletions = 0u32;
    let mut overflow = false;
    diff.print(DiffFormat::Patch, |_delta, _hunk, line| {
        let origin = line.origin();
        let kind = match origin {
            '+' => {
                additions += 1;
                Some("ADDED")
            }
            '-' => {
                deletions += 1;
                Some("REMOVED")
            }
            ' ' => Some("CONTEXT"),
            'H' => Some("HEADER"),
            _ => None,
        };
        if let Some(kind) = kind {
            if lines.len() >= MAX_DIFF_LINES {
                overflow = true;
            } else {
                let text = String::from_utf8_lossy(line.content())
                    .trim_end_matches(&['\r', '\n'][..])
                    .to_string();
                lines.push(json!({
                    "kind": kind,
                    "oldLine": line.old_lineno(),
                    "newLine": line.new_lineno(),
                    "text": text,
                }));
            }
        }
        true
    })
    .map_err(git_error)?;
    let image = image_preview(repository, path, commit)?;
    Ok(json!({
        "path": path,
        "lines": lines,
        "additions": additions,
        "deletions": deletions,
        "truncated": overflow,
        "imageBase64": image,
    }))
}

fn image_preview(
    repository: &Repository,
    path: &str,
    commit: Option<(&str, &str)>,
) -> Result<Option<String>, String> {
    let lower = path.to_ascii_lowercase();
    if ![".png", ".jpg", ".jpeg", ".gif", ".webp"]
        .iter()
        .any(|extension| lower.ends_with(extension))
    {
        return Ok(None);
    }
    let bytes = if let Some((sha, path)) = commit {
        let spec = format!("{sha}:{path}");
        let Ok(object) = repository.revparse_single(&spec) else {
            return Ok(None);
        };
        let Ok(blob) = object.peel_to_blob() else {
            return Ok(None);
        };
        blob.content().to_vec()
    } else {
        let Ok(bytes) = std::fs::read(workdir(repository)?.join(path)) else {
            return Ok(None);
        };
        bytes
    };
    if bytes.len() > MAX_IMAGE_BYTES {
        return Ok(None);
    }
    Ok(Some(base64_encode(&bytes)))
}

fn base64_encode(bytes: &[u8]) -> String {
    const ALPHABET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut output = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for chunk in bytes.chunks(3) {
        let a = chunk[0] as u32;
        let b = chunk.get(1).copied().unwrap_or(0) as u32;
        let c = chunk.get(2).copied().unwrap_or(0) as u32;
        let value = (a << 16) | (b << 8) | c;
        output.push(ALPHABET[((value >> 18) & 63) as usize] as char);
        output.push(ALPHABET[((value >> 12) & 63) as usize] as char);
        output.push(if chunk.len() > 1 {
            ALPHABET[((value >> 6) & 63) as usize] as char
        } else {
            '='
        });
        output.push(if chunk.len() > 2 {
            ALPHABET[(value & 63) as usize] as char
        } else {
            '='
        });
    }
    output
}

fn worktrees_json(repository: &Repository) -> Result<Value, String> {
    let main_path = repository_path(repository)?;
    let mut result = vec![json!({
        "path": main_path.to_string_lossy(),
        "name": main_path.file_name().map(|name| name.to_string_lossy()).unwrap_or_default(),
        "branch": current_branch(repository),
        "isMain": true,
    })];
    for name in repository.worktrees().map_err(git_error)?.iter().flatten() {
        let Ok(worktree) = repository.find_worktree(name) else {
            continue;
        };
        let path = worktree
            .path()
            .canonicalize()
            .unwrap_or_else(|_| worktree.path().to_path_buf());
        if path == main_path {
            continue;
        }
        let branch = Repository::open(&path)
            .ok()
            .and_then(|linked| current_branch(&linked));
        result.push(json!({
            "path": path.to_string_lossy(),
            "name": path.file_name().map(|name| name.to_string_lossy()).unwrap_or_else(|| name.into()),
            "branch": branch,
            "isMain": false,
        }));
    }
    Ok(json!({ "worktrees": result }))
}

fn create_worktree(repository: &Repository, request: &NativeRequest) -> Result<(), String> {
    let destination = PathBuf::from(required(&request.worktree_path, "Worktree folder")?);
    let branch = required(&request.branch, "Branch name")?;
    validate_branch_name(&branch)?;
    if request.create_branch {
        create_branch(repository, &branch, nonempty(&request.start_point))?;
    }
    let reference = repository
        .find_reference(&format!("refs/heads/{branch}"))
        .map_err(git_error)?;
    let name = destination
        .file_name()
        .map(|name| name.to_string_lossy().into_owned())
        .ok_or_else(|| "Worktree folder must have a name".to_string())?;
    let mut options = WorktreeAddOptions::new();
    options.reference(Some(&reference));
    repository
        .worktree(&name, &destination, Some(&mut options))
        .map_err(git_error)?;
    Ok(())
}

fn delete_worktree(repository: &Repository, name: &str, force: bool) -> Result<(), String> {
    let worktree = repository.find_worktree(name).map_err(git_error)?;
    let mut options = WorktreePruneOptions::new();
    options.working_tree(force);
    worktree.prune(Some(&mut options)).map_err(git_error)
}

fn credential(
    control: &OperationControl,
    username: Option<&str>,
    token: &str,
) -> Result<Cred, String> {
    control.check()?;
    if token.is_empty() {
        return Err("Authentication is required for this remote".to_string());
    }
    Cred::userpass_plaintext(username.unwrap_or("x-access-token"), token).map_err(git_error)
}

fn remote_callbacks<'a>(control: &'a OperationControl, token: &'a str) -> RemoteCallbacks<'a> {
    let mut callbacks = RemoteCallbacks::new();
    callbacks.credentials(move |_url, username, _allowed| {
        credential(control, username, token).map_err(|error| git2::Error::from_str(&error))
    });
    callbacks.transfer_progress(move |_progress| control.check().is_ok());
    callbacks.sideband_progress(move |_message| control.check().is_ok());
    callbacks.push_update_reference(|_reference, status| {
        if let Some(status) = status {
            Err(git2::Error::from_str(&format!(
                "Push was rejected: {status}"
            )))
        } else {
            Ok(())
        }
    });
    callbacks
}

fn fetch_repository(
    repository: &Repository,
    token: &str,
    prune: bool,
    control: &OperationControl,
) -> Result<(), String> {
    control.check()?;
    let mut remote = repository.find_remote("origin").map_err(git_error)?;
    let callbacks = remote_callbacks(control, token);
    let mut options = FetchOptions::new();
    options
        .remote_callbacks(callbacks)
        .prune(if prune {
            FetchPrune::On
        } else {
            FetchPrune::Off
        })
        .download_tags(AutotagOption::Auto);
    let result = remote.fetch(&[] as &[&str], Some(&mut options), Some("flessan fetch"));
    control.check()?;
    result.map_err(git_error)?;
    control.check()
}

fn upstream_reference(repository: &Repository) -> Result<git2::Reference<'_>, String> {
    let branch_name =
        current_branch(repository).ok_or_else(|| "No branch is checked out".to_string())?;
    let branch = repository
        .find_branch(&branch_name, BranchType::Local)
        .map_err(git_error)?;
    let upstream = branch
        .upstream()
        .map_err(|_| "The current branch has no upstream; fetch or push it first".to_string())?;
    Ok(upstream.into_reference())
}

fn pull_repository(
    repository: &Repository,
    request: &NativeRequest,
    control: &OperationControl,
) -> Result<(), String> {
    fetch_repository(repository, &request.token, request.prune, control)?;
    let upstream = upstream_reference(repository)?;
    if request.strategy.eq_ignore_ascii_case("rebase") {
        rebase_on(repository, &upstream)
    } else {
        merge_reference(repository, &upstream)
    }
}

fn push_repository(
    repository: &Repository,
    token: &str,
    push_tags: bool,
    control: &OperationControl,
) -> Result<(), String> {
    control.check()?;
    let branch_name =
        current_branch(repository).ok_or_else(|| "No branch is checked out".to_string())?;
    let mut remote = repository.find_remote("origin").map_err(git_error)?;
    let callbacks = remote_callbacks(control, token);
    let mut options = git2::PushOptions::new();
    options.remote_callbacks(callbacks);
    let refspec = format!("refs/heads/{branch_name}:refs/heads/{branch_name}");
    let mut refspecs = vec![refspec];
    if push_tags {
        refspecs.push("refs/tags/*:refs/tags/*".to_string());
    }
    let result = remote.push(&refspecs, Some(&mut options));
    control.check()?;
    result.map_err(git_error)?;
    if repository
        .find_branch(&branch_name, BranchType::Local)
        .and_then(|branch| branch.upstream())
        .is_err()
    {
        if let Ok(mut branch) = repository.find_branch(&branch_name, BranchType::Local) {
            branch
                .set_upstream(Some(&format!("origin/{branch_name}")))
                .map_err(git_error)?;
        }
    }
    control.check()
}

fn merge_head_commit(repository: &Repository) -> Result<Option<git2::Commit<'_>>, String> {
    let Ok(contents) = std::fs::read_to_string(repository.path().join("MERGE_HEAD")) else {
        return Ok(None);
    };
    let oid = git2::Oid::from_str(contents.lines().next().unwrap_or_default())
        .map_err(|error| error.to_string())?;
    repository.find_commit(oid).map(Some).map_err(git_error)
}

fn update_head_to(repository: &Repository, oid: git2::Oid, message: &str) -> Result<(), String> {
    let reference = current_branch(repository)
        .map(|branch| format!("refs/heads/{branch}"))
        .unwrap_or_else(|| "HEAD".to_string());
    repository
        .reference(&reference, oid, true, message)
        .map(|_| ())
        .map_err(git_error)
}

fn merge_reference(repository: &Repository, reference: &git2::Reference<'_>) -> Result<(), String> {
    let annotated = repository
        .reference_to_annotated_commit(reference)
        .map_err(git_error)?;
    let other = repository.find_commit(annotated.id()).map_err(git_error)?;
    let head =
        head_commit(repository).ok_or_else(|| "Repository has no HEAD commit".to_string())?;
    if head.id() == other.id()
        || repository
            .graph_descendant_of(head.id(), other.id())
            .map_err(git_error)?
    {
        return Ok(());
    }
    if repository
        .graph_descendant_of(other.id(), head.id())
        .map_err(git_error)?
    {
        update_head_to(repository, other.id(), "pull: fast-forward")?;
        let mut checkout = CheckoutBuilder::new();
        return repository
            .checkout_head(Some(&mut checkout))
            .map_err(git_error);
    }

    let mut checkout = CheckoutBuilder::new();
    let merge_result = repository.merge(&[&annotated], None, Some(&mut checkout));
    let mut index = repository.index().map_err(git_error)?;
    if index.has_conflicts() {
        index.write().map_err(git_error)?;
        return Err(
            "Merge stopped with conflicts. Resolve and stage the files, then continue.".to_string(),
        );
    }
    merge_result.map_err(git_error)?;
    let tree_id = index.write_tree().map_err(git_error)?;
    let tree = repository.find_tree(tree_id).map_err(git_error)?;
    let second_parent = merge_head_commit(repository)?;
    let signature = identity(repository, "", "")?;
    let message = format!("Merge {}", reference.shorthand().unwrap_or("branch"));
    let parents = match second_parent.as_ref() {
        Some(second) => vec![&head, second],
        None => vec![&head],
    };
    repository
        .commit(
            Some("HEAD"),
            &signature,
            &signature,
            &message,
            &tree,
            &parents,
        )
        .map_err(git_error)?;
    repository.cleanup_state().map_err(git_error)
}

fn merge_branch(repository: &Repository, branch: &str) -> Result<(), String> {
    let reference = repository
        .find_reference(&format!("refs/heads/{branch}"))
        .map_err(git_error)?;
    merge_reference(repository, &reference)
}

fn rebase_on(repository: &Repository, upstream: &git2::Reference<'_>) -> Result<(), String> {
    let annotated = repository
        .reference_to_annotated_commit(upstream)
        .map_err(git_error)?;
    let mut options = git2::RebaseOptions::new();
    options.checkout_options(CheckoutBuilder::new());
    let mut rebase = repository
        .rebase(None, Some(&annotated), None, Some(&mut options))
        .map_err(git_error)?;
    run_rebase(repository, &mut rebase)
}

fn rebase_branch(repository: &Repository, branch: &str) -> Result<(), String> {
    let reference = repository
        .find_reference(&format!("refs/heads/{branch}"))
        .map_err(git_error)?;
    rebase_on(repository, &reference)
}

fn run_rebase(repository: &Repository, rebase: &mut git2::Rebase<'_>) -> Result<(), String> {
    let signature = identity(repository, "", "")?;
    // `next` advances before applying a patch. If it stops for conflicts, the
    // current operation must be committed after the user stages resolutions;
    // calling `next` again would skip that operation.
    let mut needs_commit = rebase.operation_current().is_some();
    loop {
        if needs_commit {
            if repository.index().map_err(git_error)?.has_conflicts() {
                return Err(
                    "Rebase stopped with conflicts. Resolve and stage the files, then continue."
                        .to_string(),
                );
            }
            match rebase.commit(None, &signature, None) {
                Ok(_) => {}
                Err(error) if error.code() == git2::ErrorCode::Applied => {}
                Err(error) => return Err(git_error(error)),
            }
            needs_commit = false;
            continue;
        }
        match rebase.next() {
            Some(operation) => {
                drop(operation.map_err(git_error)?);
                needs_commit = true;
            }
            None => break,
        }
    }
    rebase.finish(Some(&signature)).map_err(git_error)
}

fn continue_operation(repository: &Repository, request: &NativeRequest) -> Result<(), String> {
    match repository.state() {
        RepositoryState::Rebase
        | RepositoryState::RebaseInteractive
        | RepositoryState::RebaseMerge => {
            let mut rebase = repository.open_rebase(None).map_err(git_error)?;
            run_rebase(repository, &mut rebase)
        }
        RepositoryState::Merge => {
            let mut index = repository.index().map_err(git_error)?;
            if index.has_conflicts() {
                return Err("Stage all resolved conflict files before continuing".to_string());
            }
            let tree_id = index.write_tree().map_err(git_error)?;
            let tree = repository.find_tree(tree_id).map_err(git_error)?;
            let head = head_commit(repository)
                .ok_or_else(|| "Repository has no HEAD commit".to_string())?;
            let second_parent = merge_head_commit(repository)?;
            let signature = identity(repository, &request.author_name, &request.author_email)?;
            let message = std::fs::read_to_string(repository.path().join("MERGE_MSG"))
                .unwrap_or_else(|_| "Merge completed".to_string());
            let parents = match second_parent.as_ref() {
                Some(second) => vec![&head, second],
                None => vec![&head],
            };
            repository
                .commit(
                    Some("HEAD"),
                    &signature,
                    &signature,
                    &message,
                    &tree,
                    &parents,
                )
                .map_err(git_error)?;
            repository.cleanup_state().map_err(git_error)
        }
        _ => Err("There is no merge or rebase to continue".to_string()),
    }
}

fn abort_operation(repository: &Repository, request: &NativeRequest) -> Result<(), String> {
    if !request.force {
        return Err("Aborting this operation requires explicit confirmation".to_string());
    }
    match repository.state() {
        RepositoryState::Rebase
        | RepositoryState::RebaseInteractive
        | RepositoryState::RebaseMerge => {
            let mut rebase = repository.open_rebase(None).map_err(git_error)?;
            rebase.abort().map_err(git_error)
        }
        RepositoryState::Merge => {
            let head = head_commit(repository)
                .ok_or_else(|| "Repository has no HEAD commit".to_string())?;
            let object = head.into_object();
            repository
                .reset(
                    &object,
                    ResetType::Hard,
                    Some(CheckoutBuilder::new().force()),
                )
                .map_err(git_error)?;
            repository.cleanup_state().map_err(git_error)
        }
        _ => Err("There is no merge or rebase to abort".to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn protocol_rejects_unknown_fields_without_echoing_secrets() {
        let response =
            execute(r#"{"version":1,"operation":"snapshot","token":"do-not-echo","unknown":true}"#);
        let value: Value = serde_json::from_str(&response).expect("JSON response");
        assert_eq!(value["ok"], false);
        assert!(!response.contains("do-not-echo"));
    }

    #[test]
    fn relative_paths_cannot_escape() {
        assert!(relative_path("../outside").is_err());
        assert!(relative_path("/tmp/file").is_err());
        assert_eq!(relative_path("src/main.kt").unwrap(), "src/main.kt");
    }

    #[test]
    fn base64_handles_short_inputs() {
        assert_eq!(base64_encode(b""), "");
        assert_eq!(base64_encode(b"f"), "Zg==");
        assert_eq!(base64_encode(b"fo"), "Zm8=");
        assert_eq!(base64_encode(b"foo"), "Zm9v");
    }

    #[test]
    fn credentials_require_a_token_and_honor_cancellation() {
        let control = OperationControl::new(Duration::from_secs(1));
        assert!(credential(&control, Some("x-access-token"), "secret").is_ok());
        assert!(credential(&control, None, "").is_err());
        control.cancel();
        assert!(credential(&control, None, "secret").is_err());
    }

    #[test]
    fn cancellation_prevents_native_operations_and_redacts_tokens() {
        let temporary = tempfile::tempdir().expect("temporary directory");
        let destination = temporary.path().join("should-not-exist");
        let control = OperationControl::new(Duration::from_secs(1));
        control.cancel();
        let response = execute_with_control(
            &json!({
                "version": 1,
                "operation": "init",
                "destination": destination.to_string_lossy(),
                "defaultBranch": "main",
                "token": "do-not-echo"
            })
            .to_string(),
            &control,
        );
        let value: Value = serde_json::from_str(&response).expect("JSON response");
        assert_eq!(value["ok"], false);
        assert!(
            value["error"]
                .as_str()
                .is_some_and(|error| error.contains("cancelled"))
        );
        assert!(!response.contains("do-not-echo"));
        assert!(!destination.exists());
        assert_eq!(
            redact("token=do-not-echo", "do-not-echo"),
            "token=<redacted>"
        );
    }

    fn request(value: Value) -> Value {
        let response = execute(&value.to_string());
        serde_json::from_str(&response).expect("native response is JSON")
    }

    fn result(value: Value) -> Value {
        assert_eq!(value["ok"], true, "native response: {value}");
        value["result"].clone()
    }

    #[test]
    fn local_repository_round_trip() {
        let temporary = tempfile::tempdir().expect("temporary directory");
        let path = temporary.path().join("repo");
        let path_string = path.to_string_lossy().into_owned();
        result(request(json!({
            "version": 1,
            "operation": "init",
            "destination": path_string,
            "defaultBranch": "main",
        })));
        std::fs::write(path.join("a.txt"), "one\n").expect("write source file");

        let snapshot = result(request(json!({
            "version": 1,
            "operation": "snapshot",
            "path": path_string,
        })));
        assert_eq!(snapshot["changes"][0]["workingTreeStatus"], "?");

        result(request(json!({
            "version": 1,
            "operation": "stage",
            "path": path_string,
            "file": "a.txt",
            "staged": true,
        })));
        result(request(json!({
            "version": 1,
            "operation": "commit",
            "path": path_string,
            "message": "initial",
            "authorName": "Test User",
            "authorEmail": "test@example.com",
        })));
        std::fs::write(path.join("a.txt"), "two\n").expect("modify source file");
        result(request(json!({
            "version": 1,
            "operation": "stage",
            "path": path_string,
            "file": "a.txt",
            "staged": true,
        })));
        result(request(json!({
            "version": 1,
            "operation": "stage",
            "path": path_string,
            "file": "a.txt",
            "staged": false,
        })));
        let snapshot = result(request(json!({
            "version": 1,
            "operation": "snapshot",
            "path": path_string,
        })));
        assert_eq!(snapshot["changes"][0]["indexStatus"], " ");
        assert_eq!(snapshot["changes"][0]["workingTreeStatus"], "M");

        let diff = result(request(json!({
            "version": 1,
            "operation": "diff",
            "path": path_string,
            "file": "a.txt",
            "staged": false,
        })));
        assert!(diff["lines"].as_array().is_some_and(|lines| {
            lines
                .iter()
                .any(|line| line["kind"] == "ADDED" && line["text"] == "two")
        }));
        result(request(json!({
            "version": 1,
            "operation": "create_branch",
            "path": path_string,
            "branch": "feature",
        })));
        result(request(json!({
            "version": 1,
            "operation": "switch_branch",
            "path": path_string,
            "branch": "feature",
        })));
        let history = result(request(json!({
            "version": 1,
            "operation": "history",
            "path": path_string,
            "limit": 10,
        })));
        assert_eq!(history["commits"].as_array().map(Vec::len), Some(1));
    }
}
