package com.afshinjalili.harf.insertion

import android.text.InputType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** What kind of field a Target field is: enough to tell a secret field, without reading its text. */
data class FieldKind(val isPassword: Boolean, val inputType: Int)

/** What Insertion knows about a Target field at one moment. Plain values, read at the edge. */
data class FieldSnapshot(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
    val kind: FieldKind,
    /**
     * True when [text] or selection from accessibility is ambiguous (for example, a custom
     * EditText such as Telegram exposing its hint as `node.text` with `-1` selection). In that
     * case, paste at the field's real cursor before attempting full-text replacement.
     */
    val preferPaste: Boolean = false,
)

/** A Target field in another app. The accessibility service adapts the platform's node to it. */
interface TargetField {
    fun kind(): FieldKind?
    fun read(): FieldSnapshot?
    fun paste(): Boolean
    fun setText(text: String): Boolean
    fun setCursor(cursor: Int): Boolean
}

/** The system clipboard. */
interface Clipboard {
    fun replaceWith(text: String): () -> Unit
}

/** How an Insertion ended. */
enum class InsertionResult {
    Inserted,
    Refused,
    Failed,
}

/**
 * The Insertion owner: puts the Final text into the Target field at the cursor, once.
 * Sets the field's text first (keeping clipboard clean and enabling Undo), falling back to paste
 * and restoring the clipboard afterwards.
 */
class Insertion(
    private val clipboard: Clipboard,
    private val settle: Duration = 500.milliseconds,
) {
    private var lastUndo: UndoSnapshot? = null

    fun canUndo(): Boolean = lastUndo != null

    fun undoLast(): Boolean {
        val snapshot = lastUndo ?: return false
        lastUndo = null
        val kind = snapshot.field.kind() ?: return false
        if (isSensitive(kind)) return false
        val current = snapshot.field.read() ?: return false
        if (current.text != snapshot.expectedAfterText) return false
        if (!snapshot.field.setText(snapshot.previousText)) return false
        snapshot.field.setCursor(snapshot.selectionStart)
        return true
    }

    fun clearUndo() {
        lastUndo = null
    }

    suspend fun insert(field: TargetField, text: String): InsertionResult {
        lastUndo = null
        val kind = field.kind()
        if (kind != null && isSensitive(kind)) return InsertionResult.Refused
        if (text.isEmpty()) return InsertionResult.Inserted
        val before = field.read()
        if (before != null && isSensitive(before.kind)) return InsertionResult.Refused
        if (before != null && before.preferPaste) {
            if (tryPaste(field, before, text)) {
                lastUndo = null
                return InsertionResult.Inserted
            }
        }
        if (before != null) {
            val spliced = before.text.substring(0, before.selectionStart) + text + before.text.substring(before.selectionEnd)
            if (setText(field, before, text, spliced)) {
                lastUndo = UndoSnapshot(field, before.text, spliced, before.selectionStart)
                return InsertionResult.Inserted
            }
        }
        if (before != null && !before.preferPaste && tryPaste(field, before, text)) {
            lastUndo = null
            return InsertionResult.Inserted
        }
        return InsertionResult.Failed
    }

    private suspend fun tryPaste(field: TargetField, before: FieldSnapshot, text: String): Boolean {
        val restoreClipboard = clipboard.replaceWith(text)
        return try {
            if (!field.paste()) {
                false
            } else {
                changed(field, before)
            }
        } finally {
            restoreClipboard()
        }
    }

    private data class UndoSnapshot(
        val field: TargetField,
        val previousText: String,
        val expectedAfterText: String,
        val selectionStart: Int,
    )

    private suspend fun setText(
        field: TargetField,
        before: FieldSnapshot,
        text: String,
        spliced: String,
    ): Boolean {
        if (!field.setText(spliced)) return false
        if (spliced != before.text && !changed(field, before)) return false
        field.setCursor(before.selectionStart + text.length)
        return true
    }

    private suspend fun changed(field: TargetField, before: FieldSnapshot): Boolean {
        var waited = Duration.ZERO
        while (true) {
            val now = field.read() ?: return false
            if (
                now.text != before.text ||
                now.preferPaste != before.preferPaste ||
                now.selectionStart != before.selectionStart ||
                now.selectionEnd != before.selectionEnd
            ) {
                return true
            }
            if (waited >= settle) return false
            delay(POLL)
            waited += POLL
        }
    }

    private companion object {
        val POLL = 50.milliseconds
    }
}

/**
 * Whether [field] is a password, PIN or other secret field. Such a field never gets the Bubble, and
 * Insertion refuses it.
 */
fun isSensitive(field: FieldKind): Boolean {
    if (field.isPassword) return true
    val inputClass = field.inputType and InputType.TYPE_MASK_CLASS
    val variation = field.inputType and InputType.TYPE_MASK_VARIATION
    return when (inputClass) {
        InputType.TYPE_CLASS_TEXT -> variation in TEXT_PASSWORD_VARIATIONS
        InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }
}

private val TEXT_PASSWORD_VARIATIONS = setOf(
    InputType.TYPE_TEXT_VARIATION_PASSWORD,
    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
    InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
)
