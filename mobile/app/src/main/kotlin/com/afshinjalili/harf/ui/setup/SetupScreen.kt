package com.afshinjalili.harf.ui.setup

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** What setup still needs: the microphone permission and Harf's accessibility service (or Voice keyboard). */
data class SetupState(
    val microphoneAllowed: Boolean,
    val serviceOn: Boolean,
    val voiceKeyboardEnabled: Boolean = false,
    val restrictedSettingsLikely: Boolean = false,
) {
    val ready: Boolean get() = microphoneAllowed && (serviceOn || voiceKeyboardEnabled)
}

/** Permissions screen: asks for microphone and accessibility service, or Harf Voice keyboard. */
@Composable
fun SetupScreen(
    state: SetupState,
    onAllowMicrophone: () -> Unit,
    onTurnOnService: () -> Unit,
    onOpenAppInfo: () -> Unit,
    modifier: Modifier = Modifier,
    onEnableVoiceKeyboard: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onContinue: (() -> Unit)? = null,
    onSkip: (() -> Unit)? = null,
    onboardingStep: Int? = null,
    onboardingTotalSteps: Int = 4,
) {
    var showA11yGuide by remember { mutableStateOf(false) }
    var restrictedGuideExpanded by remember { mutableStateOf(false) }
    var voiceKeyboardExpanded by remember { mutableStateOf(false) }
    val isOnboarding = onboardingStep != null

    val permissionsBody: @Composable ColumnScope.() -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.xs)) {
            Text(
                stringResource(R.string.setup_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SetupRow(
            title = R.string.setup_microphone_title,
            body = R.string.setup_microphone_body,
            action = R.string.setup_microphone_action,
            done = R.string.setup_microphone_done,
            isDone = state.microphoneAllowed,
            onAction = onAllowMicrophone,
        )

        Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
            Text(
                stringResource(R.string.setup_insertion_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SetupRow(
                title = R.string.setup_service_title,
                body = R.string.setup_service_body,
                action = R.string.setup_service_action,
                done = R.string.setup_service_done,
                isDone = state.serviceOn,
                onAction = { showA11yGuide = true },
            )
            if (!state.serviceOn) {
                RestrictedSettingsGuideCard(
                    highlighted = state.restrictedSettingsLikely,
                    expanded = if (isOnboarding) restrictedGuideExpanded else true,
                    collapsible = isOnboarding,
                    onToggleExpanded = { restrictedGuideExpanded = !restrictedGuideExpanded },
                    onOpenAppInfo = onOpenAppInfo,
                    onTurnOnService = onTurnOnService,
                )
            }
            if (onEnableVoiceKeyboard != null) {
                if (!isOnboarding || state.voiceKeyboardEnabled || voiceKeyboardExpanded) {
                    SetupRow(
                        title = R.string.setup_voice_keyboard_title,
                        body = R.string.setup_voice_keyboard_body,
                        action = R.string.setup_voice_keyboard_action,
                        done = R.string.setup_service_done,
                        isDone = state.voiceKeyboardEnabled,
                        onAction = onEnableVoiceKeyboard,
                    )
                } else {
                    TextButton(
                        onClick = { voiceKeyboardExpanded = true },
                        modifier = Modifier.align(Alignment.Start),
                    ) {
                        Text(
                            text = stringResource(R.string.setup_voice_keyboard_alt_toggle),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (state.ready) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(HarfSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    Text(
                        stringResource(R.string.setup_ready),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        Text(
            stringResource(R.string.setup_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (onboardingStep != null && onContinue != null) {
        OnboardingScaffold(
            step = onboardingStep,
            totalSteps = onboardingTotalSteps,
            onBack = onBack,
            onSkip = onSkip,
            modifier = modifier,
            bottomBar = {
                if (state.ready) {
                    Button(
                        onClick = onContinue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ONBOARDING_CTA_HEIGHT),
                    ) {
                        Text(stringResource(R.string.action_continue))
                    }
                } else {
                    OutlinedButton(
                        onClick = onContinue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ONBOARDING_CTA_HEIGHT),
                    ) {
                        Text(stringResource(R.string.setup_skip_for_now))
                    }
                }
            },
            content = permissionsBody,
        )
    } else {
        Surface(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(HarfSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(HarfSize.touchTarget)) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                }
                permissionsBody()
            }
        }
    }

    if (showA11yGuide) {
        AlertDialog(
            onDismissRequest = { showA11yGuide = false },
            title = { Text(stringResource(R.string.setup_a11y_guide_title), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
                    RestrictedStepRow(
                        number = stringResource(R.string.setup_restricted_step_num_1),
                        text = stringResource(R.string.setup_a11y_guide_step_1),
                    )
                    RestrictedStepRow(
                        number = stringResource(R.string.setup_restricted_step_num_2),
                        text = stringResource(R.string.setup_a11y_guide_step_2),
                    )
                    RestrictedStepRow(
                        number = stringResource(R.string.setup_restricted_step_num_3),
                        text = stringResource(R.string.setup_a11y_guide_step_3),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showA11yGuide = false
                        onTurnOnService()
                    },
                ) {
                    Text(stringResource(R.string.setup_a11y_guide_open))
                }
            },
            dismissButton = {
                TextButton(onClick = { showA11yGuide = false }) {
                    Text(stringResource(R.string.card_cancel))
                }
            },
        )
    }
}

@Composable
private fun RestrictedSettingsGuideCard(
    highlighted: Boolean,
    expanded: Boolean,
    collapsible: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onTurnOnService: () -> Unit,
) {
    val container = if (highlighted) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (highlighted) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        color = container,
        contentColor = content,
        shape = HarfShape.lg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (collapsible) Modifier.clickable(onClick = onToggleExpanded) else Modifier)
                    .padding(horizontal = HarfSpacing.lg, vertical = HarfSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                ) {
                    Text(
                        stringResource(
                            if (highlighted) R.string.setup_restricted_sideload_title else R.string.setup_restricted_title,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (collapsible && !expanded) {
                        Text(
                            stringResource(R.string.setup_restricted_expand_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = content.copy(alpha = 0.78f),
                        )
                    }
                }
                if (collapsible) {
                    Text(
                        text = stringResource(if (expanded) R.string.action_hide else R.string.action_show),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(
                        start = HarfSpacing.lg,
                        end = HarfSpacing.lg,
                        bottom = HarfSpacing.lg,
                    ),
                    verticalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                ) {
                    Text(
                        stringResource(R.string.setup_restricted_intro),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.sm)) {
                        RestrictedStepRow(
                            number = stringResource(R.string.setup_restricted_step_num_1),
                            text = stringResource(R.string.setup_restricted_step_1),
                        )
                        RestrictedStepRow(
                            number = stringResource(R.string.setup_restricted_step_num_2),
                            text = stringResource(R.string.setup_restricted_step_2),
                        )
                        RestrictedStepRow(
                            number = stringResource(R.string.setup_restricted_step_num_3),
                            text = stringResource(R.string.setup_restricted_step_3),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                    ) {
                        if (highlighted) {
                            Button(
                                onClick = onOpenAppInfo,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.setup_restricted_action))
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onOpenAppInfo,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.setup_restricted_action))
                            }
                        }
                        OutlinedButton(
                            onClick = onTurnOnService,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.setup_restricted_open_accessibility))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RestrictedStepRow(number: String, text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = HarfShape.full,
            modifier = Modifier.size(HarfSize.icon),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(number, style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SetupRow(
    @StringRes title: Int,
    @StringRes body: Int,
    @StringRes action: Int,
    @StringRes done: Int,
    isDone: Boolean,
    onAction: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = HarfShape.lg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(HarfSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isDone) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HarfSpacing.xs)) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    Text(stringResource(done), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            } else {
                FilledTonalButton(onClick = onAction) { Text(stringResource(action)) }
            }
        }
    }
}

@Composable
private fun SetupPreview(state: SetupState, darkTheme: Boolean) {
    HarfTheme(darkTheme = darkTheme) { SetupScreen(state, {}, {}, {}) }
}

@Preview(name = "Nothing allowed")
@Composable
private fun SetupNothingAllowed() = SetupPreview(SetupState(false, false), darkTheme = false)

@Preview(name = "Ready, dark")
@Composable
private fun SetupReadyDark() = SetupPreview(SetupState(true, true), darkTheme = true)

@Preview(name = "Onboarding sideload guide, Persian", locale = "fa")
@Composable
private fun SetupOnboardingRestrictedPersian() {
    HarfTheme(darkTheme = false) {
        SetupScreen(
            state = SetupState(microphoneAllowed = true, serviceOn = false, restrictedSettingsLikely = true),
            onAllowMicrophone = {},
            onTurnOnService = {},
            onOpenAppInfo = {},
            onEnableVoiceKeyboard = {},
            onBack = {},
            onContinue = {},
            onSkip = {},
            onboardingStep = 3,
        )
    }
}
