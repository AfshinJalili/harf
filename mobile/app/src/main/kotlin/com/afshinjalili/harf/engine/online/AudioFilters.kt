package com.afshinjalili.harf.engine.online

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 2nd-order Butterworth high-pass filter at 90 Hz (16 kHz sample rate): removes low-frequency hum
 * and handling rumble below human voice before streaming to Gemini.
 */
internal class HighPassFilter90Hz(sampleRate: Int = 16_000) {
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double

    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    init {
        val w = 2.0 * PI * 90.0 / sampleRate
        val q = 1.0 / sqrt(2.0)
        val alpha = sin(w) / (2.0 * q)
        val c = cos(w)
        val a0 = 1.0 + alpha
        b0 = ((1.0 + c) / 2.0) / a0
        b1 = (-(1.0 + c)) / a0
        b2 = b0
        a1 = (-2.0 * c) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(input: ShortArray): ShortArray {
        val out = ShortArray(input.size)
        for (i in input.indices) {
            val x = input[i].toDouble()
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            out[i] = y.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}

/** Little-endian PCM16 and RIFF WAV encoders for Gemini Live and batch fallback requests. */
internal object PcmEncoding {
    fun toLittleEndianBytes(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }

    fun toWav(pcmLittleEndian: ByteArray, sampleRate: Int = 16_000): ByteArray {
        val out = ByteArray(44 + pcmLittleEndian.size)
        fun putAscii(offset: Int, text: String) {
            for (i in text.indices) out[offset + i] = text[i].code.toByte()
        }
        fun putU32(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
            out[offset + 2] = ((v ushr 16) and 0xFF).toByte()
            out[offset + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        fun putU16(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        putAscii(0, "RIFF")
        putU32(4, 36 + pcmLittleEndian.size)
        putAscii(8, "WAVEfmt ")
        putU32(16, 16)
        putU16(20, 1) // PCM
        putU16(22, 1) // mono
        putU32(24, sampleRate)
        putU32(28, sampleRate * 2)
        putU16(32, 2)
        putU16(34, 16)
        putAscii(36, "data")
        putU32(40, pcmLittleEndian.size)
        pcmLittleEndian.copyInto(out, destinationOffset = 44)
        return out
    }
}
