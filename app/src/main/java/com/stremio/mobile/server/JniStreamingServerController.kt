package com.stremio.mobile.server

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Small host wrapper for the upstream stream-server JNI entry points. */
class JniStreamingServerController(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        private const val STREAM_SERVER_PORT = 11_470
        private const val SERVER_READY_TIMEOUT_MS = 5_000L

        init {
            System.loadLibrary("stream_server")
        }

        @JvmStatic
        private external fun startServerNative(context: Context, configDir: String, cacheDir: String, port: Int): String?

        @JvmStatic
        private external fun stopServerNative()

        @JvmStatic
        private external fun getServerUrlNative(): String?
    }

    suspend fun start(): String = withContext(Dispatchers.IO) {
        val configDir = File(appContext.filesDir, "stream-server").apply { mkdirs() }
        val cacheDir = File(appContext.cacheDir, "stream-server").apply { mkdirs() }
        val baseUrl = startServerNative(appContext, configDir.absolutePath, cacheDir.absolutePath, STREAM_SERVER_PORT)
            ?: getServerUrlNative()
            ?: error("The native stream server did not return a local address.")

        val deadline = System.currentTimeMillis() + SERVER_READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (serverResponds(baseUrl)) return@withContext baseUrl.trimEnd('/')
            delay(150)
        }
        stopServerNative()
        error("The native stream server started but did not answer on its local port.")
    }

    fun stopInBackground() {
        Thread({ runCatching { stopServerNative() } }, "stream-server-stop").apply {
            isDaemon = true
            start()
        }
    }

    private fun serverResponds(baseUrl: String): Boolean = runCatching {
        val connection = URL("${baseUrl.trimEnd('/')}/settings").openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 600
        connection.readTimeout = 600
        try {
            connection.responseCode in 200..499
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)
}
