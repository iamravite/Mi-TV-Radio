package cu.mrw.raat.data.repository

import android.content.Context
import cu.mrw.raat.R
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
      localLogoResId = R.drawable.logo_radio_rebelde,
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
      localLogoResId = R.drawable.logo_radio_rebelde,
      country = "Cuba",
      tags = "noticias,deportes,cuba",
      category = "Informativa • FM",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_reloj",
      name = "Radio Reloj",
      url = "https://icecast.teveo.cu/b3jbfThq",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/c/c7/Radio_Reloj.png",
      fallbackLogoUrl = "https://static2.mytuner.mobi/media/tvos_radios/B7dTgwMGWB.png",
      localLogoResId = R.drawable.logo_radio_reloj,
      country = "Cuba",
      tags = "noticias,minuto a minuto,cuba",
      category = "Nacional • Noticias",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_progreso",
      name = "Radio Progreso",
      url = "https://icecast.teveo.cu/XjfW7qWN",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-progreso.webp",
      localLogoResId = R.drawable.logo_radio_progreso,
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
      localLogoResId = R.drawable.logo_radio_taino,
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
      localLogoResId = R.drawable.logo_radio_enciclopedia,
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
      localLogoResId = R.drawable.logo_radio_musical_nacional,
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
      localLogoResId = R.drawable.logo_radio_juvenil,
      country = "Cuba",
      tags = "juvenil,musica,holguin",
      category = "Juvenil • Cuba",
      isPriority = true,
    ),
    RadioStation(
      id = "habana_radio",
      name = "Habana Radio",
      url = "https://icecast.teveo.cu/Jdq3Rbrg",
      logoUrl = "https://cdn.radoxo.com/images/cuba/habana-radio.webp",
      localLogoResId = R.drawable.logo_habana_radio,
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
      localLogoResId = R.drawable.logo_radio_habana_cuba,
      country = "Cuba",
      tags = "internacional,noticias,cuba",
      category = "Internacional • RHC",
      isPriority = true,
    ),
    // Emisoras Provinciales y Territoriales de Cuba
    RadioStation(
      id = "radio_guama",
      name = "Radio Guamá",
      url = "https://icecast.teveo.cu/ngcdcV3k",
      logoUrl = "https://www.radioguama.cu/wp-content/uploads/2024/08/cropped-Logo_RG_512x512-192x192.png",
      localLogoResId = R.drawable.logo_radio_guama,
      country = "Cuba",
      tags = "provincial,pinar del rio,noticias,musica",
      category = "Provincial • Pinar del Río",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_artemisa",
      name = "Radio Artemisa",
      url = "https://icecast.teveo.cu/9HzjRcjX",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-artemisa.webp",
      fallbackLogoUrl = "https://artemisadiario.cu/wp-content/uploads/2023/09/ea.png",
      localLogoResId = R.drawable.logo_radio_artemisa,
      country = "Cuba",
      tags = "provincial,artemisa,noticias,cultura",
      category = "Provincial • Artemisa",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_ciudad_habana",
      name = "Radio Ciudad de La Habana",
      url = "https://icecast.teveo.cu/g73XCjCH",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-ciudad-de-la-habana.webp",
      localLogoResId = R.drawable.logo_radio_ciudad_habana,
      country = "Cuba",
      tags = "provincial,la habana,juvenil,musica",
      category = "Provincial • La Habana",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_mayabeque",
      name = "Radio Mayabeque",
      url = "https://icecast.teveo.cu/Rsrm7P9h",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-mayabeque.webp",
      localLogoResId = R.drawable.logo_radio_mayabeque,
      country = "Cuba",
      tags = "provincial,mayabeque,noticias,musica",
      category = "Provincial • Mayabeque",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_26",
      name = "Radio 26",
      url = "https://icecast.teveo.cu/LsxKNz7b",
      logoUrl = "https://www.radio26.cu/wp-content/uploads/2024/03/cropped-RADIO-26-LOGO-APROBADO-2024-JPG-REDES-SOCIALES-192x192.jpg",
      localLogoResId = R.drawable.logo_radio_26,
      country = "Cuba",
      tags = "provincial,matanzas,noticias,musica",
      category = "Provincial • Matanzas",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_ciudad_del_mar",
      name = "Radio Ciudad del Mar",
      url = "https://icecast.teveo.cu/CL7jRXqn",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-ciudad-del-mar.webp",
      localLogoResId = R.drawable.logo_radio_ciudad_del_mar,
      country = "Cuba",
      tags = "provincial,cienfuegos,rcm,noticias",
      category = "Provincial • Cienfuegos",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_cmhw",
      name = "Radio CMHW",
      url = "https://icecast.teveo.cu/TsxMM94R",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-cmhw.webp",
      fallbackLogoUrl = "https://www.cmhw.cu/media/tmpl_cmhw_blogzine/img/logos/newbrand.png",
      localLogoResId = R.drawable.logo_radio_cmhw,
      country = "Cuba",
      tags = "provincial,villa clara,santa clara,cmhw",
      category = "Provincial • Villa Clara",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_sancti_spiritus",
      name = "Radio Sancti Spíritus",
      url = "https://icecast.teveo.cu/NqWrgw7j",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-sancti-spiritus.webp",
      localLogoResId = R.drawable.logo_radio_sancti_spiritus,
      country = "Cuba",
      tags = "provincial,sancti spiritus,noticias,cultura",
      category = "Provincial • Sancti Spíritus",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_surco",
      name = "Radio Surco",
      url = "https://icecast.teveo.cu/F9tgnJVT",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-surco.webp",
      localLogoResId = R.drawable.logo_radio_surco,
      country = "Cuba",
      tags = "provincial,ciego de avila,noticias,musica",
      category = "Provincial • Ciego de Ávila",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_cadena_agramonte",
      name = "Radio Cadena Agramonte",
      url = "https://icecast.teveo.cu/j99xztkT",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-cadena-agramonte.webp",
      fallbackLogoUrl = "https://www.cadenagramonte.cu/wp-content/uploads/2026/02/Logo-RCA-300x151.png",
      localLogoResId = R.drawable.logo_radio_cadena_agramonte,
      country = "Cuba",
      tags = "provincial,camaguey,noticias,cultura",
      category = "Provincial • Camagüey",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_victoria",
      name = "Radio Victoria",
      url = "https://icecast.teveo.cu/P77NJX4X",
      logoUrl = "https://www.tiempo21.cu/wp-content/uploads/2026/02/cropped-tiempo21-favicon-270x270.png",
      localLogoResId = R.drawable.logo_radio_victoria,
      country = "Cuba",
      tags = "provincial,las tunas,tiempo21,noticias",
      category = "Provincial • Las Tunas",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_angulo",
      name = "Radio Angulo",
      url = "https://icecast.teveo.cu/hmVcdgM7",
      logoUrl = "https://www.radioangulo.cu/wp-content/uploads/2022/11/cropped-favicon-1-270x270.png",
      fallbackLogoUrl = "https://cdn-profiles.tunein.com/s362421/images/logog.jpg?t=1",
      localLogoResId = R.drawable.logo_radio_angulo,
      country = "Cuba",
      tags = "provincial,noticias,holguin,cuba",
      category = "Provincial • Holguín",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_bayamo",
      name = "Radio Bayamo",
      url = "https://icecast.teveo.cu/7hdNcTbM",
      logoUrl = "https://cdn.radoxo.com/images/cuba/radio-bayamo.webp",
      localLogoResId = R.drawable.logo_radio_bayamo,
      country = "Cuba",
      tags = "provincial,granma,bayamo,cmkx",
      category = "Provincial • Granma",
      isPriority = true,
    ),
    RadioStation(
      id = "cmkc_radio_revolucion",
      name = "CMKC Radio Revolución",
      url = "https://icecast.teveo.cu/C9vVPN7h",
      logoUrl = "https://static2.mytuner.mobi/media/tvos_radios/cncqy6dtupn7.jpg",
      fallbackLogoUrl = "https://www.cmkc.cu/wp-content/uploads/2020/03/cropped-logo-cmkc-radio-santiagodecuba-4-192x192.jpg",
      localLogoResId = R.drawable.logo_cmkc_radio_revolucion,
      country = "Cuba",
      tags = "provincial,santiago de cuba,cmkc,noticias",
      category = "Provincial • Santiago de Cuba",
      isPriority = true,
    ),
    RadioStation(
      id = "cmks_radio_trinchera",
      name = "CMKS Radio Trinchera",
      url = "https://icecast.teveo.cu/Csb3zdfv",
      logoUrl = "https://cdn.radoxo.com/images/cuba/cmks-radio-trinchera.webp",
      localLogoResId = R.drawable.logo_cmks_radio_trinchera,
      country = "Cuba",
      tags = "provincial,guantanamo,cmks,noticias",
      category = "Provincial • Guantánamo",
      isPriority = true,
    ),
    RadioStation(
      id = "radio_caribe",
      name = "Radio Caribe",
      url = "https://icecast.teveo.cu/dXhtHs4P",
      logoUrl = "https://cdn-profiles.tunein.com/s362470/images/bannerx.jpg",
      localLogoResId = R.drawable.logo_radio_caribe,
      country = "Cuba",
      tags = "provincial,isla de la juventud,caribe,musica",
      category = "Territorial • Isla de la Juventud",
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

  suspend fun fetchStationsByCountry(
    countryCode: String,
    limit: Int = PAGE_LIMIT,
  ): List<RadioStation> = withContext(Dispatchers.IO) {
    val cleanCode = countryCode.trim().uppercase()
    if (cleanCode.isEmpty()) return@withContext emptyList()
    val url =
      "$API_BASE/json/stations/search?countrycode=$cleanCode&order=votes&reverse=true&limit=$limit"
    val request = Request.Builder()
      .url(url)
      .header("User-Agent", "MiRadio/1.0")
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("HTTP ${response.code}")
      }
      val body = response.body?.string().orEmpty()
      parseStationsJson(body, excludedPriorityUrls = priorityUrlsLower())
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
        val rawCountry = obj.optString("country", "").trim()
        val rawCountryCode = obj.optString("countrycode", "").trim()
        val tags = obj.optString("tags", "").trim()
        val country = RadioCatalogClassifier.normalizeCountry(rawCountry, rawCountryCode)
        val category = RadioCatalogClassifier.normalizeCategoryFromTags(tags)

        result.add(
          RadioStation(
            id = uuid,
            name = name,
            url = streamUrl,
            logoUrl = favicon,
            country = country,
            tags = tags,
            category = category,
          )
        )
      }
      return result
    }
  }
}
