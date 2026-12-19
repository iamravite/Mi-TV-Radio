package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class TranslatedVodDetail(
    val title: String,
    val synopsis: String
)

/**
 * Lightweight, strictly on-demand translator for a single VOD detail screen.
 * Runs zero background work; every call is tied to the caller coroutine scope.
 * Translates title and synopsis independently with auto-language detection (auto -> es):
 *   1. Google Translate POST (handles full long synopses with no URL/500-char limit)
 *   2. Lingva public instances (sentence-chunked <= 420 chars)
 *   3. MyMemory API (sentence-chunked <= 420 chars)
 */
object VodTranslator {

    private const val MAX_CACHE_ENTRIES = 200
    private const val FALLBACK_CHUNK_MAX_CHARS = 420
    private const val CONNECT_TIMEOUT_SEC = 4L
    private const val READ_TIMEOUT_SEC = 6L
    private const val CALL_TIMEOUT_SEC = 6L

    private const val GOOGLE_TRANSLATE_URL =
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=es&dt=t"

    private val LINGVA_BASES = listOf(
        "https://lingva.ml/api/v1/auto/es/",
        "https://lingva.lunar.icu/api/v1/auto/es/"
    )

    private val fieldCache = ConcurrentHashMap<String, String>()
    private val cacheInsertionOrder = java.util.Collections.synchronizedList(mutableListOf<String>())

    private val httpClient: OkHttpClient by lazy {
        DnsXResolver.sharedOkHttpClient().newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    fun shouldSkipTranslation(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 2) return true
        return clean.startsWith("Disponible en Mi TV +", ignoreCase = true) ||
            clean.startsWith("Disponible en MultiVision", ignoreCase = true) ||
            clean.startsWith("Continuar reproducción", ignoreCase = true) ||
            clean.startsWith("Sin sinopsis", ignoreCase = true)
    }

    fun peekCached(text: String): String? {
        val key = text.trim()
        if (shouldSkipTranslation(key)) return key
        return fieldCache[key]
    }

    fun clearCache() {
        fieldCache.clear()
        cacheInsertionOrder.clear()
    }

    suspend fun translateDetail(
        originalTitle: String,
        originalSynopsis: String
    ): TranslatedVodDetail = coroutineScope {
        val titleDeferred = async { translateFieldToSpanish(originalTitle) }
        val synopsisDeferred = async { translateFieldToSpanish(originalSynopsis) }
        TranslatedVodDetail(
            title = titleDeferred.await(),
            synopsis = synopsisDeferred.await()
        )
    }

    suspend fun translateFieldToSpanish(rawText: String): String = withContext(Dispatchers.IO) {
        val original = rawText.trim()
        if (shouldSkipTranslation(original)) return@withContext rawText

        fieldCache[original]?.let { return@withContext it }

        // 1. Primary: Google Translate POST (no URL limit, translates full synopsis in one shot)
        val translated = tryGoogleTranslate(original)
            // 2. Fallback: Lingva split into safe sentence chunks
            ?: tryChunkedTranslation(original) { chunk -> tryLingva(chunk) }
            // 3. Fallback: MyMemory split into <=420 char chunks (avoids 500-char API limit)
            ?: tryChunkedTranslation(original) { chunk -> tryMyMemory(chunk) }

        ensureActive()

        if (translated == null) {
            // Do not cache network failures so a future open can retry
            return@withContext rawText
        }

        val finalValue = if (normalizeForComparison(translated) == normalizeForComparison(original)) {
            rawText
        } else {
            translated
        }
        putCache(original, finalValue)
        finalValue
    }

    private fun putCache(key: String, value: String) {
        if (!fieldCache.containsKey(key)) {
            cacheInsertionOrder.add(key)
            while (cacheInsertionOrder.size > MAX_CACHE_ENTRIES) {
                val oldest = cacheInsertionOrder.removeAt(0)
                fieldCache.remove(oldest)
            }
        }
        fieldCache[key] = value
    }

    private suspend fun tryGoogleTranslate(text: String): String? = withContext(Dispatchers.IO) {
        ensureActive()
        try {
            val formBody = FormBody.Builder(StandardCharsets.UTF_8)
                .add("q", text)
                .build()
            val req = Request.Builder()
                .url(GOOGLE_TRANSLATE_URL)
                .post(formBody)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                parseGoogleTranslateResponse(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun tryChunkedTranslation(
        text: String,
        translator: suspend (String) -> String?
    ): String? {
        val chunks = splitIntoChunks(text, FALLBACK_CHUNK_MAX_CHARS)
        if (chunks.isEmpty()) return null
        val translatedChunks = ArrayList<String>(chunks.size)
        for (chunk in chunks) {
            val part = translator(chunk) ?: return null
            translatedChunks.add(part.trim())
        }
        return translatedChunks.joinToString(" ").trim().takeIf { it.isNotBlank() }
    }

    private suspend fun tryLingva(text: String): String? = withContext(Dispatchers.IO) {
        val sanitized = text.replace(Regex("""[\r\n]+"""), " ").trim()
        val encoded = URLEncoder.encode(sanitized, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
            .replace("%2F", " ")
            .replace("%3F", " ")
            .replace("%23", " ")
        for (base in LINGVA_BASES) {
            ensureActive()
            val candidate = try {
                val req = Request.Builder()
                    .url(base + encoded)
                    .get()
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    parseLingvaResponse(body)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (!candidate.isNullOrBlank()) return@withContext candidate
        }
        null
    }

    private suspend fun tryMyMemory(text: String): String? = withContext(Dispatchers.IO) {
        ensureActive()
        val sanitized = text.replace(Regex("""[\r\n]+"""), " ").trim()
        val encoded = URLEncoder.encode(sanitized, StandardCharsets.UTF_8.name())
        val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=autodetect|es"
        try {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                parseMyMemoryResponse(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Splits text into chunks up to [maxChars], preferring sentence boundaries (. ! ? ; \n)
     * and falling back to whitespace boundaries for unusually long single sentences.
     */
    internal fun splitIntoChunks(text: String, maxChars: Int = FALLBACK_CHUNK_MAX_CHARS): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxChars) return listOf(clean)

        val sentences = clean.split(Regex("""(?<=[.!?;\n])\s+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            val value = current.toString().trim()
            if (value.isNotEmpty()) chunks.add(value)
            current.setLength(0)
        }

        for (sentence in sentences) {
            if (sentence.length > maxChars) {
                flushCurrent()
                var remaining = sentence
                while (remaining.length > maxChars) {
                    val cut = remaining.lastIndexOf(' ', maxChars).takeIf { it > 0 } ?: maxChars
                    chunks.add(remaining.substring(0, cut).trim())
                    remaining = remaining.substring(cut).trim()
                }
                if (remaining.isNotEmpty()) current.append(remaining)
            } else if (current.isEmpty()) {
                current.append(sentence)
            } else if (current.length + 1 + sentence.length <= maxChars) {
                current.append(' ').append(sentence)
            } else {
                flushCurrent()
                current.append(sentence)
            }
        }
        flushCurrent()
        return chunks
    }

    internal fun parseGoogleTranslateResponse(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        return runCatching {
            val root = JSONArray(jsonBody)
            val segments = root.optJSONArray(0) ?: return@runCatching null
            val sb = StringBuilder()
            for (i in 0 until segments.length()) {
                val entry = segments.optJSONArray(i) ?: continue
                val piece = entry.optString(0, "")
                if (piece.isNotEmpty() && piece != "null") {
                    sb.append(piece)
                }
            }
            val result = sb.toString().trim()
            if (result.isBlank()) null else decodeHtmlEntities(result).trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    internal fun parseLingvaResponse(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        val raw = runCatching {
            JSONObject(jsonBody).optString("translation", "")
        }.getOrNull()?.trim().orEmpty()
        if (raw.isBlank()) return null
        return decodeHtmlEntities(raw).trim().takeIf { it.isNotBlank() }
    }

    internal fun parseMyMemoryResponse(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        return runCatching {
            val root = JSONObject(jsonBody)
            val status = root.optInt("responseStatus", 200)
            if (status != 200) return@runCatching null
            val data = root.optJSONObject("responseData") ?: return@runCatching null
            val raw = data.optString("translatedText", "").trim()
            if (raw.isBlank()) return@runCatching null
            if (raw.contains("MYMEMORY WARNING", ignoreCase = true) ||
                raw.contains("QUERY LENGTH LIMIT EXCEEDED", ignoreCase = true) ||
                raw.contains("PLEASE SELECT TWO DISTINCT LANGUAGES", ignoreCase = true) ||
                (raw.contains("AUTO-DETECT", ignoreCase = true) && raw.contains("INVALID", ignoreCase = true))
            ) {
                return@runCatching null
            }
            decodeHtmlEntities(raw).trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    internal fun decodeHtmlEntities(input: String): String {
        var result = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&aacute;", "á").replace("&Aacute;", "Á")
            .replace("&eacute;", "é").replace("&Eacute;", "É")
            .replace("&iacute;", "í").replace("&Iacute;", "Í")
            .replace("&oacute;", "ó").replace("&Oacute;", "Ó")
            .replace("&uacute;", "ú").replace("&Uacute;", "Ú")
            .replace("&uuml;", "ü").replace("&Uuml;", "Ü")
            .replace("&ntilde;", "ñ").replace("&Ntilde;", "Ñ")
            .replace("&iquest;", "¿").replace("&iexcl;", "¡")
            .replace("&ldquo;", "“").replace("&rdquo;", "”")
            .replace("&lsquo;", "‘").replace("&rsquo;", "’")
            .replace("&hellip;", "…").replace("&mdash;", "—").replace("&ndash;", "–")
        result = Regex("""&#(\d+);""").replace(result) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
        }
        result = Regex("""&#x([0-9a-fA-F]+);""").replace(result) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }
        return result
    }

    internal fun normalizeForComparison(text: String): String {
        return text.trim().lowercase().replace(Regex("""\s+"""), " ")
    }
}
