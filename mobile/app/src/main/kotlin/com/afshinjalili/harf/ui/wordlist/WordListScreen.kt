package com.afshinjalili.harf.ui.wordlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import com.afshinjalili.harf.R
import com.afshinjalili.harf.ui.theme.HarfShape
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme
import com.afshinjalili.harf.wordlist.WordListEntry

/** Word list management screen for custom names, jargon and technical terms. */
@Composable
fun WordListScreen(
    entries: List<WordListEntry>,
    onAdd: (written: String, spoken: String) -> Unit,
    onUpdate: (id: String, written: String, spoken: String) -> Unit,
    onDelete: (id: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<WordListEntry?>(null) }
    var adding by remember { mutableStateOf(false) }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(HarfSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HarfSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                    stringResource(R.string.word_list_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = { adding = true }, modifier = Modifier.size(HarfSize.touchTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.action_add),
                    )
                }
            }

            Text(
                stringResource(R.string.word_list_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (entries.isEmpty()) {
                    Text(
                        stringResource(R.string.word_list_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(HarfSpacing.lg),
                    )
                } else {
                    Column {
                        entries.forEachIndexed { index, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editing = entry }
                                    .padding(HarfSpacing.lg),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(HarfSpacing.sm),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(HarfSpacing.xxs),
                                ) {
                                    Text(
                                        entry.written,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            textDirection = TextDirection.Content,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    if (entry.spoken.isNotBlank()) {
                                        Text(
                                            stringResource(R.string.word_list_spoken_prefix, entry.spoken),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onDelete(entry.id) },
                                    modifier = Modifier.size(HarfSize.touchTarget),
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_delete),
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (index < entries.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = HarfShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.word_list_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(HarfSpacing.lg),
                )
            }
        }
    }

    if (adding) {
        WordEntryDialog(
            title = stringResource(R.string.word_list_dialog_add),
            initialWritten = "",
            initialSpoken = "",
            onConfirm = { written, spoken ->
                onAdd(written, spoken)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }

    editing?.let { entry ->
        WordEntryDialog(
            title = stringResource(R.string.word_list_dialog_edit),
            initialWritten = entry.written,
            initialSpoken = entry.spoken,
            onConfirm = { written, spoken ->
                onUpdate(entry.id, written, spoken)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun WordEntryDialog(
    title: String,
    initialWritten: String,
    initialSpoken: String,
    onConfirm: (written: String, spoken: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var written by remember(initialWritten) { mutableStateOf(initialWritten) }
    var spoken by remember(initialSpoken) { mutableStateOf(initialSpoken) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HarfSpacing.md)) {
                OutlinedTextField(
                    value = written,
                    onValueChange = { written = it },
                    label = { Text(stringResource(R.string.word_list_written_label)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = spoken,
                    onValueChange = { spoken = it },
                    label = { Text(stringResource(R.string.word_list_spoken_label)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(written, spoken) },
                enabled = written.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.card_cancel)) }
        },
    )
}

@Preview(name = "Word list, Persian", locale = "fa")
@Composable
private fun WordListPersianPreview() {
    HarfTheme(darkTheme = false) {
        WordListScreen(
            entries = listOf(
                WordListEntry("1", "Harf", "حرف"),
                WordListEntry("2", "git status", "گیت استتوس"),
                WordListEntry("3", "نیم‌فاصله", ""),
            ),
            onAdd = { _, _ -> },
            onUpdate = { _, _, _ -> },
            onDelete = {},
            onBack = {},
        )
    }
}
