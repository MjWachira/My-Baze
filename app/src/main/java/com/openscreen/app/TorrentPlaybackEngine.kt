package com.mybaze.app

import android.content.Context
import android.os.Build
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import com.stremio.mobile.server.JniStreamingServerController
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.torrent_flags_t
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Owns one torrent session and exposes verified pieces to Media3 through a local HTTP range URL. */
class TorrentPlaybackEngine(context: Context) {
    private val appContext = context.applicationContext

    suspend fun start(stream: AddonStream, onStatus: (String) -> Unit = {}): TorrentPlaybackSession = withContext(Dispatchers.IO) {
        if (Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "armeabi-v7a" }) {
            try {
                return@withContext startWithNativeServer(stream, onStatus)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { onStatus("Native player handoff failed; trying compatibility stream…") }
            } catch (_: LinkageError) {
                withContext(Dispatchers.Main) { onStatus("Native player is unavailable; trying compatibility stream…") }
            }
        }

        val hash = stream.infoHash?.trim()?.lowercase(Locale.ROOT)
            ?: error("This torrent source does not include an info hash.")
        require(hash.matches(Regex("[a-f0-9]{40}"))) { "The add-on returned an invalid torrent info hash." }

        val saveDir = File(appContext.cacheDir, "torrent-streams/$hash").apply { mkdirs() }
        val manager = SessionManager()
        val loopback = InetAddress.getByName("127.0.0.1")
        val server = ServerSocket().apply { bind(InetSocketAddress(loopback, 0)) }
        val closed = AtomicBoolean(false)
        var handle: TorrentHandle? = null
        try {
            manager.start()
            manager.download(magnetUri(hash, stream.trackers), saveDir, torrent_flags_t())
            val infoHash = Sha1Hash.parseHex(hash)
            val metadataDeadline = System.currentTimeMillis() + METADATA_TIMEOUT_MS
            var lastStatusAt = 0L
            while (System.currentTimeMillis() < metadataDeadline) {
                handle = manager.find(infoHash)
                val info = handle?.torrentFile()
                if (info != null && info.isValid) break
                val now = System.currentTimeMillis()
                if (now - lastStatusAt >= 1_000) {
                    lastStatusAt = now
                    val torrentStatus = runCatching { handle?.status(true) }.getOrNull()
                    val peerText = torrentStatus?.numPeers()?.let { "$it peers" } ?: "searching for peers"
                    val rate = torrentStatus?.downloadRate()?.let { " · ${it / 1024} KB/s" }.orEmpty()
                    withContext(Dispatchers.Main) { onStatus("Finding torrent metadata · $peerText$rate") }
                }
                kotlinx.coroutines.delay(250)
            }
            val torrentHandle = handle ?: error("No torrent peers responded. Try another source or check your connection.")
            val info = torrentHandle.torrentFile()?.takeIf(TorrentInfo::isValid)
                ?: error("Torrent metadata did not arrive. This source may have no active peers; try another source.")
            val files = info.files()
            val fileIndex = stream.fileIndex?.takeIf { it in 0 until files.numFiles() }
                ?: findLargestVideoFile(files)
                ?: error("This torrent does not contain a playable video file.")
            val relativePath = files.filePath(fileIndex)
            val mediaFile = File(saveDir, relativePath)
            val canonicalRoot = saveDir.canonicalFile
            require(mediaFile.canonicalFile.toPath().startsWith(canonicalRoot.toPath())) { "The torrent contains an unsafe file path." }
            val fileLength = files.fileSize(fileIndex)
            require(fileLength > 0L) { "The selected torrent file is empty." }

            val priorities = Array(files.numFiles()) { index ->
                if (index == fileIndex) Priority.DEFAULT else Priority.IGNORE
            }
            torrentHandle.prioritizeFiles(priorities)
            val firstPiece = (files.fileOffset(fileIndex) / info.pieceLength()).toInt()
            val lastPiece = ((files.fileOffset(fileIndex) + fileLength - 1) / info.pieceLength()).toInt()
            torrentHandle.setSequentialRange(firstPiece, lastPiece)

            val headPiecesCount = (HEAD_TAIL_BYTES / info.pieceLength()).toInt().coerceAtLeast(1)
            val headEndPiece = minOf(lastPiece, firstPiece + headPiecesCount)
            val tailStartPiece = maxOf(firstPiece, lastPiece - headPiecesCount)

            for (p in firstPiece..headEndPiece) {
                torrentHandle.setPieceDeadline(p, 500)
            }
            for (p in tailStartPiece..lastPiece) {
                torrentHandle.setPieceDeadline(p, 1000)
            }

            val firstPieceDeadline = System.currentTimeMillis() + FIRST_PIECE_TIMEOUT_MS
            lastStatusAt = 0L
            while (!torrentHandle.havePiece(firstPiece) && System.currentTimeMillis() < firstPieceDeadline) {
                val now = System.currentTimeMillis()
                val torrentStatus = runCatching { torrentHandle.status(true) }.getOrNull()
                val peerText = torrentStatus?.numPeers()?.let { "$it peers" } ?: "searching for peers"
                val rate = torrentStatus?.downloadRate()?.let { " · ${it / 1024} KB/s" }.orEmpty()
                val totalPiecesToBuf = (headEndPiece - firstPiece + 1).coerceAtLeast(1)
                val havePieces = (firstPiece..headEndPiece).count { torrentHandle.havePiece(it) }
                val pct = ((havePieces.toFloat() / totalPiecesToBuf) * 100f).coerceIn(0f, 99f)
                if (now - lastStatusAt >= 500) {
                    lastStatusAt = now
                    withContext(Dispatchers.Main) { onStatus("Buffering ${pct.toInt()}% · $peerText$rate") }
                }
                kotlinx.coroutines.delay(150)
            }
            if (!torrentHandle.havePiece(firstPiece)) {
                error("Peers were found, but the first video chunk did not arrive. Try a source with more seeders.")
            }
            withContext(Dispatchers.Main) { onStatus("Starting playback…") }

            val acceptThread = Thread({
                while (!closed.get()) {
                    try {
                        val client = server.accept()
                        Thread({
                            runCatching {
                                serveRange(
                                    client,
                                    mediaFile,
                                    fileLength,
                                    files.fileOffset(fileIndex),
                                    info.pieceLength(),
                                    info.numPieces(),
                                    torrentHandle,
                                    closed,
                                )
                            }
                        }, "torrent-http-client").apply {
                            isDaemon = true
                            start()
                        }
                    } catch (_: Exception) {
                        if (!closed.get()) Thread.sleep(100)
                    }
                }
            }, "torrent-http-server").apply {
                isDaemon = true
                start()
            }

            val extension = files.fileName(fileIndex).substringAfterLast('.', "mp4").lowercase(Locale.ROOT)
            TorrentPlaybackSession(
                url = "http://127.0.0.1:${server.localPort}/stream.$extension",
                title = files.fileName(fileIndex),
                closeAction = {
                    if (closed.compareAndSet(false, true)) {
                        runCatching { server.close() }
                        Thread({ runCatching { manager.stop() } }, "torrent-session-stop").apply { isDaemon = true; start() }
                        runCatching { acceptThread.join(1_000) }
                    }
                },
            )
        } catch (error: Throwable) {
            runCatching { server.close() }
            runCatching { manager.stop() }
            throw error
        }
    }

    private suspend fun startWithNativeServer(
        stream: AddonStream,
        onStatus: (String) -> Unit,
    ): TorrentPlaybackSession {
        val hash = stream.infoHash?.trim()?.lowercase(Locale.ROOT)
            ?: error("This torrent source does not include an info hash.")
        require(hash.matches(Regex("[a-f0-9]{40}"))) { "The add-on returned an invalid torrent info hash." }
        withContext(Dispatchers.Main) { onStatus("Starting Stremio-compatible stream server…") }
        val controller = JniStreamingServerController(appContext)
        val baseUrl = controller.start()
        val fileIndex = stream.fileIndex ?: -1
        val trackerQuery = stream.trackers
            .distinct()
            .filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") }
            .joinToString("&") { "tr=${URLEncoder.encode(it, Charsets.UTF_8.name())}" }
            .takeIf(String::isNotBlank)
            ?.let { "?$it" }
            .orEmpty()
        withContext(Dispatchers.Main) { onStatus("Native server ready · opening Torrentio stream…") }
        return TorrentPlaybackSession(
            url = "$baseUrl/$hash/$fileIndex$trackerQuery",
            title = stream.title,
            closeAction = controller::stopInBackground,
        )
    }

    private fun findLargestVideoFile(files: org.libtorrent4j.FileStorage): Int? {
        val extensions = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "mpeg", "mpg")
        return (0 until files.numFiles())
            .filter { files.fileName(it).substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions }
            .maxByOrNull(files::fileSize)
    }

    private fun magnetUri(hash: String, trackers: List<String>): String = buildString {
        append("magnet:?xt=urn:btih:").append(hash)
        trackers.distinct().filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") }
            .forEach { append("&tr=").append(URLEncoder.encode(it, Charsets.UTF_8.name())) }
    }

    private fun serveRange(
        client: Socket,
        file: File,
        fileLength: Long,
        fileTorrentOffset: Long,
        pieceLength: Int,
        totalPieces: Int,
        handle: TorrentHandle,
        closed: AtomicBoolean,
    ) {
        client.use { socket ->
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val request = readLine(input) ?: return
            var rangeHeader: String? = null
            while (true) {
                val header = readLine(input) ?: break
                if (header.isEmpty()) break
                if (header.startsWith("Range:", ignoreCase = true)) rangeHeader = header.substringAfter(':').trim()
            }
            if (!request.startsWith("GET ") && !request.startsWith("HEAD ")) {
                writeResponse(output, "405 Method Not Allowed", "Allow: GET, HEAD\r\n", ByteArray(0))
                return
            }
            val range = parseRange(rangeHeader, fileLength)
            if (range == null) {
                writeResponse(output, "416 Range Not Satisfiable", "Content-Range: bytes */$fileLength\r\n", ByteArray(0))
                return
            }
            val (start, end) = range
            val contentLength = end - start + 1
            val partial = rangeHeader != null
            val status = if (partial) "206 Partial Content" else "200 OK"
            val headers = buildString {
                val extension = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val contentType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
                append("Content-Type: $contentType\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: $contentLength\r\n")
                if (partial) append("Content-Range: bytes $start-$end/$fileLength\r\n")
                append("Connection: close\r\n")
            }
            output.write("HTTP/1.1 $status\r\n$headers\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
            if (request.startsWith("HEAD ")) return

            RandomAccessFile(file, "r").use { source ->
                source.seek(start)
                var cursor = start
                val buffer = ByteArray(64 * 1024)
                while (cursor <= end && !closed.get()) {
                    val chunkEnd = minOf(end, cursor + buffer.size - 1)
                    if (!waitForPieces(cursor, chunkEnd, fileTorrentOffset, pieceLength, totalPieces, handle, closed)) return
                    val count = minOf(buffer.size.toLong(), end - cursor + 1).toInt()
                    source.seek(cursor)
                    val read = source.read(buffer, 0, count)
                    if (read <= 0) return
                    output.write(buffer, 0, read)
                    output.flush()
                    cursor += read
                }
            }
        }
    }

    private fun waitForPieces(
        localStart: Long,
        localEnd: Long,
        fileTorrentOffset: Long,
        pieceLength: Int,
        totalPieces: Int,
        handle: TorrentHandle,
        closed: AtomicBoolean,
    ): Boolean {
        val firstPiece = ((fileTorrentOffset + localStart) / pieceLength).toInt()
        val lastPiece = ((fileTorrentOffset + localEnd) / pieceLength).toInt()
        if (totalPieces <= 0 || firstPiece < 0 || lastPiece >= totalPieces || lastPiece < firstPiece) return false
        val windowEnd = minOf(totalPieces - 1, lastPiece + 15)
        for (piece in firstPiece..windowEnd) {
            if (!handle.havePiece(piece)) {
                val deadlineMs = if (piece <= lastPiece) 250 else 1000
                handle.setPieceDeadline(piece, deadlineMs)
            }
        }
        val now = System.currentTimeMillis()
        val deadline = now + PIECE_TIMEOUT_MS
        while (!closed.get() && System.currentTimeMillis() < deadline) {
            if ((firstPiece..lastPiece).all(handle::havePiece)) return true
            Thread.sleep(100)
        }
        return (firstPiece..lastPiece).all(handle::havePiece)
    }

    private fun parseRange(header: String?, length: Long): Pair<Long, Long>? {
        if (header == null) return 0L to (length - 1)
        val value = header.substringAfter("bytes=", "").substringBefore(',').trim()
        val startText = value.substringBefore('-', "")
        val endText = value.substringAfter('-', "")
        if (startText.isBlank()) {
            val suffixLength = endText.toLongOrNull()?.coerceAtMost(length) ?: return null
            if (suffixLength <= 0) return null
            return (length - suffixLength) to (length - 1)
        }
        val start = startText.toLongOrNull() ?: return null
        val end = endText.toLongOrNull()?.coerceAtMost(length - 1) ?: (length - 1)
        if (start < 0 || start >= length || end < start) return null
        return start to end
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ArrayList<Byte>()
        while (bytes.size < 16_384) {
            val next = input.read()
            if (next < 0) return if (bytes.isEmpty()) null else bytes.toByteArray().toString(Charsets.ISO_8859_1).trimEnd('\r')
            if (next == '\n'.code) break
            bytes += next.toByte()
        }
        return bytes.toByteArray().toString(Charsets.ISO_8859_1).trimEnd('\r')
    }

    private fun writeResponse(output: BufferedOutputStream, status: String, headers: String, body: ByteArray) {
        output.write("HTTP/1.1 $status\r\n$headers Content-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private companion object {
        const val HEAD_TAIL_BYTES = 5 * 1024 * 1024L
        const val METADATA_TIMEOUT_MS = 60_000L
        const val FIRST_PIECE_TIMEOUT_MS = 90_000L
        const val PIECE_TIMEOUT_MS = 300_000L
    }
}

data class TorrentPlaybackSession(
    val url: String,
    val title: String,
    private val closeAction: () -> Unit,
) : AutoCloseable {
    override fun close() = closeAction()
}
