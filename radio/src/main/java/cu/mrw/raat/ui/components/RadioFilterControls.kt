package cu.mrw.raat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cu.mrw.raat.R
import cu.mrw.raat.data.model.RadioFilterOption
import cu.mrw.raat.ui.theme.CrimsonBorder
import cu.mrw.raat.ui.theme.CrimsonBorderBright
import cu.mrw.raat.ui.theme.CrimsonDeep
import cu.mrw.raat.ui.theme.CrimsonPrimary
import cu.mrw.raat.ui.theme.CrimsonSurface
import cu.mrw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mrw.raat.ui.theme.CrimsonSurfaceLow
import cu.mrw.raat.ui.theme.GoldAccent
import cu.mrw.raat.ui.theme.ObsidianBgDeep
import cu.mrw.raat.ui.theme.RoseText
import cu.mrw.raat.ui.theme.RoseTextMuted
import cu.mrw.raat.ui.theme.RoseTextSecondary

@Composable
fun RadioCountryCategoryFilterBar(
  selectedCountry: String?,
  selectedCategory: String?,
  availableCountries: List<RadioFilterOption>,
  availableCategories: List<RadioFilterOption>,
  onSelectCountry: (String?) -> Unit,
  onSelectCategory: (String?) -> Unit,
  onClearFilters: () -> Unit,
) {
  var showCountryPicker by remember { mutableStateOf(false) }
  var showCategoryPicker by remember { mutableStateOf(false) }

  LazyRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    contentPadding = PaddingValues(vertical = 2.dp),
  ) {
    item(key = "country_filter_chip") {
      RadioFilterSelectorChip(
        icon = Icons.Rounded.Public,
        label = selectedCountry ?: stringResource(R.string.filter_country_all),
        isActive = selectedCountry != null,
        onClick = { showCountryPicker = true },
        onClear = if (selectedCountry != null) {
          { onSelectCountry(null) }
        } else {
          null
        },
        modifier = Modifier.testTag("filter_country_chip"),
      )
    }

    item(key = "category_filter_chip") {
      RadioFilterSelectorChip(
        icon = Icons.Rounded.Category,
        label = selectedCategory ?: stringResource(R.string.filter_category_all),
        isActive = selectedCategory != null,
        onClick = { showCategoryPicker = true },
        onClear = if (selectedCategory != null) {
          { onSelectCategory(null) }
        } else {
          null
        },
        modifier = Modifier.testTag("filter_category_chip"),
      )
    }

    if (selectedCountry != null || selectedCategory != null) {
      item(key = "clear_filters_chip") {
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, CrimsonBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClearFilters)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag("filter_clear_all_chip"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = null,
            tint = RoseTextSecondary,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = stringResource(R.string.filter_clear),
            style = MaterialTheme.typography.labelMedium,
            color = RoseTextSecondary,
          )
        }
      }
    }
  }

  if (showCountryPicker) {
    RadioFilterPickerDialog(
      title = stringResource(R.string.filter_country_title),
      allLabel = stringResource(R.string.filter_all_countries),
      options = availableCountries,
      selectedOption = selectedCountry,
      enableSearch = availableCountries.size > 7,
      searchHint = stringResource(R.string.filter_search_country_hint),
      onSelect = { country ->
        onSelectCountry(country)
        showCountryPicker = false
      },
      onDismiss = { showCountryPicker = false },
    )
  }

  if (showCategoryPicker) {
    RadioFilterPickerDialog(
      title = stringResource(R.string.filter_category_title),
      allLabel = stringResource(R.string.filter_all_categories),
      options = availableCategories,
      selectedOption = selectedCategory,
      enableSearch = false,
      searchHint = "",
      onSelect = { category ->
        onSelectCategory(category)
        showCategoryPicker = false
      },
      onDismiss = { showCategoryPicker = false },
    )
  }
}

@Composable
private fun RadioFilterSelectorChip(
  icon: ImageVector,
  label: String,
  isActive: Boolean,
  onClick: () -> Unit,
  onClear: (() -> Unit)?,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(999.dp))
      .background(
        if (isActive) {
          Brush.linearGradient(colors = listOf(CrimsonDeep.copy(alpha = 0.85f), CrimsonSurfaceHigh))
        } else {
          Brush.linearGradient(colors = listOf(CrimsonSurface, CrimsonSurfaceLow))
        },
      )
      .border(
        width = 1.dp,
        color = if (isActive) CrimsonPrimary else CrimsonBorder,
        shape = RoundedCornerShape(999.dp),
      )
      .clickable(onClick = onClick)
      .padding(start = 12.dp, top = 7.dp, end = if (onClear != null) 8.dp else 10.dp, bottom = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = if (isActive) GoldAccent else CrimsonPrimary.copy(alpha = 0.85f),
      modifier = Modifier.size(16.dp),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = if (isActive) Color.White else RoseText,
      fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    if (onClear != null) {
      Box(
        modifier = Modifier
          .size(20.dp)
          .clip(CircleShape)
          .background(Color.White.copy(alpha = 0.14f))
          .clickable(onClick = onClear),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = stringResource(R.string.filter_clear),
          tint = Color.White,
          modifier = Modifier.size(12.dp),
        )
      }
    } else {
      Icon(
        imageVector = Icons.Rounded.KeyboardArrowDown,
        contentDescription = null,
        tint = RoseTextSecondary,
        modifier = Modifier.size(16.dp),
      )
    }
  }
}

@Composable
private fun RadioFilterPickerDialog(
  title: String,
  allLabel: String,
  options: List<RadioFilterOption>,
  selectedOption: String?,
  enableSearch: Boolean,
  searchHint: String,
  onSelect: (String?) -> Unit,
  onDismiss: () -> Unit,
) {
  var query by remember { mutableStateOf("") }
  val filtered = remember(options, query) {
    val q = query.trim().lowercase()
    if (q.isEmpty()) options else options.filter { it.name.lowercase().contains(q) }
  }

  Dialog(onDismissRequest = onDismiss) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = CrimsonSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, CrimsonBorderBright, RoundedCornerShape(22.dp)),
    ) {
      Column(
        modifier = Modifier
          .background(
            Brush.verticalGradient(colors = listOf(CrimsonSurfaceHigh, ObsidianBgDeep)),
          )
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = CrimsonPrimary,
            fontWeight = FontWeight.Bold,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.close),
              tint = RoseTextSecondary,
            )
          }
        }

        if (enableSearch) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(CrimsonSurfaceLow)
              .border(1.dp, CrimsonBorder, RoundedCornerShape(12.dp))
              .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.Search,
              contentDescription = null,
              tint = RoseTextSecondary,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
              if (query.isEmpty()) {
                Text(
                  text = searchHint,
                  style = MaterialTheme.typography.bodyMedium,
                  color = RoseTextMuted,
                )
              }
              BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = RoseText),
                cursorBrush = SolidColor(CrimsonPrimary),
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }

        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (query.isBlank()) {
            item(key = "all_option") {
              RadioFilterPickerRow(
                name = allLabel,
                count = null,
                selected = selectedOption == null,
                onClick = { onSelect(null) },
              )
            }
          }
          items(filtered, key = { it.name }) { opt ->
            RadioFilterPickerRow(
              name = opt.name,
              count = opt.count.takeIf { it > 0 },
              selected = selectedOption == opt.name,
              onClick = { onSelect(opt.name) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun RadioFilterPickerRow(
  name: String,
  count: Int?,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .background(if (selected) CrimsonDeep.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.04f))
      .border(
        width = 1.dp,
        color = if (selected) CrimsonPrimary else CrimsonBorder,
        shape = RoundedCornerShape(12.dp),
      )
      .clickable(onClick = onClick)
      .padding(horizontal = 14.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = name,
      style = MaterialTheme.typography.bodyLarge,
      color = if (selected) Color.White else RoseText,
      fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
      modifier = Modifier.weight(1f),
    )
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (count != null) {
        Text(
          text = count.toString(),
          style = MaterialTheme.typography.labelMedium,
          color = RoseTextSecondary,
        )
      }
      if (selected) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = null,
          tint = GoldAccent,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}
