package com.afshinjalili.harf.model

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.afshinjalili.harf.io.awaitResponse
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Android connectivity reader backing [NetworkAvailability]. */
class AndroidNetworkAvailability(context: Context) : NetworkAvailability {
    private val appContext = context.applicationContext

    override fun isOnline(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun isUnmetered(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}

/** OkHttp streaming implementation of [ArtifactFetcher], sharing one connection pool. */
class OkHttpArtifactFetcher(
    baseClient: OkHttpClient,
) : ArtifactFetcher {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun fetch(url: String, consume: suspend (body: InputStream, contentLength: Long) -> Unit) {
        val request = Request.Builder().url(url).get().build()
        val call = client.newCall(request)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.awaitResponse().use { res ->
                if (!res.isSuccessful) {
                    throw HttpStatusException(res.code, "HTTP ${res.code} fetching $url")
                }
                val body = res.body ?: throw IOException("Empty response body for $url")
                consume(body.byteStream(), body.contentLength())
            }
        } finally {
            cancelHandle?.dispose()
        }
    }
}
