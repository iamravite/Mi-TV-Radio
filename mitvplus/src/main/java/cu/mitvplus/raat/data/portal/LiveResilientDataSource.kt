package cu.mitvplus.raat.data.portal

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import cu.mitvplus.raat.data.model.BackupStreamUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Endpoint descriptor pairing a Live CDN mirror URL with its signed HTTP headers
 * (e.g., `Content-Auth`, `Content-License`, `User-Agent`, `App`, `App-Version`).
 */
data class LiveMirrorEndpoint(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val factory: HttpDataSource.Factory? = null
)

/**
 * In-memory bounded LRU segment ring cache for Live HLS media segments (`.ts`, `.m4s`, `.aac`).
 * Never caches dynamic `.m3u8` playlists. Keyed canonically (stripping volatile auth query tokens)
 * so mirror failover or HLS playlist re-anchors hit already-downloaded segments in < 1 ms without
 * disk flash wear on FireTV.
 */
object LiveSegmentMemoryCache {

    private val maxCacheBytes: Long by lazy {
        val heapBytes = Runtime.getRuntime().maxMemory().coerceAtLeast(64L * 1024L * 1024L)
        (heapBytes / 6L).coerceIn(24L * 1024L * 1024L, 96L * 1024L * 1024L)
    }
    private const val MAX_ENTRY_BYTES = 10 * 1024 * 1024
    private const val MAX_ENTRY_COUNT = 128
    private const val MAX_ENTRY_AGE_MS = 180_000L

    private data class CachedSegment(
        val bytes: ByteArray,
        val storedAtMs: Long
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, CachedSegment>(48, 0.75f, true)
    private var totalBytes: Long = 0L

    fun canonicalKey(url: String): String {
        val stripped = LiveHlsBufferInterceptor.canonicalSegmentKey(url.trim())
        if (stripped.isEmpty()) return ""
        val parsed = runCatching { Uri.parse(stripped) }.getOrNull() ?: return stripped
        val path = parsed.encodedPath?.trim().orEmpty()
        val liveIdx = path.indexOf("/live/", ignoreCase = true)
        if (liveIdx >= 0) {
            val livePath = path.substring(liveIdx)
            val query = parsed.encodedQuery?.takeIf { it.isNotBlank() }
            return if (query != null) "live_cdn:$livePath?$query" else "live_cdn:$livePath"
        }
        return stripped
    }

    fun get(url: String, nowMs: Long = System.currentTimeMillis()): ByteArray? {
        val key = canonicalKey(url)
        if (key.isEmpty()) return null
        synchronized(lock) {
            val hit = entries[key] ?: return null
            if (nowMs - hit.storedAtMs > MAX_ENTRY_AGE_MS) {
                entries.remove(key)
                totalBytes = (totalBytes - hit.bytes.size).coerceAtLeast(0L)
                return null
            }
            return hit.bytes
        }
    }

    fun put(url: String, bytes: ByteArray, nowMs: Long = System.currentTimeMillis()) {
        if (bytes.isEmpty() || bytes.size > MAX_ENTRY_BYTES) return
        val key = canonicalKey(url)
        if (key.isEmpty()) return
        synchronized(lock) {
            entries.remove(key)?.let { old ->
                totalBytes = (totalBytes - old.bytes.size).coerceAtLeast(0L)
            }
            entries[key] = CachedSegment(bytes = bytes, storedAtMs = nowMs)
            totalBytes += bytes.size.toLong()
            val it = entries.entries.iterator()
            while (it.hasNext() && (totalBytes > maxCacheBytes || entries.size > MAX_ENTRY_COUNT)) {
                val evicted = it.next()
                totalBytes = (totalBytes - evicted.value.bytes.size).coerceAtLeast(0L)
                it.remove()
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            totalBytes = 0L
        }
    }

    internal fun currentSizeBytes(): Long = synchronized(lock) { totalBytes }
}

/**
 * Shared mirror & protocol rescue state across all `DataSource` instances opened by an active
 * Live `HlsMediaSource` so once a CDN mirror fails or requires HTTP<->HTTPS / CacheFly SNI
 * rescue, subsequent refreshes and segments stay on the working mirror/transport immediately.
 */
internal class LiveMirrorSessionState(initialIndex: Int = 0) {
    private val indexRef = AtomicInteger(initialIndex.coerceAtLeast(0))
    private val redirectHostToMirrorIdx = ConcurrentHashMap<String, Int>()
    private val delegatedEdgeOwnerIdx = ConcurrentHashMap<String, Int>()
    private val hostPreferredScheme = ConcurrentHashMap<String, String>()
    private val hostMaskedSni = ConcurrentHashMap<String, Boolean>()

    fun getIndex(size: Int): Int {
        if (size <= 0) return 0
        return indexRef.get().coerceIn(0, size - 1)
    }

    fun setIndex(idx: Int, size: Int) {
        if (size <= 0) return
        indexRef.set(idx.coerceIn(0, size - 1))
    }

    fun advanceFrom(expectedIdx: Int, size: Int): Int {
        if (size <= 1) return 0
        val next = (expectedIdx + 1) % size
        indexRef.compareAndSet(expectedIdx, next)
        return indexRef.get().coerceIn(0, size - 1)
    }

    fun recordRedirectHost(host: String?, mirrorIdx: Int) {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isNotEmpty() && mirrorIdx >= 0) {
            redirectHostToMirrorIdx[clean] = mirrorIdx
        }
    }

    fun getRedirectMirrorIndex(host: String?): Int? {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty()) return null
        return redirectHostToMirrorIdx[clean]
    }

    fun recordEdgeHostIfAbsent(host: String?, mirrorIdx: Int): Int {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty() || mirrorIdx < 0) return mirrorIdx.coerceAtLeast(0)
        return delegatedEdgeOwnerIdx.putIfAbsent(clean, mirrorIdx) ?: mirrorIdx
    }

    fun getEdgeOwnerIndex(host: String?): Int? {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty()) return null
        return redirectHostToMirrorIdx[clean] ?: delegatedEdgeOwnerIdx[clean]
    }

    fun preferredSchemeFor(host: String?): String? {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        return if (clean.isEmpty()) null else hostPreferredScheme[clean]
    }

    fun setPreferredScheme(host: String?, scheme: String) {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isNotEmpty()) {
            hostPreferredScheme[clean] = scheme.lowercase(Locale.US)
        }
    }

    fun usesMaskedSni(host: String?): Boolean {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        return clean.isNotEmpty() && hostMaskedSni[clean] == true
    }

    fun setMaskedSni(host: String?, enabled: Boolean) {
        val clean = host?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isNotEmpty()) {
            hostMaskedSni[clean] = enabled
        }
    }
}

/**
 * Resilient [DataSource.Factory] for Live TV channels (HLS `.m3u8` + `.ts`/`.m4s` segments and
 * continuous HTTP `.ts` streams), hardened for Starlink Mini handovers and Magis multi-CDN edges:
 *
 * - Sanitizes malformed edge/segment URLs before OkHttp parses them.
 * - Handles delegated edge segment hosts (`magloud`, `nioo`, etc.) inside the failover pipeline
 *   with DNS IP rotation, connection pool eviction, CacheFly masked SNI (`cachefly.net`), and
 *   `http:// <-> https://` protocol fallback matching WebOS `proxy.js`.
 * - Rewrites CDN host/scheme and applies each mirror's own `Content-Auth`/`Content-License` headers
 *   when failing over across `liveCdns` mid-stream without restarting `ExoPlayer`.
 */
@OptIn(UnstableApi::class)
class LiveResilientDataSourceFactory(
    private val mirrors: List<LiveMirrorEndpoint>,
    private val enableSegmentCache: Boolean = false,
    private val fallbackFactory: HttpDataSource.Factory? = null,
    private val endpointFactoryProvider: (LiveMirrorEndpoint) -> HttpDataSource.Factory,
    private val maskedSniFactoryProvider: ((LiveMirrorEndpoint) -> HttpDataSource.Factory)? = null
) : DataSource.Factory {

    private val sessionState = LiveMirrorSessionState(
        initialIndex = mirrors.indexOfFirst { !VodMediaCache.isVodCdnHostDegraded(it.url) }.coerceAtLeast(0)
    )

    override fun createDataSource(): DataSource {
        return LiveResilientDataSource(
            mirrors = mirrors,
            sessionState = sessionState,
            enableSegmentCache = enableSegmentCache,
            fallbackFactory = fallbackFactory,
            endpointFactoryProvider = endpointFactoryProvider,
            maskedSniFactoryProvider = maskedSniFactoryProvider
        )
    }

    companion object {
        fun buildOrderedMirrors(
            primaryUrl: String,
            primaryHeaders: Map<String, String>,
            backupUrls: List<BackupStreamUrl>,
            isHostDegraded: (String) -> Boolean = { VodMediaCache.isVodCdnHostDegraded(it) }
        ): List<LiveMirrorEndpoint> {
            val all = buildList {
                if (primaryUrl.isNotBlank()) {
                    add(LiveMirrorEndpoint(url = primaryUrl.trim(), headers = primaryHeaders))
                }
                backupUrls.forEach { b ->
                    val clean = b.url.trim()
                    if (clean.isNotEmpty() && none { it.url == clean }) {
                        add(
                            LiveMirrorEndpoint(
                                url = clean,
                                headers = b.headers.ifEmpty { primaryHeaders }
                            )
                        )
                    }
                }
            }
            if (all.size <= 1) return all
            val healthy = all.filterNot { isHostDegraded(it.url) }
            val degraded = all.filter { isHostDegraded(it.url) }
            return healthy + degraded
        }
    }
}

@OptIn(UnstableApi::class)
internal class LiveResilientDataSource(
    private val mirrors: List<LiveMirrorEndpoint>,
    private val sessionState: LiveMirrorSessionState,
    private val enableSegmentCache: Boolean,
    private val fallbackFactory: HttpDataSource.Factory?,
    private val endpointFactoryProvider: (LiveMirrorEndpoint) -> HttpDataSource.Factory,
    private val maskedSniFactoryProvider: ((LiveMirrorEndpoint) -> HttpDataSource.Factory)? = null
) : BaseDataSource(/* isNetwork = */ true) {

    private val mirrorHostKeys: Set<String> = mirrors.mapNotNull { endpoint ->
        runCatching { Uri.parse(endpoint.url).host?.trim()?.lowercase(Locale.US) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }.toSet()

    private val mirrorRootPaths: Set<String> = mirrors.mapNotNull { endpoint ->
        runCatching { Uri.parse(endpoint.url).encodedPath?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }.toSet()

    private val primaryIsHls: Boolean = mirrors.firstOrNull()?.url?.lowercase(Locale.US)?.let { u ->
        ".m3u8" in u || "format=m3u8" in u || "type=m3u8" in u || "/m3u8" in u
    } ?: false

    private var rootSpec: DataSpec? = null
    private var openedUri: Uri? = null
    private var activeUpstream: HttpDataSource? = null
    private var upstreamOpened: Boolean = false
    private var sourceOpened: Boolean = false
    private var currentMirrorIdx: Int = 0
    private var currentPosition: Long = 0L
    private var requestEndOffset: Long = C.LENGTH_UNSET.toLong()
    private var isPlaylistRequest: Boolean = false
    private var isProgressiveLiveStream: Boolean = false

    // RAM cache hit playback state (disabled by default for Live TV to avoid GC churn on FireTV)
    private var memorySlice: ByteArray? = null
    private var memoryOffset: Int = 0
    private var memoryRemaining: Int = 0

    // Segment RAM tee buffer (only when enableSegmentCache is explicitly enabled)
    private var teeBuffer: ByteArrayOutputStream? = null
    private var teeOverflowed: Boolean = false

    private val cachedSourcesByKey = HashMap<String, HttpDataSource>()

    private fun isPlaylistUri(uri: Uri): Boolean {
        val raw = uri.toString().lowercase(Locale.US)
        return ".m3u8" in raw || "format=m3u8" in raw || "type=m3u8" in raw
    }

    private fun sanitizeUri(uri: Uri): Uri {
        val raw = uri.toString()
        val sanitized = LiveHlsBufferInterceptor.sanitizeHttpUrl(raw)
        return if (sanitized == raw || sanitized.isBlank()) uri else Uri.parse(sanitized)
    }

    private fun applySchemeToUri(uri: Uri, targetScheme: String): Uri {
        val cleanScheme = targetScheme.lowercase(Locale.US)
        val curScheme = uri.scheme?.lowercase(Locale.US)
        if (curScheme == cleanScheme) return uri
        val host = uri.host?.trim().orEmpty()
        val port = uri.port
        val builder = uri.buildUpon().scheme(cleanScheme)
        if (host.isNotEmpty()) {
            val dropPort = (cleanScheme == "https" && port == 80) ||
                (cleanScheme == "http" && port == 443) ||
                port <= 0
            val authority = if (dropPort) host else "$host:$port"
            builder.encodedAuthority(authority)
        }
        return sanitizeUri(builder.build())
    }

    private fun flipScheme(scheme: String?): String =
        if (scheme.equals("https", ignoreCase = true)) "http" else "https"

    private fun buildMirrorDataSpec(
        baseSpec: DataSpec,
        mirror: LiveMirrorEndpoint,
        mirrorIdx: Int,
        startPos: Long,
        reqLen: Long,
        resetRedirectedPlaylist: Boolean = false,
        schemeOverride: String? = null,
        forceMaskSni: Boolean = false
    ): DataSpec {
        val origUri = sanitizeUri(baseSpec.uri)
        val mirrorUri = sanitizeUri(Uri.parse(mirror.url))
        val origHost = origUri.host?.trim()?.lowercase(Locale.US).orEmpty()
        val origInMirrorHosts = origHost.isNotEmpty() && origHost in mirrorHostKeys
        val redirectOriginMirrorIdx = if (origInMirrorHosts) null else sessionState.getRedirectMirrorIndex(origHost)
        val edgeOwnerIdx = if (origInMirrorHosts) null else sessionState.getEdgeOwnerIndex(origHost)

        var rewrittenUri = when {
            redirectOriginMirrorIdx != null && isPlaylistRequest &&
                (redirectOriginMirrorIdx != mirrorIdx || resetRedirectedPlaylist) -> {
                mirrorUri
            }
            origInMirrorHosts -> {
                val origPath = origUri.encodedPath.orEmpty()
                val isRootPlaylist = isPlaylistRequest &&
                    (origUri.toString() == mirrors.firstOrNull()?.url || origPath in mirrorRootPaths)
                if (isRootPlaylist) {
                    mirrorUri
                } else {
                    val mirrorAuthority = buildString {
                        append(mirrorUri.host.orEmpty())
                        if (mirrorUri.port > 0) append(':').append(mirrorUri.port)
                    }
                    origUri.buildUpon()
                        .scheme(mirrorUri.scheme ?: origUri.scheme)
                        .encodedAuthority(mirrorAuthority.ifBlank { origUri.encodedAuthority })
                        .build()
                }
            }
            // Same mirror that owns this 302-redirected or playlist-delegated edge host: preserve edge URI
            edgeOwnerIdx != null && edgeOwnerIdx == mirrorIdx -> origUri
            // Cross-mirror failover from a broken 302/delegated edge host onto another SLB mirror
            edgeOwnerIdx != null && edgeOwnerIdx != mirrorIdx -> {
                if (isPlaylistRequest) {
                    mirrorUri
                } else {
                    val mirrorAuthority = buildString {
                        append(mirrorUri.host.orEmpty())
                        if (mirrorUri.port > 0) append(':').append(mirrorUri.port)
                    }
                    origUri.buildUpon()
                        .scheme(mirrorUri.scheme ?: origUri.scheme)
                        .encodedAuthority(mirrorAuthority.ifBlank { origUri.encodedAuthority })
                        .build()
                }
            }
            mirrors.size == 1 -> {
                val origPath = origUri.encodedPath.orEmpty()
                val isRootPlaylist = isPlaylistRequest &&
                    (origUri.toString() == mirrors.firstOrNull()?.url || origPath in mirrorRootPaths)
                if (isRootPlaylist) mirrorUri else origUri
            }
            else -> origUri
        }

        rewrittenUri = sanitizeUri(rewrittenUri)
        val targetHost = rewrittenUri.host?.trim()?.lowercase(Locale.US).orEmpty()
        val effectiveScheme = when {
            forceMaskSni -> "https"
            schemeOverride != null -> schemeOverride
            else -> sessionState.preferredSchemeFor(targetHost)
        }
        if (!effectiveScheme.isNullOrBlank()) {
            rewrittenUri = applySchemeToUri(rewrittenUri, effectiveScheme)
        }

        val builder = baseSpec.buildUpon()
            .setUri(rewrittenUri)
            .setPosition(startPos)
            .setLength(reqLen)

        val applyMirrorHeaders = (origInMirrorHosts || edgeOwnerIdx != null) && mirror.headers.isNotEmpty()
        if (applyMirrorHeaders) {
            val mergedHeaders = LinkedHashMap<String, String>(baseSpec.httpRequestHeaders.size + mirror.headers.size)
            mergedHeaders.putAll(baseSpec.httpRequestHeaders)
            mergedHeaders.putAll(mirror.headers)
            builder.setHttpRequestHeaders(mergedHeaders)
        }
        return builder.build()
    }

    private fun getOrCreateUpstream(
        mirror: LiveMirrorEndpoint,
        useFallbackHeaders: Boolean,
        maskedSni: Boolean
    ): HttpDataSource {
        if (maskedSni && maskedSniFactoryProvider != null) {
            val key = "sni:${mirror.url}"
            return cachedSourcesByKey.getOrPut(key) {
                maskedSniFactoryProvider.invoke(mirror).createDataSource()
            }
        }
        if (useFallbackHeaders && fallbackFactory != null) {
            return cachedSourcesByKey.getOrPut("fallback") {
                fallbackFactory.createDataSource()
            }
        }
        return cachedSourcesByKey.getOrPut("mirror:${mirror.url}") {
            (mirror.factory ?: endpointFactoryProvider(mirror)).createDataSource()
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        val cleanUri = sanitizeUri(dataSpec.uri)
        val cleanSpec = if (cleanUri != dataSpec.uri) {
            dataSpec.buildUpon().setUri(cleanUri).build()
        } else {
            dataSpec
        }
        rootSpec = cleanSpec
        openedUri = cleanSpec.uri
        memorySlice = null
        memoryOffset = 0
        memoryRemaining = 0
        teeBuffer = null
        teeOverflowed = false
        currentPosition = cleanSpec.position.coerceAtLeast(0L)
        requestEndOffset = if (cleanSpec.length != C.LENGTH_UNSET.toLong() && cleanSpec.length > 0L) {
            currentPosition + cleanSpec.length
        } else {
            C.LENGTH_UNSET.toLong()
        }
        isPlaylistRequest = isPlaylistUri(cleanSpec.uri)
        isProgressiveLiveStream = !isPlaylistRequest &&
            cleanSpec.position == 0L &&
            cleanSpec.length == C.LENGTH_UNSET.toLong() &&
            (!primaryIsHls || !cleanSpec.uri.toString().lowercase(Locale.US).let { u ->
                ".ts" in u || ".m4s" in u || ".aac" in u || ".mp4" in u
            })

        val isHttpGet = cleanSpec.httpMethod == DataSpec.HTTP_METHOD_GET &&
            cleanSpec.uri.scheme?.lowercase(Locale.US).let { it == "http" || it == "https" }

        if (enableSegmentCache && isHttpGet && !isPlaylistRequest && !isProgressiveLiveStream) {
            val cached = LiveSegmentMemoryCache.get(cleanSpec.uri.toString())
            if (cached != null) {
                val startIdx = currentPosition.toInt().coerceIn(0, cached.size)
                val avail = (cached.size - startIdx).coerceAtLeast(0)
                val servedLen = if (cleanSpec.length != C.LENGTH_UNSET.toLong() && cleanSpec.length > 0L) {
                    minOf(cleanSpec.length, avail.toLong()).toInt()
                } else {
                    avail
                }
                if (startIdx < cached.size && servedLen > 0) {
                    transferInitializing(cleanSpec)
                    memorySlice = cached
                    memoryOffset = startIdx
                    memoryRemaining = servedLen
                    sourceOpened = true
                    transferStarted(cleanSpec)
                    return servedLen.toLong()
                }
            }
        }

        if (mirrors.isEmpty() || !isHttpGet) {
            val directFactory = fallbackFactory
                ?: mirrors.getOrNull(sessionState.getIndex(mirrors.size))?.let { activeMirror ->
                    activeMirror.factory ?: endpointFactoryProvider(activeMirror)
                }
                ?: endpointFactoryProvider(LiveMirrorEndpoint(cleanSpec.uri.toString()))
            val direct = directFactory.createDataSource()
            activeUpstream = direct
            transferInitializing(cleanSpec)
            val len = direct.open(cleanSpec)
            upstreamOpened = true
            openedUri = direct.uri ?: cleanSpec.uri
            sourceOpened = true
            transferStarted(cleanSpec)
            return len
        }

        transferInitializing(cleanSpec)
        val openedLen = openWithMirrorFailover(
            baseSpec = cleanSpec,
            startPos = currentPosition,
            reqLen = cleanSpec.length,
            isRetry = false
        )
        sourceOpened = true
        transferStarted(cleanSpec)

        if (enableSegmentCache &&
            !isPlaylistRequest &&
            !isProgressiveLiveStream &&
            currentPosition == 0L &&
            cleanSpec.length == C.LENGTH_UNSET.toLong() &&
            (openedLen == C.LENGTH_UNSET.toLong() || openedLen in 1L..MAX_CACHEABLE_BYTES)
        ) {
            val initCap = if (openedLen > 0L) openedLen.toInt().coerceAtMost(2 * 1024 * 1024) else 64 * 1024
            teeBuffer = ByteArrayOutputStream(initCap)
        }
        return openedLen
    }

    private fun openWithMirrorFailover(
        baseSpec: DataSpec,
        startPos: Long,
        reqLen: Long,
        isRetry: Boolean
    ): Long {
        val mirrorCount = mirrors.size.coerceAtLeast(1)
        val baseHost = baseSpec.uri.host?.trim()?.lowercase(Locale.US).orEmpty()
        val baseInMirrorHosts = baseHost.isNotEmpty() && baseHost in mirrorHostKeys

        currentMirrorIdx = sessionState.getIndex(mirrorCount)
        if (VodMediaCache.isVodCdnHostDegraded(mirrors[currentMirrorIdx].url)) {
            val healthyIdx = mirrors.indexOfFirst { !VodMediaCache.isVodCdnHostDegraded(it.url) }
            if (healthyIdx >= 0) {
                currentMirrorIdx = healthyIdx
                sessionState.setIndex(healthyIdx, mirrorCount)
            }
        }

        val initialOwnerIdx = if (baseInMirrorHosts) {
            currentMirrorIdx
        } else {
            sessionState.getEdgeOwnerIndex(baseHost)
                ?: sessionState.recordEdgeHostIfAbsent(baseHost, currentMirrorIdx)
        }
        if (!baseInMirrorHosts && baseHost.isNotEmpty() && initialOwnerIdx in 0 until mirrorCount && !isRetry) {
            currentMirrorIdx = initialOwnerIdx
        }

        val maxAttempts = (mirrorCount * 3) + 4
        val failedMirrors = BooleanArray(mirrorCount)
        var lastErr: IOException? = null
        var retriedDnsRotate = false
        var retriedSchemeFlip = false
        var retriedMaskSni = false
        var schemeOverride: String? = sessionState.preferredSchemeFor(baseHost)
        var useMaskedSni = sessionState.usesMaskedSni(baseHost) && maskedSniFactoryProvider != null
        var attemptedCrossMirrorEdgeRewrite = false
        var attempt = 0

        while (attempt < maxAttempts) {
            checkInterrupted()
            val mirror = mirrors[currentMirrorIdx]
            val isUnregisteredExternalSegment = !baseInMirrorHosts &&
                sessionState.getRedirectMirrorIndex(baseHost) == null &&
                currentMirrorIdx == initialOwnerIdx &&
                !isPlaylistRequest &&
                schemeOverride == null &&
                !useMaskedSni &&
                attempt == 0

            val mirrorSpec = buildMirrorDataSpec(
                baseSpec = baseSpec,
                mirror = mirror,
                mirrorIdx = currentMirrorIdx,
                startPos = startPos,
                reqLen = reqLen,
                resetRedirectedPlaylist = isRetry || retriedDnsRotate || retriedSchemeFlip || retriedMaskSni || attempt > 0,
                schemeOverride = schemeOverride,
                forceMaskSni = useMaskedSni
            )
            // Ensure OkHttp URL validation passes before opening
            if (mirrorSpec.uri.toString().toHttpUrlOrNull() == null) {
                val fixed = sanitizeUri(mirrorSpec.uri)
                if (fixed.toString().toHttpUrlOrNull() == null) {
                    LiveDebugTelemetry.recordLoadError(
                        kind = if (isPlaylistRequest) "M3U" else "SEG",
                        host = baseHost,
                        detail = "InvalidUri: ${mirrorSpec.uri}",
                        willRetry = mirrorCount > 1
                    )
                    if (mirrorCount > 1) {
                        failedMirrors[currentMirrorIdx] = true
                        if (failedMirrors.all { it }) {
                            throw IOException("Malformed stream URL: ${mirrorSpec.uri}")
                        }
                        val prevIdx = currentMirrorIdx
                        currentMirrorIdx = sessionState.advanceFrom(currentMirrorIdx, mirrorCount)
                        LiveDebugTelemetry.recordMirrorSwitch(prevIdx, currentMirrorIdx, mirrorCount, "MalformedURL")
                        schemeOverride = null
                        useMaskedSni = false
                        retriedDnsRotate = false
                        retriedSchemeFlip = false
                        retriedMaskSni = false
                        attempt++
                        continue
                    }
                    throw IOException("Malformed stream URL: ${mirrorSpec.uri}")
                }
            }

            val targetHost = mirrorSpec.uri.host?.trim()?.lowercase(Locale.US).orEmpty()
            val canUseMaskedClient = useMaskedSni &&
                maskedSniFactoryProvider != null &&
                mirrorSpec.uri.scheme.equals("https", ignoreCase = true)
            val upstream = getOrCreateUpstream(
                mirror = mirror,
                useFallbackHeaders = isUnregisteredExternalSegment,
                maskedSni = canUseMaskedClient
            )
            activeUpstream = upstream

            try {
                var len = upstream.open(mirrorSpec)
                upstreamOpened = true
                val resolvedUri = upstream.uri ?: mirrorSpec.uri
                openedUri = resolvedUri
                val resolvedHost = resolvedUri.host?.trim()?.lowercase(Locale.US).orEmpty()
                val wasRedirected = resolvedHost.isNotEmpty() && resolvedHost !in mirrorHostKeys
                if (wasRedirected && baseInMirrorHosts) {
                    sessionState.recordRedirectHost(resolvedHost, currentMirrorIdx)
                }
                if (schemeOverride != null && targetHost.isNotEmpty()) {
                    sessionState.setPreferredScheme(targetHost, schemeOverride)
                }
                if (canUseMaskedClient && targetHost.isNotEmpty()) {
                    sessionState.setMaskedSni(targetHost, true)
                    sessionState.setPreferredScheme(targetHost, "https")
                }
                LiveDebugTelemetry.recordHostAndMirror(
                    host = resolvedHost.ifEmpty { mirrorSpec.uri.host.orEmpty() },
                    mirrorIdx = currentMirrorIdx,
                    mirrorCount = mirrorCount,
                    redirected = wasRedirected
                )
                if (startPos > 0L) {
                    val code = upstream.responseCode
                    val contentRange = upstream.responseHeaders.entries
                        .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                        ?.value?.firstOrNull()
                    if (code == 200 && contentRange.isNullOrBlank()) {
                        val skipped = skipExactBytes(upstream, startPos)
                        if (skipped < startPos) {
                            throw IOException("Live upstream ignored Range ($skipped/$startPos)")
                        }
                        if (len != C.LENGTH_UNSET.toLong()) {
                            len = (len - startPos).coerceAtLeast(0L)
                        }
                    }
                }
                sessionState.setIndex(currentMirrorIdx, mirrorCount)
                return len
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                closeUpstreamQuietly()
                if (e.responseCode == 416) throw e
                lastErr = e
                val failHost = mirrorSpec.uri.host.orEmpty()
                val failKind = if (isPlaylistRequest) "M3U" else "SEG"
                LiveDebugTelemetry.recordLoadError(failKind, failHost, "HTTP ${e.responseCode}", willRetry = true)

                // If a cross-mirror rewritten delegated edge segment returns 404, the new mirror
                // uses different segment filenames: keep the new healthy mirror selected, mark the
                // original broken mirror degraded, and exit immediately so ExoPlayer reloads playlist.
                if (attemptedCrossMirrorEdgeRewrite && e.responseCode == 404) {
                    mirrors.getOrNull(initialOwnerIdx)?.let { brokenMirror ->
                        VodMediaCache.markVodCdnHostDegraded(brokenMirror.url, cooldownMs = 25_000L)
                    }
                    sessionState.setIndex(currentMirrorIdx, mirrorCount)
                    throw e
                }

                // Step 1 (WebOS proxy.js rescue): CacheFly masked SNI on 403/451
                if ((e.responseCode == 403 || e.responseCode == 451) &&
                    !retriedMaskSni &&
                    maskedSniFactoryProvider != null &&
                    DnsXResolver.isCacheFlyHost(failHost)
                ) {
                    retriedMaskSni = true
                    useMaskedSni = true
                    DnsXResolver.evictLiveConnections()
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, "SNI cachefly.net")
                } else if ((e.responseCode == 403 || e.responseCode == 451) &&
                    !retriedSchemeFlip &&
                    mirrorSpec.uri.scheme?.lowercase(Locale.US).let { it == "http" || it == "https" }
                ) {
                    // Step 2 (WebOS proxy.js rescue): http <-> https protocol toggle
                    retriedSchemeFlip = true
                    useMaskedSni = false
                    schemeOverride = flipScheme(mirrorSpec.uri.scheme)
                    DnsXResolver.evictLiveConnections()
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, "proto->$schemeOverride")
                } else if (e.responseCode >= 500 && !retriedDnsRotate && !isProgressiveLiveStream) {
                    // Step 3: On 500/502/503/504, evict pooled sockets & rotate DNS IP before abandoning host
                    retriedDnsRotate = true
                    DnsXResolver.evictLiveConnections()
                    DnsXResolver.rotateHostIp(failHost)
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, "HTTP ${e.responseCode} IP-rot")
                } else if (mirrorCount > 1) {
                    failedMirrors[currentMirrorIdx] = true
                    if (e.responseCode >= 500 || e.responseCode == 403 || e.responseCode == 410) {
                        VodMediaCache.markVodCdnHostDegraded(mirror.url, cooldownMs = 25_000L)
                    }
                    if (failedMirrors.all { it }) throw e
                    val prevIdx = currentMirrorIdx
                    currentMirrorIdx = sessionState.advanceFrom(currentMirrorIdx, mirrorCount)
                    LiveDebugTelemetry.recordMirrorSwitch(prevIdx, currentMirrorIdx, mirrorCount, "HTTP ${e.responseCode}")
                    attemptedCrossMirrorEdgeRewrite = !baseInMirrorHosts && currentMirrorIdx != initialOwnerIdx
                    retriedDnsRotate = false
                    retriedSchemeFlip = false
                    retriedMaskSni = false
                    schemeOverride = null
                    useMaskedSni = false
                } else if (e.responseCode == 404 && !isPlaylistRequest && !isProgressiveLiveStream && !retriedDnsRotate) {
                    retriedDnsRotate = true
                    DnsXResolver.evictLiveConnections()
                    DnsXResolver.rotateHostIp(failHost)
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, "HTTP 404")
                } else {
                    throw e
                }
            } catch (io: IOException) {
                closeUpstreamQuietly()
                if (Thread.currentThread().isInterrupted) throw io
                lastErr = io
                val failHost = mirrorSpec.uri.host.orEmpty()
                val ioReason = "${io.javaClass.simpleName}: ${io.message.orEmpty()}"

                if (!retriedDnsRotate && !isProgressiveLiveStream) {
                    retriedDnsRotate = true
                    DnsXResolver.evictLiveConnections()
                    DnsXResolver.rotateHostIp(failHost)
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, ioReason)
                } else if (!retriedMaskSni &&
                    maskedSniFactoryProvider != null &&
                    DnsXResolver.isCacheFlyHost(failHost)
                ) {
                    retriedMaskSni = true
                    useMaskedSni = true
                    DnsXResolver.evictLiveConnections()
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, "SNI cachefly.net")
                } else if (!retriedSchemeFlip &&
                    mirrorSpec.uri.scheme?.lowercase(Locale.US).let { it == "http" || it == "https" }
                ) {
                    retriedSchemeFlip = true
                    useMaskedSni = false
                    schemeOverride = flipScheme(mirrorSpec.uri.scheme)
                    DnsXResolver.evictLiveConnections()
                    LiveDebugTelemetry.recordMirrorRetry(currentMirrorIdx, mirrorCount, failHost, "proto->$schemeOverride")
                } else if (mirrorCount > 1) {
                    failedMirrors[currentMirrorIdx] = true
                    if (failedMirrors.all { it }) throw io
                    val prevIdx = currentMirrorIdx
                    currentMirrorIdx = sessionState.advanceFrom(currentMirrorIdx, mirrorCount)
                    LiveDebugTelemetry.recordMirrorSwitch(prevIdx, currentMirrorIdx, mirrorCount, ioReason)
                    attemptedCrossMirrorEdgeRewrite = !baseInMirrorHosts && currentMirrorIdx != initialOwnerIdx
                    retriedDnsRotate = false
                    retriedSchemeFlip = false
                    retriedMaskSni = false
                    schemeOverride = null
                    useMaskedSni = false
                } else {
                    LiveDebugTelemetry.recordLoadError(if (isPlaylistRequest) "M3U" else "SEG", failHost, ioReason, willRetry = false)
                    throw io
                }
            }

            attempt++
            if (attempt < maxAttempts) {
                val sleepMs = if (retriedDnsRotate || retriedSchemeFlip || retriedMaskSni) 65L else 35L
                try {
                    Thread.sleep(sleepMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Live read cancelled")
                }
            }
        }
        throw lastErr ?: IOException("Failed to open Live stream: ${baseSpec.uri}")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0

        val mem = memorySlice
        if (mem != null) {
            if (memoryRemaining <= 0) return C.RESULT_END_OF_INPUT
            val toCopy = minOf(length, memoryRemaining)
            System.arraycopy(mem, memoryOffset, buffer, offset, toCopy)
            memoryOffset += toCopy
            memoryRemaining -= toCopy
            currentPosition += toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        var midReadAttempts = maxOf(2, mirrors.size)
        while (true) {
            checkInterrupted()
            val upstream = activeUpstream ?: return C.RESULT_END_OF_INPUT
            try {
                val n = upstream.read(buffer, offset, length)
                if (n == C.RESULT_END_OF_INPUT) {
                    val tee = teeBuffer
                    if (tee != null && !teeOverflowed && tee.size() > 0) {
                        val rootUriStr = rootSpec?.uri?.toString().orEmpty()
                        if (rootUriStr.isNotEmpty()) {
                            LiveSegmentMemoryCache.put(rootUriStr, tee.toByteArray())
                        }
                    }
                    teeBuffer = null
                    return C.RESULT_END_OF_INPUT
                }
                if (n > 0) {
                    currentPosition += n
                    bytesTransferred(n)

                    val tee = teeBuffer
                    if (tee != null && !teeOverflowed) {
                        if (tee.size() + n <= MAX_TEE_SEGMENT_BYTES) {
                            tee.write(buffer, offset, n)
                        } else {
                            teeOverflowed = true
                            teeBuffer = null
                        }
                    }
                }
                return n
            } catch (io: IOException) {
                teeBuffer = null
                if (Thread.currentThread().isInterrupted || midReadAttempts <= 0 || mirrors.isEmpty()) {
                    throw io
                }
                val base = rootSpec ?: throw io
                // For HLS segments where bytes were already delivered, never splice a Range read
                // from a different CDN mirror (can cause misaligned MPEG-TS bytes). Let ExoPlayer
                // cleanly retry the segment from byte 0 on the next mirror instead.
                if (!isProgressiveLiveStream && !isPlaylistRequest && currentPosition > 0L) {
                    closeUpstreamQuietly()
                    if (mirrors.size > 1) {
                        sessionState.advanceFrom(currentMirrorIdx, mirrors.size)
                    }
                    throw io
                }
                midReadAttempts -= 1
                closeUpstreamQuietly()
                val resumePos = if (isProgressiveLiveStream || isPlaylistRequest) 0L else currentPosition
                val remaining = if (!isProgressiveLiveStream && requestEndOffset != C.LENGTH_UNSET.toLong()) {
                    (requestEndOffset - resumePos).coerceAtLeast(1L)
                } else {
                    C.LENGTH_UNSET.toLong()
                }
                if (mirrors.size > 1) {
                    currentMirrorIdx = sessionState.advanceFrom(currentMirrorIdx, mirrors.size)
                }
                openWithMirrorFailover(
                    baseSpec = base,
                    startPos = resumePos,
                    reqLen = remaining,
                    isRetry = true
                )
            }
        }
    }

    override fun getUri(): Uri? = openedUri ?: rootSpec?.uri ?: activeUpstream?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeUpstream?.responseHeaders ?: emptyMap()

    override fun close() {
        closeUpstreamQuietly()
        cachedSourcesByKey.values.forEach { ds ->
            if (ds !== activeUpstream) {
                runCatching { ds.close() }
            }
        }
        cachedSourcesByKey.clear()
        activeUpstream = null
        rootSpec = null
        openedUri = null
        memorySlice = null
        memoryRemaining = 0
        teeBuffer = null
        if (sourceOpened) {
            sourceOpened = false
            transferEnded()
        }
    }

    private fun closeUpstreamQuietly() {
        if (upstreamOpened) {
            upstreamOpened = false
            runCatching { activeUpstream?.close() }
        }
    }

    private fun skipExactBytes(upstream: HttpDataSource, bytesToSkip: Long): Long {
        if (bytesToSkip <= 0L) return 0L
        val discard = ByteArray(16 * 1024)
        var skipped = 0L
        while (skipped < bytesToSkip) {
            checkInterrupted()
            val toRead = minOf(discard.size.toLong(), bytesToSkip - skipped).toInt()
            val r = upstream.read(discard, 0, toRead)
            if (r == C.RESULT_END_OF_INPUT || r <= 0) break
            skipped += r
        }
        return skipped
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedIOException("Live read cancelled")
        }
    }

    companion object {
        private const val MAX_CACHEABLE_BYTES = 10L * 1024L * 1024L
        private const val MAX_TEE_SEGMENT_BYTES = 10 * 1024 * 1024
    }
}
