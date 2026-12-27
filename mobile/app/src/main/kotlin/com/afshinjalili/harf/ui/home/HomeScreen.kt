package com.afshinjalili.harf.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.dictation.Failure
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.history.HistoryEntry
import com.afshinjalili.harf.model.ModelTransferState
import com.afshinjalili.harf.model.SpeechModelCatalog
import com.afshinjalili.harf.settings.StartGesture
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.HarfMarkIcon
import com.afshinjalili.harf.ui.dictation.MorphingDictationActionBar
import com.afshinjalili.harf.ui.dictation.actionDestination
import com.afshinjalili.harf.ui.dictation.actionLabelRes
import com.afshinjalili.harf.ui.dictation.formatElapsedText
import com.afshinjalili.harf.ui.dictation.isReduceMotionEnabled
import com.afshinjalili.harf.ui.dictation.messageRes
import com.afshinjalili.harf.ui.dictation.topScrollFade
import com.afshinjalili.harf.ui.model.formatMegabytes
import com.afshinjalili.harf.ui.model.modelTitleRes
import com.afshinjalili.harf.ui.setup.SetupState
import com.afshinjalili.harf.ui.theme.HarfDuration
import com.afshinjalili.harf.ui.theme.HarfEasing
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
    spokenLanguages: List<DictationLanguage> = DictationLanguage.DEFAULT_SPOKEN,
    startGesture: StartGesture = StartGesture.TapAndHold,
    autoInsertOnPause: Boolean = false,
    onToggleAutoInsertOnPause: (Boolean) -> Unit = {},
    modelTransfer: ModelTransferState = ModelTransferState.Idle,
    formatTime: ((Long) -> String)? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    val timeFormatter = remember(locale) { DateFormat.getTimeInstance(DateFormat.SHORT, locale) }
    val resolveTime: (Long) -> String = formatTime ?: { millis -> timeFormatter.format(Date(millis)) }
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

            // Prominent top permissions banner whenever Microphone or Accessibility is missing.
            val missingMic = !setupState.microphoneAllowed
            val missingService = bubbleEnabled && !setupState.serviceOn
            if (missingMic || missingService) {
                val bannerBodyRes = when {
                    missingMic && missingService -> R.string.home_permissions_banner_both
                    missingMic -> R.string.home_permissions_banner_mic
                    else -> R.string.home_permissions_banner_service
                }
                PermissionsAlertBanner(
                    title = stringResource(R.string.home_permissions_banner_title),
                    body = stringResource(bannerBodyRes),
                    actionLabel = stringResource(R.string.home_permissions_banner_action),
                    onClick = onOpenPermissions,
                )
            }

            // Master Bubble status card
            val bubbleActive = setupState.microphoneAllowed && setupState.serviceOn && bubbleEnabled
            Surface(
                color = if (bubbleActive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (bubbleActive) {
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
                            !setupState.microphoneAllowed || !setupState.serviceOn -> R.string.home_bubble_needs_setup
                            bubbleEnabled -> R.string.home_bubble_on
                            else -> R.string.home_bubble_off
                        }
                        val descRes = when {
                            !setupState.microphoneAllowed || !setupState.serviceOn -> R.string.setup_subtitle
                            bubbleEnabled -> R.string.home_bubble_on_desc
                            else -> R.string.home_bubble_off_desc
                        }
                        Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(descRes), style = MaterialTheme.typography.bodySmall)
                    }
                    if (setupState.microphoneAllowed && setupState.serviceOn) {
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

            // Quick language switcher (Auto + user's chosen spoken languages)
            val enabledLanguages = DictationLanguage.normalizeSpoken(spokenLanguages)
            val showAutoChip = enabledLanguages.size > 1
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showAutoChip) {
                    FilterChip(
                        selected = language == DictationLanguage.Auto,
                        onClick = { onSelectLanguage(DictationLanguage.Auto) },
                        label = { Text(stringResource(R.string.lang_chip_auto), style = MaterialTheme.typography.labelMedium) },
                    )
                }
                enabledLanguages.forEach { lang ->
                    val isSelected = language == lang || (!showAutoChip && language == DictationLanguage.Auto)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            if (showAutoChip) {
                                onSelectLanguage(if (language == lang) DictationLanguage.Auto else lang)
                            }
                        },
                        label = { Text(lang.chipLabel, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }

            // Setup readiness banner or active on-device model indicator
            if (mode == DictationMode.Local && !modelInstalled) {
                val transferActive = modelTransfer is ModelTransferState.Downloading ||
                    modelTransfer is ModelTransferState.Verifying ||
                    modelTransfer is ModelTransferState.WaitingForWifi
                if (transferActive) {
                    ModelDownloadStatusBanner(
                        transfer = modelTransfer,
                        onOpenModels = onOpenSpeechModel,
                    )
                } else {
                    ActionBanner(
                        text = stringResource(R.string.home_model_banner),
                        actionLabel = stringResource(R.string.home_model_banner_action),
                        onAction = onOpenSpeechModel,
                    )
                }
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

            // Try it here live sandbox
            TryItSandboxCard(
                mode = mode,
                tryText = tryText,
                state = tryDictationState,
                startGesture = startGesture,
                modelInstalled = modelInstalled,
                modelTransfer = modelTransfer,
                onTryTextChange = onTryTextChange,
                onCopy = onCopyHistory,
                onStart = onStartTryDictation,
                onFinish = onFinishTryDictation,
                onCancel = onCancelTryDictation,
                onOpenDestination = { dest ->
                    when (dest) {
                        CardActionDestination.Permissions -> onOpenPermissions()
                        CardActionDestination.SpeechModel -> onOpenSpeechModel()
                        CardActionDestination.ApiKey -> onOpenApiKey()
                        CardActionDestination.Settings -> onOpenSettings()
                    }
                },
            )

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
                                    timeLabel = resolveTime(entry.timestampMillis),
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
private fun TryItSandboxCard(
    mode: DictationMode,
    tryText: String,
    state: DictationState,
    startGesture: StartGesture,
    modelInstalled: Boolean,
    modelTransfer: ModelTransferState,
    onTryTextChange: (String) -> Unit,
    onCopy: (String) -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onOpenDestination: (CardActionDestination) -> Unit,
) {
    val isListening = state is DictationState.Listening
    val isFinishing = state is DictationState.Finishing
    val isActive = isListening || isFinishing
    val isModelNotReady = state is DictationState.Failed && state.reason == Failure.ModelMissing
    val isFailed = state is DictationState.Failed && !isModelNotReady

    // Automatically clear a stale ModelMissing prompt as soon as the background download finishes.
    LaunchedEffect(modelInstalled, isModelNotReady) {
        if (modelInstalled && isModelNotReady) {
            onCancel()
        }
    }

    var lastMode by remember { mutableStateOf(mode) }
    var lastFellBack by remember { mutableStateOf(false) }
    var lastElapsed by remember { mutableStateOf(kotlin.time.Duration.ZERO) }
    var lastLevel by remember { mutableStateOf(0.4f) }
    if (state is DictationState.Listening) {
        lastMode = state.activeMode
        lastFellBack = state.fellBackToLocal
        lastElapsed = state.elapsed
        lastLevel = state.level
    } else if (!isFinishing) {
        lastMode = mode
        lastFellBack = false
    }

    val borderColor by animateColorAsState(
        targetValue = when {
            isActive -> HarfTheme.colors.listening.copy(alpha = if (isListening) 0.85f else 0.55f)
            isFailed -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        },
        animationSpec = tween(durationMillis = HarfDuration.short2),
        label = "try_card_border",
    )

    val context = LocalContext.current
    val reduceMotion = remember(context) { context.isReduceMotionEnabled() }
    val pulseAlpha = if (!isListening || reduceMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "try_live_dot")
        val animated by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "try_live_dot_alpha",
        )
        animated
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (isListening) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Card header: section label or live dictation status + quick Copy/Clear when idle.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    isActive -> {
                        val isOnline = lastMode == DictationMode.Online && !lastFellBack
                        val modeLabel = if (isOnline) {
                            stringResource(R.string.mode_online)
                        } else {
                            stringResource(R.string.mode_local)
                        }
                        if (isOnline) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .graphicsLayer { alpha = pulseAlpha }
                                    .background(HarfTheme.colors.listening, CircleShape),
                            )
                        } else {
                            Icon(
                                painterResource(R.drawable.ic_lock),
                                contentDescription = null,
                                tint = HarfTheme.colors.listening,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = modeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "·",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.outline,
                        )
                        Text(
                            text = formatElapsedText(lastElapsed),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> {
                        Text(
                            text = stringResource(R.string.home_try_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (!isListening && !isFinishing && tryText.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            onClick = { onCopy(tryText) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(R.drawable.ic_copy),
                                    contentDescription = stringResource(R.string.action_copy),
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                        Surface(
                            onClick = { onTryTextChange("") },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.height(28.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_clear),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }

            // Live dictation canvas: streams real-time partial text right inside the sandbox.
            val liveScroll = rememberScrollState()
            val livePartial = when (state) {
                is DictationState.Listening -> state.partialText
                is DictationState.Finishing -> state.partialText
                else -> ""
            }
            LaunchedEffect(liveScroll.maxValue, livePartial) {
                if (isListening || isFinishing) {
                    liveScroll.scrollTo(liveScroll.maxValue)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp, max = 148.dp)
                    .topScrollFade(liveScroll)
                    .verticalScroll(liveScroll),
            ) {
                when (state) {
                    is DictationState.Listening -> {
                        if (tryText.isEmpty() && state.partialText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.card_speak),
                                style = MaterialTheme.typography.bodyLarge,
                                color = HarfTheme.colors.partialText,
                            )
                        } else {
                            val tail = state.unstableTail
                            val annotated = buildAnnotatedString {
                                if (tryText.isNotEmpty()) {
                                    append(tryText)
                                    if (state.partialText.isNotEmpty() && !tryText.last().isWhitespace()) {
                                        append(' ')
                                    }
                                }
                                if (state.partialText.isNotEmpty()) {
                                    if (tail.isNotEmpty() && state.partialText.endsWith(tail)) {
                                        append(state.partialText.removeSuffix(tail))
                                        withStyle(SpanStyle(color = HarfTheme.colors.partialText)) {
                                            append(tail)
                                        }
                                    } else {
                                        append(state.partialText)
                                    }
                                }
                            }
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                    }
                    is DictationState.Finishing -> {
                        val previewText = buildString {
                            if (tryText.isNotEmpty()) {
                                append(tryText)
                                if (state.partialText.isNotEmpty() && !tryText.last().isWhitespace()) {
                                    append(' ')
                                }
                            }
                            append(state.partialText)
                        }
                        if (previewText.isNotEmpty()) {
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.card_speak),
                                style = MaterialTheme.typography.bodyLarge,
                                color = HarfTheme.colors.partialText,
                            )
                        }
                    }
                    else -> {
                        BasicTextField(
                            value = tryText,
                            onValueChange = onTryTextChange,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                textDirection = TextDirection.Content,
                            ),
                            cursorBrush = SolidColor(HarfTheme.colors.listening),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { innerTextField ->
                                if (tryText.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.home_try_placeholder),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    )
                                }
                                innerTextField()
                            },
                        )
                    }
                }
            }

            // Inline status/error strip if dictation failed or model is still downloading.
            if (state is DictationState.Failed) {
                if (state.reason == Failure.ModelMissing) {
                    TryModelStatusStrip(
                        modelTransfer = modelTransfer,
                        onOpenModels = { onOpenDestination(CardActionDestination.SpeechModel) },
                        onDismiss = onCancel,
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_error),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(state.reason.messageRes()),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                            val dest = state.reason.actionDestination()
                            val actionLabel = state.reason.actionLabelRes()
                            if (dest != null && actionLabel != null) {
                                TextButton(
                                    onClick = { onOpenDestination(dest) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp),
                                ) {
                                    Text(
                                        text = stringResource(actionLabel),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                            IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    painterResource(R.drawable.ic_close),
                                    contentDescription = stringResource(R.string.card_close),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Integrated bottom bar: morphs smoothly into the spinning Finishing pill on Done.
            if (isActive) {
                MorphingDictationActionBar(
                    isFinishing = isFinishing,
                    finishingPhase = (state as? DictationState.Finishing)?.phase,
                    level = lastLevel,
                    primaryLabel = stringResource(R.string.action_done),
                    onPrimary = onFinish,
                    onCancel = onCancel,
                    reduceMotion = reduceMotion,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (mode == DictationMode.Online) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .background(HarfTheme.colors.listening, CircleShape),
                            )
                        } else {
                            Icon(
                                painterResource(R.drawable.ic_lock),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = stringResource(
                                if (mode == DictationMode.Online) R.string.mode_online else R.string.mode_local,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    TrySpeakPillButton(
                        gesture = startGesture,
                        onTap = onStart,
                        onHoldStart = onStart,
                        onHoldRelease = onFinish,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrySpeakPillButton(
    gesture: StartGesture,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldRelease: () -> Unit,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldRelease by rememberUpdatedState(onHoldRelease)
    var pressed by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.standard),
        label = "try_speak_scale",
    )
    val speakLabel = stringResource(R.string.home_try_speak)

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .height(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .pointerInput(gesture) {
                var holdStarted = false
                detectTapGestures(
                    onTap = {
                        if (gesture != StartGesture.HoldOnly) currentOnTap()
                    },
                    onPress = {
                        pressed = true
                        holdStarted = false
                        try {
                            when (gesture) {
                                StartGesture.TapOnly -> tryAwaitRelease()
                                StartGesture.HoldOnly -> {
                                    holdStarted = true
                                    currentOnHoldStart()
                                    tryAwaitRelease()
                                    if (holdStarted) {
                                        holdStarted = false
                                        currentOnHoldRelease()
                                    }
                                }
                                StartGesture.TapAndHold -> {
                                    tryAwaitRelease()
                                    if (holdStarted) {
                                        holdStarted = false
                                        currentOnHoldRelease()
                                    }
                                }
                            }
                        } finally {
                            pressed = false
                            holdStarted = false
                        }
                    },
                    onLongPress = {
                        if (gesture == StartGesture.TapAndHold) {
                            holdStarted = true
                            currentOnHoldStart()
                        }
                    },
                )
            }
            .semantics {
                contentDescription = speakLabel
                role = Role.Button
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HarfMarkIcon(
                stemColor = MaterialTheme.colorScheme.onPrimary,
                voiceColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = speakLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun PermissionsAlertBanner(
    title: String,
    body: String,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_error),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.height(34.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 14.dp),
                    ) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TryModelStatusStrip(
    modelTransfer: ModelTransferState,
    onOpenModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        when (modelTransfer) {
            is ModelTransferState.Downloading -> {
                val fraction = modelTransfer.fraction
                val pct = modelTransfer.percent
                val name = stringResource(modelTitleRes(modelTransfer.modelId))
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.card_model_downloading_title, name),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    R.string.model_downloading_status,
                                    formatMegabytes(modelTransfer.downloadedBytes),
                                    formatMegabytes(modelTransfer.totalBytes),
                                    pct,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                            )
                        }
                        TextButton(
                            onClick = onOpenModels,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.card_model_view_models),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.card_close),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
            }

            is ModelTransferState.Verifying -> {
                val name = stringResource(modelTitleRes(modelTransfer.modelId))
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.card_model_verifying_title, name),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onOpenModels,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.card_model_view_models),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.card_close),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
            }

            is ModelTransferState.WaitingForWifi -> {
                val name = stringResource(modelTitleRes(modelTransfer.modelId))
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.card_model_waiting_wifi, name),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onOpenModels,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.card_model_view_models),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.card_close),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            else -> {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.card_model_missing),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(
                        onClick = onOpenModels,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.card_model_missing_action),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.card_close),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelDownloadStatusBanner(
    transfer: ModelTransferState,
    onOpenModels: () -> Unit,
) {
    Surface(
        onClick = onOpenModels,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = HarfShape.md,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
            ) {
                Icon(
                    painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(HarfSize.iconSm),
                )
                val label = when (transfer) {
                    is ModelTransferState.Downloading -> stringResource(
                        R.string.home_model_downloading_banner,
                        stringResource(modelTitleRes(transfer.modelId)),
                        transfer.percent,
                    )
                    is ModelTransferState.Verifying -> stringResource(
                        R.string.home_model_verifying_banner,
                        stringResource(modelTitleRes(transfer.modelId)),
                    )
                    is ModelTransferState.WaitingForWifi -> stringResource(
                        R.string.home_model_waiting_wifi_banner,
                        stringResource(modelTitleRes(transfer.modelId)),
                    )
                    else -> stringResource(R.string.home_model_banner)
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenModels) {
                    Text(stringResource(R.string.home_model_view_action))
                }
            }
            when (transfer) {
                is ModelTransferState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { transfer.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
                is ModelTransferState.Verifying -> {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
                else -> Unit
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
