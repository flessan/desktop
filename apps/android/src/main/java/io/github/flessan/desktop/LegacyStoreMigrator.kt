package io.github.flessan.desktop

import org.json.JSONObject
import java.io.File

data class MigrationResult(val accounts: Int, val repositories: Int, val complete: Boolean)

/**
 * Best-effort, non-destructive migration from the old Rune JSON store.
 * The source is never deleted. A marker is written only after every account token round-trips
 * through the Keystore vault and repository/account metadata has been committed.
 */
class LegacyStoreMigrator(
    private val filesDir: File,
    private val repositories: RepositoryStore,
    private val accounts: AccountStore,
    private val tokens: TokenStore,
    private val preferences: PreferencesStore,
) {
    fun migrate(): MigrationResult {
        val candidates = listOf(
            File(filesDir, "graft/store.json"),
            File(filesDir, "store.json"),
            File(filesDir.parentFile, "app_graft/store.json"),
            File(filesDir, "app_graft/store.json"),
        )
        val source = candidates.firstOrNull { it.isFile } ?: return MigrationResult(0, 0, true)
        val marker = File(filesDir, "legacy-migration-complete")
        if (marker.isFile) return MigrationResult(0, 0, true)

        return try {
            val root = JSONObject(source.readText())
            var migratedAccounts = 0
            val nativeAccounts = accounts.load().toMutableList()
            val legacyAccounts = root.optJSONArray("accounts")
            if (legacyAccounts != null) {
                for (index in 0 until legacyAccounts.length()) {
                    val item = legacyAccounts.getJSONObject(index)
                    val endpoint = item.optString("endpoint")
                    val token = item.optString("token")
                    if (endpoint.isBlank() || token.isBlank()) continue
                    if (!tokens.migrate(endpoint, token)) {
                        return MigrationResult(migratedAccounts, 0, false)
                    }
                    val account = AccountItem(
                        id = item.optString("id", endpoint),
                        login = item.optString("login", endpoint),
                        name = item.optString("name"),
                        email = item.optString("email"),
                        endpoint = endpoint,
                        avatarUrl = item.optString("avatar_url").takeIf { it.isNotBlank() },
                        isEnterprise = item.optBoolean("is_enterprise"),
                    )
                    nativeAccounts.removeAll { it.endpoint == endpoint || it.id == account.id }
                    nativeAccounts.add(account)
                    migratedAccounts++
                }
            }
            accounts.save(nativeAccounts)

            var migratedRepositories = 0
            val nativeRepositories = repositories.load().toMutableList()
            val legacyRepositories = root.optJSONArray("repositories")
            if (legacyRepositories != null) {
                for (index in 0 until legacyRepositories.length()) {
                    val item = legacyRepositories.getJSONObject(index)
                    val path = item.optString("path")
                    if (path.isBlank() || nativeRepositories.any { it.path == path }) continue
                    nativeRepositories.add(RepositoryItem(
                        id = item.optString("id", path),
                        path = path,
                        name = item.optString("name", File(path).name),
                        remoteUrl = item.optString("remote_url").takeIf { it.isNotBlank() },
                        lastOpened = item.optLong("last_opened_epoch"),
                    ))
                    migratedRepositories++
                }
            }
            repositories.save(nativeRepositories, repositories.selectedId())

            migratePreferences(root.optJSONObject("prefs"))
            marker.writeText("validated\n")
            MigrationResult(migratedAccounts, migratedRepositories, true)
        } catch (_: Exception) {
            // Keep the original store and allow a later launch to retry safely.
            MigrationResult(0, 0, false)
        }
    }

    private fun migratePreferences(prefs: JSONObject?) {
        if (prefs == null) return
        val current = preferences.load()
        val imported = JSONObject()
        prefs.optString("default_branch_name").takeIf { it.isNotBlank() }?.let { imported.put("defaultBranch", it) }
        prefs.optString("git_user_name").takeIf { it.isNotBlank() }?.let { imported.put("authorName", it) }
        prefs.optString("git_user_email").takeIf { it.isNotBlank() }?.let { imported.put("authorEmail", it) }
        if (prefs.has("clone_base_dir")) imported.put("cloneLocation", prefs.optString("clone_base_dir"))
        if (prefs.has("theme")) imported.put("themeMode", prefs.optString("theme").uppercase())
        if (prefs.has("diff_mode")) imported.put("diffMode", prefs.optString("diff_mode").uppercase())
        if (imported.length() > 0) preferences.importJson(imported.toString())
        // Keep the current value if an old enum is not recognized by the versioned importer.
        if (current.version != AppPreferences.CURRENT_VERSION) preferences.save(current)
    }
}
