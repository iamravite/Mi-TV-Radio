package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-layer artwork recovery for XuperTV / MagisTV catalog items:
 * 1. Tracks the currently active Magis image CDN host whenever live portal calls succeed,
 *    rewriting expired snapshot `/public/images/<uuid>` hosts (e.g. `dio3ka.lpsyujwj.xyz` -> active CDN).
 * 2. Skips known dead image CDN domains immediately instead of wasting seconds on DNS timeouts.
 * 3. Queries public IMDb Suggestion CDN (`v3.sg.media-imdb.com`) using normalized `alias` / `title`
 *    with strict similarity + type scoring, falling back to `lamovie.org` for regional Spanish titles.
 */
object PosterRescueResolver {

    private const val NEGATIVE_CACHE_TTL_MS = 10 * 60_000L
    private const val RESCUE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val RESCUE_CACHE_FILE = "poster_rescue_cache.json"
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

    fun resetCachesForTest() {
        resolvedCache.clear()
        resolvedTimestamps.clear()
        negativeCache.clear()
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

    fun cacheKey(item: MediaItem): String {
        val cleanTitle = cleanSearchTitle(item.alias.ifBlank { item.title })
        return "${item.id}|${normalizeForMatch(cleanTitle)}|${if (item.isSeriesLike) "s" else "m"}"
    }

    fun peekCachedUrl(item: MediaItem): String? = resolvedCache[cacheKey(item)]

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
    ): String? {
        val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
        val arr = root.optJSONArray("d") ?: return null
        val refStrings = listOf(
            normalizeForMatch(cleanSearchTitle(item.alias)),
            normalizeForMatch(cleanSearchTitle(item.title))
        ).filter { it.length >= 2 }.distinct()

        if (refStrings.isEmpty()) return null

        var bestUrl: String? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            val qid = entry.optString("qid", "").trim()
            if (qid in setOf("videoGame", "podcastSeries", "podcastEpisode", "musicVideo")) continue

            val rawImg = entry.optJSONObject("i")?.optString("imageUrl", "")?.trim().orEmpty()
            if (!rawImg.startsWith("http://", true) && !rawImg.startsWith("https://", true)) continue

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
                if (diff <= 1) score += 14.0
                else if (diff >= 15 && sim < 0.95) score -= 18.0
            }

            val rank = entry.optInt("rank", Int.MAX_VALUE)
            if (rank in 1..20_000) score += 4.0

            if (score > bestScore) {
                bestScore = score
                bestUrl = resizeImdbImageUrl(rawImg, preferredWidthPx)
            }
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
    ): String? {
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
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                selectBestImdbSuggestion(body, item, widthPx)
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
        val refStrings = listOf(
            normalizeForMatch(cleanSearchTitle(item.alias)),
            normalizeForMatch(cleanSearchTitle(item.title))
        ).filter { it.length >= 2 }.distinct()
        if (refStrings.isEmpty()) return null

        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Referer", "https://lamovie.org/")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string().orEmpty())
                val posts = root.optJSONObject("data")?.optJSONArray("posts") ?: return@use null
                var bestUrl: String? = null
                var bestSim = 0.0
                for (i in 0 until posts.length()) {
                    val obj = posts.optJSONObject(i) ?: continue
                    val hitTitle = normalizeForMatch(cleanSearchTitle(obj.optString("title", "")))
                    val sim = refStrings.maxOf { ref -> computeTitleSimilarity(hitTitle, ref) }
                    if (sim < 0.72 || sim <= bestSim) continue
                    val images = obj.optJSONObject("images")
                    val rawPath = images?.optString("poster", "")?.ifBlank { images.optString("backdrop", "") }.orEmpty().trim()
                    if (rawPath.isEmpty()) continue
                    val resolved = if (rawPath.startsWith("http://", true) || rawPath.startsWith("https://", true)) {
                        rawPath
                    } else {
                        "https://lamovie.org/wp-content/uploads${if (rawPath.startsWith("/")) "" else "/"}$rawPath"
                    }
                    bestSim = sim
                    bestUrl = resolved
                }
                bestUrl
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
                .header("User-Agent", "MiTVPlus-TV/1.0")
                .build()
            DnsXResolver.executeCancellable(client, headReq).use { resp ->
                if (resp.isSuccessful) {
                    val ct = resp.header("Content-Type").orEmpty()
                    return@use ct.isEmpty() || ct.startsWith("image/", ignoreCase = true)
                }
                false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        }
    }
}
