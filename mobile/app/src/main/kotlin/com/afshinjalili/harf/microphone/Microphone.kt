package com.afshinjalili.harf.microphone

import kotlinx.coroutines.flow.Flow

/** Where a Dictation's audio comes from. */
fun interface Microphone {
    /**
     * Audio frames, 16 kHz mono 16-bit PCM. The microphone is on while the flow is collected and off
     * as soon as the collection ends, however it ends. The frames are never stored or sent.
     *
     * Throws [MicrophoneDeniedException] when the permission is missing, and any other exception
     * when the microphone fails.
     */
    fun frames(): Flow<ShortArray>
}

/** The microphone permission is not granted. */
class MicrophoneDeniedException : Exception("The microphone permission is not granted")
