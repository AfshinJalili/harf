package com.afshinjalili.harf.accessibility

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.afshinjalili.harf.insertion.FieldKind
import com.afshinjalili.harf.insertion.FieldSnapshot
import com.afshinjalili.harf.insertion.TargetField

internal fun isEditableNode(node: AccessibilityNodeInfo): Boolean =
    node.isEditable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

/**
 * A Target field backed by the platform's accessibility node. Reads only the focused field itself,
 * never logs its text, and reads text only during Insertion.
 */
class NodeTargetField(private val node: AccessibilityNodeInfo) : TargetField {

    override fun kind(): FieldKind? {
        if (!node.refresh() || !isEditableNode(node)) return null
        return FieldKind(node.isPassword, node.inputType)
    }

    override fun read(): FieldSnapshot? {
        val kind = kind() ?: return null
        val rawText = node.text?.toString().orEmpty()
        val hintText = node.hintText?.toString().orEmpty()
        val selStart = node.textSelectionStart
        val selEnd = node.textSelectionEnd
        val hasValidSelection = selStart in 0..rawText.length && selEnd in 0..rawText.length
        val looksLikeExposedHint = node.isShowingHintText ||
            (rawText.isNotEmpty() && hintText.isNotEmpty() && rawText == hintText && selStart <= 0 && selEnd <= 0)
        // Custom EditTexts (e.g. Telegram's EditTextBoldCursor) copy their hint into node.text when
        // empty without setting isShowingHintText or hintText, leaving selection at (-1, -1). Rich
        // editors/WebViews can also omit selection; pasting inserts at the real cursor without
        // prepending fake hint text or clobbering existing content.
        val preferPaste = !looksLikeExposedHint && rawText.isNotEmpty() && !hasValidSelection
        val text = if (looksLikeExposedHint) "" else rawText
        val ends = listOf(selStart, selEnd).filter { it in 0..text.length }
        val start = ends.minOrNull() ?: text.length
        val end = ends.maxOrNull() ?: start
        return FieldSnapshot(text, start, end, kind, preferPaste = preferPaste)
    }

    override fun paste(): Boolean = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)

    override fun setText(text: String): Boolean {
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    override fun setCursor(cursor: Int): Boolean {
        val arguments = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, arguments)
    }

    override fun equals(other: Any?) = other is NodeTargetField && other.node == node

    override fun hashCode() = node.hashCode()
}
