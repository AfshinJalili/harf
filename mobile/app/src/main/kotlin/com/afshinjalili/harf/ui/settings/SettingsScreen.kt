package com.afshinjalili.harf.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.settings.AppLanguage
import com.afshinjalili.harf.settings.BubbleSize
import com.afshinjalili.harf.settings.BubbleVisibility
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

/**
 * Compact 4-section Settings screen ordered by daily frequency:
 * 1. Speech & engines (languages, on-device models, online Gemini & fallback)
 * 2. Floating button & input (visibility sheet, inline size pill, gesture sheet, auto-insert, excluded apps, Voice keyboard)
 * 3. Writing & dictionary (Word list + dedicated Writing & formatting sub-screen)
 * 4. App & privacy (inline theme & language pills, haptics, live permissions status, clear history sheet)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: HarfSettings,
    modelInstalledBytes: Long?,
    wordListCount: Int,
    maskedApiKey: String?,
    appVersion: String,
    permissionsReady: Boolean,
    onBack: () -> Unit,
    onOpenLanguages: () -> Unit,
    onOpenSpeechModel: () -> Unit,
    onOpenApiKey: () -> Unit,
    onToggleCleanup: (Boolean) -> Unit,
    onToggleOfflineFallback: (Boolean) -> Unit,
    onSelectBubbleVisibility: (BubbleVisibility) -> Unit,
    onSelectBubbleSize: (BubbleSize) -> Unit,
    onSelectStartGesture: (StartGesture) -> Unit,
    onToggleAutoInsertOnPause: (Boolean) -> Unit,
    onOpenExcludedApps: () -> Unit,
    onOpenVoiceKeyboardSettings: () -> Unit,
    onOpenWordList: () -> Unit,
    onOpenWritingSettings: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectAppLanguage: (AppLanguage) -> Unit,
    onToggleSoundsAndHaptics: (Boolean) -> Unit,
    onOpenPermissions: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showBubbleVisibilitySheet by remember { mutableStateOf(false) }
    var showGestureSheet by remember { mutableStateOf(false) }
    var showClearHistorySheet by remember { mutableStateOf(false) }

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

            // 1. Speech & engines
            SettingsSection(title = stringResource(R.string.settings_section_speech)) {
                val langSubtitle = DictationLanguage.normalizeSpoken(settings.spokenLanguages)
                    .joinToString(" · ") { it.nativeName }
                SettingsNavRow(
                    iconRes = R.drawable.ic_globe,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_languages),
                    subtitle = langSubtitle,
                    onClick = onOpenLanguages,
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
                SettingsNavRow(
                    iconRes = R.drawable.ic_cpu,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_speech_model),
                    subtitle = modelSubtitle,
                    onClick = onOpenSpeechModel,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsNavRow(
                    iconRes = R.drawable.ic_sparkle,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_api_key),
                    subtitle = maskedApiKey ?: stringResource(R.string.settings_api_key_empty),
                    onClick = onOpenApiKey,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_wand,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_cleanup),
                    subtitle = stringResource(R.string.settings_cleanup_desc),
                    checked = settings.cleanupEnabled,
                    onCheckedChange = onToggleCleanup,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_wifi_off,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_offline_fallback),
                    subtitle = stringResource(R.string.settings_offline_fallback_desc),
                    checked = settings.offlineFallbackEnabled,
                    onCheckedChange = onToggleOfflineFallback,
                )
            }

            // 2. Floating button & input
            SettingsSection(title = stringResource(R.string.settings_section_input)) {
                val visibilitySubtitle = when (settings.bubbleVisibility) {
                    BubbleVisibility.WhenTyping -> stringResource(R.string.settings_bubble_visibility_typing)
                    BubbleVisibility.Always -> stringResource(R.string.settings_bubble_visibility_always)
                }
                SettingsNavRow(
                    iconRes = R.drawable.ic_floating_tab,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_bubble_visibility),
                    subtitle = visibilitySubtitle,
                    onClick = { showBubbleVisibilitySheet = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSegmentedRow(
                    iconRes = R.drawable.ic_resize,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_bubble_size),
                    options = listOf(
                        BubbleSize.Small to stringResource(R.string.settings_bubble_size_small),
                        BubbleSize.Medium to stringResource(R.string.settings_bubble_size_medium),
                        BubbleSize.Large to stringResource(R.string.settings_bubble_size_large),
                    ),
                    selected = settings.bubbleSize,
                    onSelect = onSelectBubbleSize,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val gestureSubtitle = when (settings.startGesture) {
                    StartGesture.TapAndHold -> stringResource(R.string.settings_gesture_tap_hold)
                    StartGesture.TapOnly -> stringResource(R.string.settings_gesture_tap)
                    StartGesture.HoldOnly -> stringResource(R.string.settings_gesture_hold)
                }
                SettingsNavRow(
                    iconRes = R.drawable.ic_touch,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_start_gesture),
                    subtitle = gestureSubtitle,
                    onClick = { showGestureSheet = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_pause_circle,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_auto_insert_on_pause),
                    subtitle = stringResource(R.string.settings_auto_insert_on_pause_desc),
                    checked = settings.autoInsertOnPause,
                    onCheckedChange = onToggleAutoInsertOnPause,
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
                SettingsNavRow(
                    iconRes = R.drawable.ic_block,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_excluded_apps),
                    subtitle = excludedSubtitle,
                    onClick = onOpenExcludedApps,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsNavRow(
                    iconRes = R.drawable.ic_keyboard,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_voice_keyboard),
                    subtitle = stringResource(R.string.settings_voice_keyboard_desc),
                    onClick = onOpenVoiceKeyboardSettings,
                )
            }

            // 3. Writing & dictionary
            SettingsSection(title = stringResource(R.string.settings_section_writing)) {
                val wordSubtitle = if (wordListCount > 0) {
                    pluralStringResource(R.plurals.settings_word_list_count, wordListCount, wordListCount)
                } else {
                    stringResource(R.string.settings_word_list_desc)
                }
                SettingsNavRow(
                    iconRes = R.drawable.ic_book,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_word_list),
                    subtitle = wordSubtitle,
                    onClick = onOpenWordList,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsNavRow(
                    iconRes = R.drawable.ic_text_format,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_writing_formatting),
                    subtitle = writingSummary(settings),
                    onClick = onOpenWritingSettings,
                )
            }

            // 4. App & privacy
            SettingsSection(title = stringResource(R.string.settings_section_app)) {
                SettingsSegmentedRow(
                    iconRes = R.drawable.ic_palette,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_theme),
                    options = listOf(
                        ThemeMode.System to stringResource(R.string.settings_theme_system),
                        ThemeMode.Light to stringResource(R.string.settings_theme_light),
                        ThemeMode.Dark to stringResource(R.string.settings_theme_dark),
                    ),
                    selected = settings.themeMode,
                    onSelect = onSelectThemeMode,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSegmentedRow(
                    iconRes = R.drawable.ic_translate,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_app_language),
                    options = listOf(
                        AppLanguage.System to stringResource(R.string.settings_app_language_system),
                        AppLanguage.English to stringResource(R.string.settings_app_language_en),
                        AppLanguage.Persian to stringResource(R.string.settings_app_language_fa),
                    ),
                    selected = settings.appLanguage,
                    onSelect = onSelectAppLanguage,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_vibrate,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_sounds_haptics),
                    subtitle = stringResource(R.string.settings_sounds_haptics_desc),
                    checked = settings.soundsAndHapticsEnabled,
                    onCheckedChange = onToggleSoundsAndHaptics,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsNavRow(
                    iconRes = R.drawable.ic_shield,
                    iconTone = if (permissionsReady) SettingsIconTone.Accent else SettingsIconTone.Danger,
                    title = stringResource(R.string.settings_permissions),
                    subtitle = stringResource(R.string.settings_permissions_desc),
                    badgeText = stringResource(
                        if (permissionsReady) R.string.settings_permissions_ready else R.string.settings_permissions_needed,
                    ),
                    badgePositive = permissionsReady,
                    onClick = onOpenPermissions,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsNavRow(
                    iconRes = R.drawable.ic_delete,
                    iconTone = SettingsIconTone.Danger,
                    title = stringResource(R.string.settings_clear_history),
                    subtitle = stringResource(R.string.settings_clear_history_desc),
                    dangerTitle = true,
                    onClick = { showClearHistorySheet = true },
                )
            }

            Text(
                text = stringResource(R.string.settings_footer, appVersion),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = HarfSpacing.xs, bottom = HarfSpacing.sm),
            )
        }
    }

    if (showBubbleVisibilitySheet) {
        SettingsBottomSheetPicker(
            title = stringResource(R.string.settings_bubble_visibility),
            options = listOf(
                SheetOption(
                    value = BubbleVisibility.WhenTyping,
                    title = stringResource(R.string.settings_bubble_visibility_typing),
                    subtitle = stringResource(R.string.settings_bubble_visibility_typing_desc),
                ),
                SheetOption(
                    value = BubbleVisibility.Always,
                    title = stringResource(R.string.settings_bubble_visibility_always),
                    subtitle = stringResource(R.string.settings_bubble_visibility_always_desc),
                ),
            ),
            selected = settings.bubbleVisibility,
            onSelect = {
                onSelectBubbleVisibility(it)
                showBubbleVisibilitySheet = false
            },
            onDismiss = { showBubbleVisibilitySheet = false },
        )
    }

    if (showGestureSheet) {
        SettingsBottomSheetPicker(
            title = stringResource(R.string.settings_start_gesture),
            options = listOf(
                SheetOption(
                    value = StartGesture.TapAndHold,
                    title = stringResource(R.string.settings_gesture_tap_hold),
                    subtitle = stringResource(R.string.settings_gesture_tap_hold_desc),
                ),
                SheetOption(
                    value = StartGesture.TapOnly,
                    title = stringResource(R.string.settings_gesture_tap),
                    subtitle = stringResource(R.string.settings_gesture_tap_desc),
                ),
                SheetOption(
                    value = StartGesture.HoldOnly,
                    title = stringResource(R.string.settings_gesture_hold),
                    subtitle = stringResource(R.string.settings_gesture_hold_desc),
                ),
            ),
            selected = settings.startGesture,
            onSelect = {
                onSelectStartGesture(it)
                showGestureSheet = false
            },
            onDismiss = { showGestureSheet = false },
        )
    }

    if (showClearHistorySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showClearHistorySheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = HarfSpacing.xl, end = HarfSpacing.xl, bottom = HarfSpacing.xl),
                verticalArrangement = Arrangement.spacedBy(HarfSpacing.md),
            ) {
                Text(
                    text = stringResource(R.string.settings_clear_history_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.settings_clear_history_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = HarfSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                ) {
                    OutlinedButton(
                        onClick = { showClearHistorySheet = false },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.card_cancel))
                    }
                    Button(
                        onClick = {
                            showClearHistorySheet = false
                            onClearHistory()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_clear))
                    }
                }
            }
        }
    }
}

@Composable
private fun writingSummary(settings: HarfSettings): String {
    val parts = buildList {
        if (settings.halfSpacesEnabled) add(stringResource(R.string.settings_writing_summary_half_spaces))
        if (settings.dropFillersEnabled) add(stringResource(R.string.settings_writing_summary_fillers))
        if (settings.spokenPunctuationEnabled) add(stringResource(R.string.settings_writing_summary_punctuation))
        add(
            when (settings.digitStyle) {
                DigitStyle.Auto -> stringResource(R.string.settings_writing_summary_digits_auto)
                DigitStyle.Persian -> stringResource(R.string.settings_writing_summary_digits_persian)
                DigitStyle.Latin -> stringResource(R.string.settings_writing_summary_digits_latin)
            },
        )
    }
    return parts.joinToString(" · ")
}

internal enum class SettingsIconTone {
    Accent,
    Subtle,
    Danger,
}

internal data class SheetOption<T>(
    val value: T,
    val title: String,
    val subtitle: String,
)

@Composable
internal fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = HarfSpacing.xs),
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
internal fun SettingsRowIcon(
    @DrawableRes iconRes: Int,
    tone: SettingsIconTone,
) {
    val (bg, tint) = when (tone) {
        SettingsIconTone.Accent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) to MaterialTheme.colorScheme.primary
        SettingsIconTone.Subtle -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f) to MaterialTheme.colorScheme.onSurfaceVariant
        SettingsIconTone.Danger -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f) to MaterialTheme.colorScheme.error
    }
    Surface(
        color = bg,
        contentColor = tint,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.size(34.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun SettingsNavRow(
    @DrawableRes iconRes: Int,
    iconTone: SettingsIconTone,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    badgeText: String? = null,
    badgePositive: Boolean = true,
    dangerTitle: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = HarfSpacing.lg, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
    ) {
        SettingsRowIcon(iconRes = iconRes, tone = iconTone)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (dangerTitle) MaterialTheme.colorScheme.error else Color.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badgeText != null) {
            Surface(
                shape = CircleShape,
                color = if (badgePositive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
                contentColor = if (badgePositive) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_end),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(HarfSize.iconSm),
        )
    }
}

/** 1-tap inline segmented pill control for compact 2-3 option settings (zero modal popups). */
@Composable
internal fun <T> SettingsSegmentedRow(
    @DrawableRes iconRes: Int,
    iconTone: SettingsIconTone,
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HarfSpacing.lg, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
        ) {
            SettingsRowIcon(iconRes = iconRes, tone = iconTone)
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                options.forEach { (value, label) ->
                    val isSelected = value == selected
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        animationSpec = tween(durationMillis = 160),
                        label = "seg_bg",
                    )
                    val fgColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(durationMillis = 160),
                        label = "seg_fg",
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(bgColor)
                            .clickable { onSelect(value) }
                            .semantics {
                                role = Role.Tab
                                this.selected = isSelected
                            }
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = fgColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    @DrawableRes iconRes: Int,
    iconTone: SettingsIconTone,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = HarfSpacing.lg, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
    ) {
        SettingsRowIcon(iconRes = iconRes, tone = iconTone)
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

/** Modern thumb-reachable Material 3 bottom sheet picker replacing legacy AlertDialog radio popups. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SettingsBottomSheetPicker(
    title: String,
    options: List<SheetOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = HarfSpacing.lg, end = HarfSpacing.lg, bottom = HarfSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = HarfSpacing.xs, vertical = HarfSpacing.xs),
            )
            options.forEach { option ->
                val isSelected = option.value == selected
                Surface(
                    onClick = { onSelect(option.value) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HarfSpacing.lg, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = option.title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                            )
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .then(
                                    if (isSelected) {
                                        Modifier.background(MaterialTheme.colorScheme.primary)
                                    } else {
                                        Modifier.border(
                                            width = 1.5.dp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                            shape = CircleShape,
                                        )
                                    },
                                ),
                        ) {
                            if (isSelected) {
                                Icon(
                                    painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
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
            appVersion = "0.2.0-beta.1",
            permissionsReady = true,
            onBack = {},
            onOpenLanguages = {},
            onOpenSpeechModel = {},
            onOpenApiKey = {},
            onToggleCleanup = {},
            onToggleOfflineFallback = {},
            onSelectBubbleVisibility = {},
            onSelectBubbleSize = {},
            onSelectStartGesture = {},
            onToggleAutoInsertOnPause = {},
            onOpenExcludedApps = {},
            onOpenVoiceKeyboardSettings = {},
            onOpenWordList = {},
            onOpenWritingSettings = {},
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
            appVersion = "0.2.0-beta.1",
            permissionsReady = true,
            onBack = {},
            onOpenLanguages = {},
            onOpenSpeechModel = {},
            onOpenApiKey = {},
            onToggleCleanup = {},
            onToggleOfflineFallback = {},
            onSelectBubbleVisibility = {},
            onSelectBubbleSize = {},
            onSelectStartGesture = {},
            onToggleAutoInsertOnPause = {},
            onOpenExcludedApps = {},
            onOpenVoiceKeyboardSettings = {},
            onOpenWordList = {},
            onOpenWritingSettings = {},
            onSelectThemeMode = {},
            onSelectAppLanguage = {},
            onToggleSoundsAndHaptics = {},
            onOpenPermissions = {},
            onClearHistory = {},
        )
    }
}
