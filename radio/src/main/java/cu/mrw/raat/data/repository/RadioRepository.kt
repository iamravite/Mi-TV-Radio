package cu.mrw.raat.data.repository

import android.content.Context
import cu.mrw.raat.data.model.RadioStation
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

class RadioRepository(context: Context) {

  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  val okHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()
  }

  fun getPriorityStations(): List<RadioStation> = listOf(
    RadioStation(
      id = "radio_rebelde_am",
      name = "Radio Rebelde AM",
      url = "https://icecast.teveo.cu/kHKL7tWd",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/7/7d/Radio_Rebelde_Cuba.jpg",
      fallbackLogoUrl = "https://static2.mytuner.mobi/media/tvos_radios/917/radio-rebelde-am.c2316379.png",
      country = "Cuba",
      tags = "noticias,deportes,cuba",
      category = "Informativa • AM",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_rebelde_fm",
      name = "Radio Rebelde FM",
      url = "https://icecast.teveo.cu/zrXXWK9F",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/7/7d/Radio_Rebelde_Cuba.jpg",
      fallbackLogoUrl = "https://static2.mytuner.mobi/media/tvos_radios/911/radio-rebelde-fm.fc8adab1.png",
      country = "Cuba",
      tags = "noticias,deportes,cuba",
      category = "Informativa • FM",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_progreso",
      name = "Radio Progreso",
      url = "https://icecast.teveo.cu/XjfW7qWN",
      logoUrl = "https://www.radioprogreso.icrt.cu/wp-content/uploads/2021/04/logo.jpg",
      fallbackLogoUrl = "https://cdn.radoxo.com/images/cuba/radio-progreso.webp",
      country = "Cuba",
      tags = "variedades,novelas,musica",
      category = "Variedades • Cuba",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_taino",
      name = "Radio Taíno",
      url = "https://icecast.teveo.cu/3MCwWg3V",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/f/ff/Radio_taino.jpg",
      fallbackLogoUrl = "https://cdn.radoxo.com/images/cuba/radio-taino.webp",
      country = "Cuba",
      tags = "musica,cultura,turismo",
      category = "Musical • FM Cuba",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_enciclopedia",
      name = "Radio Enciclopedia",
      url = "https://icecast.teveo.cu/9Rnrbjzq",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-enciclopedia.webp",
      country = "Cuba",
      tags = "instrumental,cultura,suave",
      category = "Instrumental • Cuba",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_musical_nacional",
      name = "Radio Musical Nacional",
      url = "https://icecast.teveo.cu/Nbtz7HT3",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/7/70/Cmbf_LOGO.jpg",
      fallbackLogoUrl = "https://cdn.radoxo.com/images/cuba/radio-musical-nacional.webp",
      country = "Cuba",
      tags = "clasica,concierto,cmbf",
      category = "Clásica • CMBF",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_juvenil",
      name = "Radio Juvenil",
      url = "https://icecast.teveo.cu/XRHCz9jx",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/f/f8/Footerlogoradiojuvenil.png",
      country = "Cuba",
      tags = "juvenil,musica,holguin",
      category = "Juvenil • Cuba",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_angulo",
      name = "Radio Angulo",
      url = "https://icecast.teveo.cu/hmVcdgM7",
      logoUrl = "https://www.radioangulo.cu/wp-content/uploads/2022/11/cropped-favicon-1-270x270.png",
      fallbackLogoUrl = "https://cdn-profiles.tunein.com/s362421/images/logog.jpg?t=1",
      country = "Cuba",
      tags = "noticias,holguin,cuba",
      category = "Regional • Holguín",
      isPriority = true,
    ),
    RadioStation(
      id = "habana_radio",
      name = "Habana Radio",
      url = "https://icecast.teveo.cu/Jdq3Rbrg",
      logoUrl = "https://cdn.radoxo.com/images/cuba/habana-radio.webp",
      country = "Cuba",
      tags = "cultura,patrimonio,habana",
      category = "Cultural • La Habana",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_habana_cuba",
      name = "Radio Habana Cuba",
      url = "https://icecast.teveo.cu/McW3fLhs",
      logoUrl = "https://www.radiohc.cu/wp-content/uploads/2025/06/Logo-RHC.png",
      fallbackLogoUrl = "https://cdn.radoxo.com/images/cuba/radio-habana-cuba.webp",
      country = "Cuba",
      tags = "internacional,noticias,cuba",
      category = "Internacional • RHC",
      isPriority = true,
    ),
  )

  private fun priorityUrlsLower(): Set<String> =
    getPriorityStations().mapTo(HashSet()) { it.url.lowercase() }

  suspend fun fetchStationsPage(offset: Int, limit: Int = PAGE_LIMIT): PageResult =
    withContext(Dispatchers.IO) {
      val url =
        "$API_BASE/json/stations/search?language=spanish&order=votes&reverse=true&limit=$limit&offset=$offset"
      val request = Request.Builder()
        .url(url)
        .header("User-Agent", "MiRadio/1.0")
        .build()

      try {
        okHttpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code}")
          }
          val body = response.body?.string().orEmpty()
          val rawCount = parseRawLength(body)
          val stations = parseStationsJson(body, excludedPriorityUrls = priorityUrlsLower())
          PageResult(
            stations = stations,
            hasMore = rawCount >= limit,
          )
        }
      } catch (e: IOException) {
        throw e
      } catch (e: Exception) {
        throw IOException("Failed to load stations", e)
      }
    }

  fun loadFavoriteIds(): Set<String> =
    prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

  fun saveFavoriteIds(ids: Set<String>) {
    prefs.edit().putStringSet(KEY_FAVORITES, ids).apply()
  }

  data class PageResult(
    val stations: List<RadioStation>,
    val hasMore: Boolean,
  )

  companion object {
    const val API_BASE = "https://de1.api.radio-browser.info"
    const val PAGE_LIMIT = 60
    private const val PREFS_NAME = "miradio_prefs"
    private const val KEY_FAVORITES = "favorite_station_ids"

    private val BLOCKED_KEYWORDS = listOf(
      "radio marti",
      "radio martí",
      "marti",
      "martinoticias",
      "ocb-ingest",
    )

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

    private fun normalizeForMatch(value: String): String {
      val nfd = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
      return DIACRITICS_REGEX.replace(nfd, "")
    }

    fun isBlockedStation(name: String, url: String = ""): Boolean {
      val normName = normalizeForMatch(name)
      val normUrl = normalizeForMatch(url)
      return BLOCKED_KEYWORDS.any { rawKeyword ->
        val kw = normalizeForMatch(rawKeyword)
        normName.contains(kw) || normUrl.contains(kw)
      }
    }

    private fun parseRawLength(jsonText: String): Int {
      if (jsonText.isBlank()) return 0
      return runCatching { JSONArray(jsonText).length() }.getOrDefault(0)
    }

    fun parseStationsJson(
      jsonText: String,
      excludedPriorityUrls: Set<String> = emptySet(),
    ): List<RadioStation> {
      if (jsonText.isBlank()) return emptyList()
      val arr = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
      val result = ArrayList<RadioStation>(arr.length())
      val seenUrls = HashSet<String>()

      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val name = obj.optString("name", "").trim()
        val resolvedUrl = obj.optString("url_resolved", "").trim()
        val rawUrl = obj.optString("url", "").trim()
        val streamUrl = resolvedUrl.ifBlank { rawUrl }
        if (name.isBlank() || streamUrl.isBlank()) continue
        if (isBlockedStation(name, streamUrl)) continue

        val dedupKey = streamUrl.lowercase()
        if (excludedPriorityUrls.any { prio -> dedupKey == prio || dedupKey.contains(prio) }) continue
        if (!seenUrls.add(dedupKey)) continue

        val uuid = obj.optString("stationuuid", "").trim().ifBlank { "${name}_$i" }
        val favicon = obj.optString("favicon", "").trim()
        val country = obj.optString("country", "").trim()
        val tags = obj.optString("tags", "").trim()

        result.add(
          RadioStation(
            id = uuid,
            name = name,
            url = streamUrl,
            logoUrl = favicon,
            country = country,
            tags = tags,
          )
        )
      }
      return result
    }
  }
}
