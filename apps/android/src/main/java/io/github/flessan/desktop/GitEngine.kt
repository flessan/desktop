package io.github.flessan.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine

class GitOperationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * JNI declarations for the embedded libgit2 backend.
 *
 * Registration and execution are separate so cancellation can arrive before a worker starts. The
 * native library is loaded lazily; local UI tests can provide a fake transport instead of loading
 * an Android ABI.
 */
internal object NativeGitBridge {
    init {
        System.loadLibrary("graft_android")
    }

    external fun register(operationId: Long): String
    external fun execute(request: String, operationId: Long): String
    external fun cancel(operationId: Long)
    external fun cancelAll()
    external fun unregister(operationId: Long)
}

/**
 * Android Git operations backed by the versioned native request/response contract.
 *
 * Every public operation is suspending: cancellation resumes the coroutine with
 * [CancellationException] and also cancels the corresponding native operation. No token is put in
 * a remote URL, repository configuration, command line, or log message.
 */
class GitEngine(
    private val tokenForRemote: (String) -> String? = { null },
    private val executor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "flessan-git").apply { isDaemon = true }
    },
) {
    private val nextOperationId = AtomicLong(1L)

    /** Stop accepting work and cancel all native operations owned by this engine. */
    fun close() {
        executor.shutdownNow()
        try {
            NativeGitBridge.cancelAll()
        } catch (_: Throwable) {
            // The library may not have been loaded in a local/UI test.
        }
    }

    suspend fun init(path: File, defaultBranch: String): RepositoryItem = safe {
        val result = request("init") {
            put("destination", path.absolutePath)
            put("defaultBranch", defaultBranch)
        }
        repositoryItem(result)
    }

    suspend fun open(path: File): RepositoryItem = safe {
        repositoryItem(request("open", path))
    }

    suspend fun clone(url: String, destination: File, token: String? = null): RepositoryItem = safe {
        val result = request("clone") {
            put("url", url)
            put("destination", destination.absolutePath)
            put("token", token.orEmpty())
            put("prune", true)
        }
        repositoryItem(result)
    }

    suspend fun snapshot(path: File): RepositorySnapshot = safe {
        val result = request("snapshot", path)
        RepositorySnapshot(
            repository = repositoryItem(result.getJSONObject("repository")),
            changes = changeItems(result.getJSONArray("changes")),
            branches = branchItems(result.getJSONArray("branches")),
            commits = commitItems(result.getJSONArray("commits")),
            worktrees = worktreeItems(result.getJSONArray("worktrees")),
        )
    }

    suspend fun changes(path: File): List<ChangeItem> = snapshot(path).changes

    suspend fun stage(path: File, file: String, staged: Boolean) = safe {
        request("stage", path) {
            put("file", file)
            put("staged", staged)
        }
        Unit
    }

    suspend fun stageAll(path: File, staged: Boolean) = safe {
        request("stage_all", path) { put("staged", staged) }
        Unit
    }

    suspend fun commit(
        path: File,
        message: String,
        authorName: String,
        authorEmail: String,
    ): CommitItem = safe {
        val result = request("commit", path) {
            put("message", message)
            put("authorName", authorName)
            put("authorEmail", authorEmail)
        }
        commitItem(result)
    }

    suspend fun branches(path: File): List<BranchItem> = snapshot(path).branches

    suspend fun createBranch(path: File, name: String, startPoint: String? = null) = safe {
        request("create_branch", path) {
            put("branch", name)
            put("startPoint", startPoint.orEmpty())
        }
        Unit
    }

    suspend fun switchBranch(path: File, name: String) = safe {
        request("switch_branch", path) { put("branch", name) }
        Unit
    }

    suspend fun renameBranch(path: File, oldName: String, newName: String) = safe {
        request("rename_branch", path) {
            put("oldName", oldName)
            put("newName", newName)
        }
        Unit
    }

    suspend fun deleteBranch(path: File, name: String, force: Boolean = false) = safe {
        request("delete_branch", path) {
            put("branch", name)
            put("force", force)
        }
        Unit
    }

    suspend fun history(path: File, limit: Int = 100): List<CommitItem> = safe {
        val result = request("history", path) { put("limit", limit) }
        commitItems(result.getJSONArray("commits"))
    }

    suspend fun diff(
        path: File,
        file: String,
        staged: Boolean = false,
        contextLines: Int = 3,
    ): FileDiffItem = safe {
        val result = request("diff", path) {
            put("file", file)
            put("staged", staged)
            put("contextLines", contextLines)
        }
        fileDiff(result)
    }

    suspend fun commitDiff(
        path: File,
        sha: String,
        file: String,
        contextLines: Int = 3,
    ): FileDiffItem = safe {
        val result = request("commit_diff", path) {
            put("sha", sha)
            put("file", file)
            put("contextLines", contextLines)
        }
        fileDiff(result)
    }

    suspend fun commitFiles(path: File, sha: String): List<ChangeItem> = safe {
        val result = request("commit_files", path) { put("sha", sha) }
        changeItems(result.getJSONArray("files"))
    }

    suspend fun fetch(path: File, prune: Boolean = true) = safe {
        val remote = open(path).remoteUrl
        val token = remote?.let(tokenForRemote).orEmpty()
        request("fetch", path) {
            put("token", token)
            put("prune", prune)
        }
        Unit
    }

    suspend fun pull(path: File, strategy: PullStrategy = PullStrategy.MERGE) = safe {
        val remote = open(path).remoteUrl
        val token = remote?.let(tokenForRemote).orEmpty()
        request("pull", path) {
            put("token", token)
            put("strategy", strategy.name.lowercase())
            put("prune", true)
        }
        Unit
    }

    suspend fun push(path: File, pushTags: Boolean = false) = safe {
        val remote = open(path).remoteUrl
        val token = remote?.let(tokenForRemote).orEmpty()
        request("push", path) {
            put("token", token)
            put("pushTags", pushTags)
        }
        Unit
    }

    suspend fun worktrees(path: File): List<WorktreeItem> = safe {
        worktreeItems(request("worktrees", path).getJSONArray("worktrees"))
    }

    /** Continue a conflicted merge/rebase after the user has staged resolutions. */
    suspend fun continueOperation(
        path: File,
        authorName: String = "",
        authorEmail: String = "",
    ) = safe {
        request("continue_operation", path) {
            put("authorName", authorName)
            put("authorEmail", authorEmail)
        }
        Unit
    }

    /** Abort a merge/rebase. Native code requires [force] as an explicit confirmation. */
    suspend fun abortOperation(path: File, force: Boolean = false) = safe {
        request("abort_operation", path) { put("force", force) }
        Unit
    }

    private suspend fun request(
        operation: String,
        path: File? = null,
        configure: JSONObject.() -> Unit = {},
    ): JSONObject = safe {
        val request = JSONObject()
        request.put("version", NATIVE_PROTOCOL_VERSION)
        request.put("operation", operation)
        if (path != null) request.put("path", path.absolutePath)
        request.configure()
        val raw = executeNative(request.toString())
        val envelope = try {
            JSONObject(raw)
        } catch (error: Exception) {
            throw GitOperationException("The native Git bridge returned an invalid response", error)
        }
        if (!envelope.optBoolean("ok")) {
            throw GitOperationException(
                envelope.optString("error", "The native Git operation failed"),
            )
        }
        envelope.optJSONObject("result") ?: JSONObject()
    }

    private suspend fun executeNative(request: String): String {
        val operationId = nextOperationId.getAndIncrement()
        val registration = try {
            NativeGitBridge.register(operationId)
        } catch (error: Throwable) {
            throw nativeFailure(error)
        }
        if (!registration.isNullOrEmpty()) {
            throw GitOperationException(registration)
        }
        return suspendCancellableCoroutine { continuation ->
            try {
                executor.execute {
                    try {
                        val response = NativeGitBridge.execute(request, operationId)
                        continuation.resumeWith(Result.success(response))
                    } catch (error: Throwable) {
                        continuation.resumeWith(Result.failure(nativeFailure(error)))
                    } finally {
                        try {
                            NativeGitBridge.unregister(operationId)
                        } catch (_: Throwable) {
                            // The native execution path also unregisters; this is best effort.
                        }
                    }
                }
            } catch (error: Throwable) {
                try {
                    NativeGitBridge.unregister(operationId)
                } catch (_: Throwable) {
                }
                continuation.resumeWith(Result.failure(nativeFailure(error)))
            }
            continuation.invokeOnCancellation {
                try {
                    NativeGitBridge.cancel(operationId)
                } catch (_: Throwable) {
                    // Cancellation is best effort if the ABI is unavailable during teardown.
                }
            }
        }
    }

    private fun nativeFailure(error: Throwable): Throwable = when (error) {
        is GitOperationException -> error
        is CancellationException -> error
        is UnsatisfiedLinkError -> GitOperationException(
            "The native Git bridge is unavailable for this ABI",
            error,
        )
        is Exception -> GitOperationException(safeMessage(error), error)
        else -> GitOperationException("The native Git operation failed", error)
    }

    private suspend fun <T> safe(block: suspend () -> T): T = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: GitOperationException) {
        throw error
    } catch (error: Exception) {
        throw GitOperationException(safeMessage(error), error)
    } catch (error: UnsatisfiedLinkError) {
        throw GitOperationException("The native Git bridge is unavailable for this ABI", error)
    }

    private fun safeMessage(error: Throwable): String {
        val message = error.message ?: error.javaClass.simpleName
        return message
            .replace(Regex("(?i)(https?://)[^/@\\s]+:[^/@\\s]+@"), "$1<redacted>@")
            .replace(Regex("(?i)(token|password|authorization)=[^\\s]+"), "$1=<redacted>")
    }

    private fun repositoryItem(value: JSONObject) = RepositoryItem(
        id = value.getString("id"),
        path = value.getString("path"),
        name = value.getString("name"),
        branch = value.optString("branch").takeIf { it.isNotEmpty() },
        remoteUrl = value.optString("remoteUrl").takeIf { it.isNotEmpty() },
        lastOpened = value.optLong("lastOpened"),
    )

    private fun changeItems(array: JSONArray): List<ChangeItem> =
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            ChangeItem(
                path = item.getString("path"),
                indexStatus = statusChar(item.optString("indexStatus")),
                workingTreeStatus = statusChar(item.optString("workingTreeStatus")),
            )
        }

    private fun branchItems(array: JSONArray): List<BranchItem> =
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            BranchItem(
                name = item.getString("name"),
                fullName = item.getString("fullName"),
                current = item.optBoolean("current"),
                remote = item.optBoolean("remote"),
            )
        }

    private fun commitItems(array: JSONArray): List<CommitItem> =
        (0 until array.length()).map { index -> commitItem(array.getJSONObject(index)) }

    private fun commitItem(value: JSONObject) = CommitItem(
        sha = value.getString("sha"),
        shortSha = value.optString("shortSha", value.getString("sha").take(7)),
        summary = value.optString("summary"),
        author = value.optString("author"),
        timestamp = value.optLong("timestamp"),
    )

    private fun worktreeItems(array: JSONArray): List<WorktreeItem> =
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            WorktreeItem(
                path = item.getString("path"),
                name = item.getString("name"),
                branch = item.optString("branch").takeIf { it.isNotEmpty() },
                isMain = item.optBoolean("isMain"),
            )
        }

    private fun fileDiff(value: JSONObject): FileDiffItem {
        val lines = value.optJSONArray("lines") ?: JSONArray()
        val image = value.optString("imageBase64").takeIf { it.isNotEmpty() }?.let {
            Base64.getDecoder().decode(it)
        }
        return FileDiffItem(
            path = value.getString("path"),
            lines = (0 until lines.length()).map { index ->
                val line = lines.getJSONObject(index)
                DiffLineItem(
                    kind = DiffLineKind.valueOf(line.getString("kind")),
                    oldLine = nullableInt(line, "oldLine"),
                    newLine = nullableInt(line, "newLine"),
                    text = line.optString("text"),
                )
            },
            additions = value.optInt("additions"),
            deletions = value.optInt("deletions"),
            truncated = value.optBoolean("truncated"),
            imageBytes = image,
        )
    }

    private fun nullableInt(value: JSONObject, key: String): Int? =
        if (value.has(key) && !value.isNull(key)) value.getInt(key) else null

    private fun statusChar(value: String): Char = value.firstOrNull() ?: ' '

    companion object {
        private const val NATIVE_PROTOCOL_VERSION = 1
    }
}
