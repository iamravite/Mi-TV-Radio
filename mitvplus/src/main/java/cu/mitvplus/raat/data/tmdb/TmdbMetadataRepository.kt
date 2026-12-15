package cu.mitvplus.raat.data.tmdb

import android.util.Log
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.ai.VodSpanishHeuristic
import cu.mitvplus.raat.data.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

data class TmdbSeasonMetadata(
    val seasonNumber: Int,
    val title: String = "",
    val synopsis: String = "",
    val year: Int = 0,
    val rating: Double = 0.0,
    val posterUrl: String = ""
)

data class TmdbResolvedMetadata(
    val cacheKey: String,
    val tmdbId: Int,
    val mediaType: String,
    val title: String,
    val originalTitle: String,
    val synopsis: String,
    val rating: Double,
    val voteCount: Int,
    val year: Int,
    val durationMinutes: Int,
    val genres: List<String>,
    val director: String,
    val cast: List<String>,
    val country: String,
    val posterUrl: String,
    val backdropUrl: String,
    val seasonMeta: Map<Int, TmdbSeasonMetadata> = emptyMap(),
    val cachedAtMs: Long = System.currentTimeMillis()
) {
    fun applyToMediaItem(base: MediaItem): MediaItem {
        val nextTitle = title.trim().takeIf { it.isNotEmpty() } ?: base.title
        val nextSynopsis = synopsis.trim().takeIf {
            it.isNotEmpty() && !VodSpanishHeuristic.isPlaceholderSynopsis(it)
        } ?: base.synopsis
        val nextAlias = when {
            originalTitle.isNotBlank() -> originalTitle
            base.alias.isNotBlank() -> base.alias
            !nextTitle.equals(base.title, ignoreCase = true) -> base.title
            else -> ""
        }
        val nextRating = if (voteCount > 0 && rating > 0.0) rating else base.rating
        val nextYear = if (year in 1900..2030) year else base.year
        val nextDuration = if (durationMinutes > 0) durationMinutes else base.durationMinutes
        val nextGenres = if (genres.isNotEmpty()) genres else base.genres
        val nextDirector = director.trim().takeIf { it.isNotEmpty() } ?: base.director
        val nextCast = if (cast.isNotEmpty()) cast else base.cast
        val nextCountry = country.trim().takeIf { it.isNotEmpty() } ?: base.country
        val nextPoster = posterUrl.trim().takeIf { it.isNotEmpty() } ?: base.posterUrl
        val nextBackdrop = backdropUrl.trim().takeIf { it.isNotEmpty() } ?: base.backdropUrl

        val nextSeasons = if (base.seasons.isEmpty() || seasonMeta.isEmpty()) {
            base.seasons
        } else {
            base.seasons.map { season ->
                val sMeta = seasonMeta[season.seasonNumber] ?: return@map season
                season.copy(
                    displayTitle = season.displayTitle.ifBlank {
                        sMeta.title.takeIf { it.isNotBlank() && !it.equals("Temporada ${season.seasonNumber}", true) }
                            ?: nextTitle
                    },
                    synopsis = sMeta.synopsis.takeIf {
                        it.isNotBlank() && !VodSpanishHeuristic.isPlaceholderSynopsis(it)
                    } ?: season.synopsis,
                    year = if (sMeta.year in 1900..2030) sMeta.year else season.year,
                    rating = if (sMeta.rating > 0.0) sMeta.rating else season.rating,
                    posterUrl = sMeta.posterUrl.takeIf { it.isNotBlank() } ?: season.posterUrl,
                    backdropUrl = season.backdropUrl.ifBlank { nextBackdrop },
                    country = season.country.ifBlank { nextCountry },
                    genres = season.genres.ifEmpty { nextGenres },
                    director = season.director.ifBlank { nextDirector },
                    cast = season.cast.ifEmpty { nextCast }
                )
            }
        }

        return base.copy(
            title = nextTitle,
            alias = nextAlias,
            synopsis = nextSynopsis,
            rating = nextRating,
            year = nextYear,
            durationMinutes = nextDuration,
            genres = nextGenres,
            director = nextDirector,
            cast = nextCast,
            country = nextCountry,
            posterUrl = nextPoster,
            backdropUrl = nextBackdrop,
            seasons = nextSeasons
        )
    }
}

class TmdbMetadataRepository(
    private val filesDir: File?,
    private val apiKeyProvider: () -> String = { BuildConfig.TMDB_API_KEY },
    httpClient: OkHttpClient? = null
) {
    companion object {
        private const val TAG = "TmdbMetadataRepo"
        private const val BASE_API = "https://api.themoviedb.org/3"
        private const val IMG_POSTER_BASE = "https://image.tmdb.org/t/p/w500"
        private const val IMG_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280"
        private const val CACHE_FILE_NAME = "tmdb_metadata_cache_v1.json"
        private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        private const val NEGATIVE_TTL_MS = 30L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 1500
        private const val PLACEHOLDER_KEY = "TMDB_API_KEY_DEFAULT_VALUE"
        private const val MIN_MATCH_SCORE = 66.0

        private val TRAILING_TAGS_REGEX = Regex(
            """(\[[^\]]*]|\((?:19|20)\d{2}\)|\b(?:4k|uhd|fhd|hd|1080p|720p|latino|lat|sub|subtitulada|castellano|dual|espa[ñn]ol|es)\b|\b(?:temporada|season)\s*\d+\b|\bs\d{1,2}(?:e\d{1,2})?\b)""",
            RegexOption.IGNORE_CASE
        )
        private val EXTRACT_YEAR_REGEX = Regex("""\b((?:19|20)\d{2})\b""")
        private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val LEADING_ARTICLES = setOf("the", "a", "an", "el", "la", "los", "las", "un", "una")
    }

    private val client: OkHttpClient = httpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private val memoryCache = ConcurrentHashMap<String, TmdbResolvedMetadata>()
    private val negativeCache = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<TmdbResolvedMetadata?>>()
    private val diskMutex = Mutex()
    private val apiSemaphore = Semaphore(4)

    @Volatile
    private var diskLoaded = false

    fun hasConfiguredApiKey(): Boolean {
        val key = apiKeyProvider().trim()
        return key.isNotEmpty() && !key.equals(PLACEHOLDER_KEY, ignoreCase = true)
    }

    private fun ensureDiskCacheLoadedSync() {
        if (diskLoaded) return
        synchronized(this) {
            if (diskLoaded) return
            diskLoaded = true
            val dir = filesDir ?: return
            runCatching {
                val file = File(dir, CACHE_FILE_NAME)
                if (!file.exists()) return@runCatching
                val now = System.currentTimeMillis()
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val parsed = deserializeEntry(obj) ?: continue
                    if (now - parsed.cachedAtMs <= CACHE_TTL_MS) {
                        memoryCache[parsed.cacheKey] = parsed
                    }
                }
            }
        }
    }

    fun peekCached(mediaId: String): TmdbResolvedMetadata? {
        ensureDiskCacheLoadedSync()
        val entry = memoryCache[mediaId] ?: return null
        return if (System.currentTimeMillis() - entry.cachedAtMs <= CACHE_TTL_MS) entry else null
    }

    fun applyCachedToMediaItem(item: MediaItem): MediaItem {
        val cached = peekCached(item.id) ?: return item
        return cached.applyToMediaItem(item)
    }

    fun wasCheckedRecently(item: MediaItem, selectedSeasonNumber: Int? = null): Boolean {
        ensureDiskCacheLoadedSync()
        val now = System.currentTimeMillis()
        val existing = memoryCache[item.id]?.takeIf { now - it.cachedAtMs <= CACHE_TTL_MS }
        if (existing != null) {
            if (selectedSeasonNumber != null &&
                item.isSeriesLike &&
                existing.mediaType == "tv" &&
                selectedSeasonNumber !in existing.seasonMeta
            ) {
                return false
            }
            return true
        }
        val negTs = negativeCache[item.id] ?: return false
        return (now - negTs) < NEGATIVE_TTL_MS
    }

    suspend fun resolveForDetail(
        item: MediaItem,
        selectedSeasonNumber: Int? = null
    ): TmdbResolvedMetadata? {
        ensureDiskCacheLoadedSync()
        val now = System.currentTimeMillis()
        val existing = memoryCache[item.id]?.takeIf { now - it.cachedAtMs <= CACHE_TTL_MS }
        val needsSeasonFetch = selectedSeasonNumber != null &&
            item.isSeriesLike &&
            existing != null &&
            existing.mediaType == "tv" &&
            selectedSeasonNumber !in existing.seasonMeta

        if (existing != null && !needsSeasonFetch) {
            return existing
        }

        val negTs = negativeCache[item.id]
        if (existing == null && negTs != null && (now - negTs) < NEGATIVE_TTL_MS) {
            return null
        }

        if (!hasConfiguredApiKey()) {
            return existing
        }

        val flightKey = if (selectedSeasonNumber != null) "${item.id}#s$selectedSeasonNumber" else item.id
        var leaderDeferred: CompletableDeferred<TmdbResolvedMetadata?>? = null
        val activeDeferred = inFlight[flightKey] ?: run {
            val created = CompletableDeferred<TmdbResolvedMetadata?>()
            val prev = inFlight.putIfAbsent(flightKey, created)
            if (prev == null) {
                leaderDeferred = created
                created
            } else {
                prev
            }
        }
        if (leaderDeferred == null) {
            return activeDeferred.await()
        }

        return try {
            val resolved = withContext(Dispatchers.IO) {
                if (existing != null && needsSeasonFetch && selectedSeasonNumber != null) {
                    val seasonMeta = fetchSeasonMeta(existing.tmdbId, selectedSeasonNumber)
                    val updated = existing.copy(
                        seasonMeta = existing.seasonMeta + (selectedSeasonNumber to seasonMeta),
                        cachedAtMs = System.currentTimeMillis()
                    )
                    memoryCache[item.id] = updated
                    persistCacheAsync()
                    updated
                } else {
                    fetchAndResolveFromTmdb(item, selectedSeasonNumber)
                }
            }
            if (resolved == null && existing == null) {
                negativeCache[item.id] = System.currentTimeMillis()
            } else if (resolved != null) {
                negativeCache.remove(item.id)
                memoryCache[item.id] = resolved
                persistCacheAsync()
            }
            leaderDeferred!!.complete(resolved ?: existing)
            resolved ?: existing
        } catch (ce: CancellationException) {
            leaderDeferred!!.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "TMDb lookup failed for ${item.title}: ${t.message}")
            leaderDeferred!!.complete(existing)
            existing
        } finally {
            inFlight.remove(flightKey, leaderDeferred)
        }
    }

    private suspend fun fetchAndResolveFromTmdb(
        item: MediaItem,
        selectedSeasonNumber: Int?
    ): TmdbResolvedMetadata? {
        val candidateMatch = findBestCandidate(item) ?: return null
        val (tmdbId, mediaType) = candidateMatch

        val mxDetail = executeTmdbGet("/$mediaType/$tmdbId?language=es-MX&append_to_response=credits")
            ?: return null

        val rawTitleMx = extractTitle(mxDetail, mediaType)
        val rawOverviewMx = mxDetail.optString("overview", "").trim()
        val needsEsEsFallback = rawOverviewMx.isBlank() ||
            !VodSpanishHeuristic.isLikelySpanishText(rawOverviewMx, isTitle = false) ||
            rawTitleMx.isBlank() ||
            VodSpanishHeuristic.hasClearForeignSignal(rawTitleMx)

        val esDetail = if (needsEsEsFallback) {
            executeTmdbGet("/$mediaType/$tmdbId?language=es-ES")
        } else {
            null
        }

        val finalTitle = pickBetterSpanishTitle(
            mxTitle = rawTitleMx,
            esTitle = esDetail?.let { extractTitle(it, mediaType) }.orEmpty()
        )
        val finalSynopsis = pickBetterSpanishOverview(
            mxOverview = rawOverviewMx,
            esOverview = esDetail?.optString("overview", "")?.trim().orEmpty()
        )

        val originalTitle = if (mediaType == "tv") {
            mxDetail.optString("original_name", "").trim()
        } else {
            mxDetail.optString("original_title", "").trim()
        }

        val voteAverage = mxDetail.optDouble("vote_average", 0.0)
            .takeIf { it.isFinite() && it > 0.0 }
            ?.let { (it * 10.0).roundToInt() / 10.0 }
            ?: 0.0
        val voteCount = mxDetail.optInt("vote_count", 0).coerceAtLeast(0)

        val dateField = if (mediaType == "tv") "first_air_date" else "release_date"
        val parsedYear = mxDetail.optString(dateField, "").trim()
            .take(4).toIntOrNull()?.takeIf { it in 1900..2030 } ?: 0

        val durationMinutes = if (mediaType == "tv") {
            val epRunTimes = mxDetail.optJSONArray("episode_run_time")
            val firstRt = (0 until (epRunTimes?.length() ?: 0))
                .map { epRunTimes?.optInt(it, 0) ?: 0 }
                .firstOrNull { it in 5..360 }
            firstRt ?: mxDetail.optJSONObject("last_episode_to_air")?.optInt("runtime", 0)
                ?.takeIf { it in 5..360 } ?: 0
        } else {
            mxDetail.optInt("runtime", 0).takeIf { it in 5..500 } ?: 0
        }

        val genres = buildList {
            val gArr = mxDetail.optJSONArray("genres")
            if (gArr != null) {
                for (i in 0 until gArr.length()) {
                    val gName = gArr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                    if (gName.isNotEmpty()) add(gName)
                }
            }
        }

        val credits = mxDetail.optJSONObject("credits")
        val director = extractDirector(mxDetail, credits, mediaType)
        val cast = extractCast(credits)
        val country = extractCountries(mxDetail)

        val posterPath = mxDetail.optString("poster_path", "").trim()
        val backdropPath = mxDetail.optString("backdrop_path", "").trim()
        val posterUrl = if (posterPath.startsWith("/")) "$IMG_POSTER_BASE$posterPath" else ""
        val backdropUrl = if (backdropPath.startsWith("/")) "$IMG_BACKDROP_BASE$backdropPath" else ""

        val seasonMap = if (mediaType == "tv" && selectedSeasonNumber != null) {
            val sMeta = fetchSeasonMeta(tmdbId, selectedSeasonNumber)
            mapOf(selectedSeasonNumber to sMeta)
        } else {
            emptyMap()
        }

        return TmdbResolvedMetadata(
            cacheKey = item.id,
            tmdbId = tmdbId,
            mediaType = mediaType,
            title = finalTitle,
            originalTitle = originalTitle,
            synopsis = finalSynopsis,
            rating = if (voteCount > 0) voteAverage else 0.0,
            voteCount = voteCount,
            year = parsedYear,
            durationMinutes = durationMinutes,
            genres = genres,
            director = director,
            cast = cast,
            country = country,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            seasonMeta = seasonMap
        )
    }

    private suspend fun fetchSeasonMeta(tmdbId: Int, seasonNumber: Int): TmdbSeasonMetadata {
        val mxSeason = executeTmdbGet("/tv/$tmdbId/season/$seasonNumber?language=es-MX")
            ?: return TmdbSeasonMetadata(seasonNumber = seasonNumber)
        val mxOverview = mxSeason.optString("overview", "").trim()
        val mxName = mxSeason.optString("name", "").trim()
        val needFallback = mxOverview.isBlank() ||
            !VodSpanishHeuristic.isLikelySpanishText(mxOverview, isTitle = false)
        val esSeason = if (needFallback) {
            executeTmdbGet("/tv/$tmdbId/season/$seasonNumber?language=es-ES")
        } else {
            null
        }
        val finalOverview = pickBetterSpanishOverview(
            mxOverview = mxOverview,
            esOverview = esSeason?.optString("overview", "")?.trim().orEmpty()
        )
        val finalName = pickBetterSpanishTitle(
            mxTitle = mxName,
            esTitle = esSeason?.optString("name", "")?.trim().orEmpty()
        )
        val year = mxSeason.optString("air_date", "").trim()
            .take(4).toIntOrNull()?.takeIf { it in 1900..2030 } ?: 0
        val rating = mxSeason.optDouble("vote_average", 0.0)
            .takeIf { it.isFinite() && it > 0.0 }
            ?.let { (it * 10.0).roundToInt() / 10.0 } ?: 0.0
        val posterPath = mxSeason.optString("poster_path", "").trim()
        val posterUrl = if (posterPath.startsWith("/")) "$IMG_POSTER_BASE$posterPath" else ""
        return TmdbSeasonMetadata(
            seasonNumber = seasonNumber,
            title = finalName,
            synopsis = finalOverview,
            year = year,
            rating = rating,
            posterUrl = posterUrl
        )
    }

    private suspend fun findBestCandidate(item: MediaItem): Pair<Int, String>? {
        val rawQueries = listOf(item.alias, item.title)
            .map { cleanSearchTitle(it) }
            .filter { it.length >= 2 }
            .distinct()
        if (rawQueries.isEmpty()) return null

        val refStrings = rawQueries.map { normalizeForMatch(it) }.filter { it.length >= 2 }.distinct()
        val preferredType = if (item.isSeriesLike) "tv" else "movie"
        val extractedTitleYear = listOf(item.alias, item.title)
            .firstNotNullOfOrNull { EXTRACT_YEAR_REGEX.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?.takeIf { it in 1900..2030 }
        val refYear = extractedTitleYear ?: item.year.takeIf { it in 1900..2030 } ?: 0
        val yearMayBeDefaultPortal = extractedTitleYear == null && item.isPortal && (refYear == 2025 || refYear == 2026)

        var bestMatch: Pair<Int, String>? = null
        var bestScore = Double.NEGATIVE_INFINITY

        suspend fun evaluateEndpoint(endpoint: String, fixedType: String?) {
            for (query in rawQueries) {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val json = executeTmdbGet("$endpoint?query=$encoded&include_adult=false&language=es-MX")
                    ?: continue
                val results = json.optJSONArray("results") ?: continue
                for (i in 0 until minOf(results.length(), 12)) {
                    val obj = results.optJSONObject(i) ?: continue
                    val id = obj.optInt("id", 0)
                    if (id <= 0) continue
                    val type = fixedType ?: obj.optString("media_type", "").trim()
                    if (type != "movie" && type != "tv") continue

                    val names = listOf(
                        obj.optString("title", ""),
                        obj.optString("original_title", ""),
                        obj.optString("name", ""),
                        obj.optString("original_name", "")
                    ).map { normalizeForMatch(cleanSearchTitle(it)) }
                        .filter { it.isNotEmpty() }
                        .distinct()
                    if (names.isEmpty()) continue

                    val sim = names.maxOf { cand ->
                        refStrings.maxOf { ref -> computeTitleSimilarity(cand, ref) }
                    }
                    if (sim < 0.65) continue

                    val candYearStr = obj.optString("release_date", "")
                        .ifBlank { obj.optString("first_air_date", "") }
                    val candYear = candYearStr.take(4).toIntOrNull()?.takeIf { it in 1900..2030 } ?: 0

                    if (refYear > 0 && candYear > 0 && !yearMayBeDefaultPortal) {
                        val diff = abs(candYear - refYear)
                        if (diff >= 10 && sim < 0.90) continue
                    }

                    var score = sim * 100.0
                    score += if (type == preferredType) 25.0 else -12.0

                    if (refYear > 0 && candYear > 0) {
                        val diff = abs(candYear - refYear)
                        score += when {
                            diff <= 1 -> 18.0
                            diff == 2 -> 6.0
                            yearMayBeDefaultPortal && sim >= 0.92 -> -4.0
                            diff >= 12 -> -35.0
                            diff >= 5 -> -18.0
                            else -> -6.0
                        }
                    }

                    if (obj.optInt("vote_count", 0) >= 10) score += 3.0
                    if (obj.optString("backdrop_path", "").startsWith("/")) score += 3.0

                    if (score > bestScore) {
                        bestScore = score
                        bestMatch = id to type
                    }
                }
                if (bestScore >= 125.0) return
            }
        }

        evaluateEndpoint("/search/$preferredType", preferredType)
        if (bestScore < MIN_MATCH_SCORE) {
            evaluateEndpoint("/search/multi", null)
        }

        return if (bestScore >= MIN_MATCH_SCORE) bestMatch else null
    }

    private suspend fun executeTmdbGet(pathAndQuery: String): JSONObject? {
        val rawKey = apiKeyProvider().trim()
        if (rawKey.isEmpty() || rawKey.equals(PLACEHOLDER_KEY, ignoreCase = true)) return null

        val isBearerToken = rawKey.startsWith("eyJ") && rawKey.contains('.')
        val separator = if ('?' in pathAndQuery) "&" else "?"
        val url = if (isBearerToken) {
            "$BASE_API$pathAndQuery"
        } else {
            val encodedKey = URLEncoder.encode(rawKey, "UTF-8")
            "$BASE_API$pathAndQuery${separator}api_key=$encodedKey"
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
        if (isBearerToken) {
            reqBuilder.header("Authorization", "Bearer $rawKey")
        }

        return apiSemaphore.withPermit {
            try {
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        if (resp.code == 401 || resp.code == 403) {
                            Log.w(TAG, "TMDb auth error HTTP ${resp.code}; verify TMDB_API_KEY")
                        }
                        return@use null
                    }
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) null else JSONObject(body)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "TMDb request error ($pathAndQuery): ${t.message}")
                null
            }
        }
    }

    private fun extractTitle(obj: JSONObject, mediaType: String): String {
        val primary = if (mediaType == "tv") {
            obj.optString("name", "").trim()
        } else {
            obj.optString("title", "").trim()
        }
        return primary.ifBlank {
            if (mediaType == "tv") obj.optString("original_name", "").trim()
            else obj.optString("original_title", "").trim()
        }
    }

    private fun pickBetterSpanishTitle(mxTitle: String, esTitle: String): String {
        if (mxTitle.isBlank()) return esTitle
        if (esTitle.isBlank()) return mxTitle
        val mxForeign = VodSpanishHeuristic.hasClearForeignSignal(mxTitle)
        val esForeign = VodSpanishHeuristic.hasClearForeignSignal(esTitle)
        val mxSpanish = VodSpanishHeuristic.isLikelySpanishText(mxTitle, isTitle = true)
        val esSpanish = VodSpanishHeuristic.isLikelySpanishText(esTitle, isTitle = true)
        return when {
            !mxForeign && mxSpanish -> mxTitle
            mxForeign && !esForeign && esSpanish -> esTitle
            !mxSpanish && esSpanish -> esTitle
            else -> mxTitle
        }
    }

    private fun pickBetterSpanishOverview(mxOverview: String, esOverview: String): String {
        if (mxOverview.isBlank()) return esOverview
        if (esOverview.isBlank()) return mxOverview
        val mxSpanish = VodSpanishHeuristic.isLikelySpanishText(mxOverview, isTitle = false)
        val esSpanish = VodSpanishHeuristic.isLikelySpanishText(esOverview, isTitle = false)
        return when {
            mxSpanish -> mxOverview
            esSpanish -> esOverview
            else -> mxOverview
        }
    }

    private fun extractDirector(obj: JSONObject, credits: JSONObject?, mediaType: String): String {
        val crew = credits?.optJSONArray("crew")
        if (crew != null) {
            val directors = mutableListOf<String>()
            for (i in 0 until crew.length()) {
                val member = crew.optJSONObject(i) ?: continue
                if (member.optString("job", "").equals("Director", ignoreCase = true)) {
                    val name = member.optString("name", "").trim()
                    if (name.isNotEmpty() && name !in directors) directors += name
                }
                if (directors.size >= 2) break
            }
            if (directors.isNotEmpty()) return directors.joinToString(", ")
        }
        if (mediaType == "tv") {
            val creators = obj.optJSONArray("created_by")
            if (creators != null) {
                val names = (0 until minOf(creators.length(), 2))
                    .mapNotNull { creators.optJSONObject(it)?.optString("name", "")?.trim()?.takeIf { n -> n.isNotEmpty() } }
                if (names.isNotEmpty()) return names.joinToString(", ")
            }
        }
        return ""
    }

    private fun extractCast(credits: JSONObject?): List<String> {
        val castArr = credits?.optJSONArray("cast") ?: return emptyList()
        return buildList {
            for (i in 0 until minOf(castArr.length(), 6)) {
                val name = castArr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                if (name.isNotEmpty() && name !in this) add(name)
            }
        }
    }

    private fun extractCountries(obj: JSONObject): String {
        val originArr = obj.optJSONArray("origin_country")
        val isoCodes = mutableListOf<String>()
        if (originArr != null) {
            for (i in 0 until originArr.length()) {
                val code = originArr.optString(i, "").trim().uppercase(Locale.ROOT)
                if (code.length == 2 && code !in isoCodes) isoCodes += code
            }
        }
        if (isoCodes.isEmpty()) {
            val prodCountries = obj.optJSONArray("production_countries")
            if (prodCountries != null) {
                for (i in 0 until prodCountries.length()) {
                    val code = prodCountries.optJSONObject(i)
                        ?.optString("iso_3166_1", "")
                        ?.trim()
                        ?.uppercase(Locale.ROOT)
                        .orEmpty()
                    if (code.length == 2 && code !in isoCodes) isoCodes += code
                }
            }
        }
        return isoCodes.take(2).joinToString(", ")
    }

    private fun cleanSearchTitle(raw: String): String {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""
        cleaned = TRAILING_TAGS_REGEX.replace(cleaned, " ")
        cleaned = cleaned.replace('|', ' ').replace('_', ' ')
        return MULTI_SPACE_REGEX.replace(cleaned, " ").trim(' ', '-', ':', '·')
    }

    private fun normalizeForMatch(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val noDiacritics = decomposed.replace(Regex("""\p{Mn}+"""), "")
        val alnum = NON_ALNUM_REGEX.replace(noDiacritics, " ")
        return MULTI_SPACE_REGEX.replace(alnum, " ").trim()
    }

    private fun stripLeadingArticle(norm: String): String {
        val parts = norm.split(' ').filter { it.isNotEmpty() }
        return if (parts.size >= 2 && parts.first() in LEADING_ARTICLES) {
            parts.drop(1).joinToString(" ")
        } else {
            norm
        }
    }

    private fun computeTitleSimilarity(candidateNorm: String, referenceNorm: String): Double {
        if (candidateNorm == referenceNorm) return 1.0
        val cNoArt = stripLeadingArticle(candidateNorm)
        val rNoArt = stripLeadingArticle(referenceNorm)
        if (cNoArt.isNotEmpty() && cNoArt == rNoArt) return 0.96

        val shorter = minOf(cNoArt.length, rNoArt.length)
        val longer = maxOf(cNoArt.length, rNoArt.length)
        if (shorter >= 4 && (rNoArt.startsWith(cNoArt) || cNoArt.startsWith(rNoArt))) {
            val ratio = shorter.toDouble() / longer.toDouble()
            if (ratio >= 0.65) return 0.72 + (ratio * 0.20)
        }

        val cTokens = cNoArt.split(' ').filter { it.isNotEmpty() }.toSet()
        val rTokens = rNoArt.split(' ').filter { it.isNotEmpty() }.toSet()
        if (cTokens.isEmpty() || rTokens.isEmpty()) return 0.0

        val intersection = cTokens.intersect(rTokens).size
        if (intersection == 0) return 0.0
        val union = cTokens.union(rTokens).size
        val jaccard = intersection.toDouble() / union.toDouble()
        val containment = intersection.toDouble() / minOf(cTokens.size, rTokens.size).toDouble()
        return when {
            jaccard >= 0.6 -> 0.55 + jaccard * 0.35
            containment >= 0.85 && maxOf(cTokens.size, rTokens.size) <= minOf(cTokens.size, rTokens.size) + 2 -> 0.65
            else -> 0.0
        }
    }

    private suspend fun persistCacheAsync() {
        val dir = filesDir ?: return
        diskMutex.withLock {
            runCatching {
                val snapshot = memoryCache.values
                    .sortedByDescending { it.cachedAtMs }
                    .take(MAX_CACHE_ENTRIES)
                val arr = JSONArray()
                snapshot.forEach { entry -> arr.put(serializeEntry(entry)) }
                val tmp = File(dir, "$CACHE_FILE_NAME.tmp")
                tmp.writeText(arr.toString())
                val dst = File(dir, CACHE_FILE_NAME)
                if (!tmp.renameTo(dst)) {
                    dst.writeText(arr.toString())
                    tmp.delete()
                }
            }
        }
    }

    private fun serializeEntry(entry: TmdbResolvedMetadata): JSONObject {
        return JSONObject().apply {
            put("cacheKey", entry.cacheKey)
            put("tmdbId", entry.tmdbId)
            put("mediaType", entry.mediaType)
            put("title", entry.title)
            put("originalTitle", entry.originalTitle)
            put("synopsis", entry.synopsis)
            put("rating", entry.rating)
            put("voteCount", entry.voteCount)
            put("year", entry.year)
            put("durationMinutes", entry.durationMinutes)
            put("genres", JSONArray(entry.genres))
            put("director", entry.director)
            put("cast", JSONArray(entry.cast))
            put("country", entry.country)
            put("posterUrl", entry.posterUrl)
            put("backdropUrl", entry.backdropUrl)
            put("cachedAtMs", entry.cachedAtMs)
            val seasonsObj = JSONObject()
            entry.seasonMeta.forEach { (num, sm) ->
                seasonsObj.put(num.toString(), JSONObject().apply {
                    put("seasonNumber", sm.seasonNumber)
                    put("title", sm.title)
                    put("synopsis", sm.synopsis)
                    put("year", sm.year)
                    put("rating", sm.rating)
                    put("posterUrl", sm.posterUrl)
                })
            }
            put("seasons", seasonsObj)
        }
    }

    private fun deserializeEntry(obj: JSONObject): TmdbResolvedMetadata? {
        val cacheKey = obj.optString("cacheKey", "").trim()
        val tmdbId = obj.optInt("tmdbId", 0)
        val mediaType = obj.optString("mediaType", "").trim()
        if (cacheKey.isEmpty() || tmdbId <= 0 || mediaType.isEmpty()) return null

        fun readStrList(arr: JSONArray?): List<String> = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "").trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }

        val seasonMap = mutableMapOf<Int, TmdbSeasonMetadata>()
        val seasonsObj = obj.optJSONObject("seasons")
        if (seasonsObj != null) {
            val keys = seasonsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val num = k.toIntOrNull() ?: continue
                val sObj = seasonsObj.optJSONObject(k) ?: continue
                seasonMap[num] = TmdbSeasonMetadata(
                    seasonNumber = sObj.optInt("seasonNumber", num),
                    title = sObj.optString("title", ""),
                    synopsis = sObj.optString("synopsis", ""),
                    year = sObj.optInt("year", 0),
                    rating = sObj.optDouble("rating", 0.0),
                    posterUrl = sObj.optString("posterUrl", "")
                )
            }
        }

        return TmdbResolvedMetadata(
            cacheKey = cacheKey,
            tmdbId = tmdbId,
            mediaType = mediaType,
            title = obj.optString("title", ""),
            originalTitle = obj.optString("originalTitle", ""),
            synopsis = obj.optString("synopsis", ""),
            rating = obj.optDouble("rating", 0.0),
            voteCount = obj.optInt("voteCount", 0),
            year = obj.optInt("year", 0),
            durationMinutes = obj.optInt("durationMinutes", 0),
            genres = readStrList(obj.optJSONArray("genres")),
            director = obj.optString("director", ""),
            cast = readStrList(obj.optJSONArray("cast")),
            country = obj.optString("country", ""),
            posterUrl = obj.optString("posterUrl", ""),
            backdropUrl = obj.optString("backdropUrl", ""),
            seasonMeta = seasonMap,
            cachedAtMs = obj.optLong("cachedAtMs", 0L)
        )
    }
}
