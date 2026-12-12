package cu.mrw.raat.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import cu.mrw.raat.R
import cu.mrw.raat.data.model.RadioStation
import cu.mrw.raat.data.model.StationFilterTab
import cu.mrw.raat.player.RadioPlayerUiState
import cu.mrw.raat.ui.components.AudioWaveIndicator
import cu.mrw.raat.ui.components.LivePulseBadge
import cu.mrw.raat.ui.components.MiRadioBrandIcon
import cu.mrw.raat.ui.components.RadioCountryCategoryFilterBar
import cu.mrw.raat.ui.components.RadioCountryCategoryFilterBar
import cu.mrw.raat.ui.theme.CrimsonBorder
import cu.mrw.raat.ui.theme.CrimsonBorderBright
import cu.mrw.raat.ui.theme.CrimsonDeep
import cu.mrw.raat.ui.theme.CrimsonPrimary
import cu.mrw.raat.ui.theme.CrimsonSurface
import cu.mrw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mrw.raat.ui.theme.CrimsonSurfaceLow
import cu.mrw.raat.ui.theme.GoldAccent
import cu.mrw.raat.ui.theme.ObsidianBg
import cu.mrw.raat.ui.theme.ObsidianBgDeep
import cu.mrw.raat.ui.theme.RoseText
import cu.mrw.raat.ui.theme.RoseTextMuted
import cu.mrw.raat.ui.theme.RoseTextSecondary
import cu.mrw.raat.ui.viewmodel.RadioHomeUiState

@Composable
fun RadioHomeScreen(
  uiState: RadioHomeUiState,
  playerState: RadioPlayerUiState,
  imageLoader: ImageLoader,
  onSearchChange: (String) -> Unit,
  onSelectTab: (StationFilterTab) -> Unit,
  onSelectCountry: (String?) -> Unit,
  onSelectCategory: (String?) -> Unit,
  onClearFilters: () -> Unit,
  onStationClick: (RadioStation) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onLoadMore: () -> Unit,
  onRetryCatalog: () -> Unit,
  onExpandPlayer: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onPreviousStation: () -> Unit,
  onNextStation: () -> Unit,
  onClosePlayer: () -> Unit,
  onAboutClick: () -> Unit,
) {
  val gridState = rememberLazyGridState()

  val shouldLoadMore by remember(
    gridState,
    uiState.hasMorePages,
    uiState.isLoadingMore,
    uiState.searchQuery,
    uiState.selectedTab,
    uiState.selectedCountry,
    uiState.selectedCategory,
  ) {
    derivedStateOf {
      if (
        !uiState.hasMorePages ||
        uiState.isLoadingMore ||
        uiState.searchQuery.isNotBlank() ||
        uiState.selectedTab != StationFilterTab.ALL ||
        uiState.selectedCountry != null ||
        uiState.selectedCategory != null
      ) {
        false
      } else {
        val layoutInfo = gridState.layoutInfo
        val total = layoutInfo.totalItemsCount
        val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        total > 0 && lastVisible >= total - 8
      }
    }
  }

  LaunchedEffect(shouldLoadMore) {
    if (shouldLoadMore) {
      onLoadMore()
    }
  }

  val showMiniPlayer = uiState.activeStation != null && !uiState.isPlayerExpanded

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(ObsidianBg)
      .drawBehind {
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(CrimsonDeep.copy(alpha = 0.14f), Color.Transparent),
            center = Offset(size.width * 0.18f, 0f),
            radius = size.width * 0.75f,
          ),
          radius = size.width * 0.75f,
          center = Offset(size.width * 0.18f, 0f),
        )
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(CrimsonPrimary.copy(alpha = 0.08f), Color.Transparent),
            center = Offset(size.width * 0.85f, size.height),
            radius = size.width * 0.65f,
          ),
          radius = size.width * 0.65f,
          center = Offset(size.width * 0.85f, size.height),
        )
      },
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      HomeHeader(onAboutClick = onAboutClick)

      SearchAndFilterBar(
        searchQuery = uiState.searchQuery,
        selectedTab = uiState.selectedTab,
        selectedCountry = uiState.selectedCountry,
        selectedCategory = uiState.selectedCategory,
        availableCountries = uiState.availableCountries,
        availableCategories = uiState.availableCategories,
        favoriteCount = uiState.favoriteIds.size,
        onSearchChange = onSearchChange,
        onSelectTab = onSelectTab,
        onSelectCountry = onSelectCountry,
        onSelectCategory = onSelectCategory,
        onClearFilters = onClearFilters,
      )

      LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 112.dp),
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .testTag("stations_grid"),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
      if (uiState.priorityStations.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "priority_header") {
          Row(
            modifier = Modifier.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Star,
              contentDescription = null,
              tint = GoldAccent,
              modifier = Modifier.size(18.dp),
            )
            Column {
              Text(
                text = stringResource(R.string.priority_section_title),
                style = MaterialTheme.typography.titleMedium,
                color = RoseText,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = stringResource(R.string.priority_section_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = RoseTextSecondary,
              )
            }
          }
        }

        if (uiState.selectedTab == StationFilterTab.PRIORITY) {
          items(
            items = uiState.priorityStations,
            key = { "prio_grid_${it.id}" },
          ) { station ->
            StationCard(
              station = station,
              isFavorite = uiState.favoriteIds.contains(station.id),
              isActive = uiState.activeStation?.id == station.id,
              imageLoader = imageLoader,
              onClick = { onStationClick(station) },
              onToggleFavorite = { onToggleFavorite(station.id) },
            )
          }
        } else {
          item(span = { GridItemSpan(maxLineSpan) }, key = "priority_stations_row") {
            LazyRow(
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              contentPadding = PaddingValues(vertical = 2.dp),
            ) {
              items(uiState.priorityStations, key = { it.id }) { station ->
                PriorityStationHeroCard(
                  station = station,
                  isFavorite = uiState.favoriteIds.contains(station.id),
                  isActive = uiState.activeStation?.id == station.id,
                  imageLoader = imageLoader,
                  onStationClick = { onStationClick(station) },
                  onToggleFavorite = { onToggleFavorite(station.id) },
                )
              }
            }
          }
        }
      }

      if (uiState.selectedTab != StationFilterTab.PRIORITY) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "catalog_header") {
          val sectionTitle = listOfNotNull(
            uiState.selectedCountry,
            uiState.selectedCategory,
          ).joinToString(" • ").ifBlank { stringResource(R.string.catalog_section_title) }
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = sectionTitle,
              style = MaterialTheme.typography.titleMedium,
              color = RoseText,
              fontWeight = FontWeight.Bold,
            )
            AnimatedVisibility(
              visible = uiState.isInitialLoading,
              enter = fadeIn(),
              exit = fadeOut(),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                CircularProgressIndicator(
                  modifier = Modifier.size(14.dp),
                  strokeWidth = 2.dp,
                  color = CrimsonPrimary,
                )
                Text(
                  text = "Cargando…",
                  style = MaterialTheme.typography.labelSmall,
                  color = RoseTextSecondary,
                )
              }
            }
          }
        }
      }

      if (uiState.visibleStations.isNotEmpty()) {
        items(
          items = uiState.visibleStations,
          key = { "${it.id}_${it.url.hashCode()}" },
        ) { station ->
          StationCard(
            station = station,
            isFavorite = uiState.favoriteIds.contains(station.id),
            isActive = uiState.activeStation?.id == station.id,
            imageLoader = imageLoader,
            onClick = { onStationClick(station) },
            onToggleFavorite = { onToggleFavorite(station.id) },
          )
        }

        if (uiState.isLoadingMore && uiState.selectedTab == StationFilterTab.ALL && uiState.searchQuery.isBlank()) {
          item(span = { GridItemSpan(maxLineSpan) }, key = "loading_more_footer") {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
              horizontalArrangement = Arrangement.Center,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = CrimsonPrimary,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = stringResource(R.string.loading_more),
                style = MaterialTheme.typography.bodySmall,
                color = CrimsonPrimary,
              )
            }
          }
        }
      } else if (uiState.totalVisibleCount == 0 && !uiState.isInitialLoading && !uiState.isLoadingMore) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "empty_state") {
          EmptyCatalogState(
            message = when {
              uiState.searchQuery.isNotBlank() || uiState.selectedCountry != null || uiState.selectedCategory != null ->
                stringResource(R.string.empty_search)
              uiState.catalogError != null -> uiState.catalogError
              else -> stringResource(R.string.empty_catalog)
            },
            showRetry = uiState.catalogError != null && uiState.searchQuery.isBlank(),
            onRetry = onRetryCatalog,
          )
        }
      } else if (uiState.catalogError != null && uiState.visibleStations.isEmpty() && uiState.selectedTab != StationFilterTab.PRIORITY) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "catalog_error_banner") {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .background(CrimsonSurfaceLow)
              .border(1.dp, CrimsonBorder, RoundedCornerShape(14.dp))
              .padding(14.dp),
          ) {
            Text(
              text = uiState.catalogError,
              style = MaterialTheme.typography.bodySmall,
              color = RoseTextSecondary,
            )
          }
        }
      }

      item(span = { GridItemSpan(maxLineSpan) }, key = "bottom_nav_spacer") {
        Column {
          if (showMiniPlayer) {
            Spacer(modifier = Modifier.height(84.dp))
          }
          Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
      }
    }
    }

    AnimatedVisibility(
      visible = showMiniPlayer,
      enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
      exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
      modifier = Modifier.align(Alignment.BottomCenter),
    ) {
      uiState.activeStation?.let { active ->
        RadioMiniPlayerBar(
          station = active,
          playerState = playerState,
          imageLoader = imageLoader,
          onExpand = onExpandPlayer,
          onPrevious = onPreviousStation,
          onTogglePlayPause = onTogglePlayPause,
          onNext = onNextStation,
          onClose = onClosePlayer,
        )
      }
    }
  }
}

@Composable
private fun RadioMiniPlayerBar(
  station: RadioStation,
  playerState: RadioPlayerUiState,
  imageLoader: ImageLoader,
  onExpand: () -> Unit,
  onPrevious: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onNext: () -> Unit,
  onClose: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .navigationBarsPadding()
      .padding(horizontal = 12.dp, vertical = 10.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(
        Brush.horizontalGradient(
          colors = listOf(CrimsonSurfaceHigh, ObsidianBgDeep.copy(alpha = 0.96f)),
        ),
      )
      .border(1.dp, CrimsonBorderBright, RoundedCornerShape(18.dp))
      .clickable(onClick = onExpand)
      .padding(horizontal = 10.dp, vertical = 8.dp)
      .testTag("radio_mini_player"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Box(
      modifier = Modifier
        .size(44.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(ObsidianBgDeep)
        .border(1.dp, CrimsonBorder, RoundedCornerShape(12.dp))
        .padding(4.dp),
      contentAlignment = Alignment.Center,
    ) {
      StationLogo(
        logoUrl = station.logoUrl,
        fallbackLogoUrl = station.fallbackLogoUrl,
        localLogoResId = station.localLogoResId,
        name = station.name,
        imageLoader = imageLoader,
        modifier = Modifier.fillMaxSize(),
        fallbackIconSize = 22.dp,
      )
    }

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = station.name,
        style = MaterialTheme.typography.labelLarge,
        color = RoseText,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        AudioWaveIndicator(
          isAnimating = playerState.isPlaying && !playerState.isLoading && playerState.errorMessage == null,
          barColor = CrimsonPrimary,
          modifier = Modifier.height(12.dp),
        )
        val sub = when {
          playerState.errorMessage != null -> playerState.errorMessage
          playerState.isLoading -> playerState.statusMessage.ifBlank { stringResource(R.string.connecting) }
          playerState.nowPlayingTitle.isNotBlank() -> playerState.nowPlayingTitle
          else -> station.category.ifBlank { station.country.ifBlank { stringResource(R.string.live_badge) } }
        }
        Text(
          text = sub,
          style = MaterialTheme.typography.labelSmall,
          color = RoseTextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    IconButton(
      onClick = onPrevious,
      modifier = Modifier
        .size(36.dp)
        .clip(CircleShape)
        .testTag("radio_mini_prev_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.SkipPrevious,
        contentDescription = stringResource(R.string.previous_station),
        tint = RoseText,
        modifier = Modifier.size(20.dp),
      )
    }

    IconButton(
      onClick = onTogglePlayPause,
      modifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .background(CrimsonDeep)
        .testTag("radio_mini_play_pause_button"),
    ) {
      Icon(
        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        contentDescription = stringResource(R.string.play_pause),
        tint = Color.White,
        modifier = Modifier.size(22.dp),
      )
    }

    IconButton(
      onClick = onNext,
      modifier = Modifier
        .size(36.dp)
        .clip(CircleShape)
        .testTag("radio_mini_next_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.SkipNext,
        contentDescription = stringResource(R.string.next_station),
        tint = RoseText,
        modifier = Modifier.size(20.dp),
      )
    }

    IconButton(
      onClick = onClose,
      modifier = Modifier
        .size(32.dp)
        .clip(CircleShape)
        .testTag("radio_mini_close_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Close,
        contentDescription = stringResource(R.string.close),
        tint = RoseTextSecondary,
        modifier = Modifier.size(16.dp),
      )
    }
  }
}

@Composable
private fun HomeHeader(onAboutClick: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(
        Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, CrimsonSurfaceLow)),
      )
      .statusBarsPadding()
      .padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    MiRadioBrandIcon(size = 30.dp, tint = CrimsonPrimary)
    Spacer(modifier = Modifier.width(10.dp))
    Text(
      text = stringResource(R.string.app_name),
      style = MaterialTheme.typography.titleLarge,
      color = CrimsonPrimary,
      fontWeight = FontWeight.ExtraBold,
      modifier = Modifier.weight(1f),
    )

    IconButton(
      onClick = onAboutClick,
      modifier = Modifier
        .minimumInteractiveComponentSize()
        .testTag("about_button"),
    ) {
      Icon(
        imageVector = Icons.Outlined.Info,
        contentDescription = stringResource(R.string.about_button_desc),
        tint = CrimsonPrimary,
      )
    }
  }
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(1.dp)
      .background(CrimsonBorderBright),
  )
}

@Composable
private fun SearchAndFilterBar(
  searchQuery: String,
  selectedTab: StationFilterTab,
  selectedCountry: String?,
  selectedCategory: String?,
  availableCountries: List<cu.mrw.raat.data.model.RadioFilterOption>,
  availableCategories: List<cu.mrw.raat.data.model.RadioFilterOption>,
  favoriteCount: Int,
  onSearchChange: (String) -> Unit,
  onSelectTab: (StationFilterTab) -> Unit,
  onSelectCountry: (String?) -> Unit,
  onSelectCategory: (String?) -> Unit,
  onClearFilters: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(
          Brush.verticalGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow)),
        )
        .border(
          width = 1.dp,
          color = if (searchQuery.isNotEmpty()) CrimsonDeep else CrimsonBorder,
          shape = RoundedCornerShape(14.dp),
        )
        .padding(horizontal = 14.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = Icons.Rounded.Search,
        contentDescription = null,
        tint = CrimsonPrimary.copy(alpha = 0.9f),
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Box(
        modifier = Modifier
          .weight(1f)
          .padding(vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        if (searchQuery.isEmpty()) {
          Text(
            text = stringResource(R.string.search_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = RoseTextMuted,
          )
        }
        BasicTextField(
          value = searchQuery,
          onValueChange = onSearchChange,
          singleLine = true,
          textStyle = MaterialTheme.typography.bodyLarge.copy(color = RoseText),
          cursorBrush = SolidColor(CrimsonPrimary),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("search_input"),
        )
      }
      if (searchQuery.isNotEmpty()) {
        IconButton(
          onClick = { onSearchChange("") },
          modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .testTag("clear_search_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.clear_search),
            tint = RoseText,
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }

    LazyRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      items(StationFilterTab.entries) { tab ->
        val isSelected = selectedTab == tab
        val label = if (tab == StationFilterTab.FAVORITES && favoriteCount > 0) {
          "${tab.label} ($favoriteCount)"
        } else {
          tab.label
        }
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
              if (isSelected) {
                Brush.linearGradient(colors = listOf(CrimsonDeep, CrimsonPrimary))
              } else {
                Brush.linearGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow))
              }
            )
            .border(
              width = 1.dp,
              color = if (isSelected) CrimsonPrimary else CrimsonBorder,
              shape = RoundedCornerShape(999.dp),
            )
            .clickable { onSelectTab(tab) }
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("filter_tab_${tab.name.lowercase()}"),
        ) {
          Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isSelected) Color.White else RoseTextSecondary,
          )
        }
      }
    }

    RadioCountryCategoryFilterBar(
      selectedCountry = selectedCountry,
      selectedCategory = selectedCategory,
      availableCountries = availableCountries,
      availableCategories = availableCategories,
      onSelectCountry = onSelectCountry,
      onSelectCategory = onSelectCategory,
      onClearFilters = onClearFilters,
    )
  }
}

@Composable
private fun StationCard(
  station: RadioStation,
  isFavorite: Boolean,
  isActive: Boolean,
  imageLoader: ImageLoader,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .background(
        Brush.verticalGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow)),
      )
      .border(
        width = if (isActive) 1.5.dp else 1.dp,
        color = if (isActive) CrimsonPrimary else CrimsonBorder,
        shape = RoundedCornerShape(14.dp),
      )
      .clickable(onClick = onClick)
      .padding(8.dp)
      .testTag("station_card_${station.id}"),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1.65f)
        .clip(RoundedCornerShape(10.dp))
        .background(ObsidianBgDeep),
      contentAlignment = Alignment.Center,
    ) {
      StationLogo(
        logoUrl = station.logoUrl,
        fallbackLogoUrl = station.fallbackLogoUrl,
        localLogoResId = station.localLogoResId,
        name = station.name,
        imageLoader = imageLoader,
        modifier = Modifier
          .fillMaxSize()
          .padding(6.dp),
      )
      Box(
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(3.dp)
          .size(24.dp)
          .clip(CircleShape)
          .background(ObsidianBgDeep.copy(alpha = 0.7f))
          .clickable(onClick = onToggleFavorite),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorita",
          tint = if (isFavorite) CrimsonPrimary else RoseTextSecondary.copy(alpha = 0.7f),
          modifier = Modifier.size(13.dp),
        )
      }
    }

    Text(
      text = station.name,
      style = MaterialTheme.typography.labelMedium,
      color = RoseText,
      textAlign = TextAlign.Center,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      lineHeight = 14.sp,
      modifier = Modifier.height(29.dp),
    )

    val cardMeta = listOf(station.country, station.category)
      .filter { it.isNotBlank() }
      .joinToString(" • ")
    if (cardMeta.isNotBlank()) {
      Text(
        text = cardMeta,
        style = MaterialTheme.typography.labelSmall,
        color = RoseTextSecondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        fontSize = 10.sp,
      )
    }
  }
}

@Composable
private fun PriorityStationHeroCard(
  station: RadioStation,
  isFavorite: Boolean,
  isActive: Boolean,
  imageLoader: ImageLoader,
  onStationClick: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  Column(
    modifier = Modifier
      .width(226.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(
        Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, CrimsonSurfaceLow)),
      )
      .border(
        width = if (isActive) 1.5.dp else 1.dp,
        color = if (isActive) CrimsonPrimary else CrimsonBorderBright,
        shape = RoundedCornerShape(18.dp),
      )
      .clickable(onClick = onStationClick)
      .padding(12.dp)
      .testTag("hero_station_${station.id}"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      LivePulseBadge(
        label = stringResource(R.string.live_badge),
        compact = true,
      )
      IconButton(
        onClick = onToggleFavorite,
        modifier = Modifier
          .size(34.dp)
          .testTag("fav_hero_${station.id}"),
      ) {
        Icon(
          imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorita",
          tint = if (isFavorite) CrimsonPrimary else RoseTextSecondary,
          modifier = Modifier.size(18.dp),
        )
      }
    }

    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(74.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(ObsidianBgDeep)
        .padding(10.dp),
      contentAlignment = Alignment.Center,
    ) {
      StationLogo(
        logoUrl = station.logoUrl,
        fallbackLogoUrl = station.fallbackLogoUrl,
        localLogoResId = station.localLogoResId,
        name = station.name,
        imageLoader = imageLoader,
        modifier = Modifier.fillMaxSize(),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = station.name,
          style = MaterialTheme.typography.titleMedium,
          color = RoseText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = station.category.ifBlank { station.country.ifBlank { "Cuba" } },
          style = MaterialTheme.typography.labelSmall,
          color = RoseTextSecondary,
        )
      }
      Box(
        modifier = Modifier
          .size(34.dp)
          .clip(CircleShape)
          .background(CrimsonDeep),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.PlayArrow,
          contentDescription = "Escuchar ${station.name}",
          tint = Color.White,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
fun StationLogo(
  logoUrl: String,
  fallbackLogoUrl: String = "",
  @DrawableRes localLogoResId: Int? = null,
  name: String,
  imageLoader: ImageLoader,
  modifier: Modifier = Modifier,
  fallbackIconSize: Dp = 28.dp,
) {
  if (localLogoResId != null) {
    Image(
      painter = painterResource(id = localLogoResId),
      contentDescription = name,
      contentScale = ContentScale.Fit,
      modifier = modifier,
    )
  } else if (logoUrl.isBlank()) {
    MiRadioBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.85f))
  } else {
    SubcomposeAsyncImage(
      model = logoUrl,
      imageLoader = imageLoader,
      contentDescription = name,
      contentScale = ContentScale.Fit,
      modifier = modifier,
      loading = {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          MiRadioBrandIcon(size = fallbackIconSize * 0.9f, tint = CrimsonDeep.copy(alpha = 0.45f))
        }
      },
      error = {
        if (fallbackLogoUrl.isNotBlank() && fallbackLogoUrl != logoUrl) {
          SubcomposeAsyncImage(
            model = fallbackLogoUrl,
            imageLoader = imageLoader,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            error = {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MiRadioBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.85f))
              }
            },
          )
        } else {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MiRadioBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.85f))
          }
        }
      },
    )
  }
}

@Composable
private fun EmptyCatalogState(
  message: String,
  showRetry: Boolean,
  onRetry: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 48.dp, horizontal = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    MiRadioBrandIcon(size = 44.dp, tint = RoseTextMuted)
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = RoseTextSecondary,
      textAlign = TextAlign.Center,
    )
    if (showRetry) {
      Button(
        onClick = onRetry,
        colors = ButtonDefaults.buttonColors(containerColor = CrimsonDeep),
        shape = RoundedCornerShape(999.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Refresh,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(R.string.retry))
      }
    }
  }
}
