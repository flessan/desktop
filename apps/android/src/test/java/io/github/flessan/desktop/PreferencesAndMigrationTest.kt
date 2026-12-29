package io.github.flessan.desktop

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreferencesAndMigrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        listOf(
            "flessan.preferences.v2",
            "flessan.accounts.v1",
            "flessan.repositories.v1",
            "flessan.secure.tokens.v1",
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        listOf(
            File(context.filesDir, "legacy-migration-complete"),
            File(context.filesDir, "graft/store.json"),
            File(context.filesDir, "store.json"),
            File(context.filesDir.parentFile, "app_graft/store.json"),
            File(context.filesDir, "app_graft/store.json"),
        ).forEach { it.delete() }
    }

    @Test
    fun preferencesExportRoundTripExcludesCredentials() {
        val store = PreferencesStore(context)
        store.save(
            AppPreferences(
                themeMode = ThemeMode.DARK,
                reducedMotion = true,
                hapticFeedback = false,
                defaultBranch = "trunk",
                contextLines = 7,
            ),
        )

        val exported = store.exportJson()
        val json = JSONObject(exported)
        assertEquals("DARK", json.getString("themeMode"))
        assertEquals("trunk", json.getString("defaultBranch"))
        assertTrue(json.getBoolean("reducedMotion"))
        assertFalse(json.getBoolean("hapticFeedback"))
        assertFalse(json.has("token"))
        assertFalse(json.has("accessToken"))
        assertFalse(json.has("accounts"))

        store.importJson(exported)
        assertEquals(ThemeMode.DARK, store.load().themeMode)
        assertEquals("trunk", store.load().defaultBranch)
        assertEquals(7, store.load().contextLines)

        val withSecret = JSONObject(exported).put("token", "do-not-import").toString()
        try {
            store.importJson(withSecret)
            throw AssertionError("A settings import containing a token must be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: credentials never belong in a settings export or import.
        }
    }

    @Test
    fun legacyMigrationPreservesSourceAndMigratesMetadata() {
        val legacy = File(context.filesDir, "graft/store.json")
        legacy.parentFile.mkdirs()
        legacy.writeText(
            JSONObject()
                .put(
                    "accounts",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "legacy-account")
                            .put("login", "octocat")
                            .put("endpoint", "https://github.com")
                            .put("token", "legacy-secret")
                            .put("name", "Legacy User")
                            .put("email", "legacy@example.com"),
                    ),
                )
                .put(
                    "repositories",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "legacy-repository")
                            .put("path", "/tmp/legacy-repository")
                            .put("name", "legacy-repository")
                            .put("remote_url", "https://github.com/example/legacy.git")
                            .put("last_opened_epoch", 42L),
                    ),
                )
                .put(
                    "prefs",
                    JSONObject()
                        .put("default_branch_name", "trunk")
                        .put("git_user_name", "Legacy User")
                        .put("theme", "dark"),
                )
                .toString(),
        )
        val tokens = FakeTokenStore()
        val repositories = RepositoryStore(context)
        val accounts = AccountStore(context)
        val preferences = PreferencesStore(context)

        val result = LegacyStoreMigrator(
            context.filesDir,
            repositories,
            accounts,
            tokens,
            preferences,
        ).migrate()

        assertTrue(result.complete)
        assertEquals(1, result.accounts)
        assertEquals(1, result.repositories)
        assertEquals("legacy-secret", tokens.values["https://github.com"])
        assertEquals("legacy-account", accounts.load().single().id)
        assertEquals("/tmp/legacy-repository", repositories.load().single().path)
        assertEquals("trunk", preferences.load().defaultBranch)
        assertEquals("Legacy User", preferences.load().authorName)
        assertEquals(ThemeMode.DARK, preferences.load().themeMode)
        assertTrue(legacy.isFile)
        assertTrue(File(context.filesDir, "legacy-migration-complete").isFile)
    }

    private class FakeTokenStore : TokenStore {
        val values = mutableMapOf<String, String>()

        override fun get(endpoint: String): String? = values[endpoint]

        override fun put(endpoint: String, token: String) {
            values[endpoint] = token
        }

        override fun remove(endpoint: String) {
            values.remove(endpoint)
        }

        override fun migrate(endpoint: String, token: String): Boolean {
            if (token.isBlank()) return false
            put(endpoint, token)
            return get(endpoint) == token
        }
    }
}
