package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
 * Translates title and synopsis independently with auto-language detection (auto -> es)
 * using Lingva public instances with fallback to MyMemory.
 */
object VodTranslator {

    private const val MAX_CACHE_ENTRIES = 200
    private const val CONNECT_TIMEOUT_SEC = 3L
    private const val READ_TIMEOUT_SEC = 4L
    private const val CALL_TIMEOUT_SEC = 4L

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

        // Keep very long synopses within safe free-tier URL length limits
        val queryText = if (original.length > 900) original.take(900) else original

        val translated = tryLingva(queryText) ?: tryMyMemory(queryText)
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

    private suspend fun tryLingva(text: String): String? = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
            .replace("%2F", " ")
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
        val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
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
                raw.contains("PLEASE SELECT TWO DISTINCT LANGUAGES", ignoreCase = true) ||
                raw.contains("AUTO-DETECT", ignoreCase = true) && raw.contains("INVALID", ignoreCase = true)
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
