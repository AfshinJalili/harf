package com.afshinjalili.harf.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.model.SpeechModelCatalog
import com.afshinjalili.harf.text.DigitStyle
import com.afshinjalili.harf.text.TidyOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class StartGesture {
    /** Tap starts/stops; press and hold works as push-to-talk. */
    TapAndHold,
    TapOnly,
    HoldOnly,
}

enum class ThemeMode {
    System,
    Light,
    Dark,
}

enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Persian("fa"),
}

@Serializable
data class BubbleOffset(val dxPx: Int, val dyPx: Int)

/** All user-facing Harf mobile settings (excluding secrets, which live in ApiKeyStore). */
data class HarfSettings(
    val mode: DictationMode = DictationMode.Local,
    val language: DictationLanguage = DictationLanguage.Auto,
    val activeModelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID,
    val bubbleEnabled: Boolean = true,
    val cleanupEnabled: Boolean = true,
    val offlineFallbackEnabled: Boolean = true,
    val wifiOnlyDownload: Boolean = true,
    val startGesture: StartGesture = StartGesture.TapAndHold,
    val autoInsertOnPause: Boolean = false,
    val soundsAndHapticsEnabled: Boolean = true,
    val halfSpacesEnabled: Boolean = true,
    val dropFillersEnabled: Boolean = true,
    val spokenPunctuationEnabled: Boolean = true,
    val digitStyle: DigitStyle = DigitStyle.Auto,
    val themeMode: ThemeMode = ThemeMode.System,
    val appLanguage: AppLanguage = AppLanguage.System,
    val onboardingCompleted: Boolean = false,
    val excludedPackages: Set<String> = emptySet(),
    val bubbleOffsets: Map<String, BubbleOffset> = emptyMap(),
) {
    fun tidyOptions(): TidyOptions = TidyOptions(
        halfSpaces = halfSpacesEnabled,
        dropFillers = dropFillersEnabled,
        spokenPunctuation = spokenPunctuationEnabled,
        digits = digitStyle,
    )
}

/** Single owner of Harf's persisted preferences. */
interface SettingsStore {
    val state: StateFlow<HarfSettings>
    val loaded: StateFlow<Boolean>
    val current: HarfSettings get() = state.value

    fun setMode(mode: DictationMode)
    fun setLanguage(language: DictationLanguage)
    fun setActiveModelId(modelId: String)
    fun setBubbleEnabled(enabled: Boolean)
    fun setCleanupEnabled(enabled: Boolean)
    fun setOfflineFallbackEnabled(enabled: Boolean)
    fun setWifiOnlyDownload(wifiOnly: Boolean)
    fun setStartGesture(gesture: StartGesture)
    fun setAutoInsertOnPause(enabled: Boolean)
    fun setSoundsAndHapticsEnabled(enabled: Boolean)
    fun setHalfSpacesEnabled(enabled: Boolean)
    fun setDropFillersEnabled(enabled: Boolean)
    fun setSpokenPunctuationEnabled(enabled: Boolean)
    fun setDigitStyle(style: DigitStyle)
    fun setThemeMode(theme: ThemeMode)
    fun setAppLanguage(language: AppLanguage)
    fun setOnboardingCompleted(completed: Boolean)
    fun toggleExcludedPackage(packageName: String)
    fun setBubbleOffset(packageName: String, offset: BubbleOffset)
}

private val Context.harfDataStore: DataStore<Preferences> by preferencesDataStore(name = "harf_settings")

class AndroidSettingsStore(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : SettingsStore {
    private val dataStore = context.applicationContext.harfDataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableState = MutableStateFlow(HarfSettings())
    private val mutableLoaded = MutableStateFlow(false)
    override val state: StateFlow<HarfSettings> = mutableState.asStateFlow()
    override val loaded: StateFlow<Boolean> = mutableLoaded.asStateFlow()

    init {
        scope.launch {
            dataStore.data.map(::fromPreferences).collect {
                mutableState.value = it
                mutableLoaded.value = true
            }
        }
    }

    override fun setMode(mode: DictationMode) = update(
        { it.copy(mode = mode) },
        { prefs -> prefs[KEY_MODE] = mode.name },
    )

    override fun setLanguage(language: DictationLanguage) = update(
        { it.copy(language = language) },
        { prefs -> prefs[KEY_LANGUAGE] = language.name },
    )

    override fun setActiveModelId(modelId: String) = update(
        { it.copy(activeModelId = modelId) },
        { prefs -> prefs[KEY_ACTIVE_MODEL] = modelId },
    )

    override fun setBubbleEnabled(enabled: Boolean) = update(
        { it.copy(bubbleEnabled = enabled) },
        { prefs -> prefs[KEY_BUBBLE_ENABLED] = enabled },
    )

    override fun setCleanupEnabled(enabled: Boolean) = update(
        { it.copy(cleanupEnabled = enabled) },
        { prefs -> prefs[KEY_CLEANUP_ENABLED] = enabled },
    )

    override fun setOfflineFallbackEnabled(enabled: Boolean) = update(
        { it.copy(offlineFallbackEnabled = enabled) },
        { prefs -> prefs[KEY_OFFLINE_FALLBACK] = enabled },
    )

    override fun setWifiOnlyDownload(wifiOnly: Boolean) = update(
        { it.copy(wifiOnlyDownload = wifiOnly) },
        { prefs -> prefs[KEY_WIFI_ONLY] = wifiOnly },
    )

    override fun setStartGesture(gesture: StartGesture) = update(
        { it.copy(startGesture = gesture) },
        { prefs -> prefs[KEY_START_GESTURE] = gesture.name },
    )

    override fun setAutoInsertOnPause(enabled: Boolean) = update(
        { it.copy(autoInsertOnPause = enabled) },
        { prefs -> prefs[KEY_AUTO_INSERT_ON_PAUSE] = enabled },
    )

    override fun setSoundsAndHapticsEnabled(enabled: Boolean) = update(
        { it.copy(soundsAndHapticsEnabled = enabled) },
        { prefs -> prefs[KEY_SOUNDS_HAPTICS] = enabled },
    )

    override fun setHalfSpacesEnabled(enabled: Boolean) = update(
        { it.copy(halfSpacesEnabled = enabled) },
        { prefs -> prefs[KEY_HALF_SPACES] = enabled },
    )

    override fun setDropFillersEnabled(enabled: Boolean) = update(
        { it.copy(dropFillersEnabled = enabled) },
        { prefs -> prefs[KEY_DROP_FILLERS] = enabled },
    )

    override fun setSpokenPunctuationEnabled(enabled: Boolean) = update(
        { it.copy(spokenPunctuationEnabled = enabled) },
        { prefs -> prefs[KEY_SPOKEN_PUNCTUATION] = enabled },
    )

    override fun setDigitStyle(style: DigitStyle) = update(
        { it.copy(digitStyle = style) },
        { prefs -> prefs[KEY_DIGIT_STYLE] = style.name },
    )

    override fun setThemeMode(theme: ThemeMode) = update(
        { it.copy(themeMode = theme) },
        { prefs -> prefs[KEY_THEME_MODE] = theme.name },
    )

    override fun setAppLanguage(language: AppLanguage) = update(
        { it.copy(appLanguage = language) },
        { prefs -> prefs[KEY_APP_LANGUAGE] = language.name },
    )

    override fun setOnboardingCompleted(completed: Boolean) = update(
        { it.copy(onboardingCompleted = completed) },
        { prefs -> prefs[KEY_ONBOARDING_DONE] = completed },
    )

    override fun toggleExcludedPackage(packageName: String) {
        mutableState.update { current ->
            val next = current.excludedPackages.toMutableSet().apply {
                if (!add(packageName)) remove(packageName)
            }.toSet()
            current.copy(excludedPackages = next)
        }
        scope.launch {
            dataStore.edit { prefs ->
                val current = prefs[KEY_EXCLUDED_PACKAGES] ?: emptySet()
                val next = current.toMutableSet().apply {
                    if (!add(packageName)) remove(packageName)
                }.toSet()
                prefs[KEY_EXCLUDED_PACKAGES] = next
            }
        }
    }

    override fun setBubbleOffset(packageName: String, offset: BubbleOffset) {
        mutableState.update { current ->
            current.copy(bubbleOffsets = current.bubbleOffsets + (packageName to offset))
        }
        scope.launch {
            dataStore.edit { prefs ->
                val current = prefs[KEY_BUBBLE_OFFSETS]?.let { raw ->
                    runCatching { json.decodeFromString<Map<String, BubbleOffset>>(raw) }.getOrNull()
                } ?: emptyMap()
                prefs[KEY_BUBBLE_OFFSETS] = json.encodeToString(current + (packageName to offset))
            }
        }
    }

    private fun update(
        inMemory: (HarfSettings) -> HarfSettings,
        persist: (androidx.datastore.preferences.core.MutablePreferences) -> Unit,
    ) {
        mutableState.update(inMemory)
        scope.launch {
            dataStore.edit { persist(it) }
        }
    }

    private fun fromPreferences(prefs: Preferences): HarfSettings {
        val mode = prefs[KEY_MODE]?.let { runCatching { DictationMode.valueOf(it) }.getOrNull() }
            ?: DictationMode.Local
        val lang = prefs[KEY_LANGUAGE]?.let { runCatching { DictationLanguage.valueOf(it) }.getOrNull() }
            ?: DictationLanguage.Auto
        val activeModel = prefs[KEY_ACTIVE_MODEL]?.takeIf { SpeechModelCatalog.find(it) != null }
            ?: SpeechModelCatalog.DEFAULT_MODEL_ID
        val gesture = prefs[KEY_START_GESTURE]?.let { runCatching { StartGesture.valueOf(it) }.getOrNull() }
            ?: StartGesture.TapAndHold
        val digits = prefs[KEY_DIGIT_STYLE]?.let { runCatching { DigitStyle.valueOf(it) }.getOrNull() }
            ?: DigitStyle.Auto
        val theme = prefs[KEY_THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.System
        val appLang = prefs[KEY_APP_LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
            ?: AppLanguage.System
        val offsets = prefs[KEY_BUBBLE_OFFSETS]?.let { raw ->
            runCatching { json.decodeFromString<Map<String, BubbleOffset>>(raw) }.getOrNull()
        } ?: emptyMap()
        return HarfSettings(
            mode = mode,
            language = lang,
            activeModelId = activeModel,
            bubbleEnabled = prefs[KEY_BUBBLE_ENABLED] ?: true,
            cleanupEnabled = prefs[KEY_CLEANUP_ENABLED] ?: true,
            offlineFallbackEnabled = prefs[KEY_OFFLINE_FALLBACK] ?: true,
            wifiOnlyDownload = prefs[KEY_WIFI_ONLY] ?: true,
            startGesture = gesture,
            autoInsertOnPause = prefs[KEY_AUTO_INSERT_ON_PAUSE] ?: false,
            soundsAndHapticsEnabled = prefs[KEY_SOUNDS_HAPTICS] ?: true,
            halfSpacesEnabled = prefs[KEY_HALF_SPACES] ?: true,
            dropFillersEnabled = prefs[KEY_DROP_FILLERS] ?: true,
            spokenPunctuationEnabled = prefs[KEY_SPOKEN_PUNCTUATION] ?: true,
            digitStyle = digits,
            themeMode = theme,
            appLanguage = appLang,
            onboardingCompleted = prefs[KEY_ONBOARDING_DONE] ?: false,
            excludedPackages = prefs[KEY_EXCLUDED_PACKAGES] ?: emptySet(),
            bubbleOffsets = offsets,
        )
    }

    private companion object {
        val KEY_MODE = stringPreferencesKey("mode")
        val KEY_LANGUAGE = stringPreferencesKey("language")
        val KEY_ACTIVE_MODEL = stringPreferencesKey("active_model_id")
        val KEY_BUBBLE_ENABLED = booleanPreferencesKey("bubble_enabled")
        val KEY_CLEANUP_ENABLED = booleanPreferencesKey("cleanup_enabled")
        val KEY_OFFLINE_FALLBACK = booleanPreferencesKey("offline_fallback")
        val KEY_WIFI_ONLY = booleanPreferencesKey("wifi_only_download")
        val KEY_START_GESTURE = stringPreferencesKey("start_gesture")
        val KEY_AUTO_INSERT_ON_PAUSE = booleanPreferencesKey("auto_insert_on_pause")
        val KEY_SOUNDS_HAPTICS = booleanPreferencesKey("sounds_haptics")
        val KEY_HALF_SPACES = booleanPreferencesKey("half_spaces")
        val KEY_DROP_FILLERS = booleanPreferencesKey("drop_fillers")
        val KEY_SPOKEN_PUNCTUATION = booleanPreferencesKey("spoken_punctuation")
        val KEY_DIGIT_STYLE = stringPreferencesKey("digit_style")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val KEY_EXCLUDED_PACKAGES = stringSetPreferencesKey("excluded_packages")
        val KEY_BUBBLE_OFFSETS = stringPreferencesKey("bubble_offsets")
    }
}
