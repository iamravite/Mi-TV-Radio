package cu.mitvplus.raat.data.youtube

import android.net.Uri
import android.util.Log
import androidx.media3.common.MimeTypes
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.util.Locale

/**
 * YouTube extractor powered by TeamNewPipe's NewPipeExtractor library.
 * Handles signatureCipher decryption, n-parameter deobfuscation, visitorData,
 * and client fallback (WEB / ANDROID_VR / WEB_EMBEDDED / visionOS).
 */
internal object NewPipeYouTubeExtractor {

    private const val TAG = "NewPipeYouTube"
    private const val DEFAULT_CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
    private const val ANDROID_VR_UA =
        "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 14; en_US; Quest 3 Build/SQ3A.220605.009.A1) gzip"
    private const val ANDROID_UA =
        "com.google.android.youtube/20.10.38 (Linux; U; Android 15; en_US) gzip"
    private const val IOS_UA =
        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    private const val TVHTML5_UA =
        "Mozilla/5.0 (SMART-TV; Linux; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 TV Safari/537.36"
    private const val MWEB_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"

    private val RESOLUTION_P_REGEX = Regex("""(\d{3,4})p""")

    @Volatile
    private var initialized = false
    private val initLock = Any()

    fun ensureInitialized(okHttp: OkHttpClient) {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            NewPipe.init(OkHttpNewPipeDownloader(okHttp), Localization("es", "US"))
            initialized = true
        }
    }

    fun resolvePlaybackStream(
        videoId: String,
        preferredHeight: Int,
        existingItem: MediaItem?,
        okHttp: OkHttpClient,
        preferSafeCodec: Boolean = false,
        preferHls: Boolean = false
    ): ResolvedStream? {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return null

        return runCatching {
            ensureInitialized(okHttp)
            val watchUrl = "https://www.youtube.com/watch?v=$cleanId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
            buildResolvedStream(
                videoId = cleanId,
                info = info,
                preferredHeight = preferredHeight,
                existingItem = existingItem,
                preferSafeCodec = preferSafeCodec,
                preferHls = preferHls
            )
        }.onFailure { err ->
            Log.w(TAG, "NewPipe StreamInfo failed for $cleanId: ${err.message}")
        }.getOrNull()
    }

    fun resolveDownloadFormats(
        videoId: String,
        okHttp: OkHttpClient
    ): List<YouTubeDownloadFormat> {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return emptyList()

        return runCatching {
            ensureInitialized(okHttp)
            val watchUrl = "https://www.youtube.com/watch?v=$cleanId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

            val audioStreams = filterValidAudioStreams(info.audioStreams)
            val bestAudio = selectBestAudioStream(audioStreams, preferM4a = true)
            val bestAudioUrl = bestAudio?.content?.trim().orEmpty()
            val bestAudioHeaders = if (bestAudioUrl.isNotBlank()) headersForStreamUrl(bestAudioUrl) else emptyMap()
            val bestAudioSize = bestAudio?.itagItem?.contentLength?.takeIf { it > 0L } ?: 0L

            val formatsByHeight = linkedMapOf<Int, YouTubeDownloadFormat>()

            // 1. Adaptive video-only MP4/H264 paired with M4A/AAC audio
            if (bestAudioUrl.isNotBlank()) {
                val sortedVideos = info.videoOnlyStreams.orEmpty()
                    .filter { stream ->
                        stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                            !stream.content.isNullOrBlank() &&
                            !YouTubeFilter.isAdOrTrackingUrl(stream.content) &&
                            stream.format == MediaFormat.MPEG_4 &&
                            !isVerticalVideoStream(stream)
                    }
                    .sortedWith(
                        compareByDescending<VideoStream> { codecRank(it) }
                            .thenByDescending { it.bitrate }
                    )

                for (vs in sortedVideos) {
                    val h = resolveHeight(vs)
                    if (h <= 0 || formatsByHeight.containsKey(h)) continue
                    val streamUrl = vs.content.trim()
                    val vSize = vs.itagItem?.contentLength?.takeIf { it > 0L } ?: 0L
                    formatsByHeight[h] = YouTubeDownloadFormat(
                        id = "yt_dl_${cleanId}_${h}p",
                        label = "Video ${h}p MP4",
                        qualityLabel = "${h}p",
                        heightPx = h,
                        streamUrl = streamUrl,
                        audioStreamUrl = bestAudioUrl,
                        headers = headersForStreamUrl(streamUrl),
                        isAudioMp3 = false,
                        estimatedSizeBytes = if (vSize > 0L && bestAudioSize > 0L) vSize + bestAudioSize else vSize
                    )
                }
            }

            // 2. Muxed fallback formats (e.g. 360p MP4)
            info.videoStreams.orEmpty()
                .filter { stream ->
                    stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                        !stream.content.isNullOrBlank() &&
                        !YouTubeFilter.isAdOrTrackingUrl(stream.content) &&
                        !isVerticalVideoStream(stream)
                }
                .sortedByDescending { resolveHeight(it) }
                .forEach { vs ->
                    val h = resolveHeight(vs)
                    if (h > 0 && !formatsByHeight.containsKey(h)) {
                        val streamUrl = vs.content.trim()
                        val vSize = vs.itagItem?.contentLength?.takeIf { it > 0L } ?: 0L
                        formatsByHeight[h] = YouTubeDownloadFormat(
                            id = "yt_dl_${cleanId}_${h}p",
                            label = "Video ${h}p MP4",
                            qualityLabel = "${h}p",
                            heightPx = h,
                            streamUrl = streamUrl,
                            audioStreamUrl = null,
                            headers = headersForStreamUrl(streamUrl),
                            isAudioMp3 = false,
                            estimatedSizeBytes = vSize
                        )
                    }
                }

            val ordered = formatsByHeight.values.sortedByDescending { it.heightPx }.toMutableList()
            val mp3SourceUrl = bestAudioUrl.ifBlank { ordered.lastOrNull()?.streamUrl.orEmpty() }
            if (mp3SourceUrl.isNotBlank()) {
                ordered += YouTubeDownloadFormat(
                    id = "yt_dl_${cleanId}_mp3",
                    label = "Audio MP3 (192 kbps)",
                    qualityLabel = "MP3 192k",
                    heightPx = 0,
                    streamUrl = mp3SourceUrl,
                    audioStreamUrl = null,
                    headers = if (bestAudioUrl.isNotBlank()) bestAudioHeaders else headersForStreamUrl(mp3SourceUrl),
                    isAudioMp3 = true,
                    estimatedSizeBytes = bestAudioSize
                )
            }
            ordered
        }.onFailure { err ->
            Log.w(TAG, "NewPipe download format extraction failed for $cleanId: ${err.message}")
        }.getOrDefault(emptyList())
    }

    fun fetchChannelVideos(
        sub: YouTubeChannelSubscription,
        maxVideos: Int,
        okHttp: OkHttpClient
    ): List<YouTubeVideoItem> {
        val channelUrl = when {
            sub.channelId.startsWith("UC") -> "https://www.youtube.com/channel/${sub.channelId}"
            sub.normalizedHandle.isNotBlank() -> "https://www.youtube.com/${sub.normalizedHandle}"
            else -> return emptyList()
        }
        return runCatching {
            ensureInitialized(okHttp)
            val channelInfo = ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
            val resolvedId = channelInfo.id?.takeIf { it.startsWith("UC") } ?: sub.channelId
            val resolvedName = channelInfo.name?.takeIf { it.isNotBlank() } ?: sub.name
            val resolvedAvatar = channelInfo.avatars.maxByOrNull { it.width }?.url ?: sub.avatarUrl
            val results = linkedMapOf<String, YouTubeVideoItem>()

            for (tabLink in channelInfo.tabs.orEmpty()) {
                val tabInfo = runCatching {
                    ChannelTabInfo.getInfo(ServiceList.YouTube, tabLink)
                }.getOrNull() ?: continue
                for (item in tabInfo.relatedItems.orEmpty()) {
                    val streamItem = item as? StreamInfoItem ?: continue
                    mapStreamInfoItem(
                        item = streamItem,
                        fallbackChannelId = resolvedId,
                        fallbackChannelName = resolvedName,
                        fallbackHandle = sub.normalizedHandle,
                        fallbackAvatar = resolvedAvatar
                    )?.let { video ->
                        results.putIfAbsent(video.videoId, video)
                    }
                    if (results.size >= maxVideos) break
                }
                if (results.size >= maxVideos) break
            }
            results.values.take(maxVideos)
        }.onFailure { err ->
            Log.w(TAG, "NewPipe channel fetch failed for $channelUrl: ${err.message}")
        }.getOrDefault(emptyList())
    }

    fun searchVideos(
        query: String,
        limit: Int,
        okHttp: OkHttpClient
    ): List<YouTubeVideoItem> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        return runCatching {
            ensureInitialized(okHttp)
            val handler = ServiceList.YouTube.searchQHFactory.fromQuery(clean, listOf("videos"), "")
            val searchInfo = SearchInfo.getInfo(ServiceList.YouTube, handler)
            val items = searchInfo.relatedItems.orEmpty()
                .mapNotNull { it as? StreamInfoItem }
                .mapNotNull { mapStreamInfoItem(it) }
            YouTubeFilter.filterMostRelevantSearchResults(items, clean, maxResults = limit)
        }.onFailure { err ->
            Log.w(TAG, "NewPipe search failed for '$clean': ${err.message}")
        }.getOrDefault(emptyList())
    }

    private fun buildResolvedStream(
        videoId: String,
        info: StreamInfo,
        preferredHeight: Int,
        existingItem: MediaItem?,
        preferSafeCodec: Boolean = false,
        preferHls: Boolean = false
    ): ResolvedStream? {
        val isLive = info.streamType == StreamType.LIVE_STREAM ||
            info.streamType == StreamType.AUDIO_LIVE_STREAM ||
            existingItem?.isYouTubeLive == true

        val hlsUrl = info.hlsUrl?.trim()
            ?.takeIf {
                it.isNotBlank() &&
                    !YouTubeFilter.isAdOrTrackingUrl(it) &&
                    !YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(it, bufferSeconds = 60L)
            }

        val audioStreams = filterValidAudioStreams(info.audioStreams)
        val bestAudio = selectBestAudioStream(audioStreams, preferM4a = true)
        val bestAudioUrl = bestAudio?.content?.trim().orEmpty()
        val bestAudioHeaders = if (bestAudioUrl.isNotBlank()) headersForStreamUrl(bestAudioUrl) else emptyMap()
        val audioCodecLabel = when (bestAudio?.format) {
            MediaFormat.M4A -> "AAC"
            MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> "Opus"
            else -> "Audio"
        }

        val variantByHeight = linkedMapOf<Int, StreamQualityVariant>()

        // 1. Adaptive video + audio pairs (1080p, 720p, 480p, 360p...)
        if (bestAudioUrl.isNotBlank()) {
            val rawVideoCandidates = info.videoOnlyStreams.orEmpty()
                .filter { stream ->
                    stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                        !stream.content.isNullOrBlank() &&
                        !YouTubeFilter.isAdOrTrackingUrl(stream.content) &&
                        !YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(stream.content, bufferSeconds = 60L) &&
                        !isVerticalVideoStream(stream)
                }
            val safeFiltered = if (preferSafeCodec) {
                rawVideoCandidates.filter { codecRank(it) >= 3 }.ifEmpty { rawVideoCandidates }
            } else {
                rawVideoCandidates
            }
            val videoCandidates = safeFiltered.sortedWith(
                compareByDescending<VideoStream> { codecRank(it) }
                    .thenByDescending { vs ->
                        val fps = vs.fps.takeIf { it > 0 } ?: vs.itagItem?.fps?.takeIf { it > 0 } ?: 30
                        if (preferSafeCodec && fps <= 32) 1 else 0
                    }
                    .thenByDescending { it.bitrate }
            )

            for (vs in videoCandidates) {
                val h = resolveHeight(vs)
                if (h <= 0 || variantByHeight.containsKey(h)) continue
                val url = vs.content.trim()
                val fps = vs.fps.takeIf { it > 0 } ?: vs.itagItem?.fps?.takeIf { it > 0 } ?: 30
                val label = if (fps > 45) "${h}p$fps" else "${h}p"
                variantByHeight[h] = StreamQualityVariant(
                    label = label,
                    heightPx = h,
                    streamUrl = url,
                    headers = headersForStreamUrl(url),
                    trackIndex = variantByHeight.size,
                    audioInfo = audioCodecLabel,
                    codec = codecLabel(vs),
                    audioStreamUrl = bestAudioUrl,
                    audioHeaders = bestAudioHeaders,
                    isHls = false
                )
            }
        }

        // 2. Muxed fallback formats (e.g. 360p/720p single stream with audio included)
        val muxedBackups = mutableListOf<BackupStreamUrl>()
        info.videoStreams.orEmpty()
            .filter { stream ->
                stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                    !stream.content.isNullOrBlank() &&
                    !YouTubeFilter.isAdOrTrackingUrl(stream.content) &&
                    !YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(stream.content, bufferSeconds = 60L) &&
                    !isVerticalVideoStream(stream)
            }
            .sortedByDescending { resolveHeight(it) }
            .forEach { vs ->
                val url = vs.content.trim()
                val headers = headersForStreamUrl(url)
                muxedBackups += BackupStreamUrl(url = url, headers = headers)
                val h = resolveHeight(vs)
                if (h > 0 && !variantByHeight.containsKey(h)) {
                    variantByHeight[h] = StreamQualityVariant(
                        label = "${h}p",
                        heightPx = h,
                        streamUrl = url,
                        headers = headers,
                        trackIndex = variantByHeight.size,
                        audioInfo = "AAC",
                        codec = codecLabel(vs),
                        isHls = false
                    )
                }
            }

        val orderedVariants = variantByHeight.values
            .sortedByDescending { it.heightPx }
            .mapIndexed { idx, v -> v.copy(trackIndex = idx) }

        val channelId = info.uploaderUrl
            ?.substringAfterLast("/")
            ?.takeIf { it.startsWith("UC") }
            .orEmpty()
            .ifBlank { existingItem?.youtubeChannelId.orEmpty() }
        val channelName = info.uploaderName.orEmpty()
            .ifBlank { existingItem?.youtubeChannelName.orEmpty() }
        val channelAvatar = info.uploaderAvatars.maxByOrNull { it.width }?.url
            .orEmpty()
            .ifBlank { existingItem?.youtubeChannelAvatarUrl.orEmpty() }

        val durationSec = info.duration.takeIf { it > 0L }
            ?: existingItem?.youtubeDurationSeconds?.toLong()
            ?: existingItem?.durationMinutes?.toLong()?.times(60L)
            ?: 0L
        val isLongVod = !isLive && durationSec >= 2_700L
        val effectivePreferHls = preferHls && !isLongVod

        if ((isLive || effectivePreferHls || orderedVariants.isEmpty()) && !hlsUrl.isNullOrBlank()) {
            val hlsHeaders = headersForStreamUrl(hlsUrl)
            val hlsVariantList = if (orderedVariants.isNotEmpty()) orderedVariants else listOf(
                StreamQualityVariant(
                    label = if (isLive) "En Vivo Auto" else "Auto HD",
                    heightPx = preferredHeight.takeIf { it > 0 } ?: 720,
                    streamUrl = hlsUrl,
                    headers = hlsHeaders,
                    trackIndex = 0,
                    isHls = true
                )
            )
            return ResolvedStream(
                url = hlsUrl,
                headers = hlsHeaders,
                mimeType = MimeTypes.APPLICATION_M3U8,
                qualityVariants = hlsVariantList,
                selectedTrackIndex = 0,
                backupUrls = muxedBackups,
                sourceLabel = if (isLive) "YouTube Live" else "YouTube HD",
                isYouTube = true,
                youtubeVideoId = videoId,
                youtubeChannelId = channelId,
                youtubeChannelName = channelName,
                youtubeChannelHandle = existingItem?.youtubeChannelHandle.orEmpty(),
                youtubeChannelAvatarUrl = channelAvatar,
                isYouTubeLive = isLive
            )
        }

        if (orderedVariants.isEmpty()) return null

        val selectedIndex = pickBestVariantIndex(orderedVariants, preferredHeight)
        val selectedVariant = orderedVariants[selectedIndex]
        val backups = buildList {
            if (!isLongVod && !hlsUrl.isNullOrBlank()) {
                add(BackupStreamUrl(url = hlsUrl, headers = headersForStreamUrl(hlsUrl)))
            }
            addAll(muxedBackups)
            if (isLongVod && !hlsUrl.isNullOrBlank()) {
                add(BackupStreamUrl(url = hlsUrl, headers = headersForStreamUrl(hlsUrl)))
            }
        }

        return ResolvedStream(
            url = selectedVariant.streamUrl,
            headers = selectedVariant.headers,
            mimeType = MimeTypes.VIDEO_MP4,
            qualityVariants = orderedVariants,
            selectedTrackIndex = selectedIndex,
            backupUrls = backups,
            sourceLabel = "YouTube ${selectedVariant.label}",
            isYouTube = true,
            youtubeVideoId = videoId,
            youtubeChannelId = channelId,
            youtubeChannelName = channelName,
            youtubeChannelHandle = existingItem?.youtubeChannelHandle.orEmpty(),
            youtubeChannelAvatarUrl = channelAvatar,
            isYouTubeLive = isLive
        )
    }

    private fun mapStreamInfoItem(
        item: StreamInfoItem,
        fallbackChannelId: String = "",
        fallbackChannelName: String = "",
        fallbackHandle: String = "",
        fallbackAvatar: String = ""
    ): YouTubeVideoItem? {
        val url = item.url.orEmpty()
        val videoId = extractVideoIdFromUrl(url) ?: return null
        val title = item.name.orEmpty().trim()
        val isLive = item.streamType == StreamType.LIVE_STREAM || item.streamType == StreamType.AUDIO_LIVE_STREAM
        if (item.isShortFormContent) return null
        val bestThumb = item.thumbnails.maxByOrNull { it.width }?.url.orEmpty()
        val thumbW = item.thumbnails.maxByOrNull { it.width }?.width ?: 0
        val thumbH = item.thumbnails.maxByOrNull { it.width }?.height ?: 0
        if (!YouTubeFilter.isNormal16by9Video(
                videoId = videoId,
                title = title,
                navigationUrl = url,
                isShortEndpoint = item.isShortFormContent,
                thumbnailWidth = thumbW,
                thumbnailHeight = thumbH,
                isLive = isLive
            )
        ) {
            return null
        }
        val chId = item.uploaderUrl?.substringAfterLast("/")?.takeIf { it.startsWith("UC") }
            ?: fallbackChannelId
        val avatar = item.uploaderAvatars.maxByOrNull { it.width }?.url.orEmpty()
            .ifBlank { fallbackAvatar }
        val viewCountText = if (item.viewCount > 0L) "${item.viewCount} vistas" else ""
        val publishedText = item.textualUploadDate.orEmpty()
        val uploadEpochMs = runCatching {
            item.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: 0L
        }.getOrDefault(0L)
        val publishedTimestampMs = when {
            uploadEpochMs > 0L -> uploadEpochMs
            isLive -> System.currentTimeMillis()
            else -> YouTubeFilter.parsePublishedTimestampMs(publishedText)
        }
        return YouTubeVideoItem(
            videoId = videoId,
            title = title,
            channelId = chId,
            channelName = item.uploaderName.orEmpty().ifBlank { fallbackChannelName },
            channelHandle = fallbackHandle,
            channelAvatarUrl = avatar,
            thumbnailUrl = bestThumb.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
            durationSeconds = item.duration.toInt().coerceAtLeast(0),
            publishedText = publishedText,
            publishedTimestampMs = publishedTimestampMs,
            viewCountText = viewCountText,
            isLive = isLive
        )
    }

    private fun extractVideoIdFromUrl(url: String): String? {
        if (url.isBlank()) return null
        return runCatching {
            val uri = Uri.parse(url)
            uri.getQueryParameter("v")?.takeIf { it.isNotBlank() }
                ?: if (uri.host?.contains("youtu.be") == true) {
                    uri.lastPathSegment?.takeIf { it.isNotBlank() }
                } else null
        }.getOrNull()
    }

    private fun filterValidAudioStreams(streams: List<AudioStream>?): List<AudioStream> {
        return streams.orEmpty().filter { stream ->
            stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                !stream.content.isNullOrBlank() &&
                !YouTubeFilter.isAdOrTrackingUrl(stream.content)
        }
    }

    private fun selectBestAudioStream(streams: List<AudioStream>, preferM4a: Boolean): AudioStream? {
        if (streams.isEmpty()) return null
        val nonDubbed = streams.filter { audioTrackOriginalPriority(it) > 0 }
        val pool = nonDubbed.ifEmpty { streams }
        return pool.sortedWith(
            compareByDescending<AudioStream> { audioTrackOriginalPriority(it) }
                .thenByDescending { stream ->
                    when (stream.format) {
                        MediaFormat.M4A -> if (preferM4a) 3 else 2
                        MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> 2
                        else -> 1
                    }
                }
                .thenByDescending { it.averageBitrate }
        ).firstOrNull()
    }

    private fun audioTrackOriginalPriority(stream: AudioStream): Int {
        val trackType = stream.audioTrackType
        val trackName = stream.audioTrackName.orEmpty().lowercase(Locale.US)
        val trackId = stream.audioTrackId.orEmpty().lowercase(Locale.US)
        val rawUrl = stream.content.orEmpty()
        val urlLower = rawUrl.lowercase(Locale.US)
        val xtagsRaw = stream.itagItem?.xtags?.takeIf { it.isNotBlank() }
            ?: runCatching { Uri.parse(rawUrl).getQueryParameter("xtags").orEmpty() }.getOrDefault("")
        val decodedXtags = decodeXtagsAscii(xtagsRaw)

        val isDubbedOrNonOriginal =
            trackType == org.schabi.newpipe.extractor.stream.AudioTrackType.DUBBED ||
                trackType == org.schabi.newpipe.extractor.stream.AudioTrackType.DESCRIPTIVE ||
                trackType == org.schabi.newpipe.extractor.stream.AudioTrackType.SECONDARY ||
                hasNonOriginalKeyword(trackName) ||
                "dubbed" in decodedXtags ||
                "descriptive" in decodedXtags ||
                "secondary" in decodedXtags ||
                "acont=dubbed" in urlLower ||
                "acont%3ddubbed" in urlLower ||
                (!("original" in trackName) && isKnownDubbedTrackId(trackId))

        if (isDubbedOrNonOriginal) return 0

        val isExplicitOriginal =
            trackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL ||
                "original" in trackName ||
                "original" in decodedXtags ||
                "acont=original" in urlLower ||
                "acont%3doriginal" in urlLower ||
                trackId.endsWith(".4")

        return if (isExplicitOriginal) 3 else 2
    }

    private fun hasNonOriginalKeyword(label: String): Boolean {
        if (label.isBlank()) return false
        return "dubbed" in label ||
            "auto-dub" in label ||
            "autodub" in label ||
            "doblado" in label ||
            "doblaje" in label ||
            "audio description" in label ||
            "descriptiv" in label ||
            "ai dub" in label
    }

    private fun isKnownDubbedTrackId(trackId: String): Boolean {
        return trackId.endsWith(".10") ||
            trackId.endsWith(".11") ||
            trackId.endsWith(".2") ||
            trackId.endsWith(".3")
    }

    private fun decodeXtagsAscii(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val decoded = runCatching {
            val bytes = android.util.Base64.decode(
                clean,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
            )
            bytes.map { b ->
                val c = b.toInt() and 0xFF
                if (c in 32..126) c.toChar() else ' '
            }.joinToString("")
        }.getOrDefault("")
        return "$clean $decoded".lowercase(Locale.US)
    }

    private fun resolveHeight(stream: VideoStream): Int {
        val direct = stream.height
        if (direct > 0) return direct
        val fromItag = stream.itagItem?.height ?: 0
        if (fromItag > 0) return fromItag
        val match = RESOLUTION_P_REGEX.find(stream.resolution.orEmpty())
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun isVerticalVideoStream(stream: VideoStream): Boolean {
        val w = stream.width.takeIf { it > 0 } ?: stream.itagItem?.width ?: 0
        val h = resolveHeight(stream)
        return w > 0 && h > 0 && YouTubeFilter.isVerticalDimensions(w, h)
    }

    private fun codecRank(stream: VideoStream): Int {
        val codec = stream.codec.orEmpty().lowercase(Locale.US)
        return when {
            "avc" in codec || "h264" in codec -> 4
            stream.format == MediaFormat.MPEG_4 && !codec.contains("av01") -> 3
            "vp9" in codec || stream.format == MediaFormat.WEBM -> 2
            else -> 1
        }
    }

    private fun codecLabel(stream: VideoStream): String {
        val codec = stream.codec.orEmpty().lowercase(Locale.US)
        return when {
            "avc" in codec || "h264" in codec -> "H.264"
            "vp9" in codec -> "VP9"
            "av01" in codec || "av1" in codec -> "AV1"
            stream.format == MediaFormat.MPEG_4 -> "MP4"
            stream.format == MediaFormat.WEBM -> "VP9"
            else -> "MP4"
        }
    }

    private fun pickBestVariantIndex(variants: List<StreamQualityVariant>, preferredHeight: Int): Int {
        if (variants.isEmpty() || preferredHeight <= 0) return 0
        val exact = variants.indexOfFirst { it.heightPx == preferredHeight }
        if (exact >= 0) return exact
        val atOrBelow = variants.withIndex()
            .filter { it.value.heightPx in 1..preferredHeight }
            .maxByOrNull { it.value.heightPx }
        if (atOrBelow != null) return atOrBelow.index
        return variants.withIndex()
            .minByOrNull { kotlin.math.abs(it.value.heightPx - preferredHeight) }
            ?.index ?: 0
    }

    internal fun headersForStreamUrl(url: String): Map<String, String> {
        val clientParam = runCatching {
            Uri.parse(url).getQueryParameter("c").orEmpty().uppercase(Locale.US)
        }.getOrDefault("")
        return when {
            clientParam.startsWith("ANDROID_VR") -> mapOf("User-Agent" to ANDROID_VR_UA)
            clientParam.startsWith("IOS") -> mapOf("User-Agent" to IOS_UA)
            clientParam.startsWith("ANDROID") -> mapOf("User-Agent" to ANDROID_UA)
            clientParam.startsWith("TVHTML5") -> mapOf(
                "User-Agent" to TVHTML5_UA,
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/"
            )
            clientParam.startsWith("MWEB") -> mapOf(
                "User-Agent" to MWEB_UA,
                "Origin" to "https://m.youtube.com",
                "Referer" to "https://m.youtube.com/"
            )
            else -> mapOf(
                "User-Agent" to DEFAULT_CHROME_UA,
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/"
            )
        }
    }

    private class OkHttpNewPipeDownloader(
        private val okHttp: OkHttpClient
    ) : Downloader() {
        override fun execute(request: Request): Response {
            val method = request.httpMethod()
            val url = request.url()
            val data = request.dataToSend()
            val host = runCatching { Uri.parse(url).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")

            fun buildOkHttpRequest(): okhttp3.Request {
                val body = if (data != null) {
                    data.toRequestBody(null)
                } else if (method.equals("POST", ignoreCase = true)) {
                    ByteArray(0).toRequestBody(null)
                } else {
                    null
                }
                val builder = okhttp3.Request.Builder()
                    .url(url)
                    .method(method, body)

                var hasUserAgent = false
                var hasCookie = false
                request.headers().forEach { (key, values) ->
                    if (key.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
                    if (key.equals("Cookie", ignoreCase = true)) hasCookie = true
                    values.forEach { v ->
                        builder.addHeader(key, v)
                    }
                }
                if (!hasUserAgent) {
                    builder.header("User-Agent", DEFAULT_CHROME_UA)
                }
                if (!hasCookie && host.endsWith("youtube.com")) {
                    builder.header("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+667")
                }
                return builder.build()
            }

            var attempt = 0
            while (true) {
                try {
                    okHttp.newCall(buildOkHttpRequest()).execute().use { resp ->
                        if (resp.code == 429) {
                            if (attempt == 0) {
                                attempt++
                                Thread.sleep(280L)
                                return@use
                            }
                            throw ReCaptchaException("reCaptcha Challenge requested", url)
                        }
                        if (resp.code in 500..599 && attempt == 0) {
                            attempt++
                            Thread.sleep(240L)
                            return@use
                        }
                        val respBody = resp.body?.string()
                        return Response(
                            resp.code,
                            resp.message,
                            resp.headers.toMultimap(),
                            respBody,
                            resp.request.url.toString()
                        )
                    }
                } catch (e: ReCaptchaException) {
                    throw e
                } catch (e: java.io.IOException) {
                    if (attempt == 0) {
                        attempt++
                        Thread.sleep(220L)
                        continue
                    }
                    throw e
                }
            }
        }
    }
}
