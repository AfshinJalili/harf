package com.afshinjalili.harf.ime

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.dictation.Failure
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.model.ModelTransferState
import com.afshinjalili.harf.settings.StartGesture
import com.afshinjalili.harf.ui.dictation.Bubble
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.actionDestination
import com.afshinjalili.harf.ui.dictation.actionLabelRes
import com.afshinjalili.harf.ui.dictation.formatElapsedText
import com.afshinjalili.harf.ui.dictation.messageRes
import com.afshinjalili.harf.ui.dictation.toBubbleFace
import com.afshinjalili.harf.ui.model.modelTitleRes
import com.afshinjalili.harf.ui.theme.HarfDuration
import com.afshinjalili.harf.ui.theme.HarfEasing
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Harf's Voice keyboard UI: renders Dictation state, lets the user start/finish dictation,
 * switch language (Auto / فارسی / EN), backspace, or return to the previous keyboard.
 */
@Composable
fun VoiceKeyboardPanel(
    state: DictationState,
    defaultMode: DictationMode,
    language: DictationLanguage,
    sensitiveField: Boolean,
    onToggleDictation: () -> Unit,
    onCancel: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    onBackspace: () -> Unit,
    onOpenHarf: (CardActionDestination) -> Unit,
    modifier: Modifier = Modifier,
    spokenLanguages: List<DictationLanguage> = DictationLanguage.DEFAULT_SPOKEN,
    onSelectLanguage: (DictationLanguage) -> Unit = {},
    startGesture: StartGesture = StartGesture.TapAndHold,
    onStartDictation: () -> Unit = onToggleDictation,
    onFinishDictation: () -> Unit = onToggleDictation,
    hapticsEnabled: Boolean = true,
    modelTransfer: ModelTransferState = ModelTransferState.Idle,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                sensitiveField -> {
                    Text(
                        text = stringResource(R.string.card_insertion_refused),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                state is DictationState.Listening -> {
                    val text = state.partialText.ifEmpty { stringResource(R.string.card_speak) }
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        color = if (state.partialText.isEmpty()) HarfTheme.colors.partialText else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                state is DictationState.Finishing -> {
                    val labelRes = when (state.phase) {
                        FinishingPhase.Inserting -> R.string.card_inserting
                        FinishingPhase.SecondPass -> R.string.card_second_pass
                        FinishingPhase.Cleanup -> R.string.card_cleanup
                    }
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state is DictationState.Failed -> {
                    val downloadingTransfer = if (state.reason == Failure.ModelMissing) {
                        modelTransfer as? ModelTransferState.Downloading
                    } else {
                        null
                    }
                    val verifyingTransfer = if (state.reason == Failure.ModelMissing) {
                        modelTransfer as? ModelTransferState.Verifying
                    } else {
                        null
                    }
                    if (downloadingTransfer != null || verifyingTransfer != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                            ) {
                                val text = if (downloadingTransfer != null) {
                                    stringResource(
                                        R.string.home_model_downloading_banner,
                                        stringResource(modelTitleRes(downloadingTransfer.modelId)),
                                        downloadingTransfer.percent,
                                    )
                                } else {
                                    stringResource(
                                        R.string.home_model_verifying_banner,
                                        stringResource(modelTitleRes(verifyingTransfer!!.modelId)),
                                    )
                                }
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { onOpenHarf(CardActionDestination.SpeechModel) }) {
                                    Text(stringResource(R.string.card_model_view_models))
                                }
                            }
                            if (downloadingTransfer != null) {
                                LinearProgressIndicator(
                                    progress = { downloadingTransfer.fraction },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                        ) {
                            Text(
                                text = stringResource(state.reason.messageRes()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (state.reason == Failure.ModelMissing) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.weight(1f),
                            )
                            val dest = state.reason.actionDestination()
                            val actionLabel = state.reason.actionLabelRes()
                            if (dest != null && actionLabel != null) {
                                TextButton(onClick = { onOpenHarf(dest) }) {
                                    Text(stringResource(actionLabel))
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = stringResource(R.string.voice_keyboard_tap_to_speak),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Center controls: Switch keyboard | Big Harf button | Backspace (or Cancel while listening)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                FilledTonalIconButton(
                    onClick = onSwitchKeyboard,
                    modifier = Modifier.size(HarfSize.touchTarget),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_keyboard),
                        contentDescription = stringResource(R.string.voice_keyboard_switch),
                    )
                }

                Box(contentAlignment = Alignment.Center) {
                    Bubble(
                        face = state.toBubbleFace(),
                        level = (state as? DictationState.Listening)?.level ?: 0.6f,
                        gesture = startGesture,
                        onTap = { if (!sensitiveField) onToggleDictation() },
                        onHoldStart = { if (!sensitiveField && state is DictationState.Ready) onStartDictation() },
                        onHoldRelease = { if (!sensitiveField && state is DictationState.Listening) onFinishDictation() },
                    )
                }

                if (state is DictationState.Listening) {
                    FilledTonalIconButton(
                        onClick = onCancel,
                        modifier = Modifier.size(HarfSize.touchTarget),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.card_cancel),
                        )
                    }
                } else {
                    RepeatableBackspaceButton(
                        onBackspace = onBackspace,
                        hapticsEnabled = hapticsEnabled,
                    )
                }
            }

            // Footer: active mode + quick language toggle + elapsed timer
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val mode = (state as? DictationState.Listening)?.activeMode ?: defaultMode
                val fellBack = (state as? DictationState.Listening)?.fellBackToLocal == true
                val isOnline = mode == DictationMode.Online && !fellBack
                val modeLabel = when {
                    fellBack -> stringResource(R.string.mode_local_fallback)
                    isOnline -> stringResource(R.string.mode_online)
                    else -> stringResource(R.string.mode_local)
                }
                val tint = if (isOnline) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
                ) {
                    Icon(
                        painterResource(if (isOnline) R.drawable.ic_online else R.drawable.ic_lock),
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    Text(
                        modeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = tint,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
                ) {
                    val enabledLanguages = DictationLanguage.normalizeSpoken(spokenLanguages)
                    val cycle = if (enabledLanguages.size > 1) {
                        listOf(DictationLanguage.Auto) + enabledLanguages
                    } else {
                        enabledLanguages
                    }
                    val currentIndex = cycle.indexOf(language).coerceAtLeast(0)
                    val nextLang = cycle[(currentIndex + 1) % cycle.size]
                    val activeLang = cycle[currentIndex]
                    val langChipLabel = if (activeLang == DictationLanguage.Auto) {
                        stringResource(R.string.lang_chip_auto)
                    } else {
                        activeLang.chipLabel
                    }
                    FilterChip(
                        selected = activeLang != DictationLanguage.Auto,
                        onClick = { if (cycle.size > 1) onSelectLanguage(nextLang) },
                        label = { Text(langChipLabel, style = MaterialTheme.typography.labelSmall) },
                    )
                    val elapsed = (state as? DictationState.Listening)?.elapsed
                    if (elapsed != null) {
                        Text(
                            formatElapsedText(elapsed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepeatableBackspaceButton(
    onBackspace: () -> Unit,
    hapticsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val currentOnBackspace by rememberUpdatedState(onBackspace)
    val currentHaptics by rememberUpdatedState(hapticsEnabled)
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val description = stringResource(R.string.voice_keyboard_backspace)
    var pressed by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (pressed) BACKSPACE_PRESSED_SCALE else 1f,
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.standard),
        label = "backspace_scale",
    )
    val containerColor by animateColorAsState(
        targetValue = if (pressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.standard),
        label = "backspace_color",
    )
    val contentColor by animateColorAsState(
        targetValue = if (pressed) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.standard),
        label = "backspace_content_color",
    )

    Surface(
        shape = HarfShape.full,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .size(HarfSize.touchTarget)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentOnBackspace()
                    if (currentHaptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    val repeatJob = scope.launch {
                        delay(BACKSPACE_INITIAL_DELAY_MS)
                        var deleted = 0
                        while (true) {
                            currentOnBackspace()
                            if (currentHaptics && deleted % 3 == 0) {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            }
                            deleted++
                            val interval = if (deleted >= BACKSPACE_ACCEL_COUNT) {
                                BACKSPACE_FAST_INTERVAL_MS
                            } else {
                                BACKSPACE_REPEAT_INTERVAL_MS
                            }
                            delay(interval)
                        }
                    }
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        repeatJob.cancel()
                        pressed = false
                    }
                }
            }
            .semantics {
                contentDescription = description
                role = Role.Button
                onClick(label = description) {
                    currentOnBackspace()
                    true
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_backspace),
                contentDescription = null,
            )
        }
    }
}

private const val BACKSPACE_INITIAL_DELAY_MS = 360L
private const val BACKSPACE_REPEAT_INTERVAL_MS = 65L
private const val BACKSPACE_FAST_INTERVAL_MS = 32L
private const val BACKSPACE_ACCEL_COUNT = 10
private const val BACKSPACE_PRESSED_SCALE = 0.92f

@Preview(name = "Voice keyboard, listening, Persian", locale = "fa")
@Composable
private fun VoiceKeyboardListeningPersianPreview() {
    HarfTheme(darkTheme = false) {
        VoiceKeyboardPanel(
            state = DictationState.Listening("پنیر و گوجه و یه کم میوه", elapsed = 4.seconds, level = 0.75f, detectedLanguage = "fa"),
            defaultMode = DictationMode.Local,
            language = DictationLanguage.Auto,
            sensitiveField = false,
            onToggleDictation = {},
            onCancel = {},
            onSwitchKeyboard = {},
            onBackspace = {},
            onOpenHarf = {},
        )
    }
}

@Preview(name = "Voice keyboard, ready, dark")
@Composable
private fun VoiceKeyboardReadyDarkPreview() {
    HarfTheme(darkTheme = true) {
        VoiceKeyboardPanel(
            state = DictationState.Ready,
            defaultMode = DictationMode.Local,
            language = DictationLanguage.Auto,
            sensitiveField = false,
            onToggleDictation = {},
            onCancel = {},
            onSwitchKeyboard = {},
            onBackspace = {},
            onOpenHarf = {},
        )
    }
}
