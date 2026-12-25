package com.afshinjalili.harf.engine

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * Deterministic stand-in Engine used for Compose previews and tests without loading native weights.
 */
class StandInEngine(
    private val words: List<String> = SENTENCE.split(" "),
    private val pace: Duration = 400.milliseconds,
) : Engine {

    override fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent> = channelFlow {
        val speaking = launch { speak() }
        audio.collect {}
        speaking.cancel()
        send(EngineEvent.Final(words.joinToString(" ")))
    }

    private suspend fun ProducerScope<EngineEvent>.speak() {
        for (heard in 1..words.size) {
            delay(pace)
            send(EngineEvent.Partial(words.take(heard).joinToString(" ")))
        }
    }

    companion object {
        /** Persian and English mixed, with a half-space (U+200C) in می‌خواهم. */
        const val SENTENCE = "سلام، این یک test از حرف است و می‌خواهم ببینم کار می‌کند."
    }
}
