package com.mybaze.app

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.*
import org.libtorrent4j.Priority
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class DownloadTask(
    val id: String,
    val title: String,
    val isTorrent: Boolean,
    val progress: Float = 0f,
    val speed: String = "0 KB/s",
    val peers: Int = 0,
    val status: String = "Queued",
    val localFilePath: String? = null,
)

class TorrentDownloadManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val tasksMap = ConcurrentHashMap<String, DownloadTask>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    companion object {
        @Volatile private var sharedInstance: TorrentDownloadManager? = null

        fun get(context: Context): TorrentDownloadManager = sharedInstance ?: synchronized(this) {
            sharedInstance ?: TorrentDownloadManager(context).also { sharedInstance = it }
        }
    }

    fun getTasks(): List<DownloadTask> = tasksMap.values.toList()

    fun startDownload(stream: AddonStream) {
        val id = stream.infoHash ?: stream.url ?: return
        if (tasksMap[id]?.status == "Completed" || activeJobs[id]?.isActive == true) return

        val title = stream.title.ifBlank { "Download" }
        tasksMap[id] = DownloadTask(id = id, title = title, isTorrent = stream.infoHash != null, status = "Starting...")

        runCatching {
            val intent = android.content.Intent(appContext, DownloadForegroundService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (stream.infoHash != null) {
                    downloadTorrent(stream, id)
                } else if (stream.url != null) {
                    downloadDirectUrl(stream.url, title, id)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                markFailed(id, e.message)
            } catch (e: LinkageError) {
                markFailed(id, e.message ?: "Torrent engine could not load")
            }
        }
        activeJobs[id] = job
        job.start()
    }

    private suspend fun downloadTorrent(stream: AddonStream, taskId: String) {
        val hash = stream.infoHash?.trim()?.lowercase(Locale.ROOT) ?: return
        val saveDir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.filesDir, "MyBazeDownloads/$hash").apply { mkdirs() }
        val manager = SessionManager()
        val closed = AtomicBoolean(false)

        try {
            manager.start()
            manager.download(magnetUri(hash, stream.trackers), saveDir, torrent_flags_t())
            val infoHash = Sha1Hash.parseHex(hash)

            val currentTask1 = tasksMap[taskId] ?: return
            tasksMap[taskId] = currentTask1.copy(status = "Finding metadata...")

            val deadline = System.currentTimeMillis() + 90_000L
            var handle: TorrentHandle? = null
            while (System.currentTimeMillis() < deadline && !closed.get()) {
                handle = manager.find(infoHash)
                val info = handle?.torrentFile()
                if (info != null && info.isValid) break
                delay(500)
            }

            val torrentHandle = handle ?: error("Torrent metadata timeout.")
            val info = torrentHandle.torrentFile()?.takeIf(TorrentInfo::isValid) ?: error("Invalid torrent metadata.")
            val files = info.files()
            val fileIndex = stream.fileIndex?.takeIf { it in 0 until files.numFiles() }
                ?: findLargestVideoFile(files)
                ?: error("No playable video file found in torrent.")

            val relativePath = files.filePath(fileIndex)
            val mediaFile = File(saveDir, relativePath)
            val fileLength = files.fileSize(fileIndex)

            val priorities = Array(files.numFiles()) { index ->
                if (index == fileIndex) Priority.DEFAULT else Priority.IGNORE
            }
            torrentHandle.prioritizeFiles(priorities)
            val fileOffset = files.fileOffset(fileIndex)
            val firstPiece = (fileOffset / info.pieceLength()).toInt()
            val lastPiece = ((fileOffset + fileLength - 1) / info.pieceLength()).toInt()
            torrentHandle.setSequentialRange(firstPiece, lastPiece)

            val currentTask2 = tasksMap[taskId] ?: return
            tasksMap[taskId] = currentTask2.copy(status = "Downloading...")

            while (!closed.get()) {
                val st = runCatching { torrentHandle.status(true) }.getOrNull()
                if (st != null) {
                    val completedPieces = (firstPiece..lastPiece).count(torrentHandle::havePiece)
                    val neededPieces = lastPiece - firstPiece + 1
                    val progress = completedPieces * 100f / neededPieces
                    val speedKb = st.downloadRate() / 1024
                    val speedStr = if (speedKb > 1024) "${String.format(Locale.ROOT, "%.1f", speedKb / 1024f)} MB/s" else "$speedKb KB/s"
                    val peers = st.numPeers()

                    val cur = tasksMap[taskId] ?: break
                    tasksMap[taskId] = cur.copy(
                        progress = progress,
                        speed = speedStr,
                        peers = peers,
                        status = if (completedPieces == neededPieces) "Completed" else "Downloading...",
                        localFilePath = if (completedPieces == neededPieces) mediaFile.absolutePath else null,
                    )

                    if (completedPieces == neededPieces) {
                        break
                    }
                }
                delay(1_000)
            }
        } finally {
            closed.set(true)
            runCatching { manager.stop() }
            activeJobs.remove(taskId)
        }
    }

    private suspend fun downloadDirectUrl(urlStr: String, title: String, taskId: String) = withContext(Dispatchers.IO) {
        val moviesDir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.filesDir, "MyBazeDownloads").apply { mkdirs() }
        val safeName = title.replace(Regex("[^a-zA-Z0-9.-]"), "_") + ".mp4"
        val outputFile = File(moviesDir, safeName)

        val connection = URL(urlStr).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        val fileLength = connection.contentLengthLong

        val cur1 = tasksMap[taskId] ?: return@withContext
        tasksMap[taskId] = cur1.copy(status = "Downloading...")

        connection.inputStream.use { input ->
            outputFile.outputStream().use { output ->
                val buffer = ByteArray(8 * 1024)
                var downloaded = 0L
                var lastTime = System.currentTimeMillis()
                var lastBytes = 0L

                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    downloaded += read

                    val progress = if (fileLength > 0) (downloaded * 100f) / fileLength else 0f
                    val now = System.currentTimeMillis()
                    if (now - lastTime >= 1_000) {
                        val diff = downloaded - lastBytes
                        val speedKb = diff / 1024
                        val speedStr = if (speedKb > 1024) "${String.format(Locale.ROOT, "%.1f", speedKb / 1024f)} MB/s" else "$speedKb KB/s"
                        lastTime = now
                        lastBytes = downloaded

                        val cur2 = tasksMap[taskId] ?: break
                        tasksMap[taskId] = cur2.copy(
                            progress = progress,
                            speed = speedStr,
                            status = if (downloaded >= fileLength && fileLength > 0) "Completed" else "Downloading...",
                            localFilePath = outputFile.absolutePath,
                        )
                    }
                }
            }
        }
        val cur3 = tasksMap[taskId] ?: return@withContext
        tasksMap[taskId] = cur3.copy(progress = 100f, status = "Completed", localFilePath = outputFile.absolutePath)
    }

    fun cancelTask(taskId: String) {
        activeJobs.remove(taskId)?.cancel()
        tasksMap.remove(taskId)
    }

    private fun markFailed(taskId: String, message: String?) {
        val current = tasksMap[taskId] ?: return
        tasksMap[taskId] = current.copy(status = "Failed: ${message ?: "Unknown error"}")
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
}
