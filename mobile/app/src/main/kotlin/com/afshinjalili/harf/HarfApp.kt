package com.afshinjalili.harf

import android.app.Application
import android.util.Log
import com.afshinjalili.harf.engine.Engine
import com.afshinjalili.harf.engine.RoutingEngine
import com.afshinjalili.harf.engine.local.CachedLocalRuntimeLoader
import com.afshinjalili.harf.engine.local.LocalEngine
import com.afshinjalili.harf.engine.online.GeminiOnlineEngine
import com.afshinjalili.harf.engine.online.GeminiRestClient
import com.afshinjalili.harf.history.HistoryStore
import com.afshinjalili.harf.model.AndroidNetworkAvailability
import com.afshinjalili.harf.model.OkHttpArtifactFetcher
import com.afshinjalili.harf.model.SpeechModelDownloader
import com.afshinjalili.harf.model.SpeechModelStore
import com.afshinjalili.harf.security.AndroidApiKeyStore
import com.afshinjalili.harf.security.ApiKeyStore
import com.afshinjalili.harf.settings.AndroidSettingsStore
import com.afshinjalili.harf.settings.SettingsStore
import com.afshinjalili.harf.wordlist.WordListStore
import java.io.File
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * Single process-wide wiring of Harf's owners: every screen, the accessibility service and the
 * Voice keyboard share one store, one HTTP pool, one cached Local runtime, and one active-Dictation
 * guard so two hosts never hold the microphone at once.
 */
class HarfApp : Application() {
    private val ioExceptionHandler = CoroutineExceptionHandler { _, error ->
        Log.w(TAG, "Background I/O error: ${error.javaClass.simpleName}")
    }
    val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + ioExceptionHandler)

    private data class ActiveDictationHost(val owner: Any, val cancel: () -> Job?)

    private val activeDictationLock = Any()
    private var activeDictationHost: ActiveDictationHost? = null

    fun claimActiveDictation(owner: Any, cancel: () -> Job?): Job? {
        val previous = synchronized(activeDictationLock) {
            val prev = activeDictationHost
            activeDictationHost = ActiveDictationHost(owner, cancel)
            prev
        }
        return if (previous != null && previous.owner !== owner) {
            previous.cancel()
        } else {
            null
        }
    }

    fun releaseActiveDictation(owner: Any) {
        synchronized(activeDictationLock) {
            if (activeDictationHost?.owner === owner) {
                activeDictationHost = null
            }
        }
    }

    lateinit var settings: SettingsStore
        private set
    lateinit var apiKeyStore: ApiKeyStore
        private set
    lateinit var wordListStore: WordListStore
        private set
    lateinit var historyStore: HistoryStore
        private set
    lateinit var speechModelStore: SpeechModelStore
        private set
    lateinit var networkAvailability: AndroidNetworkAvailability
        private set
    lateinit var speechModelDownloader: SpeechModelDownloader
        private set
    lateinit var geminiRestClient: GeminiRestClient
        private set
    lateinit var engine: Engine
        private set

    private lateinit var localRuntimeLoader: CachedLocalRuntimeLoader

    override fun onCreate() {
        super.onCreate()
        settings = AndroidSettingsStore(this, scope = ioScope)
        apiKeyStore = AndroidApiKeyStore(this, scope = ioScope)
        wordListStore = WordListStore(File(filesDir, "word_list.json"), ioScope = ioScope)
        historyStore = HistoryStore(File(filesDir, "history.json"), ioScope = ioScope)
        speechModelStore = SpeechModelStore(File(filesDir, "models"))
        localRuntimeLoader = CachedLocalRuntimeLoader(
            store = speechModelStore,
            preferredModelId = {
                val cur = settings.current
                com.afshinjalili.harf.model.SpeechModelCatalog.resolveBestInstalledModelId(
                    preferredModelId = cur.activeModelId,
                    installedIds = speechModelStore.installedAll().keys,
                    selectedLanguageCode = cur.language.tinyasrCode,
                    spokenLanguageCodes = cur.spokenLanguages.mapNotNull { it.tinyasrCode },
                )
            },
        )
        networkAvailability = AndroidNetworkAvailability(this)

        val sharedHttp = GeminiOnlineEngine.defaultClient()
        speechModelDownloader = SpeechModelDownloader(
            store = speechModelStore,
            fetcher = OkHttpArtifactFetcher(sharedHttp),
            network = networkAvailability,
            appScope = ioScope,
            onInstalled = { installedId ->
                // Auto-activate if the user had no installed model yet, or downloaded their chosen model.
                val currentActive = settings.current.activeModelId
                if (speechModelStore.installed(currentActive) == null) {
                    settings.setActiveModelId(installedId)
                }
            },
            onDeleted = { deletedId ->
                localRuntimeLoader.close()
                if (settings.current.activeModelId == deletedId) {
                    val fallback = speechModelStore.installedAll().keys.firstOrNull()
                    if (fallback != null) {
                        settings.setActiveModelId(fallback)
                    }
                }
            },
        )
        geminiRestClient = GeminiRestClient(sharedHttp)

        val localEngine = LocalEngine(
            loadRuntime = localRuntimeLoader,
            language = { settings.current.language },
            spokenLanguages = { settings.current.spokenLanguages },
            wordList = { wordListStore.current() },
            tidyOptions = { settings.current.tidyOptions() },
        )
        val onlineEngine = GeminiOnlineEngine(
            apiKeyProvider = { apiKeyStore.get() },
            language = { settings.current.language },
            spokenLanguages = { settings.current.spokenLanguages },
            cleanupEnabled = { settings.current.cleanupEnabled },
            wordList = { wordListStore.current() },
            tidyOptions = { settings.current.tidyOptions() },
            client = sharedHttp,
            restClient = geminiRestClient,
        )
        engine = RoutingEngine(
            localEngine = localEngine,
            onlineEngine = onlineEngine,
            mode = { settings.current.mode },
            offlineFallbackEnabled = { settings.current.offlineFallbackEnabled },
            isLocalModelInstalled = { speechModelStore.installedOrFirst(settings.current.activeModelId) != null },
            network = networkAvailability,
        )
    }

    override fun onTerminate() {
        if (::localRuntimeLoader.isInitialized) {
            localRuntimeLoader.close()
        }
        super.onTerminate()
    }

    private companion object {
        const val TAG = "HarfApp"
    }
}
