package com.afshinjalili.harf.engine.local

/**
 * Pure Kotlin seam over the native tinyasr and tinylid backends so [LocalEngine] can be tested on
 * the JVM with virtual time and synthetic fakes without loading native libraries.
 */
interface AsrModelsHandle : AutoCloseable {
    val languages: List<String>

    fun openSession(
        langs: String?,
        startLang: String?,
        beam: Int = DEFAULT_BEAM,
        lowCpu: Boolean = false,
    ): AsrSessionHandle

    /** Offline full-context pass over a complete 16 kHz mono PCM16 clip; returns JSON array of word arrays. */
    fun transcribeFile(
        pcm: ShortArray,
        count: Int,
        langs: String?,
        beam: Int = DEFAULT_BEAM,
        contextWords: String? = null,
    ): String

    companion object {
        const val DEFAULT_BEAM = 4
    }
}

interface AsrSessionHandle : AutoCloseable {
    /** Optional Word list context biasing for beam search; no-op when null/blank. */
    fun setContext(words: String?, score: Float = 1.5f) = Unit

    /** Pushes 16 kHz mono PCM16 samples [0, count) and returns tinyasr's JSON event array. */
    fun push(pcm: ShortArray, count: Int): String

    /** Runs the Second pass over any open utterance, closes the session, and returns final JSON events. */
    fun finish(): String
}

interface LidModelHandle : AutoCloseable {
    val languages: List<String>

    /** Returns language probabilities ordered like [languages], restricted to [allowed] if non-null. */
    fun predict(pcm: ShortArray, count: Int, allowed: String?, exact: Boolean = false): FloatArray?
}

/** Loaded local recognition runtime: ASR models plus optional language identification model. */
interface LocalRuntime : AutoCloseable {
    val asr: AsrModelsHandle
    val lid: LidModelHandle?
    fun pinFastCores() = Unit
}

/** Loads [LocalRuntime] from installed Speech model files when available. */
fun interface LocalRuntimeLoader {
    fun load(): LocalRuntime
}
