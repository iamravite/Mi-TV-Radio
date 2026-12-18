package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.data.model.ResolvedStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Dynamic sports stream resolver ported from tvplus.js (TvPlus / DSports / ESPN / TyC / TUDN).
 * Resolves live/live2/live3/live4 core.php -> stream.php -> tokenized index.m3u8 via DoH,
 * verifies #EXTM3U 200 OK, and caches tokens for fast zapping on Fire TV.
 */
class TvPlusResolver(
    private val client: OkHttpClient = DnsXResolver.portalOkHttpClient()
) {
    private data class CachedChannel(
        val url: String,
        val headers: Map<String, String>,
        val expiresAtMs: Long,
        val atMs: Long,
        val prefix: String = ""
    )

    companion object {
        private const val FORCE_KEEP_MS = 15_000L // 15s anti-double-tap guard; lets recovery genuinely refresh dead streams
        private const val DEAD_COOLDOWN_MS = 60_000L

        private val PAGE_URLS: Map<String, String> = mapOf(
            "directvsports" to "https://www.tvplusgratis.org/directv-sports-en-vivo.php",
            "directvsports2" to "https://www.tvplusgratis.org/directv-sports-2-en-vivo.php",
            "directvsportsplus" to "https://www.tvplusgratis.org/directv-sports-plus-en-vivo.php",
            "espn" to "https://www.tvplusgratis.org/espn-en-vivo.php",
            "espn2" to "https://www.tvplusgratis.org/espn-2-en-vivo.php",
            "espn3" to "https://www.tvplusgratis.org/espn-3-en-vivo.php",
            "espn4" to "https://www.tvplusgratis.org/espn-4-en-vivo.php",
            "espn5" to "https://www.tvplusgratis.org/espn-5-en-vivo.php",
            "espn6" to "https://www.tvplusgratis.org/espn-6-en-vivo.php",
            "espn7" to "https://www.tvplusgratis.org/espn-7-en-vivo.php",
            "espnpremiumlat" to "https://www.tvplusgratis.org/espn-premium-en-vivo.php",
            "espnmexico" to "https://www.tvplusgratis.org/espn-mexico-en-vivo.php",
            "espn2mexico" to "https://www.tvplusgratis.org/espn-2-mexico-en-vivo.php",
            "espn3mexico" to "https://www.tvplusgratis.org/espn-3-mexico-en-vivo.php",
            "espn4mexico" to "https://www.tvplusgratis.org/espn-4-mexico-en-vivo.php",
            "espn5mexico" to "https://www.tvplusgratis.org/espn-5-mexico-en-vivo.php",
            "tycsports" to "https://www.tvplusgratis.org/tyc-sports-en-vivo.php",
            "tudn" to "https://www.tvplusgratis.org/tudn-en-vivo.php",
            "skysportslaliga" to "https://www.tvplusgratis.org/sky-sports-la-liga-en-vivo.php",
            "movistarligadecampeones" to "https://www.tvplusgratis.org/movistar-liga-campeones-en-vivo.php",
            "foxsports" to "https://www.tvplusgratis.org/fox-sports-en-vivo.php",
            "liga1" to "https://www.tvplusgratis.org/liga-1-en-vivo.php",
            "liga1max" to "https://www.tvplusgratis.org/liga-1-max-en-vivo.php",
            "aztecadeportes" to "https://www.tvplusgratis.org/azteca-deportes-en-vivo.php",
            "beinsportsxtra" to "https://www.tvplusgratis.org/bein-sports-xtra-en-vivo.php"
        )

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

    private val cache = ConcurrentHashMap<String, CachedChannel>()
    private val deadUntil = ConcurrentHashMap<String, Long>()
    @Volatile
    private var hostDeadUntilMs: Long = 0L

    suspend fun resolve(canalCode: String, force: Boolean = false): Result<ResolvedStream> =
        withContext(Dispatchers.IO) {
            runCatching {
                currentCoroutineContext().ensureActive()
                val normCode = canalCode.removePrefix("tvplus:").trim().lowercase()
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
                    error("Señal no disponible temporalmente ($normCode)")
                }

                val pageUrl = PAGE_URLS[normCode]
                    ?: "https://www.tvplusgratis.org/$normCode-en-vivo.php"
                val basePrefixes = listOf("live", "live2", "live3", "live4")
                val prefixes = if (force && hit != null && hit.prefix.isNotEmpty()) {
                    basePrefixes.filterNot { it == hit.prefix } + hit.prefix
                } else {
                    basePrefixes
                }
                val lastReasonRef = AtomicReference("")
                val winner = coroutineScope {
                    val resultChan = Channel<ResolvedStream>(Channel.BUFFERED)
                    val workers = prefixes.map { prefix ->
                        launch {
                            val resolved = resolveSingleBridge(
                                prefix = prefix,
                                normCode = normCode,
                                pageUrl = pageUrl,
                                onError = { reason -> lastReasonRef.compareAndSet("", reason) }
                            )
                            if (resolved != null) {
                                resultChan.trySend(resolved)
                            }
                        }
                    }
                    launch {
                        workers.forEach { it.join() }
                        resultChan.close()
                    }
                    val firstValid = resultChan.receiveCatching().getOrNull()
                    workers.forEach { it.cancel() }
                    resultChan.close()
                    firstValid
                }
                if (winner != null) {
                    deadUntil.remove(normCode)
                    return@runCatching winner
                }

                deadUntil[normCode] = System.currentTimeMillis() + DEAD_COOLDOWN_MS
                error("Señal no disponible ($normCode): ${lastReasonRef.get().ifBlank { "sin respuesta" }}")
            }.also { result ->
                if (result.exceptionOrNull() is CancellationException) {
                    throw result.exceptionOrNull()!!
                }
            }
        }

    private suspend fun resolveSingleBridge(
        prefix: String,
        normCode: String,
        pageUrl: String,
        onError: (String) -> Unit
    ): ResolvedStream? {
        currentCoroutineContext().ensureActive()
        val bridgeUrl = "https://www.tvplusgratis.org/$prefix/core.php?canal=$normCode"
        val (bridgeCode, bridgeBody) = httpGet(
            bridgeUrl,
            mapOf("User-Agent" to "Mozilla/5.0", "Referer" to pageUrl, "Accept" to "text/html,*/*")
        )
        if (bridgeCode != 200 || bridgeBody.isBlank()) {
            onError(if (bridgeCode < 0) "timeout en puente" else "bridge HTTP $bridgeCode")
            if (bridgeCode == -2) {
                hostDeadUntilMs = System.currentTimeMillis() + DEAD_COOLDOWN_MS
            }
            return null
        }

        val decodedBridge = decodeHtmlEntities(bridgeBody)
        val directPlaylist = findPlaylistUrl(decodedBridge)
        if (directPlaylist.isNotEmpty()) {
            val stored = store(normCode, directPlaylist, bridgeUrl, prefix)
            return ResolvedStream(
                url = stored.url,
                headers = stored.headers,
                mimeType = "application/x-mpegurl",
                sourceLabel = "HD"
            )
        }

        val streamUrl = findStreamBridgeUrl(decodedBridge)
        if (streamUrl.isEmpty()) {
            onError("sin stream.php")
            return null
        }

        val (streamCode, streamBody) = httpGet(
            streamUrl,
            mapOf("User-Agent" to "Mozilla/5.0", "Referer" to pageUrl, "Accept" to "text/html,*/*")
        )
        if (streamCode != 200 || streamBody.isBlank()) {
            onError("stream.php HTTP $streamCode")
            return null
        }

        val manifestUrl = findPlaylistUrl(decodeHtmlEntities(streamBody))
        if (manifestUrl.isEmpty()) {
            onError("sin playlist")
            return null
        }

        val (manifestCode, manifestBody) = httpGet(
            manifestUrl,
            mapOf("User-Agent" to "Mozilla/5.0", "Referer" to streamUrl)
        )
        if (manifestCode == 200 && manifestBody.contains("#EXTM3U", ignoreCase = true)) {
            val stored = store(normCode, manifestUrl, streamUrl, prefix)
            return ResolvedStream(
                url = stored.url,
                headers = stored.headers,
                mimeType = "application/x-mpegurl",
                sourceLabel = "HD"
            )
        }
        onError("manifiesto HTTP $manifestCode")
        return null
    }

    private fun store(code: String, manifestUrl: String, referer: String, prefix: String): CachedChannel {
        val now = System.currentTimeMillis()
        val expMs = expiryFromTokenMs(manifestUrl)
        val expiresAt = if (expMs > now) expMs - 60_000L else now + 45 * 60_000L
        val entry = CachedChannel(
            url = manifestUrl,
            headers = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to referer),
            expiresAtMs = expiresAt,
            atMs = now,
            prefix = prefix
        )
        cache[code] = entry
        return entry
    }

    private suspend fun httpGet(url: String, headers: Map<String, String>): Pair<Int, String> {
        currentCoroutineContext().ensureActive()
        return try {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: java.net.SocketTimeoutException) {
            -2 to (ex.message ?: "timeout")
        } catch (_: Exception) {
            -1 to ""
        }
    }
}
