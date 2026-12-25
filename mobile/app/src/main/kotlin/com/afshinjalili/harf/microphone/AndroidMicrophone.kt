package com.afshinjalili.harf.microphone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * The phone's microphone: 16 kHz mono 16-bit PCM, captured while [MicrophoneService] keeps Harf in
 * the foreground with Android's ongoing notification. Frames go only to the collector; nothing is
 * written to disk or sent.
 */
class AndroidMicrophone(context: Context) : Microphone {
    private val context = context.applicationContext

    @SuppressLint("MissingPermission")
    override fun frames(): Flow<ShortArray> = flow {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw MicrophoneDeniedException()
        }
        var record: AudioRecord? = null
        var serviceToken: Long? = null
        try {
            serviceToken = MicrophoneService.start(context)
            record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, CHANNEL, ENCODING, bufferSize())
            check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone did not initialize" }
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "The microphone did not start" }
            val buffer = ShortArray(FRAME)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = record.read(buffer, 0, FRAME)
                check(read >= 0) { "The microphone stopped: $read" }
                if (read > 0) emit(buffer.copyOf(read))
            }
        } catch (_: SecurityException) {
            throw MicrophoneDeniedException()
        } finally {
            runCatching {
                if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record?.release() }
            serviceToken?.let(MicrophoneService::stop)
        }
    }.flowOn(Dispatchers.IO)

    private fun bufferSize(): Int {
        val minSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        return maxOf(if (minSize > 0) minSize else 0, FRAME * 2 * 2)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

        /** 100 ms of audio. */
        const val FRAME = SAMPLE_RATE / 10
    }
}
