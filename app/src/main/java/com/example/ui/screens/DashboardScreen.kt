package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.SourceSyncStatus
import com.example.data.model.SyncState
import com.example.engine.XmltvDateParser
import com.example.ui.EpgUiState
import com.example.ui.components.CopyableUrlRow
import com.example.ui.components.CountryBadge
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiState: EpgUiState,
    onSyncNow: () -> Unit,
    onCopyUrl: (String, String) -> Unit,
    onShareMergedFile: () -> Unit,
    onOpenCloudTab: () -> Unit,
    onToggleServer: (Boolean) -> Unit,
    onToggleDailySync: (Boolean) -> Unit,
    onSelectSyncHour: (Int) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleAutoRefreshOnPlayer: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPlayerGuide by rememberSaveable { mutableStateOf(false) }
    val isSyncing = uiState.syncState is SyncState.Running
    val activeCloudUrl = uiState.cloudConfig.lastCloudUrl.ifBlank { uiState.cloudConfig.computedRawUrl }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Hero Broadcast Banner Card
        item {
            HeroStatusCard(
                uiState = uiState,
                isSyncing = isSyncing,
                hasCloudUrl = activeCloudUrl.isNotBlank(),
                onSyncNow = onSyncNow,
            )
        }

        // 2. Telemetry Metrics Row
        item {
            TelemetryRow(uiState = uiState)
        }

        // 3. Unified Single EPG Link Card (Cloud + Local/LAN)
        item {
            SectionCard(
                borderColor = if (activeCloudUrl.isNotBlank()) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                },
            ) {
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
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.label_merged_link),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        if (activeCloudUrl.isBlank()) {
                            TextButton(
                                onClick = onOpenCloudTab,
                                modifier = Modifier.testTag("setup_cloud_shortcut_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Postavi Cloud")
                            }
                        }
                    }

                    if (activeCloudUrl.isNotBlank()) {
                        CopyableUrlRow(
                            label = stringResource(R.string.label_cloud_link),
                            url = activeCloudUrl,
                            badgeText = "PREPORUČENO",
                            badgeColor = MaterialTheme.colorScheme.secondary,
                            copyButtonTag = "copy_cloud_link_button",
                            onCopy = { onCopyUrl(activeCloudUrl, "Cloud EPG link kopiran") },
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Za stalni 24/7 Cloud link koji radi i kad je mobitel ugašen, otvorite karticu Cloud.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Local HTTP Server Toggle & Links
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
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = stringResource(R.string.cd_server_status),
                                tint = if (uiState.serverStatus.isRunning) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "Lokalni HTTP poslužitelj",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (uiState.serverStatus.isRunning) {
                                        "Aktivan • Port ${uiState.serverStatus.port} • Zahtjeva: ${uiState.serverStatus.requestsServed}"
                                    } else {
                                        "Zaustavljen"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = uiState.serverStatus.isRunning,
                            onCheckedChange = onToggleServer,
                            modifier = Modifier.testTag("local_server_switch"),
                        )
                    }

                    if (uiState.serverStatus.isRunning) {
                        CopyableUrlRow(
                            label = stringResource(R.string.label_local_link) + " (isti uređaj)",
                            url = uiState.serverStatus.localUrl,
                            badgeText = "LIVE",
                            badgeColor = MaterialTheme.colorScheme.secondary,
                            copyButtonTag = "copy_local_link_button",
                            onCopy = { onCopyUrl(uiState.serverStatus.localUrl, "Lokalni EPG link kopiran") },
                        )

                        uiState.serverStatus.lanUrl?.let { lanUrl ->
                            CopyableUrlRow(
                                label = stringResource(R.string.label_lan_link),
                                url = lanUrl,
                                badgeText = "WI-FI",
                                badgeColor = MaterialTheme.colorScheme.primary,
                                copyButtonTag = "copy_lan_link_button",
                                onCopy = { onCopyUrl(lanUrl, "LAN EPG link kopiran") },
                            )
                        }

                        Text(
                            text = "Savjet: dodajte ?refresh=1 na kraj lokalnog linka ako želite da player pri svakom učitavanju odmah povuče svježi EPG.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Action row: Share .xml.gz + Player instructions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onShareMergedFile,
                            enabled = uiState.isLocalFileReady,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_epg_file_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.cd_share_file),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_share_file))
                        }

                        OutlinedButton(
                            onClick = { showPlayerGuide = !showPlayerGuide },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toggle_player_guide_button"),
                        ) {
                            Icon(
                                imageVector = if (showPlayerGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Upute za player")
                        }
                    }

                    AnimatedVisibility(visible = showPlayerGuide) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tv,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Postavljanje u IPTV playeru",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                                Text(
                                    text = "• TiviMate: Postavke → EPG → EPG izvori → Dodaj izvor → zalijepi link (interval ažuriranja: 24h).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "• Televizo / OTT Navigator: Postavke → EPG → Dodaj URL → zalijepi link i pokreni ručno osvježavanje po potrebi.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "• Kodi (IPTV Simple): EPG Settings → Remote Path → unesi jedinstveni link.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Daily Schedule Card
        item {
            SectionCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.label_daily_schedule),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Svakodnevno osvježavanje u pozadini",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Automatski spaja sve izvore svakih 24 sata i šalje na Cloud ako je spojen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = uiState.settings.dailyAutoSyncEnabled,
                            onCheckedChange = onToggleDailySync,
                            modifier = Modifier.testTag("daily_sync_switch"),
                        )
                    }

                    if (uiState.settings.dailyAutoSyncEnabled) {
                        Text(
                            text = "Okvirno vrijeme ažuriranja (lokalno):",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(3, 4, 5, 6, 12).forEach { hour ->
                                val selected = uiState.settings.syncHourLocal == hour
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectSyncHour(hour) },
                                    label = {
                                        Text(
                                            text = String.format("%02d:00", hour),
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
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Osvježi na zahtjev playera",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Ako je EPG stariji od 20h kad player zatraži link, automatski ga ažurira.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = uiState.settings.autoRefreshOnPlayerRequest,
                            onCheckedChange = onToggleAutoRefreshOnPlayer,
                            modifier = Modifier.testTag("auto_refresh_player_switch"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Dnevni sync samo putem Wi-Fi mreže",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Switch(
                            checked = uiState.settings.wifiOnlySync,
                            onCheckedChange = onToggleWifiOnly,
                            modifier = Modifier.testTag("wifi_only_switch"),
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroStatusCard(
    uiState: EpgUiState,
    isSyncing: Boolean,
    hasCloudUrl: Boolean,
    onSyncNow: () -> Unit,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_epg_hero_1798399010774)
    } else {
        null
    }

    SectionCard(borderColor = MaterialTheme.colorScheme.outline) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
            ) {
                AsyncImage(
                    model = R.drawable.img_epg_hero_1798399010774,
                    contentDescription = stringResource(R.string.cd_hero_banner),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x660B1018),
                                    Color(0xEE172131),
                                )
                            )
                        ),
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            label = when {
                                isSyncing -> "AŽURIRANJE U TIJEKU"
                                hasCloudUrl -> "CLOUD AKTIVAN"
                                uiState.isLocalFileReady -> "EPG SPREMAN"
                                else -> "ČEKA PRVO SPAJANJE"
                            },
                            dotColor = when {
                                isSyncing -> MaterialTheme.colorScheme.tertiary
                                hasCloudUrl || uiState.isLocalFileReady -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            },
                        )

                        if (hasCloudUrl) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = stringResource(R.string.cd_cloud_status),
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Ex-YU EPG Cloud",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val lastSyncedText = uiState.stats.lastSyncedAt?.let {
                            "Zadnje spajanje: ${XmltvDateParser.formatLocalDateTime(it)}"
                        } ?: "Spojite 6 Open-EPG izvora u jedan jedinstveni link za player"
                        Text(
                            text = lastSyncedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Country status badges
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    uiState.sources.forEach { src ->
                        val color = when {
                            !src.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            src.lastStatus == SourceSyncStatus.SUCCESS.name -> MaterialTheme.colorScheme.secondary
                            src.lastStatus == SourceSyncStatus.ERROR.name -> MaterialTheme.colorScheme.error
                            src.lastStatus == SourceSyncStatus.SYNCING.name -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        CountryBadge(code = src.countryCode, accentColor = color)
                    }
                }

                // Sync Progress or Error Feedback
                when (val s = uiState.syncState) {
                    is SyncState.Running -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = s.statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "${s.currentIndex}/${s.totalSources}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    if (s.totalSources > 0) s.currentIndex.toFloat() / s.totalSources.toFloat() else 0f
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            )
                        }
                    }

                    is SyncState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                text = s.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    else -> Unit
                }

                Button(
                    onClick = onSyncNow,
                    enabled = !isSyncing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("sync_now_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.action_syncing),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_sync_now),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(uiState: EpgUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TelemetryTile(
            label = stringResource(R.string.label_channels_count),
            value = if (uiState.stats.totalChannels > 0) "${uiState.stats.totalChannels}" else "—",
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        TelemetryTile(
            label = stringResource(R.string.label_programmes_count),
            value = if (uiState.stats.totalProgrammes > 0) formatCompactCount(uiState.stats.totalProgrammes) else "—",
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f),
        )
        TelemetryTile(
            label = stringResource(R.string.label_file_size),
            value = if (uiState.stats.gzipFileSizeBytes > 0L) {
                XmltvDateParser.formatFileSize(uiState.stats.gzipFileSizeBytes)
            } else {
                "—"
            },
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TelemetryTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = accent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatCompactCount(count: Int): String {
    return if (count >= 10_000) {
        String.format("%.1fk", count / 1000.0)
    } else {
        count.toString()
    }
}
