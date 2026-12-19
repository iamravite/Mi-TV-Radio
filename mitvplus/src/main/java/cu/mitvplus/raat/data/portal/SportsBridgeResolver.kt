package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.data.model.ResolvedStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Dynamic sports stream resolver (DSports / ESPN / TyC / TUDN).
 * Sequential live/live2/live3/live4 core.php (3.5s) -> stream.php (6s) -> tokenized index.m3u8 (6s),
 * verifies #EXTM3U 200 OK, and caches tokens (~10m keep window) for fast zapping.
 */
class SportsBridgeResolver(
    private val client: OkHttpClient = DnsXResolver.portalOkHttpClient()
) {
    private data class CachedChannel(
        val url: String,
        val headers: Map<String, String>,
        val expiresAtMs: Long,
        val atMs: Long
    )

    companion object {
        private const val FORCE_KEEP_MS = 600_000L // 10 min
        private const val DEAD_COOLDOWN_MS = 60_000L
        private const val BRIDGE_TIMEOUT_MS = 3_500L
        private const val STREAM_TIMEOUT_MS = 6_000L

        private val BASE_URL: String by lazy {
            String(
                android.util.Base64.decode(
                    "aHR0cHM6Ly93d3cudHZwbHVzZ3JhdGlzLm9yZw==",
                    android.util.Base64.DEFAULT
                ),
                Charsets.UTF_8
            )
        }

        fun baseUrl(): String = BASE_URL

        private val PAGE_URLS: Map<String, String> by lazy {
            mapOf(
                "directvsports" to "$BASE_URL/directv-sports-en-vivo.php",
                "directvsports2" to "$BASE_URL/directv-sports-2-en-vivo.php",
                "directvsportsplus" to "$BASE_URL/directv-sports-plus-en-vivo.php",
                "espn" to "$BASE_URL/espn-en-vivo.php",
                "espn2" to "$BASE_URL/espn-2-en-vivo.php",
                "espn3" to "$BASE_URL/espn-3-en-vivo.php",
                "espn4" to "$BASE_URL/espn-4-en-vivo.php",
                "espn5" to "$BASE_URL/espn-5-en-vivo.php",
                "espn6" to "$BASE_URL/espn-6-en-vivo.php",
                "espn7" to "$BASE_URL/espn-7-en-vivo.php",
                "espnpremiumlat" to "$BASE_URL/espn-premium-en-vivo.php",
                "espnmexico" to "$BASE_URL/espn-mexico-en-vivo.php",
                "espn2mexico" to "$BASE_URL/espn-2-mexico-en-vivo.php",
                "espn3mexico" to "$BASE_URL/espn-3-mexico-en-vivo.php",
                "espn4mexico" to "$BASE_URL/espn-4-mexico-en-vivo.php",
                "espn5mexico" to "$BASE_URL/espn-5-mexico-en-vivo.php",
                "tycsports" to "$BASE_URL/tyc-sports-en-vivo.php",
                "tudn" to "$BASE_URL/tudn-en-vivo.php",
                "skysportslaliga" to "$BASE_URL/sky-sports-la-liga-en-vivo.php",
                "movistarligadecampeones" to "$BASE_URL/movistar-liga-campeones-en-vivo.php",
                "foxsports" to "$BASE_URL/fox-sports-en-vivo.php",
                "liga1" to "$BASE_URL/liga-1-en-vivo.php",
                "liga1max" to "$BASE_URL/liga-1-max-en-vivo.php",
                "aztecadeportes" to "$BASE_URL/azteca-deportes-en-vivo.php",
                "beinsportsxtra" to "$BASE_URL/bein-sports-xtra-en-vivo.php"
            )
        }

        private val PLAYLIST_REGEX =
            Regex("""https?://[^\s'"<>`\\]*/playlist/[0-9]+/index\.m3u8\?token=[a-zA-Z0-9_-]+""")

        private val STREAM_BRIDGE_REGEX =
            Regex("""https?://[^\s'"<>`\\]*/stream\.php\?[^\s'"<>`\\]+""")

        private val TOKEN_REGEX = Regex("""token=([^&]+)""")

        fun decodeHtmlEntities(str: String): String {
            return str
                .replace("\\x2F", "/")
                .replace("\\/", "/")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }

        fun findPlaylistUrl(text: String): String {
            return PLAYLIST_REGEX.find(text)?.value.orEmpty()
        }

        fun findStreamBridgeUrl(text: String): String {
            return STREAM_BRIDGE_REGEX.find(text)?.value.orEmpty()
        }

        fun expiryFromTokenMs(manifestUrl: String): Long {
            val token = TOKEN_REGEX.find(manifestUrl)?.groupValues?.getOrNull(1) ?: return 0L
            for (part in token.split('-')) {
                val n = part.toLongOrNull() ?: continue
                if (n in 1_000_000_001L..3_999_999_999L) {
                    return n * 1000L
                }
            }
            return 0L
        }
    }

    private val bridgeClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(BRIDGE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(BRIDGE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(BRIDGE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val streamClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(STREAM_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val cache = ConcurrentHashMap<String, CachedChannel>()
    private val deadUntil = ConcurrentHashMap<String, Long>()
    @Volatile
    private var hostDeadUntilMs: Long = 0L

    suspend fun resolve(canalCode: String, force: Boolean = false): Result<ResolvedStream> =
        withContext(Dispatchers.IO) {
            runCatching {
                currentCoroutineContext().ensureActive()
                val normCode = canalCode.removePrefix("sports:").trim().lowercase()
                require(normCode.isNotEmpty()) { "Código de canal vacío" }

                val now = System.currentTimeMillis()
                val hit = cache[normCode]
                if (hit != null && now < hit.expiresAtMs && (!force || now - hit.atMs < FORCE_KEEP_MS)) {
                    return@runCatching ResolvedStream(
                        url = hit.url,
                        headers = hit.headers,
                        mimeType = "application/x-mpegurl",
                        sourceLabel = "HD"
                    )
                }

                if (!force && now < hostDeadUntilMs) {
                    error("Fuente deportiva temporalmente fuera de línea")
                }
                val chDead = deadUntil[normCode] ?: 0L
                if (!force && now < chDead) {
                    error("Señal deportiva no disponible en la fuente ($normCode); se reintenta en 1 minuto")
                }

                val pageUrl = PAGE_URLS[normCode]
                    ?: "$BASE_URL/$normCode-en-vivo.php"
                val prefixes = listOf("live", "live2", "live3", "live4")
                var lastText = ""

                for (prefix in prefixes) {
                    currentCoroutineContext().ensureActive()
                    val bridgeUrl = "$BASE_URL/$prefix/core.php?canal=$normCode"
                    val (bridgeCode, bridgeBody, bridgeMsg) = httpGet(
                        targetClient = bridgeClient,
                        url = bridgeUrl,
                        headers = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to pageUrl, "Accept" to "text/html,*/*")
                    )
                    if (bridgeCode != 200 || bridgeBody.isBlank()) {
                        lastText = if (bridgeMsg.isNotBlank()) bridgeMsg else "bridge HTTP $bridgeCode"
                        if (bridgeCode == -2 || bridgeMsg.contains("timed out", ignoreCase = true) ||
                            bridgeMsg.contains("refused", ignoreCase = true)
                        ) {
                            hostDeadUntilMs = System.currentTimeMillis() + DEAD_COOLDOWN_MS
                            deadUntil[normCode] = System.currentTimeMillis() + DEAD_COOLDOWN_MS
                            error("Servidor deportivo no responde ($lastText)")
                        }
                        continue
                    }

                    val decodedBridge = decodeHtmlEntities(bridgeBody)
                    val directPlaylist = findPlaylistUrl(decodedBridge)
                    if (directPlaylist.isNotEmpty()) {
                        val stored = store(normCode, directPlaylist, bridgeUrl)
                        return@runCatching ResolvedStream(
                            url = stored.url,
                            headers = stored.headers,
                            mimeType = "application/x-mpegurl",
                            sourceLabel = "HD"
                        )
                    }

                    val streamUrl = findStreamBridgeUrl(decodedBridge)
                    if (streamUrl.isEmpty()) {
                        lastText = "sin stream.php"
                        continue
                    }

                    val (streamCode, streamBody, streamMsg) = httpGet(
                        targetClient = streamClient,
                        url = streamUrl,
                        headers = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to pageUrl, "Accept" to "text/html,*/*")
                    )
                    if (streamCode != 200 || streamBody.isBlank()) {
                        lastText = if (streamMsg.isNotBlank()) streamMsg else "stream.php HTTP $streamCode"
                        continue
                    }

                    val manifestUrl = findPlaylistUrl(decodeHtmlEntities(streamBody))
                    if (manifestUrl.isEmpty()) {
                        lastText = "sin playlist"
                        continue
                    }

                    val (manifestCode, manifestBody, _) = httpGet(
                        targetClient = streamClient,
                        url = manifestUrl,
                        headers = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to streamUrl)
                    )
                    if (manifestCode == 200 && manifestBody.contains("#EXTM3U", ignoreCase = true)) {
                        val stored = store(normCode, manifestUrl, streamUrl)
                        return@runCatching ResolvedStream(
                            url = stored.url,
                            headers = stored.headers,
                            mimeType = "application/x-mpegurl",
                            sourceLabel = "HD"
                        )
                    }
                    lastText = "manifiesto HTTP ${if (manifestCode < 0) "error" else manifestCode}"
                }

                deadUntil[normCode] = System.currentTimeMillis() + DEAD_COOLDOWN_MS
                val suffix = if (lastText.isNotBlank()) " [$lastText]" else ""
                error("Señal deportiva no disponible en la fuente ($normCode)$suffix")
            }.also { result ->
                if (result.exceptionOrNull() is CancellationException) {
                    throw result.exceptionOrNull()!!
                }
            }
        }

    private fun store(code: String, manifestUrl: String, referer: String): CachedChannel {
        val now = System.currentTimeMillis()
        val expMs = expiryFromTokenMs(manifestUrl)
        val expiresAt = if (expMs > now) expMs - 60_000L else now + 45 * 60_000L
        val entry = CachedChannel(
            url = manifestUrl,
            headers = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to referer),
            expiresAtMs = expiresAt,
            atMs = now
        )
        cache[code] = entry
        return entry
    }

    private suspend fun httpGet(
        targetClient: OkHttpClient,
        url: String,
        headers: Map<String, String>
    ): Triple<Int, String, String> {
        currentCoroutineContext().ensureActive()
        return try {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            DnsXResolver.executeCancellable(targetClient, req).use { resp ->
                Triple(resp.code, resp.body?.string().orEmpty(), "")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: java.net.SocketTimeoutException) {
            Triple(-2, "", ex.message ?: "tiempo agotado")
        } catch (ex: java.net.ConnectException) {
            Triple(-2, "", ex.message ?: "conexion rechazada")
        } catch (ex: Exception) {
            Triple(-1, "", ex.message ?: "")
        }
    }
}
