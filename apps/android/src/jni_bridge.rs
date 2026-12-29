//! JNI entry points for the Rust GitHub API and embedded Git clients.
//!
//! Every method returns a JSON envelope instead of throwing across the FFI boundary. Tokens
//! are accepted only as transient arguments and are never included in responses or logs.

use std::collections::HashMap;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use git_core::{embedded, github};
use jni::{
    JNIEnv,
    objects::{JObject, JString},
    sys::{jlong, jstring},
};
use serde::Serialize;
use serde_json::{Value, json};

#[derive(Default)]
struct GitOperations {
    active: HashMap<i64, Arc<embedded::OperationControl>>,
}

fn git_operations() -> &'static Mutex<GitOperations> {
    static OPERATIONS: OnceLock<Mutex<GitOperations>> = OnceLock::new();
    OPERATIONS.get_or_init(|| Mutex::new(GitOperations::default()))
}

fn lock_operations() -> std::sync::MutexGuard<'static, GitOperations> {
    // A poisoned registry must not make every later Git operation fail permanently.
    git_operations()
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[derive(Serialize)]
struct AccountResponse {
    id: String,
    login: String,
    name: String,
    email: String,
    endpoint: String,
    avatar_url: Option<String>,
    is_enterprise: bool,
}

impl From<git_core::GitAccount> for AccountResponse {
    fn from(account: git_core::GitAccount) -> Self {
        Self {
            id: account.id,
            login: account.login,
            name: account.name,
            email: account.email,
            endpoint: account.endpoint,
            avatar_url: account.avatar_url,
            is_enterprise: account.is_enterprise,
        }
    }
}

fn argument(env: &mut JNIEnv, value: &JString) -> std::result::Result<String, String> {
    env.get_string(value)
        .map(|value| value.to_string_lossy().into_owned())
        .map_err(|error| error.to_string())
}

fn envelope(env: &mut JNIEnv, value: Value) -> jstring {
    match env.new_string(value.to_string()) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn failure(error: impl std::fmt::Display) -> Value {
    json!({ "ok": false, "error": error.to_string() })
}

fn success(value: Value) -> Value {
    let mut object = value.as_object().cloned().unwrap_or_default();
    object.insert("ok".to_string(), Value::Bool(true));
    Value::Object(object)
}

fn authenticate_impl(
    env: &mut JNIEnv,
    endpoint: &JString,
    token: &JString,
) -> std::result::Result<Value, String> {
    let endpoint = argument(env, endpoint)?;
    let token = argument(env, token)?;
    if endpoint.trim().is_empty() || token.trim().is_empty() {
        return Err("Server URL and personal access token are required".to_string());
    }
    let account =
        github::authenticate_token(&endpoint, &token, !endpoint.contains("api.github.com"))
            .map_err(|error| error.to_string())?;
    Ok(success(
        json!({ "account": AccountResponse::from(account) }),
    ))
}

fn list_repositories_impl(
    env: &mut JNIEnv,
    endpoint: &JString,
    token: &JString,
) -> std::result::Result<Value, String> {
    let endpoint = argument(env, endpoint)?;
    let token = argument(env, token)?;
    let account =
        github::authenticate_token(&endpoint, &token, !endpoint.contains("api.github.com"))
            .map_err(|error| error.to_string())?;
    let repositories = github::list_user_repos(&account).map_err(|error| error.to_string())?;
    Ok(success(json!({ "repositories": repositories })))
}

fn list_pull_requests_impl(
    env: &mut JNIEnv,
    endpoint: &JString,
    token: &JString,
    owner: &JString,
    repository: &JString,
) -> std::result::Result<Value, String> {
    let endpoint = argument(env, endpoint)?;
    let token = argument(env, token)?;
    let owner = argument(env, owner)?;
    let repository = argument(env, repository)?;
    let account =
        github::authenticate_token(&endpoint, &token, !endpoint.contains("api.github.com"))
            .map_err(|error| error.to_string())?;
    let pull_requests = github::list_pull_requests(&account, &owner, &repository)
        .map_err(|error| error.to_string())?;
    Ok(success(json!({ "pullRequests": pull_requests })))
}

fn list_check_runs_impl(
    env: &mut JNIEnv,
    endpoint: &JString,
    token: &JString,
    owner: &JString,
    repository: &JString,
    sha: &JString,
) -> std::result::Result<Value, String> {
    let endpoint = argument(env, endpoint)?;
    let token = argument(env, token)?;
    let owner = argument(env, owner)?;
    let repository = argument(env, repository)?;
    let sha = argument(env, sha)?;
    let account =
        github::authenticate_token(&endpoint, &token, !endpoint.contains("api.github.com"))
            .map_err(|error| error.to_string())?;
    let check_runs = github::list_check_runs(&account, &owner, &repository, &sha)
        .map_err(|error| error.to_string())?;
    Ok(success(json!({ "checkRuns": check_runs })))
}

fn run(
    env: &mut JNIEnv,
    operation: impl FnOnce(&mut JNIEnv) -> std::result::Result<Value, String>,
) -> jstring {
    let value = match std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| operation(env))) {
        Ok(Ok(value)) => value,
        Ok(Err(error)) => failure(error),
        Err(_) => failure("The native GitHub operation was interrupted"),
    };
    envelope(env, value)
}

fn register_git_operation(operation_id: jlong) -> std::result::Result<(), String> {
    let control = Arc::new(embedded::OperationControl::new(Duration::from_secs(300)));
    let mut operations = lock_operations();
    if operations.active.contains_key(&operation_id) {
        return Err("This native Git operation ID is already registered".to_string());
    }
    operations.active.insert(operation_id, control);
    Ok(())
}

fn unregister_git_operation(operation_id: jlong) {
    lock_operations().active.remove(&operation_id);
}

fn cancel_git_operation(operation_id: jlong) {
    let control = lock_operations().active.get(&operation_id).cloned();
    if let Some(control) = control {
        control.cancel();
    }
}

fn cancel_all_git_operations() {
    let controls = lock_operations()
        .active
        .values()
        .cloned()
        .collect::<Vec<_>>();
    for control in controls {
        control.cancel();
    }
}

fn execute_git_operation(
    env: &mut JNIEnv,
    request: &JString,
    operation_id: jlong,
) -> std::result::Result<String, String> {
    let result = (|| {
        let request = argument(env, request)?;
        let control = lock_operations()
            .active
            .get(&operation_id)
            .cloned()
            .ok_or_else(|| "The native Git operation is not registered".to_string())?;
        let response = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            embedded::execute_with_control(&request, control.as_ref())
        }));
        Ok(match response {
            Ok(response) => response,
            Err(_) => json!({
                "version": embedded::PROTOCOL_VERSION,
                "ok": false,
                "error": "The native Git operation was interrupted",
            })
            .to_string(),
        })
    })();
    // Always release the registration, including JNI string conversion failures.
    unregister_git_operation(operation_id);
    result
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_NativeGitBridge_register(
    env: JNIEnv,
    _this: JObject,
    operation_id: jlong,
) -> jstring {
    let value = match register_git_operation(operation_id) {
        Ok(()) => String::new(),
        Err(error) => error,
    };
    // An empty string means success; registration errors are returned without a JNI exception.
    env.new_string(value)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_NativeGitBridge_execute(
    mut env: JNIEnv,
    _this: JObject,
    request: JString,
    operation_id: jlong,
) -> jstring {
    let response = match execute_git_operation(&mut env, &request, operation_id) {
        Ok(response) => response,
        Err(error) => json!({
            "version": embedded::PROTOCOL_VERSION,
            "ok": false,
            "error": error,
        })
        .to_string(),
    };
    envelope(
        &mut env,
        serde_json::from_str(&response)
            .unwrap_or_else(|_| json!({"ok": false, "error": "Invalid native Git response"})),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_NativeGitBridge_cancel(
    _env: JNIEnv,
    _this: JObject,
    operation_id: jlong,
) {
    cancel_git_operation(operation_id);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_NativeGitBridge_cancelAll(
    _env: JNIEnv,
    _this: JObject,
) {
    cancel_all_git_operations();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_NativeGitBridge_unregister(
    _env: JNIEnv,
    _this: JObject,
    operation_id: jlong,
) {
    unregister_git_operation(operation_id);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_GitHubBridge_authenticate(
    mut env: JNIEnv,
    _this: JObject,
    endpoint: JString,
    token: JString,
) -> jstring {
    run(&mut env, |env| authenticate_impl(env, &endpoint, &token))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_GitHubBridge_listRepositories(
    mut env: JNIEnv,
    _this: JObject,
    endpoint: JString,
    token: JString,
) -> jstring {
    run(&mut env, |env| {
        list_repositories_impl(env, &endpoint, &token)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_GitHubBridge_listPullRequests(
    mut env: JNIEnv,
    _this: JObject,
    endpoint: JString,
    token: JString,
    owner: JString,
    repository: JString,
) -> jstring {
    run(&mut env, |env| {
        list_pull_requests_impl(env, &endpoint, &token, &owner, &repository)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_flessan_desktop_GitHubBridge_listCheckRuns(
    mut env: JNIEnv,
    _this: JObject,
    endpoint: JString,
    token: JString,
    owner: JString,
    repository: JString,
    sha: JString,
) -> jstring {
    run(&mut env, |env| {
        list_check_runs_impl(env, &endpoint, &token, &owner, &repository, &sha)
    })
}
