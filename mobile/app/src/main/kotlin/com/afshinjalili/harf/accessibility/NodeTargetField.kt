package com.afshinjalili.harf.accessibility

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.afshinjalili.harf.insertion.FieldKind
import com.afshinjalili.harf.insertion.FieldSnapshot
import com.afshinjalili.harf.insertion.TargetField

/**
 * A Target field backed by the platform's accessibility node. Reads only the focused field itself,
 * never logs its text, and reads text only during Insertion.
 */
class NodeTargetField(private val node: AccessibilityNodeInfo) : TargetField {

    override fun kind(): FieldKind? {
        if (!node.refresh() || !node.isEditable) return null
        return FieldKind(node.isPassword, node.inputType)
    }

    override fun read(): FieldSnapshot? {
        val kind = kind() ?: return null
        val text = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val ends = listOf(node.textSelectionStart, node.textSelectionEnd).filter { it in 0..text.length }
        val start = ends.minOrNull() ?: text.length
        val end = ends.maxOrNull() ?: start
        return FieldSnapshot(text, start, end, kind)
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
