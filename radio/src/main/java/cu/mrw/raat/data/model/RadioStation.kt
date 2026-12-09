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

enum class StationFilterTab(val label: String) {
  ALL("Todas"),
  PRIORITY("Prioritarias"),
  FAVORITES("Favoritas"),
}
