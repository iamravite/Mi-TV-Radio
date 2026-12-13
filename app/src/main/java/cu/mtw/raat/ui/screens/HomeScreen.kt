package cu.mtw.raat.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import cu.mtw.raat.R
import cu.mtw.raat.data.model.ChannelFilterTab
import cu.mtw.raat.data.model.TvChannel
import cu.mtw.raat.player.PlayerUiState
import cu.mtw.raat.ui.components.CountryCategoryFilterBar
import cu.mtw.raat.ui.components.LivePulseBadge
import cu.mtw.raat.ui.components.MiTvBrandIcon
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.CrimsonSurfaceLow
import cu.mtw.raat.ui.theme.GoldAccent
import cu.mtw.raat.ui.theme.ObsidianBg
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextMuted
import cu.mtw.raat.ui.theme.RoseTextSecondary
import cu.mtw.raat.ui.viewmodel.HomeUiState

@Composable
fun HomeScreen(
  uiState: HomeUiState,
  playerState: PlayerUiState,
  imageLoader: ImageLoader,
  onSearchChange: (String) -> Unit,
  onSelectTab: (ChannelFilterTab) -> Unit,
  onSelectCountry: (String?) -> Unit,
  onSelectCategory: (String?) -> Unit,
  onClearFilters: () -> Unit,
  onChannelClick: (TvChannel) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onExpandPlayer: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onClosePlayer: () -> Unit,
  onMiniVideoSlotPositioned: (Rect) -> Unit,
  onAboutClick: () -> Unit,
) {
  val showMiniPlayer = uiState.activeChannel != null && !uiState.isPlayerExpanded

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
    HomeHeader(
      onAboutClick = onAboutClick,
    )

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
      columns = GridCells.Adaptive(minSize = 112.dp),
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .testTag("channels_grid"),
      contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (uiState.priorityHeroes.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "priority_header") {
          SectionHeader(
            title = stringResource(R.string.priority_section_title),
            subtitle = stringResource(R.string.priority_section_subtitle),
            showStar = true,
          )
        }

        item(span = { GridItemSpan(maxLineSpan) }, key = "priority_heroes") {
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
          ) {
            items(uiState.priorityHeroes, key = { it.id }) { hero ->
              PriorityHeroCard(
                channel = hero,
                isFavorite = uiState.favoriteIds.contains(hero.id),
                isActive = uiState.activeChannel?.id == hero.id,
                imageLoader = imageLoader,
                onChannelClick = onChannelClick,
                onToggleFavorite = onToggleFavorite,
              )
            }
          }
        }
      }

      if (uiState.prioritySecondary.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "secondary_header") {
          SectionHeader(
            title = stringResource(R.string.other_featured_title),
            subtitle = null,
            showStar = false,
            modifier = Modifier.padding(top = 6.dp),
          )
        }

        item(span = { GridItemSpan(maxLineSpan) }, key = "priority_secondary") {
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
          ) {
            items(uiState.prioritySecondary, key = { it.id }) { ch ->
              PriorityCompactCard(
                channel = ch,
                isFavorite = uiState.favoriteIds.contains(ch.id),
                isActive = uiState.activeChannel?.id == ch.id,
                imageLoader = imageLoader,
                onClick = { onChannelClick(ch) },
                onToggleFavorite = { onToggleFavorite(ch.id) },
              )
            }
          }
        }
      }

      if (uiState.selectedTab != ChannelFilterTab.PRIORITY) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "catalog_header") {
          val sectionTitle = listOfNotNull(
            uiState.selectedCountry,
            uiState.selectedCategory,
          ).joinToString(" • ").ifBlank { stringResource(R.string.catalog_section_title) }
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            SectionHeader(
              title = sectionTitle,
              subtitle = null,
              showStar = false,
            )
            AnimatedVisibility(
              visible = uiState.isRefreshing,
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
                  text = "Actualizando…",
                  style = MaterialTheme.typography.labelSmall,
                  color = RoseTextSecondary,
                )
              }
            }
          }
        }
      }

      if (uiState.catalogChannels.isNotEmpty()) {
        items(
          items = uiState.catalogChannels,
          key = { "${it.id}_${it.url.hashCode()}" },
        ) { channel ->
          CatalogChannelCard(
            channel = channel,
            isFavorite = uiState.favoriteIds.contains(channel.id),
            isActive = uiState.activeChannel?.id == channel.id,
            imageLoader = imageLoader,
            onClick = { onChannelClick(channel) },
            onToggleFavorite = { onToggleFavorite(channel.id) },
          )
        }
      } else if (uiState.totalVisibleCount == 0 && !uiState.isRefreshing) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "empty_state") {
          EmptyCatalogState(
            message = when {
              uiState.searchQuery.isNotBlank() || uiState.selectedCountry != null || uiState.selectedCategory != null ->
                stringResource(R.string.empty_search)
              uiState.catalogError != null -> uiState.catalogError
              else -> stringResource(R.string.empty_catalog)
            },
          )
        }
      } else if (uiState.catalogError != null && uiState.catalogChannels.isEmpty()) {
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
            Spacer(modifier = Modifier.height(98.dp))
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
      uiState.activeChannel?.let { active ->
        MiniVideoPlayerBar(
          channel = active,
          playerState = playerState,
          onExpand = onExpandPlayer,
          onTogglePlayPause = onTogglePlayPause,
          onClose = onClosePlayer,
          onVideoSlotPositioned = onMiniVideoSlotPositioned,
        )
      }
    }
  }
}

@Composable
private fun MiniVideoPlayerBar(
  channel: TvChannel,
  playerState: PlayerUiState,
  onExpand: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onClose: () -> Unit,
  onVideoSlotPositioned: (Rect) -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .navigationBarsPadding()
      .padding(horizontal = 10.dp, vertical = 10.dp)
      .clip(RoundedCornerShape(16.dp))
      .background(
        Brush.horizontalGradient(
          colors = listOf(CrimsonSurfaceHigh, ObsidianBgDeep.copy(alpha = 0.96f)),
        ),
      )
      .border(1.dp, CrimsonBorderBright, RoundedCornerShape(16.dp))
      .clickable(onClick = onExpand)
      .padding(6.dp)
      .testTag("tv_mini_player"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 16:9 transparent anchor where MiTvVideoStage renders the live continuous video
    Box(
      modifier = Modifier
        .width(120.dp)
        .height(68.dp)
        .clip(RoundedCornerShape(10.dp))
        .border(1.dp, CrimsonPrimary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
        .onGloballyPositioned { coords ->
          onVideoSlotPositioned(coords.boundsInRoot())
        }
        .testTag("tv_mini_video_slot"),
    )

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = channel.name,
        style = MaterialTheme.typography.titleSmall,
        color = RoseText,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(2.dp))
      val statusText = when {
        playerState.errorMessage != null -> playerState.errorMessage
        playerState.isLoading -> playerState.statusMessage.ifBlank { stringResource(R.string.connecting) }
        else -> "${stringResource(R.string.live_badge)} • ${playerState.activeResolutionLabel}"
      }
      Text(
        text = statusText,
        style = MaterialTheme.typography.labelSmall,
        color = if (playerState.errorMessage != null) CrimsonPrimary else RoseTextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }

    IconButton(
      onClick = onTogglePlayPause,
      modifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .background(CrimsonDeep)
        .testTag("tv_mini_play_pause_button"),
    ) {
      Icon(
        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        contentDescription = stringResource(R.string.play_pause),
        tint = Color.White,
        modifier = Modifier.size(22.dp),
      )
    }

    IconButton(
      onClick = onClose,
      modifier = Modifier
        .size(36.dp)
        .clip(CircleShape)
        .testTag("tv_mini_close_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Close,
        contentDescription = stringResource(R.string.close),
        tint = RoseTextSecondary,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun HomeHeader(
  onAboutClick: () -> Unit,
) {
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
    MiTvBrandIcon(size = 30.dp, tint = CrimsonPrimary)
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
  selectedTab: ChannelFilterTab,
  selectedCountry: String?,
  selectedCategory: String?,
  availableCountries: List<cu.mtw.raat.data.model.CatalogFilterOption>,
  availableCategories: List<cu.mtw.raat.data.model.CatalogFilterOption>,
  favoriteCount: Int,
  onSearchChange: (String) -> Unit,
  onSelectTab: (ChannelFilterTab) -> Unit,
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
      items(ChannelFilterTab.entries) { tab ->
        val isSelected = selectedTab == tab
        val label = if (tab == ChannelFilterTab.FAVORITES && favoriteCount > 0) {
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

    CountryCategoryFilterBar(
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
private fun SectionHeader(
  title: String,
  subtitle: String?,
  showStar: Boolean,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    if (showStar) {
      Icon(
        imageVector = Icons.Rounded.Star,
        contentDescription = null,
        tint = GoldAccent,
        modifier = Modifier.size(18.dp),
      )
    }
    Column {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = RoseText,
        fontWeight = FontWeight.Bold,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = RoseTextSecondary,
        )
      }
    }
  }
}

@Composable
private fun PriorityHeroCard(
  channel: TvChannel,
  isFavorite: Boolean,
  isActive: Boolean,
  imageLoader: ImageLoader,
  onChannelClick: (TvChannel) -> Unit,
  onToggleFavorite: (String) -> Unit,
) {
  Column(
    modifier = Modifier
      .width(236.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(
        Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, CrimsonSurfaceLow)),
      )
      .border(
        width = if (isActive) 1.5.dp else 1.dp,
        color = if (isActive) CrimsonPrimary else CrimsonBorderBright,
        shape = RoundedCornerShape(18.dp),
      )
      .clickable { onChannelClick(channel) }
      .padding(12.dp)
      .testTag("hero_channel_${channel.id}"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      LivePulseBadge(compact = true)
      IconButton(
        onClick = { onToggleFavorite(channel.id) },
        modifier = Modifier
          .size(34.dp)
          .testTag("fav_hero_${channel.id}"),
      ) {
        Icon(
          imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorito",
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
      ChannelLogo(
        logoUrl = channel.logoUrl,
        fallbackLogoUrl = channel.fallbackLogoUrl,
        name = channel.name,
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
          text = channel.name,
          style = MaterialTheme.typography.titleMedium,
          color = RoseText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val heroMeta = listOf(channel.country, channel.category)
          .filter { it.isNotBlank() }
          .joinToString(" • ")
          .ifBlank { "Popular" }
        Text(
          text = heroMeta,
          style = MaterialTheme.typography.labelSmall,
          color = RoseTextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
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
          contentDescription = "Ver ${channel.name}",
          tint = Color.White,
          modifier = Modifier.size(20.dp),
        )
      }
    }

    if (channel.subChannels.isNotEmpty()) {
      channel.subChannels.forEach { sub ->
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, CrimsonBorder, RoundedCornerShape(10.dp))
            .clickable { onChannelClick(sub) }
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag("sub_channel_${sub.id}"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(
            modifier = Modifier
              .size(24.dp)
              .clip(RoundedCornerShape(6.dp))
              .background(ObsidianBgDeep)
              .padding(2.dp),
            contentAlignment = Alignment.Center,
          ) {
            ChannelLogo(
              logoUrl = sub.logoUrl,
              fallbackLogoUrl = sub.fallbackLogoUrl,
              name = sub.name,
              imageLoader = imageLoader,
              modifier = Modifier.fillMaxSize(),
              fallbackIconSize = 14.dp,
            )
          }
          Text(
            text = sub.name,
            style = MaterialTheme.typography.labelMedium,
            color = RoseText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = RoseTextSecondary,
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun PriorityCompactCard(
  channel: TvChannel,
  isFavorite: Boolean,
  isActive: Boolean,
  imageLoader: ImageLoader,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  Column(
    modifier = Modifier
      .width(126.dp)
      .clip(RoundedCornerShape(14.dp))
      .background(
        Brush.verticalGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow)),
      )
      .border(
        width = if (isActive) 1.5.dp else 1.dp,
        color = if (isActive) CrimsonPrimary else CrimsonBorderBright.copy(alpha = 0.8f),
        shape = RoundedCornerShape(14.dp),
      )
      .clickable(onClick = onClick)
      .padding(8.dp)
      .testTag("featured_channel_${channel.id}"),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(58.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(ObsidianBgDeep),
      contentAlignment = Alignment.Center,
    ) {
      ChannelLogo(
        logoUrl = channel.logoUrl,
        fallbackLogoUrl = channel.fallbackLogoUrl,
        name = channel.name,
        imageLoader = imageLoader,
        modifier = Modifier
          .fillMaxSize()
          .padding(6.dp),
      )
      Box(
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(3.dp)
          .size(22.dp)
          .clip(CircleShape)
          .background(ObsidianBgDeep.copy(alpha = 0.72f))
          .clickable(onClick = onToggleFavorite),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorito",
          tint = if (isFavorite) CrimsonPrimary else RoseTextSecondary,
          modifier = Modifier.size(12.dp),
        )
      }
    }

    Text(
      text = channel.name,
      style = MaterialTheme.typography.labelMedium,
      color = RoseText,
      textAlign = TextAlign.Center,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      lineHeight = 14.sp,
    )
  }
}

@Composable
private fun CatalogChannelCard(
  channel: TvChannel,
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
      .testTag("catalog_channel_${channel.id}"),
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
      ChannelLogo(
        logoUrl = channel.logoUrl,
        fallbackLogoUrl = channel.fallbackLogoUrl,
        name = channel.name,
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
          contentDescription = "Favorito",
          tint = if (isFavorite) CrimsonPrimary else RoseTextSecondary.copy(alpha = 0.7f),
          modifier = Modifier.size(13.dp),
        )
      }
    }

    Text(
      text = channel.name,
      style = MaterialTheme.typography.labelMedium,
      color = RoseText,
      textAlign = TextAlign.Center,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      lineHeight = 14.sp,
      modifier = Modifier.height(29.dp),
    )

    val cardMeta = listOf(channel.country, channel.category)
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
private fun ChannelLogo(
  logoUrl: String,
  fallbackLogoUrl: String = "",
  name: String,
  imageLoader: ImageLoader,
  modifier: Modifier = Modifier,
  fallbackIconSize: androidx.compose.ui.unit.Dp = 28.dp,
) {
  var useFallback by remember(logoUrl, fallbackLogoUrl) { mutableStateOf(false) }
  var showPlaceholder by remember(logoUrl, fallbackLogoUrl) { mutableStateOf(true) }
  var allFailed by remember(logoUrl, fallbackLogoUrl) { mutableStateOf(false) }

  val activeUrl = when {
    logoUrl.isBlank() && fallbackLogoUrl.isBlank() -> ""
    useFallback -> fallbackLogoUrl
    logoUrl.isNotBlank() -> logoUrl
    else -> fallbackLogoUrl
  }

  if (activeUrl.isBlank() || allFailed) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
      MiTvBrandIcon(size = fallbackIconSize, tint = CrimsonDeep.copy(alpha = 0.85f))
    }
  } else {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
      if (showPlaceholder) {
        MiTvBrandIcon(size = fallbackIconSize * 0.9f, tint = CrimsonDeep.copy(alpha = 0.45f))
      }
      AsyncImage(
        model = activeUrl,
        imageLoader = imageLoader,
        contentDescription = name,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
        onLoading = { showPlaceholder = true },
        onSuccess = { showPlaceholder = false },
        onError = {
          if (!useFallback && fallbackLogoUrl.isNotBlank() && fallbackLogoUrl != logoUrl) {
            useFallback = true
          } else {
            showPlaceholder = false
            allFailed = true
          }
        },
      )
    }
  }
}

@Composable
private fun EmptyCatalogState(message: String) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 48.dp, horizontal = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    MiTvBrandIcon(size = 44.dp, tint = RoseTextMuted)
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = RoseTextSecondary,
      textAlign = TextAlign.Center,
    )
  }
}
