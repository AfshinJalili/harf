package com.afshinjalili.harf.dictation

import android.text.InputType
import com.afshinjalili.harf.dictation.DictationState.Listening
import com.afshinjalili.harf.engine.ApiKeyInvalidException
import com.afshinjalili.harf.engine.ApiKeyMissingException
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.Engine
import com.afshinjalili.harf.engine.EngineEvent
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.engine.OfflineEngineException
import com.afshinjalili.harf.engine.QuotaExceededException
import com.afshinjalili.harf.engine.SpeechModelMissingException
import com.afshinjalili.harf.engine.StandInEngine
import com.afshinjalili.harf.insertion.Clipboard
import com.afshinjalili.harf.insertion.FieldKind
import com.afshinjalili.harf.insertion.FieldSnapshot
import com.afshinjalili.harf.insertion.Insertion
import com.afshinjalili.harf.insertion.TargetField
import com.afshinjalili.harf.microphone.Microphone
import com.afshinjalili.harf.microphone.MicrophoneDeniedException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DictationControllerTest {

    @Test
    fun `a focused Target field makes Harf ready, and losing it makes it idle`() = runTest {
        val dictation = dictation()
        assertEquals(DictationState.Idle, dictation.state.value)

        dictation.targetFound(FakeTargetField())
        assertEquals(DictationState.Ready, dictation.state.value)

        dictation.targetLost()
        assertEquals(DictationState.Idle, dictation.state.value)
    }

    @Test
    fun `a password, PIN or numeric password field never makes Harf ready`() = runTest {
        val sensitive = listOf(
            FakeTargetField(isPassword = true),
            FakeTargetField(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            FakeTargetField(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            FakeTargetField(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            FakeTargetField(inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD),
        )
        for (field in sensitive) {
            val dictation = dictation()
            dictation.targetFound(field)
            assertEquals("for $field", DictationState.Idle, dictation.state.value)
        }
    }

    @Test
    fun `tapping the Bubble starts listening, and the Partial text grows word by word`() = runTest {
        val microphone = FakeMicrophone()
        val dictation = dictation(microphone = microphone)
        dictation.targetFound(FakeTargetField())

        dictation.start()
        runCurrent()
        assertEquals(Listening("", Duration.ZERO), dictation.state.value)
        assertEquals(true, microphone.on)

        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(Listening("سلام", 1.seconds), dictation.state.value)

        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(Listening("سلام Harf", 2.seconds), dictation.state.value)
    }

    @Test
    fun `cancel discards the Dictation, turns the microphone off and leaves the field untouched`() = runTest {
        val microphone = FakeMicrophone()
        val field = FakeTargetField(text = "hello")
        val dictation = dictation(microphone = microphone)
        dictation.targetFound(field)
        dictation.start()
        advanceTimeBy(2.seconds)

        dictation.cancel()
        advanceTimeBy(10.seconds)

        assertEquals(DictationState.Ready, dictation.state.value)
        assertEquals(false, microphone.on)
        assertEquals("hello", field.text)
        assertEquals(0, field.writes)
    }

    @Test
    fun `Insert puts the Final text in once at the cursor, keeps the text, and leaves the clipboard as it was`() = runTest {
        val clipboard = FakeClipboard("copied earlier")
        val microphone = FakeMicrophone()
        val field = FakeTargetField(text = "Hi  there", selectionStart = 3, clipboard = clipboard)
        val dictation = dictation(microphone = microphone, clipboard = clipboard)
        dictation.targetFound(field)
        dictation.start()
        advanceTimeBy(1.seconds)

        dictation.finish()
        advanceTimeBy(10.seconds)

        assertEquals("Hi $FINAL there", field.text)
        assertEquals(3 + FINAL.length, field.selectionStart)
        assertEquals(3 + FINAL.length, field.selectionEnd)
        assertEquals(1, field.writes)
        assertEquals("copied earlier", clipboard.content)
        assertEquals(false, microphone.on)
        assertEquals(DictationState.Ready, dictation.state.value)
    }

    @Test
    fun `when set-text is refused or changes nothing, Insert pastes instead and restores the clipboard`() = runTest {
        for (setText in listOf(Answer.Refused, Answer.Ignored)) {
            val clipboard = FakeClipboard("copied earlier")
            val field = FakeTargetField(text = "Hi ", clipboard = clipboard, setText = setText)

            insertInto(field, clipboard)

            assertEquals("for $setText", "Hi $FINAL", field.text)
            assertEquals("for $setText", 3 + FINAL.length, field.selectionStart)
            assertEquals("for $setText", 1, field.writes)
            assertEquals("for $setText", "copied earlier", clipboard.content)
        }
    }

    @Test
    fun `when field exposes a hint without selection (like Telegram), Insert pastes without prepending hint text`() = runTest {
        val clipboard = FakeClipboard("copied earlier")
        val field = FakeTargetField(
            text = "Message",
            clipboard = clipboard,
            preferPaste = true,
            clearsHintOnPaste = true,
        )

        insertInto(field, clipboard)

        assertEquals(FINAL, field.text)
        assertEquals(1, field.writes)
        assertEquals("copied earlier", clipboard.content)
    }

    @Test
    fun `finishToClipboard copies final text without modifying the target field`() = runTest {
        val field = FakeTargetField(text = "existing")
        val copied = mutableListOf<String>()
        val dictation = DictationController(
            scope = backgroundScope,
            engine = StandInEngine(words = WORDS, pace = 1.seconds),
            microphone = FakeMicrophone(),
            insertion = Insertion(FakeClipboard()),
            onCopyOnly = { copied.add(it) },
        )
        dictation.targetFound(field)
        dictation.start()
        advanceTimeBy(1.seconds)

        dictation.finishToClipboard()
        advanceTimeBy(10.seconds)

        assertEquals(listOf(FINAL), copied)
        assertEquals("existing", field.text)
        assertEquals(0, field.writes)
        assertEquals(DictationState.Ready, dictation.state.value)
    }

    @Test
    fun `a field that turned sensitive is refused, with nothing written anywhere or recorded to history`() = runTest {
        val clipboard = FakeClipboard("copied earlier")
        val recorded = mutableListOf<String>()
        val field = FakeTargetField(text = "Hi ", clipboard = clipboard)
        val dictation = DictationController(
            scope = backgroundScope,
            engine = StandInEngine(words = WORDS, pace = 1.seconds),
            microphone = FakeMicrophone(),
            insertion = Insertion(clipboard),
            onFinalText = { text, _ -> recorded.add(text) },
        )
        dictation.targetFound(field)
        dictation.start()
        advanceTimeBy(1.seconds)

        field.isPassword = true
        dictation.finish()
        advanceTimeBy(10.seconds)

        assertEquals(DictationState.Failed(Failure.InsertionRefused), dictation.state.value)
        assertEquals("Hi ", field.text)
        assertEquals(0, field.writes)
        assertEquals("copied earlier", clipboard.content)
        assertEquals(emptyList<String>(), recorded)
    }

    @Test
    fun `undo insertion restores previous text and cursor`() = runTest {
        val field = FakeTargetField(text = "قبل از", selectionStart = 6, selectionEnd = 6)
        val dictation = DictationController(
            scope = backgroundScope,
            engine = StandInEngine(words = WORDS, pace = 1.seconds),
            microphone = FakeMicrophone(),
            insertion = Insertion(FakeClipboard()),
            undoWindow = 4.seconds,
        )
        dictation.targetFound(field)
        dictation.start()
        advanceTimeBy(1.seconds)
        dictation.finish()
        advanceTimeBy(1.seconds)

        assertEquals("قبل از$FINAL", field.text)
        assertEquals(DictationState.Inserted(canUndo = true), dictation.state.value)

        assertEquals(true, dictation.undoInsertion())
        assertEquals("قبل از", field.text)
        assertEquals(6, field.selectionStart)
        assertEquals(DictationState.Ready, dictation.state.value)
    }

    @Test
    fun `maps typed engine setup and auth exceptions to actionable failures`() = runTest {
        val cases = listOf(
            SpeechModelMissingException() to Failure.ModelMissing,
            ApiKeyMissingException() to Failure.ApiKeyMissing,
            ApiKeyInvalidException() to Failure.ApiKeyInvalid,
            QuotaExceededException() to Failure.QuotaExceeded,
            OfflineEngineException() to Failure.Offline,
        )
        for ((error, expected) in cases) {
            val failing = Engine { flow { throw error } }
            val dictation = dictation(engine = failing)
            dictation.targetFound(FakeTargetField())
            dictation.start()
            advanceTimeBy(1.seconds)
            assertEquals(DictationState.Failed(expected), dictation.state.value)
        }
    }

    @Test
    fun `without the microphone permission the Dictation fails with the microphone missing`() = runTest {
        val dictation = dictation(microphone = FakeMicrophone(denied = true))
        dictation.targetFound(FakeTargetField())

        dictation.start()
        runCurrent()

        assertEquals(DictationState.Failed(Failure.MicrophoneMissing), dictation.state.value)
    }

    @Test
    fun `auto-insert on pause finishes, inserts, and closes immediately without undo toast after silence`() = runTest {
        val field = FakeTargetField(text = "Hi ")
        val microphone = FakeMicrophone()
        val pausingEngine = Engine { audio ->
            flow {
                emit(EngineEvent.ActiveEngine(DictationMode.Local))
                var chunks = 0
                audio.collect {
                    chunks++
                    when (chunks) {
                        1 -> {
                            emit(EngineEvent.Level(0.75f))
                            emit(EngineEvent.Partial("سلام"))
                        }
                        2 -> {
                            emit(EngineEvent.Level(0.70f))
                            emit(EngineEvent.Partial("سلام دنیا"))
                        }
                        else -> emit(EngineEvent.Level(0.05f))
                    }
                }
                emit(EngineEvent.Final("سلام دنیا"))
            }
        }
        val dictation = DictationController(
            scope = backgroundScope,
            engine = pausingEngine,
            microphone = microphone,
            insertion = Insertion(FakeClipboard()),
            undoWindow = 4.seconds,
            autoInsertOnPause = { true },
            pauseDuration = 1500.milliseconds,
        )
        dictation.targetFound(field)
        dictation.start()

        advanceTimeBy(1200.milliseconds)
        runCurrent()
        assertEquals(true, dictation.state.value is Listening)
        assertEquals(0, field.writes)

        advanceTimeBy(800.milliseconds)
        runCurrent()
        assertEquals("Hi سلام دنیا", field.text)
        assertEquals(1, field.writes)
        assertEquals(false, microphone.on)
        assertEquals(DictationState.Ready, dictation.state.value)
    }

    @Test
    fun `claiming exclusive dictation waits for the previous host microphone to stop`() = runTest {
        val sharedMic = FakeMicrophone(stopTakes = 150.milliseconds)
        var activeOwner: Any? = null
        var activeCancel: (() -> kotlinx.coroutines.Job?)? = null
        fun claim(owner: DictationController, cancel: () -> kotlinx.coroutines.Job?): kotlinx.coroutines.Job? {
            val prevOwner = activeOwner
            val prevCancel = activeCancel
            activeOwner = owner
            activeCancel = cancel
            return if (prevOwner != null && prevOwner !== owner) prevCancel?.invoke() else null
        }

        val hostA = DictationController(
            scope = backgroundScope,
            engine = StandInEngine(words = WORDS, pace = 1.seconds),
            microphone = sharedMic,
            insertion = Insertion(FakeClipboard()),
            onClaimExclusive = ::claim,
        )
        val hostB = DictationController(
            scope = backgroundScope,
            engine = StandInEngine(words = WORDS, pace = 1.seconds),
            microphone = sharedMic,
            insertion = Insertion(FakeClipboard()),
            onClaimExclusive = ::claim,
        )
        hostA.targetFound(FakeTargetField())
        hostB.targetFound(FakeTargetField())

        hostA.start()
        advanceTimeBy(500.milliseconds)
        runCurrent()
        assertEquals(true, sharedMic.on)

        hostB.start()
        advanceTimeBy(500.milliseconds)
        runCurrent()

        assertEquals(false, sharedMic.overlapped)
        assertEquals(DictationState.Ready, hostA.state.value)
        assertEquals(true, hostB.state.value is Listening)
    }

    private fun TestScope.insertInto(field: FakeTargetField, clipboard: FakeClipboard): DictationController {
        val dictation = dictation(clipboard = clipboard)
        dictation.targetFound(field)
        dictation.start()
        advanceTimeBy(1.seconds)
        dictation.finish()
        advanceTimeBy(10.seconds)
        return dictation
    }

    private fun TestScope.dictation(
        engine: Engine = StandInEngine(words = WORDS, pace = 1.seconds),
        microphone: Microphone = FakeMicrophone(),
        clipboard: Clipboard = FakeClipboard(),
    ) = DictationController(backgroundScope, engine, microphone, Insertion(clipboard))

    private companion object {
        val WORDS = listOf("سلام", "Harf", "می‌نویسد")
        val FINAL = WORDS.joinToString(" ")
    }
}

class FakeTargetField(
    var text: String = "",
    var selectionStart: Int = text.length,
    var selectionEnd: Int = selectionStart,
    var isPassword: Boolean = false,
    val inputType: Int = InputType.TYPE_CLASS_TEXT,
    private val clipboard: FakeClipboard? = null,
    private val paste: Answer = Answer.Works,
    private val setText: Answer = Answer.Works,
    private val vanishesOnWrite: Boolean = false,
    private var preferPaste: Boolean = false,
    private val clearsHintOnPaste: Boolean = false,
) : TargetField {
    var writes = 0
        private set
    private var gone = false

    override fun kind() = if (gone) null else FieldKind(isPassword, inputType)
    override fun read() = kind()?.let { FieldSnapshot(text, selectionStart, selectionEnd, it, preferPaste = preferPaste) }

    override fun paste(): Boolean {
        val clip = clipboard?.content
        if (!accepts(paste) || clip == null) return false
        if (paste == Answer.Ignored) return true
        if (clearsHintOnPaste && preferPaste) {
            preferPaste = false
            write(clip)
            setCursor(clip.length)
        } else {
            write(text.substring(0, selectionStart) + clip + text.substring(selectionEnd))
            setCursor(selectionStart + clip.length)
        }
        return true
    }

    override fun setText(text: String): Boolean {
        if (!accepts(setText)) return false
        if (setText == Answer.Ignored) return true
        write(text)
        return true
    }

    override fun setCursor(cursor: Int): Boolean {
        if (gone) return false
        selectionStart = cursor
        selectionEnd = cursor
        return true
    }

    private fun accepts(answer: Answer): Boolean {
        if (answer == Answer.Throws) error("The app's field broke")
        return answer != Answer.Refused && !gone
    }

    private fun write(newText: String) {
        text = newText
        selectionStart = minOf(selectionStart, newText.length)
        selectionEnd = minOf(selectionEnd, newText.length)
        writes++
        if (vanishesOnWrite) gone = true
    }
}

enum class Answer { Works, Refused, Ignored, Throws }

class FakeClipboard(var content: String? = "copied earlier") : Clipboard {
    var writes = 0
        private set

    override fun replaceWith(text: String): () -> Unit {
        writes++
        val previous = content
        content = text
        return { content = previous }
    }
}

class FakeMicrophone(
    private val denied: Boolean = false,
    private val failAfter: Duration? = null,
    private val timesOut: Boolean = false,
    private val stopTakes: Duration = Duration.ZERO,
) : Microphone {
    var on = false
        private set
    var overlapped = false
        private set

    override fun frames() = flow {
        if (denied) throw MicrophoneDeniedException()
        if (timesOut) throw CancellationException("The microphone did not start in time")
        if (on) overlapped = true
        on = true
        try {
            var elapsed = Duration.ZERO
            while (true) {
                if (failAfter != null && elapsed >= failAfter) error("The microphone stopped")
                emit(ShortArray(FRAME))
                delay(100.milliseconds)
                elapsed += 100.milliseconds
            }
        } finally {
            withContext(NonCancellable) { delay(stopTakes) }
            on = false
        }
    }

    private companion object {
        const val FRAME = 1600
    }
}
