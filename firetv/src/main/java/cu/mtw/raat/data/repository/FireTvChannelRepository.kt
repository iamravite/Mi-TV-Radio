package cu.mtw.raat.data.repository

import android.content.Context
import android.content.SharedPreferences
import cu.mtw.raat.data.model.FireTvChannel
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient

class FireTvChannelRepository(private val context: Context) {

  companion object {
    private const val PREFS_NAME = "mitv_firetv_prefs"
    private const val KEY_QUALITY_PREFIX = "tvQuality_"
    private const val KEY_LAST_CHANNEL_ID = "last_channel_id"

    const val DEFAULT_CHANNEL_ID = "marti"
    const val QUALITY_AUTO = "auto"
    const val QUALITY_DATA_SAVER = "data_saver_360"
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

  /**
   * Main horizontal bar channels from index_feb8ef98.html + TV Marti.
   * Excludes all radio stations and YouTube-only channels.
   */
  fun getMainBarChannels(): List<FireTvChannel> {
    val telemundoSub = FireTvChannel(
      id = "telemundo_miami",
      name = "Telemundo FL Noticias",
      url = "https://nbcu-telemundoflorida-firetv.amagi.tv/playlist.m3u8",
      logoUrl = "https://media.telemundo51.com/2024/11/Tile-TLMD-Noticias-Florida.png",
      category = "Noticias",
      parentId = "telemundo",
    )

    val univisionSub = FireTvChannel(
      id = "univision_247",
      name = "Univisión Noticias 24/7",
      url = "https://linear-254.frequency.stream:443/mt/studio/254/hls/master/playlist_1280x720.m3u8",
      logoUrl = "https://www.univision.com/api/image/x/us/noticias/noticias-univision-24-7-gratis",
      category = "Noticias",
      parentId = "univision",
    )

    return listOf(
      FireTvChannel(
        id = "marti",
        name = "TV Martí",
        url = "https://ocb-ingest.akamaized.net/hls/live/2037032-b/tvmc01/playlist.m3u8",
        logoUrl = "https://static2.mytuner.mobi/media/tvos_radios/8easq9waeqpa.png",
        category = "Noticias",
      ),
      FireTvChannel(
        id = "telemundo",
        name = "Telemundo",
        url = "https://streamer1.nexgen.bz/TELEMUNDO/index.m3u8",
        logoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/6/68/Telemundo_logo_2018.svg/3840px-Telemundo_logo_2018.svg.png",
        fallbackLogoUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/6/68/Telemundo_logo_2018.svg/512px-Telemundo_logo_2018.svg.png",
        category = "Principal",
        subChannels = listOf(telemundoSub),
      ),
      FireTvChannel(
        id = "univision",
        name = "Univisión",
        url = "https://streaming-live-fcdn.api.prd.univisionnow.com/unieast/unieast.isml/hls/unieast.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/a/af/Logo_Univision_2019.svg",
        category = "Principal",
        subChannels = listOf(univisionSub),
      ),
      FireTvChannel(
        id = "cnn",
        name = "CNN en Español",
        url = "https://streaming.onnethn.com/CNN_ESPANOL/playlist.m3u8",
        logoUrl = "https://upload.wikimedia.org/wikipedia/commons/b/b6/Logo_de_CNN_en_Espa%C3%B1ol_%282010-2015%29.svg",
        category = "Noticias",
      ),
    )
  }

  /**
   * Secondary TV channels grouped under the "Otros" FireTV remote dropdown.
   */
  fun getOtrosChannels(): List<FireTvChannel> = listOf(
    FireTvChannel(
      id = "revry_latinx",
      name = "Revry Latinx",
      url = "https://f731ead539e447dfa2866e8f589da1ed.mediatailor.us-west-2.amazonaws.com/v1/master/ba62fe743df0fe93366eba3a257d792884136c7f/LINEAR-142-REVRYLATINX-24i/mt/24i/142/hls/master/playlist.m3u8",
      logoUrl = "https://images.plex.tv/photo?size=large-1920&scale=1&url=https%3A%2F%2Fprovider-static.plex.tv%2Fepg%2Fcms%2Fproduction%2F4a423ae5-506e-4a10-b148-1f5dc2787db4%2FRevryLatinX_Logo_Plex_1500x1000_dark-backgrounds_-_Joshua_Pettway-Hinton.png",
      category = "Entretenimiento",
      inOtros = true,
    ),
    FireTvChannel(
      id = "dw",
      name = "DW Español",
      url = "https://dwamdstream104.akamaized.net/hls/live/2015530/dwstream104/master.m3u8",
      logoUrl = "https://digitaltv.prensariozone.com/wp-content/uploads/2026/02/DW.jpg",
      category = "Internacional",
      inOtros = true,
    ),
    FireTvChannel(
      id = "euronews",
      name = "Euronews",
      youtubeId = "O9mOtdZ-nSk",
      logoUrl = "https://wwwimage-us.plutostatic.tv/thumbnails/photos/w400-q80/ptv/channels/619d59b7cbef25000728221c/colorLogoPNG_1781045575622.png",
      category = "Noticias",
      inOtros = true,
    ),
    FireTvChannel(
      id = "rt",
      name = "RT Español",
      url = "https://rt-esp.rttv.com/dvr/rtesp/playlist.m3u8",
      logoUrl = "https://static.wikia.nocookie.net/logopedia/images/e/e2/RT_Espa%C3%B1ol_2010.png",
      category = "Noticias",
      inOtros = true,
    ),
    FireTvChannel(
      id = "caracol",
      name = "Caracol TV",
      youtubeId = "HyuGqSkoeJg",
      logoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/2/20/Logocaracol.svg/500px-Logocaracol.svg.png",
      category = "Principal",
      inOtros = true,
    ),
    FireTvChannel(
      id = "venevision",
      name = "Venevisión",
      url = "http://181.78.8.199:8000/play/a0if/index.m3u8",
      logoUrl = "https://static.wikia.nocookie.net/logopedia/images/6/68/Logo_de_venevision_1995-2000.png",
      category = "Entretenimiento",
      inOtros = true,
    ),
    FireTvChannel(
      id = "azteca",
      name = "Azteca",
      url = "https://amg00658-amg00658c54-canelatv-international-5364.playouts.now.amagi.tv/playlist/amg00658-canelamediafast-mundotvaztecaappta-canelatvinternational/playlist.m3u8",
      logoUrl = "https://encrypted-tbn0.gstatic.com/images?q=tbn:ANd9GcS9o-xqcf-JIY5jKl-wl5w6emssHxB-bULPWUfP0DS9nC91Sic1RaTYXZs&s=10",
      category = "Entretenimiento",
      inOtros = true,
    ),
    FireTvChannel(
      id = "cubavision_internacional",
      name = "Cubavisión Internacional",
      embedUrl = "https://teveo.cu/live/video/AKDdWvMTYzfsfnNJ/embed?auto=true",
      logoUrl = "https://upload.wikimedia.org/wikipedia/commons/c/c3/Cvinternacional.png",
      fallbackLogoUrl = "https://thumb.wikimedia.org/wikipedia/commons/thumb/c/c3/Cvinternacional.png/960px-Cvinternacional.png",
      category = "Internacional",
      inOtros = true,
    ),
    FireTvChannel(
      id = "ewtn",
      name = "EWTN",
      url = "https://cdn3.wowza.com/1/SmVrQmZCUXZhVDgz/b3J3MFJv/hls/live/playlist.m3u8",
      logoUrl = "https://play-lh.googleusercontent.com/Wg_g7e3D4hLTxzYu1AR3kSi_sss9nIFrayoiMK6TigjaJB9os7oCz78RQGp0JJwIbxl9rH3UOW52lpd0XGHh",
      category = "Cultural",
      inOtros = true,
    ),
  )

  /**
   * Flat ordered list used for Channel+/Channel- remote zapping.
   */
  fun getAllZapChannels(): List<FireTvChannel> = buildList {
    getMainBarChannels().forEach { main ->
      add(main)
      addAll(main.subChannels)
    }
    addAll(getOtrosChannels())
  }

  fun getInitialChannel(): FireTvChannel {
    val all = getAllZapChannels()
    val savedId = prefs.getString(KEY_LAST_CHANNEL_ID, DEFAULT_CHANNEL_ID) ?: DEFAULT_CHANNEL_ID
    return all.firstOrNull { it.id == savedId }
      ?: all.firstOrNull { it.id == DEFAULT_CHANNEL_ID }
      ?: all.first()
  }

  fun saveLastChannelId(channelId: String) {
    prefs.edit().putString(KEY_LAST_CHANNEL_ID, channelId).apply()
  }

  fun getSavedQuality(channelId: String): String? =
    prefs.getString(KEY_QUALITY_PREFIX + channelId, null)

  fun saveQuality(channelId: String, qualityId: String) {
    prefs.edit().putString(KEY_QUALITY_PREFIX + channelId, qualityId).apply()
  }
}
