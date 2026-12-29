package io.github.flessan.desktop

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Account metadata is public to the app; tokens live only in Keystore-encrypted values. */
class AccountStore(context: Context) {
    private val preferences = context.getSharedPreferences("flessan.accounts.v1", Context.MODE_PRIVATE)

    fun load(): List<AccountItem> = try {
        val array = JSONArray(preferences.getString("accounts", "[]") ?: "[]")
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            AccountItem(
                id = item.getString("id"),
                login = item.getString("login"),
                name = item.optString("name"),
                email = item.optString("email"),
                endpoint = item.getString("endpoint"),
                avatarUrl = item.optString("avatarUrl").takeIf { it.isNotBlank() },
                isEnterprise = item.optBoolean("isEnterprise"),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun save(accounts: List<AccountItem>) {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(JSONObject()
                .put("id", account.id)
                .put("login", account.login)
                .put("name", account.name)
                .put("email", account.email)
                .put("endpoint", account.endpoint)
                .put("avatarUrl", account.avatarUrl ?: JSONObject.NULL)
                .put("isEnterprise", account.isEnterprise))
        }
        if (!preferences.edit().putString("accounts", array.toString()).commit()) {
            error("Could not save account metadata")
        }
    }

    fun upsert(account: AccountItem) {
        val accounts = load().filterNot { it.endpoint == account.endpoint || it.id == account.id } + account
        save(accounts)
    }

    fun remove(endpoint: String) {
        save(load().filterNot { it.endpoint == endpoint })
    }
}

/** Credential operations used by the ViewModel and migration boundary. */
interface TokenStore {
    fun get(endpoint: String): String?
    fun put(endpoint: String, token: String)
    fun remove(endpoint: String)
    fun migrate(endpoint: String, token: String): Boolean
}

/** Android Keystore-backed AES/GCM token vault. No plaintext token is written to preferences. */
class SecureTokenStore(context: Context) : TokenStore {
    private val preferences = context.getSharedPreferences("flessan.secure.tokens.v1", Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized
    override fun put(endpoint: String, token: String) {
        require(token.isNotBlank()) { "Token cannot be empty" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val payload = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val keyName = storageKey(endpoint)
        if (!preferences.edit().putString(keyName, Base64.encodeToString(payload, Base64.NO_WRAP)).commit()) {
            error("Could not encrypt and save token")
        }
    }

    @Synchronized
    override fun get(endpoint: String): String? {
        val encoded = preferences.getString(storageKey(endpoint), null) ?: return null
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            require(payload.size > GCM_IV_BYTES) { "Invalid encrypted token" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(GCM_TAG_BITS, payload, 0, GCM_IV_BYTES),
            )
            String(cipher.doFinal(payload, GCM_IV_BYTES, payload.size - GCM_IV_BYTES), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    override fun remove(endpoint: String) {
        preferences.edit().remove(storageKey(endpoint)).commit()
    }

    /** Returns true only after the encrypted value has been read back successfully. */
    @Synchronized
    override fun migrate(endpoint: String, token: String): Boolean {
        if (token.isBlank()) return false
        return try {
            put(endpoint, token)
            get(endpoint) == token
        } catch (_: Exception) {
            false
        }
    }

    private fun key(): SecretKey {
        if (keyStore.containsAlias(ALIAS)) {
            return keyStore.getKey(ALIAS, null) as? SecretKey
                ?: error("Android Keystore token key is unavailable")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        generator.generateKey()
        return keyStore.getKey(ALIAS, null) as? SecretKey
            ?: error("Could not create Android Keystore token key")
    }

    private fun storageKey(endpoint: String): String = "token." + Base64.encodeToString(
        endpoint.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP,
    )

    companion object {
        private const val ALIAS = "flessan.account.tokens.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}
