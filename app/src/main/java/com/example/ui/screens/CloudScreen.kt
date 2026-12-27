package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.CloudConfig
import com.example.data.model.CloudDeployState
import com.example.engine.XmltvDateParser
import com.example.ui.EpgUiState
import com.example.ui.components.CopyableUrlRow
import com.example.ui.components.SectionCard
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloudScreen(
    uiState: EpgUiState,
    onDeployToCloud: (CloudConfig) -> Unit,
    onTriggerCloudRebuild: (CloudConfig) -> Unit,
    onSaveCloudConfig: (CloudConfig) -> Unit,
    onToggleAutoPush: (Boolean) -> Unit,
    onCopyText: (String, String) -> Unit,
    workflowYamlProvider: (branch: String, cronHourUtc: Int) -> String,
    pythonScriptProvider: () -> String,
    modifier: Modifier = Modifier,
) {
    var owner by rememberSaveable { mutableStateOf(uiState.cloudConfig.githubOwner.ifBlank { "moon123frenky" }) }
    var repo by rememberSaveable { mutableStateOf(uiState.cloudConfig.githubRepo.ifBlank { "Epg" }) }
    var branch by rememberSaveable { mutableStateOf(uiState.cloudConfig.githubBranch.ifBlank { "main" }) }
    var token by rememberSaveable { mutableStateOf(uiState.cloudConfig.githubToken) }
    var cronHourUtc by rememberSaveable { mutableIntStateOf(uiState.cloudConfig.cloudCronHourUtc) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var showManualCode by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.cloudConfig) {
        if (owner.isBlank() && uiState.cloudConfig.githubOwner.isNotBlank()) {
            owner = uiState.cloudConfig.githubOwner
        }
        if (token.isBlank() && uiState.cloudConfig.githubToken.isNotBlank()) {
            token = uiState.cloudConfig.githubToken
        }
    }

    val draftConfig = uiState.cloudConfig.copy(
        githubOwner = owner.trim(),
        githubRepo = repo.trim().ifBlank { "Epg" },
        githubBranch = branch.trim().ifBlank { "main" },
        githubToken = token.trim(),
        cloudCronHourUtc = cronHourUtc,
    )
    val isWorking = uiState.cloudDeployState is CloudDeployState.Working
    val previewCloudUrl = uiState.cloudConfig.lastCloudUrl.ifBlank { draftConfig.computedRawUrl }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Intro banner
        item {
            SectionCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "24/7 Cloud EPG Hosting",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    Text(
                        text = "Podignite objedinjeni Ex-YU EPG na besplatni GitHub Cloud. GitHub Actions će automatski svaki dan preuzimati svih 6 linkova, spajati ih u jedan epg.xml.gz i posluživati jedan stalni HTTPS link za vaš IPTV player — čak i kad vam je mobitel ugašen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (previewCloudUrl.isNotBlank()) {
                        CopyableUrlRow(
                            label = "Vaš stalni Cloud HTTPS link za IPTV player",
                            url = previewCloudUrl,
                            badgeText = if (uiState.cloudConfig.lastDeployedAt != null) "ONLINE" else "PREGLED",
                            badgeColor = if (uiState.cloudConfig.lastDeployedAt != null) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            copyButtonTag = "cloud_tab_copy_url_button",
                            onCopy = { onCopyText(previewCloudUrl, "Cloud EPG link kopiran") },
                        )
                    }

                    uiState.cloudConfig.lastDeployedAt?.let { deployedAt ->
                        Text(
                            text = "Zadnja objava: ${XmltvDateParser.formatLocalDateTime(deployedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }

        // Deploy Status Feedback Banner
        if (uiState.cloudDeployState !is CloudDeployState.Idle) {
            item {
                when (val st = uiState.cloudDeployState) {
                    is CloudDeployState.Working -> {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = st.stepMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    is CloudDeployState.Success -> {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                text = st.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            )
                        }
                    }

                    is CloudDeployState.Error -> {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                text = st.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            )
                        }
                    }

                    CloudDeployState.Idle -> Unit
                }
            }
        }

        // 1-Click GitHub Cloud Setup Form
        item {
            SectionCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Direktna objava na GitHub Cloud",
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }

                    OutlinedTextField(
                        value = owner,
                        onValueChange = { owner = it },
                        label = { Text("GitHub korisničko ime (npr. marko99)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_owner_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = repo,
                            onValueChange = { repo = it },
                            label = { Text("Repozitorij") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("github_repo_input"),
                        )
                        OutlinedTextField(
                            value = branch,
                            onValueChange = { branch = it },
                            label = { Text("Grana") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f),
                        )
                    }

                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text("GitHub Personal Access Token") },
                        supportingText = {
                            Text("GitHub → Settings → Developer settings → Tokens (classic) s dozvolama 'repo' i 'workflow'.")
                        },
                        singleLine = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Prikaži ili sakrij token",
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_token_input"),
                    )

                    Text(
                        text = "Dnevno automatsko ažuriranje u oblaku (UTC sat):",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(2, 3, 4, 5, 6).forEach { utcHour ->
                            FilterChip(
                                selected = cronHourUtc == utcHour,
                                onClick = { cronHourUtc = utcHour },
                                label = {
                                    Text(
                                        text = String.format("%02d:15 UTC", utcHour),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Automatski šalji na Cloud nakon lokalnog ažuriranja",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = uiState.settings.autoPushToCloudAfterSync,
                            onCheckedChange = onToggleAutoPush,
                        )
                    }

                    Button(
                        onClick = { onDeployToCloud(draftConfig) },
                        enabled = !isWorking && draftConfig.isConfigured,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("deploy_cloud_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_deploy_cloud) + " (1-klik)",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onTriggerCloudRebuild(draftConfig) },
                            enabled = !isWorking && draftConfig.isConfigured,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("trigger_cloud_rebuild_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_trigger_cloud))
                        }

                        OutlinedButton(
                            onClick = { onSaveCloudConfig(draftConfig) },
                            enabled = !isWorking,
                            modifier = Modifier.testTag("save_cloud_config_button"),
                        ) {
                            Text("Spremi")
                        }
                    }
                }
            }
        }

        // Manual Cloud Export (Ready-to-paste GitHub Actions YAML + Python merger)
        item {
            SectionCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                            Column {
                                Text(
                                    text = "Ručni Cloud paket (bez tokena)",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Gotovi GitHub Actions YAML i Python skripta sa svih vaših ${uiState.sources.count { it.isEnabled }} aktivnih linkova.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(
                            onClick = { showManualCode = !showManualCode },
                            modifier = Modifier.testTag("toggle_manual_code_button"),
                        ) {
                            Icon(
                                imageVector = if (showManualCode) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Prikaži kod",
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                onCopyText(
                                    workflowYamlProvider(branch, cronHourUtc),
                                    "GitHub Actions YAML kopiran",
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("copy_yaml_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Kopiraj YAML")
                        }

                        OutlinedButton(
                            onClick = {
                                onCopyText(
                                    pythonScriptProvider(),
                                    "Python skripta kopirana",
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("copy_python_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Kopiraj Python")
                        }
                    }

                    AnimatedVisibility(visible = showManualCode) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = ".github/workflows/epg-daily.yml",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = workflowYamlProvider(branch, cronHourUtc),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            )
                            Text(
                                text = "scripts/merge_epg.py",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            Text(
                                text = pythonScriptProvider(),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}
