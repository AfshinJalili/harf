package com.afshinjalili.harf.ui.setup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.ui.dictation.Bubble
import com.afshinjalili.harf.ui.dictation.BubbleFace
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** Compact step header shared across onboarding screens (Mode -> Permissions -> Engine). */
@Composable
fun OnboardingStepHeader(
    step: Int,
    totalSteps: Int,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(HarfSize.touchTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
            }
            Text(
                text = stringResource(R.string.onboarding_step_progress, step, totalSteps),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { (step.toFloat() / totalSteps.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(HarfSpacing.xs),
        )
    }
}

/** Onboarding step 1: Harf welcome screen. */
@Composable
fun WelcomeScreen(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .fillMaxSize()
                .padding(HarfSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Bubble(face = BubbleFace.Ready, onTap = onStart)
            Spacer(Modifier.size(HarfSpacing.lg))
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.size(HarfSpacing.sm))
            Text(
                stringResource(R.string.welcome_headline),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(HarfSpacing.md))
            Text(
                stringResource(R.string.welcome_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.welcome_start))
            }
        }
    }
}

/** Onboarding step 2: Choose default Engine mode (Local default vs Online opt-in). */
@Composable
fun ModeChoiceScreen(
    selectedMode: DictationMode,
    onSelectMode: (DictationMode) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    autoInsertOnPause: Boolean = false,
    onToggleAutoInsertOnPause: (Boolean) -> Unit = {},
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
        ) {
            OnboardingStepHeader(step = 1, totalSteps = 3, onBack = onBack)
            Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.xs)) {
                Text(
                    stringResource(R.string.mode_step_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.mode_step_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ModeCard(
                selected = selectedMode == DictationMode.Local,
                iconRes = R.drawable.ic_lock,
                title = stringResource(R.string.mode_local),
                description = stringResource(R.string.mode_local_desc),
                badges = listOf(
                    stringResource(R.string.mode_local_badge_private),
                    stringResource(R.string.mode_local_badge_free),
                ),
                onClick = { onSelectMode(DictationMode.Local) },
            )
            ModeCard(
                selected = selectedMode == DictationMode.Online,
                iconRes = R.drawable.ic_online,
                title = stringResource(R.string.mode_online_gemini),
                description = stringResource(R.string.mode_online_desc),
                badges = listOf(
                    stringResource(R.string.mode_online_badge_accurate),
                    stringResource(R.string.mode_online_badge_cleanup),
                ),
                onClick = { onSelectMode(DictationMode.Online) },
            )

            Text(
                stringResource(R.string.mode_both_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleAutoInsertOnPause(!autoInsertOnPause) }
                        .padding(HarfSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                    ) {
                        Text(
                            stringResource(R.string.settings_auto_insert_on_pause),
                            style = MaterialTheme.typography.titleMedium,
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

            Button(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.action_continue))
            }
        }
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    iconRes: Int,
    title: String,
    description: String,
    badges: List<String>,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = HarfShape.md,
        border = if (selected) BorderStroke(HarfSpacing.xxs, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(HarfSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
                ) {
                    Icon(painterResource(iconRes), contentDescription = null, Modifier.size(HarfSize.iconSm))
                    Text(title, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
                    badges.forEach { badge ->
                        AssistChip(onClick = onClick, label = { Text(badge, style = MaterialTheme.typography.labelMedium) })
                    }
                }
            }
        }
    }
}

@Preview(name = "Welcome, Persian", locale = "fa")
@Composable
private fun WelcomePersianPreview() {
    HarfTheme(darkTheme = false) { WelcomeScreen(onStart = {}) }
}

@Preview(name = "Welcome, dark")
@Composable
private fun WelcomeDarkPreview() {
    HarfTheme(darkTheme = true) { WelcomeScreen(onStart = {}) }
}

@Preview(name = "Mode choice, dark")
@Composable
private fun ModeChoiceDarkPreview() {
    HarfTheme(darkTheme = true) {
        ModeChoiceScreen(
            selectedMode = DictationMode.Local,
            onSelectMode = {},
            onBack = {},
            onContinue = {},
        )
    }
}
