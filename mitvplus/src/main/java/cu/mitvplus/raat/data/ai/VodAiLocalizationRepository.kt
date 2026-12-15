package cu.mitvplus.raat.data.ai

import android.util.Log
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class VodLocalizedEntry(
    val cacheKey: String,
    val title: String,
    val synopsis: String,
    val titleWasTranslated: Boolean,
    val synopsisWasProcessed: Boolean,
    val isAiGenerated: Boolean,
    val sourceFingerprint: String
)

data class VodLocalizationRequestItem(
    val cacheKey: String,
    val rawTitle: String,
    val rawSynopsis: String
)

data class VodLocalizationStatus(
    val isProcessing: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

interface VodAiLocalizationRepository {
    fun hasConfiguredApiKey(): Boolean
    fun peekCached(cacheKey: String, rawTitle: String, rawSynopsis: String): VodLocalizedEntry?
    fun isAlreadyResolvedOutput(cacheKey: String, title: String, synopsis: String): Boolean
    fun applyCachedToMediaItem(item: MediaItem): MediaItem
    suspend fun localizeSingle(
        cacheKey: String,
        rawTitle: String,
        rawSynopsis: String,
        forceRefresh: Boolean = false
    ): Result<VodLocalizedEntry>

    suspend fun localizeBatch(
        requests: List<VodLocalizationRequestItem>
    ): Map<String, VodLocalizedEntry>
}

object VodSpanishHeuristic {

    const val MAX_COMPACT_SYNOPSIS_CHARS = 155

    private val SPANISH_STOPWORDS = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al",
        "y", "o", "en", "con", "por", "para", "sin", "sobre", "entre", "hacia",
        "hasta", "desde", "que", "quien", "donde", "cuando", "como", "su", "sus",
        "se", "es", "son", "fue", "era", "eran", "está", "están", "tiene", "tienen",
        "puede", "pueden", "tras", "mientras", "después", "antes", "durante",
        "película", "pelicula", "serie", "temporada", "episodio", "capítulo", "capitulo",
        "historia", "vida", "mundo", "familia", "joven", "hombre", "mujer", "niño", "niña",
        "años", "todo", "todos", "toda", "todas", "pero", "porque", "aunque", "también",
        "muy", "mi", "tu", "nuestro", "nuestra", "nuevo", "nueva", "último", "última",
        "gran", "grande", "pequeño", "pequeña", "secreto", "secretos", "regreso",
        "venganza", "sombra", "sombras", "fuego", "sangre", "cielo", "infierno",
        "corazón", "tiempo", "camino", "casa", "ciudad", "noche", "días", "dias",
        "muerte", "amor", "guerra", "rey", "reina", "hijos", "hermanos", "amigos",
        "chico", "chica", "destino", "verdad", "misterio", "crimen", "peligro",
        "lucha", "fuerza", "tierra", "mar", "estrella", "estrellas", "luna", "sol",
        "sueño", "sueños", "infancia", "pasado", "futuro", "juntos", "solos", "siempre",
        "nunca", "nadie", "nada", "algo", "alguien", "donde", "contra", "bajo", "tras"
    )

    private val FOREIGN_KEYWORDS = setOf(
        // English articles, pronouns, prepositions, auxiliaries, common nouns/verbs
        "a", "an", "the", "and", "of", "in", "to", "is", "are", "was", "were", "be",
        "been", "being", "with", "for", "from", "into", "by", "on", "at", "that",
        "this", "these", "those", "who", "whom", "whose", "which", "when", "where",
        "while", "after", "before", "about", "against", "between", "through", "during",
        "my", "his", "her", "their", "its", "your", "our", "they", "them", "she", "he",
        "you", "we", "it", "but", "not", "or", "as", "has", "have", "had", "will",
        "would", "shall", "should", "can", "could", "must", "may", "might", "do",
        "does", "did", "all", "one", "two", "three", "four", "five", "more", "most",
        "other", "some", "such", "only", "very", "just", "still", "even", "because",
        "every", "each", "many", "much", "back", "down", "up", "out", "off", "over",
        "under", "without", "beyond", "inside", "outside", "around", "across",
        "follows", "follow", "story", "tale", "movie", "film", "series", "season",
        "episode", "young", "old", "man", "men", "woman", "women", "girl", "boy",
        "child", "children", "daughter", "son", "mother", "father", "sister", "brother",
        "husband", "wife", "couple", "friends", "friend", "family", "world", "life",
        "lives", "years", "year", "new", "dark", "dead", "death", "blood", "night",
        "day", "days", "war", "king", "queen", "prince", "princess", "house", "home",
        "city", "town", "village", "school", "love", "secret", "secrets", "last",
        "first", "next", "final", "black", "white", "red", "blue", "green", "gold",
        "shadow", "shadows", "fire", "sky", "hell", "heaven", "heart", "time", "road",
        "way", "returns", "return", "rise", "fall", "chronicles", "adventures", "legend",
        "part", "chapter", "deadly", "broken", "hidden", "lost", "stranger", "things",
        "game", "thrones", "good", "bad", "evil", "forever", "never", "always",
        "another", "together", "bring", "find", "finds", "found", "discover", "discovers",
        "discovered", "learn", "learns", "learned", "become", "becomes", "became",
        "take", "takes", "took", "make", "makes", "made", "forced", "force", "turns",
        "turned", "killer", "murder", "mystery", "ancient", "detective", "agent",
        "soldier", "mission", "planet", "space", "group", "team", "survival", "survive",
        "escape", "escapes", "fight", "fights", "battle", "hunt", "hunter", "truth",
        "lies", "power", "powers", "magic", "curse", "cursed", "ghost", "ghosts",
        "haunted", "monster", "monsters", "sinners", "companion", "presence", "heretic",
        "wicked", "weapons", "smile", "trap", "watchers", "cleaner", "twisters",
        "uprising", "unholy", "trinity", "running", "trick", "treat",
        // Portuguese / French / Italian / German signals (distinct from Spanish)
        "não", "nao", "você", "voce", "uma", "um", "são", "sao", "pelo", "pela",
        "pelos", "pelas", "dos", "das", "mais", "muito", "também", "tambem", "seu",
        "sua", "seus", "suas", "com", "sobre", "após", "apos", "entre", "ainda",
        "quando", "onde", "ponta", "crime",
        "les", "des", "une", "dans", "pour", "avec", "est", "sont", "qui", "sur",
        "pas", "nous", "vous", "leur", "leurs", "comme", "mais", "chez", "sous",
        "che", "di", "il", "gli", "della", "dello", "sono", "nel", "nella",
        "und", "der", "die", "das", "ein", "eine", "einer", "mit", "für", "fur",
        "ist", "sind", "auf", "nicht", "nach", "über", "uber"
    )

    private fun hasSpanishAccentOrPunct(text: String): Boolean {
        for (i in 0 until text.length) {
            when (text[i]) {
                'á', 'é', 'í', 'ó', 'ú', 'ü', 'ñ',
                'Á', 'É', 'Í', 'Ó', 'Ú', 'Ü', 'Ñ',
                '¿', '¡' -> return true
            }
        }
        return false
    }

    private fun isNonLatinScriptChar(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x0370..0x03FF) || // Greek
            (code in 0x0400..0x052F) || // Cyrillic
            (code in 0x0590..0x05FF) || // Hebrew
            (code in 0x0600..0x06FF) || // Arabic
            (code in 0x0900..0x097F) || // Devanagari
            (code in 0x0E00..0x0E7F) || // Thai
            (code in 0x1100..0x11FF) || // Hangul Jamo
            (code in 0x3040..0x30FF) || // Hiragana & Katakana
            (code in 0x4E00..0x9FFF) || // CJK Unified Ideographs
            (code in 0xAC00..0xD7AF)    // Hangul Syllables
    }

    private fun containsNonLatinScript(text: String): Boolean {
        for (i in 0 until text.length) {
            if (isNonLatinScriptChar(text[i])) return true
        }
        return false
    }

    private fun tokenizeLowerWords(text: String): List<String> {
        val tokens = ArrayList<String>(16)
        val current = StringBuilder()
        val lower = text.lowercase(Locale.ROOT)
        for (i in 0 until lower.length) {
            val ch = lower[i]
            if (ch.isLetterOrDigit()) {
                current.append(ch)
            } else if (current.isNotEmpty()) {
                tokens += current.toString()
                current.setLength(0)
            }
        }
        if (current.isNotEmpty()) {
            tokens += current.toString()
        }
        return tokens
    }

    private fun isPlaceholderEpisodeLabel(text: String): Boolean {
        val clean = text.trimEnd('.', ' ').lowercase(Locale.ROOT)
        if (!clean.startsWith("episodio ")) return false
        val rest = clean.removePrefix("episodio ").trim()
        return rest.isNotEmpty() && rest.all { it.isDigit() }
    }

    fun isPlaceholderSynopsis(synopsis: String): Boolean {
        val trimmed = synopsis.trim()
        if (trimmed.isBlank()) return true
        if (trimmed.startsWith("Disponible en Mi TV +", ignoreCase = true)) return true
        if (trimmed.startsWith("Disponible en MultiVision", ignoreCase = true)) return true
        if (trimmed.startsWith("Continuar reproducción", ignoreCase = true)) return true
        if (isPlaceholderEpisodeLabel(trimmed)) return true
        return false
    }

    fun isSynopsisTooLong(synopsis: String): Boolean {
        val trimmed = synopsis.trim()
        if (isPlaceholderSynopsis(trimmed)) return false
        return trimmed.length > MAX_COMPACT_SYNOPSIS_CHARS || trimmed.count { it == '\n' } >= 3
    }

    fun isLikelySpanishText(text: String, isTitle: Boolean = false): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return true
        if (containsNonLatinScript(trimmed)) return false

        val hasSpanishAccents = hasSpanishAccentOrPunct(trimmed)
        val tokens = tokenizeLowerWords(trimmed)
        if (tokens.isEmpty()) return true
        if (tokens.all { tok -> tok.all { it.isDigit() } }) return true

        val spanishHits = tokens.count { it in SPANISH_STOPWORDS }
        val foreignHits = tokens.count { it in FOREIGN_KEYWORDS }

        if (isTitle) {
            if (foreignHits > spanishHits) return false
            if (hasSpanishAccents || spanishHits > 0) return true
            if (tokens.size == 1) {
                val single = tokens[0]
                if (single.length <= 2) return true
                // Short alphanumeric season/episode codes like S1, T2, E01
                if (single.length <= 4 && single.any { it.isDigit() }) return true
                return false
            }
            return false
        }

        // Description / synopsis
        if (foreignHits > spanishHits + if (hasSpanishAccents) 1 else 0) return false
        if (hasSpanishAccents && foreignHits == 0) return true
        if (spanishHits >= 2 && foreignHits == 0) return true
        if (tokens.size >= 4 && spanishHits == 0 && !hasSpanishAccents) return false
        return spanishHits >= foreignHits
    }

    fun needsLocalization(rawTitle: String, rawSynopsis: String): Boolean {
        val cleanTitle = rawTitle.trim()
        val cleanSynopsis = rawSynopsis.trim()
        val hasRealSynopsis = !isPlaceholderSynopsis(cleanSynopsis)
        val synopsisSpanish = if (hasRealSynopsis) isLikelySpanishText(cleanSynopsis, isTitle = false) else true
        val synopsisLong = isSynopsisTooLong(cleanSynopsis)
        val titleSpanish = isLikelySpanishText(cleanTitle, isTitle = true)

        if (hasRealSynopsis && !synopsisSpanish) return true
        if (synopsisLong) return true
        if (!titleSpanish) return true
        return false
    }

    fun compactLocally(text: String, maxChars: Int = MAX_COMPACT_SYNOPSIS_CHARS): String {
        val normalized = text.trim()
            .split(' ', '\n', '\r', '\t')
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (normalized.length <= maxChars) return normalized
        val slice = normalized.take(maxChars)
        val lastPeriod = slice.lastIndexOf('.')
        if (lastPeriod >= (maxChars * 0.55).toInt()) {
            return slice.substring(0, lastPeriod + 1).trim()
        }
        val lastSpace = slice.lastIndexOf(' ')
        val cut = if (lastSpace >= (maxChars * 0.5).toInt()) slice.substring(0, lastSpace) else slice.dropLast(1)
        return cut.trimEnd(',', ';', ':', ' ') + "…"
    }

    fun sourceFingerprint(rawTitle: String, rawSynopsis: String): String {
        val input = "${rawTitle.trim()}|${rawSynopsis.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }
}

class GeminiVodLocalizationRepository(
    private val filesDir: File?,
    private val apiKeyProvider: () -> String = { BuildConfig.GEMINI_API_KEY },
    httpClient: OkHttpClient? = null
) : VodAiLocalizationRepository {

    companion object {
        private const val TAG = "VodAiLocalization"
        private const val CACHE_FILE_NAME = "vod_ai_cache_v2.json"
        private const val MAX_DISK_CACHE_ENTRIES = 1600
        private const val PLACEHOLDER_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val FREE_TIER_MODELS = listOf(
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-2.0-flash-lite",
            "gemini-2.0-flash"
        )
    }

    private val client: OkHttpClient = httpClient ?: OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(24, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val memoryCache = ConcurrentHashMap<String, VodLocalizedEntry>()
    private val outputFingerprints = ConcurrentHashMap<String, String>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Result<VodLocalizedEntry>>>()
    private val diskMutex = Mutex()
    private val apiSemaphore = Semaphore(2)

    @Volatile
    private var diskLoaded = false

    @Volatile
    private var rateLimitedUntilMs = 0L

    override fun hasConfiguredApiKey(): Boolean {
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
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cacheKey = obj.optString("cacheKey", "").trim()
                    val title = obj.optString("title", "")
                    val synopsis = obj.optString("synopsis", "")
                    val fp = obj.optString("fp", "")
                    if (cacheKey.isBlank() || fp.isBlank()) continue
                    val entry = VodLocalizedEntry(
                        cacheKey = cacheKey,
                        title = title,
                        synopsis = synopsis,
                        titleWasTranslated = obj.optBoolean("titleTranslated", false),
                        synopsisWasProcessed = obj.optBoolean("synopsisProcessed", false),
                        isAiGenerated = obj.optBoolean("isAi", true),
                        sourceFingerprint = fp
                    )
                    memoryCache[cacheKey] = entry
                    outputFingerprints[cacheKey] = obj.optString("outFp", "")
                        .takeIf { it.isNotBlank() }
                        ?: VodSpanishHeuristic.sourceFingerprint(entry.title, entry.synopsis)
                }
            }.onFailure { err ->
                Log.w(TAG, "No se pudo leer caché de traducciones VOD: ${err.message}")
            }
        }
    }

    private fun recordResolvedEntry(entry: VodLocalizedEntry) {
        memoryCache[entry.cacheKey] = entry
        outputFingerprints[entry.cacheKey] = VodSpanishHeuristic.sourceFingerprint(entry.title, entry.synopsis)
    }

    private suspend fun persistDiskCache() {
        val dir = filesDir ?: return
        diskMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val entries = memoryCache.values.toList().takeLast(MAX_DISK_CACHE_ENTRIES)
                    val arr = JSONArray()
                    entries.forEach { entry ->
                        arr.put(
                            JSONObject().apply {
                                put("cacheKey", entry.cacheKey)
                                put("title", entry.title)
                                put("synopsis", entry.synopsis)
                                put("titleTranslated", entry.titleWasTranslated)
                                put("synopsisProcessed", entry.synopsisWasProcessed)
                                put("isAi", entry.isAiGenerated)
                                put("fp", entry.sourceFingerprint)
                                put(
                                    "outFp",
                                    outputFingerprints[entry.cacheKey]
                                        ?: VodSpanishHeuristic.sourceFingerprint(entry.title, entry.synopsis)
                                )
                            }
                        )
                    }
                    File(dir, CACHE_FILE_NAME).writeText(arr.toString())
                }.onFailure { err ->
                    Log.w(TAG, "Error guardando caché de traducciones VOD: ${err.message}")
                }
            }
        }
    }

    override fun peekCached(cacheKey: String, rawTitle: String, rawSynopsis: String): VodLocalizedEntry? {
        ensureDiskCacheLoadedSync()
        val existing = memoryCache[cacheKey] ?: return null
        val fp = VodSpanishHeuristic.sourceFingerprint(rawTitle, rawSynopsis)
        return if (existing.sourceFingerprint == fp) existing else null
    }

    override fun isAlreadyResolvedOutput(cacheKey: String, title: String, synopsis: String): Boolean {
        ensureDiskCacheLoadedSync()
        val fp = VodSpanishHeuristic.sourceFingerprint(title, synopsis)
        val cached = memoryCache[cacheKey]
        if (cached != null && cached.sourceFingerprint == fp) return true
        return outputFingerprints[cacheKey] == fp
    }

    override fun applyCachedToMediaItem(item: MediaItem): MediaItem {
        ensureDiskCacheLoadedSync()
        val cachedItem = peekCached(item.id, item.title, item.synopsis)
        var updated = if (cachedItem != null) {
            val nextTitle = cachedItem.title.ifBlank { item.title }
            val nextSynopsis = cachedItem.synopsis.ifBlank { item.synopsis }
            val preserveAlias = if (!nextTitle.equals(item.title, ignoreCase = true) && item.alias.isBlank()) {
                item.title
            } else {
                item.alias
            }
            item.copy(
                title = nextTitle,
                synopsis = nextSynopsis,
                alias = preserveAlias
            )
        } else {
            item
        }
        if (updated.seasons.isNotEmpty()) {
            val updatedSeasons = updated.seasons.map { season ->
                val seasonKey = seasonCacheKey(updated.id, season.seasonNumber)
                val cachedSeason = if (season.displayTitle.isNotBlank() || season.synopsis.isNotBlank()) {
                    peekCached(seasonKey, season.displayTitle, season.synopsis)
                } else {
                    null
                }
                val updatedEps = season.episodes.map { ep ->
                    val epKey = episodeCacheKey(updated.id, ep.id)
                    val cachedEp = peekCached(epKey, ep.title, ep.synopsis)
                    if (cachedEp != null) {
                        ep.copy(
                            title = cachedEp.title.ifBlank { ep.title },
                            synopsis = cachedEp.synopsis.ifBlank { ep.synopsis }
                        )
                    } else {
                        ep
                    }
                }
                if (cachedSeason != null) {
                    season.copy(
                        displayTitle = cachedSeason.title.ifBlank { season.displayTitle },
                        synopsis = cachedSeason.synopsis.ifBlank { season.synopsis },
                        episodes = updatedEps
                    )
                } else if (updatedEps !== season.episodes) {
                    season.copy(episodes = updatedEps)
                } else {
                    season
                }
            }
            if (updatedSeasons !== updated.seasons) {
                updated = updated.copy(seasons = updatedSeasons)
            }
        }
        return updated
    }

    override suspend fun localizeSingle(
        cacheKey: String,
        rawTitle: String,
        rawSynopsis: String,
        forceRefresh: Boolean
    ): Result<VodLocalizedEntry> {
        ensureDiskCacheLoadedSync()
        val fp = VodSpanishHeuristic.sourceFingerprint(rawTitle, rawSynopsis)
        if (!forceRefresh) {
            peekCached(cacheKey, rawTitle, rawSynopsis)?.let { return Result.success(it) }
            if (isAlreadyResolvedOutput(cacheKey, rawTitle, rawSynopsis)) {
                return Result.success(
                    VodLocalizedEntry(
                        cacheKey = cacheKey,
                        title = rawTitle,
                        synopsis = rawSynopsis,
                        titleWasTranslated = false,
                        synopsisWasProcessed = false,
                        isAiGenerated = true,
                        sourceFingerprint = fp
                    )
                )
            }
        }
        if (!VodSpanishHeuristic.needsLocalization(rawTitle, rawSynopsis)) {
            return Result.success(
                VodLocalizedEntry(
                    cacheKey = cacheKey,
                    title = rawTitle,
                    synopsis = rawSynopsis,
                    titleWasTranslated = false,
                    synopsisWasProcessed = false,
                    isAiGenerated = false,
                    sourceFingerprint = fp
                )
            )
        }
        if (!hasConfiguredApiKey()) {
            return Result.failure(MissingGeminiApiKeyException())
        }

        val existingFlight = inFlight[cacheKey]
        if (existingFlight != null) {
            return existingFlight.await()
        }

        val deferred = CompletableDeferred<Result<VodLocalizedEntry>>()
        val raced = inFlight.putIfAbsent(cacheKey, deferred)
        if (raced != null) {
            return raced.await()
        }

        return try {
            val result = executeBatchCall(
                listOf(VodLocalizationRequestItem(cacheKey, rawTitle, rawSynopsis))
            )
            val entry = result.getOrNull()?.get(cacheKey)
            val finalResult = if (entry != null) {
                recordResolvedEntry(entry)
                persistDiskCache()
                Result.success(entry)
            } else {
                val err = result.exceptionOrNull()
                    ?: IllegalStateException("Gemini no devolvió resultado para $cacheKey")
                Result.failure(err)
            }
            deferred.complete(finalResult)
            finalResult
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fail = Result.failure<VodLocalizedEntry>(t)
            deferred.complete(fail)
            fail
        } finally {
            inFlight.remove(cacheKey, deferred)
        }
    }

    override suspend fun localizeBatch(
        requests: List<VodLocalizationRequestItem>
    ): Map<String, VodLocalizedEntry> {
        ensureDiskCacheLoadedSync()
        if (requests.isEmpty() || !hasConfiguredApiKey()) return emptyMap()
        if (System.currentTimeMillis() < rateLimitedUntilMs) return emptyMap()

        val out = linkedMapOf<String, VodLocalizedEntry>()
        val pending = mutableListOf<VodLocalizationRequestItem>()
        for (req in requests) {
            val cached = peekCached(req.cacheKey, req.rawTitle, req.rawSynopsis)
            if (cached != null) {
                out[req.cacheKey] = cached
            } else if (!isAlreadyResolvedOutput(req.cacheKey, req.rawTitle, req.rawSynopsis) &&
                VodSpanishHeuristic.needsLocalization(req.rawTitle, req.rawSynopsis)
            ) {
                if (inFlight[req.cacheKey] == null) {
                    pending += req
                }
            }
        }
        if (pending.isEmpty()) return out

        val batchResult = executeBatchCall(pending)
        val map = batchResult.getOrNull().orEmpty()
        if (map.isNotEmpty()) {
            map.values.forEach { recordResolvedEntry(it) }
            out.putAll(map)
            persistDiskCache()
        }
        return out
    }

    private suspend fun executeBatchCall(
        requests: List<VodLocalizationRequestItem>
    ): Result<Map<String, VodLocalizedEntry>> {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty() || apiKey.equals(PLACEHOLDER_KEY, ignoreCase = true)) {
            return Result.failure(MissingGeminiApiKeyException())
        }
        if (System.currentTimeMillis() < rateLimitedUntilMs) {
            return Result.failure(IllegalStateException("Límite temporal de Gemini API alcanzado. Intenta en unos segundos."))
        }

        return apiSemaphore.withPermit {
            withContext(Dispatchers.IO) {
                var lastError: Throwable? = null

                for ((idx, modelId) in FREE_TIER_MODELS.withIndex()) {
                    try {
                        val payloadJson = buildGeminiPayload(requests, modelId)
                        val req = Request.Builder()
                            .url("$BASE_URL/$modelId:generateContent")
                            .addHeader("Content-Type", "application/json")
                            .addHeader("x-goog-api-key", apiKey)
                            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
                            .build()

                        client.newCall(req).execute().use { resp ->
                            val rawBody = resp.body?.string().orEmpty()
                            if (resp.isSuccessful) {
                                val parsed = parseGeminiResponse(rawBody, requests)
                                if (parsed.isNotEmpty()) {
                                    return@withContext Result.success(parsed)
                                }
                                Log.w(TAG, "Gemini $modelId devolvió respuesta no parseable: ${rawBody.take(260)}")
                                lastError = IllegalStateException("Respuesta vacía o inválida de $modelId")
                            } else {
                                Log.w(TAG, "Gemini $modelId HTTP ${resp.code}: ${rawBody.take(260)}")
                                when (resp.code) {
                                    400, 401, 403 -> {
                                        if (rawBody.contains("API_KEY_INVALID", ignoreCase = true) ||
                                            rawBody.contains("API key not valid", ignoreCase = true) ||
                                            resp.code == 401
                                        ) {
                                            return@withContext Result.failure(
                                                IllegalStateException("La clave GEMINI_API_KEY no es válida.")
                                            )
                                        }
                                        lastError = IllegalStateException("Error Gemini HTTP ${resp.code}")
                                    }
                                    429 -> {
                                        rateLimitedUntilMs = System.currentTimeMillis() + 15_000L
                                        lastError = IllegalStateException("Límite gratuito de Gemini alcanzado temporalmente.")
                                        if (idx < FREE_TIER_MODELS.lastIndex) {
                                            delay(300L)
                                        }
                                    }
                                    404, 500, 503 -> {
                                        lastError = IllegalStateException("Modelo $modelId no disponible (${resp.code})")
                                        if (idx < FREE_TIER_MODELS.lastIndex) {
                                            delay(200L)
                                        }
                                    }
                                    else -> {
                                        lastError = IllegalStateException("Error Gemini HTTP ${resp.code}")
                                    }
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.e(TAG, "Fallo llamando a Gemini ($modelId): ${t.message}")
                        lastError = t
                    }
                }

                Result.failure(lastError ?: IllegalStateException("No se pudo conectar con Gemini API."))
            }
        }
    }

    internal fun buildGeminiPayload(
        requests: List<VodLocalizationRequestItem>,
        modelId: String = FREE_TIER_MODELS.first()
    ): String {
        val itemsJson = JSONArray()
        requests.forEach { item ->
            val hasRealSynopsis = !VodSpanishHeuristic.isPlaceholderSynopsis(item.rawSynopsis)
            itemsJson.put(
                JSONObject().apply {
                    put("id", item.cacheKey)
                    put("title", item.rawTitle.trim())
                    put("synopsis", if (hasRealSynopsis) item.rawSynopsis.trim().take(2000) else "")
                }
            )
        }

        val systemText = """
            Eres editor de un catálogo de cine y series en español latinoamericano.
            Para cada elemento VOD recibido en el arreglo JSON "items":
            1. "titleEs": Traduce el título al español natural (o usa su título oficial en español latino si existe) SIEMPRE que no esté en español. Si el título es exclusivamente un nombre propio universal intraducible (ej. "Avatar", "Naruto", "Spider-Man") o ya está en español, consérvalo tal cual.
            2. "synopsisEs": Si "synopsis" viene vacío, devuélvelo vacío "". Si "synopsis" tiene texto:
               - Tradúcelo al español natural si NO está en español.
               - RESÚMELO de forma concisa y atractiva en 1 o 2 frases breves (máximo entre 75 y 150 caracteres) para que no ocupe demasiado espacio visual en pantalla, manteniendo la premisa principal sin spoilers.
            Devuelve EXCLUSIVAMENTE JSON válido que siga el esquema exacto conservando el mismo "id" de entrada.
        """.trimIndent()

        val schema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "items",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "OBJECT")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("id", JSONObject().apply { put("type", "STRING") })
                                            put("titleEs", JSONObject().apply { put("type", "STRING") })
                                            put("synopsisEs", JSONObject().apply { put("type", "STRING") })
                                        }
                                    )
                                    put("required", JSONArray().apply {
                                        put("id")
                                        put("titleEs")
                                        put("synopsisEs")
                                    })
                                }
                            )
                        }
                    )
                }
            )
            put("required", JSONArray().apply { put("items") })
        }

        val userPrompt = JSONObject().apply {
            put("items", itemsJson)
        }.toString()

        val genConfig = JSONObject().apply {
            put("temperature", 0.2)
            put("maxOutputTokens", 4096)
            put("responseMimeType", "application/json")
            put("responseSchema", schema)
            if (modelId.startsWith("gemini-2.5", ignoreCase = true)) {
                put("thinkingConfig", JSONObject().apply { put("thinkingBudget", 0) })
            }
        }

        return JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", systemText) })
                    })
                }
            )
            put(
                "contents",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("parts", JSONArray().apply {
                                put(JSONObject().apply { put("text", userPrompt) })
                            })
                        }
                    )
                }
            )
            put("generationConfig", genConfig)
        }.toString()
    }

    internal fun parseGeminiResponse(
        rawResponseBody: String,
        requests: List<VodLocalizationRequestItem>
    ): Map<String, VodLocalizedEntry> {
        val root = runCatching { JSONObject(rawResponseBody) }.getOrNull() ?: return emptyMap()
        val candidates = root.optJSONArray("candidates") ?: return emptyMap()
        if (candidates.length() == 0) return emptyMap()
        val first = candidates.optJSONObject(0) ?: return emptyMap()
        val content = first.optJSONObject("content") ?: return emptyMap()
        val parts = content.optJSONArray("parts") ?: return emptyMap()
        var jsonText = buildString {
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                val t = p.optString("text", "")
                if (t.isNotBlank()) append(t)
            }
        }.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        if (jsonText.isBlank()) return emptyMap()

        val outItems: JSONArray = when {
            jsonText.startsWith("[") -> {
                runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyMap()
            }
            else -> {
                val firstBrace = jsonText.indexOf('{')
                val lastBrace = jsonText.lastIndexOf('}')
                if (firstBrace >= 0 && lastBrace > firstBrace) {
                    jsonText = jsonText.substring(firstBrace, lastBrace + 1)
                }
                val parsedObj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyMap()
                parsedObj.optJSONArray("items") ?: return emptyMap()
            }
        }

        val byKey = requests.associateBy { it.cacheKey }
        val result = linkedMapOf<String, VodLocalizedEntry>()
        val canUsePositionalFallback = outItems.length() == requests.size || requests.size == 1

        for (i in 0 until outItems.length()) {
            val obj = outItems.optJSONObject(i) ?: continue
            val rawId = obj.optString("id", "").trim()
            val req = byKey[rawId]
                ?: (if (canUsePositionalFallback && i < requests.size) requests[i] else null)
                ?: continue
            val stableKey = req.cacheKey
            val rawTitle = req.rawTitle.trim()
            val rawSynopsis = req.rawSynopsis.trim()
            val titleEs = obj.optString("titleEs", "").trim().ifBlank { rawTitle }
            val hasRealSynopsis = !VodSpanishHeuristic.isPlaceholderSynopsis(rawSynopsis)
            val rawSynopsisEs = obj.optString("synopsisEs", "").trim()
            val synopsisEs = when {
                !hasRealSynopsis -> rawSynopsis
                rawSynopsisEs.isNotBlank() -> VodSpanishHeuristic.compactLocally(
                    rawSynopsisEs,
                    maxChars = VodSpanishHeuristic.MAX_COMPACT_SYNOPSIS_CHARS + 15
                )
                else -> VodSpanishHeuristic.compactLocally(rawSynopsis)
            }
            val fp = VodSpanishHeuristic.sourceFingerprint(req.rawTitle, req.rawSynopsis)
            result[stableKey] = VodLocalizedEntry(
                cacheKey = stableKey,
                title = titleEs,
                synopsis = synopsisEs,
                titleWasTranslated = !titleEs.equals(rawTitle, ignoreCase = true),
                synopsisWasProcessed = hasRealSynopsis && !synopsisEs.equals(rawSynopsis, ignoreCase = true),
                isAiGenerated = true,
                sourceFingerprint = fp
            )
        }
        return result
    }
}

class MissingGeminiApiKeyException : IllegalStateException(
    "Falta configurar GEMINI_API_KEY en el panel Secrets para traducir y resumir con Gemini."
)

fun seasonCacheKey(mediaId: String, seasonNumber: Int): String = "${mediaId}::season_$seasonNumber"
fun episodeCacheKey(mediaId: String, episodeId: String): String = "${mediaId}::ep_$episodeId"
