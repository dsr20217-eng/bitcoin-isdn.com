package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AppSigningIdentity
import com.example.core.IntegrationConnectorPreset
import com.example.data.local.KeyStoreStatusInfo
import com.example.data.local.VaultKeyEntry
import com.example.data.rpc.RdapLookupResult
import com.example.ui.components.CopyableMonoBlock
import com.example.ui.components.KeyValueRow
import com.example.ui.components.StatusPill
import com.example.ui.theme.CoreLensTheme
import com.example.ui.theme.MonoTextStyle
import com.example.ui.viewmodel.ProtocolSpecDraft

@Composable
fun WhitepaperLinkCard(
    onOpenWhitepaper: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = stringResource(R.string.whitepaper_title),
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = stringResource(R.string.whitepaper_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.whitepaper_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenWhitepaper,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("open_whitepaper_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = stringResource(R.string.whitepaper_open_button)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.whitepaper_open_button))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RdapLookupCard(
    domainInput: String,
    isLoading: Boolean,
    result: RdapLookupResult?,
    onDomainChange: (String) -> Unit,
    onRunLookup: (String?) -> Unit
) {
    val ext = CoreLensTheme.extendedColors
    val quickDomains = listOf(
        "icann.org",
        "whois.org",
        "godaddy.com",
        "domain.com",
        "wisdom.io"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Public,
                    contentDescription = "ICANN RDAP lookup",
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text("Live ICANN / WHOIS RDAP Lookup", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Queries https://rdap.org/domain/... for registrar, status & nameservers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                quickDomains.forEach { d ->
                    FilterChip(
                        selected = domainInput.equals(d, ignoreCase = true),
                        onClick = { onRunLookup(d) },
                        label = { Text(d) },
                        modifier = Modifier.testTag("rdap_chip_${d.replace('.', '_')}")
                    )
                }
            }

            OutlinedTextField(
                value = domainInput,
                onValueChange = onDomainChange,
                label = { Text("Domain Name (e.g. icann.org, godaddy.com)") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rdap_domain_input")
            )

            Button(
                onClick = { onRunLookup(null) },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("rdap_lookup_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.Search, contentDescription = "Lookup domain")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isLoading) "Querying RDAP…" else "Query ICANN RDAP")
            }

            if (result != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (result.success) {
                    StatusPill(
                        label = "RDAP OK · ${result.latencyMs} ms",
                        color = ext.valid,
                        containerColor = ext.valid.copy(alpha = 0.14f)
                    )
                    KeyValueRow("Domain", result.domain, monoValue = true)
                    KeyValueRow("Status", result.statusTags)
                    KeyValueRow("Nameservers", result.nameservers, monoValue = true)
                    KeyValueRow("Events", result.eventsSummary)
                    if (result.rawJson.isNotBlank()) {
                        CopyableMonoBlock(
                            label = "RDAP JSON Response",
                            value = result.rawJson,
                            testTag = "rdap_response_json",
                            maxLines = 8
                        )
                    }
                } else {
                    StatusPill(
                        label = "RDAP Error",
                        color = MaterialTheme.colorScheme.error,
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                    Text(
                        text = result.errorMessage ?: "Lookup failed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
fun IntegrationPresetCard(
    preset: IntegrationConnectorPreset,
    onConfigure: () -> Unit
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(preset.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = preset.category,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                StatusPill(
                    label = preset.protocolType,
                    color = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            KeyValueRow("Endpoint", preset.defaultUrl, monoValue = true)
            KeyValueRow("Probe", preset.probeMethod, monoValue = true)
            if (preset.authHeaderHint.isNotBlank()) {
                KeyValueRow("Auth Header", preset.authHeaderHint, monoValue = true)
            }
            Text(
                text = preset.notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onConfigure,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("preset_connect_${preset.id}")
            ) {
                Icon(Icons.Outlined.AddLink, contentDescription = "Configure connector")
                Spacer(modifier = Modifier.width(6.dp))
                Text("Configure & Connect")
            }
            if (!preset.externalDocsUrl.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(preset.externalDocsUrl))
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("preset_open_docs_${preset.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "Open external link"
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open External Link")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProtocolSpecEditorDialog(
    draft: ProtocolSpecDraft,
    onUpdate: ((ProtocolSpecDraft) -> ProtocolSpecDraft) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (draft.id == 0L) "Add Protocol Spec" else "Edit Protocol Spec")
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close dialog")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("NETWORK", "TOKEN").forEach { kind ->
                        FilterChip(
                            selected = draft.specKind == kind,
                            onClick = { onUpdate { it.copy(specKind = kind) } },
                            label = { Text(kind) }
                        )
                    }
                }
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { v -> onUpdate { it.copy(name = v) } },
                    label = { Text(if (draft.specKind == "NETWORK") "Network Name" else "Token Standard") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spec_editor_name")
                )
                OutlinedTextField(
                    value = draft.tickerOrEcosystem,
                    onValueChange = { v -> onUpdate { it.copy(tickerOrEcosystem = v) } },
                    label = { Text(if (draft.specKind == "NETWORK") "Ticker" else "Ecosystem") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = draft.familyOrEncoding,
                    onValueChange = { v -> onUpdate { it.copy(familyOrEncoding = v) } },
                    label = { Text(if (draft.specKind == "NETWORK") "Consensus / Family" else "Encoding Model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = draft.chainIdOrInterface,
                    onValueChange = { v -> onUpdate { it.copy(chainIdOrInterface = v) } },
                    label = { Text(if (draft.specKind == "NETWORK") "Chain Identifier" else "Interface Spec") },
                    singleLine = true,
                    textStyle = MonoTextStyle,
                    modifier = Modifier.fillMaxWidth()
                )
                if (draft.specKind == "NETWORK") {
                    OutlinedTextField(
                        value = draft.addressEncoding,
                        onValueChange = { v -> onUpdate { it.copy(addressEncoding = v) } },
                        label = { Text("Address Encoding") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draft.rpcDialect,
                        onValueChange = { v -> onUpdate { it.copy(rpcDialect = v) } },
                        label = { Text("RPC Dialect") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draft.probeMethod,
                        onValueChange = { v -> onUpdate { it.copy(probeMethod = v) } },
                        label = { Text("Probe Method / Path") },
                        singleLine = true,
                        textStyle = MonoTextStyle,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draft.blockTimeTarget,
                        onValueChange = { v -> onUpdate { it.copy(blockTimeTarget = v) } },
                        label = { Text("Block Time Target") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = draft.notes,
                    onValueChange = { v -> onUpdate { it.copy(notes = v) } },
                    label = { Text("Technical / Routing Notes") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                modifier = Modifier.testTag("spec_editor_save_button")
            ) {
                Text("Save Spec")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeystoreIdentityAndVaultCard(
    identity: AppSigningIdentity?,
    keyStoreStatus: KeyStoreStatusInfo,
    namedKeys: List<VaultKeyEntry>,
    newAlias: String,
    newSecret: String,
    onAliasChange: (String) -> Unit,
    onSecretChange: (String) -> Unit,
    onSaveKey: () -> Unit,
    onDeleteKey: (String) -> Unit,
    onRotateMasterKey: () -> Unit
) {
    val ext = CoreLensTheme.extendedColors
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = stringResource(R.string.keystore_card_title),
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = stringResource(R.string.keystore_card_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.keystore_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = if (keyStoreStatus.keyPresent) "AES-256-GCM Active" else "AndroidKeyStore Ready",
                    color = ext.valid,
                    containerColor = ext.valid.copy(alpha = 0.14f)
                )
                StatusPill(
                    label = "${namedKeys.size} Stored Keys",
                    color = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            }

            if (identity != null) {
                KeyValueRow("App Name", identity.appName)
                KeyValueRow("Package ID", identity.packageName, monoValue = true)
                KeyValueRow("Version", "${identity.versionName} (code ${identity.versionCode})", monoValue = true)
                KeyValueRow("Signing Cert Subject", identity.certSubject, monoValue = true)
                CopyableMonoBlock(
                    label = "Release Keystore SHA-256",
                    value = identity.sha256Fingerprint,
                    testTag = "keystore_sha256_block",
                    maxLines = 2
                )
                CopyableMonoBlock(
                    label = "Release Keystore SHA-1",
                    value = identity.sha1Fingerprint,
                    testTag = "keystore_sha1_block",
                    maxLines = 2
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            KeyValueRow("Keystore Provider", keyStoreStatus.provider, monoValue = true)
            KeyValueRow("Master Key Alias", keyStoreStatus.keyAlias, monoValue = true)
            KeyValueRow("Cipher Suite", keyStoreStatus.algorithm, monoValue = true)

            OutlinedButton(
                onClick = onRotateMasterKey,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("rotate_keystore_key_button")
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Rotate AES Key")
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rotate AndroidKeyStore AES-256 Key")
            }

            OutlinedTextField(
                value = newAlias,
                onValueChange = onAliasChange,
                label = { Text("Runtime Key Alias (e.g. MAGIC_SECRET_KEY, GODADDY_API)") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("keystore_new_alias_input")
            )
            OutlinedTextField(
                value = newSecret,
                onValueChange = onSecretChange,
                label = { Text("Secret Key / Token Value (Encrypted at rest)") },
                singleLine = true,
                textStyle = MonoTextStyle,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("keystore_new_secret_input")
            )
            Button(
                onClick = onSaveKey,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("keystore_save_named_key_button")
            ) {
                Icon(Icons.Outlined.Key, contentDescription = "Encrypt & Save Key")
                Spacer(modifier = Modifier.width(6.dp))
                Text("Encrypt & Add Keystore Key")
            }

            if (namedKeys.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                namedKeys.forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.alias, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = entry.maskedPreview,
                                style = MonoTextStyle,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        IconButton(
                            onClick = { onDeleteKey(entry.alias) },
                            modifier = Modifier.testTag("delete_keystore_key_${entry.alias}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete ${entry.alias}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
