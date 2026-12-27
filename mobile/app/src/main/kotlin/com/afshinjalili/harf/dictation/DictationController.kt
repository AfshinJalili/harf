package com.afshinjalili.harf.dictation

import com.afshinjalili.harf.engine.ApiKeyInvalidException
import com.afshinjalili.harf.engine.ApiKeyMissingException
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.Engine
import com.afshinjalili.harf.engine.EngineEvent
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.engine.OfflineEngineException
import com.afshinjalili.harf.engine.QuotaExceededException
import com.afshinjalili.harf.engine.SpeechModelMissingException
import com.afshinjalili.harf.insertion.Insertion
import com.afshinjalili.harf.insertion.InsertionResult
import com.afshinjalili.harf.insertion.TargetField
import com.afshinjalili.harf.insertion.isSensitive
import com.afshinjalili.harf.microphone.Microphone
import com.afshinjalili.harf.microphone.MicrophoneDeniedException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where Harf is: what the Bubble and the Card show. */
sealed interface DictationState {
    /** No Target field: no Bubble. */
    data object Idle : DictationState

    /** A Target field has focus: the Bubble shows beside it. */
    data object Ready : DictationState

    /** The microphone is on. The Card shows the Partial text, live level and elapsed time. */
    data class Listening(
        val partialText: String,
        val elapsed: Duration,
        val unstableTail: String = "",
        val level: Float = 0f,
        val activeMode: DictationMode = DictationMode.Local,
        val fellBackToLocal: Boolean = false,
        val detectedLanguage: String? = null,
    ) : DictationState

    /** The microphone is off and the Engine is producing the Final text, then Insertion runs. */
    data class Finishing(
        val phase: FinishingPhase = FinishingPhase.Inserting,
        val partialText: String = "",
    ) : DictationState

    /** Brief confirmation after Insertion so the user can tap Undo insertion. */
    data class Inserted(val canUndo: Boolean) : DictationState

    /** The Dictation ended without an Insertion, for [reason]. The Card says so until dismissed. */
    data class Failed(val reason: Failure) : DictationState
}

enum class Failure {
    MicrophoneMissing,
    MicrophoneFailed,
    ModelMissing,
    ApiKeyMissing,
    ApiKeyInvalid,
    QuotaExceeded,
    Offline,
    EngineFailed,
    InsertionRefused,
    NotInserted,
}

/**
 * The owner of a Dictation: which Target field it is for, and its state. Plain Kotlin; the
 * accessibility service or Voice keyboard reports screen events and taps, and Bubble/Card render
 * [state]. One Dictation at a time; Insertion at most once, only after finish; cancel or a lost
 * Target field discards; the microphone is off on every exit from Listening.
 */
class DictationController(
    private val scope: CoroutineScope,
    private val engine: Engine,
    private val microphone: Microphone,
    private val insertion: Insertion,
    private val undoWindow: Duration = Duration.ZERO,
    private val autoInsertOnPause: () -> Boolean = { false },
    private val pauseDuration: Duration = DEFAULT_PAUSE_DURATION,
    private val onClaimExclusive: (owner: DictationController, cancel: () -> Job?) -> Job? = { _, _ -> null },
    private val onDictationStarted: () -> Unit = {},
    private val onFinalText: (text: String, mode: DictationMode) -> Unit = { _, _ -> },
    private val onInserted: () -> Unit = {},
    private val onCopyOnly: ((text: String) -> Unit)? = null,
) {
    private val mutableState = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = mutableState.asStateFlow()

    private var target: TargetField? = null
    private var running: Job? = null
    private var undoTimer: Job? = null
    private var finished: CompletableDeferred<Unit>? = null
    private var closeImmediatelyAfterInsert: Boolean = false
    private var copyOnlyInsteadOfInsert: Boolean = false

    fun targetFound(field: TargetField) {
        val kind = field.kind()
        if (kind == null || isSensitive(kind)) return targetLost()
        if (field == target && mutableState.value != DictationState.Idle) return
        target = field
        if (finishing) return
        discard()
        mutableState.value = DictationState.Ready
    }

    fun targetLost() {
        target = null
        if (finishing) return
        discard()
        mutableState.value = DictationState.Idle
    }

    fun start() {
        val field = target ?: return
        if (running?.isActive == true) return
        undoTimer?.cancel()
        undoTimer = null
        val otherHostJob = onClaimExclusive(this) { cancelAndReturnJob() }
        onDictationStarted()
        val previous = running
        val finished = CompletableDeferred<Unit>()
        this.finished = finished
        closeImmediatelyAfterInsert = false
        copyOnlyInsteadOfInsert = false
        mutableState.value = DictationState.Listening(partialText = "", elapsed = Duration.ZERO)
        running = scope.launch {
            previous?.join()
            otherHostJob?.join()
            dictate(field, finished)
        }
    }

    fun finish() = finishInternal(closeImmediately = false, copyOnly = false)

    fun finishToClipboard() = finishInternal(closeImmediately = true, copyOnly = true)

    private fun finishInternal(closeImmediately: Boolean, copyOnly: Boolean = false) {
        val current = mutableState.value as? DictationState.Listening ?: return
        closeImmediatelyAfterInsert = closeImmediately
        copyOnlyInsteadOfInsert = copyOnly
        val nextPhase = if (current.activeMode == DictationMode.Online) {
            FinishingPhase.Cleanup
        } else {
            FinishingPhase.SecondPass
        }
        mutableState.value = DictationState.Finishing(phase = nextPhase, partialText = current.partialText)
        finished?.complete(Unit)
    }

    fun cancel() {
        cancelAndReturnJob()
    }

    fun cancelAndReturnJob(): Job? {
        if (finishing) return running
        val cancelled = running
        discard()
        mutableState.value = if (target == null) DictationState.Idle else DictationState.Ready
        return cancelled
    }

    fun undoInsertion(): Boolean {
        undoTimer?.cancel()
        undoTimer = null
        val undone = insertion.undoLast()
        if (mutableState.value is DictationState.Inserted) {
            mutableState.value = if (target == null) DictationState.Idle else DictationState.Ready
        }
        return undone
    }

    private val finishing get() = mutableState.value is DictationState.Finishing

    private fun discard() {
        undoTimer?.cancel()
        undoTimer = null
        running?.cancel()
        finished = null
    }

    private suspend fun dictate(field: TargetField, finished: CompletableDeferred<Unit>) {
        if (!finished.isCompleted) {
            mutableState.value = DictationState.Listening(partialText = "", elapsed = Duration.ZERO)
        }
        var microphoneError: Throwable? = null
        var activeMode = DictationMode.Local
        var lastPartial = ""
        val audio = microphone.frames()
            .catch { error ->
                microphoneError = error
                throw if (error is CancellationException) IllegalStateException(error) else error
            }
            .until(finished)
        val finalText = try {
            coroutineScope {
                val clock = launch { tick() }
                var pauseTimer: Job? = null
                var hasRecognizedSpeech = false
                var ambientFloor = INITIAL_AMBIENT_FLOOR

                fun scheduleAutoInsertPause() {
                    if (!hasRecognizedSpeech || !autoInsertOnPause() || pauseDuration <= Duration.ZERO) return
                    pauseTimer?.cancel()
                    pauseTimer = launch {
                        delay(pauseDuration)
                        if (autoInsertOnPause() && !finished.isCompleted) {
                            finishInternal(closeImmediately = true)
                        }
                    }
                }

                val text = engine.transcribe(audio).onEach { event ->
                    when (event) {
                        is EngineEvent.ActiveEngine -> {
                            activeMode = event.mode
                            listening {
                                it.copy(activeMode = event.mode, fellBackToLocal = event.fellBackToLocal)
                            }
                        }
                        is EngineEvent.Level -> {
                            val level = event.value
                            listening { it.copy(level = level) }
                            val speechThreshold = maxOf(MIN_SPEECH_LEVEL, ambientFloor + SPEECH_LEVEL_MARGIN)
                            if (level >= speechThreshold) {
                                if (hasRecognizedSpeech) scheduleAutoInsertPause()
                            } else {
                                ambientFloor += AMBIENT_EMA_ALPHA * (level - ambientFloor)
                            }
                        }
                        is EngineEvent.Partial -> {
                            val changed = event.text != lastPartial
                            lastPartial = event.text
                            listening {
                                it.copy(
                                    partialText = event.text,
                                    unstableTail = event.unstableTail,
                                    detectedLanguage = event.detectedLanguage ?: it.detectedLanguage,
                                )
                            }
                            if (event.text.isNotBlank() && changed) {
                                hasRecognizedSpeech = true
                                scheduleAutoInsertPause()
                            }
                        }
                        is EngineEvent.Phase -> {
                            pauseTimer?.cancel()
                            mutableState.value = DictationState.Finishing(event.phase, lastPartial)
                        }
                        is EngineEvent.Final -> {
                            pauseTimer?.cancel()
                        }
                    }
                }.filterIsInstance<EngineEvent.Final>().firstOrNull()?.text
                pauseTimer?.cancel()
                clock.cancel()
                text
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            return fail(failureOf(microphoneError, e))
        }
        if (finalText == null) return fail(Failure.EngineFailed)
        if (copyOnlyInsteadOfInsert && onCopyOnly != null) {
            if (finalText.isNotBlank()) {
                onFinalText(finalText, activeMode)
                onCopyOnly.invoke(finalText)
            }
            onInserted()
            mutableState.value = if (target == null) DictationState.Idle else DictationState.Ready
            return
        }
        mutableState.value = DictationState.Finishing(FinishingPhase.Inserting, finalText)
        val result = try {
            insertion.insert(field, finalText)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            InsertionResult.Failed
        }
        if (result != InsertionResult.Refused && finalText.isNotBlank()) {
            onFinalText(finalText, activeMode)
        }
        when (result) {
            InsertionResult.Inserted -> {
                onInserted()
                val showUndo = !closeImmediatelyAfterInsert &&
                    target == field &&
                    undoWindow > Duration.ZERO &&
                    finalText.isNotBlank() &&
                    insertion.canUndo()
                if (showUndo) {
                    mutableState.value = DictationState.Inserted(canUndo = true)
                    undoTimer?.cancel()
                    undoTimer = scope.launch {
                        delay(undoWindow)
                        if (mutableState.value is DictationState.Inserted) {
                            mutableState.value = if (target == null) DictationState.Idle else DictationState.Ready
                        }
                    }
                } else {
                    mutableState.value = if (target == null) DictationState.Idle else DictationState.Ready
                }
            }
            InsertionResult.Refused -> fail(Failure.InsertionRefused)
            InsertionResult.Failed -> fail(Failure.NotInserted)
        }
    }

    private fun failureOf(microphoneError: Throwable?, engineError: Throwable) = when {
        microphoneError is MicrophoneDeniedException -> Failure.MicrophoneMissing
        microphoneError != null -> Failure.MicrophoneFailed
        engineError is SpeechModelMissingException -> Failure.ModelMissing
        engineError is ApiKeyMissingException -> Failure.ApiKeyMissing
        engineError is ApiKeyInvalidException -> Failure.ApiKeyInvalid
        engineError is QuotaExceededException -> Failure.QuotaExceeded
        engineError is OfflineEngineException -> Failure.Offline
        else -> Failure.EngineFailed
    }

    private fun fail(reason: Failure) {
        mutableState.value = DictationState.Failed(reason)
    }

    private suspend fun tick() {
        while (true) {
            delay(1.seconds)
            listening { it.copy(elapsed = it.elapsed + 1.seconds) }
        }
    }

    private inline fun listening(update: (DictationState.Listening) -> DictationState.Listening) {
        mutableState.update { if (it is DictationState.Listening) update(it) else it }
    }

    companion object {
        val DEFAULT_PAUSE_DURATION: Duration = 1600.milliseconds
        private const val INITIAL_AMBIENT_FLOOR = 0.10f
        private const val MIN_SPEECH_LEVEL = 0.25f
        private const val SPEECH_LEVEL_MARGIN = 0.14f
        private const val AMBIENT_EMA_ALPHA = 0.08f
    }
}

private fun Flow<ShortArray>.until(finished: Deferred<Unit>): Flow<ShortArray> = channelFlow {
    if (finished.isCompleted) return@channelFlow
    val frames = launch { this@until.collect { send(it) } }
    finished.await()
    frames.cancel()
}
