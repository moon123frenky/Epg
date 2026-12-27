package com.example

import android.app.Application
import com.example.cloud.GitHubCloudPublisher
import com.example.data.EpgRepository
import com.example.data.local.EpgDatabase
import com.example.data.local.SettingsStore
import com.example.engine.XmltvMergerEngine
import com.example.server.LocalEpgHttpServer
import com.example.sync.EpgSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    val database: EpgDatabase = EpgDatabase.getInstance(application)
    val settingsStore: SettingsStore = SettingsStore(application)
    val mergerEngine: XmltvMergerEngine = XmltvMergerEngine(application)
    val cloudPublisher: GitHubCloudPublisher = GitHubCloudPublisher()
    val scheduler: EpgSyncScheduler = EpgSyncScheduler(application)

    val repository: EpgRepository = EpgRepository(
        dao = database.epgDao(),
        settingsStore = settingsStore,
        mergerEngine = mergerEngine,
        cloudPublisher = cloudPublisher,
        scheduler = scheduler,
    )

    val localServer: LocalEpgHttpServer = LocalEpgHttpServer(
        gzipFileProvider = { repository.mergedGzipFile() },
        xmlFileProvider = { repository.mergedXmlFile() },
        onDemandRefresh = { repository.syncAllEnabledSources(pushToCloudIfConfigured = false) },
        isAutoRefreshEnabled = { repository.getAppSettingsOnce().autoRefreshOnPlayerRequest },
        statsJsonProvider = { repository.buildStatusJson() },
    )
}

class EpgCloudApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            container.repository.ensureDefaultSourcesSeeded()
            val settings = container.repository.getAppSettingsOnce()
            if (settings.autoStartLocalServer) {
                container.localServer.start(settings.serverPort)
            }
        }
    }
}
