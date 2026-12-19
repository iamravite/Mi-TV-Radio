package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.WatchHistoryEntry

object WatchHistoryHelper {

    fun toWatchHistoryEntry(
        item: MediaItem,
        episode: EpisodeItem?,
        positionMs: Long,
        durationMs: Long,
        updatedAtMs: Long = System.currentTimeMillis()
    ): WatchHistoryEntry {
        val isYouTube = item.isYouTube
        val isSeries = !isYouTube && (episode != null || item.isSeriesLike)
        val portalType = when {
            isYouTube -> "youtube"
            isSeries -> "teleplay"
            else -> item.portalType.ifBlank { "movie" }
        }
        val cleanTitle = if (isYouTube) item.title.trim() else M3uAndCatalogParser.cleanVodProgramTitle(item.title)
        val cleanEpTitle = episode?.let {
            M3uAndCatalogParser.cleanEpisodeTitle(it.title, cleanTitle, it.episodeNumber)
        }.orEmpty()
        return WatchHistoryEntry(
            mediaId = item.id,
            episodeId = if (isYouTube) null else episode?.id,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAtMs = updatedAtMs,
            title = cleanTitle,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            year = item.year,
            rating = item.rating,
            durationMinutes = episode?.durationMinutes?.takeIf { it > 0 } ?: item.durationMinutes,
            portalType = portalType,
            isPortal = if (isYouTube) false else item.isPortal,
            isExternalVod = if (isYouTube) false else item.isExternalVod,
            streamUrl = item.streamUrl,
            episodeTitle = cleanEpTitle,
            seasonNumber = episode?.seasonNumber ?: 1,
            episodeNumber = episode?.episodeNumber ?: 1,
            episodeSeriesId = episode?.seriesId.orEmpty(),
            youtubeChannelId = item.youtubeChannelId,
            youtubeChannelName = item.youtubeChannelName,
            youtubeChannelHandle = item.youtubeChannelHandle,
            youtubeChannelAvatarUrl = item.youtubeChannelAvatarUrl,
            isYouTubeLive = item.isYouTubeLive
        )
    }

    fun toMediaItem(entry: WatchHistoryEntry): MediaItem? {
        val isYouTube = entry.portalType.equals("youtube", ignoreCase = true) ||
            entry.mediaId.startsWith("yt_", ignoreCase = true)
        val cleanTitle = if (isYouTube) entry.title.trim() else M3uAndCatalogParser.cleanVodProgramTitle(entry.title)
        if (cleanTitle.isEmpty()) return null
        if (isYouTube) {
            val videoId = entry.mediaId.removePrefix("yt_")
            val thumb = entry.backdropUrl.ifBlank { entry.posterUrl }
                .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
            val ytStreamUrl = entry.streamUrl.trim()
                .ifBlank { "https://www.youtube.com/watch?v=$videoId" }
            val channelLabel = entry.youtubeChannelName.ifBlank { "YouTube" }
            return MediaItem(
                id = entry.mediaId,
                title = cleanTitle,
                year = entry.year,
                rating = entry.rating,
                durationMinutes = entry.durationMinutes,
                kind = MediaKind.MOVIE,
                sections = setOf(HomeTab.FEATURED, HomeTab.YOUTUBE),
                railName = "Continuar viendo",
                genres = listOf("YouTube"),
                director = channelLabel,
                cast = emptyList(),
                synopsis = "$channelLabel · Continuar reproducción",
                posterUrl = thumb,
                backdropUrl = thumb,
                streamUrl = ytStreamUrl,
                portalType = "youtube",
                isPortal = false,
                isExternalVod = false,
                landscapeUrl = thumb,
                youtubeChannelId = entry.youtubeChannelId,
                youtubeChannelName = entry.youtubeChannelName,
                youtubeChannelHandle = entry.youtubeChannelHandle,
                youtubeChannelAvatarUrl = entry.youtubeChannelAvatarUrl,
                isYouTubeLive = entry.isYouTubeLive
            )
        }
        val isSeries = entry.portalType.equals("teleplay", ignoreCase = true) || entry.episodeId != null
        val epLabel = if (entry.episodeId != null) {
            val baseEp = M3uAndCatalogParser.cleanEpisodeTitle(entry.episodeTitle, cleanTitle, entry.episodeNumber)
            if (baseEp.isNotEmpty() && !baseEp.equals("Episodio ${entry.episodeNumber}", ignoreCase = true)) {
                "T${entry.seasonNumber} · E${entry.episodeNumber} · $baseEp"
            } else {
                "T${entry.seasonNumber} · E${entry.episodeNumber}"
            }
        } else {
            "Continuar reproducción"
        }
        val cleanStreamUrl = entry.streamUrl.trim()
            .takeUnless { it.contains("placeholder.internal", ignoreCase = true) }
            .orEmpty()
        val isMz = entry.isExternalVod || cu.mitvplus.raat.data.portal.VodMirrorClient.isVodMirrorId(entry.mediaId)
        val isPortalEntry = (entry.isPortal || cleanStreamUrl.isBlank()) && !isMz
        return MediaItem(
            id = entry.mediaId,
            title = cleanTitle,
            year = entry.year,
            rating = entry.rating,
            durationMinutes = entry.durationMinutes,
            kind = if (isSeries) MediaKind.SERIES else MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED, if (isSeries) HomeTab.SERIES else HomeTab.MOVIES),
            railName = "Continuar viendo",
            genres = emptyList(),
            director = "Mi TV +",
            cast = emptyList(),
            synopsis = epLabel,
            posterUrl = entry.posterUrl,
            backdropUrl = entry.backdropUrl,
            streamUrl = cleanStreamUrl,
            portalType = if (isSeries) "teleplay" else entry.portalType.ifBlank { "movie" },
            isPortal = isPortalEntry,
            isExternalVod = isMz
        )
    }

    fun resolveResumeEpisode(item: MediaItem, history: WatchHistoryEntry?): EpisodeItem? {
        val allEpisodes = item.seasons.flatMap { it.episodes }
        val savedEpId = history?.episodeId?.takeIf { it.isNotBlank() }
        if (savedEpId != null) {
            allEpisodes.find { it.id == savedEpId }?.let { return it }
            allEpisodes.find {
                it.seasonNumber == history.seasonNumber && it.episodeNumber == history.episodeNumber
            }?.let { return it }
            return EpisodeItem(
                id = savedEpId,
                seasonNumber = history.seasonNumber.coerceAtLeast(1),
                episodeNumber = history.episodeNumber.coerceAtLeast(1),
                title = M3uAndCatalogParser.cleanEpisodeTitle(
                    rawEpisodeTitle = history.episodeTitle,
                    seriesTitle = item.title,
                    episodeNumber = history.episodeNumber
                ).ifBlank {
                    "Episodio ${history.episodeNumber}"
                },
                durationMinutes = history.durationMinutes.coerceAtLeast(1),
                streamUrl = "",
                synopsis = "",
                seriesId = history.episodeSeriesId.ifBlank { item.id }
            )
        }
        return allEpisodes.firstOrNull()
    }

    fun resolveResumePositionMs(history: WatchHistoryEntry?, episode: EpisodeItem?): Long {
        if (history == null || history.positionMs <= 0L) return 0L
        val metaDurationMs = history.durationMinutes.takeIf { it > 0 }?.let { it.toLong() * 60_000L } ?: 0L
        val effectiveDurationMs = if (history.durationMs > 30_000L) history.durationMs else metaDurationMs
        if (effectiveDurationMs > 120_000L &&
            history.positionMs >= effectiveDurationMs - 20_000L &&
            history.positionMs <= effectiveDurationMs + 30_000L
        ) {
            return 0L
        }
        val savedEpId = history.episodeId?.trim().orEmpty()
        if (episode == null) {
            return if (savedEpId.isNotEmpty()) 0L else history.positionMs
        }
        val currentEpId = episode.id.trim()
        if (savedEpId.isNotEmpty() && currentEpId.isNotEmpty()) {
            return if (savedEpId == currentEpId) history.positionMs else 0L
        }
        if (savedEpId.isEmpty() && history.episodeId == null) {
            return history.positionMs
        }
        val matchesByNumber = history.seasonNumber > 0 &&
            history.episodeNumber > 0 &&
            history.seasonNumber == episode.seasonNumber &&
            history.episodeNumber == episode.episodeNumber
        return if (matchesByNumber) history.positionMs else 0L
    }

    fun isCompletedPosition(
        positionMs: Long,
        durationMs: Long,
        durationMinutes: Int = 0
    ): Boolean {
        if (positionMs <= 0L) return false
        val metaDurationMs = durationMinutes.takeIf { it > 0 }?.let { it.toLong() * 60_000L } ?: 0L
        val effectiveDurationMs = if (durationMs > 30_000L) durationMs else metaDurationMs
        if (effectiveDurationMs <= 30_000L) return false
        val completionMarginMs = (effectiveDurationMs * 0.05).toLong().coerceIn(5_000L, 20_000L)
        return positionMs >= effectiveDurationMs - completionMarginMs
    }

    fun isCompleted(entry: WatchHistoryEntry): Boolean =
        isCompletedPosition(
            positionMs = entry.positionMs,
            durationMs = entry.durationMs,
            durationMinutes = entry.durationMinutes
        )

    fun youtubeChannelDedupKey(entry: WatchHistoryEntry): String? {
        val isYouTube = entry.portalType.equals("youtube", ignoreCase = true) ||
            entry.mediaId.startsWith("yt_", ignoreCase = true)
        if (!isYouTube) return null
        val idPart = entry.youtubeChannelId.trim().lowercase()
        if (idPart.isNotEmpty()) return "id:$idPart"
        val handlePart = entry.youtubeChannelHandle.trim().lowercase().removePrefix("@")
        if (handlePart.isNotEmpty()) return "handle:$handlePart"
        val namePart = entry.youtubeChannelName.trim().lowercase()
        if (namePart.isNotEmpty()) return "name:$namePart"
        return "video:${entry.mediaId}"
    }

    fun continueWatchingEntries(watchHistory: Map<String, WatchHistoryEntry>): List<WatchHistoryEntry> {
        val seenYouTubeChannels = HashSet<String>()
        return watchHistory.values
            .asSequence()
            .filterNot { isCompleted(it) }
            .sortedByDescending { it.updatedAtMs }
            .filter { entry ->
                val ytChannelKey = youtubeChannelDedupKey(entry)
                if (ytChannelKey == null) true else seenYouTubeChannels.add(ytChannelKey)
            }
            .toList()
    }

    fun formatResumeTime(positionMs: Long): String {
        val totalSeconds = (positionMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        return if (minutes >= 1L) "${minutes}m" else "${totalSeconds}s"
    }
}
