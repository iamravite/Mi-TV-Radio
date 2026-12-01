package cu.mtw.raat.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class FireTvChannel(
  val id: String,
  val name: String,
  val url: String = "",
  val youtubeId: String? = null,
  val embedUrl: String? = null,
  val logoUrl: String = "",
  val fallbackLogoUrl: String = "",
  val category: String = "En vivo",
  val inOtros: Boolean = false,
  val parentId: String? = null,
  val subChannels: List<FireTvChannel> = emptyList(),
) {
  val isYouTube: Boolean
    get() = !youtubeId.isNullOrBlank()

  val isWebEmbed: Boolean
    get() = !embedUrl.isNullOrBlank()
}

@Immutable
data class VideoQualityOption(
  val id: String,
  val label: String,
  val subtitle: String = "",
  val isAuto: Boolean = false,
  val isDataSaver: Boolean = false,
  val trackGroupIndex: Int? = null,
  val trackIndex: Int? = null,
  val heightPx: Int = 0,
  val bitrateBps: Int = 0,
)
