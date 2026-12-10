package cu.mtw.raat.data.repository

import android.content.Context
import android.content.SharedPreferences
import cu.mtw.raat.data.model.TvChannel
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request

class ChannelRepository(private val context: Context) {

  companion object {
    const val M3U_URL = "https://iptv-org.github.io/iptv/languages/spa.m3u"
    private const val PREFS_NAME = "mitv_prefs"
    private const val KEY_QUALITY_PREFIX = "tvQuality_"
    private const val KEY_FAVORITES = "favorite_channel_ids"
    private const val CACHE_FILE_NAME = "spa_channels_cache.m3u"

    const val QUALITY_AUTO = "auto"
    const val QUALITY_DATA_SAVER = "data_saver_360"

    private val BLOCKED_KEYWORDS = listOf(
      "marti",
      "martí",
      "martinoticias",
      "ocb-ingest",
      "radiomarti",
      "tvmarti",
    )

    private val AUDIO_ONLY_EXTENSIONS = listOf(".mp3", ".aac", ".ogg", ".opus", ".pls")
  }

  val okHttpClient: OkHttpClient by lazy {
    val httpCacheDir = File(context.cacheDir, "okhttp_cache")
    OkHttpClient.Builder()
      .cache(Cache(httpCacheDir, 15L * 1024L * 1024L))
      .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .writeTimeout(10, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()
  }

  private val prefs: SharedPreferences by lazy {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  }

  fun getPriorityChannels(): List<TvChannel> {
    val telemundoSub = TvChannel(
      id = "telemundo_miami",
      name = "Telemundo FL Noticias",
      url = "https://nbcu-telemundoflorida-firetv.amagi.tv/playlist.m3u8",
      logoUrl = "https://media.telemundo51.com/2024/11/Tile-TLMD-Noticias-Florida.png",
      category = "Noticias",
      isPriority = true,
      parentId = "telemundo",
    )

    val univisionSub = TvChannel(
      id = "univision_247",
      name = "Univisión Noticias 24/7",
      url = "https://linear-254.frequency.stream:443/mt/studio/254/hls/master/playlist_1280x720.m3u8",
      logoUrl = "https://www.univision.com/api/image/x/us/noticias/noticias-univision-24-7-gratis",
      category = "Noticias",
      isPriority = true,
      parentId = "univision",
    )

    return listOf(
      TvChannel(
        id = "cubavision",
        name = "Cubavisión",
        url = "https://teveo.cu/live/video/G9bkUAyaJDwyJh5S/embed?auto=true",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/2/2e/Cubavisi%C3%B3n.png",
        fallbackLogoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/2/2e/Cubavisi%C3%B3n.png/512px-Cubavisi%C3%B3n.png",
        category = "Nacional • Cuba",
        isPriority = true,
        isHeroPriority = true,
        isWebEmbed = true,
      ),
      TvChannel(
        id = "telerebelde",
        name = "Tele Rebelde",
        url = "https://teveo.cu/live/video/zeZmyVqvdkR4GWRu/embed?auto=true",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/1/1b/Telerebelde.png",
        category = "Deportes • Cuba",
        isPriority = true,
        isHeroPriority = true,
        isWebEmbed = true,
      ),
      TvChannel(
        id = "multivision",
        name = "Multivisión",
        url = "https://teveo.cu/live/video/ubXyE5z29hgjJHSH/embed?auto=true",
        logoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/7/7c/Multivisi%C3%B3n_Cuba.svg/960px-Multivisi%C3%B3n_Cuba.svg.png",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/7/7c/Multivisi%C3%B3n_Cuba.svg",
        category = "Variedades • Cuba",
        isPriority = true,
        isHeroPriority = true,
        isWebEmbed = true,
      ),
      TvChannel(
        id = "canal_caribe",
        name = "Canal Caribe",
        url = "https://teveo.cu/live/video/d8wmFxA7rPfyctms/embed?auto=true",
        logoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/b/bc/Canal_Caribe2023.svg/960px-Canal_Caribe2023.svg.png",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/b/bc/Canal_Caribe2023.svg",
        category = "Noticias • Cuba",
        isPriority = true,
        isHeroPriority = true,
        isWebEmbed = true,
      ),
      TvChannel(
        id = "cubavision_internacional",
        name = "Cubavisión Internacional",
        url = "https://teveo.cu/live/video/AKDdWvMTYzfsfnNJ/embed?auto=true",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/c/c3/Cvinternacional.png",
        fallbackLogoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c3/Cvinternacional.png/960px-Cvinternacional.png",
        category = "Internacional • Cuba",
        isPriority = true,
        isHeroPriority = true,
        isWebEmbed = true,
      ),
      TvChannel(
        id = "telemundo",
        name = "Telemundo",
        url = "https://streamer1.nexgen.bz/TELEMUNDO/index.m3u8",
        logoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/6/68/Telemundo_logo_2018.svg/3840px-Telemundo_logo_2018.svg.png",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/6/68/Telemundo_logo_2018.svg/512px-Telemundo_logo_2018.svg.png",
        category = "Principal",
        isPriority = true,
        isHeroPriority = true,
        subChannels = listOf(telemundoSub),
      ),
      TvChannel(
        id = "univision",
        name = "Univisión",
        url = "https://streaming-live-fcdn.api.prd.univisionnow.com/unieast/unieast.isml/hls/unieast.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/a/af/Logo_Univision_2019.svg",
        category = "Principal",
        isPriority = true,
        isHeroPriority = true,
        subChannels = listOf(univisionSub),
      ),
      TvChannel(
        id = "cnn",
        name = "CNN en Español",
        url = "https://streaming.onnethn.com/CNN_ESPANOL/playlist.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/b/b6/Logo_de_CNN_en_Espa%C3%B1ol_%282010-2015%29.svg",
        category = "Noticias",
        isPriority = true,
        isHeroPriority = true,
      ),
      TvChannel(
        id = "dw",
        name = "DW Español",
        url = "https://dwamdstream104.akamaized.net/hls/live/2015530/dwstream104/master.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/6/69/Deutsche_Welle_Logo.svg",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/7/75/Deutsche_Welle_symbol_2012.svg",
        category = "Internacional",
        isPriority = true,
      ),
      TvChannel(
        id = "venevision",
        name = "Venevisión",
        url = "http://181.78.8.199:8000/play/a0if/index.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/a/ac/Venevisi%C3%B3n2007.svg",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/2/2c/Logotipo_de_Venevisi%C3%B3n_%28alternate_blue_version%29.svg",
        category = "Entretenimiento",
        isPriority = true,
      ),
      TvChannel(
        id = "azteca",
        name = "Azteca",
        url = "https://amg00658-amg00658c54-canelatv-international-5364.playouts.now.amagi.tv/playlist/amg00658-canelamediafast-mundotvaztecaappta-canelatvinternational/playlist.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/2/2b/Logotipo_de_TV_Azteca.svg",
        category = "Entretenimiento",
        isPriority = true,
      ),
      TvChannel(
        id = "revry_latinx",
        name = "Revry Latinx",
        url = "https://f731ead539e447dfa2866e8f589da1ed.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-142-REVRYLATINX-24i/mt/24i/142/hls/master/playlist.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/d/d3/Revry_Logo_2026.webp",
        category = "Entretenimiento",
        isPriority = true,
      ),
      TvChannel(
        id = "rt",
        name = "RT Español",
        url = "https://rt-esp.rttv.com/dvr/rtesp/playlist.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/2/26/RT_Logo.svg",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/a/a0/Russia-today-logo.svg",
        category = "Noticias",
        isPriority = true,
      ),
      TvChannel(
        id = "ewtn",
        name = "EWTN",
        url = "https://cdn3.wowza.com/1/SmVrQmZCUXZhVDgz/b3J3MFJv/hls/live/playlist.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/e/e5/EWTN-Logo.svg",
        category = "Cultural",
        isPriority = true,
      ),
    )
  }

  suspend fun loadCachedSpaChannels(): List<TvChannel> = withContext(Dispatchers.IO) {
    val file = File(context.cacheDir, CACHE_FILE_NAME)
    if (!file.exists()) return@withContext emptyList()
    runCatching {
      parseM3u(file.readText(), excludedUrls = priorityUrlSet())
    }.getOrDefault(emptyList())
  }

  suspend fun fetchSpaChannels(): Result<List<TvChannel>> = withContext(Dispatchers.IO) {
    runCatching {
      val request = Request.Builder()
        .url(M3U_URL)
        .header("Accept-Encoding", "gzip")
        .build()

      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
          error("HTTP ${response.code}")
        }
        val body = response.body?.string().orEmpty()
        if (body.isBlank()) {
          error("Catálogo vacío")
        }
        File(context.cacheDir, CACHE_FILE_NAME).writeText(body)
        parseM3u(body, excludedUrls = priorityUrlSet())
      }
    }
  }

  private fun priorityUrlSet(): Set<String> {
    val urls = mutableSetOf<String>()
    getPriorityChannels().forEach { ch ->
      urls.add(ch.url.lowercase())
      ch.subChannels.forEach { sub -> urls.add(sub.url.lowercase()) }
    }
    return urls
  }

  fun parseM3u(
    rawText: String,
    excludedUrls: Set<String> = emptySet(),
  ): List<TvChannel> {
    val lines = rawText.lineSequence()
    val channels = ArrayList<TvChannel>(256)
    val seenUrls = HashSet<String>(excludedUrls)

    var pendingName: String? = null
    var pendingLogo = ""
    var pendingGroup = ""
    var pendingTvgId = ""

    for (rawLine in lines) {
      val line = rawLine.trim()
      if (line.isEmpty()) continue

      if (line.startsWith("#EXTINF:", ignoreCase = true)) {
        pendingLogo = extractAttribute(line, "tvg-logo")
        pendingGroup = extractAttribute(line, "group-title")
        pendingTvgId = extractAttribute(line, "tvg-id")
        val commaIndex = line.lastIndexOf(',')
        pendingName = if (commaIndex != -1 && commaIndex < line.length - 1) {
          line.substring(commaIndex + 1).trim()
        } else {
          "Canal"
        }
      } else if (!line.startsWith("#")) {
        val name = pendingName
        val logo = pendingLogo
        val group = pendingGroup
        val tvgId = pendingTvgId
        pendingName = null
        pendingLogo = ""
        pendingGroup = ""
        pendingTvgId = ""

        if (name == null) continue
        val urlLower = line.lowercase()
        if (!urlLower.startsWith("https://")) continue
        if (seenUrls.contains(urlLower)) continue
        if (isBlockedOrRadio(name, urlLower, group, tvgId)) continue

        seenUrls.add(urlLower)
        val stableId = "m3u_${urlLower.hashCode().toUInt().toString(16)}"
        channels.add(
          TvChannel(
            id = stableId,
            name = name,
            url = line,
            logoUrl = logo,
            category = group,
            isPriority = false,
          )
        )
      }
    }
    return channels
  }

  private fun isBlockedOrRadio(
    name: String,
    urlLower: String,
    group: String,
    tvgId: String,
  ): Boolean {
    val combined = "${name.lowercase()} $urlLower ${group.lowercase()} ${tvgId.lowercase()}"
    if (BLOCKED_KEYWORDS.any { combined.contains(it) }) return true
    if (group.contains("radio", ignoreCase = true)) return true
    if (name.startsWith("radio ", ignoreCase = true)) return true
    if (AUDIO_ONLY_EXTENSIONS.any { urlLower.substringBefore('?').endsWith(it) }) return true
    return false
  }

  private fun extractAttribute(line: String, attr: String): String {
    val key = "$attr=\""
    val start = line.indexOf(key, ignoreCase = true)
    if (start == -1) return ""
    val valStart = start + key.length
    val end = line.indexOf('"', valStart)
    if (end == -1) return ""
    return line.substring(valStart, end).trim()
  }

  fun getSavedQuality(channelId: String): String? =
    prefs.getString(KEY_QUALITY_PREFIX + channelId, null)

  fun saveQuality(channelId: String, qualityId: String) {
    prefs.edit().putString(KEY_QUALITY_PREFIX + channelId, qualityId).apply()
  }

  fun getFavoriteIds(): Set<String> =
    prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

  fun toggleFavorite(channelId: String): Set<String> {
    val current = getFavoriteIds().toMutableSet()
    if (!current.add(channelId)) {
      current.remove(channelId)
    }
    prefs.edit().putStringSet(KEY_FAVORITES, current).apply()
    return current
  }
}
