package com.afshinjalili.harf.ui.model

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.model.DownloadFailure
import com.afshinjalili.harf.model.InstalledSpeechModel
import com.afshinjalili.harf.model.ModelTransferState
import com.afshinjalili.harf.model.SpeechModelCatalog
import com.afshinjalili.harf.model.SpeechModelManifest
import com.afshinjalili.harf.model.SpeechModelsState
import com.afshinjalili.harf.ui.setup.OnboardingStepHeader
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme
import java.io.File

/**
 * Multi-model selection, download, SHA-256 verification and management screen for Harf's
 * mobile-friendly on-device tinyasr models.
 */
@Composable
fun SpeechModelScreen(
    modelsState: SpeechModelsState,
    activeModelId: String,
    wifiOnly: Boolean,
    onToggleWifiOnly: (Boolean) -> Unit,
    onSelectModel: (modelId: String) -> Unit,
    onStartDownload: (modelId: String) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (modelId: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    catalog: List<SpeechModelManifest> = SpeechModelCatalog.ALL,
    onboardingFooter: Boolean = false,
    onFinishOnboarding: (() -> Unit)? = null,
) {
    val transferBusy = modelsState.activeTransfer is ModelTransferState.Downloading ||
        modelsState.activeTransfer is ModelTransferState.Verifying

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
        ) {
            if (onboardingFooter) {
                OnboardingStepHeader(step = 3, totalSteps = 3, onBack = onBack)
                Text(
                    stringResource(R.string.model_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
            } else {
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
                        stringResource(R.string.model_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }

            Text(
                stringResource(R.string.model_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            catalog.forEach { manifest ->
                val installed = modelsState.installed[manifest.id]
                val isActive = installed != null && activeModelId == manifest.id
                val modelTransfer = modelsState.activeTransfer.takeIf { it.forModel(manifest.id) }

                ModelCard(
                    manifest = manifest,
                    installed = installed,
                    isActive = isActive,
                    transfer = modelTransfer,
                    otherTransferBusy = transferBusy && modelTransfer == null,
                    onSelect = { onSelectModel(manifest.id) },
                    onDownload = { onStartDownload(manifest.id) },
                    onCancel = onCancelDownload,
                    onDelete = { onDeleteModel(manifest.id) },
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(HarfSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                    ) {
                        Text(stringResource(R.string.model_wifi_only), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.model_wifi_only_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = wifiOnly, onCheckedChange = onToggleWifiOnly)
                }
            }

            Text(
                stringResource(R.string.model_sha_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (onboardingFooter && onFinishOnboarding != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
                ) {
                    TextButton(onClick = onFinishOnboarding) {
                        Text(stringResource(R.string.action_later))
                    }
                    Button(
                        onClick = onFinishOnboarding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_done))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelCard(
    manifest: SpeechModelManifest,
    installed: InstalledSpeechModel?,
    isActive: Boolean,
    transfer: ModelTransferState?,
    otherTransferBusy: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = HarfShape.md,
        border = if (isActive) BorderStroke(HarfSpacing.xxs, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.md),
            ) {
                Surface(
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (isActive) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = HarfShape.md,
                    modifier = Modifier.size(HarfSize.touchTarget),
                ) {
                    Icon(
                        painterResource(if (installed != null) R.drawable.ic_check else R.drawable.ic_download),
                        contentDescription = null,
                        modifier = Modifier.padding(HarfSpacing.md),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                    ) {
                        Text(
                            stringResource(modelTitleRes(manifest.id)),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isActive) {
                            ModelBadge(
                                text = stringResource(R.string.model_badge_active),
                                primary = true,
                            )
                        } else if (manifest.recommended) {
                            ModelBadge(
                                text = stringResource(R.string.model_badge_recommended),
                                primary = false,
                            )
                        }
                    }
                    Text(
                        stringResource(modelDescRes(manifest.id)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(
                            R.string.model_meta_format,
                            manifest.id,
                            formatMegabytes(manifest.totalCompressedBytes),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (transfer) {
                is ModelTransferState.Downloading -> {
                    val fraction = if (transfer.totalBytes > 0L) {
                        (transfer.downloadedBytes.toFloat() / transfer.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(HarfSpacing.xs),
                    )
                    val pct = (fraction * 100f).toInt()
                    Text(
                        stringResource(
                            R.string.model_downloading_status,
                            formatMegabytes(transfer.downloadedBytes),
                            formatMegabytes(transfer.totalBytes),
                            pct,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.model_cancel_download))
                    }
                }

                is ModelTransferState.Verifying -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(HarfSpacing.xs))
                    Text(
                        stringResource(R.string.model_verifying_status),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is ModelTransferState.WaitingForWifi -> {
                    Text(
                        stringResource(R.string.model_waiting_wifi),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FilledTonalButton(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_retry))
                    }
                }

                is ModelTransferState.Failed -> {
                    val errRes = when (transfer.reason) {
                        DownloadFailure.Offline -> R.string.model_error_offline
                        DownloadFailure.ChecksumMismatch -> R.string.model_error_checksum
                        DownloadFailure.NetworkError -> R.string.model_error_network
                        DownloadFailure.StorageError -> R.string.model_error_storage
                    }
                    Text(
                        stringResource(errRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        onClick = onDownload,
                        enabled = !otherTransferBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.action_retry))
                    }
                }

                null, ModelTransferState.Idle -> {
                    if (installed != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                        ) {
                            Text(
                                stringResource(
                                    R.string.model_installed_status,
                                    formatMegabytes(installed.totalBytes),
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            if (!isActive) {
                                FilledTonalButton(onClick = onSelect) {
                                    Text(stringResource(R.string.action_use))
                                }
                            }
                            OutlinedButton(onClick = onDelete) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    } else {
                        Button(
                            onClick = onDownload,
                            enabled = !otherTransferBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.model_download_action))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelBadge(text: String, primary: Boolean) {
    Surface(
        color = if (primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        shape = HarfShape.xs,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = HarfSpacing.sm, vertical = HarfSpacing.xxs),
        )
    }
}

private fun ModelTransferState.forModel(modelId: String): Boolean = when (this) {
    is ModelTransferState.Downloading -> this.modelId == modelId
    is ModelTransferState.Verifying -> this.modelId == modelId
    is ModelTransferState.WaitingForWifi -> this.modelId == modelId
    is ModelTransferState.Failed -> this.modelId == modelId
    ModelTransferState.Idle -> false
}

@StringRes
internal fun modelTitleRes(modelId: String): Int = when (modelId) {
    "en-fa" -> R.string.model_en_fa_title
    "fa" -> R.string.model_fa_title
    "en-es-it-pt" -> R.string.model_en_es_it_pt_title
    "ar" -> R.string.model_ar_title
    "tr-az" -> R.string.model_tr_az_title
    "fr-de" -> R.string.model_fr_de_title
    else -> R.string.model_en_fa_title
}

@StringRes
private fun modelDescRes(modelId: String): Int = when (modelId) {
    "en-fa" -> R.string.model_en_fa_desc
    "fa" -> R.string.model_fa_desc
    "en-es-it-pt" -> R.string.model_en_es_it_pt_desc
    "ar" -> R.string.model_ar_desc
    "tr-az" -> R.string.model_tr_az_desc
    "fr-de" -> R.string.model_fr_de_desc
    else -> R.string.model_en_fa_desc
}

@Composable
internal fun formatMegabytes(bytes: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    val number = String.format(locale, "%.1f", mb)
    return stringResource(R.string.format_megabytes, number)
}

@Preview(name = "Models downloading")
@Composable
private fun SpeechModelDownloadingPreview() {
    HarfTheme(darkTheme = false) {
        SpeechModelScreen(
            modelsState = SpeechModelsState(
                activeTransfer = ModelTransferState.Downloading("en-fa", 18_500_000L, 35_926_504L),
            ),
            activeModelId = "en-fa",
            wifiOnly = true,
            onToggleWifiOnly = {},
            onSelectModel = {},
            onStartDownload = {},
            onCancelDownload = {},
            onDeleteModel = {},
            onBack = {},
            onboardingFooter = true,
            onFinishOnboarding = {},
        )
    }
}

@Preview(name = "Models installed, Persian", locale = "fa")
@Composable
private fun SpeechModelInstalledPersianPreview() {
    val fakeFile = File("/tmp/fake")
    HarfTheme(darkTheme = false) {
        SpeechModelScreen(
            modelsState = SpeechModelsState(
                installed = mapOf(
                    "en-fa" to InstalledSpeechModel("en-fa", fakeFile, fakeFile, fakeFile, fakeFile, 41_000_000L),
                ),
            ),
            activeModelId = "en-fa",
            wifiOnly = true,
            onToggleWifiOnly = {},
            onSelectModel = {},
            onStartDownload = {},
            onCancelDownload = {},
            onDeleteModel = {},
            onBack = {},
        )
    }
}
