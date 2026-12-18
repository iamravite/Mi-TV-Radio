package cu.mitvplus.raat.data.portal

import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SeasonInfo
import cu.mitvplus.raat.data.model.SubtitleTrackInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Backup VOD provider & stream resolver ported from moviezone.js (lamovie.org -> videoapp.zip / vimeos.net).
 * Handles two-step pg_challenge form POST + XVSPlaybackGuard extraction, as well as pure-Kotlin
 * Dean Edwards (p,a,c,k,e,d) unpacker fallback for packed HLS players.
 */
class MovieZoneClient(
    private val client: OkHttpClient = DnsXResolver.portalOkHttpClient()
) {
    private data class CacheEntry<T>(val atMs: Long, val value: T)

    companion object {
        private const val BASE_API = "https://lamovie.org/wp-api/v1"
        private const val UPLOADS_BASE = "https://lamovie.org/wp-content/uploads"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
        private const val CACHE_TTL_MS = 300_000L

        fun isMovieZoneId(id: String?): Boolean = id?.startsWith("mz_") == true

        fun decodeEntities(str: String): String {
            return str
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
        }

        fun parseHiddenInputs(html: String): List<Pair<String, String>> {
            val fields = mutableListOf<Pair<String, String>>()
            val inputRe = Regex("""<input\b([^>]*)>""", RegexOption.IGNORE_CASE)
            val nameRe = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val valRe = Regex("""value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
            for (m in inputRe.findAll(html)) {
                val attrs = m.groupValues[1]
                val name = nameRe.find(attrs)?.groupValues?.getOrNull(1) ?: continue
                val rawVal = valRe.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                fields += name to decodeEntities(rawVal)
            }
            return fields
        }

        fun extractPlaybackGrant(html: String): Pair<String, String>? {
            val start = html.indexOf("XVSPlaybackGuard.create(")
            if (start < 0) return null
            val open = html.indexOf('{', start)
            if (open < 0) return null
            var depth = 0
            var end = -1
            val limit = minOf(html.length, open + 8192)
            for (i in open until limit) {
                when (html[i]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                }
            }
            if (end < 0) return null
            return runCatching {
                val obj = JSONObject(decodeEntities(html.substring(open, end + 1)))
                val url = obj.optString("url", "").trim()
                val cred = obj.optString("credential", "").trim()
                if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
                if (!Regex("^[0-9a-f]{64}$").matches(cred)) return null
                url to cred
            }.getOrNull()
        }

        /**
         * Pure-Kotlin unpacker for Dean Edwards p,a,c,k,e,d obfuscated scripts
         * without requiring a JS engine on Android.
         */
        fun unpackDeanEdwards(html: String): String? {
            val re = Regex(
                """eval\(function\(p,a,c,k,e,d\)\{[\s\S]*?\}\('([\s\S]*?)',(\d+),(\d+),'([\s\S]*?)'\.split\('\|'\)"""
            )
            val match = re.find(html) ?: return null
            val payload = match.groupValues[1]
                .replace("\\'", "'")
                .replace("\\\\", "\\")
            val radix = match.groupValues[2].toIntOrNull()?.coerceIn(2, 62) ?: return null
            val count = match.groupValues[3].toIntOrNull() ?: return null
            val symtab = match.groupValues[4].split('|')

            fun encodeBase(num: Int): String {
                val chars = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
                val first = if (num < radix) "" else encodeBase(num / radix)
                val rem = num % radix
                val tail = if (rem > 35) (rem + 29).toChar().toString() else chars[rem].toString()
                return first + tail
            }

            val lookup = HashMap<String, String>(count)
            for (i in (count - 1) downTo 0) {
                val key = encodeBase(i)
                val replacement = symtab.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: key
                lookup[key] = replacement
            }

            return Regex("""\b\w+\b""").replace(payload) { m ->
                lookup[m.value] ?: m.value
            }
        }
    }

    private val homeCache = ConcurrentHashMap<String, CacheEntry<List<MediaItem>>>()
    private val searchCache = ConcurrentHashMap<String, CacheEntry<List<MediaItem>>>()
    private val resolveCache = ConcurrentHashMap<String, CacheEntry<ResolvedStream>>()
    private val searchClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(3500L, TimeUnit.MILLISECONDS)
            .readTimeout(5000L, TimeUnit.MILLISECONDS)
            .callTimeout(5500L, TimeUnit.MILLISECONDS)
            .build()
    }

    suspend fun fetchHome(root: String = "movies", page: Int = 1): Result<List<MediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cat = root.lowercase()
                val cacheKey = "$cat:$page"
                val now = System.currentTimeMillis()
                homeCache[cacheKey]?.takeIf { now - it.atMs < CACHE_TTL_MS }?.let { return@runCatching it.value }

                val (postType, rowTitle) = when (cat) {
                    "series" -> "tvshows" to "Series de TV"
                    "anime" -> "animes" to "Anime"
                    "kids" -> "movies" to "Animación y Familia"
                    "featured" -> "movies" to "Estrenos"
                    else -> "movies" to "Películas"
                }

                val url = "$BASE_API/listing/movies?page=$page&orderBy=ID&order=desc&postType=$postType&postsPerPage=40"
                val json = fetchJson(url)
                val posts = json.optJSONObject("data")?.optJSONArray("posts")
                val items = mutableListOf<MediaItem>()
                if (posts != null) {
                    for (i in 0 until posts.length()) {
                        val post = posts.optJSONObject(i) ?: continue
                        toCatalogItem(post, cat, rowTitle)?.let { items += it }
                    }
                }
                homeCache[cacheKey] = CacheEntry(now, items)
                items
            }.also { res ->
                if (res.exceptionOrNull() is CancellationException) throw res.exceptionOrNull()!!
            }
        }

    suspend fun search(query: String): Result<List<MediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            if (q.isEmpty()) return@runCatching emptyList()
            val cacheKey = q.lowercase()
            val now = System.currentTimeMillis()
            searchCache[cacheKey]?.takeIf { now - it.atMs < CACHE_TTL_MS }?.let { return@runCatching it.value }

            val encoded = URLEncoder.encode(q, "UTF-8")
            val endpoints = listOf(
                "$BASE_API/search?q=$encoded&postType=movies",
                "$BASE_API/search?q=$encoded&postType=tvshows",
                "$BASE_API/search?q=$encoded&postType=animes",
                "$BASE_API/search?q=$encoded&postType=novels",
                "$BASE_API/search?q=$encoded"
            )
            val sem = Semaphore(2)
            val arrays = coroutineScope {
                endpoints.map { url ->
                    async {
                        sem.withPermit {
                            val res = runCatching {
                                val obj = fetchJsonCancellable(url, fastSearch = true)
                                obj.optJSONObject("data")?.optJSONArray("posts")
                                    ?: obj.optJSONObject("data")?.optJSONArray("items")
                                    ?: obj.optJSONArray("posts")
                            }.also { r ->
                                if (r.exceptionOrNull() is CancellationException) throw r.exceptionOrNull()!!
                            }.getOrNull()
                            delay(40L)
                            res
                        }
                    }
                }.awaitAll()
            }

            val items = mutableListOf<MediaItem>()
            val seen = HashSet<String>()
            for (arr in arrays.filterNotNull()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawId = obj.optString("_id", "")
                    if (rawId.isNotEmpty() && seen.add(rawId)) {
                        val cat = when (obj.optString("type")) {
                            "tvshows", "collections" -> "series"
                            "animes" -> "anime"
                            "novels" -> "novelas"
                            else -> "movies"
                        }
                        toCatalogItem(obj, cat, "Resultados")?.let { items += it }
                    }
                }
            }
            searchCache[cacheKey] = CacheEntry(now, items)
            items
        }.also { res ->
            if (res.exceptionOrNull() is CancellationException) throw res.exceptionOrNull()!!
        }
    }

    private fun parseEpisodesArray(
        posts: org.json.JSONArray?,
        seasonNumber: Int,
        contentId: String,
        seriesTitle: String
    ): List<EpisodeItem> {
        if (posts == null) return emptyList()
        val episodes = mutableListOf<EpisodeItem>()
        for (i in 0 until posts.length()) {
            val ep = posts.optJSONObject(i) ?: continue
            val epId = ep.optString("_id", "").trim()
            if (epId.isEmpty()) continue
            val epNum = ep.optInt("episode_number", i + 1)
            val still = ep.optJSONObject("images")?.optString("still", "").orEmpty()
            episodes += EpisodeItem(
                id = "mz_ep_$epId",
                seasonNumber = seasonNumber,
                episodeNumber = epNum,
                title = cu.mitvplus.raat.data.M3uAndCatalogParser.cleanEpisodeTitle(
                    rawEpisodeTitle = ep.optString("title", ""),
                    seriesTitle = seriesTitle,
                    episodeNumber = epNum
                ),
                durationMinutes = ep.optInt("runtime", 42).coerceAtLeast(1),
                streamUrl = "",
                synopsis = ep.optString("overview", "").trim(),
                thumbnailUrl = if (still.isNotEmpty()) resolveImageUrl(still) else "",
                seriesId = contentId
            )
        }
        return episodes.sortedBy { it.episodeNumber }
    }

    suspend fun fetchSeasons(contentId: String, seriesTitle: String = ""): Result<List<SeasonInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val (postType, postId) = parseId(contentId)
            val isSeries = postType in setOf(
                "tvshows", "tvshow", "tv", "series", "serie",
                "animes", "novels", "novela", "wwe", "ep",
                "collections", "miniseries", "mini-series"
            )
            if (!isSeries) return@runCatching emptyList()

            val encodedId = URLEncoder.encode(postId, "UTF-8")
            val firstRes = fetchJson("$BASE_API/single/episodes/list?_id=$encodedId&season=1&page=1&postsPerPage=100")
            val firstData = firstRes.optJSONObject("data") ?: return@runCatching emptyList()

            val rawSeasonsArr = firstData.optJSONArray("seasons")
            val seasonNumbers = buildList {
                if (rawSeasonsArr != null) {
                    for (i in 0 until rawSeasonsArr.length()) {
                        val sNum = rawSeasonsArr.optInt(i, -1)
                            .takeIf { it > 0 }
                            ?: rawSeasonsArr.optString(i, "").trim().toIntOrNull()?.takeIf { it > 0 }
                        if (sNum != null) add(sNum)
                    }
                }
                if (isEmpty()) add(1)
            }.distinct().sorted()

            val extraSeasonData = coroutineScope {
                val sem = Semaphore(3)
                seasonNumbers.filter { it != 1 }.map { sNum ->
                    async {
                        sem.withPermit {
                            val r = runCatching {
                                fetchJson("$BASE_API/single/episodes/list?_id=$encodedId&season=$sNum&page=1&postsPerPage=100")
                                    .optJSONObject("data")
                            }.also { res ->
                                if (res.exceptionOrNull() is CancellationException) throw res.exceptionOrNull()!!
                            }.getOrNull()
                            sNum to r
                        }
                    }
                }.awaitAll()
            }.toMap()

            seasonNumbers.mapNotNull { sNum ->
                val data = if (sNum == 1) firstData else extraSeasonData[sNum]
                val eps = parseEpisodesArray(data?.optJSONArray("posts"), sNum, contentId, seriesTitle)
                if (eps.isEmpty()) return@mapNotNull null
                val seasonOverview = data?.optString("overview", "")?.trim().orEmpty()
                val seasonYear = data?.optString("release_date", "")?.take(4)?.toIntOrNull()
                    ?.takeIf { it in 1900..2100 } ?: 0
                val seasonDuration = eps.firstOrNull { it.durationMinutes > 0 }?.durationMinutes ?: 0
                SeasonInfo(
                    seasonNumber = sNum,
                    title = "Temporada $sNum",
                    episodes = eps,
                    synopsis = seasonOverview,
                    year = seasonYear,
                    durationMinutes = seasonDuration
                )
            }
        }.also { res ->
            if (res.exceptionOrNull() is CancellationException) throw res.exceptionOrNull()!!
        }
    }

    suspend fun resolve(
        contentId: String,
        seriesContentId: String? = null,
        force: Boolean = false
    ): Result<ResolvedStream> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetId = if (!contentId.isBlank()) contentId else seriesContentId.orEmpty()
                val (postType, postId) = parseId(targetId)
                val isSeries = postType in setOf(
                    "tvshows", "tvshow", "tv", "series", "serie",
                    "animes", "novels", "novela", "wwe", "collections",
                    "miniseries", "mini-series"
                )
                val actualPostId = if (isSeries) {
                    val epRes = runCatching {
                        fetchJson("$BASE_API/single/episodes/list?_id=${URLEncoder.encode(postId, "UTF-8")}&season=1&page=1&postsPerPage=1")
                    }.also { r ->
                        if (r.exceptionOrNull() is CancellationException) throw r.exceptionOrNull()!!
                    }.getOrNull()
                    epRes?.optJSONObject("data")?.optJSONArray("posts")
                        ?.optJSONObject(0)?.optString("_id")?.takeIf { it.isNotBlank() } ?: postId
                } else {
                    postId
                }

                val cacheKey = "$targetId:${seriesContentId.orEmpty()}"
                val now = System.currentTimeMillis()
                if (!force) {
                    resolveCache[cacheKey]?.takeIf { now - it.atMs < 180_000L }?.let { return@runCatching it.value }
                }

                val playerJson = fetchJson("$BASE_API/player?postId=${URLEncoder.encode(actualPostId, "UTF-8")}&demo=0")
                val embedsArr = playerJson.optJSONObject("data")?.optJSONArray("embeds")
                    ?: error("Sin servidores disponibles")
                val validEmbeds = mutableListOf<String>()
                for (i in 0 until embedsArr.length()) {
                    val eUrl = embedsArr.optJSONObject(i)?.optString("url", "").orEmpty().trim()
                    if (eUrl.isNotEmpty() && !eUrl.contains("embed.html?v=1")) {
                        validEmbeds += eUrl
                    }
                }
                if (validEmbeds.isEmpty()) error("Video aún no disponible")

                val sortedEmbeds = validEmbeds.sortedByDescending {
                    it.contains("vimeos.net") || it.contains("videoapp.zip")
                }

                for (embedUrl in sortedEmbeds) {
                    currentCoroutineContext().ensureActive()
                    val resolved = when {
                        embedUrl.contains("videoapp.zip") -> {
                            val (_, html) = fetchText(embedUrl, mapOf("Referer" to "https://lamovie.org/"))
                            val iframeUrl = Regex("""<iframe[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
                                .find(html)?.groupValues?.getOrNull(1)
                            if (iframeUrl != null) handleVimeos(iframeUrl) else null
                        }
                        embedUrl.contains("vimeos.net") -> handleVimeos(embedUrl)
                        else -> null
                    }
                    if (resolved != null) {
                        resolveCache[cacheKey] = CacheEntry(now, resolved)
                        return@runCatching resolved
                    }
                }

                error("No se pudo extraer stream compatible")
            }.also { res ->
                if (res.exceptionOrNull() is CancellationException) throw res.exceptionOrNull()!!
            }
        }

    private suspend fun handleVimeos(vUrl: String): ResolvedStream? {
        val (code, html) = fetchText(vUrl, mapOf("Referer" to "https://lamovie.org/"))
        if (code !in 200..399 || html.isBlank()) return null

        val fields = parseHiddenInputs(html)
        if (fields.any { it.first == "pg_challenge" }) {
            val formAction = Regex("""<form\b[^>]*\baction=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
                ?.let { runCatching { URI(vUrl).resolve(decodeEntities(it)).toString() }.getOrNull() }
                ?: vUrl
            val encodedBody = fields.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            val (pCode, pBody) = postForm(
                formAction,
                mapOf("Referer" to "https://lamovie.org/", "Origin" to "https://vimeos.net"),
                encodedBody
            )
            if (pCode in 200..399 && pBody.isNotBlank()) {
                val grant = extractPlaybackGrant(pBody)
                if (grant != null) {
                    val grantSubs = extractSubtitleTracksFromScript(pBody, vUrl)
                    return ResolvedStream(
                        url = grant.first,
                        headers = mapOf(
                            "Referer" to "https://vimeos.net/",
                            "User-Agent" to USER_AGENT,
                            "X-XVS-Playback" to grant.second
                        ),
                        mimeType = "application/x-mpegurl",
                        subtitles = grantSubs,
                        sourceLabel = "HD"
                    )
                }
            }
        }

        val unpacked = unpackDeanEdwards(html) ?: html
        val m3u8 = Regex("""file\s*:\s*["'](https?://[^"']+\.m3u8[^"']*)["']""").find(unpacked)?.groupValues?.getOrNull(1)
            ?: Regex("""["'](https?://[^"'\s]+\.m3u8[^"'\s]*)["']""").find(unpacked)?.groupValues?.getOrNull(1)
            ?: return null
        val subs = extractSubtitleTracksFromScript(unpacked, vUrl)
        return ResolvedStream(
            url = m3u8,
            headers = mapOf("Referer" to "https://vimeos.net/", "User-Agent" to USER_AGENT),
            mimeType = "application/x-mpegurl",
            subtitles = subs,
            sourceLabel = "HD"
        )
    }

    private fun extractSubtitleTracksFromScript(script: String, baseUrl: String): List<SubtitleTrackInfo> {
        val subs = mutableListOf<SubtitleTrackInfo>()
        val normalizedScript = decodeEntities(script.replace("""\/""", "/"))

        fun resolveUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrElse { trimmed }
        }

        fun mapLanguageLabel(rawLabel: String): String {
            val label = rawLabel.trim()
            return when {
                label.contains("span", true) || label.contains("español", true) ||
                    label.contains("espanol", true) || label.equals("es", true) ||
                    label.startsWith("es-", true) || label.contains("latino", true) -> "Español"
                label.contains("eng", true) || label.contains("ingl", true) ||
                    label.equals("en", true) || label.startsWith("en-", true) -> "Inglés"
                label.contains("port", true) || label.equals("pt", true) -> "Portugués"
                label.contains("fren", true) || label.contains("franc", true) || label.equals("fr", true) -> "Francés"
                label.isNotEmpty() -> label
                else -> "Español"
            }
        }

        val urlPattern = Regex(
            """["']?(?:file|src|url)["']?\s*:\s*["']([^"']+\.(?:vtt|srt|ass|ssa|ttml)(?:\?[^"']*)?)["']""",
            RegexOption.IGNORE_CASE
        )
        val labelPattern = Regex(
            """["']?(?:label|srclang|lang|language|title)["']?\s*:\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val kindPattern = Regex(
            """["']?kind["']?\s*:\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )

        // 1. Parse JS/JSON track object literals regardless of key order
        val blockRe = Regex("""\{[^{}]{10,700}\}""")
        for (blockMatch in blockRe.findAll(normalizedScript)) {
            val block = blockMatch.value
            val kind = kindPattern.find(block)?.groupValues?.getOrNull(1)?.trim()?.lowercase().orEmpty()
            if (kind == "thumbnails" || kind == "chapters" || kind == "metadata") continue
            val rawUrl = urlPattern.find(block)?.groupValues?.getOrNull(1) ?: continue
            val url = resolveUrl(rawUrl)
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) continue
            val rawLabel = labelPattern.find(block)?.groupValues?.getOrNull(1).orEmpty()
            val fmt = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "vtt").lowercase()
            subs += SubtitleTrackInfo(language = mapLanguageLabel(rawLabel), url = url, format = fmt)
        }

        // 2. Parse HTML <track ...> elements
        val trackTagRe = Regex("""<track\b([^>]*)>""", RegexOption.IGNORE_CASE)
        val srcAttrRe = Regex("""\bsrc=["']([^"']+\.(?:vtt|srt|ass|ssa|ttml)(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE)
        val labelAttrRe = Regex("""\b(?:label|srclang)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val kindAttrRe = Regex("""\bkind=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        for (tagMatch in trackTagRe.findAll(normalizedScript)) {
            val attrs = tagMatch.groupValues[1]
            val kind = kindAttrRe.find(attrs)?.groupValues?.getOrNull(1)?.trim()?.lowercase().orEmpty()
            if (kind == "thumbnails" || kind == "chapters" || kind == "metadata") continue
            val rawUrl = srcAttrRe.find(attrs)?.groupValues?.getOrNull(1) ?: continue
            val url = resolveUrl(rawUrl)
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) continue
            val rawLabel = labelAttrRe.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
            val fmt = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "vtt").lowercase()
            subs += SubtitleTrackInfo(language = mapLanguageLabel(rawLabel), url = url, format = fmt)
        }

        return subs.distinctBy { it.url }.take(10)
    }

    private fun parseId(rawId: String): Pair<String, String> {
        var s = rawId
        if (s.startsWith("mz_")) s = s.removePrefix("mz_")
        val parts = s.split('_')
        return if (parts.size >= 2) {
            parts[0] to parts.drop(1).joinToString("_")
        } else {
            "movies" to s
        }
    }

    private fun resolveImageUrl(img: String): String {
        val trimmed = img.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.startsWith("/") -> "$UPLOADS_BASE$trimmed"
            else -> "$UPLOADS_BASE/$trimmed"
        }
    }

    private fun toCatalogItem(post: JSONObject, fallbackCat: String, fallbackRow: String): MediaItem? {
        val rawId = post.optString("_id", "").trim()
        if (rawId.isEmpty()) return null
        val rawPostType = post.optString("type", "").trim().lowercase()
        val isExplicitMovieType = rawPostType in setOf("movie", "movies", "film")
        val isExplicitSeriesType = rawPostType in setOf(
            "tvshows", "tvshow", "tv", "series", "serie",
            "novels", "novela", "wwe", "collections", "miniseries", "mini-series"
        )
        val rawTitle = post.optString("title", "").ifBlank { post.optString("original_title", "") }.trim()
        if (rawTitle.isEmpty()) return null
        val title = M3uAndCatalogParser.cleanVodProgramTitle(rawTitle)
        if (M3uAndCatalogParser.isProhibitedAdultEntry(title, rawPostType, fallbackRow)) {
            return null
        }

        val hasSeasonsField = (post.optJSONArray("seasons")?.length() ?: 0) > 0 ||
            (post.optJSONArray("episodes")?.length() ?: 0) > 0 ||
            post.optInt("seasons_count", 0) > 0 ||
            post.optInt("episodes_count", 0) > 0 ||
            post.optInt("season_number", 0) > 0
        val hasTitleMarker = M3uAndCatalogParser.hasExplicitSeasonOrEpisodeMarker(rawTitle)
        val isSeries = when {
            isExplicitSeriesType -> true
            rawPostType == "animes" -> fallbackCat != "movies"
            isExplicitMovieType -> hasSeasonsField || hasTitleMarker
            fallbackCat == "series" -> true
            else -> hasSeasonsField || hasTitleMarker
        }
        val normalizedIdType = rawPostType.ifBlank { if (isSeries) "tvshows" else "movies" }
        val id = "mz_${normalizedIdType}_$rawId"

        val relDate = post.optString("release_date", "")
        val year = relDate.take(4).toIntOrNull()?.takeIf { it in 1900..2100 }
            ?: Regex("""\((\d{4})\)""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("""(202[4-7])""").find(fallbackRow)?.value?.toIntOrNull()
            ?: 0
        val releaseDateMs = M3uAndCatalogParser.parseCatalogDateMs(relDate)
        val catalogPublishedAtMs = listOf(
            post.optString("date", ""),
            post.optString("date_gmt", ""),
            post.optString("modified", "")
        ).firstNotNullOfOrNull { raw ->
            M3uAndCatalogParser.parseCatalogDateMs(raw).takeIf { it > 0L }
        } ?: 0L

        var poster = ""
        var backdrop = ""
        val imagesArr = post.optJSONArray("images")
        val imagesObj = post.optJSONObject("images")
        if (imagesArr != null && imagesArr.length() > 0) {
            val first = imagesArr.optJSONObject(0)
            if (first != null) {
                poster = resolveImageUrl(first.optString("poster", ""))
                backdrop = resolveImageUrl(first.optString("backdrop", ""))
            }
        } else if (imagesObj != null) {
            poster = resolveImageUrl(imagesObj.optString("poster", ""))
            backdrop = resolveImageUrl(imagesObj.optString("backdrop", ""))
        }
        if (poster.isEmpty()) {
            val galleries = post.optJSONArray("galleries")
            val firstG = galleries?.optString(0, "")?.trim()?.lineSequence()?.firstOrNull().orEmpty()
            if (firstG.isNotEmpty()) {
                poster = if (firstG.startsWith("http")) firstG else "https://image.tmdb.org/t/p/w500$firstG"
            }
        }

        val rating = post.optDouble("rating", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
            ?: post.optDouble("community_rating", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
            ?: 7.5
        val rawRuntime = post.optDouble("runtime", 95.0)
        val runtime = (if (rawRuntime.isFinite()) rawRuntime.toInt() else 95).coerceAtLeast(1)

        val parsedGenres = buildList {
            val gArr = post.optJSONArray("genres") ?: post.optJSONArray("categories")
            if (gArr != null) {
                for (idx in 0 until gArr.length()) {
                    val elem = gArr.opt(idx)
                    val gName = when (elem) {
                        is JSONObject -> elem.optString("name").ifBlank { elem.optString("title") }
                        else -> elem?.toString().orEmpty()
                    }.trim()
                    val clean = M3uAndCatalogParser.sanitizeProviderText(gName, "")
                    if (clean.isNotEmpty()) add(clean)
                }
            } else {
                val rawG = post.optString("genres", "").ifBlank { post.optString("genre", "") }
                rawG.split(',').map { M3uAndCatalogParser.sanitizeProviderText(it, "") }
                    .filter { it.isNotEmpty() }
                    .forEach { add(it) }
            }
        }.distinct().ifEmpty { listOf(if (isSeries) "Serie" else "Cine") }

        val sections = buildSet {
            when (fallbackCat) {
                "series" -> add(if (isSeries) HomeTab.SERIES else HomeTab.MOVIES)
                "anime" -> add(HomeTab.ANIME)
                "kids" -> add(HomeTab.KIDS)
                "featured" -> {
                    add(HomeTab.FEATURED)
                    add(if (isSeries) HomeTab.SERIES else HomeTab.MOVIES)
                }
                else -> add(if (isSeries) HomeTab.SERIES else HomeTab.MOVIES)
            }
            if (rawPostType == "novels" || rawPostType == "novela") {
                add(HomeTab.NOVELAS)
            }
        }
        val kind = when {
            fallbackCat == "anime" || rawPostType == "animes" -> MediaKind.ANIME
            fallbackCat == "kids" -> MediaKind.KIDS
            rawPostType == "novels" || rawPostType == "novela" -> MediaKind.NOVELA
            isSeries -> MediaKind.SERIES
            else -> MediaKind.MOVIE
        }

        val country = buildList {
            for (cKey in listOf("production_countries", "countries", "origin_country")) {
                val arr = post.optJSONArray(cKey)
                if (arr != null) {
                    for (idx in 0 until arr.length()) {
                        val elem = arr.opt(idx)
                        val name = when (elem) {
                            is JSONObject -> elem.optString("name").ifBlank { elem.optString("iso_3166_1") }
                            else -> elem?.toString().orEmpty()
                        }.trim()
                        if (name.isNotEmpty()) add(name)
                    }
                }
            }
            for (sKey in listOf("country", "area", "areaName")) {
                val raw = post.optString(sKey, "").trim()
                if (raw.isNotEmpty() && !raw.equals("null", true)) add(raw)
            }
        }.let { parts ->
            M3uAndCatalogParser.normalizeCountryName(parts.joinToString(", "))
                .ifEmpty { M3uAndCatalogParser.inferCountryFromHint(fallbackRow, parsedGenres) }
        }

        return M3uAndCatalogParser.ensureConsistentMediaClassification(
            MediaItem(
                id = id,
                title = title,
                year = year,
                rating = rating,
                durationMinutes = runtime,
                kind = kind,
                sections = sections,
                railName = fallbackRow,
                genres = parsedGenres,
                director = "Mi TV +",
                cast = emptyList(),
                synopsis = post.optString("overview", "").ifBlank { "Disponible en Mi TV +." },
                posterUrl = poster,
                backdropUrl = backdrop.ifEmpty { poster },
                streamUrl = "",
                is2026Release = year >= 2026,
                portalType = if (isSeries) "teleplay" else "movie",
                isPortal = false,
                isMovieZone = true,
                country = country,
                railNames = listOf(fallbackRow),
                releaseDateMs = releaseDateMs,
                catalogPublishedAtMs = catalogPublishedAtMs
            )
        )
    }

    private suspend fun fetchJsonCancellable(url: String, fastSearch: Boolean = false): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/json,*/*")
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .build()
        val http = if (fastSearch) searchClient else client
        DnsXResolver.executeCancellable(http, req).use { resp ->
            val code = resp.code
            val body = resp.body?.string().orEmpty()
            if (code !in 200..399) error("Servidor VOD HTTP $code")
            return JSONObject(body)
        }
    }

    private suspend fun fetchJson(url: String): JSONObject {
        val (code, body) = fetchText(url, emptyMap())
        if (code !in 200..399) error("Servidor VOD HTTP $code")
        return JSONObject(body)
    }

    private suspend fun fetchText(url: String, headers: Map<String, String>): Pair<Int, String> {
        currentCoroutineContext().ensureActive()
        val req = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/json,*/*")
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        DnsXResolver.executeCancellable(client, req).use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    private suspend fun postForm(url: String, headers: Map<String, String>, encodedForm: String): Pair<Int, String> {
        currentCoroutineContext().ensureActive()
        val body = encodedForm.toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val req = Request.Builder().url(url).post(body)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/json,*/*")
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        DnsXResolver.executeCancellable(client, req).use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }
}
