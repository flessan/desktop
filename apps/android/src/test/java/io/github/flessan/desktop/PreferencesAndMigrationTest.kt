package io.github.flessan.desktop

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun themeModesAndCustomPaletteRoundTrip() {
        val store = PreferencesStore(context)
        store.save(AppPreferences(themeMode = ThemeMode.NORD))
        assertEquals(ThemeMode.NORD, store.load().themeMode)

        val custom = ThemeColors("#102030", "#203040", "#EEEEEE", "#336699", "#FF8800")
        store.save(AppPreferences(themeMode = ThemeMode.CUSTOM, customTheme = custom))
        val loaded = store.load()
        assertEquals(ThemeMode.CUSTOM, loaded.themeMode)
        assertEquals(custom, loaded.customTheme)
    }

    @Test
    fun celebrationAnimationsDefaultsOnAndSurvivesExportAndImport() {
        val store = PreferencesStore(context)
        assertTrue(store.load().celebrationAnimations)

        store.save(AppPreferences(celebrationAnimations = false))
        assertFalse(store.load().celebrationAnimations)

        val exported = store.exportJson()
        assertTrue(JSONObject(exported).getBoolean("celebrationAnimations") == false)
        store.save(AppPreferences(celebrationAnimations = true))
        store.importJson(exported)
        assertFalse(store.load().celebrationAnimations)
    }

    @Test
    fun reducedMotionSuppressesCelebrationsAndTheToggleCanTurnThemOff() {
        assertTrue(AppPreferences().showsCelebrations())
        assertFalse(AppPreferences(reducedMotion = true).showsCelebrations())
        assertFalse(AppPreferences(celebrationAnimations = false).showsCelebrations())
        assertFalse(AppPreferences(reducedMotion = true, celebrationAnimations = false).showsCelebrations())
    }

    @Test
    fun customAppPersistsButItsLinkStaysOutOfExports() {
        val store = PreferencesStore(context)
        store.save(
            AppPreferences(
                customAppPackage = "com.example.editor",
                customAppLink = "vscode://file?token=do-not-export",
            ),
        )
        assertEquals("vscode://file?token=do-not-export", store.load().customAppLink)
        assertEquals("com.example.editor", store.load().customAppPackage)

        val exported = store.exportJson()
        val json = JSONObject(exported)
        assertEquals("com.example.editor", json.getString("customAppPackage"))
        assertFalse(json.has("customAppLink"))
        assertFalse(exported.contains("do-not-export"))
    }

    @Test
    fun importRejectsInvalidCustomThemeAndKeepsTheSavedPalette() {
        val store = PreferencesStore(context)
        val custom = ThemeColors("#102030", "#203040", "#EEEEEE", "#336699", "#FF8800")
        store.save(AppPreferences(customTheme = custom))

        val bad = JSONObject(store.exportJson())
            .put("customTheme", JSONObject().put("background", "not-a-colour"))
            .toString()
        try {
            store.importJson(bad)
            throw AssertionError("A custom theme with an invalid colour must be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: the message tells the user what to fix.
        }
        assertEquals(custom, store.load().customTheme)
    }

    @Test
    fun storedInvalidCustomColourFallsBackToDefaultPalette() {
        val store = PreferencesStore(context)
        context.getSharedPreferences("flessan.preferences.v2", Context.MODE_PRIVATE)
            .edit()
            .putString("customPrimary", "oops")
            .commit()
        assertEquals(ThemeColors(), store.load().customTheme)
    }

    @Test
    fun customThemeIsTheLastModeAndEveryNamedPaletteIsValid() {
        assertEquals(ThemeMode.CUSTOM, ThemeMode.entries.last())
        ThemeMode.entries.forEach { mode ->
            mode.colors(ThemeColors())?.let { palette ->
                assertTrue("$mode has an invalid token", palette.isValid())
            }
        }
        assertNull(ThemeMode.SYSTEM.colors(ThemeColors()))
    }

    @Test
    fun darkAndLightFollowThePaletteBackground() {
        assertTrue(AppPreferences(themeMode = ThemeMode.NORD).isDarkTheme(systemDark = false))
        assertTrue(AppPreferences(themeMode = ThemeMode.HIGH_CONTRAST).isDarkTheme(systemDark = false))
        assertFalse(AppPreferences(themeMode = ThemeMode.SOLARIZED_LIGHT).isDarkTheme(systemDark = true))
        assertTrue(AppPreferences(themeMode = ThemeMode.SYSTEM).isDarkTheme(systemDark = true))
        assertFalse(AppPreferences(themeMode = ThemeMode.LIGHT).isDarkTheme(systemDark = true))
    }

    @Test
    fun customAppValidationRejectsBadPackagesAndLinks() {
        assertNull(CustomApp.packageError(""))
        assertNull(CustomApp.packageError("com.example.editor"))
        assertNotNull(CustomApp.packageError("not a package"))
        assertNotNull(CustomApp.packageError("nodots"))

        assertNull(CustomApp.linkError("vscode://file"))
        assertNull(CustomApp.linkError("https://example.com/repo"))
        assertNull(CustomApp.linkError("intent:#Intent;scheme=vscode;end"))
        assertNotNull(CustomApp.linkError(""))
        assertNotNull(CustomApp.linkError("no scheme here"))
    }

    @Test
    fun customAppLaunchRefusesInvalidInputBeforeOpeningAnything() {
        assertNotNull(CustomApp.launch(context, "", ""))
        val badPackage = CustomApp.packageError("bad package")
        assertNotNull(badPackage)
        assertEquals(badPackage, CustomApp.launch(context, "vscode://file", "bad package"))
    }

    @Test
    fun customAppIntentTargetsThePackageWhenSet() {
        val pinned = CustomApp.intentFor("vscode://file", "com.example.editor")
        assertEquals(Intent.ACTION_VIEW, pinned.action)
        assertEquals("com.example.editor", pinned.getPackage())
        assertEquals("vscode", pinned.data?.scheme)

        val open = CustomApp.intentFor("https://example.com", "")
        assertNull(open.getPackage())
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
