package cu.mitvplus.raat.data.tmdb

import android.util.Log
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.ai.VodSpanishHeuristic
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.portal.DnsXResolver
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
import kotlin.math.abs
import kotlin.math.roundToInt

data class TmdbSeasonMetadata(
    val seasonNumber: Int,
    val title: String = "",
    val synopsis: String = "",
    val hasSpanishSynopsis: Boolean = false,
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
    val hasSpanishTitle: Boolean = false,
    val hasSpanishSynopsis: Boolean = false,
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
    val ambientBackdropUrl: String = "",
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
        val nextAmbient = ambientBackdropUrl.trim().takeIf { it.isNotEmpty() }
            ?: nextPoster.takeIf { it.isNotEmpty() && !it.equals(nextBackdrop, ignoreCase = true) }
            ?: base.ambientBackdropUrl

        val nextSeasons = if (base.seasons.isEmpty() || seasonMeta.isEmpty()) {
            base.seasons
        } else {
            base.seasons.map { season ->
                val sMeta = seasonMeta[season.seasonNumber] ?: return@map season
                season.copy(
                    // Keep season.displayTitle blank unless it already had a non-generic custom title,
                    // so DetailScreen renders the localized series title instead of "Season 1".
                    displayTitle = season.displayTitle.takeIf {
                        it.isNotBlank() && !isGenericSeasonLabel(it)
                    }.orEmpty(),
                    synopsis = sMeta.synopsis.takeIf {
                        it.isNotBlank() && !VodSpanishHeuristic.isPlaceholderSynopsis(it)
                    } ?: season.synopsis,
                    year = if (sMeta.year in 1900..2030) sMeta.year else season.year,
                    rating = if (sMeta.rating > 0.0) sMeta.rating else season.rating,
                    posterUrl = sMeta.posterUrl.takeIf { it.isNotBlank() } ?: season.posterUrl,
                    backdropUrl = season.backdropUrl.ifBlank { nextBackdrop },
                    ambientBackdropUrl = season.ambientBackdropUrl.ifBlank { nextAmbient },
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
            ambientBackdropUrl = nextAmbient,
            seasons = nextSeasons
        )
    }

    companion object {
        private val GENERIC_SEASON_REGEX = Regex(
            """^(?:temporada|season|miniserie|miniseries|libro|book|parte|part)\s*\d*$""",
            RegexOption.IGNORE_CASE
        )

        fun isGenericSeasonLabel(label: String): Boolean {
            val clean = label.trim()
            return clean.isEmpty() || GENERIC_SEASON_REGEX.matches(clean)
        }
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
        private const val IMG_POSTER_BASE = "https://image.tmdb.org/t/p/w342"
        private const val IMG_POSTER_AMBIENT_BASE = "https://image.tmdb.org/t/p/w500"
        private const val IMG_BACKDROP_PREVIEW_BASE = "https://image.tmdb.org/t/p/w780"
        private const val IMG_BACKDROP_AMBIENT_BASE = "https://image.tmdb.org/t/p/w780"
        private const val CACHE_FILE_NAME = "tmdb_metadata_cache_v4.json"
        private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        private const val NEGATIVE_TTL_MS = 30L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 1500
        private const val PLACEHOLDER_KEY = "TMDB_API_KEY_DEFAULT_VALUE"
        private const val MIN_MATCH_SCORE = 66.0

        private val TRAILING_TAGS_REGEX = Regex(
            """(\[[^\]]*]|\(\s*(?:19|20)\d{2}\s*\)|\(\s*(?:lat|latino|esp|espa[ñn]ol|sub|subtitulada|cast|castellano|dual|vose|multi|eng|en|es)\s*\)|\b(?:4k|uhd|fhd|hd|1080p|720p|latino|lat|subtitulada|castellano|dual|espa[ñn]ol|vose)\b|\b(?:temporada|season)\s*\d+\b|\bs\d{1,2}(?:e\d{1,2})?\b)""",
            RegexOption.IGNORE_CASE
        )
        private val EXTRACT_YEAR_REGEX = Regex("""\b((?:19|20)\d{2})\b""")
        private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val LEADING_ARTICLES = setOf("the", "a", "an", "el", "la", "los", "las", "un", "una")
        private val SPANISH_COMMON_WORDS = setOf(
            "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al",
            "en", "con", "por", "para", "sin", "sobre", "entre", "hacia", "hasta", "desde",
            "que", "quien", "cuando", "donde", "como", "mientras", "aunque", "pero", "porque",
            "su", "sus", "se", "le", "les", "lo", "es", "son", "era", "fue", "ha", "han",
            "está", "están", "tiene", "tienen", "puede", "pueden", "todo", "toda", "todos",
            "todas", "muy", "más", "también", "después", "antes", "y", "o", "mi", "tu",
            "nuestro", "nuestra", "nuestros", "nuestras", "vida", "historia", "familia",
            "navidad", "nochebuena", "navideño", "navideña", "navideños", "navideñas",
            "noel", "duende", "cabaña", "posada", "carta", "cartas", "espíritu",
            "amor", "casa", "hogar", "ciudad", "pueblo", "mujer", "hombre", "joven",
            "niño", "niña", "hija", "hijo", "madre", "padre", "amigos", "hermana", "hermano",
            "hermanos", "hermanas", "perro", "perrita", "cachorro", "noche", "día", "días",
            "año", "años", "película", "serie", "temporada", "mundo", "secreto", "regreso",
            "regresa", "descubre", "encuentra", "decide", "intenta", "regalo", "milagro",
            "estrella", "sueño", "sueños", "destino", "víspera", "invierno", "nieve",
            "deseo", "deseos", "bella", "príncipe", "princesa", "rey", "reina", "ángel",
            "boda", "fiesta", "feliz", "dulce", "último", "última", "nuevo", "nueva",
            "tiempo", "verdad", "mágico", "mágica", "corazón", "juntos", "siempre",
            "nunca", "gran", "mejor", "primer", "primera", "viaje", "misterio", "aventuras",
            "leyenda"
        )
        private val ENGLISH_STOPWORDS = setOf(
            "the", "and", "of", "in", "to", "an", "is", "are", "was", "were", "be",
            "been", "being", "with", "for", "from", "into", "by", "on", "at", "that",
            "this", "these", "those", "who", "whom", "whose", "which", "when", "where",
            "while", "after", "before", "about", "against", "between", "through", "during",
            "my", "his", "her", "their", "its", "your", "our", "they", "them", "she", "he",
            "you", "we", "it", "but", "not", "or", "as", "has", "have", "had", "will",
            "would", "shall", "should", "can", "could", "must", "may", "might", "do",
            "does", "did"
        )
    }

    private val client: OkHttpClient by lazy {
        httpClient ?: DnsXResolver.sharedOkHttpClient()
    }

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
        val activeLeader = leaderDeferred ?: return activeDeferred.await()

        return try {
            val resolved = withContext(Dispatchers.IO) {
                if (existing != null && needsSeasonFetch) {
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
            activeLeader.complete(resolved ?: existing)
            resolved ?: existing
        } catch (ce: CancellationException) {
            activeLeader.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "TMDb lookup failed for ${item.title}: ${t.message}")
            activeLeader.complete(existing)
            existing
        } finally {
            inFlight.remove(flightKey, activeLeader)
        }
    }

    private suspend fun fetchAndResolveFromTmdb(
        item: MediaItem,
        selectedSeasonNumber: Int?
    ): TmdbResolvedMetadata? {
        val candidateMatch = findBestCandidate(item) ?: return null
        val (tmdbId, mediaType) = candidateMatch

        val mxDetail = executeTmdbGet(
            "/$mediaType/$tmdbId?language=es-MX&append_to_response=credits,images,translations,alternative_titles&include_image_language=null,es,en"
        ) ?: return null

        val originalTitle = if (mediaType == "tv") {
            mxDetail.optString("original_name", "").trim()
        } else {
            mxDetail.optString("original_title", "").trim()
        }
        val originalLanguage = mxDetail.optString("original_language", "").trim().lowercase(Locale.ROOT)
        val rawTitleMx = extractTitle(mxDetail, mediaType)
        val rawOverviewMx = mxDetail.optString("overview", "").trim()
        val translationsArr = mxDetail.optJSONObject("translations")?.optJSONArray("translations")
        val altTitlesObj = mxDetail.optJSONObject("alternative_titles")

        val spanishLocs = collectSpanishTranslations(
            translationsArr = translationsArr,
            altTitlesObj = altTitlesObj,
            mxTitleFallback = rawTitleMx,
            mxOverviewFallback = rawOverviewMx,
            originalTitle = originalTitle,
            originalLanguage = originalLanguage
        )
        val englishOverview = extractEnglishOverview(translationsArr).ifBlank {
            if (originalLanguage == "en") rawOverviewMx else ""
        }

        val finalTitle = selectBestSpanishTitle(spanishLocs, originalTitle, originalLanguage)
        val spanishOverview = selectBestSpanishOverview(spanishLocs, englishOverview, originalLanguage)
        val hasSpanishTitle = finalTitle.isNotBlank()
        val hasSpanishSynopsis = spanishOverview.isNotBlank()
        val finalSynopsis = when {
            hasSpanishSynopsis -> spanishOverview
            VodSpanishHeuristic.isPlaceholderSynopsis(item.synopsis) && englishOverview.isNotBlank() -> englishOverview
            else -> ""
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
        val posterUrl = if (posterPath.startsWith("/")) "$IMG_POSTER_BASE$posterPath" else ""

        val (previewBackdropPath, ambientBackdropPath) = selectDistinctBackdrops(mxDetail)
        val backdropUrl = if (previewBackdropPath.startsWith("/")) {
            "$IMG_BACKDROP_PREVIEW_BASE$previewBackdropPath"
        } else {
            ""
        }
        val ambientBackdropUrl = when {
            ambientBackdropPath.startsWith("/") -> "$IMG_BACKDROP_AMBIENT_BASE$ambientBackdropPath"
            previewBackdropPath.startsWith("/") -> "$IMG_BACKDROP_AMBIENT_BASE$previewBackdropPath"
            posterPath.startsWith("/") -> "$IMG_POSTER_AMBIENT_BASE$posterPath"
            else -> ""
        }

        val seasonMap = if (mediaType == "tv" && selectedSeasonNumber != null) {
            val sMeta = fetchSeasonMeta(tmdbId, selectedSeasonNumber, originalLanguage)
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
            hasSpanishTitle = hasSpanishTitle,
            hasSpanishSynopsis = hasSpanishSynopsis,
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
            ambientBackdropUrl = ambientBackdropUrl,
            seasonMeta = seasonMap
        )
    }

    private data class LocalizedCandidate(
        val regionPriority: Int,
        val title: String,
        val overview: String,
        val fromSpanishSlot: Boolean
    )

    private fun collectSpanishTranslations(
        translationsArr: JSONArray?,
        altTitlesObj: JSONObject?,
        mxTitleFallback: String,
        mxOverviewFallback: String,
        originalTitle: String,
        originalLanguage: String
    ): List<LocalizedCandidate> {
        val out = mutableListOf<LocalizedCandidate>()
        val normOrig = normalizeForMatch(originalTitle)
        val mxMatchesOrig = normOrig.isNotEmpty() &&
            normalizeForMatch(mxTitleFallback) == normOrig &&
            originalLanguage != "es"
        if (mxTitleFallback.isNotBlank() || mxOverviewFallback.isNotBlank()) {
            out += LocalizedCandidate(
                regionPriority = if (mxMatchesOrig) 4 else 0,
                title = mxTitleFallback.trim(),
                overview = mxOverviewFallback.trim(),
                fromSpanishSlot = !mxMatchesOrig
            )
        }
        if (translationsArr != null) {
            for (i in 0 until translationsArr.length()) {
                val tr = translationsArr.optJSONObject(i) ?: continue
                val lang = tr.optString("iso_639_1", "").trim().lowercase(Locale.ROOT)
                if (lang != "es") continue
                val country = tr.optString("iso_3166_1", "").trim().uppercase(Locale.ROOT)
                val data = tr.optJSONObject("data") ?: continue
                val t = data.optString("title", "").ifBlank { data.optString("name", "") }.trim()
                val ov = data.optString("overview", "").trim()
                if (t.isBlank() && ov.isBlank()) continue
                val prio = when (country) {
                    "MX" -> 1
                    "419", "" -> 2
                    "ES" -> 3
                    else -> 4
                }
                out += LocalizedCandidate(
                    regionPriority = prio,
                    title = t,
                    overview = ov,
                    fromSpanishSlot = true
                )
            }
        }
        val altArr = altTitlesObj?.optJSONArray("titles") ?: altTitlesObj?.optJSONArray("results")
        if (altArr != null) {
            for (i in 0 until altArr.length()) {
                val alt = altArr.optJSONObject(i) ?: continue
                val country = alt.optString("iso_3166_1", "").trim().uppercase(Locale.ROOT)
                val prio = when (country) {
                    "MX" -> 5
                    "419", "AR", "CO", "CL", "PE", "VE", "EC", "UY" -> 6
                    "ES" -> 7
                    else -> continue
                }
                val t = alt.optString("title", "").ifBlank { alt.optString("name", "") }.trim()
                if (t.isBlank()) continue
                out += LocalizedCandidate(
                    regionPriority = prio,
                    title = t,
                    overview = "",
                    fromSpanishSlot = true
                )
            }
        }
        return out.sortedBy { it.regionPriority }
    }

    private fun extractEnglishOverview(translationsArr: JSONArray?): String {
        if (translationsArr == null) return ""
        var fallbackEn = ""
        for (i in 0 until translationsArr.length()) {
            val tr = translationsArr.optJSONObject(i) ?: continue
            val lang = tr.optString("iso_639_1", "").trim().lowercase(Locale.ROOT)
            if (lang != "en") continue
            val country = tr.optString("iso_3166_1", "").trim().uppercase(Locale.ROOT)
            val ov = tr.optJSONObject("data")?.optString("overview", "")?.trim().orEmpty()
            if (ov.isBlank()) continue
            if (country == "US") return ov
            if (fallbackEn.isBlank()) fallbackEn = ov
        }
        return fallbackEn
    }

    private fun hasSpanishAccent(text: String): Boolean {
        for (i in 0 until text.length) {
            when (text[i]) {
                'á', 'é', 'í', 'ó', 'ú', 'ü', 'ñ',
                'Á', 'É', 'Í', 'Ó', 'Ú', 'Ü', 'Ñ',
                '¿', '¡' -> return true
            }
        }
        return false
    }

    private fun hasDisallowedScriptOrForeignDiacritics(text: String): Boolean {
        for (i in 0 until text.length) {
            val ch = text[i]
            val code = ch.code
            if ((code in 0x0370..0x03FF) || (code in 0x0400..0x052F) ||
                (code in 0x0590..0x05FF) || (code in 0x0600..0x06FF) ||
                (code in 0x0900..0x097F) || (code in 0x0E00..0x0E7F) ||
                (code in 0x1100..0x11FF) || (code in 0x3040..0x30FF) ||
                (code in 0x4E00..0x9FFF) || (code in 0xAC00..0xD7AF)
            ) {
                return true
            }
            when (ch) {
                'ç', 'Ç', 'ã', 'Ã', 'õ', 'Õ',
                'â', 'Â', 'ê', 'Ê', 'ô', 'Ô',
                'à', 'À', 'è', 'È', 'ì', 'Ì', 'ò', 'Ò', 'ù', 'Ù',
                'î', 'Î', 'û', 'Û', 'ë', 'Ë', 'ï', 'Ï', 'ä', 'Ä', 'ö', 'Ö',
                'ß', 'š', 'Š', 'ž', 'Ž', 'č', 'Č', 'ř', 'Ř', 'ł', 'Ł',
                'ą', 'Ą', 'ę', 'Ę', 'ś', 'Ś', 'ź', 'Ź', 'ż', 'Ż',
                'ğ', 'Ğ', 'ş', 'Ş', 'ı', 'İ', 'ă', 'Ă', 'ț', 'Ț', 'ș', 'Ș' -> return true
            }
        }
        return false
    }

    private fun tokenizeTmdbWords(text: String): List<String> =
        text.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

    private fun isAcceptableTmdbSpanishTitle(
        title: String,
        originalTitle: String,
        originalLanguage: String,
        fromSpanishSlot: Boolean
    ): Boolean {
        val clean = title.trim()
        if (clean.isBlank()) return false
        if (hasDisallowedScriptOrForeignDiacritics(clean)) return false
        val tokens = tokenizeTmdbWords(clean)
        if (tokens.isEmpty()) return false
        val engStopHits = tokens.count { it in ENGLISH_STOPWORDS }
        val esWordHits = tokens.count { it in SPANISH_COMMON_WORDS }
        val accent = hasSpanishAccent(clean)

        if (originalLanguage == "es") {
            return engStopHits == 0 || esWordHits >= engStopHits
        }

        val sameAsOrig = originalTitle.isNotBlank() &&
            normalizeForMatch(clean) == normalizeForMatch(originalTitle)
        if (sameAsOrig) {
            return (accent || esWordHits >= 1) &&
                engStopHits == 0 &&
                !VodSpanishHeuristic.hasClearForeignSignal(clean)
        }

        if (!fromSpanishSlot) {
            return !VodSpanishHeuristic.hasClearForeignSignal(clean) &&
                (accent || esWordHits >= 1)
        }

        if (engStopHits > esWordHits && !accent) return false
        if (VodSpanishHeuristic.hasClearForeignSignal(clean) && esWordHits == 0 && !accent) return false
        return true
    }

    private fun isAcceptableTmdbSpanishOverview(
        overview: String,
        englishOverview: String,
        originalLanguage: String
    ): Boolean {
        val clean = overview.trim()
        if (clean.isBlank() || VodSpanishHeuristic.isPlaceholderSynopsis(clean)) return false
        if (hasDisallowedScriptOrForeignDiacritics(clean)) return false
        if (englishOverview.isNotBlank() &&
            normalizeForMatch(clean) == normalizeForMatch(englishOverview)
        ) {
            return false
        }
        val tokens = tokenizeTmdbWords(clean)
        if (tokens.isEmpty()) return false
        val engStopHits = tokens.count { it in ENGLISH_STOPWORDS }
        val esWordHits = tokens.count { it in SPANISH_COMMON_WORDS }
        val accent = hasSpanishAccent(clean)

        if (originalLanguage == "es") {
            return engStopHits <= 1 || esWordHits >= engStopHits * 2
        }
        if (esWordHits == 0 && !accent) return false
        if (engStopHits > 0 && esWordHits < engStopHits * 2) return false
        return esWordHits >= 2 || (accent && esWordHits >= 1)
    }

    private fun selectBestSpanishTitle(
        candidates: List<LocalizedCandidate>,
        originalTitle: String,
        originalLanguage: String
    ): String {
        for (c in candidates) {
            if (c.title.isBlank()) continue
            if (isAcceptableTmdbSpanishTitle(c.title, originalTitle, originalLanguage, c.fromSpanishSlot)) {
                return c.title
            }
        }
        return ""
    }

    private fun selectBestSpanishOverview(
        candidates: List<LocalizedCandidate>,
        englishOverview: String,
        originalLanguage: String
    ): String {
        for (c in candidates) {
            if (c.overview.isBlank()) continue
            if (isAcceptableTmdbSpanishOverview(c.overview, englishOverview, originalLanguage)) {
                return c.overview
            }
        }
        return ""
    }

    private fun selectDistinctBackdrops(detailObj: JSONObject): Pair<String, String> {
        val defaultBackdrop = detailObj.optString("backdrop_path", "").trim()
            .takeIf { it.startsWith("/") }.orEmpty()
        val backdropsArr = detailObj.optJSONObject("images")?.optJSONArray("backdrops")
        if (backdropsArr == null || backdropsArr.length() == 0) {
            return defaultBackdrop to ""
        }
        data class BackdropOption(val path: String, val score: Double)
        val options = mutableListOf<BackdropOption>()
        val seenPaths = mutableSetOf<String>()
        for (i in 0 until minOf(backdropsArr.length(), 20)) {
            val b = backdropsArr.optJSONObject(i) ?: continue
            val path = b.optString("file_path", "").trim()
            if (!path.startsWith("/") || !seenPaths.add(path)) continue
            val iso = b.optString("iso_639_1", "").trim().lowercase(Locale.ROOT)
            val voteAvg = b.optDouble("vote_average", 0.0).takeIf { it.isFinite() } ?: 0.0
            val voteCnt = b.optInt("vote_count", 0)
            var score = voteAvg + minOf(voteCnt, 20) * 0.25
            when (iso) {
                "", "null" -> score += 8.0 // textless wide still looks cleanest
                "es" -> score += 5.0
                else -> score += 1.0
            }
            options += BackdropOption(path = path, score = score)
        }
        if (options.isEmpty()) return defaultBackdrop to ""
        val ranked = options.sortedByDescending { it.score }
        val primary = defaultBackdrop.ifBlank { ranked.first().path }
        val secondary = ranked.firstOrNull { !it.path.equals(primary, ignoreCase = true) }?.path.orEmpty()
        return primary to secondary
    }

    private suspend fun fetchSeasonMeta(
        tmdbId: Int,
        seasonNumber: Int,
        originalLanguage: String = ""
    ): TmdbSeasonMetadata {
        val mxSeason = executeTmdbGet("/tv/$tmdbId/season/$seasonNumber?language=es-MX&append_to_response=translations")
            ?: return TmdbSeasonMetadata(seasonNumber = seasonNumber)
        val mxOverview = mxSeason.optString("overview", "").trim()
        val mxName = mxSeason.optString("name", "").trim()
        val translationsArr = mxSeason.optJSONObject("translations")?.optJSONArray("translations")

        val englishOv = extractEnglishOverview(translationsArr)
        val spanishLocs = collectSpanishTranslations(
            translationsArr = translationsArr,
            altTitlesObj = null,
            mxTitleFallback = mxName,
            mxOverviewFallback = mxOverview,
            originalTitle = "",
            originalLanguage = originalLanguage
        )
        var spanishOv = selectBestSpanishOverview(spanishLocs, englishOv, originalLanguage)
        if (spanishOv.isBlank()) {
            val esSeason = executeTmdbGet("/tv/$tmdbId/season/$seasonNumber?language=es-ES")
            val esOv = esSeason?.optString("overview", "")?.trim().orEmpty()
            if (isAcceptableTmdbSpanishOverview(esOv, englishOv, originalLanguage)) {
                spanishOv = esOv
            }
        }
        val hasSpanishOv = spanishOv.isNotBlank()
        val finalOverview = if (hasSpanishOv) spanishOv else englishOv

        val year = mxSeason.optString("air_date", "").trim()
            .take(4).toIntOrNull()?.takeIf { it in 1900..2030 } ?: 0
        val rating = mxSeason.optDouble("vote_average", 0.0)
            .takeIf { it.isFinite() && it > 0.0 }
            ?.let { (it * 10.0).roundToInt() / 10.0 } ?: 0.0
        val posterPath = mxSeason.optString("poster_path", "").trim()
        val posterUrl = if (posterPath.startsWith("/")) "$IMG_POSTER_BASE$posterPath" else ""
        return TmdbSeasonMetadata(
            seasonNumber = seasonNumber,
            title = "",
            synopsis = finalOverview,
            hasSpanishSynopsis = hasSpanishOv,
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
        val yearMayBeDefaultPortal = extractedTitleYear == null && item.isPortal && refYear >= 2023

        var bestMatch: Pair<Int, String>? = null
        var bestScore = Double.NEGATIVE_INFINITY

        suspend fun evaluateEndpoint(
            endpoint: String,
            fixedType: String?,
            language: String,
            filterYear: Int? = null
        ) {
            for (query in rawQueries) {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val yearParam = when {
                    filterYear == null -> ""
                    fixedType == "tv" -> "&first_air_date_year=$filterYear"
                    fixedType == "movie" -> "&year=$filterYear"
                    else -> ""
                }
                val json = executeTmdbGet(
                    "$endpoint?query=$encoded&include_adult=false&language=$language$yearParam"
                ) ?: continue
                val results = json.optJSONArray("results") ?: continue
                for (i in 0 until minOf(results.length(), 20)) {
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

        if (refYear in 1920..2030 && !yearMayBeDefaultPortal) {
            evaluateEndpoint("/search/$preferredType", preferredType, "es-MX", filterYear = refYear)
        }
        if (bestScore < 120.0) {
            evaluateEndpoint("/search/$preferredType", preferredType, "es-MX")
        }
        if (bestScore < MIN_MATCH_SCORE) {
            evaluateEndpoint("/search/$preferredType", preferredType, "en-US")
        }
        if (bestScore < MIN_MATCH_SCORE) {
            evaluateEndpoint("/search/multi", null, "es-MX")
        }
        if (bestScore < MIN_MATCH_SCORE) {
            evaluateEndpoint("/search/multi", null, "en-US")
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
        if (jaccard >= 0.6) return 0.55 + jaccard * 0.35
        if (containment >= 0.85 && maxOf(cTokens.size, rTokens.size) <= minOf(cTokens.size, rTokens.size) + 2) return 0.65

        val maxLen = maxOf(cNoArt.length, rNoArt.length)
        if (maxLen >= 8 && intersection >= 1 && abs(cTokens.size - rTokens.size) <= 1) {
            val charSim = 1.0 - (levenshteinDistance(cNoArt, rNoArt).toDouble() / maxLen.toDouble())
            if (charSim >= 0.78) return (0.66 + (charSim - 0.78) * 1.25).coerceAtMost(0.92)
        }
        return 0.0
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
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
            put("hasSpanishTitle", entry.hasSpanishTitle)
            put("hasSpanishSynopsis", entry.hasSpanishSynopsis)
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
            put("ambientBackdropUrl", entry.ambientBackdropUrl)
            put("cachedAtMs", entry.cachedAtMs)
            val seasonsObj = JSONObject()
            entry.seasonMeta.forEach { (num, sm) ->
                seasonsObj.put(num.toString(), JSONObject().apply {
                    put("seasonNumber", sm.seasonNumber)
                    put("title", sm.title)
                    put("synopsis", sm.synopsis)
                    put("hasSpanishSynopsis", sm.hasSpanishSynopsis)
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
                    hasSpanishSynopsis = sObj.optBoolean("hasSpanishSynopsis", false),
                    year = sObj.optInt("year", 0),
                    rating = sObj.optDouble("rating", 0.0),
                    posterUrl = sObj.optString("posterUrl", "")
                )
            }
        }

        val title = obj.optString("title", "")
        val synopsis = obj.optString("synopsis", "")
        return TmdbResolvedMetadata(
            cacheKey = cacheKey,
            tmdbId = tmdbId,
            mediaType = mediaType,
            title = title,
            originalTitle = obj.optString("originalTitle", ""),
            synopsis = synopsis,
            hasSpanishTitle = obj.optBoolean("hasSpanishTitle", title.isNotBlank()),
            hasSpanishSynopsis = obj.optBoolean("hasSpanishSynopsis", synopsis.isNotBlank()),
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
            ambientBackdropUrl = obj.optString("ambientBackdropUrl", ""),
            seasonMeta = seasonMap,
            cachedAtMs = obj.optLong("cachedAtMs", 0L)
        )
    }
}
