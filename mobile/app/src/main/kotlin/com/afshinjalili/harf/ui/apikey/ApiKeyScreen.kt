package com.afshinjalili.harf.ui.apikey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.engine.online.ApiKeyCheckResult
import com.afshinjalili.harf.engine.online.GeminiRestClient
import com.afshinjalili.harf.ui.setup.ONBOARDING_CTA_HEIGHT
import com.afshinjalili.harf.ui.setup.OnboardingScaffold
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** Gemini API key entry, verification, visibility toggle and privacy notice screen. */
@Composable
fun ApiKeyScreen(
    keyInput: String,
    hasSavedKey: Boolean,
    checking: Boolean,
    checkResult: ApiKeyCheckResult?,
    onKeyInputChange: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onOpenAiStudio: () -> Unit,
    onVerify: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onboardingFooter: Boolean = false,
    onSkipOnboarding: (() -> Unit)? = null,
) {
    var revealKey by remember { mutableStateOf(false) }

    val keyFormBody: @Composable ColumnScope.() -> Unit = {
        Text(
            stringResource(R.string.api_key_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedButton(onClick = onOpenAiStudio) {
            Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, Modifier.size(HarfSize.iconSm))
            Text(stringResource(R.string.api_key_get), Modifier.padding(start = HarfSpacing.sm))
        }

        OutlinedTextField(
            value = keyInput,
            onValueChange = onKeyInputChange,
            label = { Text(stringResource(R.string.api_key_field_label)) },
            placeholder = { Text(stringResource(R.string.api_key_placeholder)) },
            singleLine = true,
            visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (keyInput.isNotEmpty()) {
                        TextButton(onClick = { revealKey = !revealKey }) {
                            Text(stringResource(if (revealKey) R.string.action_hide else R.string.action_show))
                        }
                    }
                    TextButton(onClick = onPasteFromClipboard) {
                        Text(stringResource(R.string.action_paste))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        if (checking) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
            ) {
                CircularProgressIndicator(Modifier.size(HarfSize.iconSm), strokeWidth = HarfSpacing.xxs)
                Text(stringResource(R.string.api_key_checking), style = MaterialTheme.typography.bodyMedium)
            }
        } else if (checkResult != null) {
            val (containerColor, contentColor, message) = when (checkResult) {
                is ApiKeyCheckResult.Valid -> Triple(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                    stringResource(R.string.api_key_valid, checkResult.model),
                )
                ApiKeyCheckResult.Invalid -> Triple(
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                    stringResource(R.string.api_key_invalid),
                )
                ApiKeyCheckResult.QuotaExceeded -> Triple(
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                    stringResource(R.string.api_key_quota),
                )
                is ApiKeyCheckResult.NetworkError -> Triple(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.onSurface,
                    stringResource(R.string.api_key_network_error),
                )
            }
            Surface(
                color = containerColor,
                contentColor = contentColor,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(HarfSpacing.md),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = HarfShape.md,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(HarfSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(HarfSpacing.xs),
            ) {
                Text(stringResource(R.string.api_key_privacy_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.api_key_privacy_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (hasSavedKey) {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (onboardingFooter && onSkipOnboarding != null) {
        OnboardingScaffold(
            step = 4,
            totalSteps = 4,
            onBack = onBack,
            onSkip = onSkipOnboarding,
            modifier = modifier,
            bottomBar = {
                if (keyInput.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onVerify,
                            enabled = !checking,
                            modifier = Modifier.heightIn(min = ONBOARDING_CTA_HEIGHT),
                        ) {
                            Text(stringResource(R.string.api_key_verify))
                        }
                        Button(
                            onClick = onSave,
                            enabled = !checking,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = ONBOARDING_CTA_HEIGHT),
                        ) {
                            Text(stringResource(R.string.onboarding_save_and_start))
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = onSkipOnboarding,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ONBOARDING_CTA_HEIGHT),
                    ) {
                        Text(stringResource(R.string.onboarding_do_later))
                    }
                }
            },
        ) {
            Text(
                stringResource(R.string.api_key_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            keyFormBody()
        }
    } else {
        Surface(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .imePadding()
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
                        stringResource(R.string.api_key_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                }

                keyFormBody()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                ) {
                    FilledTonalButton(
                        onClick = onVerify,
                        enabled = keyInput.isNotBlank() && !checking,
                    ) {
                        Text(stringResource(R.string.api_key_verify))
                    }
                    Button(
                        onClick = onSave,
                        enabled = keyInput.isNotBlank() && !checking,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}

@Preview(name = "API key, valid")
@Composable
private fun ApiKeyValidPreview() {
    HarfTheme(darkTheme = false) {
        ApiKeyScreen(
            keyInput = "AIzaSyExampleKey1234",
            hasSavedKey = true,
            checking = false,
            checkResult = ApiKeyCheckResult.Valid(GeminiRestClient.DEFAULT_LIVE_MODEL),
            onKeyInputChange = {},
            onPasteFromClipboard = {},
            onOpenAiStudio = {},
            onVerify = {},
            onSave = {},
            onClear = {},
            onBack = {},
        )
    }
}

@Preview(name = "API key, Persian", locale = "fa")
@Composable
private fun ApiKeyPersianPreview() {
    HarfTheme(darkTheme = false) {
        ApiKeyScreen(
            keyInput = "",
            hasSavedKey = false,
            checking = false,
            checkResult = null,
            onKeyInputChange = {},
            onPasteFromClipboard = {},
            onOpenAiStudio = {},
            onVerify = {},
            onSave = {},
            onClear = {},
            onBack = {},
        )
    }
}
