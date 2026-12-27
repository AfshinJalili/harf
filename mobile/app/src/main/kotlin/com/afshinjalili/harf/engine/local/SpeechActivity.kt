package com.afshinjalili.harf.engine.local

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure audio signal utilities shared by the Local and Online engines: normalized RMS level for the
 * Card/Bubble level wave, energy-gated speech extraction for tinylid, and progressive LID verdicts.
 */
object SpeechActivity {
    const val SAMPLE_RATE = 16_000
    private const val HOP_SAMPLES = 480 // 30 ms at 16 kHz
    private const val MAX_LID_SPEECH_SAMPLES = 30 * SAMPLE_RATE

    val LID_STEPS_MS = intArrayOf(1_000, 2_000, 5_000, 10_000)
    const val SWITCH_CONFIRMED_CONFIDENCE = 0.80f

    /** Normalized loudness in [0f, 1f] mapped from [-52 dBFS, -12 dBFS]. */
    fun rmsLevel(pcm: ShortArray, count: Int = pcm.size): Float {
        if (count <= 0) return 0f
        val n = min(count, pcm.size)
        var sumSq = 0.0
        for (i in 0 until n) {
            val v = pcm[i].toDouble() / 32768.0
            sumSq += v * v
        }
        val rms = sqrt(sumSq / n)
        val db = 20.0 * log10(rms + 1e-9)
        return ((db + 52.0) / 40.0).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Energy-based speech stripper: keeps 30 ms frames louder than max(10th percentile + 12 dB, -55 dBFS)
     * with ±200 ms padding, capped at 30 seconds for `tinylid`.
     */
    fun extractSpeechOnly(pcm: ShortArray, count: Int = pcm.size): ShortArray {
        val total = min(count, pcm.size)
        val numFrames = total / HOP_SAMPLES
        if (numFrames <= 0) return ShortArray(0)

        val db = FloatArray(numFrames)
        for (f in 0 until numFrames) {
            var energy = 0.0
            val base = f * HOP_SAMPLES
            for (i in 0 until HOP_SAMPLES) {
                val sample = pcm[base + i].toDouble() / 32768.0
                energy += sample * sample
            }
            db[f] = (10.0 * log10(energy / HOP_SAMPLES + 1e-12)).toFloat()
        }

        val sorted = db.copyOf().also { it.sort() }
        val rawFloor = sorted[(numFrames * 0.1f).toInt().coerceIn(0, numFrames - 1)]
        // Cap the inferred noise floor so continuous speech without long pauses doesn't push
        // the threshold above normal speech levels and strip out the speaker's voice.
        val noiseFloor = min(rawFloor, -42f)
        val threshold = max(noiseFloor + 12f, -55f)
        val padFrames = (0.2 / 0.03).roundToInt()

        val keep = BooleanArray(numFrames)
        for (f in 0 until numFrames) {
            if (db[f] <= threshold) continue
            val lo = max(0, f - padFrames)
            val hi = min(numFrames - 1, f + padFrames)
            for (g in lo..hi) keep[g] = true
        }

        val keptFrames = keep.count { it }
        if (keptFrames == 0) {
            if (sorted[numFrames - 1] > -45f) {
                val capped = min(total, MAX_LID_SPEECH_SAMPLES)
                return pcm.copyOf(capped)
            }
            return ShortArray(0)
        }

        val maxFrames = MAX_LID_SPEECH_SAMPLES / HOP_SAMPLES
        val outFrames = min(keptFrames, maxFrames)
        val out = ShortArray(outFrames * HOP_SAMPLES)
        var outOffset = 0
        for (f in 0 until numFrames) {
            if (!keep[f]) continue
            if (outOffset >= out.size) break
            pcm.copyInto(out, destinationOffset = outOffset, startIndex = f * HOP_SAMPLES, endIndex = (f + 1) * HOP_SAMPLES)
            outOffset += HOP_SAMPLES
        }
        return out
    }

    fun minConfidence(speechMs: Int): Float = when {
        speechMs < 1_000 -> 2.0f
        speechMs < 2_000 -> 0.85f
        speechMs < 5_000 -> 0.75f
        speechMs < 10_000 -> 0.60f
        else -> 0.50f
    }

    data class LidVerdict(val language: String, val confidence: Float, val sure: Boolean)

    fun verdict(languages: List<String>, probabilities: FloatArray, minConfidence: Float): LidVerdict? {
        if (languages.isEmpty() || probabilities.size < languages.size) return null
        var bestIdx = 0
        for (i in 1 until languages.size) {
            if (probabilities[i] > probabilities[bestIdx]) bestIdx = i
        }
        val lang = languages[bestIdx]
        val prob = probabilities[bestIdx]
        val isSpeech = lang != "other" && lang != "nospeech"
        return LidVerdict(language = lang, confidence = prob, sure = isSpeech && prob >= minConfidence)
    }
}
