package cu.mitvplus.raat.data.portal

import android.util.Log
import cu.mitvplus.raat.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

object VodMetadataLocalizer {

    private const val TAG = "VodMetadataLocalizer"
    private const val PRIMARY_MODEL = "gemini-4-hydrogen"
    private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L
    private const val GEMINI_API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val API_KEY_DEFAULT_PLACEHOLDER = "GEMINI_API_KEY_DEFAULT_VALUE"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val TRANSIENT_HTTP_STATUSES = setOf(429, 503, 504)
    private val NON_TRANSIENT_HTTP_STATUSES = setOf(400, 401, 403, 404)
    private val TRANSIENT_ERROR_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded"
    )

    private class GeminiHttpException(
        val statusCode: Int,
        override val message: String
    ) : IOException("Gemini HTTP $statusCode: $message")

    private val ENGLISH_STOPWORD_REGEX = Regex(
        """\b(the|and|of|in|to|for|is|are|was|were|by|at|an|it|she|with|from|into|out|up|when|where|which|while|after|before|their|they|them|this|that|these|those|have|has|had|been|being|will|would|could|should|about|between|through|under|over|against|during|without|within|because|who|whom|whose|his|her|its|our|your|man|men|woman|women|boy|girl|child|children|young|world|life|story|secret|secrets|family|friend|friends|dark|dead|death|war|love|loves|new|old|one|two|three|first|last|must|find|finds|discovers|becomes|forced|returns|tries|takes|makes|gets|goes|comes|sees|knows|lives|steals|follows|tells|fight|battle|journey|mystery|murder|crime|police|school|town|city|earth|human|time|year|years|day|days|night|home|set|based|true)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SPANISH_WORD_REGEX = Regex(
        """\b(el|la|los|las|un|una|unos|unas|del|al|con|para|por|entre|sobre|tras|desde|hasta|cuando|donde|quien|quienes|mientras|después|antes|durante|contra|hacia|según|pero|porque|aunque|como|sin|sus|este|esta|estos|estas|su|en|es|son|fue|era|tiene|tienen|está|están|todo|todos|toda|todas|junto|mediante|vida|historia|familia|mundo|ciudad|noche|día|días|años|año|nuevo|nueva|nuevos|nuevas|joven|hombre|mujer|muerte|guerra|amor|misterio|secreto|encuentra|descubre|intenta|debe|regresa|lucha|viaje|crimen|policía|disponible|temporada|episodio|sinopsis|película|serie|amigos)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SPANISH_DIACRITIC_REGEX = Regex("""[ñÑ¿¡]""")

    private val ENGLISH_GENRE_MAP = mapOf(
        "action" to "Acción",
        "adventure" to "Aventura",
        "animation" to "Animación",
        "biography" to "Biografía",
        "comedy" to "Comedia",
        "crime" to "Crimen",
        "documentary" to "Documental",
        "drama" to "Drama",
        "family" to "Familia",
        "fantasy" to "Fantasía",
        "film-noir" to "Cine negro",
        "history" to "Historia",
        "horror" to "Terror",
        "music" to "Música",
        "musical" to "Musical",
        "mystery" to "Misterio",
        "romance" to "Romance",
        "sci-fi" to "Ciencia ficción",
        "science fiction" to "Ciencia ficción",
        "short" to "Cortometraje",
        "sport" to "Deportes",
        "sports" to "Deportes",
        "superhero" to "Superhéroes",
        "thriller" to "Suspenso",
        "war" to "Bélica",
        "western" to "Wéstern",
        "kids" to "Infantil",
        "anime" to "Anime",
        "action & adventure" to "Acción y aventura",
        "sci-fi & fantasy" to "Ciencia ficción y fantasía",
        "war & politics" to "Guerra y política",
        "reality" to "Reality",
        "talk" to "Entrevistas",
        "news" to "Noticias",
        "soap" to "Telenovela"
    )

    data class LocalizedVodText(
        val titleEs: String,
        val synopsisEs: String,
        val genresEs: List<String>,
        val imdbSearchTitleEn: String? = null
    )

    sealed interface LocalizationResult {
        data class Success(val data: LocalizedVodText) : LocalizationResult
        data class Error(val message: String) : LocalizationResult
    }

    private val translationCache = ConcurrentHashMap<String, LocalizedVodText>()

    private const val SYSTEM_PROMPT =
        "Eres un traductor experto de catálogos de cine y televisión al español. " +
            "Traduce siempre el título y la sinopsis al español natural (neutro/hispanoamericano), " +
            "conservando nombres propios de personajes o lugares cuando corresponda. " +
            "Si ya se proporciona un título oficial en español en el catálogo que coincide con la obra, " +
            "úsalo o respétalo; si el título está en inglés u otro idioma, tradúcelo o adáptalo al español. " +
            "Traduce también los géneros al español. Responde únicamente usando el esquema JSON solicitado."

    private fun buildResponseSchemaJson(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("titleEs", JSONObject().apply {
                put("type", "STRING")
                put("description", "Título traducido o adaptado al español de forma natural.")
            })
            put("synopsisEs", JSONObject().apply {
                put("type", "STRING")
                put("description", "Sinopsis traducida al español natural, claro y fluido.")
            })
            put("genresEs", JSONObject().apply {
                put("type", "ARRAY")
                put("items", JSONObject().put("type", "STRING"))
                put("description", "Lista de géneros traducidos al español.")
            })
            put("imdbSearchTitleEn", JSONObject().apply {
                put("type", "STRING")
                put("description", "Título original en inglés exacto usado en IMDb.")
            })
        })
        put("required", JSONArray(listOf("titleEs", "synopsisEs")))
    }

    fun clearCacheForTest() {
        translationCache.clear()
    }

    private fun resolveApiKey(apiKeyOverride: String? = null): String {
        val candidate = (apiKeyOverride ?: BuildConfig.GEMINI_API_KEY).trim()
        return candidate.takeUnless {
            it.isEmpty() || it.equals(API_KEY_DEFAULT_PLACEHOLDER, ignoreCase = true)
        }.orEmpty()
    }

    fun translateKnownGenre(rawGenre: String): String {
        val clean = rawGenre.trim()
        if (clean.isEmpty()) return ""
        return ENGLISH_GENRE_MAP[clean.lowercase()] ?: clean
    }

    fun isClearlySpanish(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val spanishWordHits = SPANISH_WORD_REGEX.findAll(clean).count()
        val englishHits = ENGLISH_STOPWORD_REGEX.findAll(clean).count()
        val hasDistinctSpanishChar = SPANISH_DIACRITIC_REGEX.containsMatchIn(clean)
        val hasAccent = clean.any { it in "áéíóúüÁÉÍÓÚÜ" }
        return when {
            spanishWordHits >= 2 && spanishWordHits > englishHits -> true
            spanishWordHits >= 1 && (hasDistinctSpanishChar || hasAccent) && englishHits == 0 -> true
            hasDistinctSpanishChar && englishHits == 0 -> true
            else -> false
        }
    }

    fun looksEnglish(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 3) return false
        val spanishWordHits = SPANISH_WORD_REGEX.findAll(clean).count()
        val englishHits = ENGLISH_STOPWORD_REGEX.findAll(clean).count()
        if (isClearlySpanish(clean)) {
            return false
        }
        return when {
            englishHits >= 2 && englishHits >= spanishWordHits -> true
            englishHits >= 1 && englishHits >= spanishWordHits && !SPANISH_DIACRITIC_REGEX.containsMatchIn(clean) -> true
            else -> false
        }
    }

    fun needsSpanishTranslation(
        title: String,
        synopsis: String,
        genres: List<String> = emptyList()
    ): Boolean {
        if (looksEnglish(title)) return true
        if (looksEnglish(synopsis)) return true
        if (genres.any { g ->
                val clean = g.trim()
                clean.isNotEmpty() && ENGLISH_GENRE_MAP.containsKey(clean.lowercase())
            }
        ) {
            // If only genres are English, we can map known genres deterministically unless title/synopsis also look English
            return looksEnglish(title) || looksEnglish(synopsis)
        }
        return false
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is SocketTimeoutException) return true
        if (e is GeminiHttpException) {
            if (e.statusCode in NON_TRANSIENT_HTTP_STATUSES) return false
            if (e.statusCode in TRANSIENT_HTTP_STATUSES) return true
            val lower = e.message.lowercase()
            return TRANSIENT_ERROR_PHRASES.any { it in lower }
        }
        return false
    }

    private suspend fun executeGenerateContent(
        client: OkHttpClient,
        apiKey: String,
        modelName: String,
        thinkingLevel: String,
        prompt: String
    ): String {
        val payload = JSONObject().apply {
            put("system_instruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("responseSchema", buildResponseSchemaJson())
                put("maxOutputTokens", 4096)
                put("thinkingConfig", JSONObject().apply {
                    put("thinkingLevel", thinkingLevel)
                })
            })
        }

        val req = Request.Builder()
            .url("$GEMINI_API_BASE_URL/$modelName:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return DnsXResolver.executeCancellable(client, req).use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val parsedError = runCatching {
                    JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("").ifBlank { rawBody.take(240) }
                throw GeminiHttpException(resp.code, parsedError.ifBlank { resp.message })
            }
            extractCandidateJsonText(rawBody)
        }
    }

    private fun extractCandidateJsonText(rawResponse: String): String {
        if (rawResponse.isBlank()) return ""
        val root = JSONObject(rawResponse)
        val candidates = root.optJSONArray("candidates") ?: return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val text = part.optString("text", "")
                if (text.isNotEmpty()) append(text)
            }
        }.trim()
    }

    private suspend fun runWithFallback(
        client: OkHttpClient,
        apiKey: String,
        prompt: String
    ): String {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                executeGenerateContent(
                    client = client,
                    apiKey = apiKey,
                    modelName = PRIMARY_MODEL,
                    thinkingLevel = "LOW",
                    prompt = prompt
                )
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary translation model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary translation model hit transient error; falling back", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) {
            executeGenerateContent(
                client = client,
                apiKey = apiKey,
                modelName = FALLBACK_MODEL,
                thinkingLevel = "MINIMAL",
                prompt = prompt
            )
        }
    }

    suspend fun translateToSpanish(
        sourceTitle: String,
        sourceSynopsis: String,
        sourceGenres: List<String>,
        catalogSpanishTitleHint: String? = null,
        year: Int = 0,
        isSeries: Boolean = false,
        client: OkHttpClient = DnsXResolver.portalOkHttpClient(),
        apiKeyOverride: String? = null
    ): LocalizationResult {
        val apiKey = resolveApiKey(apiKeyOverride)
        if (apiKey.isEmpty()) {
            return LocalizationResult.Error("GEMINI_API_KEY no configurada.")
        }

        val cleanTitle = sourceTitle.trim()
        val cleanSynopsis = sourceSynopsis.trim()
        val cacheKey = buildString {
            append(cleanTitle)
            append('|')
            append(cleanSynopsis.hashCode())
            append('|')
            append(catalogSpanishTitleHint.orEmpty().trim())
            append('|')
            append(year)
        }
        translationCache[cacheKey]?.let { cached ->
            return LocalizationResult.Success(cached)
        }

        val prompt = buildString {
            appendLine("Traduce al español la ficha de esta ${if (isSeries) "serie" else "película"}:")
            appendLine("- Título fuente (IMDb/original): $cleanTitle")
            if (!catalogSpanishTitleHint.isNullOrBlank() &&
                !catalogSpanishTitleHint.equals(cleanTitle, ignoreCase = true)
            ) {
                appendLine("- Título de referencia en catálogo: $catalogSpanishTitleHint")
            }
            if (year in 1900..2100) {
                appendLine("- Año: $year")
            }
            if (sourceGenres.isNotEmpty()) {
                appendLine("- Géneros fuente: ${sourceGenres.joinToString(", ")}")
            }
            if (cleanSynopsis.isNotBlank()) {
                appendLine("- Sinopsis fuente: $cleanSynopsis")
            } else {
                appendLine("- Sinopsis fuente: (vacía)")
            }
            appendLine()
            appendLine("Instrucciones:")
            appendLine("1. En titleEs devuelve el título en español natural.")
            appendLine("2. En synopsisEs devuelve la sinopsis completa traducida al español (o cadena vacía si no había sinopsis).")
            appendLine("3. En genresEs devuelve la lista de géneros traducidos al español.")
            appendLine("4. En imdbSearchTitleEn devuelve el título en inglés/original para buscar en IMDb.")
        }

        return try {
            val jsonString = runWithFallback(
                client = client,
                apiKey = apiKey,
                prompt = prompt
            )
            if (jsonString.isBlank()) {
                return LocalizationResult.Error("El servicio de traducción devolvió una respuesta vacía.")
            }
            val json = JSONObject(jsonString)
            val titleEs = json.optString("titleEs", "").trim().ifEmpty {
                catalogSpanishTitleHint?.takeIf { it.isNotBlank() && !looksEnglish(it) } ?: cleanTitle
            }
            val synopsisEs = json.optString("synopsisEs", "").trim().ifEmpty {
                if (isClearlySpanish(cleanSynopsis)) cleanSynopsis else ""
            }
            val genresArr = json.optJSONArray("genresEs")
            val genresEs = buildList {
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        genresArr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                }
            }.ifEmpty {
                sourceGenres.map(::translateKnownGenre).filter { it.isNotEmpty() }
            }
            val imdbSearchTitleEn = json.optString("imdbSearchTitleEn", "").trim().takeIf { it.isNotEmpty() }

            val localized = LocalizedVodText(
                titleEs = titleEs,
                synopsisEs = synopsisEs,
                genresEs = genresEs,
                imdbSearchTitleEn = imdbSearchTitleEn
            )
            translationCache[cacheKey] = localized
            LocalizationResult.Success(localized)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Translation timed out after fallback attempt", e)
            LocalizationResult.Error("Tiempo de espera agotado al traducir la ficha al español.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Translation failed", e)
            LocalizationResult.Error(e.localizedMessage ?: "No se pudo traducir la ficha al español.")
        }
    }

    suspend fun resolveOriginalEnglishTitleForImdb(
        spanishTitle: String,
        year: Int = 0,
        isSeries: Boolean = false,
        client: OkHttpClient = DnsXResolver.portalOkHttpClient(),
        apiKeyOverride: String? = null
    ): String? {
        val apiKey = resolveApiKey(apiKeyOverride)
        if (apiKey.isEmpty()) return null
        val clean = spanishTitle.trim()
        if (clean.length < 2) return null
        val prompt = buildString {
            append("Indica el título original o en inglés usado en IMDb para esta ")
            append(if (isSeries) "serie" else "película")
            append(": \"$clean\"")
            if (year in 1900..2100) append(" ($year)")
            append(". Devuelve titleEs en español, synopsisEs vacío, y el título de IMDb en imdbSearchTitleEn.")
        }
        return try {
            val jsonString = runWithFallback(
                client = client,
                apiKey = apiKey,
                prompt = prompt
            )
            if (jsonString.isBlank()) return null
            JSONObject(jsonString).optString("imdbSearchTitleEn", "").trim().takeIf { it.isNotEmpty() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Failed to infer English IMDb title for '$clean'", e)
            null
        }
    }
}
