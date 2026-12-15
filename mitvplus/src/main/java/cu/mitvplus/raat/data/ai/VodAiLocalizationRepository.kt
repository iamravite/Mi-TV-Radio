package cu.mitvplus.raat.data.ai

import android.util.Log
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.portal.DnsXResolver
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
    fun isRateLimitedNow(): Boolean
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

    private val UNIQUELY_SPANISH_MARKERS = setOf(
        "el", "los", "las", "del", "pero", "porque", "aunque", "mientras",
        "después", "despues", "también", "tambien", "años", "hacia", "hasta",
        "desde", "está", "están", "estan", "tiene", "tienen", "puede", "pueden",
        "nuestro", "nuestra", "nuestros", "nuestras", "película", "pelicula",
        "temporada", "episodio", "capítulo", "capitulo", "hombre", "mujer",
        "niño", "niña", "niños", "niñas", "joven", "jóvenes", "regreso",
        "venganza", "muerte", "guerra", "noche", "días", "dias", "ciudad",
        "hijos", "hermanos", "amigos", "chico", "chica", "último", "última",
        "nuevo", "nueva", "nuevos", "nuevas", "pequeño", "pequeña", "corazón",
        "sueño", "sueños", "todo", "todos", "toda", "todas", "muy", "y", "con",
        "por", "para", "sin", "sobre", "entre", "quien", "donde", "cuando",
        "sus", "eran", "fue", "historia", "mundo", "vida", "familia", "secreto",
        "secretos", "verdad", "destino", "peligro", "casa", "amor", "tiempo"
    )

    private val FOREIGN_KEYWORDS = setOf(
        // English words (strictly non-Spanish)
        "the", "and", "of", "in", "to", "an", "is", "are", "was", "were", "be",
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
        "uprising", "unholy", "trinity", "running", "trick", "treat", "gorge",
        "get", "gets", "got", "try", "tries", "trying", "go", "goes", "going", "gone",
        "come", "comes", "coming", "came", "live", "living", "lived", "work", "works",
        "working", "worked", "help", "helps", "helping", "helped", "save", "saves",
        "saving", "saved", "kill", "kills", "killing", "killed", "set", "sets",
        "high", "low", "big", "small", "great", "little", "real", "true", "false",
        "same", "different", "own", "self", "within", "upon",
        "warfare", "novocaine", "badlands", "accountant", "amateur", "working",
        "thunderbolts", "bloodlines", "conjuring", "rebirth", "housemaid", "predator",
        "nowhere", "deliver", "regretting", "caught", "stealing", "freakier", "friday",
        "naked", "gun", "steps", "summer", "snow", "white", "knights", "unicorn",
        "dawn", "eyes", "brave", "thieves", "risk", "flight", "wolf", "rites", "wild",
        "inside", "quiet", "place", "kingdom", "apes", "boys", "ride", "die", "crow",
        "blink", "twice", "speak", "strangers", "longlegs", "monkey", "substance",
        "electric", "state", "minecraft", "impossible", "reckoning", "legends", "train",
        "dragon", "materialists", "later", "smurfs", "know", "what", "fantastic",
        "four", "nobody", "slayer", "bold", "beautiful", "roofman", "phone",
        "springsteen", "zootopia", "anaconda", "sponge", "supreme",
        "christmas", "eve", "belle", "holiday", "holidays", "santa", "claus",
        "winter", "miracle", "gift", "gifts", "wish", "wishes", "angel", "angels",
        "snow", "mistletoe", "wedding", "bride", "groom", "royal", "kiss",
        "everything", "nothing", "something", "someone", "anyone", "everyone",
        "meet", "meets", "met", "finding", "falling", "loving", "missing",
        "saving", "chasing", "dream", "dreams", "hope", "faith", "joy",
        "merry", "happy", "sweet", "perfect", "pretty", "lovely", "wonderful",
        "handsome", "lucky", "crazy", "best", "worst", "better", "ever",
        "season", "seasons", "until", "although", "though", "since", "once",
        "soon", "here", "there", "then", "now", "again", "away", "town",
        "need", "needs", "needed", "want", "wants", "wanted", "loves", "loved",
        "falls", "fell", "decides", "decide", "decided", "plans", "planned",
        "returned", "spends", "spend", "spent", "arrives", "arrive", "arrived",
        "brings", "brought", "helped", "tried", "keeps", "keep", "kept",
        "starts", "start", "started", "ends", "end", "ended", "party", "planner",
        "business", "company", "dog", "cat", "puppy", "shop", "store", "bakery",
        "inn", "farm", "ranch", "spirit", "magical", "romantic", "why", "how",
        // Portuguese / French / Italian / German signals (distinct from Spanish)
        "não", "nao", "você", "voce", "uma", "um", "são", "sao", "pelo", "pela",
        "pelos", "pelas", "dos", "das", "mais", "muito", "também", "tambem", "seu",
        "sua", "seus", "suas", "após", "apos", "ainda", "onde", "ponta", "crime",
        "les", "des", "une", "dans", "pour", "avec", "est", "sont", "qui", "sur",
        "pas", "nous", "vous", "leur", "leurs", "comme", "mais", "chez", "sous",
        "che", "di", "il", "gli", "della", "dello", "sono", "nel", "nella",
        "und", "der", "die", "das", "ein", "eine", "einer", "mit", "für", "fur",
        "ist", "sind", "auf", "nicht", "nach", "über", "uber"
    )

    private fun hasSpanishStrongMarker(text: String): Boolean {
        for (i in 0 until text.length) {
            when (text[i]) {
                'á', 'í', 'ó', 'ú', 'ü', 'ñ',
                'Á', 'Í', 'Ó', 'Ú', 'Ü', 'Ñ',
                '¿', '¡' -> return true
            }
        }
        return false
    }

    private fun hasSpanishAccentAny(text: String): Boolean {
        if (hasSpanishStrongMarker(text)) return true
        for (i in 0 until text.length) {
            if (text[i] == 'é' || text[i] == 'É') return true
        }
        return false
    }

    private fun hasNonSpanishLatinDiacritic(text: String): Boolean {
        for (i in 0 until text.length) {
            when (text[i]) {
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

    private val STRICT_ENGLISH_GRAMMAR = setOf(
        "the", "and", "of", "in", "to", "an", "is", "are", "was", "were", "be",
        "been", "being", "with", "for", "from", "into", "by", "on", "at", "that",
        "this", "these", "those", "who", "whom", "whose", "which", "when", "where",
        "while", "after", "before", "about", "against", "between", "through", "during",
        "my", "his", "her", "their", "its", "your", "our", "they", "them", "she", "he",
        "you", "we", "it", "but", "not", "or", "as", "has", "have", "had", "will",
        "would", "shall", "should", "can", "could", "must", "may", "might", "do",
        "does", "did"
    )

    fun hasClearForeignSignal(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return false
        if (containsNonLatinScript(trimmed)) return true
        if (hasNonSpanishLatinDiacritic(trimmed)) return true
        val tokens = tokenizeLowerWords(trimmed)
        return tokens.any { it in FOREIGN_KEYWORDS }
    }

    fun hasStrongEnglishGrammarSignal(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return false
        if (containsNonLatinScript(trimmed)) return true
        if (hasNonSpanishLatinDiacritic(trimmed)) return true
        val tokens = tokenizeLowerWords(trimmed)
        return tokens.any { it in STRICT_ENGLISH_GRAMMAR }
    }

    fun countSpanishMarkers(text: String): Int {
        val tokens = tokenizeLowerWords(text)
        return tokens.count { it in UNIQUELY_SPANISH_MARKERS }
    }

    fun isLikelySpanishText(text: String, isTitle: Boolean = false): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return true
        if (containsNonLatinScript(trimmed)) return false
        if (hasNonSpanishLatinDiacritic(trimmed)) return false

        val tokens = tokenizeLowerWords(trimmed)
        if (tokens.isEmpty()) return true
        if (tokens.all { tok -> tok.all { it.isDigit() } }) return true

        val foreignHits = tokens.count { it in FOREIGN_KEYWORDS }
        if (foreignHits > 0) return false

        val spanishHits = tokens.count { it in UNIQUELY_SPANISH_MARKERS }
        val hasStrongAccent = hasSpanishStrongMarker(trimmed)
        val hasAnyAccent = hasSpanishAccentAny(trimmed)

        if (isTitle) {
            if (tokens.size == 1) {
                val single = tokens[0]
                if (single.length <= 2) return true
                if (single.length <= 4 && single.any { it.isDigit() }) return true
                return hasStrongAccent || single in UNIQUELY_SPANISH_MARKERS
            }
            if (hasStrongAccent && spanishHits >= 1) return true
            if (spanishHits >= 2) return true
            return hasStrongAccent && tokens.size <= 3
        }

        // Description / synopsis: only skip Gemini if undeniably Spanish
        if (tokens.size < 3) {
            return hasStrongAccent || spanishHits >= 1
        }
        if (hasStrongAccent && spanishHits >= 2) return true
        val spanishRatio = spanishHits.toFloat() / tokens.size.toFloat()
        return spanishHits >= 3 && (hasAnyAccent || spanishRatio >= 0.20f)
    }

    fun needsLocalization(rawTitle: String, rawSynopsis: String): Boolean {
        val cleanTitle = rawTitle.trim()
        val cleanSynopsis = rawSynopsis.trim()
        val hasRealSynopsis = !isPlaceholderSynopsis(cleanSynopsis)
        val titleSpanish = isLikelySpanishText(cleanTitle, isTitle = true)
        val synopsisSpanish = if (hasRealSynopsis) isLikelySpanishText(cleanSynopsis, isTitle = false) else true
        return !titleSpanish || (hasRealSynopsis && !synopsisSpanish)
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
        private const val CACHE_FILE_NAME = "vod_ai_cache_v5.json"
        private const val MAX_DISK_CACHE_ENTRIES = 2500
        private const val PLACEHOLDER_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val FREE_TIER_MODELS = listOf(
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash"
        )
    }

    private val client: OkHttpClient by lazy {
        httpClient ?: DnsXResolver.sharedOkHttpClient().newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()
    }

    private val memoryCache = ConcurrentHashMap<String, VodLocalizedEntry>()
    private val outputFingerprints = ConcurrentHashMap<String, String>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Result<VodLocalizedEntry>>>()
    private val diskMutex = Mutex()
    private val apiSemaphore = Semaphore(3)

    @Volatile
    private var diskLoaded = false

    @Volatile
    private var rateLimitedUntilMs = 0L

    override fun hasConfiguredApiKey(): Boolean {
        val key = apiKeyProvider().trim()
        return key.isNotEmpty() && !key.equals(PLACEHOLDER_KEY, ignoreCase = true)
    }

    override fun isRateLimitedNow(): Boolean = System.currentTimeMillis() < rateLimitedUntilMs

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
                    if (isEntryCompleteSpanish(entry)) {
                        memoryCache[cacheKey] = entry
                        obj.optString("outFp", "").takeIf { it.isNotBlank() }?.let { outFp ->
                            outputFingerprints[cacheKey] = outFp
                        }
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "No se pudo leer caché de traducciones VOD: ${err.message}")
            }
        }
    }

    private fun isEntryCompleteSpanish(entry: VodLocalizedEntry): Boolean {
        val hasRealSynopsis = !VodSpanishHeuristic.isPlaceholderSynopsis(entry.synopsis)
        val titleWords = entry.title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val titleOk = entry.title.isNotBlank() &&
            !VodSpanishHeuristic.hasStrongEnglishGrammarSignal(entry.title) && (
            VodSpanishHeuristic.isLikelySpanishText(entry.title, isTitle = true) ||
                (entry.titleWasTranslated && (!VodSpanishHeuristic.hasClearForeignSignal(entry.title) || VodSpanishHeuristic.countSpanishMarkers(entry.title) >= 1)) ||
                (entry.isAiGenerated && titleWords.size <= 1 && !VodSpanishHeuristic.hasClearForeignSignal(entry.title))
            )
        val synopsisOk = !hasRealSynopsis || (
            !VodSpanishHeuristic.hasStrongEnglishGrammarSignal(entry.synopsis) && (
                VodSpanishHeuristic.isLikelySpanishText(entry.synopsis, isTitle = false) ||
                    (entry.synopsisWasProcessed && VodSpanishHeuristic.countSpanishMarkers(entry.synopsis) >= 2)
                )
            )
        return titleOk && synopsisOk
    }

    private fun needsTitleRepair(rawTitle: String, candidateTitle: String): Boolean {
        val raw = rawTitle.trim()
        val cand = candidateTitle.trim()
        if (raw.isBlank()) return false
        if (cand.isBlank()) return true
        if (VodSpanishHeuristic.hasStrongEnglishGrammarSignal(cand)) return true
        if (cand.equals(raw, ignoreCase = true) && !VodSpanishHeuristic.isLikelySpanishText(raw, isTitle = true)) {
            val words = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size >= 2 || VodSpanishHeuristic.hasClearForeignSignal(raw)) return true
        }
        if (VodSpanishHeuristic.hasClearForeignSignal(cand) && VodSpanishHeuristic.countSpanishMarkers(cand) == 0) {
            return true
        }
        return false
    }

    private fun needsSynopsisRepair(rawSynopsis: String, candidateSynopsis: String): Boolean {
        val raw = rawSynopsis.trim()
        if (VodSpanishHeuristic.isPlaceholderSynopsis(raw)) return false
        val cand = candidateSynopsis.trim()
        if (cand.isBlank() || VodSpanishHeuristic.isPlaceholderSynopsis(cand)) return true
        if (VodSpanishHeuristic.hasStrongEnglishGrammarSignal(cand)) return true
        if (cand.equals(raw, ignoreCase = true) && !VodSpanishHeuristic.isLikelySpanishText(raw, isTitle = false)) {
            return true
        }
        if (!VodSpanishHeuristic.isLikelySpanishText(cand, isTitle = false) &&
            VodSpanishHeuristic.countSpanishMarkers(cand) < 2
        ) {
            return true
        }
        return false
    }

    private fun recordResolvedEntry(entry: VodLocalizedEntry) {
        if (!isEntryCompleteSpanish(entry)) return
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
                                outputFingerprints[entry.cacheKey]?.let { put("outFp", it) }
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
        return if (existing.sourceFingerprint == fp && isEntryCompleteSpanish(existing)) existing else null
    }

    override fun isAlreadyResolvedOutput(cacheKey: String, title: String, synopsis: String): Boolean {
        ensureDiskCacheLoadedSync()
        val fp = VodSpanishHeuristic.sourceFingerprint(title, synopsis)
        val cached = memoryCache[cacheKey]
        if (cached != null && cached.sourceFingerprint == fp && isEntryCompleteSpanish(cached)) {
            return true
        }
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
            peekCached(cacheKey, rawTitle, rawSynopsis)?.let {
                if (isEntryCompleteSpanish(it)) return Result.success(it)
            }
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
                requests = listOf(VodLocalizationRequestItem(cacheKey, rawTitle, rawSynopsis)),
                isPrioritySingle = true
            )
            var entry = result.getOrNull()?.get(cacheKey)
            if (entry != null) {
                val repairTitle = needsTitleRepair(rawTitle, entry.title)
                val repairSynopsis = needsSynopsisRepair(rawSynopsis, entry.synopsis)
                if (repairTitle || repairSynopsis) {
                    val repaired = executeSingleRepairCall(
                        cacheKey = cacheKey,
                        rawTitle = rawTitle,
                        rawSynopsis = rawSynopsis,
                        existingEntry = entry,
                        repairTitle = repairTitle,
                        repairSynopsis = repairSynopsis
                    )
                    if (repaired != null) {
                        entry = repaired
                    }
                }
            }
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
            if (cached != null && isEntryCompleteSpanish(cached)) {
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

        val batchResult = executeBatchCall(pending, isPrioritySingle = false)
        val map = batchResult.getOrNull().orEmpty()
        if (map.isNotEmpty()) {
            map.values.forEach { recordResolvedEntry(it) }
            out.putAll(map)
            persistDiskCache()
        }
        return out
    }

    private suspend fun executeBatchCall(
        requests: List<VodLocalizationRequestItem>,
        isPrioritySingle: Boolean
    ): Result<Map<String, VodLocalizedEntry>> {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty() || apiKey.equals(PLACEHOLDER_KEY, ignoreCase = true)) {
            return Result.failure(MissingGeminiApiKeyException())
        }
        val waitRemainingMs = rateLimitedUntilMs - System.currentTimeMillis()
        if (waitRemainingMs > 0L) {
            if (!isPrioritySingle) {
                return Result.failure(IllegalStateException("Límite temporal de Gemini API alcanzado. Intenta en unos segundos."))
            }
            delay(waitRemainingMs.coerceAtMost(1_200L))
        }

        return apiSemaphore.withPermit {
            withContext(Dispatchers.IO) {
                var lastError: Throwable? = null
                var sawRateLimit = false
                var bestPartial: Map<String, VodLocalizedEntry>? = null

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
                                    val incomplete = parsed.values.any { parsedEntry ->
                                        val req = requests.firstOrNull { it.cacheKey == parsedEntry.cacheKey }
                                        !isEntryCompleteSpanish(parsedEntry) ||
                                            (req != null && (
                                                needsTitleRepair(req.rawTitle, parsedEntry.title) ||
                                                    needsSynopsisRepair(req.rawSynopsis, parsedEntry.synopsis)
                                                ))
                                    } || parsed.size < requests.size
                                    if (!incomplete || idx == FREE_TIER_MODELS.lastIndex) {
                                        return@withContext Result.success(parsed)
                                    }
                                    bestPartial = parsed
                                    lastError = IllegalStateException("Traducción parcial en $modelId, reintentando modelo")
                                } else {
                                    Log.w(TAG, "Gemini $modelId devolvió respuesta no parseable: ${rawBody.take(260)}")
                                    lastError = IllegalStateException("Respuesta vacía o inválida de $modelId")
                                }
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
                                        sawRateLimit = true
                                        lastError = IllegalStateException("Límite gratuito de Gemini alcanzado temporalmente.")
                                        if (idx < FREE_TIER_MODELS.lastIndex) {
                                            delay(250L)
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

                bestPartial?.let {
                    return@withContext Result.success(it)
                }
                if (sawRateLimit) {
                    rateLimitedUntilMs = System.currentTimeMillis() + 5_000L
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
                    put("synopsis", if (hasRealSynopsis) item.rawSynopsis.trim().take(3500) else "")
                }
            )
        }

        val systemText = """
            Eres traductor profesional obligatorio de un catálogo de cine y series al idioma ESPAÑOL (español neutro/latinoamericano natural).
            Para CADA elemento en el arreglo JSON "items", DEBES traducir OBLIGATORIAMENTE TANTO "title" como "synopsis" al ESPAÑOL:
            1. "titleEs": Traduce SIEMPRE el título ("title") completo al ESPAÑOL natural.
               - PROHIBIDO devolver el título en inglés o en otro idioma extranjero, incluso si la película no tiene título oficial conocido en español: tradúcelo al español igualmente (ejemplos: "All for Christmas" -> "Todo por la Navidad", "A Belle for Christmas" -> "Una bella para Navidad", "All About Christmas Eve" -> "Todo sobre la víspera de Navidad", "Bring Her Back" -> "Haz que regrese", "The Gorge" -> "El desfiladero", "Sinners" -> "Pecadores").
               - Solo deja palabras sin cambiar si YA están en español o si es únicamente un nombre propio de una sola palabra sin palabras en inglés.
            2. "synopsisEs": Si "synopsis" viene vacío "", devuélvelo vacío "". Si "synopsis" tiene texto:
               - Traduce OBLIGATORIAMENTE TODA la descripción completa al ESPAÑOL natural, oración por oración, de principio a fin.
               - PROHIBIDO devolver la descripción en inglés, dejarla vacía, resumirla, acortarla o omitir detalles o frases de la trama.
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
            put("temperature", 0.15)
            put("maxOutputTokens", 8192)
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

    private suspend fun executeSingleRepairCall(
        cacheKey: String,
        rawTitle: String,
        rawSynopsis: String,
        existingEntry: VodLocalizedEntry,
        repairTitle: Boolean,
        repairSynopsis: Boolean
    ): VodLocalizedEntry? {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty() || apiKey.equals(PLACEHOLDER_KEY, ignoreCase = true)) return null
        val reqItem = VodLocalizationRequestItem(
            cacheKey = cacheKey,
            rawTitle = rawTitle,
            rawSynopsis = rawSynopsis
        )
        val hasRealSynopsis = !VodSpanishHeuristic.isPlaceholderSynopsis(rawSynopsis)
        val repairSystem = buildString {
            appendLine("Eres un traductor estricto al ESPAÑOL. El intento anterior dejó texto sin traducir.")
            if (repairTitle) {
                appendLine("- 'titleEs' DEBE ser una traducción completa al español de '$rawTitle'. NO repitas palabras en inglés como 'Christmas', 'Eve', 'For', 'About', 'All', 'A', 'Belle'. Tradúcelo completamente al español.")
            } else {
                appendLine("- Mantén 'titleEs' como '${existingEntry.title}'.")
            }
            if (repairSynopsis && hasRealSynopsis) {
                appendLine("- 'synopsisEs' DEBE ser la traducción completa al español de toda la sinopsis. PROHIBIDO devolver texto en inglés o vacío.")
            } else {
                appendLine("- Mantén 'synopsisEs' como '${existingEntry.synopsis}'.")
            }
            append("Devuelve SOLO JSON válido según el esquema.")
        }
        val itemJson = JSONObject().apply {
            put("id", cacheKey)
            put("title", rawTitle.trim())
            put("synopsis", if (hasRealSynopsis) rawSynopsis.trim().take(3500) else "")
        }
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
        val payloadJson = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", repairSystem) })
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
                                put(JSONObject().apply {
                                    put("text", JSONObject().apply {
                                        put("items", JSONArray().apply { put(itemJson) })
                                    }.toString())
                                })
                            })
                        }
                    )
                }
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.2)
                    put("maxOutputTokens", 8192)
                    put("responseMimeType", "application/json")
                    put("responseSchema", schema)
                }
            )
        }.toString()

        return apiSemaphore.withPermit {
            withContext(Dispatchers.IO) {
                for (modelId in FREE_TIER_MODELS.take(2)) {
                    val modelPayload = JSONObject(payloadJson).apply {
                        if (modelId.startsWith("gemini-2.5", ignoreCase = true)) {
                            optJSONObject("generationConfig")?.put(
                                "thinkingConfig",
                                JSONObject().apply { put("thinkingBudget", 0) }
                            )
                        }
                    }.toString()
                    val result = runCatching {
                        val req = Request.Builder()
                            .url("$BASE_URL/$modelId:generateContent")
                            .addHeader("Content-Type", "application/json")
                            .addHeader("x-goog-api-key", apiKey)
                            .post(modelPayload.toRequestBody(JSON_MEDIA_TYPE))
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val body = resp.body?.string().orEmpty()
                            parseGeminiResponse(body, listOf(reqItem))[cacheKey]
                        }
                    }.getOrNull() ?: continue

                    val mergedTitle = if (!repairTitle) {
                        existingEntry.title
                    } else if (!needsTitleRepair(rawTitle, result.title)) {
                        result.title
                    } else if (!result.title.equals(rawTitle.trim(), ignoreCase = true)) {
                        result.title
                    } else {
                        existingEntry.title
                    }

                    val mergedSynopsis = if (!repairSynopsis || !hasRealSynopsis) {
                        existingEntry.synopsis
                    } else if (!needsSynopsisRepair(rawSynopsis, result.synopsis)) {
                        result.synopsis
                    } else if (!result.synopsis.equals(rawSynopsis.trim(), ignoreCase = true) && result.synopsis.isNotBlank()) {
                        result.synopsis
                    } else {
                        existingEntry.synopsis
                    }

                    val merged = VodLocalizedEntry(
                        cacheKey = cacheKey,
                        title = mergedTitle,
                        synopsis = mergedSynopsis,
                        titleWasTranslated = !mergedTitle.equals(rawTitle.trim(), ignoreCase = true),
                        synopsisWasProcessed = hasRealSynopsis && !mergedSynopsis.equals(rawSynopsis.trim(), ignoreCase = true),
                        isAiGenerated = true,
                        sourceFingerprint = existingEntry.sourceFingerprint
                    )
                    if (!needsTitleRepair(rawTitle, merged.title) && !needsSynopsisRepair(rawSynopsis, merged.synopsis)) {
                        return@withContext merged
                    }
                    if (merged != existingEntry) {
                        return@withContext merged
                    }
                }
                null
            }
        }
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
                rawSynopsisEs.isNotBlank() -> rawSynopsisEs
                else -> rawSynopsis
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
    "Falta configurar GEMINI_API_KEY en el panel Secrets para traducir con Gemini."
)

fun seasonCacheKey(mediaId: String, seasonNumber: Int): String = "${mediaId}::season_$seasonNumber"
fun episodeCacheKey(mediaId: String, episodeId: String): String = "${mediaId}::ep_$episodeId"
