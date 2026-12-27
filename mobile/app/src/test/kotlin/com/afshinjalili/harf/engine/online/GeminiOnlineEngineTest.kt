package com.afshinjalili.harf.engine.online

import com.afshinjalili.harf.engine.ApiKeyInvalidException
import com.afshinjalili.harf.engine.ApiKeyMissingException
import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.EngineEvent
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.engine.QuotaExceededException
import com.afshinjalili.harf.wordlist.WordListEntry
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GeminiOnlineEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder().build()
    }

    @After
    fun tearDown() {
        server.shutdown()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    @Test(expected = ApiKeyMissingException::class)
    fun `fails fast when API key is missing`() = runBlocking {
        val engine = GeminiOnlineEngine(apiKeyProvider = { "" }, client = client)
        engine.transcribe(flowOf(ShortArray(1600))).toList()
        Unit
    }

    @Test
    fun `verifies valid, invalid, and quota-exceeded API keys via quota-free models list endpoint`() = runBlocking {
        val rest = GeminiRestClient(client, apiBaseUrl = server.url("/").toString())

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"models":[]}"""))
        assertEquals(
            ApiKeyCheckResult.Valid(GeminiRestClient.DEFAULT_LIVE_MODEL),
            rest.verifyApiKey("AIzaTestKey"),
        )
        assertEquals("/v1beta/models?pageSize=1", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"code":403}}"""))
        assertEquals(ApiKeyCheckResult.Invalid, rest.verifyApiKey("bad-key"))
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"code":429}}"""))
        assertEquals(ApiKeyCheckResult.QuotaExceeded, rest.verifyApiKey("quota-key"))
    }

    @Test
    fun `cleanup includes word list terms and falls back to raw on wild length rewrite`() = runBlocking {
        val rest = GeminiRestClient(
            client = client,
            apiBaseUrl = server.url("/").toString(),
            cleanupModels = listOf("gemini-3.5-flash-lite"),
            hedgeDelayMs = 2_000L,
            totalTimeoutMs = 3_000L,
        )

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"candidates":[{"content":{"parts":[{"text":"سلام، با Claude Opus کار می‌کنیم."}]}}]}""",
            ),
        )
        val cleaned = rest.cleanup(
            rawTranscript = "سلام با کلود اوپوس کار میکنیم",
            apiKey = "test-key",
            wordList = listOf(WordListEntry("1", written = "Claude Opus", spoken = "کلود اوپوس")),
        )
        assertEquals("سلام، با Claude Opus کار می‌کنیم.", cleaned)
        val sentBody = server.takeRequest().body.readUtf8()
        assertTrue(sentBody.contains("Claude Opus"))
        assertTrue(sentBody.contains("کلود اوپوس"))

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"candidates":[{"content":{"parts":[{"text":"${"x".repeat(400)}"}]}}]}""",
            ),
        )
        val raw = "سلام خوبی"
        val fallback = rest.cleanup(raw, "test-key", emptyList())
        assertEquals(raw, fallback)
    }

    @Test
    fun `streams audio over websocket with customVocabulary, emits partials, then runs cleanup`() = runBlocking {
        val capturedSetup = AtomicReference<String>("")
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        when {
                            text.contains("\"setup\"") -> {
                                capturedSetup.set(text)
                                webSocket.send("""{"setupComplete":{}}""")
                            }
                            text.contains("\"audioStreamEnd\"") -> {
                                webSocket.send("""{"serverContent":{"interimInputTranscription":{"text":"سلام"}}}""")
                                webSocket.send("""{"serverContent":{"inputTranscription":{"text":"سلام دنیا"}}}""")
                                webSocket.send("""{"voiceActivity":{"type":"ACTIVITY_END"}}""")
                            }
                        }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = Unit
                },
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"candidates":[{"content":{"parts":[{"text":"سلام، دنیا!"}]}}]}""",
            ),
        )

        val baseHttp = server.url("/").toString()
        val wsUrl = baseHttp.replaceFirst("http://", "ws://") + "ws"
        val rest = GeminiRestClient(
            client = client,
            apiBaseUrl = baseHttp,
            cleanupModels = listOf("gemini-3.5-flash-lite"),
        )
        val engine = GeminiOnlineEngine(
            apiKeyProvider = { "test-key" },
            cleanupEnabled = { true },
            wordList = { listOf(WordListEntry("1", "Harf", "حرف")) },
            client = client,
            restClient = rest,
            wsBaseUrl = wsUrl,
        )

        val chunk = ShortArray(1600) { i -> if (i % 2 == 0) 4000 else -4000 }
        val events = engine.transcribe(flowOf(chunk)).toList()

        assertTrue(capturedSetup.get().contains("gemini-transcribe-live-1"))
        assertTrue(capturedSetup.get().contains("\"customVocabulary\":[\"Harf\"]"))
        assertTrue(events.any { it is EngineEvent.Partial })
        assertTrue(events.contains(EngineEvent.Phase(FinishingPhase.Cleanup)))
        assertEquals(EngineEvent.Final("سلام، دنیا!"), events.filterIsInstance<EngineEvent.Final>().single())
    }

    @Test
    fun `batch fallback maps 401 to ApiKeyInvalidException and 429 to QuotaExceededException`() = runBlocking {
        val rest = GeminiRestClient(
            client = client,
            apiBaseUrl = server.url("/").toString(),
            cleanupModels = listOf("gemini-3.5-flash-lite"),
        )

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"code":401}}"""))
        var threwAuth = false
        try {
            rest.transcribeBatchWav(ByteArray(64), "bad-key", DictationLanguage.Auto, false, emptyList())
        } catch (_: ApiKeyInvalidException) {
            threwAuth = true
        }
        assertTrue(threwAuth)

        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"code":429}}"""))
        var threwQuota = false
        try {
            rest.transcribeBatchWav(ByteArray(64), "quota-key", DictationLanguage.Auto, false, emptyList())
        } catch (_: QuotaExceededException) {
            threwQuota = true
        }
        assertTrue(threwQuota)
    }

    @Test
    fun `cleanup handles null candidates or non-object JSON safely and batch fallback surfaces HTTP failure`() = runBlocking {
        val rest = GeminiRestClient(
            client = client,
            apiBaseUrl = server.url("/").toString(),
            cleanupModels = listOf("gemini-3.5-flash-lite"),
            hedgeDelayMs = 100L,
            totalTimeoutMs = 2_000L,
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"candidates":null}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[]"""))
        assertEquals("سلام خوبی", rest.cleanup("سلام خوبی", "test-key", emptyList()))

        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"code":503}}"""))
        var threwIo = false
        try {
            rest.transcribeBatchWav(
                wavBytes = ByteArray(64),
                apiKey = "test-key",
                language = DictationLanguage.Auto,
                enableCleanup = false,
                wordList = emptyList(),
            )
        } catch (_: java.io.IOException) {
            threwIo = true
        }
        assertTrue("Expected IOException when all batch fallback models fail", threwIo)
    }

    @Test
    fun `falls back to full batch WAV transcription when live websocket drops mid-speech`() = runBlocking {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    private var audioFrames = 0
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        when {
                            text.contains("\"setup\"") -> webSocket.send("""{"setupComplete":{}}""")
                            text.contains("\"realtimeInput\"") -> {
                                audioFrames++
                                if (audioFrames == 1) {
                                    webSocket.send("""{"serverContent":{"inputTranscription":{"text":"نصف اول جمله"}}}""")
                                    webSocket.close(1000, "server drop")
                                }
                            }
                        }
                    }
                },
            ),
        )
        // Reconnect attempts also fail quickly before batch fallback takes over.
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"candidates":[{"content":{"parts":[{"text":"نصف اول جمله و ادامه صحبت کامل."}]}}]}""",
            ),
        )

        val baseHttp = server.url("/").toString()
        val wsUrl = baseHttp.replaceFirst("http://", "ws://") + "ws"
        val rest = GeminiRestClient(
            client = client,
            apiBaseUrl = baseHttp,
            cleanupModels = listOf("gemini-3.5-flash-lite"),
        )
        val engine = GeminiOnlineEngine(
            apiKeyProvider = { "test-key" },
            cleanupEnabled = { true },
            client = client,
            restClient = rest,
            wsBaseUrl = wsUrl,
        )

        val speechChunk = ShortArray(1600) { i -> if (i % 2 == 0) 4000 else -4000 }
        val audio = kotlinx.coroutines.flow.flow {
            emit(speechChunk)
            kotlinx.coroutines.delay(150)
            emit(speechChunk)
            kotlinx.coroutines.delay(150)
            emit(speechChunk)
        }
        val events = engine.transcribe(audio).toList()
        assertEquals(
            EngineEvent.Final("نصف اول جمله و ادامه صحبت کامل."),
            events.filterIsInstance<EngineEvent.Final>().single(),
        )
    }

    @Test
    fun `effectiveBcp47Hints uses the user's selected spoken languages in Auto mode`() {
        assertEquals(
            listOf("fa-IR", "en-US", "tr-TR", "de-DE"),
            DictationLanguage.effectiveBcp47Hints(
                selected = DictationLanguage.Auto,
                spoken = listOf(
                    DictationLanguage.German,
                    DictationLanguage.Persian,
                    DictationLanguage.Turkish,
                    DictationLanguage.English,
                ),
            ),
        )
        assertEquals(
            listOf("tr-TR"),
            DictationLanguage.effectiveBcp47Hints(
                selected = DictationLanguage.Turkish,
                spoken = listOf(DictationLanguage.Persian, DictationLanguage.Turkish),
            ),
        )
    }
}
