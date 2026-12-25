package com.afshinjalili.harf

import android.Manifest
import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.text.InputType
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.afshinjalili.harf.dictation.DictationController
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.online.ApiKeyCheckResult
import com.afshinjalili.harf.insertion.AndroidClipboard
import com.afshinjalili.harf.insertion.FieldKind
import com.afshinjalili.harf.insertion.FieldSnapshot
import com.afshinjalili.harf.insertion.Insertion
import com.afshinjalili.harf.insertion.TargetField
import com.afshinjalili.harf.microphone.AndroidMicrophone
import com.afshinjalili.harf.settings.AppLanguage
import com.afshinjalili.harf.ui.apikey.ApiKeyScreen
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.performDictationHaptic
import com.afshinjalili.harf.ui.home.HomeScreen
import com.afshinjalili.harf.ui.model.SpeechModelScreen
import com.afshinjalili.harf.ui.settings.ExcludedAppsScreen
import com.afshinjalili.harf.ui.settings.InstalledAppItem
import com.afshinjalili.harf.ui.settings.SettingsScreen
import com.afshinjalili.harf.ui.setup.ModeChoiceScreen
import com.afshinjalili.harf.ui.setup.SetupScreen
import com.afshinjalili.harf.ui.setup.SetupState
import com.afshinjalili.harf.ui.setup.WelcomeScreen
import com.afshinjalili.harf.ui.setup.accessibilitySettingsIntent
import com.afshinjalili.harf.ui.setup.appInfoIntent
import com.afshinjalili.harf.ui.setup.inputMethodSettingsIntent
import com.afshinjalili.harf.ui.setup.readSetupState
import com.afshinjalili.harf.ui.theme.HarfTheme
import com.afshinjalili.harf.ui.wordlist.WordListScreen
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppRoute {
    Welcome,
    ModeChoice,
    OnboardingPermissions,
    OnboardingModel,
    OnboardingApiKey,
    Home,
    Settings,
    Permissions,
    SpeechModel,
    ApiKey,
    WordList,
    ExcludedApps,
}

class MainActivity : ComponentActivity() {
    private var setupState by mutableStateOf(SetupState(microphoneAllowed = false, serviceOn = false))
    private var pendingDestination by mutableStateOf<CardActionDestination?>(null)

    private val app: HarfApp get() = application as HarfApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingDestination = parseDestination(intent)

        setContent {
            val settingsLoaded by app.settings.loaded.collectAsState()
            val settings by app.settings.state.collectAsState()
            HarfTheme(themeMode = settings.themeMode) {
                if (!settingsLoaded) {
                    Surface(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
                } else {
                    HarfAppContent()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDestination = parseDestination(intent)
    }

    override fun onResume() {
        super.onResume()
        setupState = readSetupState(this)
        app.speechModelDownloader.refresh()
        app.historyStore.prune()
    }

    private fun applyAppLanguage(language: AppLanguage) {
        app.settings.setAppLanguage(language)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = getSystemService(LocaleManager::class.java)
            val list = if (language.tag == null) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(language.tag)
            }
            localeManager?.applicationLocales = list
        }
    }

    @Composable
    private fun HarfAppContent() {
        val uiScope = rememberCoroutineScope()
        val settings by app.settings.state.collectAsState()
        val modelsState by app.speechModelDownloader.state.collectAsState()
        val wordList by app.wordListStore.entries.collectAsState()
        val history by app.historyStore.entries.collectAsState()
        val apiKeySummary by app.apiKeyStore.summary.collectAsState()

        var backStack by rememberSaveable(
            stateSaver = listSaver(
                save = { list -> list.map { it.name } },
                restore = { names -> names.mapNotNull { runCatching { AppRoute.valueOf(it) }.getOrNull() }.ifEmpty { listOf(AppRoute.Home) } },
            ),
        ) {
            val start = if (settings.onboardingCompleted || setupState.ready) AppRoute.Home else AppRoute.Welcome
            mutableStateOf(listOf(start))
        }

        fun navigateTo(route: AppRoute) {
            if (backStack.lastOrNull() != route) backStack = backStack + route
        }

        fun popBack() {
            if (backStack.size > 1) backStack = backStack.dropLast(1)
        }

        fun finishOnboarding() {
            app.settings.setOnboardingCompleted(true)
            backStack = listOf(AppRoute.Home)
        }

        LaunchedEffect(pendingDestination) {
            val dest = pendingDestination ?: return@LaunchedEffect
            pendingDestination = null
            val target = when (dest) {
                CardActionDestination.Permissions -> AppRoute.Permissions
                CardActionDestination.SpeechModel -> AppRoute.SpeechModel
                CardActionDestination.ApiKey -> AppRoute.ApiKey
            }
            backStack = listOf(AppRoute.Home, target)
        }

        BackHandler(enabled = backStack.size > 1) { popBack() }

        var showMicRationale by remember { mutableStateOf(false) }
        val askMicrophone = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            setupState = readSetupState(this)
            val refusedForGood = !setupState.microphoneAllowed &&
                !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            if (refusedForGood) safeStartActivity(appInfoIntent(this))
        }

        fun requestMicrophonePermission() {
            if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                showMicRationale = true
            } else {
                askMicrophone.launch(microphonePermissions)
            }
        }

        if (showMicRationale) {
            AlertDialog(
                onDismissRequest = { showMicRationale = false },
                title = { Text(stringResource(R.string.setup_microphone_rationale_title)) },
                text = { Text(stringResource(R.string.setup_microphone_rationale_body)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showMicRationale = false
                            askMicrophone.launch(microphonePermissions)
                        },
                    ) { Text(stringResource(R.string.action_continue)) }
                },
                dismissButton = {
                    TextButton(onClick = { showMicRationale = false }) {
                        Text(stringResource(R.string.card_cancel))
                    }
                },
            )
        }

        var tryText by rememberSaveable { mutableStateOf("") }
        val tryTargetField = remember {
            InMemoryTargetField(getText = { tryText }, setText = { tryText = it })
        }
        val tryController = remember {
            DictationController(
                scope = uiScope,
                engine = app.engine,
                microphone = AndroidMicrophone(this),
                insertion = Insertion(AndroidClipboard(this)),
                undoWindow = 4.seconds,
                autoInsertOnPause = { app.settings.current.autoInsertOnPause },
                onClaimExclusive = app::claimActiveDictation,
                onDictationStarted = {
                    performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
                },
                onFinalText = { text, mode ->
                    app.historyStore.record(text = text, appLabel = getString(R.string.app_name), mode = mode)
                },
                onInserted = { performDictationHaptic(app.settings.current.soundsAndHapticsEnabled) },
            ).apply { targetFound(tryTargetField) }
        }
        val tryDictationState by tryController.state.collectAsState()
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, tryController) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    tryController.cancel()
                    app.releaseActiveDictation(tryController)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                tryController.cancel()
                app.releaseActiveDictation(tryController)
            }
        }

        var apiKeyInput by remember { mutableStateOf("") }
        var apiKeyChecking by remember { mutableStateOf(false) }
        var apiKeyCheckResult by remember { mutableStateOf<ApiKeyCheckResult?>(null) }
        var verifyJob by remember { mutableStateOf<Job?>(null) }
        val activeRoute = backStack.last()

        LaunchedEffect(activeRoute) {
            if (activeRoute == AppRoute.ApiKey || activeRoute == AppRoute.OnboardingApiKey) {
                if (apiKeyInput.isEmpty()) {
                    val existing = withContext(Dispatchers.IO) { app.apiKeyStore.get().orEmpty() }
                    if (apiKeyInput.isEmpty()) apiKeyInput = existing
                }
            } else {
                verifyJob?.cancel()
                apiKeyChecking = false
                apiKeyCheckResult = null
                apiKeyInput = ""
            }
        }

        fun openApiKeyRoute(route: AppRoute) {
            verifyJob?.cancel()
            apiKeyChecking = false
            apiKeyCheckResult = null
            apiKeyInput = ""
            navigateTo(route)
        }

        fun verifyCurrentKey() {
            val candidate = apiKeyInput.trim()
            if (candidate.isEmpty()) return
            verifyJob?.cancel()
            verifyJob = uiScope.launch {
                apiKeyChecking = true
                try {
                    val result = app.geminiRestClient.verifyApiKey(candidate)
                    if (apiKeyInput.trim() == candidate) {
                        apiKeyCheckResult = result
                    }
                } finally {
                    apiKeyChecking = false
                }
            }
        }

        fun saveCurrentKey(onSaved: () -> Unit) {
            val candidate = apiKeyInput.trim()
            if (candidate.isEmpty()) return
            uiScope.launch {
                withContext(Dispatchers.IO) { app.apiKeyStore.set(candidate) }
                onSaved()
            }
        }

        fun clearSavedKey() {
            verifyJob?.cancel()
            apiKeyChecking = false
            apiKeyInput = ""
            apiKeyCheckResult = null
            uiScope.launch {
                withContext(Dispatchers.IO) { app.apiKeyStore.clear() }
            }
        }

        val effectiveModel = modelsState.installed[settings.activeModelId]
            ?: modelsState.installed.values.firstOrNull()
        val effectiveModelId = effectiveModel?.modelId ?: settings.activeModelId
        val modelInstalledBytes = effectiveModel?.totalBytes
        val appVersion = remember {
            runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            }.getOrDefault("0.2.0")
        }

        when (val currentRoute = backStack.last()) {
            AppRoute.Welcome -> WelcomeScreen(
                onStart = { navigateTo(AppRoute.ModeChoice) },
            )

            AppRoute.ModeChoice -> ModeChoiceScreen(
                selectedMode = settings.mode,
                onSelectMode = app.settings::setMode,
                onBack = ::popBack,
                onContinue = { navigateTo(AppRoute.OnboardingPermissions) },
                autoInsertOnPause = settings.autoInsertOnPause,
                onToggleAutoInsertOnPause = app.settings::setAutoInsertOnPause,
            )

            AppRoute.OnboardingPermissions, AppRoute.Permissions -> SetupScreen(
                state = setupState,
                onAllowMicrophone = ::requestMicrophonePermission,
                onTurnOnService = { safeStartActivity(accessibilitySettingsIntent(this)) },
                onEnableVoiceKeyboard = { safeStartActivity(inputMethodSettingsIntent()) },
                onOpenAppInfo = { safeStartActivity(appInfoIntent(this)) },
                onBack = ::popBack,
                onboardingStep = if (currentRoute == AppRoute.OnboardingPermissions) 2 else null,
                onContinue = if (currentRoute == AppRoute.OnboardingPermissions) {
                    {
                        if (settings.mode == DictationMode.Online) {
                            openApiKeyRoute(AppRoute.OnboardingApiKey)
                        } else {
                            navigateTo(AppRoute.OnboardingModel)
                        }
                    }
                } else {
                    null
                },
            )

            AppRoute.OnboardingModel, AppRoute.SpeechModel -> SpeechModelScreen(
                modelsState = modelsState,
                activeModelId = effectiveModelId,
                wifiOnly = settings.wifiOnlyDownload,
                onToggleWifiOnly = app.settings::setWifiOnlyDownload,
                onSelectModel = app.settings::setActiveModelId,
                onStartDownload = { modelId ->
                    app.speechModelDownloader.startDownload(
                        modelId = modelId,
                        wifiOnly = app.settings.current.wifiOnlyDownload,
                    )
                },
                onCancelDownload = { app.speechModelDownloader.cancelDownload() },
                onDeleteModel = { modelId -> app.speechModelDownloader.deleteInstalled(modelId) },
                onBack = ::popBack,
                onboardingFooter = currentRoute == AppRoute.OnboardingModel,
                onFinishOnboarding = if (currentRoute == AppRoute.OnboardingModel) ::finishOnboarding else null,
            )

            AppRoute.OnboardingApiKey, AppRoute.ApiKey -> ApiKeyScreen(
                keyInput = apiKeyInput,
                hasSavedKey = apiKeySummary.hasKey,
                checking = apiKeyChecking,
                checkResult = apiKeyCheckResult,
                onKeyInputChange = {
                    apiKeyInput = it
                    apiKeyCheckResult = null
                },
                onPasteFromClipboard = { readClipboardText()?.let { apiKeyInput = it } },
                onOpenAiStudio = { safeStartActivity(Intent(Intent.ACTION_VIEW, AI_STUDIO_KEY_URL.toUri())) },
                onVerify = ::verifyCurrentKey,
                onSave = {
                    saveCurrentKey {
                        if (currentRoute == AppRoute.OnboardingApiKey) finishOnboarding() else popBack()
                    }
                },
                onClear = ::clearSavedKey,
                onBack = ::popBack,
                onboardingFooter = currentRoute == AppRoute.OnboardingApiKey,
                onSkipOnboarding = if (currentRoute == AppRoute.OnboardingApiKey) ::finishOnboarding else null,
            )

            AppRoute.Home -> HomeScreen(
                setupState = setupState,
                bubbleEnabled = settings.bubbleEnabled,
                mode = settings.mode,
                language = settings.language,
                activeModelId = effectiveModelId,
                modelInstalled = modelInstalledBytes != null,
                apiKeySet = apiKeySummary.hasKey,
                tryText = tryText,
                tryDictationState = tryDictationState,
                history = history,
                onToggleBubble = app.settings::setBubbleEnabled,
                onSelectMode = app.settings::setMode,
                onSelectLanguage = app.settings::setLanguage,
                onTryTextChange = { tryText = it },
                onStartTryDictation = {
                    if (!setupState.microphoneAllowed) {
                        requestMicrophonePermission()
                    } else {
                        tryController.start()
                    }
                },
                onFinishTryDictation = tryController::finish,
                onCancelTryDictation = tryController::cancel,
                onUndoTryDictation = { tryController.undoInsertion() },
                onCopyHistory = ::copyToClipboard,
                onDeleteHistory = app.historyStore::delete,
                onOpenSettings = { navigateTo(AppRoute.Settings) },
                onOpenPermissions = { navigateTo(AppRoute.Permissions) },
                onOpenSpeechModel = { navigateTo(AppRoute.SpeechModel) },
                onOpenApiKey = { openApiKeyRoute(AppRoute.ApiKey) },
                startGesture = settings.startGesture,
                autoInsertOnPause = settings.autoInsertOnPause,
                onToggleAutoInsertOnPause = app.settings::setAutoInsertOnPause,
            )

            AppRoute.Settings -> SettingsScreen(
                settings = settings,
                modelInstalledBytes = modelInstalledBytes,
                wordListCount = wordList.size,
                maskedApiKey = apiKeySummary.masked,
                appVersion = appVersion,
                onBack = ::popBack,
                onSelectLanguage = app.settings::setLanguage,
                onOpenSpeechModel = { navigateTo(AppRoute.SpeechModel) },
                onOpenWordList = { navigateTo(AppRoute.WordList) },
                onToggleHalfSpaces = app.settings::setHalfSpacesEnabled,
                onToggleDropFillers = app.settings::setDropFillersEnabled,
                onToggleSpokenPunctuation = app.settings::setSpokenPunctuationEnabled,
                onSelectDigitStyle = app.settings::setDigitStyle,
                onOpenApiKey = { openApiKeyRoute(AppRoute.ApiKey) },
                onToggleCleanup = app.settings::setCleanupEnabled,
                onToggleOfflineFallback = app.settings::setOfflineFallbackEnabled,
                onSelectStartGesture = app.settings::setStartGesture,
                onToggleAutoInsertOnPause = app.settings::setAutoInsertOnPause,
                onOpenExcludedApps = { navigateTo(AppRoute.ExcludedApps) },
                onOpenVoiceKeyboardSettings = { safeStartActivity(inputMethodSettingsIntent()) },
                onSelectThemeMode = app.settings::setThemeMode,
                onSelectAppLanguage = ::applyAppLanguage,
                onToggleSoundsAndHaptics = app.settings::setSoundsAndHapticsEnabled,
                onOpenPermissions = { navigateTo(AppRoute.Permissions) },
                onClearHistory = {
                    app.historyStore.clear()
                    Toast.makeText(this, R.string.home_history_cleared, Toast.LENGTH_SHORT).show()
                },
            )

            AppRoute.WordList -> WordListScreen(
                entries = wordList,
                onAdd = app.wordListStore::add,
                onUpdate = app.wordListStore::update,
                onDelete = app.wordListStore::delete,
                onBack = ::popBack,
            )

            AppRoute.ExcludedApps -> {
                var installedApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
                LaunchedEffect(Unit) {
                    installedApps = withContext(Dispatchers.IO) { loadLaunchableApps() }
                }
                ExcludedAppsScreen(
                    apps = installedApps,
                    excludedPackages = settings.excludedPackages,
                    onTogglePackage = app.settings::toggleExcludedPackage,
                    onBack = ::popBack,
                )
            }
        }
    }

    private fun safeStartActivity(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.action_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadLaunchableApps(): List<InstalledAppItem> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) return@mapNotNull null
                val label = info.loadLabel(packageManager).toString().trim().ifEmpty { pkg }
                InstalledAppItem(pkg, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        Toast.makeText(this, R.string.home_copied, Toast.LENGTH_SHORT).show()
    }

    private fun readClipboardText(): String? {
        val cm = getSystemService(ClipboardManager::class.java) ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0).coerceToText(this)?.toString()?.trim()?.takeIf(String::isNotEmpty)
    }

    private fun parseDestination(intent: Intent?): CardActionDestination? {
        val raw = intent?.getStringExtra(EXTRA_DESTINATION) ?: return null
        return runCatching { CardActionDestination.valueOf(raw) }.getOrNull()
    }

    private val microphonePermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        arrayOf(Manifest.permission.RECORD_AUDIO)
    }

    private class InMemoryTargetField(
        private val getText: () -> String,
        private val setText: (String) -> Unit,
    ) : TargetField {
        override fun kind(): FieldKind = FieldKind(isPassword = false, inputType = InputType.TYPE_CLASS_TEXT)
        override fun read(): FieldSnapshot {
            val current = getText()
            return FieldSnapshot(current, current.length, current.length, kind())
        }
        override fun paste(): Boolean = false
        override fun setText(text: String): Boolean {
            setText.invoke(text)
            return true
        }
        override fun setCursor(cursor: Int): Boolean = true
    }

    companion object {
        const val EXTRA_DESTINATION = "com.afshinjalili.harf.EXTRA_DESTINATION"
        private const val AI_STUDIO_KEY_URL = "https://aistudio.google.com/apikey"
    }
}
