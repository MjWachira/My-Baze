package com.mybaze.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object NetworkSpeedProbe {

    suspend fun measureNetworkSpeedMbps(): Float = withContext(Dispatchers.IO) {
        val testUrls = listOf(
            "https://speed.cloudflare.com/__down?bytes=250000",
            "https://www.google.com/images/branding/googlelogo/2x/googlelogo_color_272x92dp.png",
        )
        for (testUrl in testUrls) {
            val speed = runCatching {
                val start = System.currentTimeMillis()
                val connection = URL(testUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 1_500
                connection.readTimeout = 1_500
                connection.requestMethod = "GET"
                var bytesRead = 0L
                try {
                    if (connection.responseCode in 200..299) {
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(8 * 1024)
                            while (bytesRead < 500_000L) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                bytesRead += read
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                val durationSec = (System.currentTimeMillis() - start).coerceAtLeast(100) / 1000f
                if (bytesRead > 0) {
                    val megabits = (bytesRead * 8f) / 1_000_000f
                    megabits / durationSec
                } else null
            }.getOrNull()

            if (speed != null && speed > 0.1f) {
                return@withContext speed
            }
        }
        return@withContext 3.5f // Default baseline
    }

    fun calculateBitrateMbps(fileSizeMb: Float?, durationMinutes: Int = 110): Float {
        val size = fileSizeMb ?: 1500f
        val seconds = (durationMinutes * 60).coerceAtLeast(600)
        return (size * 8f) / seconds
    }

    fun rankStreamsForNetwork(streams: List<AddonStream>, measuredMbps: Float): List<AddonStream> {
        if (streams.isEmpty()) return emptyList()

        return streams.sortedByDescending { stream ->
            val title = stream.title.uppercase(Locale.ROOT)
            val seeders = stream.seeders ?: 0
            val is4k = title.contains("4K") || title.contains("2160P") || title.contains("REMUX")
            val isCam = title.contains("CAM") || title.contains("TS") || title.contains("TELESYNC") || title.contains("CAMRIP") || title.contains("HD-TS")
            val sizeMb = stream.fileSizeMb ?: 1500f
            val reqBitrate = calculateBitrateMbps(sizeMb)

            var score = 0L

            // Network Bandwidth to Bitrate matching
            if (reqBitrate <= measuredMbps * 0.85f) {
                score += 8_000L // Fits comfortably within network speed!
            } else if (reqBitrate > measuredMbps * 1.5f) {
                score -= 10_000L // Exceeds connection capacity; likely to stutter
            }

            // Debrid instant playback bonus
            if (stream.isDebrid) score += 15_000L

            // Seeder multiplier (high seeders improve download throughput)
            score += seeders * 80L

            // CAM / TS priority for recent theater releases
            if (isCam && seeders >= 5) score += 4_000L

            // Resolution preference based on measured network speed
            when (stream.resolution) {
                "480p" -> if (measuredMbps < 3.0f) score += 3_500L else score += 1_500L
                "720p" -> if (measuredMbps in 3.0f..8.0f) score += 3_000L else score += 2_000L
                "1080p" -> if (measuredMbps >= 6.0f) score += 3_500L else score += 1_000L
                "360p" -> score += 1_000L
            }

            if (is4k) score -= 8_000L

            score
        }.distinct()
    }
}
