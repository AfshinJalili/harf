package com.afshinjalili.harf.ui.dictation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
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
import com.afshinjalili.harf.engine.StandInEngine
import com.afshinjalili.harf.model.ModelTransferState
import com.afshinjalili.harf.ui.model.formatMegabytes
import com.afshinjalili.harf.ui.model.modelTitleRes
import com.afshinjalili.harf.ui.theme.HarfElevation
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Destination when a Card failure or drag action opens Harf. */
enum class CardActionDestination {
    Permissions,
    SpeechModel,
    ApiKey,
    Settings,
}

/**
 * Harf's overlay Card: compact floating sheet with a single-line header (dynamic language switcher
 * + mode/timer), a max-3-line auto-scrolling transcript box, and a fluid morphing action bar where
 * the speech indicator and Cancel button fold smoothly into a spinning Finishing pill on Insert.
 */
@Composable
fun Card(
    state: DictationState,
    onInsert: () -> Unit,
    onCancel: () -> Unit,
    onOpenHarf: (CardActionDestination) -> Unit,
    modifier: Modifier = Modifier,
    selectedLanguage: DictationLanguage = DictationLanguage.Auto,
    spokenLanguages: List<DictationLanguage> = DictationLanguage.DEFAULT_SPOKEN,
    onSelectLanguage: (DictationLanguage) -> Unit = {},
    canInsert: Boolean = true,
    onCopy: (() -> Unit)? = null,
    onUndo: () -> Unit = {},
    modelTransfer: ModelTransferState = ModelTransferState.Idle,
    hasInstalledModel: Boolean = false,
    installedModelId: String? = null,
    onRetrySpeak: (() -> Unit)? = null,
) {
    if (state is DictationState.Idle || state is DictationState.Ready) return
    Surface(
        shape = CardCornerShape,
        color = HarfTheme.colors.card,
        contentColor = HarfTheme.colors.onCard,
        shadowElevation = HarfElevation.level3,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.widthIn(max = HarfSize.cardMaxWidth).fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 32.dp, height = 3.5.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                            CircleShape,
                        ),
                )
            }
            when (state) {
                is DictationState.Listening, is DictationState.Finishing -> ActiveDictation(
                    state = state,
                    selectedLanguage = selectedLanguage,
                    spokenLanguages = spokenLanguages,
                    onSelectLanguage = onSelectLanguage,
                    canInsert = canInsert,
                    onInsert = onInsert,
                    onCopy = onCopy,
                    onCancel = onCancel,
                )
                is DictationState.Inserted -> InsertedToast(canUndo = state.canUndo, onUndo = onUndo, onDismiss = onCancel)
                is DictationState.Failed -> if (state.reason == Failure.ModelMissing) {
                    ModelNotReadyCard(
                        modelTransfer = modelTransfer,
                        hasInstalledModel = hasInstalledModel,
                        installedModelId = installedModelId,
                        onClose = onCancel,
                        onOpenModels = { onOpenHarf(CardActionDestination.SpeechModel) },
                        onRetrySpeak = onRetrySpeak,
                    )
                } else {
                    Failed(state.reason, onCancel, onOpenHarf)
                }
                DictationState.Idle, DictationState.Ready -> Unit
            }
        }
    }
}

@Composable
private fun ActiveDictation(
    state: DictationState,
    selectedLanguage: DictationLanguage,
    spokenLanguages: List<DictationLanguage>,
    onSelectLanguage: (DictationLanguage) -> Unit,
    canInsert: Boolean,
    onInsert: () -> Unit,
    onCopy: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val listening = state as? DictationState.Listening
    val finishing = state as? DictationState.Finishing
    val isFinishing = finishing != null

    // Preserve last listening metadata across the Listening -> Finishing morph so header & height never jump.
    var lastMode by remember { mutableStateOf(DictationMode.Local) }
    var lastFellBack by remember { mutableStateOf(false) }
    var lastElapsed by remember { mutableStateOf(Duration.ZERO) }
    var lastLevel by remember { mutableStateOf(0.4f) }
    if (listening != null) {
        lastMode = listening.activeMode
        lastFellBack = listening.fellBackToLocal
        lastElapsed = listening.elapsed
        lastLevel = listening.level
    }

    val isOnline = lastMode == DictationMode.Online && !lastFellBack
    val modeLabel = if (isOnline) {
        stringResource(R.string.mode_online)
    } else {
        stringResource(R.string.mode_local)
    }

    val context = LocalContext.current
    val reduceMotion = remember(context) { context.isReduceMotionEnabled() }
    val pulseAlpha = if (reduceMotion || isFinishing) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "live_dot")
        val animated by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "live_dot_alpha",
        )
        animated
    }

    val headerChipsAlpha by animateFloatAsState(
        targetValue = if (isFinishing) 0.42f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "header_chips_alpha",
    )

    // Top bar: dynamic user-selected language toggle on the left, mode & timer pinned to the right.
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        LanguageSegmentedControl(
            selected = selectedLanguage,
            spokenLanguages = spokenLanguages,
            enabled = !isFinishing,
            onSelect = onSelectLanguage,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = 8.dp)
                .graphicsLayer { alpha = headerChipsAlpha },
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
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
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = modeLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
                maxLines = 1,
            )
        }
    }

    // Transcript box: capped at ~3 lines with smooth auto-scroll to the newest words.
    val displayText = listening?.partialText ?: finishing?.partialText.orEmpty()
    val unstableTail = listening?.unstableTail.orEmpty()
    val scrollState = rememberScrollState()
    LaunchedEffect(scrollState.maxValue) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TRANSCRIPT_MIN_HEIGHT, max = TRANSCRIPT_MAX_HEIGHT)
            .topScrollFade(scrollState)
            .verticalScroll(scrollState),
    ) {
        if (displayText.isEmpty()) {
            Text(
                stringResource(R.string.card_speak),
                style = MaterialTheme.typography.bodyLarge,
                color = HarfTheme.colors.partialText,
            )
        } else {
            val annotated = buildAnnotatedString {
                if (unstableTail.isNotEmpty() && displayText.endsWith(unstableTail)) {
                    append(displayText.removeSuffix(unstableTail))
                    withStyle(SpanStyle(color = HarfTheme.colors.partialText)) {
                        append(unstableTail)
                    }
                } else {
                    append(displayText)
                }
            }
            Text(
                annotated,
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }

    // Bottom bar: pure GPU-composited morph into the spinning Finishing pill (zero layout jank).
    val copyAction = onCopy
    val primaryIsCopy = !canInsert && copyAction != null
    MorphingDictationActionBar(
        isFinishing = isFinishing,
        finishingPhase = finishing?.phase,
        level = lastLevel,
        primaryLabel = stringResource(if (primaryIsCopy) R.string.action_copy else R.string.card_insert),
        primaryIconRes = if (primaryIsCopy) R.drawable.ic_copy else R.drawable.ic_check,
        onPrimary = if (primaryIsCopy) copyAction else onInsert,
        onSecondaryCopy = if (canInsert) copyAction else null,
        onCancel = onCancel,
        reduceMotion = reduceMotion,
    )
}

/**
 * GPU-lightweight morphing bottom bar shared by the floating overlay Card and Home "Try it here".
 * Uses pure `graphicsLayer` transforms (no competing `shrinkHorizontally` layout passes) so
 * tapping Insert/Copy smoothly folds LevelBars, Cancel, and Copy into the spinning status pill
 * at locked 120fps.
 */
@Composable
internal fun MorphingDictationActionBar(
    isFinishing: Boolean,
    finishingPhase: FinishingPhase?,
    level: Float,
    primaryLabel: String,
    onPrimary: () -> Unit,
    onCancel: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    primaryIconRes: Int = R.drawable.ic_check,
    onSecondaryCopy: (() -> Unit)? = null,
) {
    val originalDirection = LocalLayoutDirection.current
    val cancelDescription = stringResource(R.string.card_cancel)
    val copyDescription = stringResource(R.string.action_copy)
    val density = LocalDensity.current
    val slideShiftPx = with(density) { 28.dp.toPx() }
    val copyShiftPx = with(density) { 18.dp.toPx() }

    val progress by animateFloatAsState(
        targetValue = if (isFinishing) 1f else 0f,
        animationSpec = if (reduceMotion) tween(0) else tween(durationMillis = 210, easing = FastOutSlowInEasing),
        label = "morph_progress",
    )

    val pillLabel = if (isFinishing) {
        when (finishingPhase ?: FinishingPhase.Inserting) {
            FinishingPhase.Inserting -> stringResource(R.string.card_inserting)
            FinishingPhase.SecondPass -> stringResource(R.string.card_second_pass)
            FinishingPhase.Cleanup -> stringResource(R.string.card_cleanup)
        }
    } else {
        primaryLabel
    }

    val pillContainerColor by animateColorAsState(
        targetValue = if (isFinishing) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        label = "pill_container",
    )
    val pillContentColor by animateColorAsState(
        targetValue = if (isFinishing) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onPrimary
        },
        animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        label = "pill_content",
    )
    val pillBorderColor by animateColorAsState(
        targetValue = if (isFinishing) {
            HarfTheme.colors.listening.copy(alpha = 0.50f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 210),
        label = "pill_border",
    )

    val controlsAlpha = (1f - progress * 1.35f).coerceIn(0f, 1f)
    val controlsScale = 1f - 0.16f * progress

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(ACTION_BUTTON_HEIGHT),
        ) {
            // Left: live speech indicator slides gently right & fades out on finish (GPU-only).
            LevelBars(
                color = HarfTheme.colors.listening,
                level = level,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 2.dp)
                    .size(width = 36.dp, height = 18.dp)
                    .graphicsLayer {
                        alpha = controlsAlpha
                        translationX = slideShiftPx * progress
                        scaleX = controlsScale
                        scaleY = controlsScale
                    },
            )

            // Right: Cancel (+ optional Copy) + morphing primary Insert/Copy pill.
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (controlsAlpha > 0.01f) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(ACTION_BUTTON_HEIGHT)
                            .graphicsLayer {
                                alpha = controlsAlpha
                                translationX = slideShiftPx * progress
                                scaleX = controlsScale
                                scaleY = controlsScale
                            }
                            .clip(CircleShape)
                            .then(
                                if (!isFinishing) {
                                    Modifier.clickable(role = Role.Button, onClick = onCancel)
                                } else {
                                    Modifier
                                },
                            )
                            .semantics {
                                contentDescription = cancelDescription
                                role = Role.Button
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (onSecondaryCopy != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(ACTION_BUTTON_HEIGHT)
                                .graphicsLayer {
                                    alpha = controlsAlpha
                                    translationX = copyShiftPx * progress
                                    scaleX = controlsScale
                                    scaleY = controlsScale
                                }
                                .clip(CircleShape)
                                .then(
                                    if (!isFinishing) {
                                        Modifier.clickable(role = Role.Button, onClick = onSecondaryCopy)
                                    } else {
                                        Modifier
                                    },
                                )
                                .semantics {
                                    contentDescription = copyDescription
                                    role = Role.Button
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(R.drawable.ic_copy),
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = pillContainerColor,
                    contentColor = pillContentColor,
                    border = if (isFinishing) BorderStroke(1.dp, pillBorderColor) else null,
                    modifier = Modifier
                        .height(ACTION_BUTTON_HEIGHT)
                        .clip(CircleShape)
                        .then(
                            if (!isFinishing) {
                                Modifier.clickable(role = Role.Button, onClick = onPrimary)
                            } else {
                                Modifier
                            },
                        )
                        .animateContentSize(
                            animationSpec = if (reduceMotion) {
                                tween(0)
                            } else {
                                tween(durationMillis = 220, easing = FastOutSlowInEasing)
                            },
                        ),
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides originalDirection) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            AnimatedContent(
                                targetState = isFinishing,
                                transitionSpec = {
                                    fadeIn(tween(150)).togetherWith(fadeOut(tween(100)))
                                },
                                label = "pill_icon_morph",
                            ) { finishingNow ->
                                if (finishingNow) {
                                    CircularProgressIndicator(
                                        color = pillContentColor,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp),
                                    )
                                } else {
                                    Icon(
                                        painterResource(primaryIconRes),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            AnimatedContent(
                                targetState = pillLabel,
                                transitionSpec = {
                                    fadeIn(tween(160)).togetherWith(fadeOut(tween(100)))
                                },
                                label = "pill_label_morph",
                            ) { label ->
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageSegmentedControl(
    selected: DictationLanguage,
    spokenLanguages: List<DictationLanguage>,
    enabled: Boolean,
    onSelect: (DictationLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val languages = DictationLanguage.normalizeSpoken(spokenLanguages)
    val showAuto = languages.size > 1
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showAuto) {
                LanguageSegment(
                    label = stringResource(R.string.lang_chip_auto),
                    isSelected = selected == DictationLanguage.Auto,
                    enabled = enabled,
                    onClick = { onSelect(DictationLanguage.Auto) },
                )
            }
            languages.forEach { lang ->
                val isSelected = selected == lang || (!showAuto && selected == DictationLanguage.Auto)
                LanguageSegment(
                    label = lang.chipLabel,
                    isSelected = isSelected,
                    enabled = enabled && showAuto,
                    onClick = {
                        onSelect(if (selected == lang && showAuto) DictationLanguage.Auto else lang)
                    },
                )
            }
        }
    }
}

@Composable
private fun LanguageSegment(
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val textColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics {
                role = Role.Tab
                this.selected = isSelected
            }
            .padding(horizontal = 9.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun InsertedToast(canUndo: Boolean, onUndo: () -> Unit, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_check),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(HarfSize.iconSm),
        )
        Text(
            stringResource(R.string.card_inserted),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (canUndo) {
            TextButton(onClick = onUndo) {
                Icon(painterResource(R.drawable.ic_undo), contentDescription = null, Modifier.size(HarfSize.iconSm))
                Text(stringResource(R.string.card_undo), Modifier.padding(start = HarfSpacing.xs))
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(ACTION_BUTTON_HEIGHT)) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.card_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModelNotReadyCard(
    modelTransfer: ModelTransferState,
    hasInstalledModel: Boolean,
    installedModelId: String?,
    onClose: () -> Unit,
    onOpenModels: () -> Unit,
    onRetrySpeak: (() -> Unit)?,
) {
    when {
        hasInstalledModel -> {
            val title = stringResource(modelTitleRes(installedModelId ?: "en-fa"))
            Row(
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(HarfSize.icon),
                )
                Text(
                    text = stringResource(R.string.card_model_ready_now, title),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Actions(onClose, closeLabel = R.string.card_close) {
                if (onRetrySpeak != null) {
                    FilledTonalButton(onClick = onRetrySpeak) {
                        Text(stringResource(R.string.card_model_retry_speak))
                    }
                } else {
                    TextButton(onClick = onOpenModels) {
                        Text(stringResource(R.string.card_model_view_models))
                    }
                }
            }
        }

        modelTransfer is ModelTransferState.Downloading -> {
            val fraction = modelTransfer.fraction
            val pct = modelTransfer.percent
            val modelName = stringResource(modelTitleRes(modelTransfer.modelId))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    Text(
                        text = stringResource(R.string.card_model_downloading_title, modelName),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                )
                Text(
                    text = stringResource(
                        R.string.card_model_downloading_detail,
                        formatMegabytes(modelTransfer.downloadedBytes),
                        formatMegabytes(modelTransfer.totalBytes),
                        pct,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Actions(onClose, closeLabel = R.string.card_close) {
                TextButton(onClick = onOpenModels) {
                    Text(stringResource(R.string.card_model_view_models))
                }
            }
        }

        modelTransfer is ModelTransferState.Verifying -> {
            val modelName = stringResource(modelTitleRes(modelTransfer.modelId))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    Text(
                        text = stringResource(R.string.card_model_verifying_title, modelName),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                }
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                )
                Text(
                    text = stringResource(R.string.card_model_verifying_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Actions(onClose, closeLabel = R.string.card_close) {
                TextButton(onClick = onOpenModels) {
                    Text(stringResource(R.string.card_model_view_models))
                }
            }
        }

        modelTransfer is ModelTransferState.WaitingForWifi -> {
            val modelName = stringResource(modelTitleRes(modelTransfer.modelId))
            Row(
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(HarfSize.icon),
                )
                Text(
                    text = stringResource(R.string.card_model_waiting_wifi, modelName),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            Actions(onClose, closeLabel = R.string.card_close) {
                FilledTonalButton(onClick = onOpenModels) {
                    Text(stringResource(R.string.card_model_view_models))
                }
            }
        }

        else -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(HarfSize.icon),
                )
                Text(
                    text = stringResource(R.string.card_model_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Actions(onClose, closeLabel = R.string.card_close) {
                FilledTonalButton(onClick = onOpenModels) {
                    Text(stringResource(R.string.card_model_missing_action))
                }
            }
        }
    }
}

@Composable
private fun Failed(
    reason: Failure,
    onClose: () -> Unit,
    onOpenHarf: (CardActionDestination) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(R.drawable.ic_error),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(HarfSize.icon),
        )
        Text(
            stringResource(reason.messageRes()),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Assertive },
        )
    }
    Actions(onClose, closeLabel = R.string.card_close) {
        val destination = reason.actionDestination()
        val actionLabel = reason.actionLabelRes()
        if (destination != null && actionLabel != null) {
            TextButton(onClick = { onOpenHarf(destination) }) {
                Text(stringResource(actionLabel))
            }
        }
    }
}

@Composable
private fun Actions(onClose: () -> Unit, closeLabel: Int, primary: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.size(ACTION_BUTTON_HEIGHT)) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(closeLabel),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        primary()
    }
}

private val CardCornerShape = RoundedCornerShape(22.dp)
private val TRANSCRIPT_MIN_HEIGHT = 26.dp
private val TRANSCRIPT_MAX_HEIGHT = 78.dp
private val ACTION_BUTTON_HEIGHT = 36.dp

private val previewListening = DictationState.Listening(
    partialText = StandInEngine.SENTENCE.split(" ").take(7).joinToString(" "),
    unstableTail = "حرف است",
    elapsed = 6.seconds,
    level = 0.7f,
    activeMode = DictationMode.Online,
    detectedLanguage = "fa",
)

@Composable
private fun CardPreview(state: DictationState, darkTheme: Boolean) {
    HarfTheme(darkTheme = darkTheme) {
        Box(Modifier.padding(HarfSpacing.md)) {
            Card(state, onInsert = {}, onCancel = {}, onOpenHarf = {})
        }
    }
}

@Preview(name = "Listening")
@Composable
private fun CardListening() = CardPreview(previewListening, darkTheme = false)

@Preview(name = "Listening, dark")
@Composable
private fun CardListeningDark() = CardPreview(previewListening, darkTheme = true)

@Preview(name = "Listening, Persian", locale = "fa")
@Composable
private fun CardListeningPersian() = CardPreview(previewListening, darkTheme = false)

@Preview(name = "Listening, nothing heard yet")
@Composable
private fun CardListeningEmpty() = CardPreview(DictationState.Listening("", Duration.ZERO), darkTheme = false)

@Preview(name = "Finishing, cleanup")
@Composable
private fun CardFinishing() = CardPreview(
    DictationState.Finishing(FinishingPhase.Cleanup, previewListening.partialText),
    darkTheme = false,
)

@Preview(name = "Inserted, undo")
@Composable
private fun CardInsertedUndo() = CardPreview(DictationState.Inserted(canUndo = true), darkTheme = false)

@Preview(name = "Inserted, undo, Persian", locale = "fa")
@Composable
private fun CardInsertedUndoPersian() = CardPreview(DictationState.Inserted(canUndo = true), darkTheme = false)

@Preview(name = "Microphone missing")
@Composable
private fun CardMicrophoneMissing() = CardPreview(DictationState.Failed(Failure.MicrophoneMissing), darkTheme = false)

@Preview(name = "Microphone missing, dark")
@Composable
private fun CardMicrophoneMissingDark() = CardPreview(DictationState.Failed(Failure.MicrophoneMissing), darkTheme = true)

@Preview(name = "Model missing, Persian", locale = "fa")
@Composable
private fun CardModelMissingPersian() =
    CardPreview(DictationState.Failed(Failure.ModelMissing), darkTheme = false)

@Preview(name = "Not inserted, dark, Persian", locale = "fa")
@Composable
private fun CardNotInsertedDarkPersian() = CardPreview(DictationState.Failed(Failure.NotInserted), darkTheme = true)
