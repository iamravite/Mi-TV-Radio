package cu.mitvplus.raat.data.ai

import android.util.Log
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.EpisodeItem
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

    const val MAX_COMPACT_SYNOPSIS_CHARS = 195

    private val SPANISH_ACCENT_OR_PUNCT_REGEX = Regex("[áéíóúüñÁÉÍÓÚÜÑ¿¡]")
    private val NON_LATIN_SCRIPT_REGEX = Regex(
        "[\\p{IsCyrillic}\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}\\p{IsArabic}\\p{IsDevanagari}\\p{IsThai}\\p{IsGreek}\\p{IsHebrew}]"
    )
    private val WORD_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")

    private val SPANISH_STOPWORDS = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al",
        "y", "o", "en", "con", "por", "para", "sin", "sobre", "entre", "hacia",
        "hasta", "desde", "que", "quien", "donde", "cuando", "como", "su", "sus",
        "se", "es", "son", "fue", "era", "eran", "está", "están", "tiene", "tienen",
        "puede", "pueden", "tras", "mientras", "después", "antes", "durante",
        "película", "serie", "temporada", "episodio", "historia", "vida", "mundo",
        "familia", "joven", "hombre", "mujer", "niño", "niña", "años", "todo",
        "todos", "toda", "todas", "pero", "porque", "aunque", "también", "muy",
        "mi", "tu", "nuestro", "nuestra", "nuevo", "nueva", "último", "última",
        "gran", "grande", "pequeño", "pequeña", "secreto", "regreso", "venganza",
        "sombra", "sombras", "fuego", "sangre", "cielo", "infierno", "corazón",
        "tiempo", "camino", "casa", "ciudad", "noche", "días", "muerte", "amor",
        "guerra", "rey", "reina", "hijos", "hermanos", "amigos", "chico", "chica"
    )

    private val FOREIGN_KEYWORDS = setOf(
        // English
        "the", "and", "of", "in", "to", "an", "is", "are", "was", "were", "with",
        "for", "from", "into", "by", "on", "at", "that", "this", "these", "those",
        "who", "whom", "whose", "which", "when", "where", "while", "after", "before",
        "about", "against", "between", "through", "during", "his", "her", "their",
        "its", "they", "them", "she", "he", "you", "your", "we", "our", "but",
        "not", "or", "as", "has", "have", "had", "will", "would", "can", "could",
        "must", "follows", "story", "movie", "film", "series", "season", "episode",
        "young", "man", "men", "woman", "women", "family", "world", "life", "years",
        "new", "dark", "dead", "death", "blood", "night", "day", "days", "war",
        "king", "queen", "girl", "boy", "house", "city", "love", "secret", "only",
        "one", "two", "three", "last", "first", "black", "white", "red", "blue",
        "shadow", "fire", "sky", "hell", "heart", "time", "road", "way", "home",
        "returns", "rise", "fall", "chronicles", "adventures", "legend", "part",
        "chapter", "without", "under", "over", "out", "beyond", "deadly", "broken",
        "hidden", "lost", "secret", "stranger", "things", "game", "thrones", "good",
        "bad", "inside", "forever", "never", "always", "another", "together",
        // Portuguese / French / Italian / German signals (distinct from Spanish)
        "não", "você", "uma", "são", "pelo", "pela", "dos", "das", "mais", "também",
        "les", "des", "une", "dans", "pour", "avec", "est", "sont", "qui", "sur",
        "pas", "nous", "vous", "leur", "comme", "mais", "che", "di", "il", "gli",
        "della", "sono", "nel", "nella", "und", "der", "die", "das", "ein", "eine",
        "mit", "für", "ist", "auf", "nicht"
    )

    private val PLACEHOLDER_EPISODE_REGEX = Regex("^episodio\\s+\\d+$", RegexOption.IGNORE_CASE)

    fun isPlaceholderSynopsis(synopsis: String): Boolean {
        val trimmed = synopsis.trim()
        if (trimmed.isBlank()) return true
        if (trimmed.startsWith("Disponible en Mi TV +", ignoreCase = true)) return true
        if (trimmed.startsWith("Disponible en MultiVision", ignoreCase = true)) return true
        if (trimmed.startsWith("Continuar reproducción", ignoreCase = true)) return true
        if (PLACEHOLDER_EPISODE_REGEX.matches(trimmed.trimEnd('.', ' '))) return true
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
        if (NON_LATIN_SCRIPT_REGEX.containsMatchIn(trimmed)) return false

        val hasSpanishAccents = SPANISH_ACCENT_OR_PUNCT_REGEX.containsMatchIn(trimmed)
        val tokens = trimmed.lowercase()
            .split(WORD_SPLIT_REGEX)
            .filter { it.isNotBlank() }

        if (tokens.isEmpty()) return true

        val spanishHits = tokens.count { it in SPANISH_STOPWORDS }
        val foreignHits = tokens.count { it in FOREIGN_KEYWORDS }

        if (isTitle) {
            if (foreignHits > spanishHits) return false
            if (hasSpanishAccents || spanishHits > 0) return true
            // Single-word proper nouns or numeric titles are neutral unless foreign keyword matched
            if (tokens.size <= 1) return true
            return false
        }

        // Description / synopsis
        if (foreignHits > spanishHits + if (hasSpanishAccents) 1 else 0) return false
        if (hasSpanishAccents && foreignHits == 0) return true
        if (spanishHits >= 2 && foreignHits == 0) return true
        if (tokens.size >= 5 && spanishHits == 0 && !hasSpanishAccents) return false
        return spanishHits >= foreignHits
    }

    fun needsLocalization(rawTitle: String, rawSynopsis: String): Boolean {
        val cleanTitle = rawTitle.trim()
        val cleanSynopsis = rawSynopsis.trim()
        val hasRealSynopsis = !isPlaceholderSynopsis(cleanSynopsis)
        val synopsisSpanish = if (hasRealSynopsis) isLikelySpanishText(cleanSynopsis, isTitle = false) else true
        val synopsisLong = isSynopsisTooLong(cleanSynopsis)
        val titleSpanish = isLikelySpanishText(cleanTitle, isTitle = true)

        // If synopsis is clearly non-Spanish, always translate both title & synopsis together
        if (hasRealSynopsis && !synopsisSpanish) return true
        // If synopsis is long (even in Spanish), summarize it concisely
        if (synopsisLong) return true
        // If title itself looks non-Spanish (e.g. English multi-word title), translate title
        if (!titleSpanish) return true
        return false
    }

    fun compactLocally(text: String, maxChars: Int = MAX_COMPACT_SYNOPSIS_CHARS): String {
        val normalized = text.trim().replace(Regex("\\s+"), " ")
        if (normalized.length <= maxChars) return normalized
        // Try to end cleanly on a sentence boundary within maxChars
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
        private const val CACHE_FILE_NAME = "vod_ai_cache_v1.json"
        private const val MAX_DISK_CACHE_ENTRIES = 1200
        private const val PLACEHOLDER_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val FREE_TIER_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash"
        )
    }

    private val client: OkHttpClient = httpClient ?: OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(28, TimeUnit.SECONDS)
        .build()

    private val memoryCache = ConcurrentHashMap<String, VodLocalizedEntry>()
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
                    memoryCache[cacheKey] = VodLocalizedEntry(
                        cacheKey = cacheKey,
                        title = title,
                        synopsis = synopsis,
                        titleWasTranslated = obj.optBoolean("titleTranslated", false),
                        synopsisWasProcessed = obj.optBoolean("synopsisProcessed", false),
                        isAiGenerated = obj.optBoolean("isAi", true),
                        sourceFingerprint = fp
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "No se pudo leer caché de traducciones VOD: ${err.message}")
            }
        }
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
                memoryCache[cacheKey] = entry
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
            } else if (VodSpanishHeuristic.needsLocalization(req.rawTitle, req.rawSynopsis)) {
                if (inFlight[req.cacheKey] == null) {
                    pending += req
                }
            }
        }
        if (pending.isEmpty()) return out

        val batchResult = executeBatchCall(pending)
        val map = batchResult.getOrNull().orEmpty()
        if (map.isNotEmpty()) {
            memoryCache.putAll(map)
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
                val payloadJson = buildGeminiPayload(requests)
                var lastError: Throwable? = null

                for ((idx, modelId) in FREE_TIER_MODELS.withIndex()) {
                    try {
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
                                lastError = IllegalStateException("Respuesta vacía o inválida de $modelId")
                            } else {
                                Log.w(TAG, "Gemini $modelId HTTP ${resp.code}: ${rawBody.take(240)}")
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
                                        rateLimitedUntilMs = System.currentTimeMillis() + 18_000L
                                        lastError = IllegalStateException("Límite gratuito de Gemini alcanzado temporalmente.")
                                        if (idx < FREE_TIER_MODELS.lastIndex) {
                                            delay(350L)
                                        }
                                    }
                                    404, 500, 503 -> {
                                        lastError = IllegalStateException("Modelo $modelId no disponible (${resp.code})")
                                        if (idx < FREE_TIER_MODELS.lastIndex) {
                                            delay(250L)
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

    internal fun buildGeminiPayload(requests: List<VodLocalizationRequestItem>): String {
        val itemsJson = JSONArray()
        requests.forEach { item ->
            val hasRealSynopsis = !VodSpanishHeuristic.isPlaceholderSynopsis(item.rawSynopsis)
            itemsJson.put(
                JSONObject().apply {
                    put("id", item.cacheKey)
                    put("title", item.rawTitle.trim())
                    put("synopsis", if (hasRealSynopsis) item.rawSynopsis.trim().take(1800) else "")
                }
            )
        }

        val systemText = """
            Eres editor de un catálogo de cine y series en español latinoamericano.
            Para cada elemento VOD recibido en el arreglo JSON "items":
            1. "titleEs": Si el título original NO está en español, tradúcelo al español natural (o usa el título oficial en español si existe). Si el título es un nombre propio intraducible (ej. "Avatar", "Naruto") o ya está en español, consérvalo tal cual.
            2. "synopsisEs": Si "synopsis" viene vacío, devuélvelo vacío "". Si "synopsis" tiene texto:
               - Si NO está en español, tradúcelo al español natural.
               - RESUME la descripción para que sea compacta y visualmente limpia en móvil/TV: máximo 1 o 2 frases claras (entre 90 y 185 caracteres máximo), capturando la premisa principal sin spoilers.
            Devuelve EXCLUSIVAMENTE JSON válido que siga el esquema exacto con el mismo "id" de entrada.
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
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.2)
                    put("maxOutputTokens", 4096)
                    put("responseMimeType", "application/json")
                    put("responseSchema", schema)
                }
            )
        }.toString()
    }

    internal fun parseGeminiResponse(
        rawResponseBody: String,
        requests: List<VodLocalizationRequestItem>
    ): Map<String, VodLocalizedEntry> {
        val root = JSONObject(rawResponseBody)
        val candidates = root.optJSONArray("candidates") ?: return emptyMap()
        if (candidates.length() == 0) return emptyMap()
        val first = candidates.optJSONObject(0) ?: return emptyMap()
        val content = first.optJSONObject("content") ?: return emptyMap()
        val parts = content.optJSONArray("parts") ?: return emptyMap()
        val jsonText = buildString {
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                val t = p.optString("text", "")
                if (t.isNotBlank()) append(t)
            }
        }.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        if (jsonText.isBlank()) return emptyMap()

        val parsedJson = JSONObject(jsonText)
        val outItems = parsedJson.optJSONArray("items") ?: return emptyMap()
        val byKey = requests.associateBy { it.cacheKey }
        val result = linkedMapOf<String, VodLocalizedEntry>()

        for (i in 0 until outItems.length()) {
            val obj = outItems.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val req = byKey[id] ?: continue
            val rawTitle = req.rawTitle.trim()
            val rawSynopsis = req.rawSynopsis.trim()
            val titleEs = obj.optString("titleEs", "").trim().ifBlank { rawTitle }
            val hasRealSynopsis = !VodSpanishHeuristic.isPlaceholderSynopsis(rawSynopsis)
            val rawSynopsisEs = obj.optString("synopsisEs", "").trim()
            val synopsisEs = when {
                !hasRealSynopsis -> rawSynopsis
                rawSynopsisEs.isNotBlank() -> VodSpanishHeuristic.compactLocally(rawSynopsisEs, maxChars = 220)
                else -> VodSpanishHeuristic.compactLocally(rawSynopsis)
            }
            val fp = VodSpanishHeuristic.sourceFingerprint(req.rawTitle, req.rawSynopsis)
            result[id] = VodLocalizedEntry(
                cacheKey = id,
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
