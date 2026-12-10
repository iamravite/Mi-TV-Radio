package cu.mrw.raat.data.model

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable

@Immutable
data class RadioStation(
  val id: String,
  val name: String,
  val url: String,
  val logoUrl: String = "",
  val fallbackLogoUrl: String = "",
  @DrawableRes val localLogoResId: Int? = null,
  val country: String = "",
  val tags: String = "",
  val category: String = "",
  val isPriority: Boolean = false,
)

@Immutable
data class RadioFilterOption(
  val name: String,
  val count: Int,
)

enum class StationFilterTab(val label: String) {
  ALL("Todas"),
  PRIORITY("Populares"),
  FAVORITES("Favoritas"),
}
