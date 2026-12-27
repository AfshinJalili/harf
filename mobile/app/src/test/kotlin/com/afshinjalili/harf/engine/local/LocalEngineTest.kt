package com.afshinjalili.harf.engine.local

import com.afshinjalili.harf.engine.DictationLanguage
import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.engine.EngineEvent
import com.afshinjalili.harf.engine.FinishingPhase
import com.afshinjalili.harf.engine.SpeechModelMissingException
import com.afshinjalili.harf.wordlist.WordListEntry
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalEngineTest {
    @Test
    fun `streams partial text and emits tidied final text after second pass`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAsr = FakeAsrModels(
            languages = listOf("en", "fa"),
            pushResponses = listOf(
                """[{"type":"partial","open":[{"text":"سلام"}],"tail":[{"text":"دنیا"}]}]""",
                """[{"type":"commit","words":[{"text":"سلام،"}]},{"type":"partial","open":[{"text":"خوبی"}],"tail":[]}]""",
            ),
            finishResponse = """[{"type":"commit","words":[{"text":"می"},{"text":"خوام"},{"text":"خوبی?"}]}]""",
        )
        val engine = LocalEngine(
            loadRuntime = { FakeRuntime(fakeAsr, lid = null) },
            computeContext = dispatcher,
        )

        val events = engine.transcribe(flowOf(loudChunk(1600), loudChunk(1600))).toList()

        assertTrue(events.any { it == EngineEvent.ActiveEngine(DictationMode.Local) })
        val partials = events.filterIsInstance<EngineEvent.Partial>()
        assertEquals(2, partials.size)
        assertEquals("سلام دنیا", partials[0].text)
        assertEquals("دنیا", partials[0].unstableTail)
        assertEquals("سلام، خوبی", partials[1].text)
        assertTrue(events.any { it == EngineEvent.Phase(FinishingPhase.SecondPass) })
        assertEquals(EngineEvent.Final("سلام، می‌خوام خوبی؟"), events.filterIsInstance<EngineEvent.Final>().single())
    }

    @Test
    fun `progressive tinylid lock replays buffered audio in detected language`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val openedLangs = mutableListOf<String?>()
        val openedStarts = mutableListOf<String?>()
        val openedLowCpu = mutableListOf<Boolean>()
        val fakeAsr = FakeAsrModels(
            languages = listOf("en", "fa"),
            onSessionOpen = { langs, start, lowCpu ->
                openedLangs.add(langs)
                openedStarts.add(start)
                openedLowCpu.add(lowCpu)
            },
            responsesByLang = mapOf(
                "fa,en" to ArrayDeque(
                    listOf("""[{"type":"partial","open":[{"text":"wrong"}],"tail":[]}]"""),
                ),
                "fa" to ArrayDeque(
                    listOf(
                        """[{"type":"commit","words":[{"text":"سلام"}]}]""",
                        """[{"type":"commit","words":[{"text":"دوست"}]}]""",
                    ),
                ),
            ),
            finishResponse = """[{"type":"commit","words":[{"text":"من"}]}]""",
        )
        val fakeLid = FakeLidModel(
            languages = listOf("en", "fa", "other"),
            probs = floatArrayOf(0.05f, 0.92f, 0.03f),
        )
        val engine = LocalEngine(
            loadRuntime = { FakeRuntime(fakeAsr, fakeLid) },
            language = { DictationLanguage.Auto },
            computeContext = dispatcher,
        )

        val events = engine.transcribe(flowOf(loudChunk(16_000), loudChunk(16_000))).toList()

        assertEquals(listOf("fa,en", "fa"), openedLangs)
        assertEquals(listOf("fa", "fa"), openedStarts)
        assertEquals(listOf(true, true), openedLowCpu)
        assertEquals(EngineEvent.Final("سلام دوست من"), events.filterIsInstance<EngineEvent.Final>().single())
    }

    @Test
    fun `rescues non-silent audio via full-context file decode when live session returns empty`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fakeAsr = FakeAsrModels(
            languages = listOf("en", "fa"),
            finishResponse = "[]",
            fileResponse = """[[{"text":"یه"},{"text":"چیزی"},{"text":"می"},{"text":"گم."}]]""",
        )
        val engine = LocalEngine(
            loadRuntime = { FakeRuntime(fakeAsr, lid = null) },
            language = { DictationLanguage.Auto },
            computeContext = dispatcher,
        )

        val events = engine.transcribe(flowOf(loudChunk(16_000), loudChunk(16_000))).toList()

        assertEquals(
            EngineEvent.Final("یه چیزی می‌گم."),
            events.filterIsInstance<EngineEvent.Final>().single(),
        )
    }

    @Test
    fun `extractSpeechOnly retains continuous speech without stripping it as noise floor`() {
        val continuousSpeech = loudChunk(16_000 * 2)
        val extracted = SpeechActivity.extractSpeechOnly(continuousSpeech)
        assertTrue("Expected continuous speech to be preserved, got ${extracted.size} samples", extracted.size >= 16_000)
    }

    @Test
    fun `manual language skips tinylid and opens session directly in chosen language`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val openedLangs = mutableListOf<String?>()
        val fakeAsr = FakeAsrModels(
            languages = listOf("en", "fa"),
            onSessionOpen = { langs, _, _ -> openedLangs.add(langs) },
            finishResponse = """[{"type":"commit","words":[{"text":"Hello"}]}]""",
        )
        val fakeLid = FakeLidModel(
            languages = listOf("en", "fa"),
            probs = floatArrayOf(0.01f, 0.99f),
        )
        val engine = LocalEngine(
            loadRuntime = { FakeRuntime(fakeAsr, fakeLid) },
            language = { DictationLanguage.English },
            computeContext = dispatcher,
        )

        val events = engine.transcribe(flowOf(loudChunk(16_000))).toList()

        assertEquals(listOf("en"), openedLangs)
        assertEquals(0, fakeLid.predictCalls)
        assertEquals(EngineEvent.Final("Hello"), events.filterIsInstance<EngineEvent.Final>().single())
    }

    @Test
    fun `passes word list to native context biasing and applies exact spoken replacements`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val capturedContext = mutableListOf<String?>()
        val fakeAsr = FakeAsrModels(
            languages = listOf("en", "fa"),
            onSetContext = { capturedContext.add(it) },
            finishResponse = """[{"type":"commit","words":[{"text":"با"},{"text":"کلود"},{"text":"اوپوس"},{"text":"کار"},{"text":"می"},{"text":"کنم"}]}]""",
        )
        val engine = LocalEngine(
            loadRuntime = { FakeRuntime(fakeAsr, lid = null) },
            wordList = {
                listOf(
                    WordListEntry(id = "1", written = "Claude Opus", spoken = "کلود اوپوس"),
                    WordListEntry(id = "2", written = "Harf", spoken = ""),
                )
            },
            computeContext = dispatcher,
        )

        val events = engine.transcribe(flowOf(loudChunk(3_200))).toList()

        assertEquals(listOf("Claude Opus Harf"), capturedContext)
        assertEquals(
            EngineEvent.Final("با Claude Opus کار می‌کنم"),
            events.filterIsInstance<EngineEvent.Final>().single(),
        )
    }

    @Test(expected = SpeechModelMissingException::class)
    fun `propagates SpeechModelMissingException when model is not installed`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = LocalEngine(
            loadRuntime = { throw SpeechModelMissingException() },
            computeContext = dispatcher,
        )

        engine.transcribe(flowOf(loudChunk(1_600))).toList()
    }

    private fun loudChunk(samples: Int): ShortArray =
        ShortArray(samples) { i -> if (i % 2 == 0) 12_000 else -12_000 }

    private class FakeRuntime(
        override val asr: AsrModelsHandle,
        override val lid: LidModelHandle?,
    ) : LocalRuntime {
        override fun close() = Unit
    }

    private class FakeAsrModels(
        override val languages: List<String>,
        private val onSessionOpen: (langs: String?, startLang: String?, lowCpu: Boolean) -> Unit = { _, _, _ -> },
        private val onSetContext: (String?) -> Unit = {},
        pushResponses: List<String> = emptyList(),
        private val responsesByLang: Map<String?, ArrayDeque<String>> = emptyMap(),
        private val finishResponse: String = "[]",
        private val fileResponse: String = "[]",
    ) : AsrModelsHandle {
        private val queue = ArrayDeque(pushResponses)

        override fun openSession(
            langs: String?,
            startLang: String?,
            beam: Int,
            lowCpu: Boolean,
        ): AsrSessionHandle {
            onSessionOpen(langs, startLang, lowCpu)
            val activeQueue = responsesByLang[langs] ?: queue
            return object : AsrSessionHandle {
                override fun setContext(words: String?, score: Float) {
                    onSetContext(words)
                }

                override fun push(pcm: ShortArray, count: Int): String =
                    if (activeQueue.isNotEmpty()) activeQueue.removeFirst() else "[]"

                override fun finish(): String = finishResponse
                override fun close() = Unit
            }
        }

        override fun transcribeFile(
            pcm: ShortArray,
            count: Int,
            langs: String?,
            beam: Int,
            contextWords: String?,
        ): String = fileResponse

        override fun close() = Unit
    }

    private class FakeLidModel(
        override val languages: List<String>,
        private val probs: FloatArray,
    ) : LidModelHandle {
        var predictCalls = 0
        override fun predict(pcm: ShortArray, count: Int, allowed: String?, exact: Boolean): FloatArray {
            predictCalls++
            return probs.copyOf()
        }

        override fun close() = Unit
    }

    @Test
    fun `resolveBestInstalledModelId picks dedicated model for locked language and broadest model for Auto`() {
        val installed = setOf("fa", "en-fa", "tr-az")
        assertEquals(
            "fa",
            com.afshinjalili.harf.model.SpeechModelCatalog.resolveBestInstalledModelId(
                preferredModelId = "en-fa",
                installedIds = installed,
                selectedLanguageCode = "fa",
                spokenLanguageCodes = listOf("fa", "en"),
            ),
        )
        assertEquals(
            "en-fa",
            com.afshinjalili.harf.model.SpeechModelCatalog.resolveBestInstalledModelId(
                preferredModelId = "fa",
                installedIds = installed,
                selectedLanguageCode = "en",
                spokenLanguageCodes = listOf("fa", "en"),
            ),
        )
        assertEquals(
            "en-fa",
            com.afshinjalili.harf.model.SpeechModelCatalog.resolveBestInstalledModelId(
                preferredModelId = "fa",
                installedIds = installed,
                selectedLanguageCode = null,
                spokenLanguageCodes = listOf("fa", "en"),
            ),
        )
        assertEquals(
            "tr-az",
            com.afshinjalili.harf.model.SpeechModelCatalog.resolveBestInstalledModelId(
                preferredModelId = "fa",
                installedIds = installed,
                selectedLanguageCode = "tr",
                spokenLanguageCodes = listOf("fa", "tr"),
            ),
        )
    }
}
