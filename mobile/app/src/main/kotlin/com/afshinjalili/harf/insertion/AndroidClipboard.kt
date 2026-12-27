package com.afshinjalili.harf.insertion

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * The system clipboard. Final text is marked sensitive on Android 13+ so it does not preview on
 * screen, and the previous clip is restored after paste fallback.
 */
class AndroidClipboard(context: Context) : Clipboard {
    private val manager: ClipboardManager? = context.applicationContext.getSystemService(ClipboardManager::class.java)

    override fun replaceWith(text: String): () -> Unit {
        val cm = manager ?: return {}
        val previous: ClipData? = runCatching { cm.primaryClip }.getOrNull()
        val setOk = runCatching {
            cm.setPrimaryClip(ClipData.newPlainText(LABEL, text).apply { markSensitive() })
        }.isSuccess
        if (!setOk) return {}
        return {
            if (previous == null || runCatching { cm.setPrimaryClip(previous) }.isFailure) {
                clear(cm)
            }
        }
    }

    private fun clear(cm: ClipboardManager) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(ClipData.newPlainText(LABEL, ""))
            }
        }
    }

    private fun ClipData.markSensitive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }

    private companion object {
        const val LABEL = "Harf"
    }
}
