package com.afshinjalili.harf.ui.home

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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.history.HistoryEntry
import com.afshinjalili.harf.model.SpeechModelCatalog
import com.afshinjalili.harf.settings.StartGesture
import com.afshinjalili.harf.ui.dictation.Bubble
import com.afshinjalili.harf.ui.dictation.Card
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.toBubbleFace
import com.afshinjalili.harf.ui.model.modelTitleRes
import com.afshinjalili.harf.ui.setup.SetupState
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme
import java.text.DateFormat
import java.util.Date

/**
 * Harf Home screen: master Bubble switch, Mode toggle, quick language & active model bar,
 * live try-it sandbox, and 24-hour local History with copy & delete actions.
 */
@Composable
fun HomeScreen(
    setupState: SetupState,
    bubbleEnabled: Boolean,
    mode: DictationMode,
    language: DictationLanguage,
    activeModelId: String,
    modelInstalled: Boolean,
    apiKeySet: Boolean,
    tryText: String,
    tryDictationState: DictationState,
    history: List<HistoryEntry>,
    onToggleBubble: (Boolean) -> Unit,
    onSelectMode: (DictationMode) -> Unit,
    onSelectLanguage: (DictationLanguage) -> Unit,
    onTryTextChange: (String) -> Unit,
    onStartTryDictation: () -> Unit,
    onFinishTryDictation: () -> Unit,
    onCancelTryDictation: () -> Unit,
    onUndoTryDictation: () -> Unit,
    onCopyHistory: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSpeechModel: () -> Unit,
    onOpenApiKey: () -> Unit,
    modifier: Modifier = Modifier,
    startGesture: StartGesture = StartGesture.TapAndHold,
    autoInsertOnPause: Boolean = false,
    onToggleAutoInsertOnPause: (Boolean) -> Unit = {},
    formatTime: (Long) -> String = ::formatLocalTime,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs)) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.welcome_headline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(HarfSize.touchTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_settings),
                        contentDescription = stringResource(R.string.action_settings),
                    )
                }
            }

            // Master Bubble status card
            Surface(
                color = if (setupState.ready && bubbleEnabled) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (setupState.ready && bubbleEnabled) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(HarfSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                    ) {
                        val titleRes = when {
                            !setupState.ready -> R.string.home_bubble_needs_setup
                            bubbleEnabled -> R.string.home_bubble_on
                            else -> R.string.home_bubble_off
                        }
                        val descRes = when {
                            !setupState.ready -> R.string.setup_subtitle
                            bubbleEnabled -> R.string.home_bubble_on_desc
                            else -> R.string.home_bubble_off_desc
                        }
                        Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(descRes), style = MaterialTheme.typography.bodySmall)
                    }
                    if (setupState.ready) {
                        Switch(checked = bubbleEnabled, onCheckedChange = onToggleBubble)
                    } else {
                        FilledTonalButton(onClick = onOpenPermissions) {
                            Text(stringResource(R.string.home_finish_setup))
                        }
                    }
                }
            }

            // Mode segmented toggle
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = mode == DictationMode.Local,
                    onClick = { onSelectMode(DictationMode.Local) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        Icon(
                            painterResource(R.drawable.ic_lock),
                            contentDescription = null,
                            modifier = Modifier.size(HarfSize.iconSm),
                        )
                    },
                ) {
                    Text(stringResource(R.string.mode_local))
                }
                SegmentedButton(
                    selected = mode == DictationMode.Online,
                    onClick = { onSelectMode(DictationMode.Online) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        Icon(
                            painterResource(R.drawable.ic_online),
                            contentDescription = null,
                            modifier = Modifier.size(HarfSize.iconSm),
                        )
                    },
                ) {
                    Text(stringResource(R.string.mode_online))
                }
            }

            // Quick language switcher (Auto / فارسی / EN)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = language == DictationLanguage.Auto,
                    onClick = { onSelectLanguage(DictationLanguage.Auto) },
                    label = { Text(stringResource(R.string.lang_chip_auto), style = MaterialTheme.typography.labelMedium) },
                )
                FilterChip(
                    selected = language == DictationLanguage.Persian,
                    onClick = { onSelectLanguage(DictationLanguage.Persian) },
                    label = { Text(stringResource(R.string.lang_chip_persian), style = MaterialTheme.typography.labelMedium) },
                )
                FilterChip(
                    selected = language == DictationLanguage.English,
                    onClick = { onSelectLanguage(DictationLanguage.English) },
                    label = { Text(stringResource(R.string.lang_chip_english), style = MaterialTheme.typography.labelMedium) },
                )
            }

            // Setup readiness banner or active on-device model indicator
            if (mode == DictationMode.Local && !modelInstalled) {
                ActionBanner(
                    text = stringResource(R.string.home_model_banner),
                    actionLabel = stringResource(R.string.home_model_banner_action),
                    onAction = onOpenSpeechModel,
                )
            } else if (mode == DictationMode.Local && modelInstalled) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = HarfShape.md,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSpeechModel),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(HarfSize.iconSm),
                        )
                        Text(
                            stringResource(R.string.home_active_model_label, stringResource(modelTitleRes(activeModelId))),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenSpeechModel) {
                            Text(stringResource(R.string.home_active_model_manage))
                        }
                    }
                }
            } else if (mode == DictationMode.Online && !apiKeySet) {
                ActionBanner(
                    text = stringResource(R.string.home_key_banner),
                    actionLabel = stringResource(R.string.home_key_banner_action),
                    onAction = onOpenApiKey,
                )
            }

            // Auto-insert on pause quick toggle
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleAutoInsertOnPause(!autoInsertOnPause) }
                        .padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                    ) {
                        Text(
                            stringResource(R.string.settings_auto_insert_on_pause),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.settings_auto_insert_on_pause_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = autoInsertOnPause, onCheckedChange = onToggleAutoInsertOnPause)
                }
            }

            // Try it here sandbox
            Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.home_try_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (tryText.isNotEmpty()) {
                        TextButton(onClick = { onTryTextChange("") }) {
                            Text(stringResource(R.string.action_clear))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                ) {
                    OutlinedTextField(
                        value = tryText,
                        onValueChange = onTryTextChange,
                        placeholder = { Text(stringResource(R.string.home_try_placeholder)) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        minLines = 3,
                        modifier = Modifier.weight(1f),
                    )
                    Bubble(
                        face = tryDictationState.toBubbleFace(),
                        level = (tryDictationState as? DictationState.Listening)?.level ?: 0.6f,
                        gesture = startGesture,
                        onTap = {
                            when (tryDictationState) {
                                is DictationState.Listening -> onFinishTryDictation()
                                is DictationState.Failed -> onCancelTryDictation()
                                else -> onStartTryDictation()
                            }
                        },
                        onHoldStart = onStartTryDictation,
                        onHoldRelease = onFinishTryDictation,
                    )
                }

                if (tryDictationState !is DictationState.Idle && tryDictationState !is DictationState.Ready) {
                    Card(
                        state = tryDictationState,
                        selectedLanguage = language,
                        onSelectLanguage = onSelectLanguage,
                        onInsert = onFinishTryDictation,
                        onCancel = onCancelTryDictation,
                        onUndo = onUndoTryDictation,
                        onOpenHarf = { dest ->
                            when (dest) {
                                CardActionDestination.Permissions -> onOpenPermissions()
                                CardActionDestination.SpeechModel -> onOpenSpeechModel()
                                CardActionDestination.ApiKey -> onOpenApiKey()
                            }
                        },
                    )
                }
            }

            // Recent dictations (24-hour local History)
            Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
                Text(
                    stringResource(R.string.home_recent_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = HarfShape.md,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (history.isEmpty()) {
                        Text(
                            stringResource(R.string.home_recent_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(HarfSpacing.lg),
                        )
                    } else {
                        Column {
                            history.forEachIndexed { index, entry ->
                                HistoryRow(
                                    entry = entry,
                                    timeLabel = formatTime(entry.timestampMillis),
                                    onCopy = { onCopyHistory(entry.text) },
                                    onDelete = { onDeleteHistory(entry.id) },
                                )
                                if (index < history.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.home_recent_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ActionBanner(text: String, actionLabel: String, onAction: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = HarfShape.md,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

private fun formatLocalTime(timestampMillis: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timestampMillis))

@Composable
private fun HistoryRow(
    entry: HistoryEntry,
    timeLabel: String,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val meta = if (entry.appLabel.isNotBlank()) "$timeLabel · ${entry.appLabel}" else timeLabel
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCopy)
            .padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs)) {
            Text(
                entry.text,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onCopy, modifier = Modifier.size(HarfSize.touchTarget)) {
            Icon(
                painterResource(R.drawable.ic_copy),
                contentDescription = stringResource(R.string.action_copy),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(HarfSize.touchTarget)) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = stringResource(R.string.action_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val sampleHistory = listOf(
    HistoryEntry("1", "سلام مریم، فردا ساعت ۱۰ جلسه داریم.", 1_766_050_000_000L, "Messages", DictationMode.Local),
    HistoryEntry("2", "Running ten minutes late, sorry.", 1_766_040_000_000L, "Email", DictationMode.Online),
)

@Preview(name = "Home, ready")
@Composable
private fun HomeReadyPreview() {
    HarfTheme(darkTheme = false) {
        HomeScreen(
            setupState = SetupState(microphoneAllowed = true, serviceOn = true),
            bubbleEnabled = true,
            mode = DictationMode.Local,
            language = DictationLanguage.Auto,
            activeModelId = SpeechModelCatalog.DEFAULT_MODEL_ID,
            modelInstalled = true,
            apiKeySet = false,
            tryText = "",
            tryDictationState = DictationState.Ready,
            history = sampleHistory,
            onToggleBubble = {},
            onSelectMode = {},
            onSelectLanguage = {},
            onTryTextChange = {},
            onStartTryDictation = {},
            onFinishTryDictation = {},
            onCancelTryDictation = {},
            onUndoTryDictation = {},
            onCopyHistory = {},
            onDeleteHistory = {},
            onOpenSettings = {},
            onOpenPermissions = {},
            onOpenSpeechModel = {},
            onOpenApiKey = {},
            formatTime = { "10:42" },
        )
    }
}

@Preview(name = "Home, Persian, dark", locale = "fa")
@Composable
private fun HomePersianDarkPreview() {
    HarfTheme(darkTheme = true) {
        HomeScreen(
            setupState = SetupState(microphoneAllowed = true, serviceOn = true),
            bubbleEnabled = true,
            mode = DictationMode.Local,
            language = DictationLanguage.Auto,
            activeModelId = SpeechModelCatalog.DEFAULT_MODEL_ID,
            modelInstalled = false,
            apiKeySet = false,
            tryText = "سلام، این یک آزمایش با حرف است.",
            tryDictationState = DictationState.Ready,
            history = sampleHistory,
            onToggleBubble = {},
            onSelectMode = {},
            onSelectLanguage = {},
            onTryTextChange = {},
            onStartTryDictation = {},
            onFinishTryDictation = {},
            onCancelTryDictation = {},
            onUndoTryDictation = {},
            onCopyHistory = {},
            onDeleteHistory = {},
            onOpenSettings = {},
            onOpenPermissions = {},
            onOpenSpeechModel = {},
            onOpenApiKey = {},
            formatTime = { "۱۰:۴۲" },
        )
    }
}
