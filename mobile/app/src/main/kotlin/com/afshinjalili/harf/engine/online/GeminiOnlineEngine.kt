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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    private val cleanupEnabled: () -> Boolean = { true },
    private val wordList: () -> List<WordListEntry> = { emptyList() },
    private val tidyOptions: () -> TidyOptions = { TidyOptions() },
    private val client: OkHttpClient = defaultClient(),
    private val restClient: GeminiRestClient = GeminiRestClient(client),
    private val wsBaseUrl: String = DEFAULT_WS_BASE_URL,
    private val liveModel: String = GeminiRestClient.DEFAULT_LIVE_MODEL,
) : Engine {

    private val json = Json { ignoreUnknownKeys = true }

    override fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent> = channelFlow {
        val key = apiKeyProvider()?.trim().orEmpty()
        if (key.isEmpty()) throw ApiKeyMissingException()

        send(EngineEvent.ActiveEngine(DictationMode.Online))

        val selectedLang = language()
        val words = wordList()
        val customVocab = words.map { it.written.trim() }.filter(String::isNotEmpty).distinct()
        val session = LiveSession(
            wsUrl = "$wsBaseUrl?key=${URLEncoder.encode(key, StandardCharsets.UTF_8.name())}",
            apiKeyHeader = key,
            model = liveModel,
            languageHints = selectedLang.bcp47Hints,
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

                val filtered = filter.process(chunk)
                for (s in filtered) {
                    val a = abs(s.toInt())
                    if (a > peak) peak = a
                }
                send(EngineEvent.Level(SpeechActivity.rmsLevel(filtered)))

                val bytes = PcmEncoding.toLittleEndianBytes(filtered)
                if (keptPcm.size() < MAX_FALLBACK_PCM_BYTES) {
                    keptPcm.write(bytes)
                }

                carry = if (carry.isEmpty()) bytes else carry + bytes
                var offset = 0
                while (carry.size - offset >= PCM_FRAME_BYTES) {
                    session.sendPcm(carry.copyOfRange(offset, offset + PCM_FRAME_BYTES))
                    offset += PCM_FRAME_BYTES
                }
                carry = if (offset == 0) carry else carry.copyOfRange(offset, carry.size)
            }

            if (carry.isNotEmpty()) {
                session.sendPcm(carry)
                carry = ByteArray(0)
            }

            val doCleanup = cleanupEnabled()
            val liveText = try {
                session.finish().trim()
            } catch (ce: CancellationException) {
                throw ce
            } catch (auth: ApiKeyInvalidException) {
                throw auth
            } catch (quota: QuotaExceededException) {
                throw quota
            } catch (_: IOException) {
                ""
            }
            partialForwarder.cancel()

            var finalText = liveText
            var usedBatch = false
            if (finalText.isEmpty() && peak >= SPEECH_PEAK_THRESHOLD && keptPcm.size() >= MIN_FALLBACK_PCM_BYTES) {
                send(EngineEvent.Phase(if (doCleanup) FinishingPhase.Cleanup else FinishingPhase.Inserting))
                val wav = PcmEncoding.toWav(keptPcm.toByteArray())
                finalText = restClient.transcribeBatchWav(wav, key, selectedLang, doCleanup, words).trim()
                usedBatch = true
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

    private inner class LiveSession(
        private val wsUrl: String,
        private val apiKeyHeader: String,
        private val model: String,
        private val languageHints: List<String>,
        private val customVocabulary: List<String>,
    ) {
        val partials = Channel<EngineEvent.Partial>(Channel.CONFLATED)

        private val lock = Any()
        private var ws: WebSocket? = null
        private var closed = false
        private val pendingMessages = ArrayDeque<String>()
        private var ready = false
        private var readyAtMs = 0L
        private val segments = ArrayList<String>()
        private var interim = ""
        private var activeVoice = false
        private var sawVoiceActivity = false
        private var lastMsgAtMs = 0L
        private var endAtMs = 0L
        private var settledAfterEnd = false

        @Volatile
        var failureReason: String? = null
            private set

        private fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

        fun connect() {
            val req = Request.Builder()
                .url(wsUrl)
                .header("x-goog-api-key", apiKeyHeader)
                .build()
            val created = client.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        val isClosed = synchronized(lock) {
                            if (closed) {
                                true
                            } else {
                                ws = webSocket
                                false
                            }
                        }
                        if (isClosed) {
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
                                                buildJsonArray { languageHints.forEach { add(JsonPrimitive(it)) } },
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
                        webSocket.send(setup.toString())
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        handleMessage(webSocket, text)
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        handleMessage(webSocket, bytes.utf8())
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val safeCode = response?.code?.let { "HTTP $it" } ?: t.javaClass.simpleName
                        synchronized(lock) {
                            if (!closed && failureReason == null) failureReason = "connection failed ($safeCode)"
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        synchronized(lock) {
                            if (!closed && code != 1000 && failureReason == null) {
                                val detail = reason.take(120).trim()
                                failureReason = if (detail.isNotEmpty()) "closed ($code: $detail)" else "closed ($code)"
                            }
                        }
                    }
                },
            )
            val shouldCancel = synchronized(lock) {
                if (closed) {
                    true
                } else {
                    if (ws == null) ws = created
                    false
                }
            }
            if (shouldCancel) created.cancel()
        }

        fun sendPcm(pcmBytes: ByteArray) {
            val b64 = Base64.getEncoder().encodeToString(pcmBytes)
            val payload = buildJsonObject {
                put(
                    "realtimeInput",
                    buildJsonObject {
                        put(
                            "audio",
                            buildJsonObject {
                                put("mimeType", "audio/pcm;rate=16000")
                                put("data", b64)
                            },
                        )
                    },
                )
            }.toString()

            synchronized(lock) {
                if (closed) return
                val activeWs = ws
                if (ready && activeWs != null) {
                    activeWs.send(payload)
                } else {
                    if (pendingMessages.size >= MAX_PENDING_FRAMES) {
                        pendingMessages.removeFirst()
                    }
                    pendingMessages.addLast(payload)
                }
            }
        }

        suspend fun finish(): String {
            val startedMs = monotonicMillis()
            var graceMs = 700L
            while (true) {
                currentCoroutineContext().ensureActive()
                val now = monotonicMillis()
                val decision: FinishCheck = synchronized(lock) {
                    if (closed) {
                        FinishCheck.Done(joinedLocked(), failureReason)
                    } else if (endAtMs == 0L) {
                        val activeWs = ws
                        if (ready && activeWs != null) {
                            while (pendingMessages.isNotEmpty()) activeWs.send(pendingMessages.removeFirst())
                            activeWs.send("""{"realtimeInput":{"audioStreamEnd":true}}""")
                            endAtMs = now
                            if (endAtMs - readyAtMs < 2_000L) graceMs = 1_500L
                            FinishCheck.Wait
                        } else if (failureReason != null || now - startedMs > CONNECT_TIMEOUT_MS) {
                            FinishCheck.Done(joinedLocked(), failureReason ?: "could not connect")
                        } else {
                            FinishCheck.Wait
                        }
                    } else {
                        val text = joinedLocked()
                        val settled = interim.isEmpty() && !activeVoice
                        when {
                            failureReason != null -> FinishCheck.Done(text, failureReason)
                            settled && settledAfterEnd && graceMs < 1_500L && now - lastMsgAtMs > 150L ->
                                FinishCheck.Done(text, null)
                            settled && now - maxOf(endAtMs, lastMsgAtMs) > graceMs &&
                                (text.isNotEmpty() || !sawVoiceActivity || now - endAtMs > 6_000L) ->
                                FinishCheck.Done(text, null)
                            interim.isEmpty() && text.isNotEmpty() && now - maxOf(endAtMs, lastMsgAtMs) > 2_500L ->
                                FinishCheck.Done(text, null)
                            now - endAtMs > FINISH_TIMEOUT_MS ->
                                FinishCheck.Done(text, "transcription timed out")
                            else -> FinishCheck.Wait
                        }
                    }
                }
                when (decision) {
                    FinishCheck.Wait -> delay(25L)
                    is FinishCheck.Done -> {
                        if (decision.text.isNotEmpty()) return decision.text
                        if (decision.error != null) throw classifyFailure(decision.error)
                        return ""
                    }
                }
            }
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

        private fun handleMessage(webSocket: WebSocket, raw: String) {
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
            val now = monotonicMillis()
            var emitPartial: EngineEvent.Partial? = null
            var cancelStaleSocket = false

            synchronized(lock) {
                if (closed) {
                    cancelStaleSocket = true
                    return@synchronized
                }
                ws = webSocket
                if (obj.containsKey("setupComplete")) {
                    ready = true
                    readyAtMs = now
                    while (pendingMessages.isNotEmpty()) {
                        webSocket.send(pendingMessages.removeFirst())
                    }
                    return
                }
                val sc = obj["serverContent"]?.jsonObject
                val va = obj["voiceActivity"]?.jsonObject ?: sc?.get("voiceActivity")?.jsonObject
                when (va?.get("type")?.jsonPrimitive?.contentOrNull) {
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
                val interimText = sc?.get("interimInputTranscription")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                val finalSegment = sc?.get("inputTranscription")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                if (!interimText.isNullOrEmpty()) {
                    interim = interimText
                    lastMsgAtMs = now
                }
                if (!finalSegment.isNullOrEmpty()) {
                    segments.add(finalSegment)
                    interim = ""
                    lastMsgAtMs = now
                    if (endAtMs > 0L) settledAfterEnd = true
                }
                if (!interimText.isNullOrEmpty() || !finalSegment.isNullOrEmpty()) {
                    emitPartial = EngineEvent.Partial(text = joinedLocked(), unstableTail = interim.trim())
                }
            }

            if (cancelStaleSocket) {
                webSocket.cancel()
                return
            }
            emitPartial?.let { partials.trySend(it) }
        }

        private fun joinedLocked(): String =
            (segments + interim).map(String::trim).filter(String::isNotEmpty).joinToString(" ")
    }

    private sealed interface FinishCheck {
        data object Wait : FinishCheck
        data class Done(val text: String, val error: String?) : FinishCheck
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

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
