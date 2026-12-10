package cu.mtw.raat.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class TvChannel(
  val id: String,
  val name: String,
  val url: String,
  val logoUrl: String = "",
  val fallbackLogoUrl: String = "",
  val country: String = "",
  val category: String = "",
  val isPriority: Boolean = false,
  val isHeroPriority: Boolean = false,
  val isWebEmbed: Boolean = false,
  val parentId: String? = null,
  val subChannels: List<TvChannel> = emptyList(),
)

@Immutable
data class CatalogFilterOption(
  val name: String,
  val count: Int,
)

@Immutable
data class VideoQualityOption(
  val id: String,
  val label: String,
  val subtitle: String = "",
  val trackGroupIndex: Int? = null,
  val trackIndex: Int? = null,
  val isAuto: Boolean = false,
  val isDataSaver: Boolean = false,
  val heightPx: Int = 0,
  val bitrateBps: Int = 0,
)

enum class ChannelFilterTab(val label: String) {
  ALL("Todos"),
  PRIORITY("Populares"),
  FAVORITES("Favoritos"),
}
