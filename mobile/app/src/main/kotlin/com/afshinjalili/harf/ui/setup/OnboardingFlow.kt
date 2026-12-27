package com.afshinjalili.harf.ui.setup

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.ui.dictation.Bubble
import com.afshinjalili.harf.ui.dictation.BubbleFace
import com.afshinjalili.harf.ui.theme.HarfDuration
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** Standard thumb-friendly minimum height for pinned onboarding CTAs. */
internal val ONBOARDING_CTA_HEIGHT = 52.dp

/**
 * Shared 3-zone mobile onboarding scaffold:
 * 1. Pinned top bar with back navigation, animated segmented progress, and optional Skip escape.
 * 2. Scrollable content area so users read and interact without losing navigation chrome.
 * 3. Pinned bottom action bar with [imePadding] so primary CTAs stay always reachable in the
 *    thumb zone without scrolling.
 */
@Composable
fun OnboardingScaffold(
    step: Int,
    totalSteps: Int,
    onBack: (() -> Unit)?,
    onSkip: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            OnboardingStepHeader(
                step = step,
                totalSteps = totalSteps,
                onBack = onBack,
                onSkip = onSkip,
                modifier = Modifier.padding(
                    start = HarfSpacing.lg,
                    end = HarfSpacing.lg,
                    top = HarfSpacing.sm,
                    bottom = HarfSpacing.sm,
                ),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
                verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
                content = content,
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
                ) {
                    bottomBar()
                }
            }
        }
    }
}

/** Pinned segmented step header shared across onboarding screens. */
@Composable
fun OnboardingStepHeader(
    step: Int,
    totalSteps: Int,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onSkip: (() -> Unit)? = null,
) {
    val count = totalSteps.coerceAtLeast(1)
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
            } else {
                Spacer(Modifier.size(HarfSize.touchTarget))
            }

            Text(
                text = stringResource(R.string.onboarding_step_progress, step, count),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (onSkip != null) {
                TextButton(onClick = onSkip) {
                    Text(
                        text = stringResource(R.string.onboarding_skip),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(Modifier.size(HarfSize.touchTarget))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
        ) {
            for (index in 1..count) {
                val active = index <= step
                val segColor by animateColorAsState(
                    targetValue = if (active) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    animationSpec = tween(durationMillis = HarfDuration.short2),
                    label = "onboarding_segment_$index",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(HarfSpacing.xs)
                        .clip(HarfShape.full)
                        .background(segColor),
                )
            }
        }
    }
}

/** Onboarding welcome screen: clear value proposition with zero friction into setup or skip. */
@Composable
fun WelcomeScreen(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    onSkip: (() -> Unit)? = null,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .fillMaxSize()
                .padding(horizontal = HarfSpacing.xl, vertical = HarfSpacing.lg),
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

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
            ) {
                Text(
                    text = stringResource(R.string.welcome_quick_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ONBOARDING_CTA_HEIGHT),
                ) {
                    Text(stringResource(R.string.welcome_start))
                }
                if (onSkip != null) {
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_skip_setup),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
    onSkip: (() -> Unit)? = null,
) {
    OnboardingScaffold(
        step = 2,
        totalSteps = 4,
        onBack = onBack,
        onSkip = onSkip,
        modifier = modifier,
        bottomBar = {
            Button(
                onClick = onContinue,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ONBOARDING_CTA_HEIGHT),
            ) {
                Text(stringResource(R.string.action_continue))
            }
        },
    ) {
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
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(durationMillis = HarfDuration.short2),
        label = "mode_card_bg",
    )
    Surface(
        onClick = onClick,
        color = containerColor,
        shape = HarfShape.lg,
        border = BorderStroke(
            width = if (selected) HarfSpacing.xxs else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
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
                    Icon(
                        painterResource(iconRes),
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    Text(title, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs)) {
                    badges.forEach { badge ->
                        Surface(
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            contentColor = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shape = HarfShape.full,
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(
                                    horizontal = HarfSpacing.sm,
                                    vertical = HarfSpacing.xs,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Welcome, Persian", locale = "fa")
@Composable
private fun WelcomePersianPreview() {
    HarfTheme(darkTheme = false) { WelcomeScreen(onStart = {}, onSkip = {}) }
}

@Preview(name = "Welcome, dark")
@Composable
private fun WelcomeDarkPreview() {
    HarfTheme(darkTheme = true) { WelcomeScreen(onStart = {}, onSkip = {}) }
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
            onSkip = {},
        )
    }
}
