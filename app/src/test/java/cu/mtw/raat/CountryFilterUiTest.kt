package cu.mtw.raat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.decode.SvgDecoder
import cu.mtw.raat.data.model.CatalogFilterOption
import cu.mtw.raat.data.model.ChannelFilterTab
import cu.mtw.raat.data.model.TvChannel
import cu.mtw.raat.data.repository.ChannelRepository
import cu.mtw.raat.player.PlayerUiState
import cu.mtw.raat.ui.screens.HomeScreen
import cu.mtw.raat.ui.theme.MiTvTheme
import cu.mtw.raat.ui.viewmodel.HomeUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CountryFilterUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun selectingColombiaCountryFilterRendersWithoutCrashing() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ChannelRepository(context)
    val priority = repo.getPriorityChannels()
    val extraM3u = """
      #EXTM3U
      #EXTINF:-1,Canal Caracol
      http://181.78.211.244:8005/caracol/index.m3u8
      #EXTINF:-1,Canal RCN
      http://181.78.211.244:8005/rcn/index.m3u8
      #EXTINF:-1,Win
      http://181.78.211.244:8005/win/index.m3u8
      #EXTINF:-1,Teleantioquia
      http://181.78.211.244:8005/teleantioquia/index.m3u8
      #EXTINF:-1,TV Perú
      http://181.78.211.244:8005/tvperu/index.m3u8
    """.trimIndent()
    val catalog = repo.parseM3u(extraM3u, allowHttp = true, isExtraServer = true)
    val imageLoader = ImageLoader.Builder(context)
      .components { add(SvgDecoder.Factory()) }
      .build()

    composeRule.setContent {
      MiTvTheme {
        var selectedCountry by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        val filteredPriority = if (selectedCountry == null) priority else priority.filter { it.country == selectedCountry }
        val filteredCatalog = if (selectedCountry == null) catalog else catalog.filter { it.country == selectedCountry }
        val countries = (priority + catalog)
          .filter { it.country.isNotBlank() }
          .groupingBy { it.country }
          .eachCount()
          .entries
          .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
          .map { CatalogFilterOption(it.key, it.value) }

        HomeScreen(
          uiState = HomeUiState(
            priorityHeroes = filteredPriority.filter { it.isHeroPriority },
            prioritySecondary = filteredPriority.filter { !it.isHeroPriority },
            catalogChannels = filteredCatalog,
            selectedTab = ChannelFilterTab.ALL,
            selectedCountry = selectedCountry,
            availableCountries = countries,
          ),
          playerState = PlayerUiState(),
          imageLoader = imageLoader,
          onSearchChange = {},
          onSelectTab = {},
          onSelectCountry = { selectedCountry = it },
          onSelectCategory = {},
          onClearFilters = { selectedCountry = null },
          onChannelClick = {},
          onToggleFavorite = {},
          onExpandPlayer = {},
          onTogglePlayPause = {},
          onClosePlayer = {},
          onMiniVideoSlotPositioned = {},
          onAboutClick = {},
        )
      }
    }

    composeRule.onNodeWithTag("filter_country_chip").performClick()
    composeRule.onNodeWithText("Colombia").assertExists().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Canal Caracol").assertExists()
  }
}
