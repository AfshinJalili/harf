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
    private val spokenLanguages: () -> List<DictationLanguage> = { DictationLanguage.DEFAULT_SPOKEN },
    private val wordList: () -> List<WordListEntry> = { emptyList() },
    private val tidyOptions: () -> TidyOptions = { TidyOptions() },
    private val beam: Int = AsrModelsHandle.DEFAULT_BEAM,
    private val computeContext: CoroutineContext = dedicatedAsrDispatcher,
    private val pinWorkerThread: Boolean = computeContext === dedicatedAsrDispatcher,
) : Engine {

    override fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent> = flow {
        var runtime = loadRuntime.load()
        if (pinWorkerThread && workerPinned.compareAndSet(false, true)) {
            runtime.pinFastCores()
        }

        val words = wordList()
        val contextBias = LocalWordListReplacer.contextBiasString(words)
        val committedPrefix = ArrayList<String>()

        fun joinWithPrefix(current: String): String =
            (committedPrefix + current).map(String::trim).filter(String::isNotEmpty).joinToString(" ")

        var currentSelectedLang = language()
        var asr = runtime.asr
        var lid = runtime.lid
        var allModelLangs = asr.languages.ifEmpty { listOf("en", "fa") }
        val preferredCodes = spokenLanguages().mapNotNull { it.tinyasrCode }
        var modelLangs = preferredCodes.filter { it in allModelLangs }.ifEmpty { allModelLangs }
        var requestedCode = currentSelectedLang.tinyasrCode?.takeIf { it in allModelLangs }
        var activeLangs = requestedCode ?: modelLangs.joinToString(",")
        var initialStart = requestedCode ?: modelLangs.first()

        emit(EngineEvent.ActiveEngine(DictationMode.Local))

        val transcript = TranscriptBuffer()
        transcript.reset(initialStart)

        var session: AsrSessionHandle? = null
        var pcmBuffer = PcmAccumulator()
        var lidEnabled = currentSelectedLang == DictationLanguage.Auto && lid != null && modelLangs.size > 1
        var allowedCsv = modelLangs.joinToString(",")
        var lidStep = 0
        var lidConfirmed = false
        var lidConfirmedLang: String? = null
        var lidLastCheckedSamples = 0

        try {
            session = openConfiguredSession(asr, activeLangs, initialStart, contextBias)
            audio.collect { chunk ->
                currentCoroutineContext().ensureActive()
                if (chunk.isEmpty()) return@collect

                // Forward-only mid-dictation language switch: preserve words spoken so far and
                // decode speech from this point onward with the newly selected language/model.
                val nextSelectedLang = language()
                if (nextSelectedLang != currentSelectedLang) {
                    session?.let { active ->
                        val flushed = active.finish()
                        transcript.apply(TinyAsrParser.parseEvents(flushed))
                        transcript.clearOpenPartial()
                        val committed = transcript.committedText()
                        if (committed.isNotEmpty()) committedPrefix.add(committed)
                        active.close()
                    }
                    session = null
                    currentSelectedLang = nextSelectedLang
                    runtime = loadRuntime.load()
                    asr = runtime.asr
                    lid = runtime.lid
                    allModelLangs = asr.languages.ifEmpty { listOf("en", "fa") }
                    modelLangs = preferredCodes.filter { it in allModelLangs }.ifEmpty { allModelLangs }
                    requestedCode = currentSelectedLang.tinyasrCode?.takeIf { it in allModelLangs }
                    activeLangs = requestedCode ?: modelLangs.joinToString(",")
                    initialStart = requestedCode ?: modelLangs.first()
                    transcript.reset(initialStart)
                    session = openConfiguredSession(asr, activeLangs, initialStart, contextBias)
                    pcmBuffer = PcmAccumulator()
                    lidEnabled = currentSelectedLang == DictationLanguage.Auto && lid != null && modelLangs.size > 1
                    allowedCsv = modelLangs.joinToString(",")
                    lidStep = 0
                    lidConfirmed = false
                    lidConfirmedLang = null
                    lidLastCheckedSamples = 0
                }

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
                                text = joinWithPrefix(transcript.fullText()),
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
                    val snapshotPcm = pcmBuffer.toShortArray()
                    val speech = SpeechActivity.extractSpeechOnly(snapshotPcm)
                    val speechMs = (speech.size * 1000L / SpeechActivity.SAMPLE_RATE).toInt()
                    val nextStepMs = SpeechActivity.LID_STEPS_MS.getOrNull(lidStep)
                    if (nextStepMs != null && speechMs >= nextStepMs) {
                        val probs = lid!!.predict(speech, speech.size, allowedCsv, exact = false)
                        while (lidStep < SpeechActivity.LID_STEPS_MS.size &&
                            SpeechActivity.LID_STEPS_MS[lidStep] <= speechMs
                        ) {
                            lidStep++
                        }
                        val verdict = probs?.let {
                            SpeechActivity.verdict(lid!!.languages, it, SpeechActivity.minConfidence(speechMs))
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
                                    session = null
                                    transcript.reset(verdict.language)
                                    val replayed = openConfiguredSession(asr, activeLangs, verdict.language, contextBias)
                                    session = replayed
                                    var pos = 0
                                    while (pos < snapshotPcm.size) {
                                        currentCoroutineContext().ensureActive()
                                        val n = min(MAX_CHUNK_SAMPLES, snapshotPcm.size - pos)
                                        val slice = snapshotPcm.copyOfRange(pos, pos + n)
                                        transcript.apply(TinyAsrParser.parseEvents(replayed.push(slice, n)))
                                        pos += n
                                    }
                                    emit(
                                        EngineEvent.Partial(
                                            text = joinWithPrefix(transcript.fullText()),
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
                    // Use Mode::Fast on mobile: Mode::Exact pads to 30 s (~2.4 s stall on 1 core)
                    // with minimal accuracy difference, matching desktop harf-core.
                    val probs = lid!!.predict(speech, speech.size, allowedCsv, exact = false)
                    val minP = min(0.60f, SpeechActivity.minConfidence(speechMs))
                    val verdict = probs?.let { SpeechActivity.verdict(lid!!.languages, it, minP) }
                    if (verdict != null && verdict.sure && verdict.language in modelLangs && activeLangs != verdict.language) {
                        session?.close()
                        session = null
                        val fileJson = asr.transcribeFile(fullPcm, fullPcm.size, verdict.language, beam, contextBias)
                        transcript.replaceWithWords(TinyAsrParser.parseFileChunks(fileJson), verdict.language)
                        usedOfflineReplay = true
                    }
                }
            }

            var preFinishFallback = ""
            if (!usedOfflineReplay) {
                val active = session
                session = null
                if (active != null) {
                    val finalJson = active.finish()
                    transcript.apply(TinyAsrParser.parseEvents(finalJson))
                    preFinishFallback = transcript.fullText().trim()
                    transcript.clearOpenPartial()
                }
            }

            var currentSegment = transcript.committedText().ifBlank { preFinishFallback }
            // Rescue pass: if real non-silent speech was captured yet the active session returned
            // nothing (e.g. LID locked onto the wrong language or streaming VAD missed a short turn),
            // retry full-context file transcription across all eligible model languages.
            if (currentSegment.isBlank() && fullPcm.isNotEmpty() && SpeechActivity.rmsLevel(fullPcm) >= RESCUE_MIN_RMS) {
                val rescueLangs = requestedCode ?: modelLangs.joinToString(",")
                val rescueJson = asr.transcribeFile(fullPcm, fullPcm.size, rescueLangs, beam, contextBias)
                val rescueWords = TinyAsrParser.parseFileChunks(rescueJson)
                if (rescueWords.isNotEmpty()) {
                    transcript.replaceWithWords(rescueWords, transcript.detectedLanguage)
                    currentSegment = transcript.committedText()
                }
            }

            val rawFinal = joinWithPrefix(currentSegment)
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

    private fun openConfiguredSession(
        asr: AsrModelsHandle,
        langs: String,
        startLang: String,
        contextBias: String?,
    ): AsrSessionHandle {
        val created = asr.openSession(
            langs = langs,
            startLang = startLang,
            beam = beam,
            lowCpu = true,
        )
        if (contextBias != null) {
            try {
                created.setContext(contextBias)
            } catch (t: Throwable) {
                created.close()
                throw t
            }
        }
        return created
    }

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
        const val RESCUE_MIN_RMS = 0.03f
        const val MAX_BUFFERED_SAMPLES = 16_000 * 180 // cap replay buffer at 3 minutes

        val workerPinned = AtomicBoolean(false)
        val dedicatedAsrDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "harf-asr").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
