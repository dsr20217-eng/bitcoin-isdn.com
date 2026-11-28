package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Outbox
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoTextStyle
import com.example.ui.viewmodel.NodeUiState
import com.example.ui.viewmodel.NodeViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NodeSnapshotUploadSection(
    uiState: NodeUiState,
    viewModel: NodeViewModel
) {
    val context = LocalContext.current
    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val payload = viewModel.buildDatedTelemetrySnapshotJson()
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                title = "Upload Dated Mempool & Node Snapshot",
                subtitle = "Captures UTC date, chain height, mempool tx/bytes & -netinfo to server or file",
                icon = Icons.Outlined.CloudUpload
            )

            OutlinedTextField(
                value = uiState.snapshotUploadUrl,
                onValueChange = {
                    viewModel.updateSnapshotUploadFields(it, uiState.snapshotAuthHeader, uiState.snapshotAuthToken)
                },
                label = { Text("Upload Server / Webhook URL") },
                singleLine = true,
                textStyle = MonoTextStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("snapshot_upload_url_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = uiState.snapshotAuthHeader,
                    onValueChange = {
                        viewModel.updateSnapshotUploadFields(uiState.snapshotUploadUrl, it, uiState.snapshotAuthToken)
                    },
                    label = { Text("Auth Header") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = uiState.snapshotAuthToken,
                    onValueChange = {
                        viewModel.updateSnapshotUploadFields(uiState.snapshotUploadUrl, uiState.snapshotAuthHeader, it)
                    },
                    label = { Text("Auth Token") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f)
                )
            }

            if (uiState.snapshotFeedback != null) {
                Text(
                    text = uiState.snapshotFeedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = viewModel::uploadSnapshotToServer,
                    enabled = !uiState.snapshotUploading,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("upload_snapshot_button")
                ) {
                    if (uiState.snapshotUploading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.CloudUpload, contentDescription = "Upload snapshot")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (uiState.snapshotUploading) "Uploading…" else "Upload Snapshot")
                }

                OutlinedButton(
                    onClick = {
                        runCatching { saveJsonLauncher.launch("corelens_node_mempool_snapshot.json") }
                            .onFailure {
                                Toast.makeText(context, "No document saver available on device", Toast.LENGTH_SHORT).show()
                            }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("save_snapshot_file_button")
                ) {
                    Icon(Icons.Outlined.SaveAlt, contentDescription = "Save snapshot JSON")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save .JSON")
                }

                OutlinedButton(
                    onClick = viewModel::stageSnapshotInOutbox,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("stage_snapshot_outbox_button")
                ) {
                    Icon(Icons.Outlined.Outbox, contentDescription = "Stage in Outbox")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Stage Outbox")
                }
            }
        }
    }
}
