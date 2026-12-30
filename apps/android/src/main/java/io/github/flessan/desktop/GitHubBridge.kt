package io.github.flessan.desktop

import org.json.JSONObject
import java.net.URI

interface GitHubApi {
    fun authenticate(endpoint: String, token: String): AccountItem
    fun listRepositories(endpoint: String, token: String): List<RemoteRepositoryItem>
    fun listPullRequests(endpoint: String, token: String, owner: String, repository: String): List<PullRequestItem>
    fun listCheckRuns(endpoint: String, token: String, owner: String, repository: String, sha: String): List<CheckRunItem>

    companion object {
        const val GITHUB_COM_API = "https://api.github.com"

        fun normalizeEndpoint(input: String): String {
            val value = input.trim().removeSuffix("/")
            val uri = try { URI(value) } catch (_: Exception) {
                throw IllegalArgumentException("Enter a valid HTTPS server URL")
            }
            require(uri.scheme == "https" && !uri.host.isNullOrBlank()) { "Server URL must use HTTPS" }
            require(uri.userInfo == null && uri.query == null && uri.fragment == null) {
                "Server URL cannot contain credentials, query, or fragment"
            }
            val host = uri.host.lowercase()
            val path = uri.path.orEmpty().trimEnd('/')

            return when (host) {
                "github.com" -> GITHUB_COM_API
                "api.github.com" -> {
                    require(path.isEmpty() || path == "/api/v3") {
                        "GitHub.com API URL cannot contain a custom path"
                    }
                    GITHUB_COM_API
                }
                else -> if (path.endsWith("/api/v3")) value else "$value/api/v3"
            }
        }
    }
}

/** JNI declarations. The native library is loaded lazily so local UI tests can use a fake API. */
class GitHubBridge {
    external fun authenticate(endpoint: String, token: String): String
    external fun listRepositories(endpoint: String, token: String): String
    external fun listPullRequests(endpoint: String, token: String, owner: String, repository: String): String
    external fun listCheckRuns(endpoint: String, token: String, owner: String, repository: String, sha: String): String

    companion object {
        init {
            System.loadLibrary("graft_android")
        }
    }
}

class JniGitHubApi : GitHubApi {
    private fun bridge(): GitHubBridge = try {
        GitHubBridge()
    } catch (error: UnsatisfiedLinkError) {
        throw GitOperationException("The native GitHub bridge is unavailable for this ABI", error)
    }

    override fun authenticate(endpoint: String, token: String): AccountItem {
        val root = envelope(bridge().authenticate(GitHubApi.normalizeEndpoint(endpoint), token))
        val account = root.getJSONObject("account")
        return AccountItem(
            id = account.getString("id"),
            login = account.getString("login"),
            name = account.optString("name"),
            email = account.optString("email"),
            endpoint = account.getString("endpoint"),
            avatarUrl = account.optString("avatar_url").takeIf { it.isNotBlank() },
            isEnterprise = account.optBoolean("is_enterprise"),
        )
    }

    override fun listRepositories(endpoint: String, token: String): List<RemoteRepositoryItem> {
        val root = envelope(bridge().listRepositories(GitHubApi.normalizeEndpoint(endpoint), token))
        val repositories = root.getJSONArray("repositories")
        return (0 until repositories.length()).map { index ->
            val item = repositories.getJSONObject(index)
            RemoteRepositoryItem(
                fullName = item.getString("full_name"),
                cloneUrl = item.getString("clone_url"),
                description = item.optString("description").takeIf { it.isNotBlank() },
                isPrivate = item.optBoolean("is_private", item.optBoolean("private")),
            )
        }
    }

    override fun listPullRequests(
        endpoint: String,
        token: String,
        owner: String,
        repository: String,
    ): List<PullRequestItem> {
        val root = envelope(bridge().listPullRequests(
            GitHubApi.normalizeEndpoint(endpoint), token, owner, repository,
        ))
        val pulls = root.getJSONArray("pullRequests")
        return (0 until pulls.length()).map { index ->
            val item = pulls.getJSONObject(index)
            PullRequestItem(
                number = item.getLong("number"),
                title = item.getString("title"),
                author = item.optString("author_login"),
                headRef = item.optString("head_ref"),
                baseRef = item.optString("base_ref"),
                url = item.getString("html_url"),
                ciStatus = item.optString("ci_status").takeIf { it.isNotBlank() && it != "null" },
                headSha = item.optString("head_sha"),
            )
        }
    }

    override fun listCheckRuns(
        endpoint: String,
        token: String,
        owner: String,
        repository: String,
        sha: String,
    ): List<CheckRunItem> {
        val root = envelope(bridge().listCheckRuns(
            GitHubApi.normalizeEndpoint(endpoint), token, owner, repository, sha,
        ))
        val checks = root.getJSONArray("checkRuns")
        return (0 until checks.length()).map { index ->
            val item = checks.getJSONObject(index)
            CheckRunItem(
                id = item.getLong("id"),
                name = item.getString("name"),
                status = item.optString("status"),
                conclusion = item.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
                detailsUrl = item.optString("details_url").takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }

    private fun envelope(raw: String): JSONObject {
        val root = try { JSONObject(raw) } catch (_: Exception) {
            throw GitOperationException("GitHub returned an invalid response")
        }
        if (!root.optBoolean("ok")) {
            throw GitOperationException(root.optString("error", "GitHub request failed"))
        }
        return root
    }
}
