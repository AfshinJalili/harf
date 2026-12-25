package com.afshinjalili.harf.engine

import com.afshinjalili.harf.model.NetworkAvailability
import java.io.IOException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingEngineTest {
    private val localFake = Engine { audio ->
        flow {
            var samples = 0
            audio.collect { samples += it.size }
            emit(EngineEvent.ActiveEngine(DictationMode.Local))
            emit(EngineEvent.Final("local:$samples"))
        }
    }
    private val onlineFake = Engine {
        flowOf(
            EngineEvent.ActiveEngine(DictationMode.Online),
            EngineEvent.Final("online result"),
        )
    }

    @Test
    fun `routes to local engine when mode is Local`() = runTest {
        val router = RoutingEngine(
            localEngine = localFake,
            onlineEngine = onlineFake,
            mode = { DictationMode.Local },
            offlineFallbackEnabled = { true },
            isLocalModelInstalled = { true },
            network = network(online = true),
        )
        val events = router.transcribe(flowOf(ShortArray(10))).toList()
        assertEquals(EngineEvent.Final("local:10"), events.last())
        assertTrue(events.contains(EngineEvent.ActiveEngine(DictationMode.Local, fellBackToLocal = false)))
    }

    @Test
    fun `routes to online engine when mode is Online and network is available`() = runTest {
        val router = RoutingEngine(
            localEngine = localFake,
            onlineEngine = onlineFake,
            mode = { DictationMode.Online },
            offlineFallbackEnabled = { true },
            isLocalModelInstalled = { true },
            network = network(online = true),
        )
        val events = router.transcribe(flowOf(ShortArray(10))).toList()
        assertEquals(EngineEvent.Final("online result"), events.last())
        assertTrue(events.contains(EngineEvent.ActiveEngine(DictationMode.Online)))
    }

    @Test
    fun `falls back to local engine when Online is offline and local model is installed`() = runTest {
        val router = RoutingEngine(
            localEngine = localFake,
            onlineEngine = onlineFake,
            mode = { DictationMode.Online },
            offlineFallbackEnabled = { true },
            isLocalModelInstalled = { true },
            network = network(online = false),
        )
        val events = router.transcribe(flowOf(ShortArray(10))).toList()
        assertEquals(EngineEvent.Final("local:10"), events.last())
        assertTrue(events.contains(EngineEvent.ActiveEngine(DictationMode.Local, fellBackToLocal = true)))
    }

    @Test
    fun `falls back to local engine mid-session on IOException or QuotaExceededException`() = runTest {
        for (error in listOf(IOException("timeout"), QuotaExceededException())) {
            val brokenOnline = Engine { audio ->
                flow {
                    emit(EngineEvent.ActiveEngine(DictationMode.Online))
                    audio.collect {}
                    throw error
                }
            }
            val router = RoutingEngine(
                localEngine = localFake,
                onlineEngine = brokenOnline,
                mode = { DictationMode.Online },
                offlineFallbackEnabled = { true },
                isLocalModelInstalled = { true },
                network = network(online = true),
            )
            val events = router.transcribe(flowOf(ShortArray(12), ShortArray(8))).toList()
            assertEquals(EngineEvent.Final("local:20"), events.last())
            assertTrue(events.contains(EngineEvent.ActiveEngine(DictationMode.Local, fellBackToLocal = true)))
        }
    }

    @Test(expected = ApiKeyInvalidException::class)
    fun `does not hide ApiKeyInvalidException behind local fallback`() = runTest {
        val badKeyOnline = Engine { audio ->
            flow {
                audio.collect {}
                throw ApiKeyInvalidException()
            }
        }
        val router = RoutingEngine(
            localEngine = localFake,
            onlineEngine = badKeyOnline,
            mode = { DictationMode.Online },
            offlineFallbackEnabled = { true },
            isLocalModelInstalled = { true },
            network = network(online = true),
        )
        router.transcribe(flowOf(ShortArray(10))).toList()
    }

    @Test(expected = OfflineEngineException::class)
    fun `throws OfflineEngineException when Online is offline and fallback is disabled`() = runTest {
        val router = RoutingEngine(
            localEngine = localFake,
            onlineEngine = onlineFake,
            mode = { DictationMode.Online },
            offlineFallbackEnabled = { false },
            isLocalModelInstalled = { true },
            network = network(online = false),
        )
        router.transcribe(flowOf(ShortArray(10))).toList()
    }

    private fun network(online: Boolean) = object : NetworkAvailability {
        override fun isOnline() = online
        override fun isUnmetered() = online
    }
}
