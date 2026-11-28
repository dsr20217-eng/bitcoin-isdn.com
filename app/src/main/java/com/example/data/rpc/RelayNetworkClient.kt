package com.example.data.rpc

import com.example.data.local.RelayEndpointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class EndpointProbeResult(
    val success: Boolean,
    val statusLabel: String,
    val latencyMs: Long,
    val responseSnippet: String
)

data class WebhookDispatchResult(
    val success: Boolean,
    val httpStatusCode: Int?,
    val latencyMs: Long,
    val responseBody: String
)

data class RdapLookupResult(
    val success: Boolean,
    val domain: String,
    val statusTags: String,
    val nameservers: String,
    val eventsSummary: String,
    val rawJson: String,
    val latencyMs: Long,
    val errorMessage: String? = null
)

class RelayNetworkClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun probeEndpoint(endpoint: RelayEndpointEntity): EndpointProbeResult = withContext(Dispatchers.IO) {
        val timeout = endpoint.routingTimeoutMs.coerceIn(1000, 60000).toLong()
        val client = OkHttpClient.Builder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .writeTimeout(timeout, TimeUnit.MILLISECONDS)
            .build()

        val maxAttempts = endpoint.retryCount.coerceIn(1, 3)
        var lastErr = "Connection failed"
        var lastLatency = 0L

        repeat(maxAttempts) {
            val start = System.currentTimeMillis()
            try {
                val url = endpoint.endpointUrl.trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    throw IllegalArgumentException("Endpoint URL must start with http:// or https://")
                }

                val builder = Request.Builder().url(url)
                applyCustomHeaders(builder, endpoint.authHeaderName, endpoint.authHeaderValue, endpoint.customHeadersText)

                if (endpoint.protocolType == "REST_GET" || endpoint.probeMethod.startsWith("GET ")) {
                    val targetUrl = if (endpoint.probeMethod.startsWith("GET ")) {
                        url.trimEnd('/') + endpoint.probeMethod.removePrefix("GET ").trim()
                    } else {
                        url
                    }
                    builder.url(targetUrl).get()
                } else {
                    val paramsArr = runCatching { JSONArray(endpoint.probeParamsJson) }.getOrDefault(JSONArray())
                    val bodyJson = if (endpoint.protocolType == "WEBHOOK") {
                        JSONObject().apply {
                            put("event", "corelens.relay.ping")
                            put("chain", endpoint.chainName)
                            put("timestamp", System.currentTimeMillis())
                        }.toString()
                    } else {
                        JSONObject().apply {
                            put("jsonrpc", "2.0")
                            put("id", 1)
                            put("method", endpoint.probeMethod.ifBlank { "eth_blockNumber" })
                            put("params", paramsArr)
                        }.toString()
                    }
                    builder.post(bodyJson.toRequestBody(jsonMediaType))
                }

                client.newCall(builder.build()).execute().use { response ->
                    lastLatency = System.currentTimeMillis() - start
                    val bodyStr = response.body?.string().orEmpty()
                    val snippet = bodyStr.take(600)
                    return@withContext EndpointProbeResult(
                        success = response.isSuccessful,
                        statusLabel = "HTTP ${response.code}",
                        latencyMs = lastLatency,
                        responseSnippet = snippet.ifBlank { response.message }
                    )
                }
            } catch (e: Exception) {
                lastLatency = System.currentTimeMillis() - start
                lastErr = e.message ?: e::class.java.simpleName
            }
        }

        EndpointProbeResult(
            success = false,
            statusLabel = "Error",
            latencyMs = lastLatency,
            responseSnippet = lastErr
        )
    }

    suspend fun dispatchWebhook(
        url: String,
        customDomain: String,
        senderEmail: String,
        recipientEmail: String,
        subject: String,
        payloadBody: String,
        authHeaderName: String = "",
        authHeaderValue: String = "",
        timeoutMs: Int = 10000
    ): WebhookDispatchResult = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .build()

        val start = System.currentTimeMillis()
        try {
            val cleanUrl = url.trim()
            if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                throw IllegalArgumentException("Webhook URL must start with http:// or https://")
            }

            val jsonEnvelope = JSONObject().apply {
                put("source", "CoreLens")
                put("domain", customDomain)
                put("sender", senderEmail)
                put("recipient", recipientEmail)
                put("subject", subject)
                put("timestamp", System.currentTimeMillis())
                put("payload", payloadBody)
            }.toString()

            val builder = Request.Builder()
                .url(cleanUrl)
                .header("X-CoreLens-Domain", customDomain)
                .header("X-CoreLens-Sender", senderEmail)
                .post(jsonEnvelope.toRequestBody(jsonMediaType))

            if (authHeaderName.isNotBlank() && authHeaderValue.isNotBlank()) {
                builder.header(authHeaderName.trim(), authHeaderValue.trim())
            }

            client.newCall(builder.build()).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val respBody = response.body?.string().orEmpty().take(1200)
                WebhookDispatchResult(
                    success = response.isSuccessful,
                    httpStatusCode = response.code,
                    latencyMs = latency,
                    responseBody = respBody.ifBlank { "HTTP ${response.code} ${response.message}" }
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            WebhookDispatchResult(
                success = false,
                httpStatusCode = null,
                latencyMs = latency,
                responseBody = e.message ?: "Webhook request failed"
            )
        }
    }

    suspend fun uploadTelemetrySnapshot(
        url: String,
        snapshotJson: String,
        authHeaderName: String = "",
        authHeaderValue: String = "",
        timeoutMs: Int = 12000
    ): WebhookDispatchResult = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .build()

        val start = System.currentTimeMillis()
        try {
            val cleanUrl = url.trim()
            if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                throw IllegalArgumentException("Upload server URL must start with http:// or https://")
            }

            val builder = Request.Builder()
                .url(cleanUrl)
                .header("X-CoreLens-Snapshot", "node-mempool-date")
                .post(snapshotJson.toRequestBody(jsonMediaType))

            if (authHeaderName.isNotBlank() && authHeaderValue.isNotBlank()) {
                builder.header(authHeaderName.trim(), authHeaderValue.trim())
            }

            client.newCall(builder.build()).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val respBody = response.body?.string().orEmpty().take(1200)
                WebhookDispatchResult(
                    success = response.isSuccessful,
                    httpStatusCode = response.code,
                    latencyMs = latency,
                    responseBody = respBody.ifBlank { "HTTP ${response.code} ${response.message}" }
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            WebhookDispatchResult(
                success = false,
                httpStatusCode = null,
                latencyMs = latency,
                responseBody = e.message ?: "Snapshot upload failed"
            )
        }
    }

    suspend fun lookupDomainRdap(domainInput: String): RdapLookupResult = withContext(Dispatchers.IO) {
        val cleanDomain = sanitizeDomainForRdap(domainInput)
        if (cleanDomain.isEmpty() || !cleanDomain.contains('.')) {
            return@withContext RdapLookupResult(
                success = false,
                domain = domainInput,
                statusTags = "",
                nameservers = "",
                eventsSummary = "",
                rawJson = "",
                latencyMs = 0L,
                errorMessage = "Enter a valid domain name (e.g. icann.org, godaddy.com)"
            )
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        val start = System.currentTimeMillis()
        try {
            val req = Request.Builder()
                .url("https://rdap.org/domain/$cleanDomain")
                .header("Accept", "application/rdap+json, application/json")
                .get()
                .build()

            client.newCall(req).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext RdapLookupResult(
                        success = false,
                        domain = cleanDomain,
                        statusTags = "",
                        nameservers = "",
                        eventsSummary = "",
                        rawJson = body.take(1500),
                        latencyMs = latency,
                        errorMessage = "RDAP HTTP ${response.code}: ${response.message}"
                    )
                }
                val json = JSONObject(body)
                val statusArr = json.optJSONArray("status")
                val statuses = if (statusArr != null) {
                    (0 until statusArr.length()).joinToString(", ") { statusArr.optString(it) }
                } else "n/a"

                val nsArr = json.optJSONArray("nameservers")
                val nameservers = if (nsArr != null) {
                    (0 until nsArr.length()).mapNotNull { i ->
                        nsArr.optJSONObject(i)?.optString("ldhName")?.takeIf { it.isNotBlank() }
                    }.joinToString(", ")
                } else "n/a"

                val evArr = json.optJSONArray("events")
                val events = if (evArr != null) {
                    (0 until evArr.length()).mapNotNull { i ->
                        val o = evArr.optJSONObject(i) ?: return@mapNotNull null
                        "${o.optString("eventAction")}: ${o.optString("eventDate")}"
                    }.joinToString(" | ")
                } else "n/a"

                RdapLookupResult(
                    success = true,
                    domain = json.optString("ldhName", cleanDomain),
                    statusTags = statuses,
                    nameservers = nameservers,
                    eventsSummary = events,
                    rawJson = json.toString(2).take(2000),
                    latencyMs = latency
                )
            }
        } catch (e: Exception) {
            RdapLookupResult(
                success = false,
                domain = cleanDomain,
                statusTags = "",
                nameservers = "",
                eventsSummary = "",
                rawJson = "",
                latencyMs = System.currentTimeMillis() - start,
                errorMessage = e.message ?: "RDAP lookup failed"
            )
        }
    }

    private fun applyCustomHeaders(
        builder: Request.Builder,
        authHeaderName: String,
        authHeaderValue: String,
        customHeadersText: String
    ) {
        if (authHeaderName.isNotBlank() && authHeaderValue.isNotBlank()) {
            builder.header(authHeaderName.trim(), authHeaderValue.trim())
        }
        customHeadersText.lines().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    builder.header(key, value)
                }
            }
        }
    }

    companion object {
        fun sanitizeDomainForRdap(raw: String): String {
            return raw.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .lowercase()
                .filter { it.isLetterOrDigit() || it == '.' || it == '-' }
        }
    }
}
