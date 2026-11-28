package com.example.data.rpc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class PlaidEnvironment(val label: String, val envId: String) {
    SANDBOX("Sandbox", "sandbox"),
    PRODUCTION("Production", "production")
}

data class PlaidTokenCreateResult(
    val success: Boolean,
    val linkToken: String? = null,
    val sourceLabel: String = "",
    val errorMessage: String? = null
)

data class PlaidLinkedAccountSummary(
    val id: String,
    val name: String,
    val mask: String,
    val subtype: String
)

data class PlaidExchangeResult(
    val success: Boolean,
    val statusMessage: String,
    val itemId: String? = null,
    val privateSessionToken: String? = null
)

data class PlaidLinkSessionResult(
    val institutionName: String,
    val institutionId: String,
    val publicTokenPreview: String,
    val accounts: List<PlaidLinkedAccountSummary>,
    val exchangeStatus: String,
    val itemId: String? = null,
    val privateSessionTokenPreview: String? = null
)

class PlaidLinkClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun createLinkToken(
        environment: PlaidEnvironment,
        backendCreateTokenUrl: String,
        privateAuthToken: String,
        clientUserId: String
    ): PlaidTokenCreateResult = withContext(Dispatchers.IO) {
        val cleanUrl = backendCreateTokenUrl.trim()
        val urlError = validateBackendUrl(cleanUrl, environment)
        if (urlError != null) {
            return@withContext PlaidTokenCreateResult(success = false, errorMessage = urlError)
        }

        try {
            val payload = JSONObject().apply {
                put("environment", environment.envId)
                put("client_name", "CoreLens")
                put("client_user_id", clientUserId.trim().ifBlank { "corelens_user_1" })
                put("country_codes", JSONArray(listOf("US")))
                put("language", "en")
                put("products", JSONArray(listOf("auth")))
            }.toString()

            val builder = Request.Builder()
                .url(cleanUrl)
                .header("X-CoreLens-Environment", environment.envId)
                .post(payload.toRequestBody(jsonMediaType))

            if (privateAuthToken.isNotBlank()) {
                builder.header("Authorization", "Bearer ${privateAuthToken.trim()}")
            }

            client.newCall(builder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!response.isSuccessful) {
                    val serverErr = json?.optString("error")?.takeIf { it.isNotBlank() }
                        ?: json?.optString("error_message")?.takeIf { it.isNotBlank() }
                        ?: body.take(200).ifBlank { response.message }
                    return@withContext PlaidTokenCreateResult(
                        success = false,
                        errorMessage = "Backend HTTP ${response.code}: $serverErr"
                    )
                }

                val token = json?.optString("link_token")?.takeIf { it.isNotBlank() }
                    ?: json?.optString("linkToken")?.takeIf { it.isNotBlank() }
                    ?: return@withContext PlaidTokenCreateResult(
                        success = false,
                        errorMessage = "Backend JSON missing link_token"
                    )

                PlaidTokenCreateResult(
                    success = true,
                    linkToken = token,
                    sourceLabel = "Backend (${environment.label})"
                )
            }
        } catch (e: Exception) {
            PlaidTokenCreateResult(
                success = false,
                errorMessage = e.message ?: "Failed to call backend link_token endpoint"
            )
        }
    }

    suspend fun exchangePublicToken(
        environment: PlaidEnvironment,
        publicToken: String,
        institutionName: String,
        institutionId: String,
        backendExchangeUrl: String,
        privateAuthToken: String,
        clientUserId: String
    ): PlaidExchangeResult = withContext(Dispatchers.IO) {
        val cleanUrl = backendExchangeUrl.trim()
        if (cleanUrl.isEmpty()) {
            return@withContext PlaidExchangeResult(
                success = false,
                statusMessage = "Link succeeded; configure Backend Exchange URL to exchange public_token on your server."
            )
        }
        val urlError = validateBackendUrl(cleanUrl, environment)
        if (urlError != null) {
            return@withContext PlaidExchangeResult(
                success = false,
                statusMessage = "Exchange blocked: $urlError"
            )
        }

        try {
            val payload = JSONObject().apply {
                put("environment", environment.envId)
                put("public_token", publicToken)
                put("institution_name", institutionName)
                put("institution_id", institutionId)
                put("client_user_id", clientUserId.trim().ifBlank { "corelens_user_1" })
            }.toString()

            val builder = Request.Builder()
                .url(cleanUrl)
                .header("X-CoreLens-Environment", environment.envId)
                .post(payload.toRequestBody(jsonMediaType))

            if (privateAuthToken.isNotBlank()) {
                builder.header("Authorization", "Bearer ${privateAuthToken.trim()}")
            }

            client.newCall(builder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!response.isSuccessful) {
                    val serverErr = json?.optString("error")?.takeIf { it.isNotBlank() }
                        ?: body.take(200).ifBlank { response.message }
                    return@withContext PlaidExchangeResult(
                        success = false,
                        statusMessage = "Exchange HTTP ${response.code}: $serverErr"
                    )
                }
                val itemId = json?.optString("item_id")?.takeIf { it.isNotBlank() }
                val sessionToken = json?.optString("private_session_token")?.takeIf { it.isNotBlank() }
                    ?: json?.optString("session_token")?.takeIf { it.isNotBlank() }
                PlaidExchangeResult(
                    success = true,
                    statusMessage = "Exchanged on backend (HTTP ${response.code}); access_token kept server-side",
                    itemId = itemId,
                    privateSessionToken = sessionToken
                )
            }
        } catch (e: Exception) {
            PlaidExchangeResult(
                success = false,
                statusMessage = "Backend exchange error: ${e.message ?: "request failed"}"
            )
        }
    }

    companion object {
        fun validateBackendUrl(rawUrl: String, environment: PlaidEnvironment): String? {
            val url = rawUrl.trim()
            if (url.isEmpty()) {
                return "Enter your backend /create_link_token HTTPS URL (or paste a server-issued link_token)."
            }
            val parsed = url.toHttpUrlOrNull()
                ?: return "Enter a valid URL with scheme and host (e.g. https://api.example.com/api/plaid/create_link_token)."
            if (parsed.scheme == "https") return null
            val isLocalDev = parsed.scheme == "http" &&
                (parsed.host == "localhost" || parsed.host == "127.0.0.1" || parsed.host == "10.0.2.2")
            return when {
                environment == PlaidEnvironment.PRODUCTION ->
                    "Production mode requires an https:// backend endpoint."
                isLocalDev -> null
                else -> "Backend URL must use https:// (or http://localhost / 10.0.2.2 in Sandbox)."
            }
        }

        fun maskTokenPreview(token: String): String {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.length <= 16) {
                "${trimmed.take(4)}•••• (${trimmed.length} chars)"
            } else {
                "${trimmed.take(10)}••••${trimmed.takeLast(4)} (${trimmed.length} chars)"
            }
        }
    }
}
