package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.BitcoinChain
import com.example.data.local.CoreLensRepository
import com.example.data.local.DispatchMessageEntity
import com.example.data.rpc.BitcoinRpcClient
import com.example.data.rpc.NodeTelemetryBundle
import com.example.data.rpc.RelayNetworkClient
import com.example.data.rpc.RpcConnectionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

sealed interface TelemetryLoadState {
    data object Idle : TelemetryLoadState
    data object Loading : TelemetryLoadState
    data class Success(val bundle: NodeTelemetryBundle) : TelemetryLoadState
    data class Error(val message: String) : TelemetryLoadState
}

sealed interface RpcConsoleState {
    data object Idle : RpcConsoleState
    data object Executing : RpcConsoleState
    data class Result(val outputJson: String) : RpcConsoleState
    data class Error(val message: String) : RpcConsoleState
}

data class NodeUiState(
    val config: RpcConnectionConfig = RpcConnectionConfig(),
    val telemetryState: TelemetryLoadState = TelemetryLoadState.Idle,
    val netinfoLevel: Int = 4,
    val outboundOnly: Boolean = false,
    val activeSubTab: Int = 0,
    val rpcMethodInput: String = "getblockchaininfo",
    val rpcParamsInput: String = "",
    val rpcConsoleState: RpcConsoleState = RpcConsoleState.Idle,
    val showConnectionDialog: Boolean = false,
    val snapshotUploadUrl: String = "https://bitcoin.library.wisdom.io/api/telemetry",
    val snapshotAuthHeader: String = "",
    val snapshotAuthToken: String = "",
    val snapshotUploading: Boolean = false,
    val snapshotFeedback: String? = null
)

class NodeViewModel(
    private val repository: CoreLensRepository? = null,
    private val rpcClient: BitcoinRpcClient = BitcoinRpcClient(),
    private val networkClient: RelayNetworkClient = RelayNetworkClient()
) : ViewModel() {

    private val _uiState = MutableStateFlow(NodeUiState())
    val uiState: StateFlow<NodeUiState> = _uiState.asStateFlow()

    init {
        if (repository != null) {
            viewModelScope.launch {
                val saved = runCatching { repository.preferences.settingsFlow.first() }.getOrNull()
                if (saved != null) {
                    val chain = BitcoinChain.entries.find { it.id == saved.lastChainId } ?: BitcoinChain.MAINNET
                    _uiState.update {
                        it.copy(
                            config = it.config.copy(
                                hostUrl = saved.lastRpcHost,
                                port = saved.lastRpcPort,
                                chain = chain
                            )
                        )
                    }
                }
            }
        }
    }

    fun setSubTab(index: Int) {
        _uiState.update { it.copy(activeSubTab = index) }
    }

    fun setNetinfoLevel(level: Int) {
        _uiState.update { it.copy(netinfoLevel = level.coerceIn(0, 4)) }
    }

    fun setOutboundOnly(outboundOnly: Boolean) {
        _uiState.update { it.copy(outboundOnly = outboundOnly) }
    }

    fun openConnectionDialog(open: Boolean) {
        _uiState.update { it.copy(showConnectionDialog = open) }
    }

    fun updateConnectionConfig(
        hostUrl: String,
        portText: String,
        username: String,
        password: String,
        chain: BitcoinChain
    ) {
        val port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: chain.rpcPort
        _uiState.update {
            it.copy(
                config = RpcConnectionConfig(
                    hostUrl = hostUrl,
                    port = port,
                    username = username,
                    password = password,
                    chain = chain
                ),
                showConnectionDialog = false
            )
        }
        viewModelScope.launch {
            repository?.preferences?.saveRpcEndpoint(hostUrl.trim(), port, chain.id)
        }
        refreshTelemetry()
    }

    fun refreshTelemetry() {
        val currentConfig = _uiState.value.config
        viewModelScope.launch {
            _uiState.update { it.copy(telemetryState = TelemetryLoadState.Loading) }
            rpcClient.fetchTelemetry(currentConfig)
                .onSuccess { bundle ->
                    _uiState.update { it.copy(telemetryState = TelemetryLoadState.Success(bundle)) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            telemetryState = TelemetryLoadState.Error(
                                err.message ?: "Unable to connect to ${currentConfig.fullEndpointUrl()}"
                            )
                        )
                    }
                }
        }
    }

    fun updateRpcMethod(method: String) {
        _uiState.update { it.copy(rpcMethodInput = method) }
    }

    fun updateRpcParams(params: String) {
        _uiState.update { it.copy(rpcParamsInput = params) }
    }

    fun executeRpcCommand() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(rpcConsoleState = RpcConsoleState.Executing) }
            rpcClient.executeReadOnlyRpc(state.config, state.rpcMethodInput, state.rpcParamsInput)
                .onSuccess { json ->
                    _uiState.update { it.copy(rpcConsoleState = RpcConsoleState.Result(json)) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(rpcConsoleState = RpcConsoleState.Error(err.message ?: "RPC execution failed"))
                    }
                }
        }
    }

    fun updateSnapshotUploadFields(url: String, headerName: String, token: String) {
        _uiState.update {
            it.copy(
                snapshotUploadUrl = url,
                snapshotAuthHeader = headerName,
                snapshotAuthToken = token,
                snapshotFeedback = null
            )
        }
    }

    fun buildDatedTelemetrySnapshotJson(): String {
        val state = _uiState.value
        val captureIso = Instant.now().toString()
        return buildTelemetrySnapshotJson(
            config = state.config,
            telemetry = (state.telemetryState as? TelemetryLoadState.Success)?.bundle,
            captureIsoDate = captureIso
        )
    }

    fun stageSnapshotInOutbox() {
        val repo = repository ?: return
        val json = buildDatedTelemetrySnapshotJson()
        val state = _uiState.value
        viewModelScope.launch {
            runCatching {
                repo.saveDispatchMessage(
                    DispatchMessageEntity(
                        boxType = "OUTBOX",
                        subject = "Node & Mempool Snapshot (${state.config.chain.displayName})",
                        senderDomain = "corelens.local",
                        senderEmail = "dispatch@corelens.local",
                        recipientEmail = "",
                        targetWebhookUrl = state.snapshotUploadUrl.trim(),
                        payloadBody = json,
                        status = "DRAFT"
                    )
                )
            }.onSuccess {
                _uiState.update { it.copy(snapshotFeedback = "Dated node & mempool snapshot staged to Dispatch Outbox") }
            }.onFailure { err ->
                _uiState.update { it.copy(snapshotFeedback = "Unable to stage snapshot: ${err.message}") }
            }
        }
    }

    fun uploadSnapshotToServer() {
        val state = _uiState.value
        val url = state.snapshotUploadUrl.trim()
        val json = buildDatedTelemetrySnapshotJson()
        viewModelScope.launch {
            _uiState.update { it.copy(snapshotUploading = true, snapshotFeedback = null) }
            val result = networkClient.uploadTelemetrySnapshot(
                url = url,
                snapshotJson = json,
                authHeaderName = state.snapshotAuthHeader,
                authHeaderValue = state.snapshotAuthToken
            )
            runCatching {
                repository?.saveDispatchMessage(
                    DispatchMessageEntity(
                        boxType = "OUTBOX",
                        subject = "Snapshot Upload (${state.config.chain.displayName})",
                        senderDomain = "corelens.local",
                        senderEmail = "dispatch@corelens.local",
                        recipientEmail = "",
                        targetWebhookUrl = url,
                        payloadBody = json,
                        status = if (result.success) "DELIVERED_WEBHOOK" else "FAILED",
                        httpStatusCode = result.httpStatusCode
                    )
                )
                if (result.httpStatusCode != null) {
                    repository?.saveDispatchMessage(
                        DispatchMessageEntity(
                            boxType = "INBOX",
                            subject = "Upload Reply: $url",
                            senderDomain = url,
                            senderEmail = url,
                            recipientEmail = "dispatch@corelens.local",
                            targetWebhookUrl = url,
                            payloadBody = "HTTP ${result.httpStatusCode} (${result.latencyMs} ms)\n${result.responseBody}",
                            status = if (result.success) "WEBHOOK_RESPONSE" else "FAILED",
                            httpStatusCode = result.httpStatusCode
                        )
                    )
                }
            }
            _uiState.update {
                it.copy(
                    snapshotUploading = false,
                    snapshotFeedback = if (result.success) {
                        "Uploaded snapshot (HTTP ${result.httpStatusCode}, ${result.latencyMs} ms)"
                    } else {
                        "Upload failed: ${result.responseBody}"
                    }
                )
            }
        }
    }

    companion object {
        private fun escapeJson(raw: String): String = buildString(raw.length + 8) {
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

        fun buildTelemetrySnapshotJson(
            config: RpcConnectionConfig,
            telemetry: NodeTelemetryBundle?,
            captureIsoDate: String = Instant.now().toString()
        ): String = buildString {
            appendLine("{")
            appendLine("  \"app\": \"CoreLens\",")
            appendLine("  \"snapshotType\": \"bitcoin_core_date_mempool\",")
            appendLine("  \"captureDateUtc\": \"${escapeJson(captureIsoDate)}\",")
            appendLine("  \"chain\": \"${escapeJson(config.chain.displayName)}\",")
            appendLine("  \"rpcEndpoint\": \"${escapeJson(config.fullEndpointUrl())}\",")
            if (telemetry != null) {
                val o = telemetry.overview
                appendLine("  \"overview\": {")
                appendLine("    \"chainId\": \"${escapeJson(o.chain)}\",")
                appendLine("    \"blocks\": ${o.blocks},")
                appendLine("    \"headers\": ${o.headers},")
                appendLine("    \"verificationProgress\": ${o.verificationProgress},")
                appendLine("    \"difficulty\": ${o.difficulty},")
                appendLine("    \"subversion\": \"${escapeJson(o.subversion)}\",")
                appendLine("    \"protocolVersion\": ${o.protocolVersion},")
                appendLine("    \"connectionsIn\": ${o.connectionsIn},")
                appendLine("    \"connectionsOut\": ${o.connectionsOut},")
                appendLine("    \"connectionsTotal\": ${o.connectionsTotal}")
                appendLine("  },")
                appendLine("  \"mempool\": {")
                appendLine("    \"txCount\": ${o.mempoolTxCount},")
                appendLine("    \"bytes\": ${o.mempoolBytes},")
                appendLine("    \"relayFeeBtcPerKb\": ${o.relayFee}")
                appendLine("  },")
                appendLine("  \"netinfoSummary\": [")
                telemetry.netinfo.networkRows.forEachIndexed { idx, row ->
                    val comma = if (idx < telemetry.netinfo.networkRows.lastIndex) "," else ""
                    appendLine(
                        "    {\"network\": \"${escapeJson(row.network)}\", \"in\": ${row.inbound}, \"out\": ${row.outbound}, \"total\": ${row.total}, \"reachable\": ${row.reachable}}$comma"
                    )
                }
                appendLine("  ],")
                appendLine("  \"addrinfoKnownTotal\": ${telemetry.addrinfo.total}")
            } else {
                appendLine("  \"telemetryStatus\": \"standby_no_live_node_connected\"")
            }
            append("}")
        }
    }

    class Factory(private val repository: CoreLensRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NodeViewModel(repository = repository) as T
        }
    }
}
