package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.AppIdentityInspector
import com.example.core.AppSigningIdentity
import com.example.core.BlockchainDirectory
import com.example.core.IntegrationConnectorPreset
import com.example.data.local.CoreLensRepository
import com.example.data.local.DispatchMessageEntity
import com.example.data.local.KeyStoreStatusInfo
import com.example.data.local.PrivateTokenSnapshot
import com.example.data.local.PrivateTokenStore
import com.example.data.local.ProtocolSpecEntity
import com.example.data.local.RelayEndpointEntity
import com.example.data.local.VaultKeyEntry
import com.example.data.rpc.PlaidEnvironment
import com.example.data.rpc.PlaidLinkClient
import com.example.data.rpc.PlaidLinkSessionResult
import com.example.data.rpc.PlaidLinkedAccountSummary
import com.example.data.rpc.RdapLookupResult
import com.example.data.rpc.RelayNetworkClient
import com.plaid.link.result.LinkExit
import com.plaid.link.result.LinkSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RelaysSubTab(val label: String) {
    MY_RELAYS("Relays"),
    CHAINS_AZ("Chains"),
    TOKENS_AZ("Tokens"),
    INTEGRATIONS("Hub")
}

data class RelayDraft(
    val id: Long = 0L,
    val name: String = "",
    val chainName: String = "Bitcoin",
    val ticker: String = "BTC",
    val protocolType: String = "JSON_RPC",
    val endpointUrl: String = "",
    val probeMethod: String = "getblockchaininfo",
    val probeParamsJson: String = "[]",
    val routingTimeoutMs: String = "8000",
    val retryCount: String = "1",
    val authHeaderName: String = "",
    val authHeaderValue: String = "",
    val customHeadersText: String = ""
)

data class ProtocolSpecDraft(
    val id: Long = 0L,
    val specKind: String = "NETWORK",
    val name: String = "",
    val tickerOrEcosystem: String = "",
    val familyOrEncoding: String = "",
    val chainIdOrInterface: String = "",
    val addressEncoding: String = "",
    val rpcDialect: String = "",
    val probeMethod: String = "",
    val probeParamsJson: String = "[]",
    val blockTimeTarget: String = "",
    val notes: String = ""
)

data class RelaysUiState(
    val activeTab: RelaysSubTab = RelaysSubTab.MY_RELAYS,
    val searchQuery: String = "",
    val savedRelays: List<RelayEndpointEntity> = emptyList(),
    val filteredNetworkSpecs: List<ProtocolSpecEntity> = emptyList(),
    val filteredTokenSpecs: List<ProtocolSpecEntity> = emptyList(),
    val filteredIntegrations: List<IntegrationConnectorPreset> = BlockchainDirectory.integrationConnectors,
    val probingIds: Set<Long> = emptySet(),
    val editorDraft: RelayDraft? = null,
    val specDraft: ProtocolSpecDraft? = null,
    val rdapDomainInput: String = "icann.org",
    val rdapLoading: Boolean = false,
    val rdapResult: RdapLookupResult? = null,
    val plaidEnvironment: PlaidEnvironment = PlaidEnvironment.PRODUCTION,
    val plaidBackendTokenUrl: String = "",
    val plaidBackendExchangeUrl: String = "",
    val plaidClientUserId: String = "corelens_user_1",
    val plaidPrivateAuthTokenInput: String = "",
    val plaidPrivateAuthTokenSaved: Boolean = false,
    val plaidPrivateSessionTokenPreview: String = "",
    val plaidDirectLinkToken: String = "",
    val plaidLoading: Boolean = false,
    val pendingPlaidLinkToken: String? = null,
    val plaidErrorMessage: String? = null,
    val plaidStatusMessage: String? = null,
    val plaidSessionResult: PlaidLinkSessionResult? = null,
    val appIdentity: AppSigningIdentity? = null,
    val keyStoreStatus: KeyStoreStatusInfo = KeyStoreStatusInfo(),
    val namedVaultKeys: List<VaultKeyEntry> = emptyList(),
    val newKeyAliasInput: String = "",
    val newKeySecretInput: String = "",
    val statusNotice: String? = null
)

class RelaysViewModel(
    private val repository: CoreLensRepository,
    private val tokenStore: PrivateTokenStore,
    private val networkClient: RelayNetworkClient = RelayNetworkClient(),
    private val plaidClient: PlaidLinkClient = PlaidLinkClient()
) : ViewModel() {

    private val localState = MutableStateFlow(RelaysUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.ensureDefaultSpecsSeeded() }
            loadVaultIntoState()
        }
    }

    private suspend fun loadVaultIntoState() {
        val snap: PrivateTokenSnapshot = withContext(Dispatchers.IO) {
            runCatching { tokenStore.load() }.getOrDefault(PrivateTokenSnapshot())
        }
        localState.update {
            it.copy(
                plaidBackendTokenUrl = snap.backendCreateUrl,
                plaidBackendExchangeUrl = snap.backendExchangeUrl,
                plaidClientUserId = snap.clientUserId,
                plaidPrivateAuthTokenInput = snap.backendAuthToken,
                plaidPrivateAuthTokenSaved = snap.hasBackendAuthToken,
                plaidPrivateSessionTokenPreview = if (snap.hasPrivateSessionToken) {
                    PlaidLinkClient.maskTokenPreview(snap.privateSessionToken)
                } else {
                    ""
                },
                keyStoreStatus = snap.keyStoreStatus,
                namedVaultKeys = snap.namedKeys
            )
        }
    }

    fun loadAppIdentity(context: Context) {
        viewModelScope.launch {
            val identity = withContext(Dispatchers.IO) {
                runCatching { AppIdentityInspector.inspect(context) }.getOrNull()
            }
            if (identity != null) {
                localState.update { it.copy(appIdentity = identity) }
            }
        }
    }

    fun updateNewKeyAlias(alias: String) {
        localState.update { it.copy(newKeyAliasInput = alias) }
    }

    fun updateNewKeySecret(secret: String) {
        localState.update { it.copy(newKeySecretInput = secret) }
    }

    fun saveNamedVaultKey() {
        val alias = localState.value.newKeyAliasInput.trim()
        val secret = localState.value.newKeySecretInput.trim()
        if (alias.isEmpty() || secret.isEmpty()) {
            localState.update { it.copy(statusNotice = "Enter both a key alias and secret value") }
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tokenStore.saveNamedKey(alias, secret)
            }
            loadVaultIntoState()
            localState.update {
                it.copy(
                    newKeyAliasInput = "",
                    newKeySecretInput = "",
                    statusNotice = "Key '$alias' encrypted & stored in AndroidKeyStore Vault"
                )
            }
        }
    }

    fun deleteNamedVaultKey(alias: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tokenStore.deleteNamedKey(alias)
            }
            loadVaultIntoState()
            localState.update { it.copy(statusNotice = "Removed Keystore key '$alias'") }
        }
    }

    fun rotateKeyStoreKey() {
        viewModelScope.launch {
            val newStatus = withContext(Dispatchers.IO) {
                tokenStore.rotateVaultKey()
            }
            loadVaultIntoState()
            localState.update {
                it.copy(
                    keyStoreStatus = newStatus,
                    statusNotice = "Rotated AndroidKeyStore AES-256-GCM master key (${newStatus.keyAlias})"
                )
            }
        }
    }

    fun bootstrapAllPublicEndpoints() {
        viewModelScope.launch {
            val existingUrls = uiState.value.savedRelays.map { it.endpointUrl.trim().lowercase() }.toSet()
            val candidates = BlockchainDirectory.integrationConnectors.filter { preset ->
                val clean = preset.defaultUrl.trim()
                clean.length > "https://".length &&
                    (clean.startsWith("https://") || clean.startsWith("http://")) &&
                    clean.lowercase() !in existingUrls
            }
            if (candidates.isEmpty()) {
                localState.update { it.copy(statusNotice = "All Magic & Hub endpoints are already loaded in Relays") }
                return@launch
            }
            var added = 0
            withContext(Dispatchers.IO) {
                candidates.forEach { preset ->
                    runCatching {
                        repository.saveRelay(
                            RelayEndpointEntity(
                                name = preset.name,
                                chainName = preset.category,
                                ticker = when {
                                    preset.category.contains("Bitcoin") -> "BTC"
                                    preset.category.contains("Magic") -> "MAGIC"
                                    preset.category.contains("Domains") -> "RDAP"
                                    else -> "RPC"
                                },
                                protocolType = preset.protocolType,
                                endpointUrl = preset.defaultUrl.trim(),
                                probeMethod = preset.probeMethod,
                                probeParamsJson = "[]",
                                authHeaderName = preset.authHeaderHint,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        added++
                    }
                }
            }
            localState.update {
                it.copy(statusNotice = "Bootstrapped $added Magic & public chain endpoints into Relays")
            }
        }
    }

    val uiState: StateFlow<RelaysUiState> = combine(
        localState,
        repository.relays,
        repository.protocolSpecs
    ) { state, relays, allSpecs ->
        val q = state.searchQuery.trim().lowercase()
        val netSpecs = allSpecs.filter { it.specKind == "NETWORK" }.let { list ->
            if (q.isEmpty()) list else list.filter {
                it.name.lowercase().contains(q) ||
                    it.tickerOrEcosystem.lowercase().contains(q) ||
                    it.familyOrEncoding.lowercase().contains(q) ||
                    it.rpcDialect.lowercase().contains(q)
            }
        }
        val tokSpecs = allSpecs.filter { it.specKind == "TOKEN" }.let { list ->
            if (q.isEmpty()) list else list.filter {
                it.name.lowercase().contains(q) ||
                    it.tickerOrEcosystem.lowercase().contains(q) ||
                    it.familyOrEncoding.lowercase().contains(q)
            }
        }
        val integrations = if (q.isEmpty()) {
            BlockchainDirectory.integrationConnectors
        } else {
            BlockchainDirectory.integrationConnectors.filter {
                it.name.lowercase().contains(q) ||
                    it.category.lowercase().contains(q) ||
                    it.defaultUrl.lowercase().contains(q) ||
                    it.notes.lowercase().contains(q)
            }
        }
        state.copy(
            savedRelays = relays,
            filteredNetworkSpecs = netSpecs,
            filteredTokenSpecs = tokSpecs,
            filteredIntegrations = integrations
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = RelaysUiState()
    )

    fun selectTab(tab: RelaysSubTab) {
        localState.update { it.copy(activeTab = tab, statusNotice = null) }
    }

    fun updateSearchQuery(query: String) {
        localState.update { it.copy(searchQuery = query) }
    }

    fun openNewRelayDialog() {
        localState.update {
            it.copy(
                editorDraft = RelayDraft(
                    name = "Custom Relay",
                    chainName = "Bitcoin",
                    ticker = "BTC",
                    protocolType = "JSON_RPC",
                    endpointUrl = "http://127.0.0.1:8332",
                    probeMethod = "getblockchaininfo"
                )
            )
        }
    }

    fun openFromNetworkSpec(spec: ProtocolSpecEntity) {
        val protoType = if (spec.probeMethod.startsWith("GET ")) "REST_GET" else "JSON_RPC"
        localState.update {
            it.copy(
                editorDraft = RelayDraft(
                    name = "${spec.name} Relay",
                    chainName = spec.name,
                    ticker = spec.tickerOrEcosystem,
                    protocolType = protoType,
                    endpointUrl = "",
                    probeMethod = spec.probeMethod.ifBlank { "eth_blockNumber" },
                    probeParamsJson = spec.probeParamsJson.ifBlank { "[]" }
                )
            )
        }
    }

    fun openFromIntegrationPreset(preset: IntegrationConnectorPreset) {
        localState.update {
            it.copy(
                editorDraft = RelayDraft(
                    name = preset.name,
                    chainName = preset.category,
                    ticker = "API",
                    protocolType = preset.protocolType,
                    endpointUrl = preset.defaultUrl,
                    probeMethod = preset.probeMethod,
                    probeParamsJson = "[]",
                    authHeaderName = preset.authHeaderHint
                )
            )
        }
    }

    fun openEditRelay(entity: RelayEndpointEntity) {
        localState.update {
            it.copy(
                editorDraft = RelayDraft(
                    id = entity.id,
                    name = entity.name,
                    chainName = entity.chainName,
                    ticker = entity.ticker,
                    protocolType = entity.protocolType,
                    endpointUrl = entity.endpointUrl,
                    probeMethod = entity.probeMethod,
                    probeParamsJson = entity.probeParamsJson,
                    routingTimeoutMs = entity.routingTimeoutMs.toString(),
                    retryCount = entity.retryCount.toString(),
                    authHeaderName = entity.authHeaderName,
                    authHeaderValue = entity.authHeaderValue,
                    customHeadersText = entity.customHeadersText
                )
            )
        }
    }

    fun updateDraft(transform: (RelayDraft) -> RelayDraft) {
        localState.update { state ->
            state.copy(editorDraft = state.editorDraft?.let(transform))
        }
    }

    fun dismissEditor() {
        localState.update { it.copy(editorDraft = null) }
    }

    fun saveDraft() {
        val draft = localState.value.editorDraft ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveRelay(
                    RelayEndpointEntity(
                        id = draft.id,
                        name = draft.name.ifBlank { "${draft.chainName} Endpoint" },
                        chainName = draft.chainName.ifBlank { "Custom" },
                        ticker = draft.ticker.ifBlank { "RPC" },
                        protocolType = draft.protocolType,
                        endpointUrl = draft.endpointUrl.trim(),
                        probeMethod = draft.probeMethod.trim(),
                        probeParamsJson = draft.probeParamsJson.ifBlank { "[]" },
                        routingTimeoutMs = draft.routingTimeoutMs.toIntOrNull()?.coerceIn(1000, 60000) ?: 8000,
                        retryCount = draft.retryCount.toIntOrNull()?.coerceIn(1, 3) ?: 1,
                        authHeaderName = draft.authHeaderName.trim(),
                        authHeaderValue = draft.authHeaderValue.trim(),
                        customHeadersText = draft.customHeadersText.trim(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }.onSuccess {
                localState.update { it.copy(editorDraft = null, statusNotice = "Relay connector auto-saved to Room") }
            }.onFailure { err ->
                localState.update { it.copy(editorDraft = null, statusNotice = "Failed to save relay: ${err.message}") }
            }
        }
    }

    fun deleteRelay(id: Long) {
        viewModelScope.launch {
            runCatching { repository.deleteRelay(id) }
        }
    }

    fun probeRelay(entity: RelayEndpointEntity) {
        viewModelScope.launch {
            localState.update { it.copy(probingIds = it.probingIds + entity.id) }
            val result = networkClient.probeEndpoint(entity)
            runCatching {
                repository.saveRelay(
                    entity.copy(
                        lastStatus = result.statusLabel,
                        lastLatencyMs = result.latencyMs,
                        lastResponseSnippet = result.responseSnippet,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            localState.update { it.copy(probingIds = it.probingIds - entity.id) }
        }
    }

    // Read/Write Protocol Specs CRUD
    fun openNewSpecDialog(specKind: String) {
        localState.update {
            it.copy(
                specDraft = ProtocolSpecDraft(
                    specKind = specKind,
                    name = if (specKind == "NETWORK") "Custom Chain" else "Custom Token Spec",
                    tickerOrEcosystem = if (specKind == "NETWORK") "CUSTOM" else "Multi-Chain",
                    familyOrEncoding = if (specKind == "NETWORK") "EVM / UTXO" else "JSON / ABI",
                    chainIdOrInterface = if (specKind == "NETWORK") "Chain ID: 1" else "Interface spec",
                    rpcDialect = if (specKind == "NETWORK") "JSON-RPC" else "",
                    probeMethod = if (specKind == "NETWORK") "eth_blockNumber" else "",
                    blockTimeTarget = if (specKind == "NETWORK") "~2 s" else ""
                )
            )
        }
    }

    fun openEditSpec(spec: ProtocolSpecEntity) {
        localState.update {
            it.copy(
                specDraft = ProtocolSpecDraft(
                    id = spec.id,
                    specKind = spec.specKind,
                    name = spec.name,
                    tickerOrEcosystem = spec.tickerOrEcosystem,
                    familyOrEncoding = spec.familyOrEncoding,
                    chainIdOrInterface = spec.chainIdOrInterface,
                    addressEncoding = spec.addressEncoding,
                    rpcDialect = spec.rpcDialect,
                    probeMethod = spec.probeMethod,
                    probeParamsJson = spec.probeParamsJson,
                    blockTimeTarget = spec.blockTimeTarget,
                    notes = spec.notes
                )
            )
        }
    }

    fun updateSpecDraft(transform: (ProtocolSpecDraft) -> ProtocolSpecDraft) {
        localState.update { state ->
            state.copy(specDraft = state.specDraft?.let(transform))
        }
    }

    fun dismissSpecEditor() {
        localState.update { it.copy(specDraft = null) }
    }

    fun saveSpecDraft() {
        val draft = localState.value.specDraft ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveProtocolSpec(
                    ProtocolSpecEntity(
                        id = draft.id,
                        specKind = draft.specKind,
                        name = draft.name.trim().ifBlank { "Unnamed Spec" },
                        tickerOrEcosystem = draft.tickerOrEcosystem.trim(),
                        familyOrEncoding = draft.familyOrEncoding.trim(),
                        chainIdOrInterface = draft.chainIdOrInterface.trim(),
                        addressEncoding = draft.addressEncoding.trim(),
                        rpcDialect = draft.rpcDialect.trim(),
                        probeMethod = draft.probeMethod.trim(),
                        probeParamsJson = draft.probeParamsJson.trim().ifBlank { "[]" },
                        blockTimeTarget = draft.blockTimeTarget.trim(),
                        notes = draft.notes.trim(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }.onSuccess {
                localState.update {
                    it.copy(specDraft = null, statusNotice = "Reference spec saved to Room")
                }
            }.onFailure { err ->
                localState.update {
                    it.copy(specDraft = null, statusNotice = "Unable to save spec: ${err.message}")
                }
            }
        }
    }

    fun deleteSpec(id: Long) {
        viewModelScope.launch {
            runCatching { repository.deleteProtocolSpec(id) }
                .onSuccess { localState.update { it.copy(statusNotice = "Reference spec deleted") } }
        }
    }

    fun resetDefaultSpecs() {
        viewModelScope.launch {
            runCatching { repository.resetDefaultSpecs() }
                .onSuccess { localState.update { it.copy(statusNotice = "Default A–Z reference specs restored") } }
        }
    }

    fun buildAllSpecsJson(): String {
        val current = uiState.value
        return repository.serializeSpecsToJson(current.filteredNetworkSpecs + current.filteredTokenSpecs)
    }

    fun stageSpecsToDispatchOutbox() {
        val json = buildAllSpecsJson()
        viewModelScope.launch {
            runCatching {
                repository.saveDispatchMessage(
                    DispatchMessageEntity(
                        boxType = "OUTBOX",
                        subject = "CoreLens Reference Specs Export (${uiState.value.filteredNetworkSpecs.size} chains)",
                        senderDomain = "corelens.local",
                        senderEmail = "dispatch@corelens.local",
                        recipientEmail = "",
                        targetWebhookUrl = "",
                        payloadBody = json,
                        status = "DRAFT"
                    )
                )
            }.onSuccess {
                localState.update { it.copy(statusNotice = "Staged reference specs JSON in Dispatch Outbox") }
            }
        }
    }

    // Live ICANN RDAP Lookup
    fun updateRdapDomain(domain: String) {
        localState.update { it.copy(rdapDomainInput = domain) }
    }

    fun runRdapLookup(domainOverride: String? = null) {
        val query = domainOverride ?: localState.value.rdapDomainInput
        if (domainOverride != null) {
            localState.update { it.copy(rdapDomainInput = domainOverride) }
        }
        viewModelScope.launch {
            localState.update { it.copy(rdapLoading = true) }
            val result = networkClient.lookupDomainRdap(query)
            localState.update { it.copy(rdapLoading = false, rdapResult = result) }
        }
    }

    // Sign in with Plaid (Production Backend + Keystore Private Token Vault)
    fun setPlaidEnvironment(env: PlaidEnvironment) {
        localState.update { it.copy(plaidEnvironment = env, plaidErrorMessage = null) }
    }

    fun updatePlaidBackendTokenUrl(url: String) {
        localState.update { it.copy(plaidBackendTokenUrl = url, plaidErrorMessage = null) }
    }

    fun updatePlaidBackendExchangeUrl(url: String) {
        localState.update { it.copy(plaidBackendExchangeUrl = url) }
    }

    fun updatePlaidClientUserId(userId: String) {
        localState.update { it.copy(plaidClientUserId = userId) }
    }

    fun updatePlaidPrivateAuthToken(token: String) {
        localState.update { it.copy(plaidPrivateAuthTokenInput = token, plaidErrorMessage = null) }
    }

    fun updatePlaidDirectLinkToken(token: String) {
        localState.update { it.copy(plaidDirectLinkToken = token, plaidErrorMessage = null) }
    }

    fun savePrivateVaultConfig() {
        val current = localState.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tokenStore.saveBackendConfig(
                    createUrl = current.plaidBackendTokenUrl,
                    exchangeUrl = current.plaidBackendExchangeUrl,
                    clientUserId = current.plaidClientUserId,
                    backendAuthToken = current.plaidPrivateAuthTokenInput
                )
            }
            localState.update {
                it.copy(
                    plaidPrivateAuthTokenSaved = current.plaidPrivateAuthTokenInput.isNotBlank(),
                    plaidStatusMessage = "Private backend config & token encrypted in Android Keystore"
                )
            }
        }
    }

    fun wipePrivateVault() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tokenStore.clearAll()
            }
            localState.update {
                it.copy(
                    plaidBackendTokenUrl = "",
                    plaidBackendExchangeUrl = "",
                    plaidClientUserId = "corelens_user_1",
                    plaidPrivateAuthTokenInput = "",
                    plaidPrivateAuthTokenSaved = false,
                    plaidPrivateSessionTokenPreview = "",
                    plaidDirectLinkToken = "",
                    plaidSessionResult = null,
                    plaidErrorMessage = null,
                    plaidStatusMessage = "Private token vault wiped from Android Keystore"
                )
            }
        }
    }

    fun startPlaidSignIn() {
        val current = localState.value
        val directToken = current.plaidDirectLinkToken.trim()

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                tokenStore.saveBackendConfig(
                    createUrl = current.plaidBackendTokenUrl,
                    exchangeUrl = current.plaidBackendExchangeUrl,
                    clientUserId = current.plaidClientUserId,
                    backendAuthToken = current.plaidPrivateAuthTokenInput
                )
            }

            if (directToken.isNotEmpty()) {
                if (directToken.any { it.isWhitespace() }) {
                    localState.update {
                        it.copy(
                            plaidLoading = false,
                            plaidStatusMessage = null,
                            plaidErrorMessage = "Invalid link_token format (contains whitespace)"
                        )
                    }
                    return@launch
                }
                localState.update {
                    it.copy(
                        plaidPrivateAuthTokenSaved = current.plaidPrivateAuthTokenInput.isNotBlank(),
                        plaidErrorMessage = null,
                        plaidStatusMessage = "Launching Plaid Link with server-issued link_token…",
                        pendingPlaidLinkToken = directToken
                    )
                }
                return@launch
            }

            localState.update {
                it.copy(
                    plaidPrivateAuthTokenSaved = current.plaidPrivateAuthTokenInput.isNotBlank(),
                    plaidLoading = true,
                    plaidErrorMessage = null,
                    plaidStatusMessage = "Requesting link_token from backend…"
                )
            }
            val tokenResult = plaidClient.createLinkToken(
                environment = current.plaidEnvironment,
                backendCreateTokenUrl = current.plaidBackendTokenUrl,
                privateAuthToken = current.plaidPrivateAuthTokenInput,
                clientUserId = current.plaidClientUserId
            )
            if (tokenResult.success && !tokenResult.linkToken.isNullOrBlank()) {
                localState.update {
                    it.copy(
                        plaidLoading = false,
                        plaidStatusMessage = "Launching Plaid Link (${tokenResult.sourceLabel})…",
                        pendingPlaidLinkToken = tokenResult.linkToken
                    )
                }
            } else {
                localState.update {
                    it.copy(
                        plaidLoading = false,
                        plaidStatusMessage = null,
                        plaidErrorMessage = tokenResult.errorMessage ?: "Unable to obtain Plaid link_token"
                    )
                }
            }
        }
    }

    fun consumePendingPlaidLinkToken() {
        localState.update { it.copy(pendingPlaidLinkToken = null) }
    }

    fun onPlaidLaunchError(message: String) {
        localState.update {
            it.copy(
                pendingPlaidLinkToken = null,
                plaidLoading = false,
                plaidStatusMessage = null,
                plaidErrorMessage = message
            )
        }
    }

    fun handlePlaidLinkSuccess(success: LinkSuccess) {
        val instName = success.metadata.institution?.name ?: "Connected Institution"
        val instId = success.metadata.institution?.id ?: "n/a"
        val accounts = success.metadata.accounts.map { acc ->
            PlaidLinkedAccountSummary(
                id = acc.id,
                name = acc.name ?: "Account",
                mask = acc.mask ?: "****",
                subtype = acc.subtype?.json ?: acc.subtype?.toString().orEmpty()
            )
        }
        val publicToken = success.publicToken
        val current = localState.value
        val preview = PlaidLinkClient.maskTokenPreview(publicToken)

        localState.update {
            it.copy(
                plaidErrorMessage = null,
                plaidStatusMessage = "Plaid Link succeeded for $instName",
                plaidSessionResult = PlaidLinkSessionResult(
                    institutionName = instName,
                    institutionId = instId,
                    publicTokenPreview = preview,
                    accounts = accounts,
                    exchangeStatus = "Exchanging public_token with backend…"
                )
            )
        }

        viewModelScope.launch {
            val exchangeResult = plaidClient.exchangePublicToken(
                environment = current.plaidEnvironment,
                publicToken = publicToken,
                institutionName = instName,
                institutionId = instId,
                backendExchangeUrl = current.plaidBackendExchangeUrl,
                privateAuthToken = current.plaidPrivateAuthTokenInput,
                clientUserId = current.plaidClientUserId
            )
            var sessionPreview: String? = null
            if (!exchangeResult.privateSessionToken.isNullOrBlank()) {
                withContext(Dispatchers.IO) {
                    tokenStore.savePrivateSessionToken(exchangeResult.privateSessionToken)
                }
                sessionPreview = PlaidLinkClient.maskTokenPreview(exchangeResult.privateSessionToken)
            }
            localState.update { state ->
                state.copy(
                    plaidPrivateSessionTokenPreview = sessionPreview ?: state.plaidPrivateSessionTokenPreview,
                    plaidSessionResult = state.plaidSessionResult?.copy(
                        exchangeStatus = exchangeResult.statusMessage,
                        itemId = exchangeResult.itemId,
                        privateSessionTokenPreview = sessionPreview
                    )
                )
            }
        }
    }

    fun handlePlaidLinkExit(exit: LinkExit) {
        val errMsg = exit.error?.displayMessage?.takeIf { it.isNotBlank() }
            ?: exit.error?.errorMessage?.takeIf { it.isNotBlank() }
        localState.update {
            it.copy(
                plaidLoading = false,
                plaidStatusMessage = if (errMsg == null) "Plaid Link closed by user" else null,
                plaidErrorMessage = errMsg
            )
        }
    }

    class Factory(
        private val repository: CoreLensRepository,
        private val tokenStore: PrivateTokenStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RelaysViewModel(repository, tokenStore) as T
        }
    }
}
