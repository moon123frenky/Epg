package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.EpgSourceEntity
import com.example.data.model.SourceSyncStatus
import com.example.ui.components.CountryBadge
import com.example.ui.components.SectionCard
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SourcesScreen(
    sources: List<EpgSourceEntity>,
    onToggleSource: (Long, Boolean) -> Unit,
    onAddSource: (name: String, countryCode: String, url: String) -> Unit,
    onDeleteSource: (Long) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    val enabledCount = sources.count { it.isEnabled }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = "EPG izvori za spajanje",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = "$enabledCount od ${sources.size} aktivno • XMLTV (.xml / .xml.gz)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onResetDefaults,
                        modifier = Modifier.testTag("reset_sources_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Zadani Ex-YU")
                    }
                }
            }

            items(sources, key = { it.id }) { source ->
                SourceItemCard(
                    source = source,
                    onToggle = { enabled -> onToggleSource(source.id, enabled) },
                    onDelete = { onDeleteSource(source.id) },
                )
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showAddDialog = true },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                )
            },
            text = { Text(stringResource(R.string.action_add_source)) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_source_fab"),
        )
    }

    if (showAddDialog) {
        AddSourceDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, code, url ->
                onAddSource(name, code, url)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun SourceItemCard(
    source: EpgSourceEntity,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val status = runCatching { SourceSyncStatus.valueOf(source.lastStatus) }.getOrDefault(SourceSyncStatus.IDLE)
    val accent = when {
        !source.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
        status == SourceSyncStatus.SUCCESS -> MaterialTheme.colorScheme.secondary
        status == SourceSyncStatus.ERROR -> MaterialTheme.colorScheme.error
        status == SourceSyncStatus.SYNCING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    SectionCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    CountryBadge(code = source.countryCode, accentColor = accent)
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = source.isEnabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.testTag("source_switch_${source.countryCode.lowercase()}"),
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_source_${source.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_source),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Text(
                text = source.url,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val icon = when (status) {
                    SourceSyncStatus.SUCCESS -> Icons.Rounded.CheckCircle
                    SourceSyncStatus.ERROR -> Icons.Rounded.ErrorOutline
                    SourceSyncStatus.SYNCING -> Icons.Rounded.Sync
                    SourceSyncStatus.IDLE -> Icons.Rounded.HourglassEmpty
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
                val statusSummary = when (status) {
                    SourceSyncStatus.SUCCESS -> "${source.channelCount} kanala • ${source.programmeCount} emisija"
                    SourceSyncStatus.ERROR -> source.lastError ?: "Greška pri preuzimanju"
                    SourceSyncStatus.SYNCING -> "Preuzimanje u tijeku…"
                    SourceSyncStatus.IDLE -> "Čeka spajanje"
                }
                Text(
                    text = statusSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, countryCode: String, url: String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("https://") }
    val validUrl = url.trim().startsWith("http://") || url.trim().startsWith("https://")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dodaj EPG izvor") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Naziv (npr. Njemačka / Sport)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_source_name_input"),
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(3).uppercase() },
                    label = { Text("Oznaka (npr. DE, UK, EX)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_source_code_input"),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("XMLTV URL (.xml ili .xml.gz)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_source_url_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, code, url) },
                enabled = validUrl && url.trim().length > 10,
                modifier = Modifier.testTag("dialog_add_source_confirm"),
            ) {
                Text("Dodaj")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Odustani")
            }
        },
    )
}
