package cu.mitvplus.raat.data.portal

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Lightweight background probe to detect the real pixel height (e.g. 1080, 720, 480)
 * of live TV source variants using the app's own DnsXResolver-backed HTTP client.
 */
object LiveResolutionProbe {
    private const val MAX_PLAYLIST_BYTES = 128 * 1024
    private const val MAX_SAMPLE_BYTES = 1024 * 1024
    private const val MIN_VALID_HEIGHT = 120
    private const val MAX_VALID_HEIGHT = 4320

    private val cachedHeights = ConcurrentHashMap<String, Int>()
    private val hlsResolutionRegex = Regex("""RESOLUTION\s*=\s*\d+\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)

    private val probeClient: OkHttpClient by lazy {
        DnsXResolver.portalOkHttpClient().newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private fun cacheKey(channelId: String, trackIndex: Int): String = "$channelId:$trackIndex"

    fun getCached(channelId: String, trackIndex: Int): Int? =
        cachedHeights[cacheKey(channelId, trackIndex)]?.takeIf { it in MIN_VALID_HEIGHT..MAX_VALID_HEIGHT }

    fun putCached(channelId: String, trackIndex: Int, heightPx: Int) {
        if (channelId.isBlank() || trackIndex < 0) return
        if (heightPx in MIN_VALID_HEIGHT..MAX_VALID_HEIGHT) {
            cachedHeights[cacheKey(channelId, trackIndex)] = heightPx
        }
    }

    suspend fun probeHeight(
        context: Context,
        url: String,
        headers: Map<String, String>,
        mimeType: String?
    ): Int = withContext(Dispatchers.IO) {
        if (url.isBlank() || (!url.startsWith("http://", true) && !url.startsWith("https://", true))) {
            return@withContext 0
        }
        val lowUrl = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val isHls = mimeType.equals("application/x-mpegurl", true) ||
            mimeType.equals("application/vnd.apple.mpegurl", true) ||
            lowUrl.endsWith(".m3u8")

        if (isHls) {
            val hlsHeight = probeHls(context, url, headers)
            if (hlsHeight in MIN_VALID_HEIGHT..MAX_VALID_HEIGHT) return@withContext hlsHeight
        }
        val ext = if (lowUrl.endsWith(".mp4")) ".mp4" else ".ts"
        probeBinarySample(context, url, headers, ext)
    }

    private suspend fun probeHls(
        context: Context,
        url: String,
        headers: Map<String, String>
    ): Int {
        val text = fetchBytes(url, headers, MAX_PLAYLIST_BYTES)?.toString(Charsets.UTF_8) ?: return 0
        val masterMax = hlsResolutionRegex.findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in MIN_VALID_HEIGHT..MAX_VALID_HEIGHT }
            .maxOrNull()
        if (masterMax != null) return masterMax

        // Media playlist without RESOLUTION tag: sample first non-comment URI.
        val firstUri = text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith('#') }
            ?: return 0
        val resolved = runCatching { URI(url).resolve(firstUri).toString() }.getOrNull() ?: return 0
        val lowSeg = resolved.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        if (lowSeg.endsWith(".m3u8")) {
            val nested = fetchBytes(resolved, headers, MAX_PLAYLIST_BYTES)?.toString(Charsets.UTF_8) ?: return 0
            val nestedSeg = nested.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith('#') }
                ?: return 0
            val nestedUrl = runCatching { URI(resolved).resolve(nestedSeg).toString() }.getOrNull() ?: return 0
            val ext = if (nestedUrl.substringBefore('?').lowercase(Locale.ROOT).endsWith(".mp4")) ".mp4" else ".ts"
            return probeBinarySample(context, nestedUrl, headers, ext)
        }
        val ext = if (lowSeg.endsWith(".mp4")) ".mp4" else ".ts"
        return probeBinarySample(context, resolved, headers, ext)
    }

    private suspend fun fetchBytes(
        url: String,
        headers: Map<String, String>,
        maxBytes: Int
    ): ByteArray? {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) reqBuilder.header(k, v)
        }
        return try {
            currentCoroutineContext().ensureActive()
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val source = resp.body?.source() ?: return null
                val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (total < maxBytes) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buf, 0, minOf(buf.size, maxBytes - total))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                if (total == 0) null else out.toByteArray()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun probeBinarySample(
        context: Context,
        url: String,
        headers: Map<String, String>,
        extension: String
    ): Int {
        val tmpFile = File(context.cacheDir, "live_res_${UUID.randomUUID()}$extension")
        return try {
            val reqBuilder = Request.Builder().url(url).get()
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) reqBuilder.header(k, v)
            }
            var downloaded = 0
            currentCoroutineContext().ensureActive()
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return 0
                val cType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (cType.contains("text/html") || cType.contains("application/json")) return 0
                val stream = resp.body?.byteStream() ?: return 0
                FileOutputStream(tmpFile).use { fos ->
                    val buf = ByteArray(16 * 1024)
                    while (downloaded < MAX_SAMPLE_BYTES) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buf, 0, minOf(buf.size, MAX_SAMPLE_BYTES - downloaded))
                        if (read <= 0) break
                        fos.write(buf, 0, read)
                        downloaded += read
                    }
                }
            }
            if (downloaded < 16 * 1024) return 0
            extractHeightFromFile(tmpFile)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            0
        } finally {
            runCatching { if (tmpFile.exists()) tmpFile.delete() }
        }
    }

    private fun extractHeightFromFile(file: File): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/", ignoreCase = true) && fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                    val h = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                    if (h in MIN_VALID_HEIGHT..MAX_VALID_HEIGHT) return h
                }
            }
            0
        } catch (_: Exception) {
            0
        } finally {
            runCatching { extractor.release() }
        }
    }
}
