package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.screens.ChannelsScreen
import com.example.ui.screens.CloudScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.SourcesScreen
import kotlinx.coroutines.flow.collectLatest

enum class EpgDestination(
    val routeId: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    DASHBOARD("dashboard", R.string.nav_dashboard, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard),
    CLOUD("cloud", R.string.nav_cloud, Icons.Rounded.CloudUpload, Icons.Outlined.CloudUpload),
    SOURCES("sources", R.string.nav_sources, Icons.Rounded.DynamicFeed, Icons.Outlined.DynamicFeed),
    CHANNELS("channels", R.string.nav_channels, Icons.Rounded.LiveTv, Icons.Outlined.LiveTv),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpgCloudApp(
    viewModel: EpgViewModel,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val filteredChannels by viewModel.filteredChannels.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCountry by viewModel.selectedCountry.collectAsStateWithLifecycle()
    val channelDetail by viewModel.selectedChannelDetail.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(EpgDestination.DASHBOARD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Back button returns to Dashboard from secondary tabs
    BackHandler(enabled = currentTab != EpgDestination.DASHBOARD) {
        currentTab = EpgDestination.DASHBOARD
    }

    val copyToClipboard: (String, String) -> Unit = { text, toastMessage ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("EPG Cloud", text))
        viewModel.notifyMessage(toastMessage)
    }

    val shareMergedFile: () -> Unit = {
        val file = viewModel.mergedGzipFile()
        if (file.exists() && file.length() > 0L) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gzip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Ex-YU EPG (epg.xml.gz)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Podijeli epg.xml.gz"))
        } else {
            viewModel.notifyMessage("Prvo pokrenite ažuriranje EPG-a.")
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                EpgDestination.DASHBOARD -> stringResource(R.string.app_name)
                                EpgDestination.CLOUD -> "Cloud Hosting"
                                EpgDestination.SOURCES -> "EPG Izvori"
                                EpgDestination.CHANNELS -> "Kanali i TV Raspored"
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        EpgDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag("nav_${dest.routeId}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        EpgDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("rail_${dest.routeId}"),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 840.dp)

                    when (currentTab) {
                        EpgDestination.DASHBOARD -> DashboardScreen(
                            uiState = uiState,
                            onSyncNow = { viewModel.syncNow() },
                            onCopyUrl = copyToClipboard,
                            onShareMergedFile = shareMergedFile,
                            onOpenCloudTab = { currentTab = EpgDestination.CLOUD },
                            onToggleServer = { viewModel.toggleLocalServer(it) },
                            onToggleDailySync = { viewModel.toggleDailyAutoSync(it) },
                            onSelectSyncHour = { viewModel.updateSyncHour(it) },
                            onToggleWifiOnly = { viewModel.toggleWifiOnly(it) },
                            onToggleAutoRefreshOnPlayer = { viewModel.toggleAutoRefreshOnPlayerRequest(it) },
                            modifier = contentModifier,
                        )

                        EpgDestination.CLOUD -> CloudScreen(
                            uiState = uiState,
                            onDeployToCloud = { viewModel.deployToCloud(it) },
                            onTriggerCloudRebuild = { viewModel.triggerCloudRebuild(it) },
                            onSaveCloudConfig = { viewModel.saveCloudConfig(it) },
                            onToggleAutoPush = { viewModel.toggleAutoPushCloud(it) },
                            onCopyText = copyToClipboard,
                            workflowYamlProvider = { branch, hour ->
                                viewModel.generateWorkflowYaml(branch, hour)
                            },
                            pythonScriptProvider = { viewModel.generatePythonScript() },
                            modifier = contentModifier,
                        )

                        EpgDestination.SOURCES -> SourcesScreen(
                            sources = uiState.sources,
                            onToggleSource = { id, enabled -> viewModel.toggleSourceEnabled(id, enabled) },
                            onAddSource = { name, code, url -> viewModel.addCustomSource(name, code, url) },
                            onDeleteSource = { id -> viewModel.deleteSource(id) },
                            onResetDefaults = { viewModel.resetDefaultSources() },
                            modifier = contentModifier,
                        )

                        EpgDestination.CHANNELS -> ChannelsScreen(
                            channels = filteredChannels,
                            availableCountryCodes = uiState.sources.map { it.countryCode }.distinct(),
                            searchQuery = searchQuery,
                            selectedCountry = selectedCountry,
                            selectedChannelDetail = channelDetail,
                            onSearchChange = { viewModel.updateSearchQuery(it) },
                            onCountrySelect = { viewModel.selectCountryFilter(it) },
                            onChannelClick = { viewModel.openChannelDetail(it) },
                            onDismissChannelDetail = { viewModel.closeChannelDetail() },
                            onCopyTvgId = { id -> copyToClipboard(id, "tvg-id kopiran: $id") },
                            onSyncNow = {
                                currentTab = EpgDestination.DASHBOARD
                                viewModel.syncNow()
                            },
                            modifier = contentModifier,
                        )
                    }
                }
            }
        }
    }
}
