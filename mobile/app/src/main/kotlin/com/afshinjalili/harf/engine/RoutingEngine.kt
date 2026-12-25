package com.afshinjalili.harf.engine

import com.afshinjalili.harf.model.NetworkAvailability
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * Selects between the Local engine and the Online engine based on the user's [DictationMode].
 * When Online is selected while offline — or if Online fails mid-session due to a network outage
 * or exhausted quota — automatically falls back to Local if offline fallback is enabled and a
 * Speech model is installed.
 */
class RoutingEngine(
    private val localEngine: Engine,
    private val onlineEngine: Engine,
    private val mode: () -> DictationMode,
    private val offlineFallbackEnabled: () -> Boolean,
    private val isLocalModelInstalled: () -> Boolean,
    private val network: NetworkAvailability,
) : Engine {

    override fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent> = flow {
        when (mode()) {
            DictationMode.Local -> localEngine.transcribe(audio).collect { emit(it) }
            DictationMode.Online -> {
                if (!network.isOnline()) {
                    if (offlineFallbackEnabled() && isLocalModelInstalled()) {
                        emitLocalFallback(audio) { emit(it) }
                    } else {
                        throw OfflineEngineException()
                    }
                    return@flow
                }

                // Buffer PCM frames (capped at 3 minutes) so a mid-session network/quota outage can
                // replay seamlessly into Local without losing what the user just spoke.
                val recorded = ArrayList<ShortArray>()
                var recordedSamples = 0
                val recordingAudio = audio.onEach { chunk ->
                    if (chunk.isNotEmpty() && recordedSamples < MAX_FALLBACK_SAMPLES) {
                        val keep = minOf(chunk.size, MAX_FALLBACK_SAMPLES - recordedSamples)
                        recorded.add(if (keep == chunk.size) chunk.copyOf() else chunk.copyOf(keep))
                        recordedSamples += keep
                    }
                }

                try {
                    onlineEngine.transcribe(recordingAudio).collect { emit(it) }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    val canFallback = (e is IOException || e is QuotaExceededException) &&
                        recorded.isNotEmpty() &&
                        offlineFallbackEnabled() &&
                        isLocalModelInstalled()
                    if (canFallback) {
                        emitLocalFallback(recorded.asFlow()) { emit(it) }
                    } else {
                        throw e
                    }
                }
            }
        }
    }

    private suspend fun emitLocalFallback(
        audio: Flow<ShortArray>,
        collector: suspend (EngineEvent) -> Unit,
    ) {
        localEngine.transcribe(audio)
            .map { event ->
                if (event is EngineEvent.ActiveEngine) {
                    event.copy(fellBackToLocal = true)
                } else {
                    event
                }
            }
            .collect { collector(it) }
    }

    private companion object {
        const val MAX_FALLBACK_SAMPLES = 16_000 * 180 // 3 minutes at 16 kHz
    }
}
