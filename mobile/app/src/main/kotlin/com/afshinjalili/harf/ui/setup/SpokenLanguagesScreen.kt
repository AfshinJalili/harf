package com.afshinjalili.harf.ui.setup

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.ui.theme.HarfDuration
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/**
 * Spoken languages picker shared by Onboarding (step 1 of 4) and Settings. Persian and English
 * sit at the top and are pre-selected by default; users can add or remove any supported language
 * and only their selected languages appear in the dictation switcher and modal.
 */
@Composable
fun SpokenLanguagesScreen(
    selectedLanguages: List<DictationLanguage>,
    onToggleLanguage: (DictationLanguage) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onboardingStep: Int? = null,
    onboardingTotalSteps: Int = 4,
    onContinue: (() -> Unit)? = null,
    onSkip: (() -> Unit)? = null,
) {
    val active = DictationLanguage.normalizeSpoken(selectedLanguages)
    val canRemove = active.size > 1
    val selectedScroll = rememberScrollState()
    LaunchedEffect(active.size) {
        selectedScroll.animateScrollTo(selectedScroll.maxValue)
    }

    val bodyContent: @Composable () -> Unit = {
        // Fixed-height single-line selected rail so adding languages never pushes the grid down.
        Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.languages_selected_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        text = active.size.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .horizontalScroll(selectedScroll),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                active.forEach { lang ->
                    SelectedLanguagePill(
                        language = lang,
                        removable = canRemove,
                        onRemove = { onToggleLanguage(lang) },
                    )
                }
            }
        }

        // Full language catalog (Persian & English pinned first).
        Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
            Text(
                text = stringResource(R.string.languages_all_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            val rows = DictationLanguage.ALL_SPOKEN.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { lang ->
                            LanguageOptionCard(
                                language = lang,
                                isSelected = lang in active,
                                onClick = { onToggleLanguage(lang) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) {
                            Box(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (onboardingStep != null && onContinue != null) {
        OnboardingScaffold(
            step = onboardingStep,
            totalSteps = onboardingTotalSteps,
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
                    text = stringResource(R.string.languages_step_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.languages_step_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            bodyContent()
        }
    } else {
        Surface(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .fillMaxSize()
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
                        text = stringResource(R.string.settings_languages),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                Text(
                    text = stringResource(R.string.languages_settings_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                bodyContent()
            }
        }
    }
}

@Composable
private fun SelectedLanguagePill(
    language: DictationLanguage,
    removable: Boolean,
    onRemove: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(1.dp, HarfTheme.colors.listening.copy(alpha = 0.45f)),
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .then(if (removable) Modifier.clickable(onClick = onRemove) else Modifier),
    ) {
        Row(
            modifier = Modifier.padding(
                start = 12.dp,
                end = if (removable) 8.dp else 12.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = language.nativeName,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
            if (removable) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_delete),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun LanguageOptionCard(
    language: DictationLanguage,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(durationMillis = HarfDuration.short2),
        label = "lang_card_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            HarfTheme.colors.listening.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        },
        animationSpec = tween(durationMillis = HarfDuration.short2),
        label = "lang_card_border",
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier.semantics {
            role = Role.Checkbox
            selected = isSelected
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = language.nativeName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (language.nativeName == language.englishName) language.chipLabel else language.englishName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .background(
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        shape = CircleShape,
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

@Preview(name = "Languages onboarding, dark")
@Composable
private fun SpokenLanguagesOnboardingPreview() {
    HarfTheme(darkTheme = true) {
        SpokenLanguagesScreen(
            selectedLanguages = listOf(DictationLanguage.Persian, DictationLanguage.English),
            onToggleLanguage = {},
            onBack = {},
            onboardingStep = 1,
            onContinue = {},
        )
    }
}

@Preview(name = "Languages settings, Persian", locale = "fa")
@Composable
private fun SpokenLanguagesSettingsPersianPreview() {
    HarfTheme(darkTheme = false) {
        SpokenLanguagesScreen(
            selectedLanguages = listOf(DictationLanguage.Persian, DictationLanguage.English, DictationLanguage.Turkish),
            onToggleLanguage = {},
            onBack = {},
        )
    }
}
