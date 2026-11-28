package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.rpc.PlaidEnvironment
import com.example.ui.components.KeyValueRow
import com.example.ui.components.StatusPill
import com.example.ui.theme.CoreLensTheme
import com.example.ui.theme.MonoTextStyle
import com.example.ui.viewmodel.RelaysUiState
import com.plaid.link.OpenPlaidLink
import com.plaid.link.Plaid
import com.plaid.link.configuration.linkTokenConfiguration
import com.plaid.link.result.LinkExit
import com.plaid.link.result.LinkSuccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaidLinkCard(
    uiState: RelaysUiState,
    onEnvironmentSelect: (PlaidEnvironment) -> Unit,
    onBackendTokenUrlChange: (String) -> Unit,
    onBackendExchangeUrlChange: (String) -> Unit,
    onClientUserIdChange: (String) -> Unit,
    onPrivateAuthTokenChange: (String) -> Unit,
    onDirectLinkTokenChange: (String) -> Unit,
    onSavePrivateVault: () -> Unit,
    onWipePrivateVault: () -> Unit,
    onStartSignIn: () -> Unit,
    onConsumePendingToken: () -> Unit,
    onLaunchError: (String) -> Unit,
    onLinkSuccess: (LinkSuccess) -> Unit,
    onLinkExit: (LinkExit) -> Unit
) {
    val context = LocalContext.current
    val ext = CoreLensTheme.extendedColors
    var showPrivateToken by remember { mutableStateOf(false) }

    val plaidLauncher = rememberLauncherForActivityResult(OpenPlaidLink()) { result ->
        when (result) {
            is LinkSuccess -> onLinkSuccess(result)
            is LinkExit -> onLinkExit(result)
        }
    }

    val pendingToken = uiState.pendingPlaidLinkToken
    LaunchedEffect(pendingToken) {
        if (!pendingToken.isNullOrBlank()) {
            onConsumePendingToken()
            runCatching {
                val hostContext = context.findActivityOrSelf()
                val config = linkTokenConfiguration {
                    token = pendingToken.trim()
                }
                val session = Plaid.createPlaidLinkSession(hostContext, config)
                plaidLauncher.launch(session)
            }.onFailure { err ->
                onLaunchError(err.message ?: "Unable to open Plaid Link session")
            }
        }
    }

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
                    imageVector = Icons.Outlined.AccountBalance,
                    contentDescription = stringResource(R.string.plaid_card_title),
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = stringResource(R.string.plaid_card_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.plaid_card_subtitle),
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
                    label = "Zero Secrets in APK",
                    color = ext.valid,
                    containerColor = ext.valid.copy(alpha = 0.14f)
                )
                StatusPill(
                    label = if (uiState.plaidPrivateAuthTokenSaved) {
                        "Keystore Vault: Locked Token"
                    } else {
                        "Keystore AES-256-GCM Ready"
                    },
                    color = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PlaidEnvironment.entries.forEach { env ->
                    FilterChip(
                        selected = uiState.plaidEnvironment == env,
                        onClick = { onEnvironmentSelect(env) },
                        label = { Text(env.label) },
                        modifier = Modifier.testTag("plaid_env_${env.name.lowercase()}")
                    )
                }
            }

            OutlinedTextField(
                value = uiState.plaidBackendTokenUrl,
                onValueChange = onBackendTokenUrlChange,
                label = { Text("Backend /api/plaid/create_link_token URL (https://)") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plaid_backend_token_url")
            )

            OutlinedTextField(
                value = uiState.plaidBackendExchangeUrl,
                onValueChange = onBackendExchangeUrlChange,
                label = { Text("Backend /api/plaid/exchange_public_token URL (https://)") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plaid_backend_exchange_url")
            )

            OutlinedTextField(
                value = uiState.plaidClientUserId,
                onValueChange = onClientUserIdChange,
                label = { Text("Client User ID") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plaid_client_user_id")
            )

            OutlinedTextField(
                value = uiState.plaidPrivateAuthTokenInput,
                onValueChange = onPrivateAuthTokenChange,
                label = { Text("Private Backend Bearer Token (encrypted in Keystore)") },
                singleLine = true,
                textStyle = MonoTextStyle,
                visualTransformation = if (showPrivateToken) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showPrivateToken = !showPrivateToken }) {
                        Icon(
                            imageVector = if (showPrivateToken) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = "Toggle private token visibility"
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plaid_private_auth_token")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSavePrivateVault,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("plaid_save_vault_button")
                ) {
                    Icon(Icons.Outlined.Key, contentDescription = "Save private token")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save to Vault")
                }
                OutlinedButton(
                    onClick = onWipePrivateVault,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("plaid_wipe_vault_button")
                ) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = "Wipe private vault")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Wipe Vault")
                }
            }

            OutlinedTextField(
                value = uiState.plaidDirectLinkToken,
                onValueChange = onDirectLinkTokenChange,
                label = { Text("Or paste server-issued link_token directly") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plaid_direct_link_token")
            )

            Button(
                onClick = onStartSignIn,
                enabled = !uiState.plaidLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("plaid_sign_in_button")
            ) {
                if (uiState.plaidLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = stringResource(R.string.plaid_sign_in_button)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (uiState.plaidLoading) "Contacting Backend…" else stringResource(R.string.plaid_sign_in_button))
            }

            if (uiState.plaidPrivateSessionTokenPreview.isNotBlank()) {
                KeyValueRow(
                    keyLabel = "Private Session Token",
                    valueText = uiState.plaidPrivateSessionTokenPreview,
                    monoValue = true
                )
            }

            if (!uiState.plaidStatusMessage.isNullOrBlank()) {
                Text(
                    text = uiState.plaidStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            if (!uiState.plaidErrorMessage.isNullOrBlank()) {
                Text(
                    text = uiState.plaidErrorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            val session = uiState.plaidSessionResult
            if (session != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                StatusPill(
                    label = "Connected: ${session.institutionName}",
                    color = ext.valid,
                    containerColor = ext.valid.copy(alpha = 0.14f)
                )
                KeyValueRow("Institution ID", session.institutionId, monoValue = true)
                KeyValueRow("Public Token", session.publicTokenPreview, monoValue = true)
                KeyValueRow("Exchange Status", session.exchangeStatus)
                if (!session.itemId.isNullOrBlank()) {
                    KeyValueRow("Plaid Item ID", session.itemId, monoValue = true)
                }
                if (!session.privateSessionTokenPreview.isNullOrBlank()) {
                    KeyValueRow("Vault Session Token", session.privateSessionTokenPreview, monoValue = true)
                }
                session.accounts.forEach { acct ->
                    KeyValueRow(
                        keyLabel = "${acct.name} (${acct.subtype})",
                        valueText = "•••• ${acct.mask}",
                        monoValue = true
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivityOrSelf(): Context = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivityOrSelf() ?: this
    else -> this
}
