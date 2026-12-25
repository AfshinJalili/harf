package com.afshinjalili.harf.ui.setup

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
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
    onboardingStep: Int? = null,
    onboardingTotalSteps: Int = 3,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
        ) {
            if (onboardingStep != null) {
                OnboardingStepHeader(step = onboardingStep, totalSteps = onboardingTotalSteps, onBack = onBack)
            } else if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(HarfSize.touchTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
            }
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
                    onAction = onTurnOnService,
                )
                if (!state.serviceOn) {
                    RestrictedSettingsGuideCard(
                        highlighted = state.restrictedSettingsLikely,
                        onOpenAppInfo = onOpenAppInfo,
                        onTurnOnService = onTurnOnService,
                    )
                }
                if (onEnableVoiceKeyboard != null) {
                    SetupRow(
                        title = R.string.setup_voice_keyboard_title,
                        body = R.string.setup_voice_keyboard_body,
                        action = R.string.setup_voice_keyboard_action,
                        done = R.string.setup_service_done,
                        isDone = state.voiceKeyboardEnabled,
                        onAction = onEnableVoiceKeyboard,
                    )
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

            if (onContinue != null) {
                if (state.ready) {
                    Button(
                        onClick = onContinue,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.action_continue))
                    }
                } else {
                    OutlinedButton(
                        onClick = onContinue,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.setup_skip_for_now))
                    }
                }
            }
        }
    }
}

@Composable
private fun RestrictedSettingsGuideCard(
    highlighted: Boolean,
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
        border = BorderStroke(HarfSpacing.xxs, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.xs)) {
                Text(
                    stringResource(
                        if (highlighted) R.string.setup_restricted_sideload_title else R.string.setup_restricted_title,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(R.string.setup_restricted_intro),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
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
            onboardingStep = 2,
        )
    }
}
