package com.afshinjalili.harf.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.afshinjalili.harf.HarfApp
import com.afshinjalili.harf.dictation.DictationController
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.insertion.AndroidClipboard
import com.afshinjalili.harf.insertion.FieldKind
import com.afshinjalili.harf.insertion.FieldSnapshot
import com.afshinjalili.harf.insertion.Insertion
import com.afshinjalili.harf.insertion.TargetField
import com.afshinjalili.harf.insertion.isSensitive
import com.afshinjalili.harf.microphone.AndroidMicrophone
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.openHarfIntent
import com.afshinjalili.harf.ui.dictation.performDictationHaptic
import com.afshinjalili.harf.ui.dictation.resolveAppLabel
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Harf's Voice keyboard IME: for users who prefer not to enable the accessibility service.
 * Streams Partial text as composing text, commits Final text directly through [InputConnection],
 * discards unfinalized Partial text on cancel/failure, and switches back to the previous keyboard.
 */
class HarfVoiceImeService : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val scope = MainScope()

    private lateinit var dictation: DictationController
    private var currentEditorInfo: EditorInfo? = null
    private var currentInputSessionId: Long = 0L
    private var sensitiveField by mutableStateOf(false)
    private var hasComposingPartial = false
    private var lastComposingText = ""

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val app: HarfApp get() = application as HarfApp

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        dictation = DictationController(
            scope = scope,
            engine = app.engine,
            microphone = AndroidMicrophone(this),
            insertion = Insertion(AndroidClipboard(this)),
            autoInsertOnPause = { app.settings.current.autoInsertOnPause },
            onClaimExclusive = app::claimActiveDictation,
            onDictationStarted = {
                performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
            },
            onFinalText = { text, mode ->
                val pkg = currentEditorInfo?.packageName
                app.historyStore.record(text = text, appLabel = resolveAppLabel(pkg), mode = mode)
            },
            onInserted = {
                performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
                switchBackToPreviousKeyboard()
            },
        )
        scope.launch {
            dictation.state.collect { state ->
                val ic = currentInputConnection ?: return@collect
                when (state) {
                    is DictationState.Listening -> {
                        if (state.partialText.isNotEmpty()) {
                            if (state.partialText != lastComposingText) {
                                ic.setComposingText(state.partialText, 1)
                                lastComposingText = state.partialText
                                hasComposingPartial = true
                            }
                        } else if (hasComposingPartial) {
                            clearComposingPartial()
                        }
                    }
                    DictationState.Idle, DictationState.Ready, is DictationState.Failed -> {
                        clearComposingPartial()
                    }
                    else -> Unit
                }
            }
        }
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(this@HarfVoiceImeService)
            setViewTreeSavedStateRegistryOwner(this@HarfVoiceImeService)
            setContent {
                val settings by app.settings.state.collectAsState()
                val modelsState by app.speechModelDownloader.state.collectAsState()
                HarfTheme(themeMode = settings.themeMode) {
                    val state by dictation.state.collectAsState()
                    VoiceKeyboardPanel(
                        state = state,
                        defaultMode = settings.mode,
                        language = settings.language,
                        spokenLanguages = settings.spokenLanguages,
                        sensitiveField = sensitiveField,
                        onSelectLanguage = app.settings::setLanguage,
                        onToggleDictation = {
                            when (state) {
                                is DictationState.Listening -> dictation.finish()
                                is DictationState.Failed -> dictation.cancel()
                                is DictationState.Ready -> dictation.start()
                                else -> Unit
                            }
                        },
                        onStartDictation = dictation::start,
                        onFinishDictation = dictation::finish,
                        onCancel = {
                            clearComposingPartial()
                            dictation.cancel()
                        },
                        onSwitchKeyboard = ::switchBackToPreviousKeyboard,
                        onBackspace = ::handleBackspace,
                        onOpenHarf = ::openHarf,
                        startGesture = settings.startGesture,
                        hapticsEnabled = settings.soundsAndHapticsEnabled,
                        modelTransfer = modelsState.activeTransfer,
                    )
                }
            }
        }
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        val sameEditor = restarting && isSameEditor(currentEditorInfo, editorInfo)
        if (!sameEditor) {
            currentInputSessionId++
            hasComposingPartial = false
            lastComposingText = ""
        }
        currentEditorInfo = editorInfo
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        if (editorInfo != null) {
            sensitiveField = isSensitive(FieldKind(isPassword = false, inputType = editorInfo.inputType))
            dictation.targetFound(ImeTargetField(editorInfo, currentInputSessionId))
        } else {
            sensitiveField = false
            dictation.targetLost()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        clearComposingPartial()
        currentInputSessionId++
        currentEditorInfo = null
        dictation.targetLost()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        hasComposingPartial = false
        lastComposingText = ""
        super.onFinishInput()
    }

    override fun onDestroy() {
        if (::dictation.isInitialized) app.releaseActiveDictation(dictation)
        scope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun clearComposingPartial() {
        if (!hasComposingPartial) return
        hasComposingPartial = false
        lastComposingText = ""
        currentInputConnection?.let { ic ->
            ic.setComposingText("", 1)
            ic.finishComposingText()
        }
    }

    private fun switchBackToPreviousKeyboard() {
        clearComposingPartial()
        dictation.cancel()
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else {
            @Suppress("DEPRECATION")
            val token = window?.window?.attributes?.token
            val imm = getSystemService(InputMethodManager::class.java)
            @Suppress("DEPRECATION")
            token != null && imm?.switchToLastInputMethod(token) == true
        }
        if (!switched) {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }
    }

    private fun handleBackspace() {
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        if (!ic.deleteSurroundingTextInCodePoints(1, 0)) {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun openHarf(destination: CardActionDestination) {
        clearComposingPartial()
        dictation.cancel()
        startActivity(openHarfIntent(destination))
    }

    private fun isSameEditor(a: EditorInfo?, b: EditorInfo?): Boolean =
        a != null && b != null &&
            a.packageName == b.packageName &&
            a.fieldId == b.fieldId &&
            a.inputType == b.inputType

    private inner class ImeTargetField(
        private val info: EditorInfo,
        private val sessionId: Long,
    ) : TargetField {
        private var committedForVerification: String = ""

        override fun kind(): FieldKind? {
            if (currentInputConnection == null) return null
            val live = currentEditorInfo ?: return null
            val liveKind = FieldKind(isPassword = false, inputType = live.inputType)
            if (isSensitive(liveKind)) return liveKind
            if (sessionId != currentInputSessionId || !isSameEditor(live, info)) return null
            return liveKind
        }

        override fun read(): FieldSnapshot? {
            val kind = kind() ?: return null
            if (isSensitive(kind)) return null
            val text = committedForVerification
            return FieldSnapshot(text = text, selectionStart = text.length, selectionEnd = text.length, kind = kind)
        }

        override fun paste(): Boolean = false

        override fun setText(text: String): Boolean {
            val kind = kind() ?: return false
            if (isSensitive(kind)) return false
            val ic = currentInputConnection ?: return false
            val ok = ic.commitText(text, 1)
            if (ok) {
                hasComposingPartial = false
                lastComposingText = ""
                committedForVerification = text
            }
            return ok
        }

        override fun setCursor(cursor: Int): Boolean {
            committedForVerification = ""
            return true
        }

        override fun equals(other: Any?): Boolean =
            other is ImeTargetField &&
                sessionId == other.sessionId &&
                isSameEditor(info, other.info)

        override fun hashCode(): Int {
            var result = sessionId.hashCode()
            result = 31 * result + (info.packageName?.hashCode() ?: 0)
            result = 31 * result + info.fieldId
            result = 31 * result + info.inputType
            return result
        }
    }
}
