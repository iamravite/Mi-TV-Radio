package cu.mitvplus.raat.data.model

enum class HomeTab(val label: String) {
    LIVE("TV"),
    FEATURED("INICIO"),
    MOVIES("PELÍCULA"),
    SERIES("SERIES"),
    KIDS("KIDS"),
    ANIME("ANIME"),
    NOVELAS("NOVELAS"),
    YOUTUBE("YOUTUBE")
}

enum class MediaKind {
    MOVIE,
    SERIES,
    KIDS,
    ANIME,
    NOVELA
}

enum class AspectRatioMode(val label: String) {
    FULLSCREEN("Pantalla extendida"),
    CONTAIN("Normal"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3")
}

enum class SubtitleSize(val label: String, val fontSizeSp: Float) {
    SMALL("Pequeño", 16f),
    NORMAL("Normal", 20f),
    BIG("Grande", 24f),
    HUGE("Muy grande", 28f)
}

enum class SubtitleColor(val label: String) {
    WHITE("Blanco"),
    YELLOW("Amarillo"),
    CYAN("Cian"),
    LIME("Lima")
}

enum class SubtitleBackground(val label: String) {
    OUTLINE("Contorno"),
    NONE("Sin fondo"),
    BOX("Caja negra")
}


enum class FavoriteSortOrder(val label: String) {
    BY_NAME_ASC("Nombre A-Z"),
    BY_NAME_DESC("Nombre Z-A"),
    BY_NUMBER("Orden original")
}

enum class SeasonalThemeMode(val label: String) {
    AUTO("Automático (según fecha)"),
    CHRISTMAS("Navidad"),
    NEW_YEAR("Fin de Año"),
    PRIDE("Pride"),
    HALLOWEEN("Halloween"),
    THANKSGIVING("Acción de Gracias"),
    OFF("Clásico (desactivado)")
}

data class StreamQualityVariant(
    val label: String,
    val heightPx: Int,
    val streamUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val trackIndex: Int = -1,
    val audioInfo: String = "",
    val codec: String = "",
    val audioStreamUrl: String = "",
    val audioHeaders: Map<String, String> = emptyMap(),
    val isHls: Boolean = false
)

data class SubtitleTrackInfo(
    val language: String,
    val url: String,
    val format: String = "srt"
)

data class BackupStreamUrl(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val cdnType: String = ""
)

data class ResolvedStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    val qualityVariants: List<StreamQualityVariant> = emptyList(),
    val selectedTrackIndex: Int = 0,
    val subtitles: List<SubtitleTrackInfo> = emptyList(),
    val backupUrls: List<BackupStreamUrl> = emptyList(),
    val sourceLabel: String = "HD",
    val cdnType: String = "",
    val sponsorSegments: List<cu.mitvplus.raat.data.youtube.SponsorSegment> = emptyList(),
    val isYouTube: Boolean = false,
    val youtubeVideoId: String = "",
    val youtubeChannelId: String = "",
    val youtubeChannelName: String = "",
    val youtubeChannelHandle: String = "",
    val youtubeChannelAvatarUrl: String = "",
    val isYouTubeLive: Boolean = false
)

data class LiveCategoryInfo(
    val id: String,
    val name: String,
    val code: String = "",
    val isDirectvEspn: Boolean = false,
    val isAddon: Boolean = false
)

data class DetectedVideoTrack(
    val id: String,
    val label: String,
    val heightPx: Int,
    val widthPx: Int,
    val bitrateBps: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

data class DetectedAudioTrack(
    val id: String,
    val label: String,
    val codecLabel: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

data class EpisodeItem(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val durationMinutes: Int,
    val streamUrl: String,
    val synopsis: String,
    val thumbnailUrl: String = "",
    val qualityVariants: List<StreamQualityVariant> = emptyList(),
    val seriesId: String = ""
)

data class SeasonInfo(
    val seasonNumber: Int,
    val title: String,
    val episodes: List<EpisodeItem>,
    val synopsis: String = "",
    val year: Int = 0,
    val rating: Double = 0.0,
    val durationMinutes: Int = 0,
    val genres: List<String> = emptyList(),
    val director: String = "",
    val cast: List<String> = emptyList(),
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val landscapeUrl: String = "",
    val displayTitle: String = "",
    val country: String = ""
)

data class MediaItem(
    val id: String,
    val title: String,
    val year: Int,
    val rating: Double,
    val durationMinutes: Int,
    val kind: MediaKind,
    val sections: Set<HomeTab>,
    val railName: String,
    val genres: List<String>,
    val director: String,
    val cast: List<String>,
    val synopsis: String,
    val posterUrl: String,
    val backdropUrl: String,
    val streamUrl: String,
    val qualityVariants: List<StreamQualityVariant> = emptyList(),
    val audioTracks: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
    val seasons: List<SeasonInfo> = emptyList(),
    val is2026Release: Boolean = false,
    val isAdultContent: Boolean = false,
    val portalType: String = "movie",
    val isPortal: Boolean = false,
    val isExternalVod: Boolean = false,
    val alias: String = "",
    val country: String = "",
    val railNames: List<String> = emptyList(),
    val landscapeUrl: String = "",
    val youtubeChannelId: String = "",
    val youtubeChannelName: String = "",
    val youtubeChannelHandle: String = "",
    val youtubeChannelAvatarUrl: String = "",
    val isYouTubeLive: Boolean = false,
    val publishedText: String = "",
    val viewCountText: String = "",
    val youtubeDurationSeconds: Int = 0,
    val releaseDateMs: Long = 0L,
    val catalogPublishedAtMs: Long = 0L
) {
    val effectiveRailNames: List<String>
        get() = railNames.ifEmpty { listOfNotNull(railName.takeIf { it.isNotBlank() }) }

    val isYouTube: Boolean
        get() = portalType.equals("youtube", ignoreCase = true) || id.startsWith("yt_", ignoreCase = true)

    val youtubeVideoId: String
        get() = if (id.startsWith("yt_", ignoreCase = true)) id.removePrefix("yt_") else ""

    val isSeriesLike: Boolean
        get() = !isYouTube && (
            seasons.isNotEmpty() ||
                portalType.trim().lowercase() in SERIES_PORTAL_TYPES ||
                kind == MediaKind.SERIES ||
                kind == MediaKind.NOVELA ||
                HomeTab.SERIES in sections ||
                HomeTab.NOVELAS in sections
            )

    companion object {
        private val SERIES_PORTAL_TYPES = setOf(
            "teleplay", "series", "serie", "tvshows", "tvshow", "tv",
            "serial", "novels", "novela", "collections", "miniseries", "mini-series",
            "animes", "ep", "episode"
        )
    }
}

data class CatalogRail(
    val title: String,
    val items: List<MediaItem>
)

data class LiveChannel(
    val id: String,
    val number: Int,
    val name: String,
    val category: String,
    val logoUrl: String,
    val streamUrl: String,
    val is247: Boolean = false,
    val sourceId: String = "builtin",
    val isAdult: Boolean = false,
    val qualityVariants: List<StreamQualityVariant> = emptyList(),
    val channelCode: String = "",
    val isPortal: Boolean = false,
    val isSportsBridge: Boolean = false,
    val httpHeaders: Map<String, String> = emptyMap()
)

data class M3uAddonSource(
    val id: String,
    val name: String,
    val description: String,
    val url: String,
    val channelCount: Int = 0,
    val isEnabled: Boolean = false,
    val isPreset: Boolean = false
)

data class WatchHistoryEntry(
    val mediaId: String,
    val episodeId: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
    val title: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: Int = 2026,
    val rating: Double = 7.8,
    val durationMinutes: Int = 95,
    val portalType: String = "movie",
    val isPortal: Boolean = false,
    val isExternalVod: Boolean = false,
    val streamUrl: String = "",
    val episodeTitle: String = "",
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val episodeSeriesId: String = "",
    val youtubeChannelId: String = "",
    val youtubeChannelName: String = "",
    val youtubeChannelHandle: String = "",
    val youtubeChannelAvatarUrl: String = "",
    val isYouTubeLive: Boolean = false
)

data class NetworkCheckResult(
    val label: String,
    val endpoint: String,
    val status: String,
    val latencyMs: Long,
    val isHealthy: Boolean
)

data class VodTitleAudioSubOverride(
    val audioLanguage: String? = null,
    val subtitleEnabled: Boolean? = null,
    val subtitleLanguage: String? = null
)

data class LiveChannelSubtitleOverride(
    val subtitleEnabled: Boolean = false,
    val subtitleTrackId: String? = null,
    val subtitleLanguage: String? = null
)

data class UserPreferencesState(
    val favoriteChannelIds: Set<String> = emptySet(),
    val seededDefaultFavoriteKeys: Set<String> = emptySet(),
    val favoriteSortOrder: FavoriteSortOrder = FavoriteSortOrder.BY_NAME_ASC,
    val myListIds: Set<String> = emptySet(),
    val watchHistory: Map<String, WatchHistoryEntry> = emptyMap(),
    val lastWatchedChannelId: String = "",
    val recentLiveChannels: List<LiveChannel> = emptyList(),
    val perTitleAudioSubOverrides: Map<String, VodTitleAudioSubOverride> = emptyMap(),
    val perChannelSubtitleOverrides: Map<String, LiveChannelSubtitleOverride> = emptyMap(),
    val perChannelResolutionHeight: Map<String, Int> = emptyMap(),
    val preferredResolutionHeight: Int = 720, // Default 720p HD (avoids 1080p Full HD by default)
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.CONTAIN,
    val subtitleEnabled: Boolean = false,
    val subtitleLanguage: String = "Español",
    val audioLanguage: String = "Español Latino",
    val subtitleSize: SubtitleSize = SubtitleSize.NORMAL,
    val subtitleColor: SubtitleColor = SubtitleColor.WHITE,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.OUTLINE,
    val seasonalThemeMode: SeasonalThemeMode = SeasonalThemeMode.AUTO,
    val installedM3uSources: List<M3uAddonSource> = emptyList(),
    val youtubeSubscriptions: List<cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription> = emptyList(),
    val dnsMode: String = "auto",
    val unstableNetworkMode: Boolean = false,
    val weatherCoordinates: String = "20.86123, -76.64218"
) {
    fun effectivePreferencesForVod(mediaId: String): UserPreferencesState {
        val ov = perTitleAudioSubOverrides[mediaId] ?: return this
        return copy(
            audioLanguage = ov.audioLanguage ?: audioLanguage,
            subtitleEnabled = ov.subtitleEnabled ?: subtitleEnabled,
            subtitleLanguage = ov.subtitleLanguage ?: subtitleLanguage
        )
    }

    fun effectiveSubtitlesForChannel(channelId: String): LiveChannelSubtitleOverride {
        return perChannelSubtitleOverrides[channelId] ?: LiveChannelSubtitleOverride()
    }
}

sealed interface CatalogLoadState {
    data object Loading : CatalogLoadState
    data class Ready(val sourceLabel: String) : CatalogLoadState
    data class Error(val message: String, val hasFallbackData: Boolean) : CatalogLoadState
}
