package com.afshinjalili.harf.ui.dictation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.dictation.Failure
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.engine.StandInEngine
import com.afshinjalili.harf.ui.theme.HarfElevation
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Destination when a Card failure action opens Harf. */
enum class CardActionDestination {
    Permissions,
    SpeechModel,
    ApiKey,
}

/**
 * Harf's overlay Card: shows live Partial text, language chips, Finishing state, Undo toast, or
 * actionable errors. Purely renders [state] and emits user events.
 */
@Composable
fun Card(
    state: DictationState,
    onInsert: () -> Unit,
    onCancel: () -> Unit,
    onOpenHarf: (CardActionDestination) -> Unit,
    modifier: Modifier = Modifier,
    selectedLanguage: DictationLanguage = DictationLanguage.Auto,
    onSelectLanguage: (DictationLanguage) -> Unit = {},
    onUndo: () -> Unit = {},
) {
    Surface(
        shape = HarfShape.xl,
        color = HarfTheme.colors.card,
        contentColor = HarfTheme.colors.onCard,
        shadowElevation = HarfElevation.level3,
        modifier = modifier.widthIn(max = HarfSize.cardMaxWidth).fillMaxWidth(),
    ) {
        Column(Modifier.padding(HarfSpacing.lg), verticalArrangement = Arrangement.spacedBy(HarfSpacing.md)) {
            when (state) {
                is DictationState.Listening -> Listening(
                    state = state,
                    selectedLanguage = selectedLanguage,
                    onSelectLanguage = onSelectLanguage,
                    onInsert = onInsert,
                    onCancel = onCancel,
                )
                is DictationState.Finishing -> Finishing(state)
                is DictationState.Inserted -> InsertedToast(canUndo = state.canUndo, onUndo = onUndo, onDismiss = onCancel)
                is DictationState.Failed -> Failed(state.reason, onCancel, onOpenHarf)
                DictationState.Idle, DictationState.Ready -> Unit
            }
        }
    }
}

@Composable
private fun Listening(
    state: DictationState.Listening,
    selectedLanguage: DictationLanguage,
    onSelectLanguage: (DictationLanguage) -> Unit,
    onInsert: () -> Unit,
    onCancel: () -> Unit,
) {
    val modeLabel = when {
        state.fellBackToLocal -> stringResource(R.string.mode_local_fallback)
        state.activeMode == DictationMode.Online -> stringResource(R.string.mode_online)
        else -> stringResource(R.string.mode_local)
    }
    val modeIcon = if (state.activeMode == DictationMode.Online && !state.fellBackToLocal) {
        R.drawable.ic_online
    } else {
        R.drawable.ic_lock
    }
    val modeTint = if (state.activeMode == DictationMode.Online && !state.fellBackToLocal) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Head(label = modeLabel, labelColor = modeTint, elapsed = state.elapsed) {
        Box(Modifier.size(HarfSpacing.sm).background(HarfTheme.colors.listening, HarfShape.full))
        Icon(
            painterResource(modeIcon),
            contentDescription = null,
            tint = modeTint,
            modifier = Modifier.size(HarfSize.iconSm),
        )
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = selectedLanguage == DictationLanguage.Auto,
            onClick = { onSelectLanguage(DictationLanguage.Auto) },
            label = { Text(stringResource(R.string.lang_chip_auto), style = MaterialTheme.typography.labelMedium) },
        )
        FilterChip(
            selected = selectedLanguage == DictationLanguage.Persian ||
                (selectedLanguage == DictationLanguage.Auto && state.detectedLanguage?.startsWith("fa", true) == true),
            onClick = {
                onSelectLanguage(
                    if (selectedLanguage == DictationLanguage.Persian) DictationLanguage.Auto else DictationLanguage.Persian,
                )
            },
            label = { Text(stringResource(R.string.lang_chip_persian), style = MaterialTheme.typography.labelMedium) },
        )
        FilterChip(
            selected = selectedLanguage == DictationLanguage.English ||
                (selectedLanguage == DictationLanguage.Auto && state.detectedLanguage?.startsWith("en", true) == true),
            onClick = {
                onSelectLanguage(
                    if (selectedLanguage == DictationLanguage.English) DictationLanguage.Auto else DictationLanguage.English,
                )
            },
            label = { Text(stringResource(R.string.lang_chip_english), style = MaterialTheme.typography.labelMedium) },
        )
    }

    if (state.partialText.isEmpty()) {
        Text(
            stringResource(R.string.card_speak),
            style = MaterialTheme.typography.bodyLarge,
            color = HarfTheme.colors.partialText,
        )
    } else {
        val tail = state.unstableTail
        val annotated = buildAnnotatedString {
            if (tail.isNotEmpty() && state.partialText.endsWith(tail)) {
                val stable = state.partialText.removeSuffix(tail)
                append(stable)
                withStyle(SpanStyle(color = HarfTheme.colors.partialText)) {
                    append(tail)
                }
            } else {
                append(state.partialText)
            }
        }
        Text(
            annotated,
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCancel, modifier = Modifier.size(HarfSize.touchTarget)) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.card_cancel),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            LevelBars(
                color = HarfTheme.colors.listening,
                level = state.level,
                modifier = Modifier.size(width = HarfSize.bubble, height = HarfSize.icon),
            )
        }
        Button(onClick = onInsert) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(HarfSize.iconSm))
            Text(stringResource(R.string.card_insert), Modifier.padding(start = HarfSpacing.sm))
        }
    }
}

@Composable
private fun Finishing(state: DictationState.Finishing) {
    val labelRes = when (state.phase) {
        FinishingPhase.Inserting -> R.string.card_inserting
        FinishingPhase.SecondPass -> R.string.card_second_pass
        FinishingPhase.Cleanup -> R.string.card_cleanup
    }
    Head(stringResource(labelRes), labelColor = MaterialTheme.colorScheme.onSurfaceVariant, elapsed = null) {
        CircularProgressIndicator(Modifier.size(HarfSize.iconSm), strokeWidth = HarfSpacing.xxs)
    }
    if (state.partialText.isNotBlank()) {
        Text(
            state.partialText,
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth().height(HarfSpacing.xs),
        color = HarfTheme.colors.listening,
    )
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
        IconButton(onClick = onDismiss, modifier = Modifier.size(HarfSize.touchTarget)) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.card_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
            style = MaterialTheme.typography.bodyLarge,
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
private fun Head(
    label: String,
    labelColor: Color,
    elapsed: Duration?,
    indicator: @Composable () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
        indicator()
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = labelColor,
            modifier = Modifier.weight(1f),
        )
        if (elapsed != null) {
            Text(
                formatElapsedText(elapsed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
        IconButton(onClick = onClose, modifier = Modifier.size(HarfSize.touchTarget)) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(closeLabel),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        primary()
    }
}

private val previewListening = DictationState.Listening(
    partialText = StandInEngine.SENTENCE.split(" ").take(7).joinToString(" "),
    unstableTail = "حرف است",
    elapsed = 6.seconds,
    level = 0.7f,
    activeMode = DictationMode.Local,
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
