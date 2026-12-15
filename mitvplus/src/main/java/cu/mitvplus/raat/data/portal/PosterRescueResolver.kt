package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-layer artwork recovery and horizontal preview resolution for Mi TV + catalog items:
 * 1. Tracks the currently active Magis image CDN host whenever live portal calls succeed,
 *    rewriting expired snapshot `/public/images/<uuid>` hosts (e.g. `dio3ka.lpsyujwj.xyz` -> active CDN).
 * 2. Skips known dead image CDN domains immediately instead of wasting seconds on DNS timeouts.
 * 3. Resolves portrait posters via IMDb Suggestion CDN & MovieZone (`lamovie.org`).
 * 4. Resolves distinct horizontal poster artwork (with clearlogo title treatment when available)
 *    for the detail preview card via catalog `landscapeUrl`, Cinemeta/MetaHub, TVMaze,
 *    MovieZone backdrops, AniList banners, and IMDb stills, keeping the fullscreen detail
 *    backdrop visually distinct from the preview card.
 */
object PosterRescueResolver {

    data class HorizontalPreviewArtwork(
        val imageUrl: String,
        val logoUrl: String = "",
        val source: String = ""
    )

    internal data class ImdbSuggestionMatch(
        val imdbId: String,
        val imageUrl: String,
        val width: Int,
        val height: Int,
        val qid: String = ""
    ) {
        val isLandscape: Boolean
            get() = width > 0 && height > 0 && width.toDouble() / height.toDouble() >= 1.25
    }

    private const val NEGATIVE_CACHE_TTL_MS = 10 * 60_000L
    private const val RESCUE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val RESCUE_CACHE_FILE = "poster_rescue_cache.json"
    private const val HORIZONTAL_CACHE_FILE = "horizontal_preview_cache.json"
    private val MAX_CONCURRENT_LOOKUPS = if (BuildConfig.IS_MOBILE) 4 else 2

    private val deadHosts: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply {
        add("dio3ka.lpsyujwj.xyz")
    }

    @Volatile
    private var activeMagisImageOrigin: String? = null

    @Volatile
    private var diskCacheDir: File? = null

    private val resolvedCache = ConcurrentHashMap<String, String>()
    private val resolvedTimestamps = ConcurrentHashMap<String, Long>()
    private val negativeCache = ConcurrentHashMap<String, Long>()

    private val horizontalPreviewCache = ConcurrentHashMap<String, HorizontalPreviewArtwork>()
    private val horizontalPreviewTimestamps = ConcurrentHashMap<String, Long>()
    private val horizontalNegativeCache = ConcurrentHashMap<String, Long>()

    private val secondaryBackdropCache = ConcurrentHashMap<String, String>()
    private val secondaryBackdropNegativeCache = ConcurrentHashMap<String, Long>()
    private val imdbMetaCache = ConcurrentHashMap<String, ImdbSpanishMeta>()
    private val inFlightImdbMetaRequests = ConcurrentHashMap<String, Deferred<ImdbSpanishMeta?>>()

    private val imdbPrefetchJob = SupervisorJob()
    private val imdbPrefetchScope = CoroutineScope(imdbPrefetchJob + Dispatchers.IO)
    private val imdbPrefetchSemaphore = Semaphore(2)

    private val lookupSemaphore = Semaphore(MAX_CONCURRENT_LOOKUPS)
    private val diskWriteLock = Any()

    fun extractHost(url: String): String {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return ""
        return runCatching { URI(trimmed).host?.lowercase().orEmpty() }.getOrDefault("")
    }

    fun isKnownDeadUrl(url: String): Boolean {
        val host = extractHost(url)
        return host.isNotEmpty() && host in deadHosts
    }

    fun markUrlFailed(url: String, error: Throwable? = null) {
        val host = extractHost(url)
        if (host.isEmpty()) return
        val hasUnknownHost = generateSequence(error) { it.cause }
            .any { it is UnknownHostException }
        if (hasUnknownHost || url.contains("/public/images/", ignoreCase = true)) {
            deadHosts.add(host)
        }
    }

    fun recordActiveMagisImageOriginFromUrl(url: String) {
        val trimmed = url.trim()
        if (!trimmed.contains("/public/images/", ignoreCase = true)) return
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty() || host in deadHosts) return
        val scheme = uri.scheme?.lowercase().takeIf { it == "https" || it == "http" } ?: "https"
        activeMagisImageOrigin = "$scheme://$host"
    }

    fun setActiveMagisImageOriginForTest(origin: String?) {
        activeMagisImageOrigin = origin?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    }

    fun initDiskCache(filesDir: File, nowMs: Long = System.currentTimeMillis()) {
        diskCacheDir = filesDir
        runCatching {
            val file = File(filesDir, RESCUE_CACHE_FILE)
            if (!file.exists()) return@runCatching
            val root = JSONObject(file.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val url = obj.optString("url", "").trim()
                val ts = obj.optLong("ts", 0L)
                if (url.isNotEmpty() && ts > 0L && nowMs >= ts && (nowMs - ts) < RESCUE_CACHE_TTL_MS && !isKnownDeadUrl(url)) {
                    resolvedCache[key] = url
                    resolvedTimestamps[key] = ts
                }
            }
        }
        runCatching {
            val hFile = File(filesDir, HORIZONTAL_CACHE_FILE)
            if (!hFile.exists()) return@runCatching
            val root = JSONObject(hFile.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val imageUrl = obj.optString("imageUrl", "").trim()
                val logoUrl = obj.optString("logoUrl", "").trim()
                val source = obj.optString("source", "").trim()
                val ts = obj.optLong("ts", 0L)
                if (imageUrl.isNotEmpty() &&
                    ts > 0L &&
                    nowMs >= ts &&
                    (nowMs - ts) < RESCUE_CACHE_TTL_MS &&
                    !isKnownDeadUrl(imageUrl)
                ) {
                    horizontalPreviewCache[key] = HorizontalPreviewArtwork(
                        imageUrl = imageUrl,
                        logoUrl = logoUrl.takeUnless { isKnownDeadUrl(it) }.orEmpty(),
                        source = source
                    )
                    horizontalPreviewTimestamps[key] = ts
                }
            }
        }
    }

    private fun persistDiskCache() {
        val dir = diskCacheDir ?: return
        runCatching {
            synchronized(diskWriteLock) {
                val now = System.currentTimeMillis()
                val maxEntries = if (BuildConfig.IS_MOBILE) 1500 else 500
                val freshEntries = resolvedCache.entries
                    .mapNotNull { (k, url) ->
                        val ts = resolvedTimestamps[k] ?: now
                        if (now >= ts && (now - ts) < RESCUE_CACHE_TTL_MS && url.isNotBlank()) {
                            Triple(k, url, ts)
                        } else {
                            null
                        }
                    }
                    .sortedByDescending { it.third }
                    .take(maxEntries)
                val root = JSONObject()
                for ((k, url, ts) in freshEntries) {
                    root.put(k, JSONObject().apply {
                        put("url", url)
                        put("ts", ts)
                    })
                }
                File(dir, RESCUE_CACHE_FILE).writeText(root.toString())
            }
        }
    }

    private fun persistHorizontalDiskCache() {
        val dir = diskCacheDir ?: return
        runCatching {
            synchronized(diskWriteLock) {
                val now = System.currentTimeMillis()
                val maxEntries = if (BuildConfig.IS_MOBILE) 1000 else 400
                val freshEntries = horizontalPreviewCache.entries
                    .mapNotNull { (k, art) ->
                        val ts = horizontalPreviewTimestamps[k] ?: now
                        if (now >= ts && (now - ts) < RESCUE_CACHE_TTL_MS && art.imageUrl.isNotBlank()) {
                            Triple(k, art, ts)
                        } else {
                            null
                        }
                    }
                    .sortedByDescending { it.third }
                    .take(maxEntries)
                val root = JSONObject()
                for ((k, art, ts) in freshEntries) {
                    root.put(k, JSONObject().apply {
                        put("imageUrl", art.imageUrl)
                        put("logoUrl", art.logoUrl)
                        put("source", art.source)
                        put("ts", ts)
                    })
                }
                File(dir, HORIZONTAL_CACHE_FILE).writeText(root.toString())
            }
        }
    }

    fun resetCachesForTest() {
        resolvedCache.clear()
        resolvedTimestamps.clear()
        negativeCache.clear()
        horizontalPreviewCache.clear()
        horizontalPreviewTimestamps.clear()
        horizontalNegativeCache.clear()
        secondaryBackdropCache.clear()
        secondaryBackdropNegativeCache.clear()
        imdbMetaCache.clear()
        inFlightImdbMetaRequests.values.forEach { it.cancel() }
        inFlightImdbMetaRequests.clear()
        diskCacheDir = null
        deadHosts.clear()
        deadHosts.add("dio3ka.lpsyujwj.xyz")
        activeMagisImageOrigin = null
    }

    fun rewriteToActiveMagisOrigin(url: String): String? {
        val origin = activeMagisImageOrigin ?: return null
        val trimmed = url.trim()
        val idx = trimmed.indexOf("/public/images/", ignoreCase = true)
        if (idx < 0) return null
        val currentHost = extractHost(trimmed)
        val originHost = extractHost(origin)
        if (currentHost.isNotEmpty() && currentHost == originHost) return null
        val path = trimmed.substring(idx)
        return "$origin$path"
    }

    fun resolveUsableCatalogUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        if (!isKnownDeadUrl(trimmed)) return trimmed
        val rewritten = rewriteToActiveMagisOrigin(trimmed)
        return rewritten?.takeIf { !isKnownDeadUrl(it) }
    }

    fun cacheKey(item: MediaItem): String {
        val cleanTitle = cleanSearchTitle(item.alias.ifBlank { item.title })
        return "${item.id}|${normalizeForMatch(cleanTitle)}|${if (item.isSeriesLike) "s" else "m"}"
    }

    fun horizontalPreviewCacheKey(item: MediaItem): String = "${cacheKey(item)}|hprev"

    fun peekCachedUrl(item: MediaItem): String? = resolvedCache[cacheKey(item)]

    fun peekCachedHorizontalPreview(item: MediaItem): HorizontalPreviewArtwork? {
        val cached = horizontalPreviewCache[horizontalPreviewCacheKey(item)] ?: return null
        return cached.takeUnless {
            it.imageUrl.isBlank() ||
                isKnownDeadUrl(it.imageUrl) ||
                it.imageUrl.equals(item.backdropUrl.trim(), ignoreCase = true)
        }
    }

    suspend fun resolvePosterUrl(
        item: MediaItem,
        failedUrl: String? = null,
        preferWide: Boolean = false,
        client: OkHttpClient = DnsXResolver.portalOkHttpClient()
    ): String? = withContext(Dispatchers.IO) {
        val key = cacheKey(item)
        resolvedCache[key]?.let { return@withContext it }

        val now = System.currentTimeMillis()
        negativeCache[key]?.let { failedAt ->
            if (now - failedAt < NEGATIVE_CACHE_TTL_MS) return@withContext null
        }

        val resolved = withTimeoutOrNull(7_500L) {
            lookupSemaphore.withPermit {
                resolvedCache[key]?.let { return@withPermit it }

                // 1. Try rewriting expired `/public/images/<uuid>` path to live Magis CDN host
                val sourceCandidates = listOfNotNull(
                    failedUrl?.takeIf { it.isNotBlank() },
                    item.posterUrl.takeIf { it.isNotBlank() },
                    item.backdropUrl.takeIf { it.isNotBlank() }
                ).distinct()

                for (src in sourceCandidates) {
                    val rewritten = rewriteToActiveMagisOrigin(src)
                    if (rewritten != null && rewritten !in sourceCandidates && verifyImageUrl(client, rewritten)) {
                        return@withPermit rewritten
                    }
                }

                // 2. Try IMDb public suggestion CDN (using alias first, then title)
                val queries = buildSearchQueries(item)
                val widthPx = if (preferWide) 800 else 500
                for (q in queries) {
                    val imdbHit = queryImdbPoster(client, q, item, widthPx)
                    if (imdbHit != null) {
                        return@withPermit imdbHit
                    }
                }

                // 3. Fallback: MovieZone Spanish search for Latin/regional titles
                for (q in queries) {
                    val mzHit = queryMovieZonePoster(client, q, item)
                    if (mzHit != null) {
                        return@withPermit mzHit
                    }
                }

                null
            }
        }

        if (resolved != null) {
            val savedAt = System.currentTimeMillis()
            resolvedCache[key] = resolved
            resolvedTimestamps[key] = savedAt
            negativeCache.remove(key)
            persistDiskCache()
        } else {
            negativeCache[key] = System.currentTimeMillis()
        }
        resolved
    }

    /**
     * Resolves a horizontal, poster-style preview image (preferring assets with a title/clearlogo)
     * distinct from the fullscreen detail backdrop:
     * 1. Catalog's dedicated `landscapeUrl` (rewritten to live Magis CDN if needed) when alive & distinct from `backdropUrl`.
     * 2. Cinemeta / MetaHub (`background` + transparent `logo` clearlogo) via IMDb ID.
     * 3. TVMaze (`background` + optional `typography` clearlogo) for series/novelas/kids/anime.
     * 4. MovieZone (`lamovie.org` horizontal `backdrop`).
     * 5. AniList (`bannerImage`) for anime.
     * 6. IMDb landscape suggestion thumbnail if available.
     */
    suspend fun resolveHorizontalPreviewArtwork(
        item: MediaItem,
        excludeUrls: Set<String> = emptySet(),
        client: OkHttpClient = DnsXResolver.portalOkHttpClient()
    ): HorizontalPreviewArtwork? = withContext(Dispatchers.IO) {
        val key = horizontalPreviewCacheKey(item)
        val excludedNorm = buildSet {
            excludeUrls.mapNotNullTo(this) { it.trim().takeIf { u -> u.isNotEmpty() } }
            item.backdropUrl.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            resolveUsableCatalogUrl(item.backdropUrl)?.let { add(it) }
        }

        horizontalPreviewCache[key]?.let { cached ->
            if (!isExcludedUrl(cached.imageUrl, excludedNorm) && !isKnownDeadUrl(cached.imageUrl)) {
                return@withContext cached
            }
        }

        val now = System.currentTimeMillis()
        horizontalNegativeCache[key]?.let { failedAt ->
            if (now - failedAt < NEGATIVE_CACHE_TTL_MS) return@withContext null
        }

        val resolved = withTimeoutOrNull(9_000L) {
            lookupSemaphore.withPermit {
                horizontalPreviewCache[key]?.let { cached ->
                    if (!isExcludedUrl(cached.imageUrl, excludedNorm) && !isKnownDeadUrl(cached.imageUrl)) {
                        return@withPermit cached
                    }
                }

                // 1. Dedicated catalog horizontal poster (`landscapeUrl`), distinct from scene `backdropUrl`
                val usableLandscape = resolveUsableCatalogUrl(item.landscapeUrl)
                if (usableLandscape != null &&
                    !isExcludedUrl(usableLandscape, excludedNorm) &&
                    !usableLandscape.equals(item.posterUrl.trim(), ignoreCase = true) &&
                    verifyImageUrl(client, usableLandscape)
                ) {
                    return@withPermit HorizontalPreviewArtwork(
                        imageUrl = usableLandscape,
                        source = "catalog_landscape"
                    )
                }

                val queries = buildSearchQueries(item)
                var imdbMatch: ImdbSuggestionMatch? = null

                // 2. IMDb public suggester -> parallel MetaHub medium background + small clearlogo (lightweight, non-FHD)
                for (q in queries) {
                    val match = queryImdbMatch(client, q, item, preferredWidthPx = 640)
                    if (match != null) {
                        imdbMatch = match
                        val metaHub = queryMetaHubArtworkFromImdbId(client, match.imdbId, excludedNorm)
                        if (metaHub != null) {
                            return@withPermit metaHub
                        }
                        break
                    }
                }

                // 3. MovieZone (`lamovie.org` horizontal backdrop)
                for (q in queries) {
                    val mzBackdrop = queryMovieZoneBackdrop(client, q, item, excludedNorm)
                    if (mzBackdrop != null) {
                        return@withPermit HorizontalPreviewArtwork(
                            imageUrl = mzBackdrop,
                            source = "moviezone_backdrop"
                        )
                    }
                }

                // 4. TVMaze (background + optional typography clearlogo for series/novelas/anime)
                if (item.isSeriesLike || item.kind == MediaKind.ANIME || item.kind == MediaKind.KIDS) {
                    for (q in queries) {
                        val tvMazeHit = queryTvMazeArtwork(client, q, item, excludedNorm)
                        if (tvMazeHit != null) {
                            return@withPermit tvMazeHit
                        }
                    }
                }

                // 5. AniList (`bannerImage`) for anime
                if (item.kind == MediaKind.ANIME || HomeTab.ANIME in item.sections) {
                    for (q in queries) {
                        val aniHit = queryAniListBanner(client, q, item, excludedNorm)
                        if (aniHit != null) {
                            return@withPermit aniHit
                        }
                    }
                }

                // 6. IMDb landscape still (`UX640`) if suggestion returned a wide image
                val wideImdb = imdbMatch?.takeIf {
                    it.isLandscape && !isExcludedUrl(it.imageUrl, excludedNorm)
                }
                if (wideImdb != null) {
                    return@withPermit HorizontalPreviewArtwork(
                        imageUrl = wideImdb.imageUrl,
                        source = "imdb_landscape"
                    )
                }

                null
            }
        }

        if (resolved != null) {
            val savedAt = System.currentTimeMillis()
            horizontalPreviewCache[key] = resolved
            horizontalPreviewTimestamps[key] = savedAt
            horizontalNegativeCache.remove(key)
            persistHorizontalDiskCache()
        } else {
            horizontalNegativeCache[key] = System.currentTimeMillis()
        }
        resolved
    }

    /**
     * Resolves a secondary backdrop for the fullscreen detail background when the catalog's
     * own `backdropUrl` is dead, blank, or duplicates the preview box image.
     */
    suspend fun resolveSecondaryBackdropUrl(
        item: MediaItem,
        excludeUrls: Set<String> = emptySet(),
        client: OkHttpClient = DnsXResolver.portalOkHttpClient()
    ): String? = withContext(Dispatchers.IO) {
        val excludedNorm = excludeUrls.mapNotNull { it.trim().takeIf { u -> u.isNotEmpty() } }.toSet()
        val key = "${cacheKey(item)}|sec|${excludedNorm.sorted().joinToString(",").hashCode()}"
        secondaryBackdropCache[key]?.let { cached ->
            if (!isExcludedUrl(cached, excludedNorm) && !isKnownDeadUrl(cached)) return@withContext cached
        }

        val now = System.currentTimeMillis()
        secondaryBackdropNegativeCache[key]?.let { failedAt ->
            if (now - failedAt < NEGATIVE_CACHE_TTL_MS) return@withContext null
        }

        val resolved = withTimeoutOrNull(8_500L) {
            lookupSemaphore.withPermit {
                // 1. Rewritten catalog backdrop on active Magis origin
                val catalogBackdrop = resolveUsableCatalogUrl(item.backdropUrl)
                if (catalogBackdrop != null &&
                    !isExcludedUrl(catalogBackdrop, excludedNorm) &&
                    verifyImageUrl(client, catalogBackdrop)
                ) {
                    return@withPermit catalogBackdrop
                }

                val queries = buildSearchQueries(item)

                // 2. MovieZone horizontal backdrop
                for (q in queries) {
                    val mzBackdrop = queryMovieZoneBackdrop(client, q, item, excludedNorm)
                    if (mzBackdrop != null) {
                        return@withPermit mzBackdrop
                    }
                }

                // 3. IMDb Suggester -> MetaHub medium background or lightweight IMDb UX640
                for (q in queries) {
                    val match = queryImdbMatch(client, q, item, preferredWidthPx = 640)
                    if (match != null) {
                        val metaHub = queryMetaHubArtworkFromImdbId(client, match.imdbId, excludedNorm)
                        if (metaHub != null) {
                            return@withPermit metaHub.imageUrl
                        }
                        if (!isExcludedUrl(match.imageUrl, excludedNorm)) {
                            return@withPermit match.imageUrl
                        }
                        break
                    }
                }

                // 4. TVMaze background
                if (item.isSeriesLike || item.kind == MediaKind.ANIME || item.kind == MediaKind.KIDS) {
                    for (q in queries) {
                        val tvMazeHit = queryTvMazeArtwork(client, q, item, excludedNorm)
                        if (tvMazeHit != null) {
                            return@withPermit tvMazeHit.imageUrl
                        }
                    }
                }

                // 5. AniList banner for anime
                if (item.kind == MediaKind.ANIME || HomeTab.ANIME in item.sections) {
                    for (q in queries) {
                        val aniHit = queryAniListBanner(client, q, item, excludedNorm)
                        if (aniHit != null) {
                            return@withPermit aniHit.imageUrl
                        }
                    }
                }

                // 6. Standard rescue poster fallback (IMDb UX640 / MovieZone) if not excluded
                val rescue = resolvePosterUrl(item, preferWide = true, client = client)
                if (rescue != null && !isExcludedUrl(rescue, excludedNorm)) {
                    return@withPermit rescue
                }

                null
            }
        }

        if (resolved != null) {
            secondaryBackdropCache[key] = resolved
            secondaryBackdropNegativeCache.remove(key)
        } else {
            secondaryBackdropNegativeCache[key] = System.currentTimeMillis()
        }
        resolved
    }

    private fun isExcludedUrl(candidate: String, excluded: Set<String>): Boolean {
        val clean = candidate.trim()
        if (clean.isEmpty()) return true
        return excluded.any { it.equals(clean, ignoreCase = true) }
    }

    internal fun buildSearchQueries(item: MediaItem): List<String> {
        val rawCandidates = listOf(
            cleanSearchTitle(item.alias),
            cleanSearchTitle(item.title)
        )
        val out = mutableListOf<String>()
        val seenNorm = HashSet<String>()
        for (raw in rawCandidates) {
            if (raw.length < 2) continue
            val norm = normalizeForMatch(raw)
            if (norm.length >= 2 && seenNorm.add(norm)) {
                out += raw
            }
        }
        return out
    }

    internal fun cleanSearchTitle(raw: String): String {
        return raw.trim()
            .replace(Regex("""[®™]"""), "")
            .replace(Regex("""\s*\(\d{4}\)\s*$"""), "")
            .replace(Regex("""\s*\[.*?\]\s*$"""), "")
            .replace(Regex("""\s+(?:T|S|Temp\.?|Temporada|Season)\s*\d+\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    internal fun normalizeForMatch(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{Mn}+"""), "")
            .replace('&', ' ')
            .replace(Regex("""['’"`´]"""), "")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    internal fun stripLeadingArticle(norm: String): String {
        return norm.replaceFirst(Regex("""^(the|a|an|el|la|los|las|un|una)\s+"""), "").trim()
    }

    internal fun computeTitleSimilarity(candidateNorm: String, referenceNorm: String): Double {
        if (candidateNorm.isEmpty() || referenceNorm.isEmpty()) return 0.0
        if (candidateNorm == referenceNorm) return 1.0

        val cNoArt = stripLeadingArticle(candidateNorm)
        val rNoArt = stripLeadingArticle(referenceNorm)
        if (cNoArt.isNotEmpty() && cNoArt == rNoArt) return 0.96

        val shorter = minOf(cNoArt.length, rNoArt.length)
        val longer = maxOf(cNoArt.length, rNoArt.length)
        if (shorter >= 4 && (rNoArt.startsWith(cNoArt) || cNoArt.startsWith(rNoArt))) {
            val ratio = shorter.toDouble() / longer.toDouble()
            if (ratio >= 0.65) return 0.72 + (ratio * 0.2)
        }

        val cTokens = cNoArt.split(' ').filter { it.isNotEmpty() }.toSet()
        val rTokens = rNoArt.split(' ').filter { it.isNotEmpty() }.toSet()
        if (cTokens.isEmpty() || rTokens.isEmpty()) return 0.0

        val intersection = cTokens.intersect(rTokens).size
        if (intersection == 0) return 0.0
        val union = cTokens.union(rTokens).size
        val jaccard = intersection.toDouble() / union.toDouble()
        val containment = intersection.toDouble() / minOf(cTokens.size, rTokens.size).toDouble()
        return if (jaccard >= 0.6) {
            0.55 + jaccard * 0.35
        } else if (containment >= 0.85 && maxOf(cTokens.size, rTokens.size) <= minOf(cTokens.size, rTokens.size) + 2) {
            0.62
        } else {
            0.0
        }
    }

    internal fun selectBestImdbSuggestion(
        jsonBody: String,
        item: MediaItem,
        preferredWidthPx: Int = 500
    ): String? = selectBestImdbMatch(jsonBody, item, preferredWidthPx)?.imageUrl

    internal fun selectBestImdbMatch(
        jsonBody: String,
        item: MediaItem,
        preferredWidthPx: Int = 500,
        includeWithoutImage: Boolean = false
    ): ImdbSuggestionMatch? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val arr = root.optJSONArray("d") ?: return null
        val refStrings = listOf(
            normalizeForMatch(cleanSearchTitle(item.alias)),
            normalizeForMatch(cleanSearchTitle(item.title))
        ).filter { it.length >= 2 }.distinct()

        if (refStrings.isEmpty()) return null

        var bestMatch: ImdbSuggestionMatch? = null
        var bestScore = Double.NEGATIVE_INFINITY
        val suspiciousFallbackYear = item.year == 2025 &&
            !item.is2026Release &&
            !item.railName.contains("2025")

        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            val imdbId = entry.optString("id", "").trim()
            if (!imdbId.startsWith("tt", ignoreCase = true)) continue

            val qid = entry.optString("qid", "").trim()
            if (qid in setOf("videoGame", "podcastSeries", "podcastEpisode", "musicVideo")) continue

            val imgObj = entry.optJSONObject("i")
            val rawImg = imgObj?.optString("imageUrl", "")?.trim().orEmpty()
            val hasValidImage = rawImg.startsWith("http://", true) || rawImg.startsWith("https://", true)
            if (!includeWithoutImage && !hasValidImage) continue

            val labelNorm = normalizeForMatch(cleanSearchTitle(entry.optString("l", "")))
            if (labelNorm.isEmpty()) continue

            val sim = refStrings.maxOf { ref -> computeTitleSimilarity(labelNorm, ref) }
            if (sim < 0.6) continue

            var score = sim * 100.0
            when {
                item.isSeriesLike && qid in setOf("tvSeries", "tvMiniSeries", "tvSpecial") -> score += 25.0
                !item.isSeriesLike && qid in setOf("movie", "tvMovie") -> score += 25.0
                qid.isNotEmpty() -> score -= 12.0
            }

            val hitYear = entry.optInt("y", 0)
            if (hitYear > 0 && item.year in 1900..2027) {
                val diff = kotlin.math.abs(hitYear - item.year)
                if (diff <= 1) {
                    score += if (suspiciousFallbackYear && hitYear == 2025) 6.0 else 14.0
                } else if (diff >= 15 && sim < 0.92 && !suspiciousFallbackYear) {
                    score -= 18.0
                }
            }

            val rank = entry.optInt("rank", Int.MAX_VALUE)
            if (rank in 1..20_000) score += 4.0

            if (score > bestScore) {
                bestScore = score
                bestMatch = ImdbSuggestionMatch(
                    imdbId = imdbId,
                    imageUrl = if (hasValidImage) resizeImdbImageUrl(rawImg, preferredWidthPx) else "",
                    width = imgObj?.optInt("width", 0) ?: 0,
                    height = imgObj?.optInt("height", 0) ?: 0,
                    qid = qid
                )
            }
        }

        return bestMatch
    }

    internal fun parseCinemetaArtwork(jsonBody: String, imdbId: String): HorizontalPreviewArtwork? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val meta = root.optJSONObject("meta") ?: return null
        val bg = meta.optString("background", "").trim()
            .ifBlank { "https://images.metahub.space/background/medium/$imdbId/img" }
        if (!bg.startsWith("http://", true) && !bg.startsWith("https://", true)) return null
        val logo = meta.optString("logo", "").trim()
            .ifBlank { "https://images.metahub.space/logo/medium/$imdbId/img" }
        return HorizontalPreviewArtwork(
            imageUrl = bg,
            logoUrl = logo.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }.orEmpty(),
            source = "cinemeta_metahub"
        )
    }

    internal fun selectBestTvMazeArtwork(jsonBody: String, item: MediaItem): HorizontalPreviewArtwork? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val showName = normalizeForMatch(cleanSearchTitle(root.optString("name", "")))
        val refStrings = listOf(
            normalizeForMatch(cleanSearchTitle(item.alias)),
            normalizeForMatch(cleanSearchTitle(item.title))
        ).filter { it.length >= 2 }.distinct()
        if (showName.isEmpty() || refStrings.isEmpty()) return null

        val sim = refStrings.maxOf { ref -> computeTitleSimilarity(showName, ref) }
        if (sim < 0.72) return null

        val premieredYear = root.optString("premiered", "").take(4).toIntOrNull() ?: 0
        if (premieredYear > 0 && item.year in 1900..2027 && sim < 0.95) {
            if (kotlin.math.abs(premieredYear - item.year) >= 12) return null
        }

        val images = root.optJSONObject("_embedded")?.optJSONArray("images") ?: return null
        var bestBgUrl = ""
        var bestBgWidth = 0
        var bestTypographyUrl = ""

        for (i in 0 until images.length()) {
            val img = images.optJSONObject(i) ?: continue
            val type = img.optString("type", "").trim().lowercase()
            val resolutions = img.optJSONObject("resolutions")
            val medium = resolutions?.optJSONObject("medium")
            val original = resolutions?.optJSONObject("original")
            val chosen = medium ?: original
            val url = chosen?.optString("url", "")?.trim().orEmpty()
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) continue

            if (type == "background") {
                val w = chosen?.optInt("width", 0) ?: 0
                val h = chosen?.optInt("height", 0) ?: 0
                val aspect = if (w > 0 && h > 0) w.toDouble() / h.toDouble() else 1.78
                if (aspect in 1.35..2.35 && w >= bestBgWidth) {
                    bestBgUrl = url
                    bestBgWidth = w
                }
            } else if (type == "typography" && bestTypographyUrl.isEmpty()) {
                bestTypographyUrl = url
            }
        }

        if (bestBgUrl.isEmpty()) return null
        return HorizontalPreviewArtwork(
            imageUrl = bestBgUrl,
            logoUrl = bestTypographyUrl,
            source = "tvmaze_background"
        )
    }

    internal fun selectBestAniListBanner(jsonBody: String, item: MediaItem): HorizontalPreviewArtwork? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val mediaArr = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return null
        val refStrings = listOf(
            normalizeForMatch(cleanSearchTitle(item.alias)),
            normalizeForMatch(cleanSearchTitle(item.title))
        ).filter { it.length >= 2 }.distinct()
        if (refStrings.isEmpty()) return null

        var bestUrl: String? = null
        var bestSim = 0.0
        for (i in 0 until mediaArr.length()) {
            val entry = mediaArr.optJSONObject(i) ?: continue
            val banner = entry.optString("bannerImage", "").trim()
            if (!banner.startsWith("http://", true) && !banner.startsWith("https://", true)) continue
            val titleObj = entry.optJSONObject("title") ?: continue
            val candidates = listOf(
                titleObj.optString("english", ""),
                titleObj.optString("romaji", "")
            ).map { normalizeForMatch(cleanSearchTitle(it)) }.filter { it.isNotEmpty() }
            if (candidates.isEmpty()) continue
            val sim = candidates.maxOf { c -> refStrings.maxOf { r -> computeTitleSimilarity(c, r) } }
            if (sim >= 0.72 && sim > bestSim) {
                bestSim = sim
                bestUrl = banner
            }
        }
        return bestUrl?.let { HorizontalPreviewArtwork(imageUrl = it, source = "anilist_banner") }
    }

    internal fun selectBestMovieZoneImage(
        jsonBody: String,
        item: MediaItem,
        preferBackdrop: Boolean
    ): String? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val posts = root.optJSONObject("data")?.optJSONArray("posts") ?: return null
        val refStrings = listOf(
            normalizeForMatch(cleanSearchTitle(item.alias)),
            normalizeForMatch(cleanSearchTitle(item.title))
        ).filter { it.length >= 2 }.distinct()
        if (refStrings.isEmpty()) return null

        var bestUrl: String? = null
        var bestSim = 0.0
        for (i in 0 until posts.length()) {
            val obj = posts.optJSONObject(i) ?: continue
            val hitTitle = normalizeForMatch(cleanSearchTitle(obj.optString("title", "")))
            val sim = refStrings.maxOf { ref -> computeTitleSimilarity(hitTitle, ref) }
            if (sim < 0.72 || sim <= bestSim) continue
            val images = obj.optJSONObject("images")
            val rawPath = if (preferBackdrop) {
                images?.optString("backdrop", "")?.trim().orEmpty()
            } else {
                images?.optString("poster", "")?.ifBlank { images.optString("backdrop", "") }.orEmpty().trim()
            }
            if (rawPath.isEmpty()) continue
            val resolved = if (rawPath.startsWith("http://", true) || rawPath.startsWith("https://", true)) {
                rawPath
            } else {
                "https://lamovie.org/wp-content/uploads${if (rawPath.startsWith("/")) "" else "/"}$rawPath"
            }
            bestSim = sim
            bestUrl = resolved
        }
        return bestUrl
    }

    internal fun resizeImdbImageUrl(rawUrl: String, widthPx: Int = 500): String {
        val clean = rawUrl.trim()
        return if (clean.contains("._V1_.jpg", ignoreCase = true)) {
            clean.replace("._V1_.jpg", "._V1_UX${widthPx}_.jpg", ignoreCase = true)
        } else {
            clean
        }
    }

    private suspend fun queryImdbPoster(
        client: OkHttpClient,
        query: String,
        item: MediaItem,
        widthPx: Int
    ): String? = queryImdbMatch(client, query, item, widthPx)?.imageUrl

    private suspend fun queryImdbMatch(
        client: OkHttpClient,
        query: String,
        item: MediaItem,
        preferredWidthPx: Int,
        includeWithoutImage: Boolean = false
    ): ImdbSuggestionMatch? = queryImdbMatchWithReachability(
        client = client,
        query = query,
        item = item,
        preferredWidthPx = preferredWidthPx,
        includeWithoutImage = includeWithoutImage
    ).first

    private suspend fun queryImdbMatchWithReachability(
        client: OkHttpClient,
        query: String,
        item: MediaItem,
        preferredWidthPx: Int,
        includeWithoutImage: Boolean = false
    ): Pair<ImdbSuggestionMatch?, Boolean> {
        currentCoroutineContext().ensureActive()
        val encoded = URLEncoder.encode(query.lowercase(), "UTF-8").replace("+", "%20")
        val firstChar = query.lowercase().firstOrNull { it in 'a'..'z' || it in '0'..'9' } ?: 'x'
        val url = "https://v3.sg.media-imdb.com/suggestion/$firstChar/$encoded.json"
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null to false
                val body = resp.body?.string().orEmpty()
                selectBestImdbMatch(body, item, preferredWidthPx, includeWithoutImage) to true
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null to false
        }
    }

    private suspend fun queryMetaHubArtworkFromImdbId(
        client: OkHttpClient,
        imdbId: String,
        excluded: Set<String>
    ): HorizontalPreviewArtwork? = coroutineScope {
        currentCoroutineContext().ensureActive()
        if (!imdbId.startsWith("tt", ignoreCase = true)) return@coroutineScope null
        val bgUrl = "https://images.metahub.space/background/medium/$imdbId/img"
        if (isExcludedUrl(bgUrl, excluded)) return@coroutineScope null
        val smallLogoUrl = "https://images.metahub.space/logo/small/$imdbId/img"
        val mediumLogoUrl = "https://images.metahub.space/logo/medium/$imdbId/img"

        val bgDeferred = async { verifyImageUrl(client, bgUrl) }
        val smallLogoDeferred = async { verifyImageUrl(client, smallLogoUrl) }
        val bgOk = bgDeferred.await()
        if (!bgOk) {
            smallLogoDeferred.cancel()
            return@coroutineScope null
        }
        val resolvedLogo = when {
            smallLogoDeferred.await() -> smallLogoUrl
            verifyImageUrl(client, mediumLogoUrl) -> mediumLogoUrl
            else -> ""
        }
        HorizontalPreviewArtwork(
            imageUrl = bgUrl,
            logoUrl = resolvedLogo,
            source = "imdb_metahub"
        )
    }

    private suspend fun queryTvMazeArtwork(
        client: OkHttpClient,
        query: String,
        item: MediaItem,
        excluded: Set<String>
    ): HorizontalPreviewArtwork? {
        currentCoroutineContext().ensureActive()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://api.tvmaze.com/singlesearch/shows?q=$encoded&embed=images"
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val candidate = DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                selectBestTvMazeArtwork(resp.body?.string().orEmpty(), item)
            } ?: return null

            if (isExcludedUrl(candidate.imageUrl, excluded)) return null
            candidate
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryAniListBanner(
        client: OkHttpClient,
        query: String,
        item: MediaItem,
        excluded: Set<String>
    ): HorizontalPreviewArtwork? {
        currentCoroutineContext().ensureActive()
        val graphQuery = "query (\$search: String) { Page(perPage: 5) { media(type: ANIME, search: \$search) { title { romaji english } bannerImage } } }"
        val payload = JSONObject().apply {
            put("query", graphQuery)
            put("variables", JSONObject().apply { put("search", query) })
        }.toString()
        return try {
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                val parsed = selectBestAniListBanner(resp.body?.string().orEmpty(), item) ?: return@use null
                parsed.takeUnless { isExcludedUrl(it.imageUrl, excluded) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryMovieZonePoster(
        client: OkHttpClient,
        query: String,
        item: MediaItem
    ): String? {
        currentCoroutineContext().ensureActive()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val postType = if (item.isSeriesLike) "tvshows" else "movies"
        val url = "https://lamovie.org/wp-api/v1/search?q=$encoded&postType=$postType"
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Referer", "https://lamovie.org/")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                selectBestMovieZoneImage(resp.body?.string().orEmpty(), item, preferBackdrop = false)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryMovieZoneBackdrop(
        client: OkHttpClient,
        query: String,
        item: MediaItem,
        excluded: Set<String>
    ): String? {
        currentCoroutineContext().ensureActive()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val postType = if (item.isSeriesLike) "tvshows" else "movies"
        val url = "https://lamovie.org/wp-api/v1/search?q=$encoded&postType=$postType"
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Referer", "https://lamovie.org/")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                val hit = selectBestMovieZoneImage(resp.body?.string().orEmpty(), item, preferBackdrop = true)
                hit?.takeUnless { isExcludedUrl(it, excluded) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun verifyImageUrl(client: OkHttpClient, url: String): Boolean {
        currentCoroutineContext().ensureActive()
        return try {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val headCode = DnsXResolver.executeCancellable(client, headReq).use { resp ->
                if (resp.isSuccessful) {
                    val ct = resp.header("Content-Type").orEmpty()
                    return ct.isEmpty() || ct.startsWith("image/", ignoreCase = true)
                }
                resp.code
            }
            if (headCode == 403 || headCode == 405) {
                val rangeReq = Request.Builder()
                    .url(url)
                    .get()
                    .header("Range", "bytes=0-1023")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                return DnsXResolver.executeCancellable(client, rangeReq).use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val ct = resp.header("Content-Type").orEmpty()
                    ct.isEmpty() || ct.startsWith("image/", ignoreCase = true)
                }
            }
            false
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        }
    }

    data class ImdbSpanishMeta(
        val title: String?,
        val description: String?,
        val rating: Double?,
        val year: Int?,
        val genres: List<String>?,
        val director: String?,
        val cast: List<String>?,
        val posterUrl: String?,
        val backdropUrl: String?,
        val imdbId: String? = null,
        val translationError: String? = null
    )

    internal data class ImdbLivePageMeta(
        val rating: Double?,
        val title: String? = null,
        val description: String? = null,
        val genres: List<String> = emptyList()
    )

    private data class CinemetaRawMeta(
        val title: String?,
        val description: String?,
        val rating: Double?,
        val year: Int?,
        val genres: List<String>,
        val director: String?,
        val cast: List<String>?,
        val posterUrl: String?,
        val backdropUrl: String?
    )

    private val JSON_LD_SCRIPT_REGEX = Regex(
        """<script\b[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    internal fun parseImdbRatingValue(raw: Any?): Double? {
        val parsed = when (raw) {
            null, JSONObject.NULL -> null
            is Number -> raw.toDouble()
            is String -> raw.trim().replace(',', '.').toDoubleOrNull()
            else -> raw.toString().trim().replace(',', '.').toDoubleOrNull()
        } ?: return null
        return parsed.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 && it <= 10.0 }
    }

    internal fun parseImdbJsonLdRatingAndMeta(html: String): ImdbLivePageMeta? {
        if (html.isBlank()) return null
        for (match in JSON_LD_SCRIPT_REGEX.findAll(html)) {
            val rawJson = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (rawJson.isEmpty()) continue
            val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: continue
            val aggRating = obj.optJSONObject("aggregateRating")
            val rating = parseImdbRatingValue(aggRating?.opt("ratingValue"))
            val name = obj.optString("name", "").trim().takeIf { it.isNotEmpty() }
            val alternateName = obj.optString("alternateName", "").trim().takeIf { it.isNotEmpty() }
            val description = obj.optString("description", "").trim().takeIf { it.isNotEmpty() }
            val genres = buildList {
                when (val rawGenre = obj.opt("genre")) {
                    is JSONArray -> {
                        for (i in 0 until rawGenre.length()) {
                            rawGenre.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                    }
                    is String -> rawGenre.split(',').forEach { part ->
                        part.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                }
            }
            if (rating != null || name != null || description != null || genres.isNotEmpty()) {
                return ImdbLivePageMeta(
                    rating = rating,
                    title = alternateName ?: name,
                    description = description,
                    genres = genres
                )
            }
        }
        return null
    }

    internal fun preferredCinemetaTypePath(qid: String, isSeriesLike: Boolean): String {
        return when (qid) {
            "tvSeries", "tvMiniSeries", "tvSpecial" -> "series"
            "movie", "tvMovie", "short", "tvShort" -> "movie"
            else -> if (isSeriesLike) "series" else "movie"
        }
    }

    private suspend fun fetchCinemetaMeta(
        client: OkHttpClient,
        imdbId: String,
        typePath: String
    ): CinemetaRawMeta? {
        currentCoroutineContext().ensureActive()
        val url = "https://v3-cinemeta.strem.io/meta/$typePath/$imdbId.json"
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val meta = JSONObject(body).optJSONObject("meta") ?: return@use null
                val name = meta.optString("name", "").trim().takeIf { it.isNotEmpty() }
                val description = meta.optString("description", "").trim().takeIf { it.isNotEmpty() }
                val rating = parseImdbRatingValue(meta.opt("imdbRating"))
                val releaseInfo = meta.optString("releaseInfo", "").trim()
                val year = (releaseInfo.take(4).toIntOrNull() ?: meta.optInt("year", 0)).takeIf { it > 1900 }

                val genresArr = meta.optJSONArray("genres")
                val genres = buildList {
                    if (genresArr != null) {
                        for (i in 0 until genresArr.length()) {
                            genresArr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                    }
                }

                val directorArr = meta.optJSONArray("director")
                val directors = buildList {
                    if (directorArr != null) {
                        for (i in 0 until directorArr.length()) {
                            directorArr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                    }
                }
                val director = directors.joinToString(", ").takeIf { it.isNotEmpty() }

                val castArr = meta.optJSONArray("cast")
                val cast = buildList {
                    if (castArr != null) {
                        for (i in 0 until castArr.length()) {
                            castArr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                    }
                }

                val poster = meta.optString("poster", "").trim().takeIf { it.startsWith("http", true) }
                val background = meta.optString("background", "").trim().takeIf { it.startsWith("http", true) }

                CinemetaRawMeta(
                    title = name,
                    description = description,
                    rating = rating,
                    year = year,
                    genres = genres,
                    director = director,
                    cast = cast.takeIf { it.isNotEmpty() },
                    posterUrl = poster,
                    backdropUrl = background
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchLiveImdbPageMeta(
        client: OkHttpClient,
        imdbId: String
    ): ImdbLivePageMeta? = withTimeoutOrNull(2_500L) {
        currentCoroutineContext().ensureActive()
        val url = "https://www.imdb.com/title/$imdbId/"
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "es-419,es;q=0.9,en;q=0.8")
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                )
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                parseImdbJsonLdRatingAndMeta(body)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    fun peekCachedImdbSpanishMetadata(item: MediaItem): ImdbSpanishMeta? =
        imdbMetaCache[cacheKey(item)]

    fun prefetchImdbSpanishMetadata(client: OkHttpClient, item: MediaItem) {
        val key = cacheKey(item)
        if (imdbMetaCache.containsKey(key)) return
        getOrCreateImdbMetaDeferred(
            key = key,
            client = client,
            item = item,
            isPrefetch = true
        )
    }

    private fun getOrCreateImdbMetaDeferred(
        key: String,
        client: OkHttpClient,
        item: MediaItem,
        isPrefetch: Boolean
    ): Deferred<ImdbSpanishMeta?> {
        inFlightImdbMetaRequests[key]?.let { existing ->
            if (!existing.isCancelled) return existing
        }
        lateinit var created: Deferred<ImdbSpanishMeta?>
        created = imdbPrefetchScope.async(start = CoroutineStart.LAZY) {
            try {
                if (isPrefetch) {
                    imdbPrefetchSemaphore.withPermit {
                        resolveImdbSpanishMetadataUncached(client = client, item = item, key = key)
                    }
                } else {
                    resolveImdbSpanishMetadataUncached(client = client, item = item, key = key)
                }
            } finally {
                inFlightImdbMetaRequests.remove(key, created)
            }
        }
        val winner = inFlightImdbMetaRequests.putIfAbsent(key, created)
        return if (winner != null && !winner.isCancelled) {
            created.cancel()
            winner
        } else {
            if (winner != null) {
                inFlightImdbMetaRequests.replace(key, winner, created)
            }
            created.start()
            created
        }
    }

    suspend fun resolveImdbSpanishMetadata(client: OkHttpClient, item: MediaItem): ImdbSpanishMeta? {
        currentCoroutineContext().ensureActive()
        val key = cacheKey(item)
        imdbMetaCache[key]?.let { return it }
        return getOrCreateImdbMetaDeferred(
            key = key,
            client = client,
            item = item,
            isPrefetch = false
        ).await()
    }

    private suspend fun resolveImdbSpanishMetadataUncached(
        client: OkHttpClient,
        item: MediaItem,
        key: String
    ): ImdbSpanishMeta? = coroutineScope {
        currentCoroutineContext().ensureActive()
        imdbMetaCache[key]?.let { return@coroutineScope it }

        val queries = buildSearchQueries(item)
        var match: ImdbSuggestionMatch? = null
        var imdbReachable = false
        for (q in queries) {
            val (m, reachable) = queryImdbMatchWithReachability(
                client = client,
                query = q,
                item = item,
                preferredWidthPx = 500,
                includeWithoutImage = true
            )
            if (reachable) imdbReachable = true
            if (m != null) {
                match = m
                break
            }
        }

        // If the portal only gave a Spanish title without an English alias, ask Gemini for the IMDb English title
        if (match == null && imdbReachable && item.alias.isBlank() && !VodMetadataLocalizer.looksEnglish(item.title)) {
            val inferredTitle = VodMetadataLocalizer.resolveOriginalEnglishTitleForImdb(
                spanishTitle = cleanSearchTitle(item.title),
                year = item.year,
                isSeries = item.isSeriesLike,
                client = client
            )
            if (!inferredTitle.isNullOrBlank()) {
                val hintItem = item.copy(alias = inferredTitle)
                match = queryImdbMatch(
                    client = client,
                    query = cleanSearchTitle(inferredTitle),
                    item = hintItem,
                    preferredWidthPx = 500,
                    includeWithoutImage = true
                )
            }
        }

        val imdbId = match?.imdbId
        if (imdbId == null) {
            // If IMDb wasn't matched and catalog itself is in English (when network/AI is reachable), localize catalog fields
            if (imdbReachable && VodMetadataLocalizer.needsSpanishTranslation(item.title, item.synopsis, item.genres)) {
                return@coroutineScope when (
                    val localized = VodMetadataLocalizer.translateToSpanish(
                        sourceTitle = item.title,
                        sourceSynopsis = item.synopsis,
                        sourceGenres = item.genres,
                        catalogSpanishTitleHint = null,
                        year = item.year,
                        isSeries = item.isSeriesLike,
                        client = client
                    )
                ) {
                    is VodMetadataLocalizer.LocalizationResult.Success -> {
                        val out = ImdbSpanishMeta(
                            title = localized.data.titleEs.takeIf { it.isNotBlank() },
                            description = localized.data.synopsisEs.takeIf { it.isNotBlank() },
                            rating = null,
                            year = null,
                            genres = localized.data.genresEs.takeIf { it.isNotEmpty() },
                            director = null,
                            cast = null,
                            posterUrl = null,
                            backdropUrl = null
                        )
                        imdbMetaCache[key] = out
                        out
                    }
                    is VodMetadataLocalizer.LocalizationResult.Error -> ImdbSpanishMeta(
                        title = null,
                        description = null,
                        rating = null,
                        year = null,
                        genres = null,
                        director = null,
                        cast = null,
                        posterUrl = null,
                        backdropUrl = null,
                        translationError = localized.message
                    )
                }
            }
            return@coroutineScope null
        }

        val primaryType = preferredCinemetaTypePath(match.qid, item.isSeriesLike)
        val alternateType = if (primaryType == "series") "movie" else "series"

        val cinemetaDeferred = async {
            fetchCinemetaMeta(client, imdbId, primaryType)
                ?: fetchCinemetaMeta(client, imdbId, alternateType)
        }
        val liveImdbDeferred = async { fetchLiveImdbPageMeta(client, imdbId) }

        val cinemeta = cinemetaDeferred.await()
        val liveImdb = liveImdbDeferred.await()

        val resolvedRating = liveImdb?.rating ?: cinemeta?.rating
        val rawTitle = cinemeta?.title ?: liveImdb?.title.orEmpty()
        val rawDesc = cinemeta?.description ?: liveImdb?.description.orEmpty()
        val rawGenres = cinemeta?.genres?.takeIf { it.isNotEmpty() } ?: liveImdb?.genres.orEmpty()
        val mappedGenres = rawGenres.map { VodMetadataLocalizer.translateKnownGenre(it) }
            .filter { it.isNotEmpty() }
            .distinct()

        val catalogSpanishHint = item.title.takeIf { it.isNotBlank() && !VodMetadataLocalizer.looksEnglish(it) }
        val descNeedsTranslation = rawDesc.isNotBlank() && !VodMetadataLocalizer.isClearlySpanish(rawDesc)
        val titleNeedsTranslation = rawTitle.isNotBlank() &&
            !VodMetadataLocalizer.isClearlySpanish(rawTitle) &&
            (VodMetadataLocalizer.looksEnglish(rawTitle) ||
                (catalogSpanishHint == null && !rawTitle.equals(item.title, ignoreCase = true)) ||
                descNeedsTranslation)
        val shouldTranslate = descNeedsTranslation ||
            titleNeedsTranslation ||
            VodMetadataLocalizer.needsSpanishTranslation(rawTitle, rawDesc, rawGenres) ||
            (rawDesc.isBlank() && VodMetadataLocalizer.looksEnglish(item.synopsis))

        var finalTitle: String? = rawTitle.takeIf { it.isNotBlank() && !titleNeedsTranslation }
        var finalDesc: String? = rawDesc.takeIf { it.isNotBlank() && !descNeedsTranslation }
        var finalGenres: List<String>? = mappedGenres.takeIf { it.isNotEmpty() }
        var translationError: String? = null

        if (shouldTranslate) {
            when (
                val res = VodMetadataLocalizer.translateToSpanish(
                    sourceTitle = rawTitle.ifBlank { item.title },
                    sourceSynopsis = rawDesc.ifBlank { item.synopsis },
                    sourceGenres = rawGenres.ifEmpty { item.genres },
                    catalogSpanishTitleHint = catalogSpanishHint,
                    year = cinemeta?.year ?: item.year,
                    isSeries = primaryType == "series",
                    client = client
                )
            ) {
                is VodMetadataLocalizer.LocalizationResult.Success -> {
                    val translatedTitle = res.data.titleEs.trim()
                    if (translatedTitle.isNotEmpty() &&
                        (!titleNeedsTranslation ||
                            !VodMetadataLocalizer.looksEnglish(translatedTitle) ||
                            VodMetadataLocalizer.isClearlySpanish(translatedTitle))
                    ) {
                        finalTitle = translatedTitle
                    } else if (catalogSpanishHint != null) {
                        finalTitle = catalogSpanishHint
                    }
                    val translatedDesc = res.data.synopsisEs.trim()
                    if (translatedDesc.isNotEmpty() &&
                        (!descNeedsTranslation ||
                            VodMetadataLocalizer.isClearlySpanish(translatedDesc) ||
                            !VodMetadataLocalizer.looksEnglish(translatedDesc))
                    ) {
                        finalDesc = translatedDesc
                    }
                    finalGenres = res.data.genresEs.takeIf { it.isNotEmpty() } ?: finalGenres
                }
                is VodMetadataLocalizer.LocalizationResult.Error -> {
                    translationError = res.message
                    // Never overwrite existing Spanish catalog title/synopsis with untranslated English IMDb text
                    if (catalogSpanishHint != null) {
                        finalTitle = catalogSpanishHint
                    } else if (finalTitle == null &&
                        rawTitle.isNotBlank() &&
                        !VodMetadataLocalizer.looksEnglish(rawTitle) &&
                        rawTitle.equals(item.title, ignoreCase = true)
                    ) {
                        finalTitle = rawTitle
                    }
                    if (descNeedsTranslation) {
                        finalDesc = null
                    }
                }
            }
        } else if (rawDesc.isBlank() && catalogSpanishHint != null &&
            rawTitle.equals(item.alias, ignoreCase = true)
        ) {
            // When IMDb only echoes the English alias without synopsis, keep the Spanish catalog title
            finalTitle = catalogSpanishHint
        }

        val result = ImdbSpanishMeta(
            title = finalTitle,
            description = finalDesc,
            rating = resolvedRating,
            year = cinemeta?.year,
            genres = finalGenres,
            director = cinemeta?.director,
            cast = cinemeta?.cast,
            posterUrl = cinemeta?.posterUrl ?: match.imageUrl.takeIf { it.startsWith("http", true) },
            backdropUrl = cinemeta?.backdropUrl,
            imdbId = imdbId,
            translationError = translationError
        )
        if (translationError == null && (result.rating != null || result.title != null || result.description != null)) {
            imdbMetaCache[key] = result
        }
        result
    }
}
