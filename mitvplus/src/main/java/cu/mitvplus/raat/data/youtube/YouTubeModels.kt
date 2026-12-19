package cu.mitvplus.raat.data.youtube

import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind

data class YouTubeChannelSubscription(
    val channelId: String = "",
    val handle: String = "",
    val name: String,
    val avatarUrl: String = "",
    val subscriberCountText: String = "",
    val addedAtMs: Long = 0L
) {
    val stableKey: String
        get() = channelId.trim().takeIf { it.isNotBlank() }
            ?: normalizedHandle.takeIf { it.isNotBlank() }
            ?: name.trim().lowercase()

    val normalizedHandle: String
        get() {
            val raw = handle.trim()
            if (raw.isBlank()) return ""
            return if (raw.startsWith("@")) raw else "@$raw"
        }

    fun matches(otherChannelId: String, otherHandle: String, otherName: String = ""): Boolean {
        val cid = channelId.trim()
        val oCid = otherChannelId.trim()
        if (cid.isNotBlank() && oCid.isNotBlank() && cid.equals(oCid, ignoreCase = true)) {
            return true
        }
        val h = normalizedHandle
        val oh = otherHandle.trim().let { if (it.isBlank() || it.startsWith("@")) it else "@$it" }
        if (h.isNotBlank() && oh.isNotBlank() && h.equals(oh, ignoreCase = true)) {
            return true
        }
        if (cid.isBlank() && h.isBlank() && name.isNotBlank() && otherName.isNotBlank()) {
            return name.trim().equals(otherName.trim(), ignoreCase = true)
        }
        return false
    }
}

object YouTubeDefaultChannels {
    val defaults: List<YouTubeChannelSubscription> = listOf(
        YouTubeChannelSubscription(
            handle = "@lanovelacubana",
            name = "La novela cubana",
            addedAtMs = 1L
        ),
        YouTubeChannelSubscription(
            handle = "@TVMartiNoticias",
            name = "Marti Noticias",
            addedAtMs = 2L
        ),
        YouTubeChannelSubscription(
            handle = "@MarioJPenton",
            name = "Mario J. Pentón",
            addedAtMs = 3L
        ),
        YouTubeChannelSubscription(
            handle = "@Cubamastvcanal",
            name = "CubaMás tv",
            addedAtMs = 4L
        ),
        YouTubeChannelSubscription(
            handle = "@LaFamiliaCubana",
            name = "Familia Cubana Tv",
            addedAtMs = 5L
        ),
        YouTubeChannelSubscription(
            handle = "@SecretosdeCuba",
            name = "Secretos de Cuba",
            addedAtMs = 6L
        ),
        YouTubeChannelSubscription(
            handle = "@lajovencuba",
            name = "La Joven Cuba",
            addedAtMs = 7L
        )
    )
}

data class SponsorSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String,
    val uuid: String = ""
) {
    val categoryLabelEs: String
        get() = when (category.lowercase()) {
            "sponsor" -> "Patrocinio"
            "selfpromo" -> "Autopromoción"
            "interaction" -> "Recordatorio"
            "intro" -> "Intro"
            "outro" -> "Outro"
            "preview" -> "Avance"
            else -> "Anuncio"
        }
}

data class YouTubeVideoItem(
    val videoId: String,
    val title: String,
    val channelId: String,
    val channelName: String,
    val channelHandle: String = "",
    val channelAvatarUrl: String = "",
    val thumbnailUrl: String,
    val durationSeconds: Int = 0,
    val publishedText: String = "",
    val publishedTimestampMs: Long = 0L,
    val viewCountText: String = "",
    val isLive: Boolean = false,
    val description: String = "",
    val relevanceScore: Int = 0
) {
    val isLiveStream: Boolean
        get() = isLive

    val durationLabel: String
        get() {
            if (isLive || durationSeconds <= 0) return ""
            val h = durationSeconds / 3600
            val m = (durationSeconds % 3600) / 60
            val s = durationSeconds % 60
            return if (h > 0) {
                String.format("%d:%02d:%02d", h, m, s)
            } else {
                String.format("%d:%02d", m, s)
            }
        }

    val durationHoursMinutesLabel: String
        get() = YouTubeFilter.formatDurationHoursMinutes(durationSeconds, isLive)

    fun publishedDateLabel(nowMs: Long = System.currentTimeMillis()): String =
        YouTubeFilter.formatPublishedDateDdMmYyyy(this, nowMs)

    fun dateAndDurationText(nowMs: Long = System.currentTimeMillis()): String {
        val datePart = publishedDateLabel(nowMs).ifBlank {
            if (!isLive) viewCountText.trim() else ""
        }
        val durationPart = durationHoursMinutesLabel
        return buildList {
            if (datePart.isNotBlank()) add(datePart)
            if (durationPart.isNotBlank()) add(durationPart)
        }.joinToString(" · ")
    }

    fun cardMetadataText(nowMs: Long = System.currentTimeMillis()): String {
        val dateAndDuration = dateAndDurationText(nowMs)
        return buildList {
            if (channelName.isNotBlank()) add(channelName.trim())
            if (dateAndDuration.isNotBlank()) add(dateAndDuration)
        }.joinToString(" · ")
    }

    fun toMediaItem(railName: String = channelName.ifBlank { "YouTube" }): MediaItem {
        val cleanId = videoId.trim()
        val thumb = thumbnailUrl.ifBlank { "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg" }
        val durationMin = if (durationSeconds > 0) ((durationSeconds + 59) / 60).coerceAtLeast(1) else 0
        val metaParts = buildList {
            if (channelName.isNotBlank()) add(channelName)
            if (isLive) add("EN VIVO")
            if (publishedText.isNotBlank()) add(publishedText)
            if (viewCountText.isNotBlank()) add(viewCountText)
        }
        return MediaItem(
            id = "yt_$cleanId",
            title = title,
            year = 2026,
            rating = 0.0,
            durationMinutes = durationMin,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.YOUTUBE),
            railName = railName,
            genres = if (isLive) listOf("En vivo") else listOf("YouTube"),
            director = channelName.ifBlank { "YouTube" },
            cast = emptyList(),
            synopsis = description.ifBlank { metaParts.joinToString(" · ") },
            posterUrl = thumb,
            backdropUrl = thumb,
            streamUrl = "https://www.youtube.com/watch?v=$cleanId",
            portalType = "youtube",
            isPortal = false,
            isExternalVod = false,
            landscapeUrl = thumb,
            youtubeChannelId = channelId,
            youtubeChannelName = channelName,
            youtubeChannelHandle = channelHandle,
            youtubeChannelAvatarUrl = channelAvatarUrl,
            isYouTubeLive = isLive,
            publishedText = publishedText.ifBlank { if (publishedTimestampMs > 0L) publishedDateLabel() else "" },
            viewCountText = viewCountText,
            youtubeDurationSeconds = durationSeconds
        )
    }
}

data class YouTubeDownloadFormat(
    val id: String,
    val label: String,
    val qualityLabel: String,
    val heightPx: Int,
    val streamUrl: String,
    val audioStreamUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isAudioMp3: Boolean = false,
    val estimatedSizeBytes: Long = 0L
) {
    val isAudioOnly: Boolean
        get() = isAudioMp3

    val requiresAudioMux: Boolean
        get() = !isAudioMp3 && !audioStreamUrl.isNullOrBlank()

    val sizeBytes: Long
        get() = estimatedSizeBytes
}
