package com.mybaze.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class AddonCatalogContent(
    val addonName: String,
    val mediaType: String,
    val section: CatalogSection,
)

data class AddonStream(
    val addonName: String,
    val title: String,
    val url: String?,
    val externalUrl: String?,
    val infoHash: String?,
    val fileIndex: Int?,
    val trackers: List<String>,
    val requestHeaders: Map<String, String>,
    val seeders: Int? = null,
    val isDebrid: Boolean = false,
    val resolution: String? = null,
    val fileSizeMb: Float? = null,
    val isCam: Boolean = false,
)

class StremioAddonRepository {
    suspend fun loadSeriesEpisodes(movie: Movie): List<TvEpisode> = withContext(Dispatchers.IO) {
        val manifestUrl = movie.sourceAddonManifest ?: return@withContext emptyList()
        val itemId = movie.sourceItemId ?: return@withContext emptyList()
        val manifest = requestJson(manifestUrl)
        val resources = manifest.optJSONArray("resources") ?: return@withContext emptyList()
        val supportsMeta = (0 until resources.length()).any { index ->
            when (val resource = resources.opt(index)) {
                is String -> resource == "meta"
                is JSONObject -> resource.optString("name") == "meta"
                else -> false
            }
        }
        if (!supportsMeta) return@withContext emptyList()
        val response = requestJson(resourceEndpoint(manifestUrl, "meta", "series", itemId))
        val videos = response.optJSONObject("meta")?.optJSONArray("videos") ?: return@withContext emptyList()
        (0 until videos.length()).mapNotNull { index ->
            val video = videos.optJSONObject(index) ?: return@mapNotNull null
            val episodeNumber = video.optInt("episode", -1)
            val seasonNumber = video.optInt("season", -1)
            if (episodeNumber <= 0 || seasonNumber < 0) return@mapNotNull null
            val thumbnail = video.optString("thumbnail").takeUnless { it.isBlank() || it == "null" }
            val date = video.optString("released")
            TvEpisode(
                number = episodeNumber,
                name = video.optString("title").ifBlank { "Episode $episodeNumber" },
                airDate = date.takeIf { it.length >= 4 }?.take(10) ?: "Date TBA",
                overview = video.optString("overview").ifBlank { video.optString("description") },
                stillUrl = thumbnail?.let { resolveImageUrl(manifestUrl, it) },
                seasonNumber = seasonNumber,
            )
        }.sortedWith(compareBy<TvEpisode> { it.seasonNumber }.thenBy { it.number })
    }

    suspend fun loadCatalogs(manifestUrls: Collection<String>): List<AddonCatalogContent> = coroutineScope {
        manifestUrls.distinct().map { manifestUrl ->
            async<List<AddonCatalogContent>> {
                try {
                    loadAddonCatalogs(manifestUrl)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll().flatten()
    }

    suspend fun loadStreams(
        movie: Movie,
        manifestUrls: Collection<String>,
        imdbId: String?,
        episode: Pair<Int, Int>? = null,
    ): List<AddonStream> = coroutineScope {
        val type = if (movie.type == "TV Series") "series" else "movie"
        manifestUrls.distinct().map { manifestUrl ->
            async<List<AddonStream>> {
                try {
                    val manifest = requestJson(manifestUrl)
                    val addonName = manifest.optString("name").ifBlank { URI(manifestUrl).host ?: "Add-on" }
                    val resources = manifest.optJSONArray("resources") ?: return@async emptyList<AddonStream>()
                    val streamResources = (0 until resources.length()).mapNotNull { index ->
                        val resource = resources.opt(index)
                        when {
                            resource is String && resource == "stream" -> JSONObject().put("name", "stream")
                            resource is JSONObject && resource.optString("name") == "stream" -> resource
                            else -> null
                        }
                    }
                    if (streamResources.isEmpty()) return@async emptyList<AddonStream>()

                    val baseIds = if (movie.sourceAddonManifest != null && movie.sourceItemId != null) {
                        listOf(movie.sourceItemId)
                    } else {
                        listOfNotNull(imdbId, movie.id.toString()).distinct()
                    }
                    val ids = episode?.let { (season, episodeNumber) ->
                        baseIds.map { "$it:$season:$episodeNumber" }
                    } ?: baseIds
                    val selectedResource = streamResources.firstNotNullOfOrNull { resource ->
                        val supportedTypes = resource.optJSONArray("types")
                        if (supportedTypes != null && (0 until supportedTypes.length()).none { supportedTypes.optString(it) == type }) return@firstNotNullOfOrNull null
                        val prefixes = resource.optJSONArray("idPrefixes")
                        if (prefixes == null || prefixes.length() == 0) resource to ids.first()
                        else ids.firstNotNullOfOrNull { candidate ->
                            if ((0 until prefixes.length()).any { candidate.startsWith(prefixes.optString(it)) }) resource to candidate else null
                        }
                    } ?: return@async emptyList<AddonStream>()

                    val (resource, itemId) = selectedResource
                    val response = requestJson(resourceEndpoint(manifestUrl, "stream", type, itemId))
                    val streams = response.optJSONArray("streams") ?: return@async emptyList<AddonStream>()
                    buildList<AddonStream> {
                        for (streamIndex in 0 until streams.length()) {
                            val stream = streams.optJSONObject(streamIndex) ?: continue
                            var rawUrl = stream.optString("url").takeUnless { it.isBlank() || it == "null" }
                            val externalUrl = stream.optString("externalUrl").takeUnless { it.isBlank() || it == "null" }
                            var infoHash = stream.optString("infoHash").takeUnless { it.isBlank() || it == "null" }
                            val trackers = mutableListOf<String>()
                            val sourceArray = stream.optJSONArray("sources")
                            if (sourceArray != null) {
                                for (sIndex in 0 until sourceArray.length()) {
                                    sourceArray.optString(sIndex).takeIf { it.isNotBlank() }?.let { trackers.add(it) }
                                }
                            }
                            if (rawUrl != null && rawUrl.startsWith("magnet:", ignoreCase = true)) {
                                if (infoHash == null) {
                                    infoHash = extractInfoHashFromMagnet(rawUrl)
                                }
                                trackers.addAll(extractTrackersFromMagnet(rawUrl))
                                rawUrl = null
                            }
                            if (rawUrl == null && externalUrl == null && infoHash == null) continue
                            val title = stream.optString("description")
                                .ifBlank { stream.optString("title") }
                                .ifBlank { stream.optString("name") }
                                .ifBlank { "Available source" }
                            val requestHeaders = buildMap {
                                val headers = stream.optJSONObject("behaviorHints")
                                    ?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                                if (headers != null) {
                                    val keys = headers.keys()
                                    while (keys.hasNext()) {
                                        val key = keys.next()
                                        put(key, headers.optString(key))
                                    }
                                }
                            }
                            val seeders = extractSeeders(title)
                            val isDebrid = detectDebrid(title, rawUrl)
                            val resolution = extractResolution(title)
                            val fileSizeMb = extractFileSizeMb(title)
                            val isCam = detectCam(title)
                            add(
                                AddonStream(
                                    addonName = addonName,
                                    title = title,
                                    url = rawUrl,
                                    externalUrl = externalUrl,
                                    infoHash = infoHash,
                                    fileIndex = when {
                                        stream.has("fileIdx") -> stream.optInt("fileIdx")
                                        stream.has("fileIndex") -> stream.optInt("fileIndex")
                                        else -> null
                                    },
                                    trackers = trackers.distinct(),
                                    requestHeaders = requestHeaders,
                                    seeders = seeders,
                                    isDebrid = isDebrid,
                                    resolution = resolution,
                                    fileSizeMb = fileSizeMb,
                                    isCam = isCam,
                                ),
                            )
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList<AddonStream>()
                }
            }
        }.awaitAll().flatten().sortedWith(
            compareByDescending<AddonStream> { stream ->
                var score = 0
                if (stream.isDebrid) score += 100_000
                score += (stream.seeders ?: 0) * 10
                if (stream.url != null) score += 5_000
                if (stream.infoHash != null) score += 1_000
                score
            },
        )
    }

    private fun extractSeeders(text: String): Int? {
        val patterns = listOf(
            Regex("[👤⚙️]\\s*(\\d+)"),
            Regex("(?i)(?:seeders|seeds|s):?\\s*(\\d+)"),
            Regex("(?i)(\\d+)\\s*(?:seeders|seeds)"),
        )
        for (pattern in patterns) {
            val match = pattern.find(text)
            if (match != null) {
                val count = match.groupValues[1].toIntOrNull()
                if (count != null) return count
            }
        }
        return null
    }

    private fun detectDebrid(title: String, url: String?): Boolean {
        if (url != null && !url.contains("127.0.0.1") && !url.contains("localhost")) return true
        val keywords = listOf("[RD", "[AD", "[PM", "[DL", "RealDebrid", "AllDebrid", "Premiumize", "DebridLink", "⚙️ RD", "⚙️ AD", "⚙️ PM", "Debrid")
        return keywords.any { title.contains(it, ignoreCase = true) }
    }

    private fun extractResolution(text: String): String? {
        return when {
            text.contains("4K", ignoreCase = true) || text.contains("2160p", ignoreCase = true) -> "4K"
            text.contains("1080p", ignoreCase = true) || text.contains("FHD", ignoreCase = true) -> "1080p"
            text.contains("720p", ignoreCase = true) || text.contains("HD", ignoreCase = true) -> "720p"
            text.contains("480p", ignoreCase = true) || text.contains("SD", ignoreCase = true) -> "480p"
            else -> null
        }
    }

    private suspend fun loadAddonCatalogs(manifestUrl: String): List<AddonCatalogContent> {
        val manifest = requestJson(manifestUrl)
        val addonName = manifest.optString("name").ifBlank { URI(manifestUrl).host ?: "Add-on" }
        val resources = manifest.optJSONArray("resources") ?: return emptyList()
        val providesCatalogs = (0 until resources.length()).any { index ->
            val resource = resources.opt(index)
            when (resource) {
                is String -> resource == "catalog"
                is JSONObject -> resource.optString("name") == "catalog"
                else -> false
            }
        }
        if (!providesCatalogs) return emptyList()

        val catalogDefs = manifest.optJSONArray("catalogs") ?: return emptyList()
        return coroutineScope {
            (0 until catalogDefs.length()).mapNotNull { index ->
                val definition = catalogDefs.optJSONObject(index) ?: return@mapNotNull null
                val type = normalizeType(definition.optString("type")) ?: return@mapNotNull null
                val id = definition.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = definition.optString("name").ifBlank { id }
                async {
                    try {
                        val endpoint = catalogEndpoint(manifestUrl, type, id)
                        val response = requestJson(endpoint)
                        val metas = response.optJSONArray("metas") ?: return@async null
                        val movies = buildList {
                            for (metaIndex in 0 until metas.length()) {
                                val meta = metas.optJSONObject(metaIndex) ?: continue
                                val movie = parseMeta(meta, type, manifestUrl) ?: continue
                                add(movie)
                            }
                        }
                        if (movies.isEmpty()) null
                        else AddonCatalogContent(addonName, type, CatalogSection("$addonName · $title", movies))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun requestJson(url: String): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("accept", "application/json")
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) error("Add-on request failed (HTTP $status).")
            JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun catalogEndpoint(manifestUrl: String, type: String, id: String): String {
        return resourceEndpoint(manifestUrl, "catalog", type, id)
    }

    private fun resourceEndpoint(manifestUrl: String, resource: String, type: String, id: String): String {
        val uri = URI(manifestUrl)
        val basePath = uri.rawPath.orEmpty().removeSuffix("/manifest.json").trimEnd('/')
        val encodedType = URLEncoder.encode(type, Charsets.UTF_8.name()).replace("+", "%20")
        val encodedId = URLEncoder.encode(id, Charsets.UTF_8.name()).replace("+", "%20")
        val path = "$basePath/$resource/$encodedType/$encodedId.json"
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "${uri.scheme}://${uri.rawAuthority}$path$query"
    }

    private fun parseMeta(meta: JSONObject, catalogType: String, manifestUrl: String): Movie? {
        val sourceItemId = meta.optString("id").takeIf { it.isNotBlank() } ?: return null
        val id = sourceItemId.hashCode()
        val title = meta.optString("name").ifBlank { return null }
        val type = normalizeType(meta.optString("type")).let { it ?: catalogType }
        val releaseInfo = meta.optString("releaseInfo").ifBlank { meta.optString("year") }
        val genres = meta.optJSONArray("genres")
        val genre = genres?.optString(0)?.takeIf { it.isNotBlank() } ?: if (type == "series") "Series" else "Movie"
        val poster = meta.optString("poster").takeUnless { it.isBlank() || it == "null" }
        val backdrop = meta.optString("background").takeUnless { it.isBlank() || it == "null" }
        val rating = meta.optString("imdbRating").toDoubleOrNull()
        return Movie(
            id = id,
            title = title,
            year = releaseInfo.take(4).ifBlank { "—" },
            genre = genre,
            description = meta.optString("description", "No description available."),
            posterUrl = poster?.let { resolveImageUrl(manifestUrl, it) },
            backdropUrl = backdrop?.let { resolveImageUrl(manifestUrl, it) },
            type = if (type == "series") "TV Series" else "Movie",
            rating = rating,
            sourceAddonManifest = manifestUrl,
            sourceItemId = sourceItemId,
        )
    }

    private fun resolveImageUrl(manifestUrl: String, imageUrl: String): String =
        runCatching { URI(manifestUrl).resolve(imageUrl).toString() }.getOrDefault(imageUrl)

    private fun normalizeType(value: String): String? = when (value.lowercase()) {
        "movie" -> "movie"
        "series", "tv" -> "series"
        else -> null
    }

    private fun extractFileSizeMb(text: String): Float? {
        val match = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*(GB|MB)").find(text) ?: return null
        val value = match.groupValues[1].toFloatOrNull() ?: return null
        val unit = match.groupValues[2].uppercase(Locale.ROOT)
        return if (unit == "GB") value * 1024f else value
    }

    private fun detectCam(title: String): Boolean {
        val upper = title.uppercase(Locale.ROOT)
        return upper.contains("CAM") || upper.contains("TS") || upper.contains("TELESYNC") || upper.contains("CAMRIP") || upper.contains("HD-TS")
    }

    private fun extractInfoHashFromMagnet(url: String): String? {
        if (!url.startsWith("magnet:", ignoreCase = true)) return null
        val match = Regex("(?i)urn:btih:([a-f0-9]{40}|[a-z2-7]{32})").find(url) ?: return null
        val hash = match.groupValues[1]
        return if (hash.length == 32) base32ToHex(hash) else hash.lowercase(Locale.ROOT)
    }

    private fun extractTrackersFromMagnet(url: String): List<String> {
        if (!url.startsWith("magnet:", ignoreCase = true)) return emptyList()
        return url.split('&', ';').mapNotNull { param ->
            if (param.startsWith("tr=", ignoreCase = true) || param.contains("?tr=", ignoreCase = true)) {
                runCatching { java.net.URLDecoder.decode(param.substringAfter("tr="), Charsets.UTF_8.name()) }.getOrNull()
            } else null
        }
    }

    private fun base32ToHex(base32: String): String {
        val base32Chars = "abcdefghijklmnopqrstuvwxyz234567"
        var bits = ""
        for (char in base32.lowercase(Locale.ROOT)) {
            val valIdx = base32Chars.indexOf(char)
            if (valIdx >= 0) {
                bits += valIdx.toString(2).padStart(5, '0')
            }
        }
        val bytes = ByteArray(bits.length / 8)
        for (i in bytes.indices) {
            bytes[i] = bits.substring(i * 8, (i + 1) * 8).toInt(2).toByte()
        }
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
