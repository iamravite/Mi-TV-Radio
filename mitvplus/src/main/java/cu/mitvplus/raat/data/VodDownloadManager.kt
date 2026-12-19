package cu.mitvplus.raat.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

data class VodDownloadOption(
    val label: String,
    val heightPx: Int,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val audioUrl: String? = null,
    val audioHeaders: Map<String, String> = emptyMap(),
    val isAudioMp3: Boolean = false
)

data class VodDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val fraction: Float,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L
)

data class VodDownloadCompleted(
    val relativePath: String,
    val localUri: String?
)

data class DownloadIdentity(
    val userAgent: String,
    val macAddress: String
)

object VodDownloadManager {

    private const val BUFFER_SIZE = 64 * 1024
    private const val MIN_RANGE_SPLIT_BYTES = 2L * 1024L * 1024L
    const val MAX_FRAGMENTS_PER_FILE = 5
    private const val DIRECT_FRAGMENTS = MAX_FRAGMENTS_PER_FILE
    private const val HLS_PARALLEL_WORKERS = MAX_FRAGMENTS_PER_FILE
    private val INVALID_SEGMENT_CHARS_REGEX = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val HLS_RESOLUTION_REGEX = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE)
    private val HLS_BANDWIDTH_REGEX = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
    private val HLS_URI_REGEX = Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val HLS_METHOD_REGEX = Regex("METHOD=([^,]+)", RegexOption.IGNORE_CASE)
    private val HLS_IV_REGEX = Regex("IV=0x([0-9a-fA-F]+)", RegexOption.IGNORE_CASE)

    private val USER_AGENT_TEMPLATES = listOf(
        { r: Random -> "Mozilla/5.0 (Linux; Android ${10 + r.nextInt(5)}; SM-S${901 + r.nextInt(28)}B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${121 + r.nextInt(12)}.0.${6100 + r.nextInt(500)}.${40 + r.nextInt(90)} Mobile Safari/537.36" },
        { r: Random -> "Mozilla/5.0 (Linux; Android ${11 + r.nextInt(4)}; Pixel ${6 + r.nextInt(4)}) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${122 + r.nextInt(11)}.0.${6200 + r.nextInt(450)}.${20 + r.nextInt(90)} Mobile Safari/537.36" },
        { r: Random -> "Mozilla/5.0 (Linux; Android ${11 + r.nextInt(4)}; 23${10 + r.nextInt(80)}PCD8G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${120 + r.nextInt(12)}.0.${6000 + r.nextInt(600)}.${30 + r.nextInt(80)} Mobile Safari/537.36" },
        { r: Random -> "Dalvik/2.1.0 (Linux; U; Android ${9 + r.nextInt(6)}; SHIELD Android TV Build/PQ${1 + r.nextInt(4)}A.${190100 + r.nextInt(900)}.00${1 + r.nextInt(9)})" },
        { r: Random -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${122 + r.nextInt(12)}.0.${6200 + r.nextInt(500)}.0 Safari/537.36" },
        { r: Random -> "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${121 + r.nextInt(12)}.0.${6100 + r.nextInt(500)}.0 Safari/537.36" }
    )

    fun generateUniqueIdentity(random: Random = Random.Default): DownloadIdentity {
        val firstOctet = (random.nextInt(256) and 0xFC) or 0x02 // unicast, locally administered
        val mac = String.format(
            Locale.US,
            "%02X:%02X:%02X:%02X:%02X:%02X",
            firstOctet,
            random.nextInt(256),
            random.nextInt(256),
            random.nextInt(256),
            random.nextInt(256),
            random.nextInt(256)
        )
        val ua = USER_AGENT_TEMPLATES[random.nextInt(USER_AGENT_TEMPLATES.size)].invoke(random)
        return DownloadIdentity(userAgent = ua, macAddress = mac)
    }

    fun buildDownloadRequest(
        url: String,
        baseHeaders: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String? = null,
        preferOriginalUa: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
        isHead: Boolean = false
    ): Request {
        val builder = Request.Builder().url(url)
        if (isHead) builder.head() else builder.get()
        if (!taskTag.isNullOrBlank()) builder.tag(taskTag)

        var originalUa: String? = null
        baseHeaders.forEach { (k, v) ->
            if (k.isBlank() || v.isBlank()) return@forEach
            if (k.equals("User-Agent", ignoreCase = true)) {
                originalUa = v
            } else if (
                !k.equals("X-Device-MAC", ignoreCase = true) &&
                !k.equals("MAC", ignoreCase = true) &&
                !k.equals("X-MAC-Address", ignoreCase = true)
            ) {
                builder.header(k, v)
            }
        }
        val effectiveUa = if (preferOriginalUa) {
            originalUa?.takeIf { it.isNotBlank() } ?: identity.userAgent
        } else {
            identity.userAgent
        }
        builder.header("User-Agent", effectiveUa)
        builder.header("X-Device-MAC", identity.macAddress)
        builder.header("MAC", identity.macAddress)
        builder.header("X-MAC-Address", identity.macAddress)
        extraHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v)
        }
        return builder.build()
    }

    fun sanitizeSegment(raw: String): String {
        val cleaned = raw
            .replace(INVALID_SEGMENT_CHARS_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trim('.')
            .take(80)
            .trim()
        return cleaned.ifBlank { "Video" }
    }

    fun buildDownloadSubfolder(
        appName: String = "Mi TV +",
        mediaTitle: String,
        seasonNumber: Int? = null
    ): String {
        val safeApp = sanitizeSegment(appName)
        val cleanTitle = M3uAndCatalogParser.cleanVodProgramTitle(mediaTitle).ifBlank { mediaTitle }
        val safeTitle = sanitizeSegment(cleanTitle)
        return if (seasonNumber != null && seasonNumber > 0) {
            "$safeApp/$safeTitle/Temporada $seasonNumber"
        } else {
            "$safeApp/$safeTitle"
        }
    }

    fun buildDownloadRelativeDir(
        appName: String = "Mi TV +",
        mediaTitle: String,
        seasonNumber: Int? = null
    ): String {
        return "Download/${buildDownloadSubfolder(appName, mediaTitle, seasonNumber)}"
    }

    fun buildDownloadFileName(
        mediaTitle: String,
        episode: EpisodeItem?,
        resolutionLabel: String,
        ext: String
    ): String {
        val cleanBaseTitle = sanitizeSegment(
            M3uAndCatalogParser.cleanVodProgramTitle(mediaTitle).ifBlank { mediaTitle }
        )
        val safeRes = sanitizeSegment(resolutionLabel.ifBlank { "HD" })
        val safeExt = ext.lowercase().trim().trimStart('.').ifBlank { "mp4" }
        return if (episode != null) {
            val epClean = M3uAndCatalogParser.cleanEpisodeTitle(
                rawEpisodeTitle = episode.title,
                seriesTitle = cleanBaseTitle,
                episodeNumber = episode.episodeNumber
            ).ifBlank { "Episodio ${episode.episodeNumber}" }
            val safeEp = sanitizeSegment(epClean)
            "T${episode.seasonNumber}E${episode.episodeNumber} - $safeEp ($safeRes).$safeExt"
        } else {
            "$cleanBaseTitle ($safeRes).$safeExt"
        }
    }

    fun parseHlsMasterVariants(
        manifestText: String,
        baseUrl: String,
        headers: Map<String, String> = emptyMap()
    ): List<VodDownloadOption> {
        val lines = manifestText.lines().map { it.trim() }
        if (lines.none { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }) {
            return emptyList()
        }
        val results = mutableListOf<VodDownloadOption>()
        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val resMatch = HLS_RESOLUTION_REGEX.find(line)
                val bwMatch = HLS_BANDWIDTH_REGEX.find(line)
                val widthPx = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val rawHeight = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                val bitrateBps = bwMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val height = M3uAndCatalogParser.parseResolutionHeight(
                    rawText = line,
                    heightPx = rawHeight,
                    widthPx = widthPx,
                    bitrateBps = bitrateBps
                )
                var nextUrlIdx = idx + 1
                while (nextUrlIdx < lines.size && (lines[nextUrlIdx].isEmpty() || lines[nextUrlIdx].startsWith("#"))) {
                    nextUrlIdx++
                }
                if (nextUrlIdx < lines.size) {
                    val resolvedUrl = resolveRelativeUrl(baseUrl, lines[nextUrlIdx])
                    if (resolvedUrl.startsWith("http", ignoreCase = true)) {
                        val label = formatResolutionLabel(height, bitrateBps)
                        results += VodDownloadOption(
                            label = label,
                            heightPx = height,
                            url = resolvedUrl,
                            headers = headers,
                            isHls = true
                        )
                    }
                }
                idx = nextUrlIdx + 1
            } else {
                idx++
            }
        }
        return results
            .sortedByDescending { it.heightPx }
            .distinctBy { if (it.heightPx > 0) "${it.heightPx}" else it.url }
    }

    suspend fun resolveDownloadOptions(
        stream: ResolvedStream,
        client: OkHttpClient
    ): List<VodDownloadOption> = withContext(Dispatchers.IO) {
        val options = mutableListOf<VodDownloadOption>()

        stream.qualityVariants
            .filter { it.streamUrl.startsWith("http", ignoreCase = true) }
            .forEach { v ->
                val isHls = v.streamUrl.contains(".m3u8", ignoreCase = true)
                val h = v.heightPx.takeIf { it > 0 }
                    ?: M3uAndCatalogParser.parseResolutionHeight(v.label)
                val label = if (v.label.isNotBlank()) v.label else formatResolutionLabel(h, 0L)
                val mergedHeaders = if (v.headers.isNotEmpty()) v.headers else stream.headers
                options += VodDownloadOption(
                    label = label,
                    heightPx = h,
                    url = v.streamUrl,
                    headers = mergedHeaders,
                    isHls = isHls
                )
            }

        val hlsCandidates = buildList {
            if (stream.url.contains(".m3u8", ignoreCase = true) ||
                stream.mimeType?.contains("mpegurl", ignoreCase = true) == true
            ) {
                add(stream.url to stream.headers)
            }
            options.filter { it.isHls }.forEach { add(it.url to it.headers) }
        }.distinctBy { it.first }

        val probeIdentity = generateUniqueIdentity()
        for ((manifestUrl, hdrs) in hlsCandidates) {
            val manifestBody = fetchText(client, manifestUrl, hdrs, probeIdentity) ?: continue
            val masterVariants = parseHlsMasterVariants(manifestBody, manifestUrl, hdrs)
            if (masterVariants.isNotEmpty()) {
                options.removeAll { it.url == manifestUrl }
                options += masterVariants
            }
        }

        if (options.isEmpty() && stream.url.startsWith("http", ignoreCase = true)) {
            val isHls = stream.url.contains(".m3u8", ignoreCase = true) ||
                stream.mimeType?.contains("mpegurl", ignoreCase = true) == true
            val h = M3uAndCatalogParser.parseResolutionHeight(stream.url)
            options += VodDownloadOption(
                label = if (h > 0) formatResolutionLabel(h, 0L) else "Calidad original",
                heightPx = h,
                url = stream.url,
                headers = stream.headers,
                isHls = isHls
            )
        }

        options
            .sortedByDescending { it.heightPx }
            .distinctBy { if (it.heightPx > 0) "${it.heightPx}_${it.label}" else it.url }
    }

    fun selectDefaultDownloadOption(options: List<VodDownloadOption>): VodDownloadOption? {
        if (options.isEmpty()) return null
        return options.firstOrNull { it.heightPx in 700..740 }
            ?: options.filter { it.heightPx in 1..720 }.maxByOrNull { it.heightPx }
            ?: options.firstOrNull()
    }

    suspend fun downloadVodToDownloads(
        context: Context,
        client: OkHttpClient,
        appName: String = "Mi TV +",
        item: MediaItem,
        episode: EpisodeItem?,
        option: VodDownloadOption,
        identity: DownloadIdentity = generateUniqueIdentity(),
        taskTag: String? = null,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ): Result<String> = downloadVodToTarget(
        context = context,
        client = client,
        appName = appName,
        item = item,
        episode = episode,
        option = option,
        identity = identity,
        taskTag = taskTag,
        isCancelled = isCancelled,
        onProgress = onProgress
    ).map { it.relativePath }

    private const val STAGING_ROOT_DIR = "vod_dl_staging"

    private class RangeRejectedException(message: String) : IllegalStateException(message)

    fun stagingDirForTask(context: Context, taskId: String): File {
        val safeKey = sanitizeSegment(taskId).ifBlank { "task_${taskId.hashCode()}" }
        return File(File(context.filesDir, STAGING_ROOT_DIR), safeKey)
    }

    fun clearTaskStaging(context: Context, taskId: String) {
        runCatching { stagingDirForTask(context, taskId).deleteRecursively() }
    }

    fun inspectTaskCheckpoint(context: Context, taskId: String): Pair<Long, Long>? {
        val dir = stagingDirForTask(context, taskId)
        if (!dir.exists() || !dir.isDirectory) return null
        val hlsFile = File(dir, "hls_stream.ts.part")
        val hlsCkpt = File(dir, "hls_ckpt.txt")
        if (hlsFile.exists() && hlsCkpt.exists()) {
            val lines = runCatching { hlsCkpt.readLines() }.getOrNull().orEmpty()
            val nextIdx = lines.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val savedBytes = lines.getOrNull(1)?.trim()?.toLongOrNull() ?: 0L
            val estTotal = lines.getOrNull(3)?.trim()?.toLongOrNull() ?: 0L
            val bytes = when {
                hlsFile.length() > 0L && savedBytes > 0L -> minOf(savedBytes, hlsFile.length())
                hlsFile.length() > 0L -> hlsFile.length()
                else -> savedBytes
            }
            if (nextIdx > 0 && bytes > 0L) {
                return bytes to estTotal.coerceAtLeast(0L)
            }
        }
        val metaTotal = runCatching {
            File(dir, "total.meta").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        }.getOrNull() ?: 0L
        val fragParts = dir.listFiles { f -> f.isFile && f.name.startsWith("frag_") && f.name.endsWith(".part") }
            ?.toList().orEmpty()
        if (fragParts.isNotEmpty()) {
            val sum = fragParts.sumOf { it.length().coerceAtLeast(0L) }
            if (sum > 0L) return sum to metaTotal
        }
        val seqPart = File(dir, "seq.part")
        if (seqPart.exists() && seqPart.length() > 0L) {
            return seqPart.length() to metaTotal
        }
        return null
    }

    suspend fun downloadVodToTarget(
        context: Context,
        client: OkHttpClient,
        appName: String = "Mi TV +",
        item: MediaItem,
        episode: EpisodeItem?,
        option: VodDownloadOption,
        identity: DownloadIdentity = generateUniqueIdentity(),
        taskTag: String? = null,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ): Result<VodDownloadCompleted> = withContext(Dispatchers.IO) {
        runCatching {
            val seasonNumber = episode?.seasonNumber ?: if (item.isSeriesLike) 1 else null
            val subfolder = buildDownloadSubfolder(
                appName = appName,
                mediaTitle = item.title,
                seasonNumber = seasonNumber
            )
            val ext = inferFileExtension(option)
            val mimeType = when (ext) {
                "mp3" -> "audio/mpeg"
                "ts" -> "video/mp2t"
                else -> "video/mp4"
            }
            val fileName = buildDownloadFileName(
                mediaTitle = item.title,
                episode = episode,
                resolutionLabel = option.label,
                ext = ext
            )

            val stagingKey = taskTag?.takeIf { it.isNotBlank() }
                ?: "${item.id}_${episode?.id ?: "movie"}_${option.heightPx}_${option.label.hashCode()}"
            val stagingDir = stagingDirForTask(context, stagingKey).apply { mkdirs() }

            val stagedParts: List<File> = when {
                option.isAudioMp3 -> {
                    val audioRawDir = File(stagingDir, "audio_raw").apply { mkdirs() }
                    val rawAudioParts = downloadDirectStaged(
                        stagingDir = audioRawDir,
                        client = client,
                        url = option.url,
                        headers = option.headers,
                        identity = identity,
                        taskTag = taskTag,
                        isCancelled = isCancelled,
                        onProgress = { prog ->
                            onProgress(
                                prog.copy(
                                    fraction = (prog.fraction * 0.85f).coerceIn(0f, 0.85f)
                                )
                            )
                        }
                    )
                    val mergedAudioInput = File(stagingDir, "audio_input.m4a")
                    concatFiles(rawAudioParts, mergedAudioInput, isCancelled)
                    val mp3OutFile = File(stagingDir, "output_audio.mp3")
                    cu.mitvplus.raat.data.youtube.YouTubeMediaProcessor.convertAudioFileToMp3(
                        inputAudioFile = mergedAudioInput,
                        outputMp3File = mp3OutFile,
                        bitrateKbps = 192,
                        isCancelled = isCancelled,
                        onProgress = { encFrac ->
                            onProgress(
                                VodDownloadProgress(
                                    downloadedBytes = mp3OutFile.length(),
                                    totalBytes = mp3OutFile.length().coerceAtLeast(1L),
                                    fraction = 0.85f + (encFrac * 0.14f)
                                )
                            )
                        }
                    )
                    listOf(mp3OutFile)
                }
                !option.audioUrl.isNullOrBlank() && !option.isHls -> {
                    val videoDir = File(stagingDir, "video_track").apply { mkdirs() }
                    val audioDir = File(stagingDir, "audio_track").apply { mkdirs() }
                    val videoParts = downloadDirectStaged(
                        stagingDir = videoDir,
                        client = client,
                        url = option.url,
                        headers = option.headers,
                        identity = identity,
                        taskTag = taskTag,
                        isCancelled = isCancelled,
                        onProgress = { prog ->
                            onProgress(prog.copy(fraction = (prog.fraction * 0.82f).coerceIn(0f, 0.82f)))
                        }
                    )
                    val audioHdrs = option.audioHeaders.ifEmpty { option.headers }
                    val audioParts = downloadDirectStaged(
                        stagingDir = audioDir,
                        client = client,
                        url = option.audioUrl,
                        headers = audioHdrs,
                        identity = identity,
                        taskTag = taskTag,
                        isCancelled = isCancelled,
                        onProgress = { prog ->
                            onProgress(prog.copy(fraction = 0.82f + (prog.fraction * 0.13f)))
                        }
                    )
                    val videoCombined = File(stagingDir, "video_track.mp4")
                    val audioCombined = File(stagingDir, "audio_track.m4a")
                    concatFiles(videoParts, videoCombined, isCancelled)
                    concatFiles(audioParts, audioCombined, isCancelled)
                    val muxedOut = File(stagingDir, "muxed_output.mp4")
                    cu.mitvplus.raat.data.youtube.YouTubeMediaProcessor.muxMp4Tracks(
                        videoFile = videoCombined,
                        audioFile = audioCombined,
                        outputMp4 = muxedOut,
                        isCancelled = isCancelled
                    )
                    listOf(muxedOut)
                }
                option.isHls -> {
                    downloadHlsPlaylistStaged(
                        stagingDir = stagingDir,
                        client = client,
                        playlistUrl = option.url,
                        headers = option.headers,
                        identity = identity,
                        taskTag = taskTag,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                }
                else -> {
                    downloadDirectStaged(
                        stagingDir = stagingDir,
                        client = client,
                        url = option.url,
                        headers = option.headers,
                        identity = identity,
                        taskTag = taskTag,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                }
            }

            val sink = createDownloadSink(
                context = context,
                subfolder = subfolder,
                fileName = fileName,
                mimeType = mimeType
            )

            try {
                val copyBuf = ByteArray(128 * 1024)
                sink.outputStream.use { out ->
                    for (part in stagedParts) {
                        if (!part.exists()) continue
                        if (isCancelled()) throw InterruptedException("Descarga cancelada")
                        part.inputStream().use { input ->
                            while (true) {
                                if (isCancelled()) throw InterruptedException("Descarga cancelada")
                                val r = input.read(copyBuf)
                                if (r <= 0) break
                                out.write(copyBuf, 0, r)
                            }
                        }
                    }
                    out.flush()
                }
                sink.finalizeSuccess(context)
                runCatching { stagingDir.deleteRecursively() }
                VodDownloadCompleted(
                    relativePath = "${sink.displayBase}/$subfolder/$fileName",
                    localUri = sink.playableUriString()
                )
            } catch (t: Throwable) {
                sink.abortCleanup(context)
                throw t
            }
        }
    }

    private fun concatFiles(parts: List<File>, output: File, isCancelled: () -> Boolean) {
        if (parts.size == 1 && parts[0].exists()) {
            parts[0].copyTo(output, overwrite = true)
            return
        }
        val buf = ByteArray(128 * 1024)
        FileOutputStream(output, false).use { out ->
            for (part in parts) {
                if (!part.exists()) continue
                part.inputStream().use { input ->
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Descarga cancelada")
                        val r = input.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                    }
                }
            }
            out.flush()
        }
    }

    private data class DirectProbeInfo(
        val totalBytes: Long,
        val supportsRange: Boolean,
        val preferOriginalUa: Boolean,
        val httpStatus: Int = 200
    )

    private fun probeDirectStream(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?
    ): DirectProbeInfo {
        fun executeRangeProbe(preferOriginalUa: Boolean): DirectProbeInfo? {
            val req = buildDownloadRequest(
                url = url,
                baseHeaders = headers,
                identity = identity,
                taskTag = taskTag,
                preferOriginalUa = preferOriginalUa,
                extraHeaders = mapOf("Range" to "bytes=0-0")
            )
            return runCatching {
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403 || resp.code == 404 || resp.code == 410) {
                        return@use DirectProbeInfo(-1L, false, preferOriginalUa, httpStatus = resp.code)
                    }
                    if (resp.code == 206) {
                        val contentRange = resp.header("Content-Range").orEmpty()
                        val parsedTotal = contentRange.substringAfter('/', "")
                            .trim()
                            .toLongOrNull() ?: -1L
                        return@use DirectProbeInfo(parsedTotal, parsedTotal > 0L, preferOriginalUa, httpStatus = 206)
                    }
                    if (resp.isSuccessful) {
                        val len = resp.body?.contentLength()?.coerceAtLeast(-1L) ?: -1L
                        val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                        return@use DirectProbeInfo(
                            totalBytes = len,
                            supportsRange = acceptRanges.equals("bytes", ignoreCase = true) && len > 0L,
                            preferOriginalUa = preferOriginalUa,
                            httpStatus = resp.code
                        )
                    }
                    DirectProbeInfo(-1L, false, preferOriginalUa, httpStatus = resp.code)
                }
            }.getOrNull()
        }

        val first = executeRangeProbe(preferOriginalUa = false)
        if (first != null && first.totalBytes < 0L && headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            val fallback = executeRangeProbe(preferOriginalUa = true)
            if (fallback != null && fallback.totalBytes >= 0L) return fallback
        }
        return first ?: DirectProbeInfo(totalBytes = -1L, supportsRange = false, preferOriginalUa = false, httpStatus = 0)
    }

    internal suspend fun downloadDirectStream(
        cacheDir: File,
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        outputStream: OutputStream,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ) {
        val probe = probeDirectStream(client, url, headers, identity, taskTag)
        if (isCancelled()) throw InterruptedException("Descarga cancelada")

        if (probe.supportsRange && probe.totalBytes >= MIN_RANGE_SPLIT_BYTES) {
            val multiOk = runCatching {
                downloadDirectMultiFragment(
                    cacheDir = cacheDir,
                    client = client,
                    url = url,
                    headers = headers,
                    identity = identity,
                    taskTag = taskTag,
                    preferOriginalUa = probe.preferOriginalUa,
                    totalBytes = probe.totalBytes,
                    outputStream = outputStream,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                )
            }
            if (multiOk.isSuccess) return
            val err = multiOk.exceptionOrNull()
            if (err is InterruptedException || err is CancellationException || isCancelled()) {
                throw (err ?: InterruptedException("Descarga cancelada"))
            }
        }

        downloadDirectSequential(
            client = client,
            url = url,
            headers = headers,
            identity = identity,
            taskTag = taskTag,
            preferOriginalUa = probe.preferOriginalUa,
            outputStream = outputStream,
            isCancelled = isCancelled,
            onProgress = onProgress
        )
    }

    private suspend fun downloadDirectMultiFragment(
        cacheDir: File,
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        preferOriginalUa: Boolean,
        totalBytes: Long,
        outputStream: OutputStream,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ) = coroutineScope {
        val fragmentCount = DIRECT_FRAGMENTS.coerceIn(1, MAX_FRAGMENTS_PER_FILE)
        val chunkSize = (totalBytes + fragmentCount - 1) / fragmentCount
        val safeTag = sanitizeSegment(taskTag ?: "${System.nanoTime()}")
        val partFiles = List(fragmentCount) { idx ->
            File(cacheDir, "mv_frag_${safeTag}_$idx.tmp")
        }

        val downloadedAtomic = AtomicLong(0L)
        val progressLock = Any()
        var lastEmitMs = System.currentTimeMillis()
        var lastBytes = 0L
        var smoothedSpeed = 0L

        fun maybeEmitProgress(force: Boolean = false) {
            synchronized(progressLock) {
                val now = System.currentTimeMillis()
                val dt = now - lastEmitMs
                if (!force && dt < 300L) return
                val cur = downloadedAtomic.get().coerceAtMost(totalBytes)
                val deltaBytes = (cur - lastBytes).coerceAtLeast(0L)
                val instantSpeed = if (dt > 0L) (deltaBytes * 1000L) / dt else 0L
                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 3L) + instantSpeed) / 4L
                lastEmitMs = now
                lastBytes = cur
                val frac = (cur.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                val eta = if (totalBytes > cur && smoothedSpeed > 0L) (totalBytes - cur) / smoothedSpeed else -1L
                onProgress(
                    VodDownloadProgress(
                        downloadedBytes = cur,
                        totalBytes = totalBytes,
                        fraction = frac,
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = eta
                    )
                )
            }
        }

        try {
            val jobs = (0 until fragmentCount).map { idx ->
                async(Dispatchers.IO) {
                    val startByte = idx * chunkSize
                    val endByte = ((idx + 1) * chunkSize - 1).coerceAtMost(totalBytes - 1)
                    if (startByte > endByte) return@async
                    val expectedLen = (endByte - startByte) + 1L
                    val partFile = partFiles[idx]

                    var lastPartErr: Throwable? = null
                    var attempt = 0
                    while (attempt < 3) {
                        if (isCancelled()) throw InterruptedException("Descarga cancelada")
                        var chunkWrittenThisAttempt = 0L
                        try {
                            val req = buildDownloadRequest(
                                url = url,
                                baseHeaders = headers,
                                identity = identity,
                                taskTag = taskTag,
                                preferOriginalUa = preferOriginalUa,
                                extraHeaders = mapOf("Range" to "bytes=$startByte-$endByte")
                            )
                            client.newCall(req).execute().use { resp ->
                                if (resp.code != 206) {
                                    throw IllegalStateException("El servidor no aceptó descarga por fragmentos")
                                }
                                val body = resp.body ?: throw IllegalStateException("Fragmento vacío")
                                FileOutputStream(partFile, false).use { out ->
                                    val buf = ByteArray(BUFFER_SIZE)
                                    body.byteStream().use { input ->
                                        while (true) {
                                            if (isCancelled()) throw InterruptedException("Descarga cancelada")
                                            val r = input.read(buf)
                                            if (r <= 0) break
                                            out.write(buf, 0, r)
                                            chunkWrittenThisAttempt += r
                                            downloadedAtomic.addAndGet(r.toLong())
                                            maybeEmitProgress()
                                        }
                                    }
                                    out.flush()
                                }
                            }
                            if (partFile.length() == expectedLen) {
                                lastPartErr = null
                                break
                            }
                            throw IllegalStateException("Fragmento incompleto")
                        } catch (t: Throwable) {
                            if (chunkWrittenThisAttempt > 0L) {
                                downloadedAtomic.addAndGet(-chunkWrittenThisAttempt)
                            }
                            partFile.delete()
                            if (t is InterruptedException || t is CancellationException || isCancelled()) {
                                throw t
                            }
                            lastPartErr = t
                            attempt++
                            if (attempt < 3) delay(350L * attempt)
                        }
                    }
                    if (lastPartErr != null) throw lastPartErr
                }
            }
            jobs.awaitAll()

            val copyBuf = ByteArray(128 * 1024)
            for (part in partFiles) {
                if (!part.exists()) continue
                if (isCancelled()) throw InterruptedException("Descarga cancelada")
                part.inputStream().use { input ->
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Descarga cancelada")
                        val r = input.read(copyBuf)
                        if (r <= 0) break
                        outputStream.write(copyBuf, 0, r)
                    }
                }
                part.delete()
            }
            outputStream.flush()
            onProgress(
                VodDownloadProgress(
                    downloadedBytes = totalBytes,
                    totalBytes = totalBytes,
                    fraction = 1f,
                    speedBytesPerSec = smoothedSpeed,
                    etaSeconds = 0L
                )
            )
        } finally {
            partFiles.forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun downloadDirectSequential(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        preferOriginalUa: Boolean,
        outputStream: OutputStream,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ) {
        var effectivePreferOriginalUa = preferOriginalUa
        var uaFallbackUsed = false
        var downloaded = 0L
        var expectedTotal = -1L
        var lastEmitMs = System.currentTimeMillis()
        var lastBytes = 0L
        var smoothedSpeed = 0L
        var attempt = 0
        var lastError: Throwable? = null
        val maxAttempts = 3

        while (attempt < maxAttempts) {
            if (isCancelled()) throw InterruptedException("Descarga cancelada")
            if (attempt > 0) {
                delay(450L * attempt)
                if (isCancelled()) throw InterruptedException("Descarga cancelada")
            }

            try {
                val extraHeaders = if (downloaded > 0L) {
                    mapOf("Range" to "bytes=$downloaded-")
                } else {
                    emptyMap()
                }
                val req = buildDownloadRequest(
                    url = url,
                    baseHeaders = headers,
                    identity = identity,
                    taskTag = taskTag,
                    preferOriginalUa = effectivePreferOriginalUa,
                    extraHeaders = extraHeaders
                )
                var retryWithOriginalUa = false
                client.newCall(req).execute().use { resp ->
                    if ((resp.code == 401 || resp.code == 403) &&
                        !effectivePreferOriginalUa &&
                        !uaFallbackUsed &&
                        headers.keys.any { it.equals("User-Agent", ignoreCase = true) }
                    ) {
                        effectivePreferOriginalUa = true
                        uaFallbackUsed = true
                        retryWithOriginalUa = true
                        return@use
                    }
                    if (downloaded > 0L) {
                        if (resp.code != 206) {
                            throw IllegalStateException("El servidor no aceptó reanudar la descarga parcial")
                        }
                    } else if (!resp.isSuccessful) {
                        throw IllegalStateException("No se pudo descargar el archivo en este momento (${resp.code})")
                    }

                    val body = resp.body ?: throw IllegalStateException("Respuesta vacía al descargar")
                    if (resp.code == 206) {
                        val rangeTotal = resp.header("Content-Range")
                            .orEmpty()
                            .substringAfter('/', "")
                            .trim()
                            .toLongOrNull()
                        if (rangeTotal != null && rangeTotal > 0L) {
                            expectedTotal = rangeTotal
                        } else if (expectedTotal <= 0L) {
                            val len = body.contentLength()
                            if (len > 0L) expectedTotal = downloaded + len
                        }
                    } else {
                        val len = body.contentLength()
                        if (len > 0L) expectedTotal = len
                    }

                    val buf = ByteArray(BUFFER_SIZE)
                    body.byteStream().use { input ->
                        while (true) {
                            if (isCancelled()) throw InterruptedException("Descarga cancelada")
                            val read = input.read(buf)
                            if (read <= 0) break
                            outputStream.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            val dt = now - lastEmitMs
                            if (dt >= 350L) {
                                val deltaBytes = (downloaded - lastBytes).coerceAtLeast(0L)
                                val instantSpeed = (deltaBytes * 1000L) / dt.coerceAtLeast(1L)
                                smoothedSpeed = if (smoothedSpeed == 0L) {
                                    instantSpeed
                                } else {
                                    ((smoothedSpeed * 3L) + instantSpeed) / 4L
                                }
                                lastEmitMs = now
                                lastBytes = downloaded
                                val totalForUi = expectedTotal.coerceAtLeast(0L)
                                val frac = if (totalForUi > 0L) (downloaded.toFloat() / totalForUi.toFloat()).coerceIn(0f, 0.99f) else 0f
                                val eta = if (totalForUi > downloaded && smoothedSpeed > 0L) {
                                    (totalForUi - downloaded) / smoothedSpeed
                                } else {
                                    -1L
                                }
                                onProgress(
                                    VodDownloadProgress(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalForUi,
                                        fraction = frac,
                                        speedBytesPerSec = smoothedSpeed,
                                        etaSeconds = eta
                                    )
                                )
                            }
                        }
                    }
                }
                if (retryWithOriginalUa) {
                    continue
                }
                if (expectedTotal > 0L && downloaded < expectedTotal) {
                    throw java.io.IOException("Descarga incompleta ($downloaded / $expectedTotal)")
                }
                outputStream.flush()
                onProgress(
                    VodDownloadProgress(
                        downloadedBytes = downloaded,
                        totalBytes = if (expectedTotal > 0L) expectedTotal else downloaded,
                        fraction = 1f,
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = 0L
                    )
                )
                return
            } catch (t: Throwable) {
                if (t is InterruptedException || t is CancellationException || isCancelled()) {
                    throw t
                }
                lastError = t
                attempt++
                // If partial bytes were written and a non-206 failure occurs next time it fails fast;
                // otherwise next iteration resumes seamlessly with Range: bytes=$downloaded-.
            }
        }
        throw (lastError ?: IllegalStateException("No se pudo descargar el archivo en este momento"))
    }

    internal suspend fun downloadDirectStaged(
        stagingDir: File,
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ): List<File> {
        val probe = probeDirectStream(client, url, headers, identity, taskTag)
        if (isCancelled()) throw InterruptedException("Descarga cancelada")
        if (probe.httpStatus == 401 || probe.httpStatus == 403 || probe.httpStatus == 404 || probe.httpStatus == 410) {
            throw IllegalStateException("Enlace expirado o rechazado (${probe.httpStatus})")
        }

        val totalMeta = File(stagingDir, "total.meta")
        val recordedTotal = runCatching {
            totalMeta.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        }.getOrNull() ?: -1L

        val seqFile = File(stagingDir, "seq.part")
        val existingSeqBytes = if (seqFile.exists()) seqFile.length().coerceAtLeast(0L) else 0L
        val existingFragBytes = stagingDir.listFiles { f ->
            f.isFile && f.name.startsWith("frag_") && f.name.endsWith(".part")
        }?.sumOf { it.length().coerceAtLeast(0L) } ?: 0L
        val existingPartialBytes = existingSeqBytes + existingFragBytes

        if (recordedTotal > 65_536L && probe.totalBytes in 1L..65_535L) {
            throw IllegalStateException("El servidor devolvió una respuesta temporal inesperada")
        }

        if (probe.totalBytes > 0L) {
            if (recordedTotal > 0L && recordedTotal != probe.totalBytes) {
                if (existingPartialBytes == 0L || existingPartialBytes > probe.totalBytes) {
                    stagingDir.listFiles { f -> f.isFile && f.name.endsWith(".part") }?.forEach { it.delete() }
                } else {
                    throw IllegalStateException("El tamaño remoto no coincide temporalmente al reanudar")
                }
            }
            runCatching { totalMeta.writeText(probe.totalBytes.toString()) }
        }
        val effectiveTotal = if (probe.totalBytes > 0L) probe.totalBytes else recordedTotal

        if (probe.supportsRange && effectiveTotal >= MIN_RANGE_SPLIT_BYTES && (existingSeqBytes == 0L || existingFragBytes > 0L)) {
            if (existingSeqBytes == 0L) {
                seqFile.takeIf { it.exists() }?.delete()
            }
            val multiResult = runCatching {
                downloadDirectMultiFragmentStaged(
                    stagingDir = stagingDir,
                    client = client,
                    url = url,
                    headers = headers,
                    identity = identity,
                    taskTag = taskTag,
                    preferOriginalUa = probe.preferOriginalUa,
                    totalBytes = effectiveTotal,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                )
            }
            if (multiResult.isSuccess) return multiResult.getOrThrow()
            val err = multiResult.exceptionOrNull()
            if (err !is RangeRejectedException) {
                throw (err ?: IllegalStateException("Error al descargar el archivo"))
            }
            val currentFragBytes = stagingDir.listFiles { f ->
                f.isFile && f.name.startsWith("frag_") && f.name.endsWith(".part")
            }?.sumOf { it.length().coerceAtLeast(0L) } ?: 0L
            if (currentFragBytes > 0L) {
                throw err
            }
            stagingDir.listFiles { f -> f.isFile && f.name.startsWith("frag_") }?.forEach { it.delete() }
        }

        return downloadDirectSequentialStaged(
            stagingDir = stagingDir,
            client = client,
            url = url,
            headers = headers,
            identity = identity,
            taskTag = taskTag,
            preferOriginalUa = probe.preferOriginalUa,
            knownTotalBytes = effectiveTotal,
            isCancelled = isCancelled,
            onProgress = onProgress
        )
    }

    private suspend fun downloadDirectMultiFragmentStaged(
        stagingDir: File,
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        preferOriginalUa: Boolean,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ): List<File> = coroutineScope {
        val fragmentCount = DIRECT_FRAGMENTS.coerceIn(1, MAX_FRAGMENTS_PER_FILE)
        val chunkSize = (totalBytes + fragmentCount - 1) / fragmentCount
        val partFiles = List(fragmentCount) { idx ->
            File(stagingDir, "frag_${idx}_$fragmentCount.part")
        }

        var initialExistingBytes = 0L
        for (idx in 0 until fragmentCount) {
            val startByte = idx * chunkSize
            val endByte = ((idx + 1) * chunkSize - 1).coerceAtMost(totalBytes - 1)
            if (startByte > endByte) continue
            val expectedLen = (endByte - startByte) + 1L
            val partFile = partFiles[idx]
            val existing = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
            if (existing > expectedLen) {
                partFile.delete()
            } else {
                initialExistingBytes += existing
            }
        }

        val downloadedAtomic = AtomicLong(initialExistingBytes)
        val progressLock = Any()
        var lastEmitMs = System.currentTimeMillis()
        var lastBytes = initialExistingBytes
        var smoothedSpeed = 0L

        fun maybeEmitProgress(force: Boolean = false) {
            synchronized(progressLock) {
                val now = System.currentTimeMillis()
                val dt = now - lastEmitMs
                if (!force && dt < 300L) return
                val cur = downloadedAtomic.get().coerceAtMost(totalBytes)
                val deltaBytes = (cur - lastBytes).coerceAtLeast(0L)
                val instantSpeed = if (dt > 0L) (deltaBytes * 1000L) / dt else 0L
                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 3L) + instantSpeed) / 4L
                lastEmitMs = now
                lastBytes = cur
                val frac = (cur.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                val eta = if (totalBytes > cur && smoothedSpeed > 0L) (totalBytes - cur) / smoothedSpeed else -1L
                onProgress(
                    VodDownloadProgress(
                        downloadedBytes = cur,
                        totalBytes = totalBytes,
                        fraction = frac,
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = eta
                    )
                )
            }
        }

        if (initialExistingBytes > 0L) {
            maybeEmitProgress(force = true)
        }

        val jobs = (0 until fragmentCount).map { idx ->
            async(Dispatchers.IO) {
                val startByte = idx * chunkSize
                val endByte = ((idx + 1) * chunkSize - 1).coerceAtMost(totalBytes - 1)
                if (startByte > endByte) return@async
                val expectedLen = (endByte - startByte) + 1L
                val partFile = partFiles[idx]

                if (partFile.exists() && partFile.length() == expectedLen) {
                    return@async
                }

                var lastPartErr: Throwable? = null
                var attempt = 0
                while (attempt < 3) {
                    if (isCancelled()) throw InterruptedException("Descarga cancelada")
                    val currentLen = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
                    if (currentLen == expectedLen) {
                        lastPartErr = null
                        break
                    }
                    if (currentLen > expectedLen) {
                        partFile.delete()
                    }
                    val resumeOffset = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
                    val reqStart = startByte + resumeOffset
                    try {
                        val req = buildDownloadRequest(
                            url = url,
                            baseHeaders = headers,
                            identity = identity,
                            taskTag = taskTag,
                            preferOriginalUa = preferOriginalUa,
                            extraHeaders = mapOf("Range" to "bytes=$reqStart-$endByte")
                        )
                        client.newCall(req).execute().use { resp ->
                            if (resp.code != 206) {
                                throw RangeRejectedException("El servidor no aceptó descarga por fragmentos")
                            }
                            val body = resp.body ?: throw IllegalStateException("Fragmento vacío")
                            FileOutputStream(partFile, resumeOffset > 0L).use { out ->
                                val buf = ByteArray(BUFFER_SIZE)
                                body.byteStream().use { input ->
                                    while (true) {
                                        if (isCancelled()) throw InterruptedException("Descarga cancelada")
                                        val r = input.read(buf)
                                        if (r <= 0) break
                                        out.write(buf, 0, r)
                                        downloadedAtomic.addAndGet(r.toLong())
                                        maybeEmitProgress()
                                    }
                                }
                                out.flush()
                            }
                        }
                        if (partFile.length() == expectedLen) {
                            lastPartErr = null
                            break
                        }
                        throw IllegalStateException("Fragmento incompleto")
                    } catch (t: Throwable) {
                        if (t is InterruptedException || t is CancellationException || t is RangeRejectedException || isCancelled()) {
                            throw t
                        }
                        lastPartErr = t
                        attempt++
                        if (attempt < 3) delay(350L * attempt)
                    }
                }
                if (lastPartErr != null) throw lastPartErr
            }
        }
        jobs.awaitAll()

        onProgress(
            VodDownloadProgress(
                downloadedBytes = totalBytes,
                totalBytes = totalBytes,
                fraction = 1f,
                speedBytesPerSec = smoothedSpeed,
                etaSeconds = 0L
            )
        )
        partFiles
    }

    private suspend fun downloadDirectSequentialStaged(
        stagingDir: File,
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        preferOriginalUa: Boolean,
        knownTotalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ): List<File> {
        val seqFile = File(stagingDir, "seq.part")
        val totalMeta = File(stagingDir, "total.meta")
        var effectivePreferOriginalUa = preferOriginalUa
        var uaFallbackUsed = false
        var downloaded = if (seqFile.exists()) seqFile.length().coerceAtLeast(0L) else 0L
        var expectedTotal = knownTotalBytes
        if (expectedTotal > 0L && downloaded > expectedTotal) {
            seqFile.delete()
            downloaded = 0L
        }
        if (expectedTotal > 0L && downloaded == expectedTotal) {
            onProgress(
                VodDownloadProgress(
                    downloadedBytes = downloaded,
                    totalBytes = expectedTotal,
                    fraction = 1f,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L
                )
            )
            return listOf(seqFile)
        }
        if (downloaded > 0L) {
            val totalForUi = expectedTotal.coerceAtLeast(0L)
            val frac = if (totalForUi > 0L) (downloaded.toFloat() / totalForUi.toFloat()).coerceIn(0f, 0.99f) else 0f
            onProgress(
                VodDownloadProgress(
                    downloadedBytes = downloaded,
                    totalBytes = totalForUi,
                    fraction = frac
                )
            )
        }

        var lastEmitMs = System.currentTimeMillis()
        var lastBytes = downloaded
        var smoothedSpeed = 0L
        var attempt = 0
        var lastError: Throwable? = null

        while (attempt < 3) {
            if (isCancelled()) throw InterruptedException("Descarga cancelada")
            if (attempt > 0) {
                delay(450L * attempt)
                if (isCancelled()) throw InterruptedException("Descarga cancelada")
            }
            try {
                val extraHeaders = if (downloaded > 0L) mapOf("Range" to "bytes=$downloaded-") else emptyMap()
                val req = buildDownloadRequest(
                    url = url,
                    baseHeaders = headers,
                    identity = identity,
                    taskTag = taskTag,
                    preferOriginalUa = effectivePreferOriginalUa,
                    extraHeaders = extraHeaders
                )
                var retryWithOriginalUa = false
                var alreadySatisfied = false
                client.newCall(req).execute().use { resp ->
                    if ((resp.code == 401 || resp.code == 403) &&
                        !effectivePreferOriginalUa &&
                        !uaFallbackUsed &&
                        headers.keys.any { it.equals("User-Agent", ignoreCase = true) }
                    ) {
                        effectivePreferOriginalUa = true
                        uaFallbackUsed = true
                        retryWithOriginalUa = true
                        return@use
                    }
                    if (downloaded > 0L && resp.code == 416 && expectedTotal > 0L && downloaded >= expectedTotal) {
                        alreadySatisfied = true
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("No se pudo descargar el archivo en este momento (${resp.code})")
                    }
                    val body = resp.body ?: throw IllegalStateException("Respuesta vacía al descargar")
                    val appendMode: Boolean
                    if (downloaded > 0L && resp.code == 206) {
                        appendMode = true
                        val rangeTotal = resp.header("Content-Range")
                            .orEmpty()
                            .substringAfter('/', "")
                            .trim()
                            .toLongOrNull()
                        if (rangeTotal != null && rangeTotal > 0L) {
                            expectedTotal = rangeTotal
                        } else if (expectedTotal <= 0L) {
                            val len = body.contentLength()
                            if (len > 0L) expectedTotal = downloaded + len
                        }
                    } else if (downloaded > 0L) {
                        throw IllegalStateException("El servidor no aceptó reanudar la descarga (${resp.code})")
                    } else {
                        appendMode = false
                        downloaded = 0L
                        lastBytes = 0L
                        val len = body.contentLength()
                        if (len > 0L) expectedTotal = len
                    }
                    if (expectedTotal > 0L) {
                        runCatching { totalMeta.writeText(expectedTotal.toString()) }
                    }

                    FileOutputStream(seqFile, appendMode).use { out ->
                        val buf = ByteArray(BUFFER_SIZE)
                        body.byteStream().use { input ->
                            while (true) {
                                if (isCancelled()) throw InterruptedException("Descarga cancelada")
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                val dt = now - lastEmitMs
                                if (dt >= 350L) {
                                    val deltaBytes = (downloaded - lastBytes).coerceAtLeast(0L)
                                    val instantSpeed = (deltaBytes * 1000L) / dt.coerceAtLeast(1L)
                                    smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 3L) + instantSpeed) / 4L
                                    lastEmitMs = now
                                    lastBytes = downloaded
                                    val totalForUi = expectedTotal.coerceAtLeast(0L)
                                    val frac = if (totalForUi > 0L) (downloaded.toFloat() / totalForUi.toFloat()).coerceIn(0f, 0.99f) else 0f
                                    val eta = if (totalForUi > downloaded && smoothedSpeed > 0L) (totalForUi - downloaded) / smoothedSpeed else -1L
                                    onProgress(
                                        VodDownloadProgress(
                                            downloadedBytes = downloaded,
                                            totalBytes = totalForUi,
                                            fraction = frac,
                                            speedBytesPerSec = smoothedSpeed,
                                            etaSeconds = eta
                                        )
                                    )
                                }
                            }
                        }
                        out.flush()
                    }
                }
                if (retryWithOriginalUa) continue
                if (alreadySatisfied) {
                    onProgress(
                        VodDownloadProgress(
                            downloadedBytes = downloaded,
                            totalBytes = expectedTotal.coerceAtLeast(downloaded),
                            fraction = 1f,
                            speedBytesPerSec = smoothedSpeed,
                            etaSeconds = 0L
                        )
                    )
                    return listOf(seqFile)
                }
                if (expectedTotal > 0L && downloaded < expectedTotal) {
                    throw java.io.IOException("Descarga incompleta ($downloaded / $expectedTotal)")
                }
                onProgress(
                    VodDownloadProgress(
                        downloadedBytes = downloaded,
                        totalBytes = if (expectedTotal > 0L) expectedTotal else downloaded,
                        fraction = 1f,
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = 0L
                    )
                )
                return listOf(seqFile)
            } catch (t: Throwable) {
                if (t is InterruptedException || t is CancellationException || isCancelled()) throw t
                lastError = t
                attempt++
            }
        }
        throw (lastError ?: IllegalStateException("No se pudo descargar el archivo en este momento"))
    }

    internal suspend fun downloadHlsPlaylistStaged(
        stagingDir: File,
        client: OkHttpClient,
        playlistUrl: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        isCancelled: () -> Boolean,
        onProgress: (VodDownloadProgress) -> Unit
    ): List<File> = coroutineScope {
        val hlsFile = File(stagingDir, "hls_stream.ts.part")
        val ckptFile = File(stagingDir, "hls_ckpt.txt")
        var resumeIndex = 0
        var resumeBytes = 0L
        if (ckptFile.exists() && hlsFile.exists()) {
            val lines = runCatching { ckptFile.readLines() }.getOrNull().orEmpty()
            val savedIdx = lines.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val savedBytes = lines.getOrNull(1)?.trim()?.toLongOrNull() ?: 0L
            val fileLen = hlsFile.length()
            if (savedIdx > 0 && fileLen > 0L) {
                if (savedBytes in 1L..fileLen) {
                    if (fileLen > savedBytes) {
                        runCatching {
                            FileOutputStream(hlsFile, true).use { fos ->
                                fos.channel.truncate(savedBytes)
                            }
                        }
                    }
                    resumeIndex = savedIdx
                    resumeBytes = savedBytes
                } else {
                    resumeIndex = savedIdx
                    resumeBytes = fileLen
                }
            } else {
                hlsFile.delete()
                ckptFile.delete()
            }
        }

        var preferOrigUa = false
        var resolvedPlaylistUrl = playlistUrl
        var manifest = fetchTextWithRetry(client, resolvedPlaylistUrl, headers, identity, taskTag, preferOrigUa, isCancelled)
        if (manifest == null && headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            preferOrigUa = true
            manifest = fetchTextWithRetry(client, resolvedPlaylistUrl, headers, identity, taskTag, true, isCancelled)
        }
        val manifestText = manifest
            ?: throw IllegalStateException("No se pudo obtener la lista de video")

        val masterVariants = parseHlsMasterVariants(manifestText, resolvedPlaylistUrl, headers)
        var effectiveManifest = manifestText
        if (masterVariants.isNotEmpty()) {
            resolvedPlaylistUrl = masterVariants.first().url
            effectiveManifest = fetchTextWithRetry(client, resolvedPlaylistUrl, headers, identity, taskTag, preferOrigUa, isCancelled)
                ?: throw IllegalStateException("No se pudo obtener la calidad seleccionada")
        }

        val lines = effectiveManifest.lines().map { it.trim() }
        var mediaSequence = 0L
        var mapUrl: String? = null
        var keyMethod: String? = null
        var keyBytes: ByteArray? = null
        var explicitIv: ByteArray? = null
        val segments = mutableListOf<HlsSegment>()

        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    val uriAttr = HLS_URI_REGEX.find(line)?.groupValues?.getOrNull(1)
                    if (!uriAttr.isNullOrBlank()) {
                        mapUrl = resolveRelativeUrl(resolvedPlaylistUrl, uriAttr)
                    }
                }
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val method = HLS_METHOD_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim()
                    keyMethod = method
                    if (method.equals("NONE", ignoreCase = true)) {
                        keyBytes = null
                        explicitIv = null
                    } else if (method.equals("AES-128", ignoreCase = true)) {
                        val keyUriRaw = HLS_URI_REGEX.find(line)?.groupValues?.getOrNull(1)
                        if (!keyUriRaw.isNullOrBlank()) {
                            val keyUrl = resolveRelativeUrl(resolvedPlaylistUrl, keyUriRaw)
                            keyBytes = fetchBytesWithRetry(client, keyUrl, headers, identity, taskTag, preferOrigUa, isCancelled)
                        }
                        val ivRaw = HLS_IV_REGEX.find(line)?.groupValues?.getOrNull(1)
                        explicitIv = ivRaw?.let { hexToBytes(it.padStart(32, '0')) }
                    }
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    var segIdx = idx + 1
                    while (segIdx < lines.size && (lines[segIdx].isEmpty() || lines[segIdx].startsWith("#"))) {
                        segIdx++
                    }
                    if (segIdx < lines.size) {
                        val segUrl = resolveRelativeUrl(resolvedPlaylistUrl, lines[segIdx])
                        val seq = mediaSequence + segments.size
                        segments += HlsSegment(
                            url = segUrl,
                            sequence = seq,
                            keyMethod = keyMethod,
                            keyBytes = keyBytes,
                            explicitIv = explicitIv
                        )
                    }
                    idx = segIdx
                }
            }
            idx++
        }

        if (segments.isEmpty()) {
            throw IllegalStateException("No se encontraron fragmentos descargables")
        }

        val totalCount = segments.size
        val startIndex = resumeIndex.coerceIn(0, totalCount)
        if (startIndex >= totalCount && hlsFile.exists() && hlsFile.length() > 0L) {
            onProgress(
                VodDownloadProgress(
                    downloadedBytes = hlsFile.length(),
                    totalBytes = hlsFile.length(),
                    fraction = 1f,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L
                )
            )
            return@coroutineScope listOf(hlsFile)
        }

        var downloadedBytes = if (startIndex > 0) resumeBytes else 0L
        if (startIndex > 0) {
            val frac0 = startIndex.toFloat() / totalCount.toFloat()
            val estTotal0 = if (frac0 > 0.05f) (downloadedBytes / frac0).toLong() else 0L
            onProgress(
                VodDownloadProgress(
                    downloadedBytes = downloadedBytes,
                    totalBytes = estTotal0,
                    fraction = frac0.coerceIn(0f, 0.99f)
                )
            )
        }

        val workerSem = Semaphore(HLS_PARALLEL_WORKERS)
        val lookaheadWindow = HLS_PARALLEL_WORKERS * 2
        val deferreds = arrayOfNulls<CompletableDeferred<ByteArray>>(totalCount)

        fun launchSegmentFetch(segIndex: Int) {
            if (segIndex >= totalCount || deferreds[segIndex] != null) return
            val slot = CompletableDeferred<ByteArray>()
            deferreds[segIndex] = slot
            val seg = segments[segIndex]
            async(Dispatchers.IO) {
                workerSem.withPermit {
                    try {
                        var rawBytes: ByteArray? = null
                        var attempt = 0
                        while (attempt < 4 && rawBytes == null) {
                            if (isCancelled()) throw InterruptedException("Descarga cancelada")
                            rawBytes = fetchBytes(client, seg.url, headers, identity, taskTag, preferOrigUa)
                            if (rawBytes == null) {
                                attempt++
                                if (attempt < 4) delay(300L * attempt)
                            }
                        }
                        val payload = rawBytes
                            ?: throw IllegalStateException("No se pudo descargar el fragmento ${segIndex + 1} de $totalCount")
                        val decrypted = if (seg.keyMethod.equals("AES-128", ignoreCase = true) && seg.keyBytes != null) {
                            val iv = seg.explicitIv ?: sequenceToIv(seg.sequence)
                            decryptAes128(payload, seg.keyBytes, iv)
                        } else {
                            payload
                        }
                        slot.complete(decrypted)
                    } catch (t: Throwable) {
                        slot.completeExceptionally(t)
                    }
                }
            }
        }

        FileOutputStream(hlsFile, startIndex > 0).use { stagedOut ->
            if (startIndex == 0 && !mapUrl.isNullOrBlank()) {
                val initData = fetchBytesWithRetry(client, mapUrl, headers, identity, taskTag, preferOrigUa, isCancelled)
                if (initData != null && initData.isNotEmpty()) {
                    stagedOut.write(initData)
                    stagedOut.flush()
                    downloadedBytes += initData.size
                }
            }

            for (i in startIndex until minOf(startIndex + lookaheadWindow, totalCount)) {
                launchSegmentFetch(i)
            }

            val startTimeMs = System.currentTimeMillis()
            var lastWindowMs = startTimeMs
            var lastWindowBytes = downloadedBytes
            var smoothedSpeed = 0L

            for (index in startIndex until totalCount) {
                if (isCancelled()) throw InterruptedException("Descarga cancelada")
                launchSegmentFetch(index + lookaheadWindow)

                val bytesToWrite = deferreds[index]!!.await()
                deferreds[index] = null
                stagedOut.write(bytesToWrite)
                stagedOut.flush()
                downloadedBytes += bytesToWrite.size

                val frac = (index + 1).toFloat() / totalCount.toFloat()
                val estTotal = if (frac > 0.05f) (downloadedBytes / frac).toLong() else 0L
                runCatching {
                    ckptFile.writeText("${index + 1}\n$downloadedBytes\n$totalCount\n$estTotal")
                }

                val now = System.currentTimeMillis()
                val dt = now - lastWindowMs
                if (dt >= 350L || index == startIndex) {
                    val instantSpeed = if (dt > 0L) ((downloadedBytes - lastWindowBytes) * 1000L) / dt else 0L
                    smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 3L) + instantSpeed) / 4L
                    lastWindowMs = now
                    lastWindowBytes = downloadedBytes
                }
                val elapsedSec = ((now - startTimeMs) / 1000L).coerceAtLeast(1L)
                val progressFractionSinceResume = ((index + 1 - startIndex).toFloat() / (totalCount - startIndex).coerceAtLeast(1).toFloat())
                val eta = if (progressFractionSinceResume > 0.03f && index + 1 < totalCount) {
                    ((elapsedSec / progressFractionSinceResume) - elapsedSec).toLong().coerceAtLeast(0L)
                } else {
                    -1L
                }
                onProgress(
                    VodDownloadProgress(
                        downloadedBytes = downloadedBytes,
                        totalBytes = estTotal,
                        fraction = frac.coerceIn(0f, 1f),
                        speedBytesPerSec = smoothedSpeed,
                        etaSeconds = eta
                    )
                )
            }
            stagedOut.flush()
        }

        onProgress(
            VodDownloadProgress(
                downloadedBytes = downloadedBytes,
                totalBytes = downloadedBytes,
                fraction = 1f,
                speedBytesPerSec = 0L,
                etaSeconds = 0L
            )
        )
        listOf(hlsFile)
    }

    private data class HlsSegment(
        val url: String,
        val sequence: Long,
        val keyMethod: String?,
        val keyBytes: ByteArray?,
        val explicitIv: ByteArray?
    )

    private class DownloadSink(
        val outputStream: OutputStream,
        val displayBase: String,
        private val mediaUri: Uri?,
        private val file: File?
    ) {
        fun playableUriString(): String? {
            return mediaUri?.toString() ?: file?.let { Uri.fromFile(it).toString() }
        }

        fun finalizeSuccess(context: Context) {
            val uri = mediaUri
            val f = file
            if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, values, null, null)
            } else if (f != null) {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(f.absolutePath),
                    null,
                    null
                )
            }
        }

        fun abortCleanup(context: Context) {
            runCatching { outputStream.close() }
            val uri = mediaUri
            if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
            val f = file
            if (f != null && f.exists()) {
                runCatching { f.delete() }
            }
        }
    }

    private fun createDownloadSink(
        context: Context,
        subfolder: String,
        fileName: String,
        mimeType: String
    ): DownloadSink {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val downloadValues = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$subfolder")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val insertedDownload = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, downloadValues)
            }
            val uriFromDownloads = insertedDownload.getOrNull()
            if (uriFromDownloads != null) {
                val stream = resolver.openOutputStream(uriFromDownloads)
                    ?: throw IllegalStateException("No se pudo abrir flujo de escritura en Descargas")
                return DownloadSink(
                    outputStream = stream,
                    displayBase = "Descargas",
                    mediaUri = uriFromDownloads,
                    file = null
                )
            }
            if (mimeType.startsWith("audio/", ignoreCase = true)) {
                val audioValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$subfolder")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uriFromMusic = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioValues)
                    ?: throw (insertedDownload.exceptionOrNull()
                        ?: IllegalStateException("No se pudo crear archivo de audio en Descargas"))
                val stream = resolver.openOutputStream(uriFromMusic)
                    ?: throw IllegalStateException("No se pudo abrir flujo de escritura en Música")
                return DownloadSink(
                    outputStream = stream,
                    displayBase = "Música",
                    mediaUri = uriFromMusic,
                    file = null
                )
            }
            val videoValues = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$subfolder")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uriFromMovies = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, videoValues)
                ?: throw (insertedDownload.exceptionOrNull()
                    ?: IllegalStateException("No se pudo crear archivo en Descargas"))
            val stream = resolver.openOutputStream(uriFromMovies)
                ?: throw IllegalStateException("No se pudo abrir flujo de escritura en Películas")
            return DownloadSink(
                outputStream = stream,
                displayBase = "Películas",
                mediaUri = uriFromMovies,
                file = null
            )
        } else {
            val publicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(publicRoot, subfolder)
            val createdPublic = runCatching {
                if (!targetDir.exists()) targetDir.mkdirs()
                targetDir.exists() && targetDir.canWrite()
            }.getOrDefault(false)
            val finalDir = if (createdPublic) {
                targetDir
            } else {
                File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), subfolder).apply {
                    if (!exists()) mkdirs()
                }
            }
            val targetFile = File(finalDir, fileName)
            return DownloadSink(
                outputStream = FileOutputStream(targetFile),
                displayBase = "Descargas",
                mediaUri = null,
                file = targetFile
            )
        }
    }

    private fun inferFileExtension(option: VodDownloadOption): String {
        if (option.isAudioMp3) return "mp3"
        val cleanPath = option.url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            option.isHls || cleanPath.endsWith(".m3u8") -> "ts"
            cleanPath.endsWith(".mkv") -> "mkv"
            cleanPath.endsWith(".webm") && option.audioUrl.isNullOrBlank() -> "webm"
            else -> "mp4"
        }
    }

    private fun formatResolutionLabel(heightPx: Int, bitrateBps: Long): String {
        val mbps = if (bitrateBps > 0L) {
            String.format(Locale.US, " · %.1f Mbps", bitrateBps / 1_000_000f)
        } else {
            ""
        }
        return when {
            heightPx >= 2160 -> "2160p 4K$mbps"
            heightPx >= 1080 -> "1080p Full HD$mbps"
            heightPx >= 720 -> "720p HD$mbps"
            heightPx > 0 -> "${heightPx}p SD$mbps"
            bitrateBps > 0L -> String.format(Locale.US, "%.1f Mbps", bitrateBps / 1_000_000f)
            else -> "Calidad original"
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, ref: String): String {
        val cleanRef = ref.trim()
        if (cleanRef.startsWith("http://", true) || cleanRef.startsWith("https://", true)) {
            return cleanRef
        }
        return runCatching {
            URI(baseUrl).resolve(cleanRef).toString()
        }.getOrDefault(cleanRef)
    }

    private fun fetchText(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity = generateUniqueIdentity(),
        taskTag: String? = null,
        preferOriginalUa: Boolean = false
    ): String? {
        val req = buildDownloadRequest(
            url = url,
            baseHeaders = headers,
            identity = identity,
            taskTag = taskTag,
            preferOriginalUa = preferOriginalUa
        )
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    private suspend fun fetchTextWithRetry(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        preferOriginalUa: Boolean,
        isCancelled: () -> Boolean,
        maxAttempts: Int = 3
    ): String? {
        repeat(maxAttempts) { attempt ->
            if (isCancelled()) throw InterruptedException("Descarga cancelada")
            val text = fetchText(client, url, headers, identity, taskTag, preferOriginalUa)
            if (text != null) return text
            if (attempt + 1 < maxAttempts) delay(300L * (attempt + 1))
        }
        return null
    }

    private suspend fun fetchBytesWithRetry(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity,
        taskTag: String?,
        preferOriginalUa: Boolean,
        isCancelled: () -> Boolean,
        maxAttempts: Int = 3
    ): ByteArray? {
        repeat(maxAttempts) { attempt ->
            if (isCancelled()) throw InterruptedException("Descarga cancelada")
            val bytes = fetchBytes(client, url, headers, identity, taskTag, preferOriginalUa)
            if (bytes != null) return bytes
            if (attempt + 1 < maxAttempts) delay(300L * (attempt + 1))
        }
        return null
    }

    private fun fetchBytes(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        identity: DownloadIdentity = generateUniqueIdentity(),
        taskTag: String? = null,
        preferOriginalUa: Boolean = false
    ): ByteArray? {
        val req = buildDownloadRequest(
            url = url,
            baseHeaders = headers,
            identity = identity,
            taskTag = taskTag,
            preferOriginalUa = preferOriginalUa
        )
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
        }.getOrNull()
    }

    private fun sequenceToIv(seq: Long): ByteArray {
        val iv = ByteArray(16)
        var s = seq
        for (i in 15 downTo 8) {
            iv[i] = (s and 0xFF).toByte()
            s = s ushr 8
        }
        return iv
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.takeLast(32).padStart(32, '0')
        return ByteArray(16) { idx ->
            clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }

    private fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }
}
