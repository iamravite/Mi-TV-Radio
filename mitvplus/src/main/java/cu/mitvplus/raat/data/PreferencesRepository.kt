package cu.mitvplus.raat.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cu.mitvplus.raat.data.model.AspectRatioMode
import cu.mitvplus.raat.data.model.FavoriteSortOrder
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.LiveChannelSubtitleOverride
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.SeasonalThemeMode
import cu.mitvplus.raat.data.model.SubtitleBackground
import cu.mitvplus.raat.data.model.SubtitleColor
import cu.mitvplus.raat.data.model.SubtitleSize
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.data.model.VodTitleAudioSubOverride
import cu.mitvplus.raat.data.model.WatchHistoryEntry
import cu.mitvplus.raat.data.WeatherRepository
import cu.mitvplus.raat.data.WeatherUiState
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeDefaultChannels
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.appDataStore by preferencesDataStore(name = "mitvplus_prefs")

class PreferencesRepository(private val context: Context) {

    private companion object {
        val REMOVED_DEMO_VOD_IDS = setOf(
            "vod_sintel",
            "vod_tears_of_steel",
            "vod_big_buck_bunny",
            "vod_elephants_dream",
            "vod_the_general",
            "vod_his_girl_friday",
            "vod_charade",
            "vod_series_caminandes"
        )
    }

    private object Keys {
        val FAVORITE_CHANNELS = stringSetPreferencesKey("favorite_channels")
        val SEEDED_DEFAULT_FAVORITE_KEYS = stringSetPreferencesKey("seeded_default_favorite_keys")
        val FAVORITE_SORT_ORDER = stringPreferencesKey("favorite_sort_order")
        val MY_LIST_IDS = stringSetPreferencesKey("my_list_ids")
        val WATCH_HISTORY_JSON = stringPreferencesKey("watch_history_json")
        val PER_TITLE_AUDIO_SUB_JSON = stringPreferencesKey("per_title_audio_sub_json")
        val PER_CHANNEL_SUBTITLES_JSON = stringPreferencesKey("per_channel_subtitles_json")
        val PREFERRED_RESOLUTION_HEIGHT = intPreferencesKey("preferred_resolution_height")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val SUBTITLE_ENABLED = booleanPreferencesKey("subtitle_enabled")
        val SUBTITLE_LANG = stringPreferencesKey("subtitle_lang")
        val AUDIO_LANG = stringPreferencesKey("audio_lang")
        val SUBTITLE_SIZE = stringPreferencesKey("subtitle_size")
        val SUBTITLE_COLOR = stringPreferencesKey("subtitle_color")
        val SUBTITLE_BG = stringPreferencesKey("subtitle_bg")
        val M3U_SOURCES_JSON = stringPreferencesKey("m3u_sources_json")
        val LAST_WATCHED_CHANNEL_ID = stringPreferencesKey("last_watched_channel_id")
        val RECENT_LIVE_CHANNELS_JSON = stringPreferencesKey("recent_live_channels_json")
        val INSTALLED_APK_SIGNATURE = stringPreferencesKey("installed_apk_signature")
        val ACKNOWLEDGED_RELEASE_FINGERPRINT = stringPreferencesKey("acknowledged_release_fingerprint")
        val PENDING_INSTALLED_RELEASE_FINGERPRINT = stringPreferencesKey("pending_installed_release_fingerprint")
        val PER_CHANNEL_RESOLUTION_JSON = stringPreferencesKey("per_channel_resolution_json")
        val SEASONAL_THEME_MODE = stringPreferencesKey("seasonal_theme_mode")
        val YOUTUBE_SUBSCRIPTIONS_JSON = stringPreferencesKey("youtube_subscriptions_json")
        val YOUTUBE_DEFAULT_SUBS_SEEDED = booleanPreferencesKey("youtube_default_subs_seeded")
        val DNS_MODE = stringPreferencesKey("dns_mode")
        val UNSTABLE_NETWORK_MODE = booleanPreferencesKey("unstable_network_mode")
        val WEATHER_COORDINATES = stringPreferencesKey("weather_coordinates")
    }

    val preferencesFlow: Flow<UserPreferencesState> = context.appDataStore.data.map { prefs ->
        val storedM3u = parseM3uSources(prefs[Keys.M3U_SOURCES_JSON])
        val m3uSources = mergePresetM3uSources(storedM3u)
        val ytSeeded = prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] == true
        val ytSubs = if (!ytSeeded && prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON].isNullOrBlank()) {
            YouTubeDefaultChannels.defaults
        } else {
            parseYouTubeSubscriptions(prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON])
        }
        UserPreferencesState(
            favoriteChannelIds = prefs[Keys.FAVORITE_CHANNELS] ?: emptySet(),
            seededDefaultFavoriteKeys = prefs[Keys.SEEDED_DEFAULT_FAVORITE_KEYS] ?: emptySet(),
            favoriteSortOrder = enumOrDefault(prefs[Keys.FAVORITE_SORT_ORDER], FavoriteSortOrder.BY_NAME_ASC),
            myListIds = prefs[Keys.MY_LIST_IDS] ?: emptySet(),
            watchHistory = parseWatchHistory(prefs[Keys.WATCH_HISTORY_JSON]),
            lastWatchedChannelId = prefs[Keys.LAST_WATCHED_CHANNEL_ID] ?: "",
            recentLiveChannels = parseRecentLiveChannels(prefs[Keys.RECENT_LIVE_CHANNELS_JSON]),
            perTitleAudioSubOverrides = parsePerTitleAudioSubs(prefs[Keys.PER_TITLE_AUDIO_SUB_JSON]),
            perChannelSubtitleOverrides = parsePerChannelSubtitles(prefs[Keys.PER_CHANNEL_SUBTITLES_JSON]),
            preferredResolutionHeight = prefs[Keys.PREFERRED_RESOLUTION_HEIGHT] ?: 720,
            perChannelResolutionHeight = parsePerChannelResolutions(prefs[Keys.PER_CHANNEL_RESOLUTION_JSON]),
            aspectRatioMode = enumOrDefault(prefs[Keys.ASPECT_RATIO], AspectRatioMode.CONTAIN),
            subtitleEnabled = prefs[Keys.SUBTITLE_ENABLED] ?: false,
            subtitleLanguage = prefs[Keys.SUBTITLE_LANG] ?: "Español",
            audioLanguage = prefs[Keys.AUDIO_LANG] ?: "Español Latino",
            subtitleSize = enumOrDefault(prefs[Keys.SUBTITLE_SIZE], SubtitleSize.NORMAL),
            subtitleColor = enumOrDefault(prefs[Keys.SUBTITLE_COLOR], SubtitleColor.WHITE),
            subtitleBackground = enumOrDefault(prefs[Keys.SUBTITLE_BG], SubtitleBackground.OUTLINE),
            seasonalThemeMode = enumOrDefault(prefs[Keys.SEASONAL_THEME_MODE], SeasonalThemeMode.AUTO),
            installedM3uSources = m3uSources,
            youtubeSubscriptions = ytSubs,
            dnsMode = prefs[Keys.DNS_MODE] ?: "auto",
            unstableNetworkMode = prefs[Keys.UNSTABLE_NETWORK_MODE] ?: false,
            weatherCoordinates = prefs[Keys.WEATHER_COORDINATES]
                ?.takeIf { it.isNotBlank() }
                ?.let { WeatherRepository.normalizeCoordinates(it) }
                ?: WeatherUiState.DEFAULT_COORDINATES
        )
    }

    suspend fun toggleChannelFavorite(channelId: String) {
        context.appDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_CHANNELS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(channelId)) current.remove(channelId)
            prefs[Keys.FAVORITE_CHANNELS] = current
        }
    }

    suspend fun seedDefaultChannelFavorites(newChannelIds: Set<String>, newlySeededKeys: Set<String>) {
        if (newChannelIds.isEmpty() && newlySeededKeys.isEmpty()) return
        context.appDataStore.edit { prefs ->
            val existingSeeded = prefs[Keys.SEEDED_DEFAULT_FAVORITE_KEYS]?.toMutableSet() ?: mutableSetOf()
            val addedKeys = newlySeededKeys.filterNot { it in existingSeeded }
            if (addedKeys.isEmpty()) return@edit

            val currentFavs = prefs[Keys.FAVORITE_CHANNELS]?.toMutableSet() ?: mutableSetOf()
            currentFavs.addAll(newChannelIds)
            existingSeeded.addAll(addedKeys)
            prefs[Keys.FAVORITE_CHANNELS] = currentFavs
            prefs[Keys.SEEDED_DEFAULT_FAVORITE_KEYS] = existingSeeded
        }
    }

    suspend fun setFavoriteSortOrder(order: FavoriteSortOrder) {
        context.appDataStore.edit { prefs ->
            prefs[Keys.FAVORITE_SORT_ORDER] = order.name
        }
    }

    suspend fun toggleMyList(mediaId: String) {
        context.appDataStore.edit { prefs ->
            val current = prefs[Keys.MY_LIST_IDS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(mediaId)) current.remove(mediaId)
            prefs[Keys.MY_LIST_IDS] = current
        }
    }

    suspend fun saveWatchProgress(entry: WatchHistoryEntry) {
        context.appDataStore.edit { prefs ->
            val map = parseWatchHistory(prefs[Keys.WATCH_HISTORY_JSON]).toMutableMap()
            val prev = map[entry.mediaId]
            val sameEpisode = entry.episodeId != null && entry.episodeId == prev?.episodeId
            val merged = entry.copy(
                title = entry.title.ifBlank { prev?.title.orEmpty() },
                posterUrl = entry.posterUrl.ifBlank { prev?.posterUrl.orEmpty() },
                backdropUrl = entry.backdropUrl.ifBlank { prev?.backdropUrl.orEmpty() },
                streamUrl = entry.streamUrl.ifBlank { prev?.streamUrl.orEmpty() },
                episodeTitle = if (sameEpisode) {
                    entry.episodeTitle.ifBlank { prev.episodeTitle }
                } else {
                    entry.episodeTitle
                },
                episodeSeriesId = if (sameEpisode) {
                    entry.episodeSeriesId.ifBlank { prev.episodeSeriesId }
                } else {
                    entry.episodeSeriesId
                },
                isPortal = entry.isPortal || (prev?.isPortal == true),
                isExternalVod = entry.isExternalVod || (prev?.isExternalVod == true),
                portalType = when {
                    entry.portalType.equals("youtube", ignoreCase = true) ||
                        prev?.portalType.equals("youtube", ignoreCase = true) -> "youtube"
                    entry.episodeId != null -> "teleplay"
                    else -> entry.portalType.ifBlank { prev?.portalType ?: "movie" }
                },
                youtubeChannelId = entry.youtubeChannelId.ifBlank { prev?.youtubeChannelId.orEmpty() },
                youtubeChannelName = entry.youtubeChannelName.ifBlank { prev?.youtubeChannelName.orEmpty() },
                youtubeChannelHandle = entry.youtubeChannelHandle.ifBlank { prev?.youtubeChannelHandle.orEmpty() },
                youtubeChannelAvatarUrl = entry.youtubeChannelAvatarUrl.ifBlank { prev?.youtubeChannelAvatarUrl.orEmpty() },
                isYouTubeLive = entry.isYouTubeLive || (prev?.isYouTubeLive == true)
            )
            if (WatchHistoryHelper.isCompleted(merged)) {
                map.remove(entry.mediaId)
            } else {
                map[entry.mediaId] = merged
            }
            if (map.isEmpty()) {
                prefs.remove(Keys.WATCH_HISTORY_JSON)
            } else {
                prefs[Keys.WATCH_HISTORY_JSON] = serializeWatchHistory(map.values)
            }
        }
    }

    suspend fun recordLiveChannelWatched(channel: LiveChannel) {
        context.appDataStore.edit { prefs ->
            prefs[Keys.LAST_WATCHED_CHANNEL_ID] = channel.id
            val existing = parseRecentLiveChannels(prefs[Keys.RECENT_LIVE_CHANNELS_JSON])
            val updated = (listOf(channel) + existing.filterNot { it.id == channel.id }).take(12)
            val arr = JSONArray()
            updated.forEach { ch ->
                arr.put(
                    JSONObject().apply {
                        put("id", ch.id)
                        put("number", ch.number)
                        put("name", ch.name)
                        put("category", ch.category)
                        put("logoUrl", ch.logoUrl)
                        put("streamUrl", ch.streamUrl)
                        put("is247", ch.is247)
                        put("sourceId", ch.sourceId)
                        put("isAdult", ch.isAdult)
                        put("channelCode", ch.channelCode)
                        put("isPortal", ch.isPortal)
                        put("isSportsBridge", ch.isSportsBridge)
                    }
                )
            }
            prefs[Keys.RECENT_LIVE_CHANNELS_JSON] = arr.toString()
        }
    }

    suspend fun setPerTitleAudioAndSubtitles(
        mediaId: String,
        audioLanguage: String? = null,
        subtitleEnabled: Boolean? = null,
        subtitleLanguage: String? = null,
        subtitleSize: SubtitleSize? = null,
        subtitleColor: SubtitleColor? = null,
        subtitleBackground: SubtitleBackground? = null
    ) {
        if (mediaId.isBlank()) return
        context.appDataStore.edit { prefs ->
            if (audioLanguage != null || subtitleEnabled != null || subtitleLanguage != null) {
                val map = parsePerTitleAudioSubs(prefs[Keys.PER_TITLE_AUDIO_SUB_JSON]).toMutableMap()
                val existing = map.remove(mediaId) ?: VodTitleAudioSubOverride()
                map[mediaId] = VodTitleAudioSubOverride(
                    audioLanguage = audioLanguage ?: existing.audioLanguage,
                    subtitleEnabled = subtitleEnabled ?: existing.subtitleEnabled,
                    subtitleLanguage = subtitleLanguage ?: existing.subtitleLanguage
                )
                val trimmed = if (map.size > 300) {
                    map.entries.toList().takeLast(300).associate { it.key to it.value }
                } else {
                    map
                }
                val obj = JSONObject()
                trimmed.forEach { (k, v) ->
                    val entry = JSONObject()
                    v.audioLanguage?.let { entry.put("audioLanguage", it) }
                    v.subtitleEnabled?.let { entry.put("subtitleEnabled", it) }
                    v.subtitleLanguage?.let { entry.put("subtitleLanguage", it) }
                    obj.put(k, entry)
                }
                prefs[Keys.PER_TITLE_AUDIO_SUB_JSON] = obj.toString()
            }
            // Subtitle visual styling (size/color/bg) applies cleanly without touching global on/off/language or audio defaults
            subtitleSize?.let { prefs[Keys.SUBTITLE_SIZE] = it.name }
            subtitleColor?.let { prefs[Keys.SUBTITLE_COLOR] = it.name }
            subtitleBackground?.let { prefs[Keys.SUBTITLE_BG] = it.name }
        }
    }

    suspend fun setPerChannelSubtitles(
        channelId: String,
        subtitleEnabled: Boolean? = null,
        subtitleTrackId: String? = null,
        subtitleLanguage: String? = null,
        subtitleSize: SubtitleSize? = null,
        subtitleColor: SubtitleColor? = null,
        subtitleBackground: SubtitleBackground? = null
    ) {
        if (channelId.isBlank()) return
        context.appDataStore.edit { prefs ->
            if (subtitleEnabled != null || subtitleTrackId != null || subtitleLanguage != null) {
                val map = parsePerChannelSubtitles(prefs[Keys.PER_CHANNEL_SUBTITLES_JSON]).toMutableMap()
                val existing = map.remove(channelId) ?: LiveChannelSubtitleOverride()
                map[channelId] = LiveChannelSubtitleOverride(
                    subtitleEnabled = subtitleEnabled ?: existing.subtitleEnabled,
                    subtitleTrackId = subtitleTrackId ?: existing.subtitleTrackId,
                    subtitleLanguage = subtitleLanguage ?: existing.subtitleLanguage
                )
                val trimmed = if (map.size > 300) {
                    map.entries.toList().takeLast(300).associate { it.key to it.value }
                } else {
                    map
                }
                val obj = JSONObject()
                trimmed.forEach { (k, v) ->
                    val entry = JSONObject()
                    entry.put("subtitleEnabled", v.subtitleEnabled)
                    v.subtitleTrackId?.let { entry.put("subtitleTrackId", it) }
                    v.subtitleLanguage?.let { entry.put("subtitleLanguage", it) }
                    obj.put(k, entry)
                }
                prefs[Keys.PER_CHANNEL_SUBTITLES_JSON] = obj.toString()
            }
            subtitleSize?.let { prefs[Keys.SUBTITLE_SIZE] = it.name }
            subtitleColor?.let { prefs[Keys.SUBTITLE_COLOR] = it.name }
            subtitleBackground?.let { prefs[Keys.SUBTITLE_BG] = it.name }
        }
    }

    suspend fun setPerChannelResolution(channelId: String, heightPx: Int) {
        if (channelId.isBlank()) return
        context.appDataStore.edit { prefs ->
            val map = parsePerChannelResolutions(prefs[Keys.PER_CHANNEL_RESOLUTION_JSON]).toMutableMap()
            map.remove(channelId)
            map[channelId] = heightPx.coerceAtLeast(0)
            val trimmed = if (map.size > 300) {
                map.entries.toList().takeLast(300).associate { it.key to it.value }
            } else {
                map
            }
            val obj = JSONObject()
            trimmed.forEach { (k, v) -> obj.put(k, v) }
            prefs[Keys.PER_CHANNEL_RESOLUTION_JSON] = obj.toString()
        }
    }

    suspend fun clearPerChannelResolutions() {
        context.appDataStore.edit { prefs ->
            prefs.remove(Keys.PER_CHANNEL_RESOLUTION_JSON)
        }
    }

    suspend fun clearWatchHistory() {
        context.appDataStore.edit { prefs ->
            prefs.remove(Keys.WATCH_HISTORY_JSON)
        }
    }

    suspend fun removeWatchHistoryEntry(mediaId: String) {
        if (mediaId.isBlank()) return
        context.appDataStore.edit { prefs ->
            val historyMap = parseWatchHistory(prefs[Keys.WATCH_HISTORY_JSON]).toMutableMap()
            if (historyMap.remove(mediaId) != null) {
                if (historyMap.isEmpty()) {
                    prefs.remove(Keys.WATCH_HISTORY_JSON)
                } else {
                    prefs[Keys.WATCH_HISTORY_JSON] = serializeWatchHistory(historyMap.values)
                }
            }
        }
    }

    suspend fun removeSavedTitle(mediaId: String) {
        if (mediaId.isBlank()) return
        context.appDataStore.edit { prefs ->
            val myList = prefs[Keys.MY_LIST_IDS]?.toMutableSet()
            if (myList != null && myList.remove(mediaId)) {
                prefs[Keys.MY_LIST_IDS] = myList
            }
            val historyMap = parseWatchHistory(prefs[Keys.WATCH_HISTORY_JSON]).toMutableMap()
            if (historyMap.remove(mediaId) != null) {
                if (historyMap.isEmpty()) {
                    prefs.remove(Keys.WATCH_HISTORY_JSON)
                } else {
                    prefs[Keys.WATCH_HISTORY_JSON] = serializeWatchHistory(historyMap.values)
                }
            }
        }
    }

    private fun serializeWatchHistory(entries: Iterable<WatchHistoryEntry>): String {
        val arr = JSONArray()
        entries.sortedByDescending { it.updatedAtMs }.take(40).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("mediaId", item.mediaId)
                    put("episodeId", item.episodeId ?: "")
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("updatedAtMs", item.updatedAtMs)
                    put("title", item.title)
                    put("posterUrl", item.posterUrl)
                    put("backdropUrl", item.backdropUrl)
                    put("year", item.year)
                    put("rating", item.rating)
                    put("durationMinutes", item.durationMinutes)
                    put("portalType", item.portalType)
                    put("isPortal", item.isPortal)
                    put("isExternalVod", item.isExternalVod)
                    put("streamUrl", item.streamUrl)
                    put("episodeTitle", item.episodeTitle)
                    put("seasonNumber", item.seasonNumber)
                    put("episodeNumber", item.episodeNumber)
                    put("episodeSeriesId", item.episodeSeriesId)
                    if (item.youtubeChannelId.isNotBlank()) put("youtubeChannelId", item.youtubeChannelId)
                    if (item.youtubeChannelName.isNotBlank()) put("youtubeChannelName", item.youtubeChannelName)
                    if (item.youtubeChannelHandle.isNotBlank()) put("youtubeChannelHandle", item.youtubeChannelHandle)
                    if (item.youtubeChannelAvatarUrl.isNotBlank()) put("youtubeChannelAvatarUrl", item.youtubeChannelAvatarUrl)
                    if (item.isYouTubeLive) put("isYouTubeLive", true)
                }
            )
        }
        return arr.toString()
    }

    suspend fun updatePlaybackSettings(
        preferredResolutionHeight: Int? = null,
        aspectRatio: AspectRatioMode? = null,
        subtitleEnabled: Boolean? = null,
        subtitleLanguage: String? = null,
        audioLanguage: String? = null,
        subtitleSize: SubtitleSize? = null,
        subtitleColor: SubtitleColor? = null,
        subtitleBackground: SubtitleBackground? = null,
        seasonalThemeMode: SeasonalThemeMode? = null
    ) {
        context.appDataStore.edit { prefs ->
            preferredResolutionHeight?.let { prefs[Keys.PREFERRED_RESOLUTION_HEIGHT] = it }
            aspectRatio?.let { prefs[Keys.ASPECT_RATIO] = it.name }
            subtitleEnabled?.let { prefs[Keys.SUBTITLE_ENABLED] = it }
            subtitleLanguage?.let { prefs[Keys.SUBTITLE_LANG] = it }
            audioLanguage?.let { prefs[Keys.AUDIO_LANG] = it }
            subtitleSize?.let { prefs[Keys.SUBTITLE_SIZE] = it.name }
            subtitleColor?.let { prefs[Keys.SUBTITLE_COLOR] = it.name }
            subtitleBackground?.let { prefs[Keys.SUBTITLE_BG] = it.name }
            seasonalThemeMode?.let { prefs[Keys.SEASONAL_THEME_MODE] = it.name }
        }
    }

    suspend fun setDnsMode(mode: String) {
        val normalized = when (mode.trim().lowercase()) {
            "system", "direct", "directo" -> "system"
            "doh", "secure", "seguro" -> "doh"
            else -> "auto"
        }
        context.appDataStore.edit { prefs ->
            prefs[Keys.DNS_MODE] = normalized
        }
    }

    suspend fun setUnstableNetworkMode(enabled: Boolean) {
        context.appDataStore.edit { prefs ->
            prefs[Keys.UNSTABLE_NETWORK_MODE] = enabled
        }
    }

    suspend fun setWeatherCoordinates(rawCoordinates: String) {
        val clean = WeatherRepository.normalizeCoordinates(rawCoordinates)
        context.appDataStore.edit { prefs ->
            prefs[Keys.WEATHER_COORDINATES] = clean
        }
    }

    suspend fun saveM3uSources(sources: List<M3uAddonSource>) {
        context.appDataStore.edit { prefs ->
            val arr = JSONArray()
            sources.forEach { s ->
                arr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("name", s.name)
                        put("description", s.description)
                        put("url", s.url)
                        put("channelCount", s.channelCount)
                        put("isEnabled", s.isEnabled)
                        put("isPreset", s.isPreset)
                    }
                )
            }
            prefs[Keys.M3U_SOURCES_JSON] = arr.toString()
        }
    }

    suspend fun getUpdateTrackingState(): Triple<String, String, String> {
        var sig = ""
        var ackFp = ""
        var pendingFp = ""
        context.appDataStore.edit { prefs ->
            sig = prefs[Keys.INSTALLED_APK_SIGNATURE].orEmpty()
            ackFp = prefs[Keys.ACKNOWLEDGED_RELEASE_FINGERPRINT].orEmpty()
            pendingFp = prefs[Keys.PENDING_INSTALLED_RELEASE_FINGERPRINT].orEmpty()
        }
        return Triple(sig, ackFp, pendingFp)
    }

    suspend fun saveUpdateTrackingState(
        installedSignature: String? = null,
        acknowledgedFingerprint: String? = null,
        pendingInstalledFingerprint: String? = null
    ) {
        context.appDataStore.edit { prefs ->
            installedSignature?.let { prefs[Keys.INSTALLED_APK_SIGNATURE] = it }
            acknowledgedFingerprint?.let { prefs[Keys.ACKNOWLEDGED_RELEASE_FINGERPRINT] = it }
            pendingInstalledFingerprint?.let { prefs[Keys.PENDING_INSTALLED_RELEASE_FINGERPRINT] = it }
        }
    }

    private fun parseWatchHistory(raw: String?): Map<String, WatchHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            val result = linkedMapOf<String, WatchHistoryEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val mediaId = obj.optString("mediaId").takeIf { it.isNotEmpty() } ?: continue
                if (mediaId in REMOVED_DEMO_VOD_IDS) continue
                val title = obj.optString("title", "")
                val episodeTitle = obj.optString("episodeTitle", "")
                val streamUrl = obj.optString("streamUrl", "")
                if (streamUrl.contains("commondatastorage.googleapis.com", ignoreCase = true) ||
                    streamUrl.contains("test-streams.mux.dev", ignoreCase = true)
                ) continue
                if (M3uAndCatalogParser.isProhibitedAdultEntry(title, episodeTitle)) continue
                val cleanStreamUrl = streamUrl.trim()
                    .takeUnless { it.contains("placeholder.internal", ignoreCase = true) }
                    .orEmpty()
                result[mediaId] = WatchHistoryEntry(
                    mediaId = mediaId,
                    episodeId = obj.optString("episodeId").takeIf { it.isNotEmpty() },
                    positionMs = obj.optLong("positionMs", 0L),
                    durationMs = obj.optLong("durationMs", 0L),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    title = title,
                    posterUrl = obj.optString("posterUrl", ""),
                    backdropUrl = obj.optString("backdropUrl", ""),
                    year = obj.optInt("year", 2026),
                    rating = obj.optDouble("rating", 7.8),
                    durationMinutes = obj.optInt("durationMinutes", 95),
                    portalType = obj.optString("portalType", "movie"),
                    isPortal = obj.optBoolean("isPortal", false),
                    isExternalVod = obj.optBoolean("isExternalVod", false),
                    streamUrl = cleanStreamUrl,
                    episodeTitle = episodeTitle,
                    seasonNumber = obj.optInt("seasonNumber", 1),
                    episodeNumber = obj.optInt("episodeNumber", 1),
                    episodeSeriesId = obj.optString("episodeSeriesId", ""),
                    youtubeChannelId = obj.optString("youtubeChannelId", ""),
                    youtubeChannelName = obj.optString("youtubeChannelName", ""),
                    youtubeChannelHandle = obj.optString("youtubeChannelHandle", ""),
                    youtubeChannelAvatarUrl = obj.optString("youtubeChannelAvatarUrl", ""),
                    isYouTubeLive = obj.optBoolean("isYouTubeLive", false)
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun parseRecentLiveChannels(raw: String?): List<LiveChannel> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<LiveChannel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                val category = obj.optString("category", "TV")
                val streamUrl = obj.optString("streamUrl", "").trim()
                val isAdult = obj.optBoolean("isAdult", false)
                if (id.isEmpty() || name.isEmpty() || streamUrl.isEmpty() ||
                    isAdult || M3uAndCatalogParser.isProhibitedAdultEntry(name, category)
                ) continue
                list += LiveChannel(
                    id = id,
                    number = obj.optInt("number", i + 1),
                    name = name,
                    category = category,
                    logoUrl = obj.optString("logoUrl", ""),
                    streamUrl = streamUrl,
                    is247 = obj.optBoolean("is247", false),
                    sourceId = obj.optString("sourceId", "recent"),
                    isAdult = false,
                    channelCode = obj.optString("channelCode", ""),
                    isPortal = obj.optBoolean("isPortal", false),
                    isSportsBridge = obj.optBoolean("isSportsBridge", false)
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun parsePerChannelSubtitles(raw: String?): Map<String, LiveChannelSubtitleOverride> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, LiveChannelSubtitleOverride>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val entry = obj.optJSONObject(key) ?: continue
                val subEnabled = entry.optBoolean("subtitleEnabled", false)
                val trackId = if (entry.has("subtitleTrackId")) entry.optString("subtitleTrackId").takeIf { it.isNotBlank() } else null
                val subLang = if (entry.has("subtitleLanguage")) entry.optString("subtitleLanguage").takeIf { it.isNotBlank() } else null
                if (subEnabled || trackId != null || subLang != null) {
                    map[key] = LiveChannelSubtitleOverride(
                        subtitleEnabled = subEnabled,
                        subtitleTrackId = trackId,
                        subtitleLanguage = subLang
                    )
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun parsePerTitleAudioSubs(raw: String?): Map<String, VodTitleAudioSubOverride> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, VodTitleAudioSubOverride>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val entry = obj.optJSONObject(key) ?: continue
                val audio = if (entry.has("audioLanguage")) entry.optString("audioLanguage").takeIf { it.isNotBlank() } else null
                val subEnabled = if (entry.has("subtitleEnabled")) entry.optBoolean("subtitleEnabled") else null
                val subLang = if (entry.has("subtitleLanguage")) entry.optString("subtitleLanguage").takeIf { it.isNotBlank() } else null
                if (audio != null || subEnabled != null || subLang != null) {
                    map[key] = VodTitleAudioSubOverride(
                        audioLanguage = audio,
                        subtitleEnabled = subEnabled,
                        subtitleLanguage = subLang
                    )
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun parsePerChannelResolutions(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val valHeight = obj.optInt(key, -1)
                if (valHeight >= 0) {
                    map[key] = valHeight
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun parseM3uSources(raw: String?): List<M3uAddonSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<M3uAddonSource>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list += M3uAddonSource(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    description = obj.optString("description"),
                    url = obj.optString("url"),
                    channelCount = obj.optInt("channelCount", 0),
                    isEnabled = obj.optBoolean("isEnabled", false),
                    isPreset = obj.optBoolean("isPreset", false)
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun mergePresetM3uSources(stored: List<M3uAddonSource>): List<M3uAddonSource> {
        if (stored.isEmpty()) return SampleCatalogProvider.presetM3uSources
        val byId = stored.associateBy { it.id }
        val presets = SampleCatalogProvider.presetM3uSources.map { preset ->
            val saved = byId[preset.id]
            if (saved != null) {
                preset.copy(
                    isEnabled = saved.isEnabled,
                    channelCount = if (saved.channelCount > 0) saved.channelCount else preset.channelCount
                )
            } else {
                preset
            }
        }
        val presetIds = SampleCatalogProvider.presetM3uSources.map { it.id }.toSet()
        val customs = stored.filterNot { it.id in presetIds }
        return presets + customs
    }

    suspend fun ensureDefaultYouTubeSubscriptionsSeeded() {
        context.appDataStore.edit { prefs ->
            if (prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] == true) return@edit
            val current = parseYouTubeSubscriptions(prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON])
            if (current.isEmpty()) {
                prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON] = serializeYouTubeSubscriptions(YouTubeDefaultChannels.defaults)
            }
            prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] = true
        }
    }

    suspend fun subscribeYouTubeChannel(subscription: YouTubeChannelSubscription) {
        val cleanName = subscription.name.trim()
        val cleanId = subscription.channelId.trim()
        val cleanHandle = subscription.normalizedHandle
        if (cleanName.isBlank() && cleanId.isBlank() && cleanHandle.isBlank()) return
        context.appDataStore.edit { prefs ->
            val current = if (prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] != true &&
                prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON].isNullOrBlank()
            ) {
                YouTubeDefaultChannels.defaults.toMutableList()
            } else {
                parseYouTubeSubscriptions(prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON]).toMutableList()
            }
            val existingIdx = current.indexOfFirst {
                it.matches(cleanId, cleanHandle, cleanName)
            }
            val entry = subscription.copy(
                channelId = cleanId.ifBlank { current.getOrNull(existingIdx)?.channelId.orEmpty() },
                handle = cleanHandle.ifBlank { current.getOrNull(existingIdx)?.normalizedHandle.orEmpty() },
                name = cleanName.ifBlank { current.getOrNull(existingIdx)?.name ?: cleanHandle.ifBlank { cleanId } },
                avatarUrl = subscription.avatarUrl.ifBlank { current.getOrNull(existingIdx)?.avatarUrl.orEmpty() },
                addedAtMs = if (existingIdx >= 0) current[existingIdx].addedAtMs else System.currentTimeMillis()
            )
            if (existingIdx >= 0) {
                current[existingIdx] = entry
            } else {
                current.add(entry)
            }
            prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] = true
            prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON] = serializeYouTubeSubscriptions(current)
        }
    }

    suspend fun unsubscribeYouTubeChannel(channelId: String, handle: String = "", name: String = "") {
        context.appDataStore.edit { prefs ->
            val current = if (prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] != true &&
                prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON].isNullOrBlank()
            ) {
                YouTubeDefaultChannels.defaults.toMutableList()
            } else {
                parseYouTubeSubscriptions(prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON]).toMutableList()
            }
            val updated = current.filterNot { it.matches(channelId, handle, name) }
            prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] = true
            prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON] = serializeYouTubeSubscriptions(updated)
        }
    }

    suspend fun updateYouTubeChannelMetadata(
        handleOrKey: String,
        resolvedChannelId: String,
        resolvedName: String,
        resolvedAvatarUrl: String
    ) {
        if (resolvedChannelId.isBlank() && resolvedAvatarUrl.isBlank()) return
        context.appDataStore.edit { prefs ->
            val current = if (prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] != true &&
                prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON].isNullOrBlank()
            ) {
                YouTubeDefaultChannels.defaults.toMutableList()
            } else {
                parseYouTubeSubscriptions(prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON]).toMutableList()
            }
            var changed = false
            val updated = current.map { sub ->
                val matches = sub.stableKey.equals(handleOrKey, ignoreCase = true) ||
                    sub.matches(resolvedChannelId, handleOrKey, resolvedName)
                if (!matches) {
                    sub
                } else {
                    val newId = resolvedChannelId.ifBlank { sub.channelId }
                    val newName = resolvedName.ifBlank { sub.name }
                    val newAvatar = resolvedAvatarUrl.ifBlank { sub.avatarUrl }
                    if (newId != sub.channelId || newName != sub.name || newAvatar != sub.avatarUrl) {
                        changed = true
                        sub.copy(channelId = newId, name = newName, avatarUrl = newAvatar)
                    } else {
                        sub
                    }
                }
            }
            if (changed) {
                prefs[Keys.YOUTUBE_DEFAULT_SUBS_SEEDED] = true
                prefs[Keys.YOUTUBE_SUBSCRIPTIONS_JSON] = serializeYouTubeSubscriptions(updated)
            }
        }
    }

    private fun serializeYouTubeSubscriptions(items: List<YouTubeChannelSubscription>): String {
        val arr = JSONArray()
        items.forEach { sub ->
            arr.put(
                JSONObject().apply {
                    put("channelId", sub.channelId)
                    put("handle", sub.handle)
                    put("name", sub.name)
                    put("avatarUrl", sub.avatarUrl)
                    put("subscriberCountText", sub.subscriberCountText)
                    put("addedAtMs", sub.addedAtMs)
                }
            )
        }
        return arr.toString()
    }

    private fun parseYouTubeSubscriptions(raw: String?): List<YouTubeChannelSubscription> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<YouTubeChannelSubscription>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                val channelId = obj.optString("channelId", "").trim()
                val handle = obj.optString("handle", "").trim()
                if (name.isBlank() && channelId.isBlank() && handle.isBlank()) continue
                list += YouTubeChannelSubscription(
                    channelId = channelId,
                    handle = handle,
                    name = name.ifBlank { handle.ifBlank { channelId } },
                    avatarUrl = obj.optString("avatarUrl", "").trim(),
                    subscriberCountText = obj.optString("subscriberCountText", "").trim(),
                    addedAtMs = obj.optLong("addedAtMs", 0L)
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
