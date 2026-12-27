package com.afshinjalili.harf.microphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.afshinjalili.harf.R
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps Harf in the foreground, as a microphone-type foreground service with Android's ongoing
 * notification, while a Dictation listens.
 */
class MicrophoneService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        }
        val (waiting, shouldStop) = synchronized(lock) {
            running = this
            latestStartId = startId
            val waiter = pending
            pending = null
            waiter to (started.isFailure || !wanted)
        }
        waiting?.let { w -> started.fold({ w.complete(Unit) }, { w.completeExceptionally(it) }) }
        if (shouldStop) stopSelfResult(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        synchronized(lock) {
            if (running === this) {
                running = null
                latestStartId = NO_START_ID
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.microphone_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.microphone_notification))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "microphone"
        private const val NOTIFICATION_ID = 1
        private const val NO_START_ID = -1

        private val lock = Any()
        private var pending: CompletableDeferred<Unit>? = null
        private var activeToken = 0L
        private var wanted = false
        private var running: MicrophoneService? = null
        private var latestStartId = NO_START_ID

        suspend fun start(context: Context): Long {
            val waiting = CompletableDeferred<Unit>()
            val token = synchronized(lock) {
                val next = ++activeToken
                pending = waiting
                wanted = true
                next
            }
            try {
                context.startForegroundService(Intent(context, MicrophoneService::class.java))
                withTimeoutOrNull(5.seconds) { waiting.await() }
                    ?: error("The microphone service did not start in time")
            } catch (t: Throwable) {
                stop(token)
                throw t
            }
            return token
        }

        fun stop(token: Long) {
            val (toStop, startId) = synchronized(lock) {
                if (token != activeToken) return
                wanted = false
                pending = null
                running to latestStartId
            }
            if (toStop != null) {
                if (startId != NO_START_ID) {
                    toStop.stopSelfResult(startId)
                } else {
                    toStop.stopSelf()
                }
            }
        }
    }
}
