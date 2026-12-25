package com.afshinjalili.harf.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.settings.AppLanguage
import com.afshinjalili.harf.settings.HarfSettings
import com.afshinjalili.harf.settings.StartGesture
import com.afshinjalili.harf.settings.ThemeMode
import com.afshinjalili.harf.text.DigitStyle
import com.afshinjalili.harf.ui.model.formatMegabytes
import com.afshinjalili.harf.ui.model.modelTitleRes
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** Grouped Settings screen matching Harf's Firuzeh design system and desktop feature set. */
@Composable
fun SettingsScreen(
    settings: HarfSettings,
    modelInstalledBytes: Long?,
    wordListCount: Int,
    maskedApiKey: String?,
    appVersion: String,
    onBack: () -> Unit,
    onSelectLanguage: (DictationLanguage) -> Unit,
    onOpenSpeechModel: () -> Unit,
    onOpenWordList: () -> Unit,
    onToggleHalfSpaces: (Boolean) -> Unit,
    onToggleDropFillers: (Boolean) -> Unit,
    onToggleSpokenPunctuation: (Boolean) -> Unit,
    onSelectDigitStyle: (DigitStyle) -> Unit,
    onOpenApiKey: () -> Unit,
    onToggleCleanup: (Boolean) -> Unit,
    onToggleOfflineFallback: (Boolean) -> Unit,
    onSelectStartGesture: (StartGesture) -> Unit,
    onToggleAutoInsertOnPause: (Boolean) -> Unit,
    onOpenExcludedApps: () -> Unit,
    onOpenVoiceKeyboardSettings: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectAppLanguage: (AppLanguage) -> Unit,
    onToggleSoundsAndHaptics: (Boolean) -> Unit,
    onOpenPermissions: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showGestureDialog by remember { mutableStateOf(false) }
    var showDigitsDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showAppLanguageDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(HarfSize.touchTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_speech)) {
                val langSubtitle = when (settings.language) {
                    DictationLanguage.Auto -> stringResource(R.string.lang_auto_desc)
                    DictationLanguage.Persian -> stringResource(R.string.lang_persian)
                    DictationLanguage.English -> stringResource(R.string.lang_english)
                }
                NavRow(
                    title = stringResource(R.string.settings_languages),
                    subtitle = langSubtitle,
                    onClick = { showLanguageDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val modelSubtitle = if (modelInstalledBytes != null) {
                    stringResource(
                        R.string.settings_speech_model_summary,
                        stringResource(modelTitleRes(settings.activeModelId)),
                        formatMegabytes(modelInstalledBytes),
                    )
                } else {
                    stringResource(R.string.model_not_installed_status)
                }
                NavRow(
                    title = stringResource(R.string.settings_speech_model),
                    subtitle = modelSubtitle,
                    onClick = onOpenSpeechModel,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val wordSubtitle = if (wordListCount > 0) {
                    pluralStringResource(R.plurals.settings_word_list_count, wordListCount, wordListCount)
                } else {
                    stringResource(R.string.settings_word_list_desc)
                }
                NavRow(
                    title = stringResource(R.string.settings_word_list),
                    subtitle = wordSubtitle,
                    onClick = onOpenWordList,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_writing)) {
                SwitchRow(
                    title = stringResource(R.string.settings_half_spaces),
                    subtitle = stringResource(R.string.settings_half_spaces_desc),
                    checked = settings.halfSpacesEnabled,
                    onCheckedChange = onToggleHalfSpaces,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.settings_drop_fillers),
                    subtitle = stringResource(R.string.settings_drop_fillers_desc),
                    checked = settings.dropFillersEnabled,
                    onCheckedChange = onToggleDropFillers,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.settings_spoken_punctuation),
                    subtitle = stringResource(R.string.settings_spoken_punctuation_desc),
                    checked = settings.spokenPunctuationEnabled,
                    onCheckedChange = onToggleSpokenPunctuation,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val digitsSubtitle = when (settings.digitStyle) {
                    DigitStyle.Auto -> stringResource(R.string.settings_digits_auto)
                    DigitStyle.Persian -> stringResource(R.string.settings_digits_persian)
                    DigitStyle.Latin -> stringResource(R.string.settings_digits_latin)
                }
                NavRow(
                    title = stringResource(R.string.settings_digits),
                    subtitle = digitsSubtitle,
                    onClick = { showDigitsDialog = true },
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_online)) {
                NavRow(
                    title = stringResource(R.string.settings_api_key),
                    subtitle = maskedApiKey ?: stringResource(R.string.settings_api_key_empty),
                    onClick = onOpenApiKey,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(HarfSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                ) {
                    Text(stringResource(R.string.settings_online_models_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.settings_online_models_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.settings_cleanup),
                    subtitle = stringResource(R.string.settings_cleanup_desc),
                    checked = settings.cleanupEnabled,
                    onCheckedChange = onToggleCleanup,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.settings_offline_fallback),
                    subtitle = stringResource(R.string.settings_offline_fallback_desc),
                    checked = settings.offlineFallbackEnabled,
                    onCheckedChange = onToggleOfflineFallback,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_bubble)) {
                SwitchRow(
                    title = stringResource(R.string.settings_auto_insert_on_pause),
                    subtitle = stringResource(R.string.settings_auto_insert_on_pause_desc),
                    checked = settings.autoInsertOnPause,
                    onCheckedChange = onToggleAutoInsertOnPause,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val gestureSubtitle = when (settings.startGesture) {
                    StartGesture.TapAndHold -> stringResource(R.string.settings_gesture_tap_hold)
                    StartGesture.TapOnly -> stringResource(R.string.settings_gesture_tap)
                    StartGesture.HoldOnly -> stringResource(R.string.settings_gesture_hold)
                }
                NavRow(
                    title = stringResource(R.string.settings_start_gesture),
                    subtitle = gestureSubtitle,
                    onClick = { showGestureDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val excludedSubtitle = if (settings.excludedPackages.isEmpty()) {
                    stringResource(R.string.settings_excluded_none)
                } else {
                    pluralStringResource(
                        R.plurals.settings_excluded_count,
                        settings.excludedPackages.size,
                        settings.excludedPackages.size,
                    )
                }
                NavRow(
                    title = stringResource(R.string.settings_excluded_apps),
                    subtitle = excludedSubtitle,
                    onClick = onOpenExcludedApps,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_keyboard)) {
                NavRow(
                    title = stringResource(R.string.settings_voice_keyboard),
                    subtitle = stringResource(R.string.settings_voice_keyboard_desc),
                    onClick = onOpenVoiceKeyboardSettings,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_general)) {
                val themeSubtitle = when (settings.themeMode) {
                    ThemeMode.System -> stringResource(R.string.settings_theme_system)
                    ThemeMode.Light -> stringResource(R.string.settings_theme_light)
                    ThemeMode.Dark -> stringResource(R.string.settings_theme_dark)
                }
                NavRow(
                    title = stringResource(R.string.settings_theme),
                    subtitle = themeSubtitle,
                    onClick = { showThemeDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val appLangSubtitle = when (settings.appLanguage) {
                    AppLanguage.System -> stringResource(R.string.settings_app_language_system)
                    AppLanguage.English -> stringResource(R.string.settings_app_language_en)
                    AppLanguage.Persian -> stringResource(R.string.settings_app_language_fa)
                }
                NavRow(
                    title = stringResource(R.string.settings_app_language),
                    subtitle = appLangSubtitle,
                    onClick = { showAppLanguageDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.settings_sounds_haptics),
                    subtitle = stringResource(R.string.settings_sounds_haptics_desc),
                    checked = settings.soundsAndHapticsEnabled,
                    onCheckedChange = onToggleSoundsAndHaptics,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavRow(
                    title = stringResource(R.string.settings_permissions),
                    subtitle = stringResource(R.string.settings_permissions_desc),
                    onClick = onOpenPermissions,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavRow(
                    title = stringResource(R.string.settings_clear_history),
                    subtitle = stringResource(R.string.settings_clear_history_desc),
                    onClick = { showClearHistoryDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(HarfSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                ) {
                    Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.settings_about_desc, appVersion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showLanguageDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_languages),
            options = listOf(
                DictationLanguage.Auto to stringResource(R.string.lang_auto_desc),
                DictationLanguage.Persian to stringResource(R.string.lang_persian),
                DictationLanguage.English to stringResource(R.string.lang_english),
            ),
            selected = settings.language,
            onSelect = {
                onSelectLanguage(it)
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showDigitsDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_digits),
            options = listOf(
                DigitStyle.Auto to stringResource(R.string.settings_digits_auto),
                DigitStyle.Persian to stringResource(R.string.settings_digits_persian),
                DigitStyle.Latin to stringResource(R.string.settings_digits_latin),
            ),
            selected = settings.digitStyle,
            onSelect = {
                onSelectDigitStyle(it)
                showDigitsDialog = false
            },
            onDismiss = { showDigitsDialog = false },
        )
    }

    if (showGestureDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_start_gesture),
            options = listOf(
                StartGesture.TapAndHold to stringResource(R.string.settings_gesture_tap_hold),
                StartGesture.TapOnly to stringResource(R.string.settings_gesture_tap),
                StartGesture.HoldOnly to stringResource(R.string.settings_gesture_hold),
            ),
            selected = settings.startGesture,
            onSelect = {
                onSelectStartGesture(it)
                showGestureDialog = false
            },
            onDismiss = { showGestureDialog = false },
        )
    }

    if (showThemeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = listOf(
                ThemeMode.System to stringResource(R.string.settings_theme_system),
                ThemeMode.Light to stringResource(R.string.settings_theme_light),
                ThemeMode.Dark to stringResource(R.string.settings_theme_dark),
            ),
            selected = settings.themeMode,
            onSelect = {
                onSelectThemeMode(it)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false },
        )
    }

    if (showAppLanguageDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_app_language),
            options = listOf(
                AppLanguage.System to stringResource(R.string.settings_app_language_system),
                AppLanguage.English to stringResource(R.string.settings_app_language_en),
                AppLanguage.Persian to stringResource(R.string.settings_app_language_fa),
            ),
            selected = settings.appLanguage,
            onSelect = {
                onSelectAppLanguage(it)
                showAppLanguageDialog = false
            },
            onDismiss = { showAppLanguageDialog = false },
        )
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(stringResource(R.string.settings_clear_history_confirm_title)) },
            text = { Text(stringResource(R.string.settings_clear_history_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearHistory()
                    },
                ) {
                    Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(stringResource(R.string.card_cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = HarfShape.md,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(HarfSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            painterResource(R.drawable.ic_chevron_end),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(HarfSize.iconSm),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(HarfSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = HarfSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.card_close)) }
        },
    )
}

@Preview(name = "Settings")
@Composable
private fun SettingsPreview() {
    HarfTheme(darkTheme = false) {
        SettingsScreen(
            settings = HarfSettings(),
            modelInstalledBytes = 41_000_000L,
            wordListCount = 5,
            maskedApiKey = "•••• 3fQa",
            appVersion = "0.2.0",
            onBack = {},
            onSelectLanguage = {},
            onOpenSpeechModel = {},
            onOpenWordList = {},
            onToggleHalfSpaces = {},
            onToggleDropFillers = {},
            onToggleSpokenPunctuation = {},
            onSelectDigitStyle = {},
            onOpenApiKey = {},
            onToggleCleanup = {},
            onToggleOfflineFallback = {},
            onSelectStartGesture = {},
            onToggleAutoInsertOnPause = {},
            onOpenExcludedApps = {},
            onOpenVoiceKeyboardSettings = {},
            onSelectThemeMode = {},
            onSelectAppLanguage = {},
            onToggleSoundsAndHaptics = {},
            onOpenPermissions = {},
            onClearHistory = {},
        )
    }
}

@Preview(name = "Settings, Persian, dark", locale = "fa")
@Composable
private fun SettingsPersianDarkPreview() {
    HarfTheme(darkTheme = true) {
        SettingsScreen(
            settings = HarfSettings(),
            modelInstalledBytes = 41_000_000L,
            wordListCount = 5,
            maskedApiKey = "•••• 3fQa",
            appVersion = "0.2.0",
            onBack = {},
            onSelectLanguage = {},
            onOpenSpeechModel = {},
            onOpenWordList = {},
            onToggleHalfSpaces = {},
            onToggleDropFillers = {},
            onToggleSpokenPunctuation = {},
            onSelectDigitStyle = {},
            onOpenApiKey = {},
            onToggleCleanup = {},
            onToggleOfflineFallback = {},
            onSelectStartGesture = {},
            onToggleAutoInsertOnPause = {},
            onOpenExcludedApps = {},
            onOpenVoiceKeyboardSettings = {},
            onSelectThemeMode = {},
            onSelectAppLanguage = {},
            onToggleSoundsAndHaptics = {},
            onOpenPermissions = {},
            onClearHistory = {},
        )
    }
}
