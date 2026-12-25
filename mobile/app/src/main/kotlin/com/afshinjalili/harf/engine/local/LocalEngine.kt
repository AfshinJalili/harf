package com.afshinjalili.harf.engine.local

import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.Engine
import com.afshinjalili.harf.engine.EngineEvent
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.text.HarfTidy
import com.afshinjalili.harf.text.TidyOptions
import com.afshinjalili.harf.wordlist.LocalWordListReplacer
import com.afshinjalili.harf.wordlist.WordListEntry
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.math.min
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * The Local engine: runs tinyasr + tinylid entirely on the phone. Audio never leaves the device.
 * Uses a dedicated worker thread pinned to big cores, progressive language identification in
 * [DictationLanguage.Auto] mode with full-clip replay on language lock, Word list context biasing
 * inside tinyasr's beam search, full-context Second pass, and Harf's local Persian/English tidying.
 */
class LocalEngine(
    private val loadRuntime: LocalRuntimeLoader,
    private val language: () -> DictationLanguage = { DictationLanguage.Auto },
    private val wordList: () -> List<WordListEntry> = { emptyList() },
    private val tidyOptions: () -> TidyOptions = { TidyOptions() },
    private val beam: Int = AsrModelsHandle.DEFAULT_BEAM,
    private val computeContext: CoroutineContext = dedicatedAsrDispatcher,
    private val pinWorkerThread: Boolean = computeContext === dedicatedAsrDispatcher,
) : Engine {

    override fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent> = flow {
        val runtime = loadRuntime.load()
        if (pinWorkerThread && workerPinned.compareAndSet(false, true)) {
            runtime.pinFastCores()
        }

        val asr = runtime.asr
        val lid = runtime.lid
        val selectedLang = language()
        val words = wordList()
        val contextBias = LocalWordListReplacer.contextBiasString(words)
        val modelLangs = asr.languages.ifEmpty { listOf("en", "fa") }
        val requestedCode = selectedLang.tinyasrCode?.takeIf { it in modelLangs }
        val initialLangs = requestedCode ?: modelLangs.joinToString(",")
        val initialStart = requestedCode ?: modelLangs.first()

        emit(EngineEvent.ActiveEngine(DictationMode.Local))

        val transcript = TranscriptBuffer()
        transcript.reset(initialStart)

        var activeLangs = initialLangs
        var session: AsrSessionHandle? = asr.openSession(
            langs = activeLangs,
            startLang = initialStart,
            beam = beam,
            lowCpu = false,
        ).also {
            if (contextBias != null) it.setContext(contextBias)
        }

        val pcmBuffer = PcmAccumulator()
        val lidEnabled = selectedLang == DictationLanguage.Auto && lid != null && modelLangs.size > 1
        val allowedCsv = modelLangs.joinToString(",")
        var lidStep = 0
        var lidConfirmed = false
        var lidConfirmedLang: String? = null
        var lidLastCheckedSamples = 0

        try {
            audio.collect { chunk ->
                currentCoroutineContext().ensureActive()
                if (chunk.isEmpty()) return@collect

                emit(EngineEvent.Level(SpeechActivity.rmsLevel(chunk)))
                pcmBuffer.append(chunk)

                var offset = 0
                while (offset < chunk.size) {
                    val sliceSize = min(MAX_CHUNK_SAMPLES, chunk.size - offset)
                    val slice = if (offset == 0 && sliceSize == chunk.size) {
                        chunk
                    } else {
                        chunk.copyOfRange(offset, offset + sliceSize)
                    }
                    val raw = session!!.push(slice, slice.size)
                    if (transcript.apply(TinyAsrParser.parseEvents(raw))) {
                        emit(
                            EngineEvent.Partial(
                                text = transcript.fullText(),
                                unstableTail = transcript.unstableTail(),
                                detectedLanguage = transcript.detectedLanguage,
                            ),
                        )
                    }
                    offset += sliceSize
                }

                // Progressive spoken language identification.
                if (lidEnabled &&
                    lidStep < SpeechActivity.LID_STEPS_MS.size &&
                    !pcmBuffer.truncated &&
                    pcmBuffer.totalSamples - lidLastCheckedSamples >= LID_CHECK_INTERVAL_SAMPLES
                ) {
                    lidLastCheckedSamples = pcmBuffer.totalSamples
                    val speech = SpeechActivity.extractSpeechOnly(pcmBuffer.toShortArray())
                    val speechMs = (speech.size * 1000L / SpeechActivity.SAMPLE_RATE).toInt()
                    val nextStepMs = SpeechActivity.LID_STEPS_MS.getOrNull(lidStep)
                    if (nextStepMs != null && speechMs >= nextStepMs) {
                        val probs = lid.predict(speech, speech.size, allowedCsv, exact = false)
                        while (lidStep < SpeechActivity.LID_STEPS_MS.size &&
                            SpeechActivity.LID_STEPS_MS[lidStep] <= speechMs
                        ) {
                            lidStep++
                        }
                        val verdict = probs?.let {
                            SpeechActivity.verdict(lid.languages, it, SpeechActivity.minConfidence(speechMs))
                        }
                        if (verdict != null && verdict.sure && verdict.language in modelLangs) {
                            val blockedSwitch = lidConfirmed &&
                                verdict.language != lidConfirmedLang &&
                                verdict.confidence < SpeechActivity.SWITCH_CONFIRMED_CONFIDENCE
                            if (!blockedSwitch) {
                                lidConfirmed = true
                                lidConfirmedLang = verdict.language
                                if (activeLangs != verdict.language) {
                                    activeLangs = verdict.language
                                    session?.close()
                                    transcript.reset(verdict.language)
                                    val replayed = asr.openSession(
                                        langs = activeLangs,
                                        startLang = verdict.language,
                                        beam = beam,
                                        lowCpu = false,
                                    ).also {
                                        if (contextBias != null) it.setContext(contextBias)
                                    }
                                    session = replayed
                                    val fullPcm = pcmBuffer.toShortArray()
                                    var pos = 0
                                    while (pos < fullPcm.size) {
                                        currentCoroutineContext().ensureActive()
                                        val n = min(MAX_CHUNK_SAMPLES, fullPcm.size - pos)
                                        val slice = fullPcm.copyOfRange(pos, pos + n)
                                        transcript.apply(TinyAsrParser.parseEvents(replayed.push(slice, n)))
                                        pos += n
                                    }
                                    emit(
                                        EngineEvent.Partial(
                                            text = transcript.fullText(),
                                            unstableTail = transcript.unstableTail(),
                                            detectedLanguage = transcript.detectedLanguage,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Audio stream completed: run the Second pass (full-context beam decode).
            emit(EngineEvent.Phase(FinishingPhase.SecondPass))

            val fullPcm = pcmBuffer.toShortArray()
            var usedOfflineReplay = false
            if (lidEnabled && !lidConfirmed && !pcmBuffer.truncated && fullPcm.isNotEmpty()) {
                val speech = SpeechActivity.extractSpeechOnly(fullPcm)
                val speechMs = (speech.size * 1000L / SpeechActivity.SAMPLE_RATE).toInt()
                if (speechMs >= FINAL_LID_MIN_SPEECH_MS) {
                    val probs = lid.predict(speech, speech.size, allowedCsv, exact = true)
                    val minP = min(0.60f, SpeechActivity.minConfidence(speechMs))
                    val verdict = probs?.let { SpeechActivity.verdict(lid.languages, it, minP) }
                    if (verdict != null && verdict.sure && verdict.language in modelLangs && activeLangs != verdict.language) {
                        session?.close()
                        session = null
                        val fileJson = asr.transcribeFile(fullPcm, fullPcm.size, verdict.language, beam, contextBias)
                        transcript.replaceWithWords(TinyAsrParser.parseFileChunks(fileJson), verdict.language)
                        usedOfflineReplay = true
                    }
                }
            }

            if (!usedOfflineReplay) {
                val active = session
                session = null
                if (active != null) {
                    val finalJson = active.finish()
                    transcript.apply(TinyAsrParser.parseEvents(finalJson))
                    transcript.clearOpenPartial()
                }
            }

            val rawFinal = transcript.committedText()
            val finalText = HarfTidy.tidy(
                text = rawFinal,
                options = tidyOptions(),
                wordList = words,
                cleanedByOnline = false,
            )
            emit(EngineEvent.Final(finalText))
        } finally {
            session?.close()
        }
    }.flowOn(computeContext)

    private class PcmAccumulator {
        private val chunks = ArrayList<ShortArray>()
        var totalSamples: Int = 0
            private set
        var truncated: Boolean = false
            private set

        fun append(chunk: ShortArray) {
            if (totalSamples >= MAX_BUFFERED_SAMPLES) {
                truncated = true
                return
            }
            val remaining = MAX_BUFFERED_SAMPLES - totalSamples
            val keep = min(chunk.size, remaining)
            if (keep < chunk.size) truncated = true
            chunks.add(if (keep == chunk.size) chunk.copyOf() else chunk.copyOf(keep))
            totalSamples += keep
        }

        fun toShortArray(): ShortArray {
            val out = ShortArray(totalSamples)
            var offset = 0
            for (chunk in chunks) {
                chunk.copyInto(out, destinationOffset = offset)
                offset += chunk.size
            }
            return out
        }
    }

    private companion object {
        const val MAX_CHUNK_SAMPLES = 5_120 // 320 ms at 16 kHz
        const val LID_CHECK_INTERVAL_SAMPLES = 8_000 // 0.5 s at 16 kHz
        const val FINAL_LID_MIN_SPEECH_MS = 500
        const val MAX_BUFFERED_SAMPLES = 16_000 * 180 // cap replay buffer at 3 minutes

        val workerPinned = AtomicBoolean(false)
        val dedicatedAsrDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "harf-asr").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
