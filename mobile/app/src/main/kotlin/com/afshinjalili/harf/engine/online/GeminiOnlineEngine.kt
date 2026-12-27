package com.afshinjalili.harf.engine.online

import com.afshinjalili.harf.engine.ApiKeyInvalidException
import com.afshinjalili.harf.engine.ApiKeyMissingException
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.Engine
import com.afshinjalili.harf.engine.EngineEvent
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.engine.QuotaExceededException
import com.afshinjalili.harf.engine.local.SpeechActivity
import com.afshinjalili.harf.text.HarfTidy
import com.afshinjalili.harf.text.TidyOptions
import com.afshinjalili.harf.wordlist.WordListEntry
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * Harf's Online engine: streams 16 kHz PCM over WebSocket to Gemini live transcription
 * (`gemini-transcribe-live-1`) with custom vocabulary from the user's Word list, falls back to
 * batch WAV transcription if the live session fails despite captured speech, runs hedged Cleanup,
 * and applies digit preference cleanly.
 */
class GeminiOnlineEngine(
    private val apiKeyProvider: () -> String?,
    private val language: () -> DictationLanguage = { DictationLanguage.Auto },
    private val spokenLanguages: () -> List<DictationLanguage> = { DictationLanguage.DEFAULT_SPOKEN },
    private val cleanupEnabled: () -> Boolean = { true },
    private val wordList: () -> List<WordListEntry> = { emptyList() },
    private val tidyOptions: () -> TidyOptions = { TidyOptions() },
    private val client: OkHttpClient = defaultClient(),
    private val restClient: GeminiRestClient = GeminiRestClient(client),
    private val wsBaseUrl: String = DEFAULT_WS_BASE_URL,
    private val liveModel: String = GeminiRestClient.DEFAULT_LIVE_MODEL,
) : Engine {

    private val json = Json { ignoreUnknownKeys = true }
    private val wsClient: OkHttpClient = client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(WS_PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
        .build()

    override fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent> = channelFlow {
        val key = apiKeyProvider()?.trim().orEmpty()
        if (key.isEmpty()) throw ApiKeyMissingException()

        send(EngineEvent.ActiveEngine(DictationMode.Online))

        var selectedLang = language()
        val enabledSpoken = DictationLanguage.normalizeSpoken(spokenLanguages())
        val words = wordList()
        val customVocab = words.map { it.written.trim() }.filter(String::isNotEmpty).distinct()
        val session = LiveSession(
            wsUrl = "$wsBaseUrl?key=${URLEncoder.encode(key, StandardCharsets.UTF_8.name())}",
            apiKeyHeader = key,
            model = liveModel,
            initialLanguageHints = DictationLanguage.effectiveBcp47Hints(selectedLang, enabledSpoken),
            customVocabulary = customVocab,
        )
        session.connect()

        val partialForwarder = launch {
            for (partial in session.partials) {
                send(partial)
            }
        }

        val filter = HighPassFilter90Hz()
        val keptPcm = ByteArrayOutputStream()
        var carry = ByteArray(0)
        var peak = 0

        try {
            audio.collect { chunk ->
                currentCoroutineContext().ensureActive()
                if (chunk.isEmpty()) return@collect

                val nextLang = language()
                if (nextLang != selectedLang) {
                    selectedLang = nextLang
                    session.switchLanguageHints(DictationLanguage.effectiveBcp47Hints(nextLang, enabledSpoken))
                }

                val filtered = filter.process(chunk)
                var chunkPeak = 0
                for (s in filtered) {
                    val a = abs(s.toInt())
                    if (a > chunkPeak) chunkPeak = a
                }
                if (chunkPeak > peak) peak = chunkPeak
                val hasSpeech = chunkPeak >= SPEECH_PEAK_THRESHOLD
                send(EngineEvent.Level(SpeechActivity.rmsLevel(filtered)))

                val bytes = PcmEncoding.toLittleEndianBytes(filtered)
                if (keptPcm.size() < MAX_FALLBACK_PCM_BYTES) {
                    keptPcm.write(bytes)
                }

                carry = if (carry.isEmpty()) bytes else carry + bytes
                var offset = 0
                while (carry.size - offset >= PCM_FRAME_BYTES) {
                    val frame = if (offset == 0 && carry.size == PCM_FRAME_BYTES) {
                        carry
                    } else {
                        carry.copyOfRange(offset, offset + PCM_FRAME_BYTES)
                    }
                    session.sendPcm(frame, hasSpeech)
                    offset += PCM_FRAME_BYTES
                }
                carry = when {
                    offset == 0 -> carry
                    offset == carry.size -> ByteArray(0)
                    else -> carry.copyOfRange(offset, carry.size)
                }
            }

            if (carry.isNotEmpty()) {
                session.sendPcm(carry, hasSpeech = false)
                carry = ByteArray(0)
            }

            val doCleanup = cleanupEnabled()
            val liveResult = try {
                session.finish()
            } catch (ce: CancellationException) {
                throw ce
            } catch (auth: ApiKeyInvalidException) {
                throw auth
            } catch (quota: QuotaExceededException) {
                throw quota
            } catch (_: IOException) {
                LiveFinishResult(text = "", incomplete = true)
            }
            partialForwarder.cancel()

            var finalText = liveResult.text.trim()
            var usedBatch = false
            val needsBatch = (finalText.isEmpty() || liveResult.incomplete) &&
                peak >= SPEECH_PEAK_THRESHOLD &&
                keptPcm.size() >= MIN_FALLBACK_PCM_BYTES
            if (needsBatch) {
                send(EngineEvent.Phase(if (doCleanup) FinishingPhase.Cleanup else FinishingPhase.Inserting))
                val wav = PcmEncoding.toWav(keptPcm.toByteArray())
                val batchText = try {
                    restClient.transcribeBatchWav(wav, key, selectedLang, doCleanup, words, enabledSpoken).trim()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (auth: ApiKeyInvalidException) {
                    throw auth
                } catch (quota: QuotaExceededException) {
                    if (finalText.isEmpty()) throw quota else ""
                } catch (io: IOException) {
                    if (finalText.isEmpty()) throw io else ""
                }
                if (batchText.isNotEmpty()) {
                    finalText = batchText
                    usedBatch = true
                }
            }

            if (finalText.isNotEmpty() && doCleanup && !usedBatch) {
                send(EngineEvent.Phase(FinishingPhase.Cleanup))
                finalText = restClient.cleanup(finalText, key, words)
            }

            if (finalText.isEmpty() && session.failureReason != null) {
                throw classifyFailure(session.failureReason!!)
            }

            val polished = if (finalText.isNotEmpty()) {
                HarfTidy.tidy(
                    text = finalText,
                    options = tidyOptions(),
                    wordList = words,
                    cleanedByOnline = doCleanup,
                )
            } else {
                ""
            }

            send(EngineEvent.Final(polished))
        } finally {
            partialForwarder.cancel()
            session.close()
        }
    }.flowOn(Dispatchers.IO)

    private fun classifyFailure(reason: String): Exception {
        val lower = reason.lowercase()
        return when {
            "401" in lower || "403" in lower || "api key" in lower || "1007" in lower && "key" in lower ->
                ApiKeyInvalidException()
            "429" in lower || "quota" in lower || "exceeded" in lower ->
                QuotaExceededException()
            else -> IOException(reason)
        }
    }

    private fun isFatalFailure(reason: String): Boolean {
        val err = classifyFailure(reason)
        return err is ApiKeyInvalidException || err is QuotaExceededException
    }

    private data class LiveFinishResult(val text: String, val incomplete: Boolean)

    private inner class LiveSession(
        private val wsUrl: String,
        private val apiKeyHeader: String,
        private val model: String,
        initialLanguageHints: List<String>,
        private val customVocabulary: List<String>,
    ) {
        val partials = Channel<EngineEvent.Partial>(Channel.CONFLATED)

        private val lock = Any()
        private var languageHints: List<String> = initialLanguageHints
        private var ws: WebSocket? = null
        private var socketGeneration = 0L
        private var closedGeneration = 0L
        private var closed = false
        private val pendingMessages = ArrayDeque<String>()
        private var ready = false
        private var readyAtMs = 0L
        private val segments = ArrayList<String>()
        private var interim = ""
        private var activeVoice = false
        private var sawVoiceActivity = false
        private var lastMsgAtMs = 0L
        private var lastTranscriptAtMs = 0L
        private var lastSpeechPcmAtMs = 0L
        private var endAtMs = 0L
        private var settledAfterEnd = false
        private var transcriptAfterEnd = false
        private var brokenBeforeEnd = false
        private var hadMidSessionDisconnect = false
        private var reconnectAttempts = 0

        @Volatile
        var failureReason: String? = null
            private set

        private fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

        fun connect() {
            val gen = synchronized(lock) {
                if (closed) return
                ++socketGeneration
            }
            connectWithGeneration(gen)
        }

        private fun connectWithGeneration(gen: Long) {
            val req = Request.Builder()
                .url(wsUrl)
                .header("x-goog-api-key", apiKeyHeader)
                .build()
            val created = wsClient.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        val hintsSnapshot = synchronized(lock) {
                            if (closed || gen != socketGeneration) {
                                null
                            } else {
                                ws = webSocket
                                languageHints
                            }
                        }
                        if (hintsSnapshot == null) {
                            webSocket.cancel()
                            return
                        }
                        val setup = buildJsonObject {
                            put(
                                "setup",
                                buildJsonObject {
                                    put("model", "models/$model")
                                    put(
                                        "inputAudioTranscription",
                                        buildJsonObject {
                                            put(
                                                "languageCodes",
                                                buildJsonArray { hintsSnapshot.forEach { add(JsonPrimitive(it)) } },
                                            )
                                            if (customVocabulary.isNotEmpty()) {
                                                put(
                                                    "customVocabulary",
                                                    buildJsonArray { customVocabulary.forEach { add(JsonPrimitive(it)) } },
                                                )
                                            }
                                        },
                                    )
                                },
                            )
                        }
                        if (!webSocket.send(setup.toString())) {
                            onSocketLost(gen, "setup send failed", isNormalClose = false)
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        handleMessage(gen, webSocket, text)
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        handleMessage(gen, webSocket, bytes.utf8())
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        runCatching { webSocket.close(code, reason) }
                        val detail = reason.take(120).trim()
                        val msg = if (detail.isNotEmpty()) "closed ($code: $detail)" else "closed ($code)"
                        onSocketLost(gen, msg, isNormalClose = code == 1000)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val safeCode = response?.code?.let { "HTTP $it" } ?: t.javaClass.simpleName
                        onSocketLost(gen, "connection failed ($safeCode)", isNormalClose = false)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        val detail = reason.take(120).trim()
                        val msg = if (detail.isNotEmpty()) "closed ($code: $detail)" else "closed ($code)"
                        onSocketLost(gen, msg, isNormalClose = code == 1000)
                    }
                },
            )
            val shouldCancel = synchronized(lock) {
                if (closed || gen != socketGeneration) {
                    true
                } else {
                    if (ws == null) ws = created
                    false
                }
            }
            if (shouldCancel) created.cancel()
        }

        fun switchLanguageHints(newHints: List<String>) {
            val (oldSocket, nextGen) = synchronized(lock) {
                if (closed || endAtMs > 0L || newHints == languageHints) return
                languageHints = newHints
                if (interim.isNotBlank()) {
                    segments.add(interim.trim())
                    interim = ""
                }
                ready = false
                activeVoice = false
                val prev = ws.also { ws = null }
                prev to ++socketGeneration
            }
            oldSocket?.let {
                runCatching { it.close(1000, "lang switch") }
            }
            connectWithGeneration(nextGen)
        }

        private fun onSocketLost(gen: Long, reason: String, isNormalClose: Boolean) {
            var reconnectGen = 0L
            synchronized(lock) {
                if (closed || gen != socketGeneration || gen <= closedGeneration) return
                closedGeneration = gen
                ws = null
                ready = false
                if (endAtMs == 0L) {
                    // Socket ended while the user was still speaking: never silently drop the rest.
                    brokenBeforeEnd = true
                    hadMidSessionDisconnect = true
                    activeVoice = false
                    if (interim.isNotBlank()) {
                        segments.add(interim.trim())
                        interim = ""
                    }
                    if (!isFatalFailure(reason) && reconnectAttempts < MAX_RECONNECTS) {
                        reconnectAttempts++
                        reconnectGen = ++socketGeneration
                    } else if (failureReason == null) {
                        failureReason = reason
                    }
                } else if (!isNormalClose && failureReason == null) {
                    failureReason = reason
                }
            }
            if (reconnectGen > 0L) {
                connectWithGeneration(reconnectGen)
            }
        }

        fun sendPcm(pcmBytes: ByteArray, hasSpeech: Boolean) {
            val b64 = Base64.getEncoder().encodeToString(pcmBytes)
            val payload = """{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":"$b64"}}}"""

            var failedGen = 0L
            synchronized(lock) {
                if (closed) return
                if (hasSpeech) lastSpeechPcmAtMs = monotonicMillis()
                val activeWs = ws
                if (ready && activeWs != null) {
                    if (!activeWs.send(payload)) {
                        enqueuePendingLocked(payload)
                        failedGen = socketGeneration
                    }
                } else {
                    enqueuePendingLocked(payload)
                }
            }
            if (failedGen > 0L) onSocketLost(failedGen, "send failed", isNormalClose = false)
        }

        private fun enqueuePendingLocked(payload: String) {
            if (pendingMessages.size >= MAX_PENDING_FRAMES) {
                pendingMessages.removeFirst()
            }
            pendingMessages.addLast(payload)
        }

        suspend fun finish(): LiveFinishResult {
            val startedMs = monotonicMillis()
            var graceMs = 700L
            while (true) {
                currentCoroutineContext().ensureActive()
                val now = monotonicMillis()
                val decision: FinishCheck = synchronized(lock) {
                    if (closed) {
                        FinishCheck.Done(joinedLocked(), failureReason, incomplete = computeIncompleteLocked())
                    } else if (endAtMs == 0L) {
                        val activeWs = ws
                        if (ready && activeWs != null) {
                            var sendOk = true
                            while (sendOk && pendingMessages.isNotEmpty()) {
                                sendOk = activeWs.send(pendingMessages.removeFirst())
                            }
                            if (sendOk) {
                                sendOk = activeWs.send("""{"realtimeInput":{"audioStreamEnd":true}}""")
                            }
                            if (!sendOk) {
                                brokenBeforeEnd = true
                                FinishCheck.Done(joinedLocked(), failureReason ?: "send failed", incomplete = true)
                            } else {
                                endAtMs = now
                                graceMs = when {
                                    endAtMs - readyAtMs < 2_000L -> 1_500L
                                    lastSpeechPcmAtMs > 0L && lastSpeechPcmAtMs > lastTranscriptAtMs + 400L -> 2_000L
                                    else -> 700L
                                }
                                FinishCheck.Wait
                            }
                        } else if (hadMidSessionDisconnect || failureReason != null || now - startedMs > CONNECT_TIMEOUT_MS) {
                            FinishCheck.Done(
                                joinedLocked(),
                                failureReason ?: if (hadMidSessionDisconnect) null else "could not connect",
                                incomplete = true,
                            )
                        } else {
                            FinishCheck.Wait
                        }
                    } else {
                        val text = joinedLocked()
                        val settled = interim.isEmpty() && !activeVoice
                        val quietSince = maxOf(endAtMs, lastMsgAtMs)
                        when {
                            failureReason != null ->
                                FinishCheck.Done(text, failureReason, incomplete = computeIncompleteLocked() || !settled)
                            settled && settledAfterEnd && graceMs < 1_500L && now - lastMsgAtMs > 150L ->
                                FinishCheck.Done(text, null, incomplete = computeIncompleteLocked())
                            settled && now - quietSince > graceMs &&
                                (text.isNotEmpty() || !sawVoiceActivity || now - endAtMs > 6_000L) ->
                                FinishCheck.Done(text, null, incomplete = computeIncompleteLocked())
                            text.isNotEmpty() && now - quietSince > 2_500L ->
                                FinishCheck.Done(text, null, incomplete = computeIncompleteLocked())
                            now - endAtMs > FINISH_TIMEOUT_MS ->
                                FinishCheck.Done(text, "transcription timed out", incomplete = true)
                            else -> FinishCheck.Wait
                        }
                    }
                }
                when (decision) {
                    FinishCheck.Wait -> delay(25L)
                    is FinishCheck.Done -> {
                        if (decision.error != null && isFatalFailure(decision.error)) {
                            throw classifyFailure(decision.error)
                        }
                        if (decision.text.isNotEmpty()) {
                            return LiveFinishResult(decision.text, incomplete = decision.incomplete)
                        }
                        if (decision.error != null) throw classifyFailure(decision.error)
                        return LiveFinishResult("", incomplete = decision.incomplete)
                    }
                }
            }
        }

        private fun computeIncompleteLocked(): Boolean {
            if (brokenBeforeEnd || hadMidSessionDisconnect) return true
            return lastSpeechPcmAtMs > 0L &&
                !transcriptAfterEnd &&
                (lastTranscriptAtMs == 0L || lastSpeechPcmAtMs - lastTranscriptAtMs > MISSED_SPEECH_TAIL_MS)
        }

        fun close() {
            partials.close()
            val toClose = synchronized(lock) {
                closed = true
                pendingMessages.clear()
                ws.also { ws = null }
            }
            if (toClose != null) {
                val graceful = runCatching { toClose.close(1000, "done") }.getOrDefault(false)
                if (!graceful) toClose.cancel()
            }
        }

        private fun handleMessage(gen: Long, webSocket: WebSocket, raw: String) {
            val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return
            val now = monotonicMillis()
            var emitPartial: EngineEvent.Partial? = null
            var cancelStaleSocket = false
            var flushFailed = false

            synchronized(lock) {
                if (closed || gen != socketGeneration) {
                    cancelStaleSocket = true
                    return@synchronized
                }
                ws = webSocket
                if (obj.containsKey("setupComplete")) {
                    ready = true
                    readyAtMs = now
                    while (pendingMessages.isNotEmpty()) {
                        val next = pendingMessages.first()
                        if (!webSocket.send(next)) {
                            flushFailed = true
                            break
                        }
                        pendingMessages.removeFirst()
                    }
                    return@synchronized
                }
                val sc = obj["serverContent"] as? JsonObject
                val va = (obj["voiceActivity"] as? JsonObject) ?: (sc?.get("voiceActivity") as? JsonObject)
                when ((va?.get("type") as? JsonPrimitive)?.contentOrNull) {
                    "ACTIVITY_START" -> {
                        activeVoice = true
                        sawVoiceActivity = true
                        lastMsgAtMs = now
                    }
                    "ACTIVITY_END" -> {
                        activeVoice = false
                        lastMsgAtMs = now
                        if (endAtMs > 0L) settledAfterEnd = true
                    }
                }
                val interimText = ((sc?.get("interimInputTranscription") as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
                val finalSegment = ((sc?.get("inputTranscription") as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
                if (!interimText.isNullOrEmpty()) {
                    interim = interimText
                    lastMsgAtMs = now
                    lastTranscriptAtMs = now
                    if (endAtMs > 0L) transcriptAfterEnd = true
                }
                if (!finalSegment.isNullOrEmpty()) {
                    segments.add(finalSegment)
                    interim = ""
                    lastMsgAtMs = now
                    lastTranscriptAtMs = now
                    if (endAtMs > 0L) {
                        settledAfterEnd = true
                        transcriptAfterEnd = true
                    }
                }
                if (!interimText.isNullOrEmpty() || !finalSegment.isNullOrEmpty()) {
                    emitPartial = EngineEvent.Partial(text = joinedLocked(), unstableTail = interim.trim())
                }
            }

            if (cancelStaleSocket) {
                webSocket.cancel()
                return
            }
            if (flushFailed) {
                onSocketLost(gen, "flush failed", isNormalClose = false)
                return
            }
            emitPartial?.let { partials.trySend(it) }
        }

        private fun joinedLocked(): String =
            (segments + interim).map(String::trim).filter(String::isNotEmpty).joinToString(" ")
    }

    private sealed interface FinishCheck {
        data object Wait : FinishCheck
        data class Done(val text: String, val error: String?, val incomplete: Boolean) : FinishCheck
    }

    companion object {
        const val DEFAULT_WS_BASE_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val PCM_FRAME_BYTES = 3_200 // 100 ms at 16 kHz mono 16-bit
        private const val MAX_PENDING_FRAMES = 300 // cap buffered audio before setupComplete at 30 s
        private const val SPEECH_PEAK_THRESHOLD = 400
        private const val MIN_FALLBACK_PCM_BYTES = 16_000 * 2 / 4 // 250 ms
        private const val MAX_FALLBACK_PCM_BYTES = 16_000 * 2 * 180 // 3 minutes
        private const val CONNECT_TIMEOUT_MS = 8_000L
        private const val FINISH_TIMEOUT_MS = 12_000L
        private const val MISSED_SPEECH_TAIL_MS = 2_500L
        private const val MAX_RECONNECTS = 2
        private const val WS_PING_INTERVAL_SECONDS = 15L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
