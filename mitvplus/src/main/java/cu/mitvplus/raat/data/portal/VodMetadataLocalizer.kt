package cu.mitvplus.raat.data.portal

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object VodMetadataLocalizer {

    private const val TAG = "VodMetadataLocalizer"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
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

    private val translationSchema = Schema.obj(
        properties = mapOf(
            "titleEs" to Schema.string(
                description = "Título traducido o adaptado al español de forma natural."
            ),
            "synopsisEs" to Schema.string(
                description = "Sinopsis traducida al español natural, claro y fluido."
            ),
            "genresEs" to Schema.array(
                items = Schema.string(),
                description = "Lista de géneros traducidos al español."
            ),
            "imdbSearchTitleEn" to Schema.string(
                description = "Título original en inglés exacto usado en IMDb."
            )
        ),
        optionalProperties = listOf("genresEs", "imdbSearchTitleEn")
    )

    private val systemPrompt = content {
        text(
            "Eres un traductor experto de catálogos de cine y televisión al español. " +
                "Traduce siempre el título y la sinopsis al español natural (neutro/hispanoamericano), " +
                "conservando nombres propios de personajes o lugares cuando corresponda. " +
                "Si ya se proporciona un título oficial en español en el catálogo que coincide con la obra, " +
                "úsalo o respétalo; si el título está en inglés u otro idioma, tradúcelo o adáptalo al español. " +
                "Traduce también los géneros al español. Responde únicamente usando el esquema JSON solicitado."
        )
    }

    private fun translationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = translationSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = translationConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = translationConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    fun clearCacheForTest() {
        translationCache.clear()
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

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary translation model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary translation model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun translateToSpanish(
        sourceTitle: String,
        sourceSynopsis: String,
        sourceGenres: List<String>,
        catalogSpanishTitleHint: String? = null,
        year: Int = 0,
        isSeries: Boolean = false
    ): LocalizationResult {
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
            val jsonString = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }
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
        isSeries: Boolean = false
    ): String? {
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
            val jsonString = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }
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
