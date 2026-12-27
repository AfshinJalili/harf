package com.afshinjalili.harf.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.afshinjalili.harf.settings.HarfSettings
import com.afshinjalili.harf.text.DigitStyle
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** Dedicated sub-screen for Persian typography, filler removal, spoken punctuation, and digits. */
@Composable
fun WritingSettingsScreen(
    settings: HarfSettings,
    onBack: () -> Unit,
    onToggleHalfSpaces: (Boolean) -> Unit,
    onToggleDropFillers: (Boolean) -> Unit,
    onToggleSpokenPunctuation: (Boolean) -> Unit,
    onSelectDigitStyle: (DigitStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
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
                    stringResource(R.string.settings_writing_formatting),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
            }

            Text(
                text = stringResource(R.string.settings_writing_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SettingsSection(title = stringResource(R.string.settings_writing_formatting)) {
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_text_format,
                    iconTone = SettingsIconTone.Accent,
                    title = stringResource(R.string.settings_half_spaces),
                    subtitle = stringResource(R.string.settings_half_spaces_desc),
                    checked = settings.halfSpacesEnabled,
                    onCheckedChange = onToggleHalfSpaces,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_filter,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_drop_fillers),
                    subtitle = stringResource(R.string.settings_drop_fillers_desc),
                    checked = settings.dropFillersEnabled,
                    onCheckedChange = onToggleDropFillers,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    iconRes = R.drawable.ic_quote,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_spoken_punctuation),
                    subtitle = stringResource(R.string.settings_spoken_punctuation_desc),
                    checked = settings.spokenPunctuationEnabled,
                    onCheckedChange = onToggleSpokenPunctuation,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSegmentedRow(
                    iconRes = R.drawable.ic_hash,
                    iconTone = SettingsIconTone.Subtle,
                    title = stringResource(R.string.settings_digits),
                    options = listOf(
                        DigitStyle.Auto to stringResource(R.string.settings_digits_auto),
                        DigitStyle.Persian to stringResource(R.string.settings_digits_persian),
                        DigitStyle.Latin to stringResource(R.string.settings_digits_latin),
                    ),
                    selected = settings.digitStyle,
                    onSelect = onSelectDigitStyle,
                )
            }
        }
    }
}

@Preview(name = "Writing settings")
@Composable
private fun WritingSettingsPreview() {
    HarfTheme(darkTheme = false) {
        WritingSettingsScreen(
            settings = HarfSettings(),
            onBack = {},
            onToggleHalfSpaces = {},
            onToggleDropFillers = {},
            onToggleSpokenPunctuation = {},
            onSelectDigitStyle = {},
        )
    }
}

@Preview(name = "Writing settings, Persian, dark", locale = "fa")
@Composable
private fun WritingSettingsPersianDarkPreview() {
    HarfTheme(darkTheme = true) {
        WritingSettingsScreen(
            settings = HarfSettings(),
            onBack = {},
            onToggleHalfSpaces = {},
            onToggleDropFillers = {},
            onToggleSpokenPunctuation = {},
            onSelectDigitStyle = {},
        )
    }
}
