package com.example.data.local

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

data class VaultKeyEntry(
    val alias: String,
    val maskedPreview: String,
    val updatedAtMillis: Long
)

data class KeyStoreStatusInfo(
    val provider: String = "AndroidKeyStore",
    val keyAlias: String = "corelens_private_token_aes_key",
    val keyPresent: Boolean = false,
    val algorithm: String = "AES-256-GCM",
    val storedEntryCount: Int = 0
)

data class PrivateTokenSnapshot(
    val backendCreateUrl: String = "",
    val backendExchangeUrl: String = "",
    val backendAuthToken: String = "",
    val privateSessionToken: String = "",
    val clientUserId: String = "corelens_user_1",
    val namedKeys: List<VaultKeyEntry> = emptyList(),
    val keyStoreStatus: KeyStoreStatusInfo = KeyStoreStatusInfo()
) {
    val hasBackendAuthToken: Boolean get() = backendAuthToken.isNotBlank()
    val hasPrivateSessionToken: Boolean get() = privateSessionToken.isNotBlank()
}

interface PrivateTokenStore {
    fun load(): PrivateTokenSnapshot
    fun saveBackendConfig(
        createUrl: String,
        exchangeUrl: String,
        clientUserId: String,
        backendAuthToken: String
    )
    fun savePrivateSessionToken(token: String)
    fun saveNamedKey(alias: String, secretValue: String)
    fun deleteNamedKey(alias: String)
    fun rotateVaultKey(): KeyStoreStatusInfo
    fun clearAll()
}

class PrivateTokenVault(context: Context) : PrivateTokenStore {

    private val appContext = context.applicationContext ?: context
    private val prefs = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun load(): PrivateTokenSnapshot {
        return runCatching {
            val named = loadNamedEntriesLocked()
            val status = inspectKeyStoreStatusLocked(named.size)
            PrivateTokenSnapshot(
                backendCreateUrl = prefs.getString(KEY_CREATE_URL, "").orEmpty(),
                backendExchangeUrl = prefs.getString(KEY_EXCHANGE_URL, "").orEmpty(),
                backendAuthToken = decryptValue(prefs.getString(KEY_ENC_AUTH_TOKEN, null)),
                privateSessionToken = decryptValue(prefs.getString(KEY_ENC_SESSION_TOKEN, null)),
                clientUserId = prefs.getString(KEY_CLIENT_USER_ID, "corelens_user_1").orEmpty()
                    .ifBlank { "corelens_user_1" },
                namedKeys = named.map { (alias, pair) ->
                    VaultKeyEntry(
                        alias = alias,
                        maskedPreview = maskPreview(pair.first),
                        updatedAtMillis = pair.second
                    )
                }.sortedBy { it.alias.lowercase() },
                keyStoreStatus = status
            )
        }.getOrDefault(PrivateTokenSnapshot())
    }

    override fun saveBackendConfig(
        createUrl: String,
        exchangeUrl: String,
        clientUserId: String,
        backendAuthToken: String
    ) {
        runCatching {
            val trimmedToken = backendAuthToken.trim()
            val encryptedAuth = if (trimmedToken.isEmpty()) null else encryptValue(trimmedToken)
            prefs.edit()
                .putString(KEY_CREATE_URL, createUrl.trim())
                .putString(KEY_EXCHANGE_URL, exchangeUrl.trim())
                .putString(KEY_CLIENT_USER_ID, clientUserId.trim().ifBlank { "corelens_user_1" })
                .apply {
                    if (trimmedToken.isEmpty()) {
                        remove(KEY_ENC_AUTH_TOKEN)
                    } else if (encryptedAuth != null) {
                        putString(KEY_ENC_AUTH_TOKEN, encryptedAuth)
                    }
                }
                .apply()
        }
    }

    override fun savePrivateSessionToken(token: String) {
        runCatching {
            val trimmed = token.trim()
            val encryptedSession = if (trimmed.isEmpty()) null else encryptValue(trimmed)
            prefs.edit().apply {
                if (trimmed.isEmpty()) {
                    remove(KEY_ENC_SESSION_TOKEN)
                } else if (encryptedSession != null) {
                    putString(KEY_ENC_SESSION_TOKEN, encryptedSession)
                }
            }.apply()
        }
    }

    override fun saveNamedKey(alias: String, secretValue: String) {
        val cleanAlias = alias.trim()
        val cleanSecret = secretValue.trim()
        if (cleanAlias.isEmpty() || cleanSecret.isEmpty()) return
        runCatching {
            val map = loadNamedEntriesLocked().toMutableMap()
            map[cleanAlias] = cleanSecret to System.currentTimeMillis()
            persistNamedEntriesLocked(map)
        }
    }

    override fun deleteNamedKey(alias: String) {
        val cleanAlias = alias.trim()
        if (cleanAlias.isEmpty()) return
        runCatching {
            val map = loadNamedEntriesLocked().toMutableMap()
            if (map.remove(cleanAlias) != null) {
                persistNamedEntriesLocked(map)
            }
        }
    }

    override fun rotateVaultKey(): KeyStoreStatusInfo {
        return runCatching {
            val auth = decryptValue(prefs.getString(KEY_ENC_AUTH_TOKEN, null))
            val session = decryptValue(prefs.getString(KEY_ENC_SESSION_TOKEN, null))
            val named = loadNamedEntriesLocked()

            val newKey = getOrCreateAesKey(forceRegenerate = true)
            prefs.edit().apply {
                if (auth.isNotEmpty()) putString(KEY_ENC_AUTH_TOKEN, encryptWithKey(auth, newKey))
                if (session.isNotEmpty()) putString(KEY_ENC_SESSION_TOKEN, encryptWithKey(session, newKey))
                if (named.isNotEmpty()) {
                    val json = serializeNamedMap(named)
                    putString(KEY_ENC_NAMED_KEYS, encryptWithKey(json, newKey))
                }
            }.apply()

            inspectKeyStoreStatusLocked(named.size)
        }.getOrDefault(KeyStoreStatusInfo())
    }

    override fun clearAll() {
        runCatching {
            prefs.edit().clear().apply()
        }
    }

    private fun inspectKeyStoreStatusLocked(namedCount: Int): KeyStoreStatusInfo {
        val keyPresent = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.containsAlias(KEY_ALIAS)
        }.getOrDefault(false)
        return KeyStoreStatusInfo(
            provider = ANDROID_KEYSTORE,
            keyAlias = KEY_ALIAS,
            keyPresent = keyPresent,
            algorithm = "AES-256-GCM / NoPadding",
            storedEntryCount = namedCount
        )
    }

    private fun loadNamedEntriesLocked(): Map<String, Pair<String, Long>> {
        val raw = decryptValue(prefs.getString(KEY_ENC_NAMED_KEYS, null))
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            val result = linkedMapOf<String, Pair<String, Long>>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val alias = obj.optString("alias").trim()
                val secret = obj.optString("secret")
                val updated = obj.optLong("updatedAt", 0L)
                if (alias.isNotEmpty() && secret.isNotEmpty()) {
                    result[alias] = secret to updated
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun persistNamedEntriesLocked(map: Map<String, Pair<String, Long>>) {
        if (map.isEmpty()) {
            prefs.edit().remove(KEY_ENC_NAMED_KEYS).apply()
            return
        }
        val encrypted = encryptValue(serializeNamedMap(map)) ?: return
        prefs.edit().putString(KEY_ENC_NAMED_KEYS, encrypted).apply()
    }

    private fun serializeNamedMap(map: Map<String, Pair<String, Long>>): String {
        val arr = JSONArray()
        map.forEach { (alias, pair) ->
            arr.put(
                JSONObject().apply {
                    put("alias", alias)
                    put("secret", pair.first)
                    put("updatedAt", pair.second)
                }
            )
        }
        return arr.toString()
    }

    private fun getOrCreateAesKey(forceRegenerate: Boolean = false): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (forceRegenerate) {
            runCatching {
                if (keyStore.containsAlias(KEY_ALIAS)) {
                    keyStore.deleteEntry(KEY_ALIAS)
                }
            }
        } else {
            val existing = runCatching { keyStore.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
            if (existing != null) return existing
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptValue(plaintext: String): String? {
        return runCatching {
            encryptWithKey(plaintext, getOrCreateAesKey(forceRegenerate = false))
        }.recoverCatching {
            encryptWithKey(plaintext, getOrCreateAesKey(forceRegenerate = true))
        }.getOrNull()
    }

    private fun encryptWithKey(plaintext: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val cipherB64 = Base64.encodeToString(
            cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP
        )
        return "$ivB64:$cipherB64"
    }

    private fun decryptValue(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        val parts = encoded.split(':', limit = 2)
        if (parts.size != 2) return ""
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun maskPreview(secret: String): String {
        val trimmed = secret.trim()
        return if (trimmed.length <= 8) {
            "•••• (${trimmed.length} chars)"
        } else {
            "${trimmed.take(4)}••••${trimmed.takeLast(4)} (${trimmed.length} chars)"
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "corelens_private_token_aes_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "corelens_private_token_vault"
        private const val KEY_CREATE_URL = "backend_create_url"
        private const val KEY_EXCHANGE_URL = "backend_exchange_url"
        private const val KEY_CLIENT_USER_ID = "client_user_id"
        private const val KEY_ENC_AUTH_TOKEN = "enc_backend_auth_token"
        private const val KEY_ENC_SESSION_TOKEN = "enc_private_session_token"
        private const val KEY_ENC_NAMED_KEYS = "enc_named_vault_keys"
    }
}
