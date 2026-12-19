package cu.mitvplus.raat.data.youtube

import android.util.Log
import androidx.media3.common.MimeTypes
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class YouTubeInnerTubeClient(
    private val okHttp: OkHttpClient = DnsXResolver.sharedOkHttpClient()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var cachedVisitorData: String = ""

    @Volatile
    private var visitorDataFetchedAtMs: Long = 0L

    private data class InnerTubeClientProfile(
        val name: String,
        val clientName: String,
        val clientVersion: String,
        val userAgent: String,
        val extraClientFields: Map<String, Any> = emptyMap(),
        val clientNameHeaderId: String = "1",
        val isBrowserClient: Boolean = false
    )

    private val webProfile = InnerTubeClientProfile(
        name = "WEB",
        clientName = "WEB",
        clientVersion = "2.20250312.01.00",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
        clientNameHeaderId = "1",
        isBrowserClient = true
    )

    private val playerProfiles = listOf(
        InnerTubeClientProfile(
            name = "ANDROID_VR",
            clientName = "ANDROID_VR",
            clientVersion = "1.62.27",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 14; en_US; Quest 3 Build/SQ3A.220605.009.A1) gzip",
            extraClientFields = mapOf(
                "androidSdkVersion" to 34,
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "14"
            ),
            clientNameHeaderId = "28",
            isBrowserClient = false
        ),
        InnerTubeClientProfile(
            name = "IOS",
            clientName = "IOS",
            clientVersion = "20.10.4",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            extraClientFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iPhone",
                "osVersion" to "18.3.2.22D82"
            ),
            clientNameHeaderId = "5",
            isBrowserClient = false
        ),
        InnerTubeClientProfile(
            name = "ANDROID",
            clientName = "ANDROID",
            clientVersion = "20.10.38",
            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 15; en_US) gzip",
            extraClientFields = mapOf(
                "androidSdkVersion" to 35,
                "osName" to "Android",
                "osVersion" to "15"
            ),
            clientNameHeaderId = "3",
            isBrowserClient = false
        ),
        InnerTubeClientProfile(
            name = "WEB_EMBEDDED_PLAYER",
            clientName = "WEB_EMBEDDED_PLAYER",
            clientVersion = "1.20250312.01.00",
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
            clientNameHeaderId = "56",
            isBrowserClient = true
        ),
        InnerTubeClientProfile(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientVersion = "2.0",
            userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 TV Safari/537.36",
            clientNameHeaderId = "85",
            isBrowserClient = true
        ),
        InnerTubeClientProfile(
            name = "MWEB",
            clientName = "MWEB",
            clientVersion = "2.20250312.01.00",
            userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36",
            extraClientFields = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "platform" to "MOBILE"
            ),
            clientNameHeaderId = "2",
            isBrowserClient = true
        )
    )

    suspend fun resolveChannel(subscription: YouTubeChannelSubscription): YouTubeChannelSubscription =
        withContext(Dispatchers.IO) {
            val existingId = subscription.channelId.trim()
            val handle = subscription.normalizedHandle
            var resolvedId = existingId
            var resolvedName = subscription.name
            var resolvedAvatar = subscription.avatarUrl

            if (resolvedId.isBlank() && handle.isNotBlank()) {
                val urlToResolve = "https://www.youtube.com/$handle"
                val resolvedFromApi = resolveBrowseIdViaInnerTube(urlToResolve)
                if (!resolvedFromApi.isNullOrBlank()) {
                    resolvedId = resolvedFromApi
                }
            }

            if ((resolvedId.isBlank() || resolvedAvatar.isBlank()) && handle.isNotBlank()) {
                val htmlMeta = fetchChannelPageMeta("https://www.youtube.com/$handle")
                if (htmlMeta != null) {
                    if (resolvedId.isBlank()) resolvedId = htmlMeta.channelId
                    if (resolvedAvatar.isBlank()) resolvedAvatar = htmlMeta.avatarUrl
                    if (resolvedName.isBlank() || resolvedName.startsWith("@")) {
                        resolvedName = htmlMeta.name.ifBlank { resolvedName }
                    }
                }
            }

            if (resolvedId.isNotBlank() && resolvedAvatar.isBlank()) {
                val htmlMeta = fetchChannelPageMeta("https://www.youtube.com/channel/$resolvedId")
                if (htmlMeta != null) {
                    if (resolvedAvatar.isBlank()) resolvedAvatar = htmlMeta.avatarUrl
                    if (resolvedName.isBlank()) resolvedName = htmlMeta.name
                }
            }

            subscription.copy(
                channelId = resolvedId,
                handle = handle.ifBlank { subscription.handle },
                name = resolvedName.ifBlank { subscription.name },
                avatarUrl = resolvedAvatar
            )
        }

    suspend fun fetchChannelVideos(
        subscription: YouTubeChannelSubscription,
        maxVideos: Int = 18
    ): Pair<YouTubeChannelSubscription, List<YouTubeVideoItem>> = withContext(Dispatchers.IO) {
        val initialSub = if (subscription.channelId.isBlank()) {
            resolveChannel(subscription)
        } else {
            subscription
        }
        val channelId = initialSub.channelId.trim()
        if (channelId.isBlank()) {
            return@withContext initialSub to emptyList()
        }

        var resolvedSub = initialSub
        // Fetch Normal Videos tab, 16:9 Live tab, RSS timestamps, and missing avatar in parallel
        val collected = linkedMapOf<String, YouTubeVideoItem>()
        coroutineScope {
            val avatarDeferred = if (initialSub.avatarUrl.isBlank()) {
                async { runCatching { resolveChannel(initialSub) }.getOrNull() ?: initialSub }
            } else {
                null
            }
            val videosDeferred = async {
                browseChannelTab(
                    channelId = channelId,
                    params = "EgZ2aWRlb3PyBgQKAjoA", // Videos tab only (excludes Shorts tab!)
                    fallbackChannelName = initialSub.name,
                    fallbackHandle = initialSub.normalizedHandle,
                    fallbackAvatar = initialSub.avatarUrl,
                    forceLiveFlag = false
                )
            }
            val liveDeferred = async {
                browseChannelTab(
                    channelId = channelId,
                    params = "EgdzdHJlYW1z8gYECgJ6AA==", // Live tab (we filter strictly to 16:9 lives)
                    fallbackChannelName = initialSub.name,
                    fallbackHandle = initialSub.normalizedHandle,
                    fallbackAvatar = initialSub.avatarUrl,
                    forceLiveFlag = true
                )
            }
            val rssDeferred = async { fetchChannelRssFallback(initialSub) }
            val liveList = liveDeferred.await()
            val vodList = videosDeferred.await()
            val rssList = rssDeferred.await()
            if (avatarDeferred != null) {
                resolvedSub = withTimeoutOrNull(1_500L) { avatarDeferred.await() } ?: initialSub
            }
            val rssTimestamps = rssList
                .filter { it.publishedTimestampMs > 0L }
                .associate { it.videoId to it.publishedTimestampMs }
            val nowMs = System.currentTimeMillis()
            (liveList + vodList).forEach { v ->
                val exactRssTs = rssTimestamps[v.videoId] ?: 0L
                val bestTs = when {
                    exactRssTs > 0L -> exactRssTs
                    v.publishedTimestampMs > 0L -> v.publishedTimestampMs
                    else -> YouTubeFilter.effectivePublishedTimestampMs(v, nowMs)
                }
                val enriched = v.copy(
                    publishedTimestampMs = if (bestTs > 0L) bestTs else v.publishedTimestampMs,
                    channelAvatarUrl = v.channelAvatarUrl.ifBlank { resolvedSub.avatarUrl }
                )
                if (!collected.containsKey(enriched.videoId)) {
                    collected[enriched.videoId] = enriched
                }
            }
            if (collected.isEmpty()) {
                rssList.forEach { v ->
                    val enriched = v.copy(
                        channelAvatarUrl = v.channelAvatarUrl.ifBlank { resolvedSub.avatarUrl }
                    )
                    if (!collected.containsKey(enriched.videoId)) {
                        collected[enriched.videoId] = enriched
                    }
                }
            }
        }

        if (collected.isEmpty()) {
            NewPipeYouTubeExtractor.fetchChannelVideos(resolvedSub, maxVideos, okHttp).forEach { v ->
                if (!collected.containsKey(v.videoId)) {
                    collected[v.videoId] = v
                }
            }
        }

        val nowMs = System.currentTimeMillis()
        val sortedChannelVideos = collected.values
            .sortedByDescending { YouTubeFilter.effectivePublishedTimestampMs(it, nowMs) }
            .take(maxVideos)
        resolvedSub to sortedChannelVideos
    }

    suspend fun searchVideos(query: String, limit: Int = 18): List<YouTubeVideoItem> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@withContext emptyList()

        ensureVisitorData()
        val searchProfiles = listOfNotNull(
            webProfile,
            playerProfiles.firstOrNull { it.name == YouTubeStrategyHealth.STRATEGY_MWEB },
            playerProfiles.firstOrNull { it.name == YouTubeStrategyHealth.STRATEGY_ANDROID }
        )
        for (profile in searchProfiles) {
            val body = JSONObject().apply {
                put("context", buildContextJson(profile))
                put("query", cleanQuery)
                // sp = EgIQAQ== -> Filter: Type = Video only (eliminates channels, playlists & most shorts)
                put("params", "EgIQAQ==")
            }
            val endpoint = if (profile.name == YouTubeStrategyHealth.STRATEGY_MWEB) {
                "https://m.youtube.com/youtubei/v1/search?prettyPrint=false"
            } else {
                "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"
            }
            val json = postInnerTube(endpoint, body, profile) ?: continue
            val candidates = mutableListOf<YouTubeVideoItem>()
            collectVideoRenderersFromSearch(json, candidates)
            val filtered = YouTubeFilter.filterMostRelevantSearchResults(candidates, cleanQuery, maxResults = limit)
            if (filtered.isNotEmpty()) return@withContext filtered
        }

        NewPipeYouTubeExtractor.searchVideos(cleanQuery, limit, okHttp)
    }

    suspend fun resolvePlaybackStream(
        videoId: String,
        preferredHeight: Int,
        existingItem: MediaItem? = null,
        rotateOnFailure: Boolean = false,
        preferSafeCodec: Boolean = false
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return@withContext null

        if (rotateOnFailure) {
            YouTubeStrategyHealth.demoteLastStrategyForVideo(cleanId, isHardBlock = true)
        }
        val isLongVodHint = existingItem != null &&
            !existingItem.isYouTubeLive &&
            (existingItem.durationMinutes >= 45 || existingItem.youtubeDurationSeconds >= 2_700)
        val useSafeCodec = preferSafeCodec || YouTubeStrategyHealth.shouldPreferSafeCodec(cleanId)
        val usePreferHls = !isLongVodHint && YouTubeStrategyHealth.shouldPreferHls(cleanId)
        val strategies = YouTubeStrategyHealth.orderedStrategiesFor(
            videoId = cleanId,
            rotateOnFailure = rotateOnFailure,
            isLongVod = isLongVodHint
        )

        coroutineScope {
            val sponsorDeferred = async { fetchSponsorSegments(cleanId) }

            var bestResolved: ResolvedStream? = null
            var winningStrategy: String? = null
            var watchSession: Pair<String, Int>? = null

            for (strategy in strategies) {
                if (strategy == YouTubeStrategyHealth.STRATEGY_NEWPIPE) {
                    val npResolved = NewPipeYouTubeExtractor.resolvePlaybackStream(
                        videoId = cleanId,
                        preferredHeight = preferredHeight,
                        existingItem = existingItem,
                        okHttp = okHttp,
                        preferSafeCodec = useSafeCodec,
                        preferHls = usePreferHls
                    )
                    if (npResolved != null) {
                        bestResolved = npResolved
                        winningStrategy = strategy
                        break
                    } else {
                        YouTubeStrategyHealth.markStrategyFailed(cleanId, strategy, isHardBlock = false)
                    }
                    continue
                }

                val profile = playerProfiles.firstOrNull { it.name == strategy } ?: continue
                val (visitorData, signatureTimestamp) = if (profile.isBrowserClient) {
                    watchSession ?: fetchWatchPageSession(cleanId).also { watchSession = it }
                } else {
                    ensureVisitorData() to 0
                }
                val playerJson = fetchPlayerJson(cleanId, profile, visitorData, signatureTimestamp)
                if (playerJson == null) {
                    YouTubeStrategyHealth.markStrategyFailed(cleanId, strategy, isHardBlock = true)
                    continue
                }
                YouTubeFilter.stripAdFields(playerJson)

                val playability = playerJson.optJSONObject("playabilityStatus")
                val status = playability?.optString("status", "").orEmpty()
                val reason = playability?.optString("reason", "").orEmpty()
                if (!status.equals("OK", ignoreCase = true) && playerJson.optJSONObject("streamingData") == null) {
                    val hardBlock = status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
                        status.equals("UNPLAYABLE", ignoreCase = true) ||
                        reason.contains("bot", ignoreCase = true) ||
                        reason.contains("sign in", ignoreCase = true)
                    Log.w(TAG, "Profile ${profile.name} failed for $cleanId: $status ($reason)")
                    YouTubeStrategyHealth.markStrategyFailed(cleanId, strategy, isHardBlock = hardBlock)
                    continue
                }

                val parsed = parsePlayerJsonToResolvedStream(
                    videoId = cleanId,
                    playerJson = playerJson,
                    profile = profile,
                    preferredHeight = preferredHeight,
                    existingItem = existingItem,
                    preferSafeCodec = useSafeCodec,
                    preferHls = usePreferHls
                )
                if (parsed != null) {
                    bestResolved = parsed
                    winningStrategy = strategy
                    break
                } else {
                    YouTubeStrategyHealth.markStrategyFailed(cleanId, strategy, isHardBlock = false)
                }
            }

            winningStrategy?.let { YouTubeStrategyHealth.markLastStrategyUsed(cleanId, it) }

            // Only fetch an IOS HLS backup eagerly when primary resolution produced no muxed/HLS backups
            // and the video is not a long (>=45m) VOD, avoiding multi-second /watch HTML stalls on startup.
            val resolvedNow = bestResolved
            val alreadyHasHls = resolvedNow != null && (
                resolvedNow.mimeType?.contains("mpegurl", ignoreCase = true) == true ||
                    resolvedNow.url.contains(".m3u8", ignoreCase = true) ||
                    resolvedNow.backupUrls.any { ".m3u8" in it.url.lowercase() }
                )
            val enrichedStream = if (
                resolvedNow != null &&
                !isLongVodHint &&
                !alreadyHasHls &&
                resolvedNow.backupUrls.isEmpty() &&
                winningStrategy != YouTubeStrategyHealth.STRATEGY_IOS
            ) {
                val iosProfile = playerProfiles.firstOrNull { it.name == YouTubeStrategyHealth.STRATEGY_IOS }
                if (iosProfile != null) {
                    val iosJson = withTimeoutOrNull(3_000L) {
                        fetchPlayerJson(cleanId, iosProfile, ensureVisitorData(), 0)
                    }
                    val iosParsed = if (iosJson != null) {
                        YouTubeFilter.stripAdFields(iosJson)
                        parsePlayerJsonToResolvedStream(
                            videoId = cleanId,
                            playerJson = iosJson,
                            profile = iosProfile,
                            preferredHeight = preferredHeight,
                            existingItem = existingItem,
                            preferSafeCodec = useSafeCodec,
                            preferHls = true
                        )
                    } else null
                    if (iosParsed != null) {
                        val mergedBackups = buildList {
                            if (iosParsed.url.isNotBlank() && iosParsed.url != resolvedNow.url) {
                                add(BackupStreamUrl(url = iosParsed.url, headers = iosParsed.headers))
                            }
                            iosParsed.backupUrls.forEach { b ->
                                if (b.url.isNotBlank() && b.url != resolvedNow.url) add(b)
                            }
                            resolvedNow.backupUrls.forEach { b ->
                                if (b.url.isNotBlank() && b.url != resolvedNow.url) add(b)
                            }
                        }.distinctBy { it.url }
                        if (mergedBackups.isNotEmpty()) {
                            resolvedNow.copy(backupUrls = mergedBackups)
                        } else resolvedNow
                    } else resolvedNow
                } else resolvedNow
            } else resolvedNow

            val segments = withTimeoutOrNull(1_500L) { sponsorDeferred.await() } ?: emptyList()
            enrichedStream?.copy(sponsorSegments = segments)
        }
    }

    suspend fun resolveDownloadFormats(videoId: String): List<YouTubeDownloadFormat> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return@withContext emptyList()

        val fromNewPipe = NewPipeYouTubeExtractor.resolveDownloadFormats(cleanId, okHttp)
        if (fromNewPipe.isNotEmpty()) return@withContext fromNewPipe

        val (visitorData, signatureTimestamp) = fetchWatchPageSession(cleanId)
        for (profile in playerProfiles) {
            val playerJson = fetchPlayerJson(cleanId, profile, visitorData, signatureTimestamp) ?: continue
            YouTubeFilter.stripAdFields(playerJson)
            val streaming = playerJson.optJSONObject("streamingData") ?: continue
            val videoDetails = playerJson.optJSONObject("videoDetails")
            if (videoDetails?.optBoolean("isLiveContent", false) == true &&
                streaming.optJSONArray("adaptiveFormats") == null
            ) {
                continue
            }

            val headers = headersForProfile(profile, cleanId)

            val adaptiveFormats = streaming.optJSONArray("adaptiveFormats")
            val muxedFormats = streaming.optJSONArray("formats")

            val bestAudio = selectBestAudioFormat(adaptiveFormats, preferM4a = true)
            val bestAudioUrl = bestAudio?.optString("url", "")?.takeIf {
                it.isNotBlank() && !YouTubeFilter.isAdOrTrackingUrl(it)
            }
            val bestAudioSize = bestAudio?.optString("contentLength", "0")?.toLongOrNull() ?: 0L

            val formatsByHeight = linkedMapOf<Int, YouTubeDownloadFormat>()

            // Prefer H.264 (avc1) + AAC (mp4a) adaptive pairs so MediaMuxer muxes cleanly into MP4
            if (adaptiveFormats != null && bestAudioUrl != null) {
                val videoCandidates = mutableListOf<JSONObject>()
                for (i in 0 until adaptiveFormats.length()) {
                    val fmt = adaptiveFormats.optJSONObject(i) ?: continue
                    val mime = fmt.optString("mimeType", "")
                    if (!mime.startsWith("video/", ignoreCase = true)) continue
                    val url = fmt.optString("url", "")
                    if (url.isBlank() || YouTubeFilter.isAdOrTrackingUrl(url)) continue
                    val w = fmt.optInt("width", 0)
                    val h = fmt.optInt("height", 0)
                    if (h <= 0 || YouTubeFilter.isVerticalDimensions(w, h)) continue
                    videoCandidates += fmt
                }
                // Sort so H.264/mp4 comes before VP9/AV1 for each height
                val sorted = videoCandidates.sortedWith(
                    compareByDescending<JSONObject> {
                        val mime = it.optString("mimeType", "").lowercase()
                        when {
                            mime.contains("avc1") -> 3
                            mime.contains("mp4") -> 2
                            else -> 1
                        }
                    }.thenByDescending { it.optInt("bitrate", 0) }
                )
                for (fmt in sorted) {
                    val h = fmt.optInt("height", 0)
                    if (h <= 0 || formatsByHeight.containsKey(h)) continue
                    val mime = fmt.optString("mimeType", "").lowercase()
                    if (!mime.contains("mp4") && !mime.contains("avc1")) {
                        // Skip webm-only unless no mp4 exists; MediaMuxer requires MP4/H264+AAC
                        continue
                    }
                    val url = fmt.optString("url", "")
                    val videoSize = fmt.optString("contentLength", "0").toLongOrNull() ?: 0L
                    val qLabel = fmt.optString("qualityLabel", "${h}p").ifBlank { "${h}p" }
                    formatsByHeight[h] = YouTubeDownloadFormat(
                        id = "yt_dl_${cleanId}_${h}p",
                        label = "Video ${h}p MP4",
                        qualityLabel = qLabel,
                        heightPx = h,
                        streamUrl = url,
                        audioStreamUrl = bestAudioUrl,
                        headers = headers,
                        isAudioMp3 = false,
                        estimatedSizeBytes = if (videoSize > 0L && bestAudioSize > 0L) videoSize + bestAudioSize else videoSize
                    )
                }
            }

            // Include muxed formats for missing heights (like 360p)
            if (muxedFormats != null) {
                for (i in 0 until muxedFormats.length()) {
                    val fmt = muxedFormats.optJSONObject(i) ?: continue
                    val url = fmt.optString("url", "")
                    if (url.isBlank() || YouTubeFilter.isAdOrTrackingUrl(url)) continue
                    val w = fmt.optInt("width", 0)
                    val h = fmt.optInt("height", 0)
                    if (h <= 0 || YouTubeFilter.isVerticalDimensions(w, h)) continue
                    if (!formatsByHeight.containsKey(h)) {
                        val videoSize = fmt.optString("contentLength", "0").toLongOrNull() ?: 0L
                        formatsByHeight[h] = YouTubeDownloadFormat(
                            id = "yt_dl_${cleanId}_${h}p",
                            label = "Video ${h}p MP4",
                            qualityLabel = fmt.optString("qualityLabel", "${h}p"),
                            heightPx = h,
                            streamUrl = url,
                            audioStreamUrl = null,
                            headers = headers,
                            isAudioMp3 = false,
                            estimatedSizeBytes = videoSize
                        )
                    }
                }
            }

            if (formatsByHeight.isNotEmpty() || bestAudioUrl != null) {
                val ordered = formatsByHeight.values.sortedByDescending { it.heightPx }.toMutableList()
                val mp3SourceUrl = bestAudioUrl ?: ordered.lastOrNull()?.streamUrl
                if (!mp3SourceUrl.isNullOrBlank()) {
                    ordered += YouTubeDownloadFormat(
                        id = "yt_dl_${cleanId}_mp3",
                        label = "Audio MP3 (192 kbps)",
                        qualityLabel = "MP3 192k",
                        heightPx = 0,
                        streamUrl = mp3SourceUrl,
                        audioStreamUrl = null,
                        headers = headers,
                        isAudioMp3 = true,
                        estimatedSizeBytes = bestAudioSize
                    )
                }
                return@withContext ordered
            }
        }
        emptyList()
    }

    suspend fun fetchSponsorSegments(videoId: String): List<SponsorSegment> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim().removePrefix("yt_")
        if (cleanId.isBlank()) return@withContext emptyList()
        val categories = URLEncoder.encode(
            """["sponsor","selfpromo","interaction","intro","outro","preview"]""",
            "UTF-8"
        )
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$cleanId&categories=$categories"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "MiTVPlus-AdBlock/1.0")
                .build()
            okHttp.newBuilder()
                .connectTimeout(3500, TimeUnit.MILLISECONDS)
                .readTimeout(3500, TimeUnit.MILLISECONDS)
                .build()
                .newCall(req)
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    YouTubeFilter.parseSponsorSegmentsJson(body)
                }
        }.getOrDefault(emptyList())
    }

    private fun parsePlayerJsonToResolvedStream(
        videoId: String,
        playerJson: JSONObject,
        profile: InnerTubeClientProfile,
        preferredHeight: Int,
        existingItem: MediaItem?,
        preferSafeCodec: Boolean = false,
        preferHls: Boolean = false
    ): ResolvedStream? {
        val streaming = playerJson.optJSONObject("streamingData") ?: return null
        val videoDetails = playerJson.optJSONObject("videoDetails")
        val isLive = videoDetails?.optBoolean("isLiveContent", false) == true ||
            videoDetails?.optBoolean("isLive", false) == true ||
            existingItem?.isYouTubeLive == true

        val headers = headersForProfile(profile, videoId)

        val hlsManifestUrl = streaming.optString("hlsManifestUrl", "").trim()
            .takeIf {
                it.isNotBlank() &&
                    !YouTubeFilter.isAdOrTrackingUrl(it) &&
                    !YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(it, bufferSeconds = 60L)
            }

        val adaptiveFormats = streaming.optJSONArray("adaptiveFormats")
        val muxedFormats = streaming.optJSONArray("formats")

        // Verify 16:9 / horizontal dimensions if present in video formats
        var sawAnyDimension = false
        var sawHorizontal = false
        fun checkFormatDimensions(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val fmt = arr.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType", "")
                if (!mime.startsWith("video/", ignoreCase = true)) continue
                val w = fmt.optInt("width", 0)
                val h = fmt.optInt("height", 0)
                if (w > 0 && h > 0) {
                    sawAnyDimension = true
                    if (!YouTubeFilter.isVerticalDimensions(w, h)) {
                        sawHorizontal = true
                    }
                }
            }
        }
        checkFormatDimensions(adaptiveFormats)
        checkFormatDimensions(muxedFormats)
        if (sawAnyDimension && !sawHorizontal) {
            // Reject vertical Short/Reel or vertical Live stream!
            Log.w(TAG, "Rejecting vertical non-16:9 YouTube video $videoId")
            return null
        }

        val bestAudio = selectBestAudioFormat(adaptiveFormats, preferM4a = true)
        val bestAudioUrl = bestAudio?.optString("url", "")?.takeIf {
            it.isNotBlank() &&
                !YouTubeFilter.isAdOrTrackingUrl(it) &&
                !YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(it, bufferSeconds = 60L)
        }.orEmpty()
        val bestAudioMime = bestAudio?.optString("mimeType", "").orEmpty()
        val audioCodecLabel = if (bestAudioMime.contains("mp4a", ignoreCase = true)) "AAC" else "Opus"

        val variantByHeight = linkedMapOf<Int, StreamQualityVariant>()

        // 1. Adaptive video + audio pairs (gives 1080p, 720p, 480p, 360p, 240p, 144p natively in ExoPlayer)
        if (adaptiveFormats != null && bestAudioUrl.isNotBlank()) {
            val videoCandidates = mutableListOf<JSONObject>()
            for (i in 0 until adaptiveFormats.length()) {
                val fmt = adaptiveFormats.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType", "")
                if (!mime.startsWith("video/", ignoreCase = true)) continue
                val url = fmt.optString("url", "")
                if (url.isBlank() ||
                    YouTubeFilter.isAdOrTrackingUrl(url) ||
                    YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(url, bufferSeconds = 60L)
                ) continue
                val w = fmt.optInt("width", 0)
                val h = fmt.optInt("height", 0)
                if (h <= 0 || YouTubeFilter.isVerticalDimensions(w, h)) continue
                videoCandidates += fmt
            }
            val safeFiltered = if (preferSafeCodec) {
                videoCandidates.filter { it.optString("mimeType", "").contains("avc1", true) }
                    .ifEmpty { videoCandidates }
            } else {
                videoCandidates
            }
            val sortedVideos = safeFiltered.sortedWith(
                compareByDescending<JSONObject> {
                    val mime = it.optString("mimeType", "").lowercase()
                    when {
                        mime.contains("avc1") -> 3
                        mime.contains("vp9") -> 2
                        else -> 1
                    }
                }.thenByDescending {
                    if (preferSafeCodec && it.optInt("fps", 30) <= 32) 1 else 0
                }.thenByDescending { it.optInt("bitrate", 0) }
            )
            for (fmt in sortedVideos) {
                val h = fmt.optInt("height", 0)
                if (h <= 0 || variantByHeight.containsKey(h)) continue
                val url = fmt.optString("url", "")
                val mime = fmt.optString("mimeType", "")
                val codec = when {
                    mime.contains("avc1", true) -> "H.264"
                    mime.contains("vp9", true) -> "VP9"
                    mime.contains("av01", true) -> "AV1"
                    else -> "MP4"
                }
                val fps = fmt.optInt("fps", 30)
                val label = if (fps > 45) "${h}p${fps}" else "${h}p"
                variantByHeight[h] = StreamQualityVariant(
                    label = label,
                    heightPx = h,
                    streamUrl = url,
                    headers = headers,
                    trackIndex = variantByHeight.size,
                    audioInfo = audioCodecLabel,
                    codec = codec,
                    audioStreamUrl = bestAudioUrl,
                    audioHeaders = headers,
                    isHls = false
                )
            }
        }

        // 2. Muxed fallback formats (e.g. 360p/720p single stream)
        val muxedBackups = mutableListOf<BackupStreamUrl>()
        if (muxedFormats != null) {
            for (i in 0 until muxedFormats.length()) {
                val fmt = muxedFormats.optJSONObject(i) ?: continue
                val url = fmt.optString("url", "")
                if (url.isBlank() ||
                    YouTubeFilter.isAdOrTrackingUrl(url) ||
                    YouTubeStrategyHealth.isStreamUrlExpiredOrExpiringSoon(url, bufferSeconds = 60L)
                ) continue
                val w = fmt.optInt("width", 0)
                val h = fmt.optInt("height", 0)
                if (h <= 0 || YouTubeFilter.isVerticalDimensions(w, h)) continue
                muxedBackups += BackupStreamUrl(url = url, headers = headers)
                if (!variantByHeight.containsKey(h)) {
                    variantByHeight[h] = StreamQualityVariant(
                        label = "${h}p",
                        heightPx = h,
                        streamUrl = url,
                        headers = headers,
                        trackIndex = variantByHeight.size,
                        audioInfo = "AAC",
                        codec = "MP4",
                        isHls = false
                    )
                }
            }
        }

        val orderedVariants = variantByHeight.values
            .sortedByDescending { it.heightPx }
            .mapIndexed { idx, v -> v.copy(trackIndex = idx) }

        val channelId = videoDetails?.optString("channelId", "").orEmpty()
            .ifBlank { existingItem?.youtubeChannelId.orEmpty() }
        val channelName = videoDetails?.optString("author", "").orEmpty()
            .ifBlank { existingItem?.youtubeChannelName.orEmpty() }

        val lengthSeconds = videoDetails?.optString("lengthSeconds", "0")?.toLongOrNull()
            ?: existingItem?.youtubeDurationSeconds?.toLong()
            ?: existingItem?.durationMinutes?.toLong()?.times(60L)
            ?: 0L
        val isLongVod = !isLive && lengthSeconds >= 2_700L
        val effectivePreferHls = preferHls && !isLongVod

        // For Live 16:9 streams, throttled short-VOD progressive failover, or HLS-only streams, use HLS
        if ((isLive || effectivePreferHls || orderedVariants.isEmpty()) && !hlsManifestUrl.isNullOrBlank()) {
            val hlsVariantList = if (orderedVariants.isNotEmpty()) orderedVariants else listOf(
                StreamQualityVariant(
                    label = if (isLive) "En Vivo Auto" else "Auto HD",
                    heightPx = preferredHeight.takeIf { it > 0 } ?: 720,
                    streamUrl = hlsManifestUrl,
                    headers = headers,
                    trackIndex = 0,
                    isHls = true
                )
            )
            return ResolvedStream(
                url = hlsManifestUrl,
                headers = headers,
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
                youtubeChannelAvatarUrl = existingItem?.youtubeChannelAvatarUrl.orEmpty(),
                isYouTubeLive = isLive
            )
        }

        if (orderedVariants.isEmpty()) return null

        val selectedIndex = pickBestVariantIndex(orderedVariants, preferredHeight)
        val selectedVariant = orderedVariants[selectedIndex]
        val backups = buildList {
            if (!isLongVod && !hlsManifestUrl.isNullOrBlank()) {
                add(BackupStreamUrl(url = hlsManifestUrl, headers = headers))
            }
            addAll(muxedBackups)
            if (isLongVod && !hlsManifestUrl.isNullOrBlank()) {
                add(BackupStreamUrl(url = hlsManifestUrl, headers = headers))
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
            youtubeChannelAvatarUrl = existingItem?.youtubeChannelAvatarUrl.orEmpty(),
            isYouTubeLive = isLive
        )
    }

    private fun pickBestVariantIndex(variants: List<StreamQualityVariant>, preferredHeight: Int): Int {
        if (variants.isEmpty()) return 0
        if (preferredHeight <= 0) return 0
        val exact = variants.indexOfFirst { it.heightPx == preferredHeight }
        if (exact >= 0) return exact
        val atOrBelow = variants.withIndex()
            .filter { it.value.heightPx in 1..preferredHeight }
            .maxByOrNull { it.value.heightPx }
        if (atOrBelow != null) return atOrBelow.index
        return variants.withIndex().minByOrNull { kotlin.math.abs(it.value.heightPx - preferredHeight) }?.index ?: 0
    }

    private fun selectBestAudioFormat(adaptiveFormats: JSONArray?, preferM4a: Boolean): JSONObject? {
        if (adaptiveFormats == null) return null
        val audioFormats = mutableListOf<JSONObject>()
        for (i in 0 until adaptiveFormats.length()) {
            val fmt = adaptiveFormats.optJSONObject(i) ?: continue
            val mime = fmt.optString("mimeType", "")
            if (!mime.startsWith("audio/", ignoreCase = true)) continue
            val url = fmt.optString("url", "")
            if (url.isBlank() || YouTubeFilter.isAdOrTrackingUrl(url)) continue
            audioFormats += fmt
        }
        if (audioFormats.isEmpty()) return null
        val nonDubbed = audioFormats.filter { audioFormatOriginalPriority(it) > 0 }
        val pool = nonDubbed.ifEmpty { audioFormats }
        return pool.sortedWith(
            compareByDescending<JSONObject> { audioFormatOriginalPriority(it) }
                .thenByDescending {
                    val mime = it.optString("mimeType", "").lowercase()
                    when {
                        preferM4a && mime.contains("mp4a") -> 3
                        mime.contains("mp4a") -> 2
                        else -> 1
                    }
                }
                .thenByDescending { it.optInt("bitrate", 0) }
        ).firstOrNull()
    }

    private fun audioFormatOriginalPriority(fmt: JSONObject): Int {
        val url = fmt.optString("url", "")
        val urlLower = url.lowercase()
        val audioTrack = fmt.optJSONObject("audioTrack")
        val trackId = audioTrack?.optString("id", "").orEmpty().lowercase()
        val displayName = audioTrack?.optString("displayName", "").orEmpty().lowercase()
        val xtagsRaw = fmt.optString("xtags", "").ifBlank {
            runCatching { android.net.Uri.parse(url).getQueryParameter("xtags").orEmpty() }.getOrDefault("")
        }
        val xtagsDecoded = runCatching {
            if (xtagsRaw.isBlank()) "" else {
                val bytes = android.util.Base64.decode(
                    xtagsRaw.trim(),
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
                )
                bytes.map { b ->
                    val c = b.toInt() and 0xFF
                    if (c in 32..126) c.toChar() else ' '
                }.joinToString("")
            }
        }.getOrDefault("")
        val xtagsLower = "$xtagsRaw $xtagsDecoded".lowercase()
        val parsedType = runCatching {
            if (xtagsRaw.isBlank()) null
            else org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.extractAudioTrackType(xtagsRaw)
        }.getOrNull()

        val isDubbedOrNonOriginal =
            parsedType == org.schabi.newpipe.extractor.stream.AudioTrackType.DUBBED ||
                parsedType == org.schabi.newpipe.extractor.stream.AudioTrackType.DESCRIPTIVE ||
                parsedType == org.schabi.newpipe.extractor.stream.AudioTrackType.SECONDARY ||
                "dubbed" in displayName ||
                "auto-dub" in displayName ||
                "autodub" in displayName ||
                "doblado" in displayName ||
                "doblaje" in displayName ||
                "audio description" in displayName ||
                "descriptiv" in displayName ||
                "dubbed" in xtagsLower ||
                "descriptive" in xtagsLower ||
                "secondary" in xtagsLower ||
                "acont=dubbed" in urlLower ||
                "acont%3ddubbed" in urlLower ||
                (!("original" in displayName) && (
                    trackId.endsWith(".10") ||
                        trackId.endsWith(".11") ||
                        trackId.endsWith(".2") ||
                        trackId.endsWith(".3")
                    ))

        if (isDubbedOrNonOriginal) return 0

        val isExplicitOriginal =
            parsedType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL ||
                "original" in displayName ||
                "original" in xtagsLower ||
                "acont=original" in urlLower ||
                "acont%3doriginal" in urlLower ||
                trackId.endsWith(".4")

        return if (isExplicitOriginal) 3 else 2
    }

    private fun fetchPlayerJson(
        videoId: String,
        profile: InnerTubeClientProfile,
        visitorData: String = "",
        signatureTimestamp: Int = 0
    ): JSONObject? {
        val body = JSONObject().apply {
            put("context", buildContextJson(profile, visitorData))
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            if (profile.isBrowserClient || signatureTimestamp > 0) {
                put("playbackContext", JSONObject().apply {
                    put("contentPlaybackContext", JSONObject().apply {
                        put("html5Preference", "HTML5_PREF_WANTS")
                        if (signatureTimestamp > 0) {
                            put("signatureTimestamp", signatureTimestamp)
                        }
                    })
                })
            }
        }
        return postInnerTube(
            url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            body = body,
            profile = profile,
            visitorDataOverride = visitorData
        )
    }

    private fun headersForProfile(profile: InnerTubeClientProfile, videoId: String): Map<String, String> {
        return if (profile.isBrowserClient) {
            mapOf(
                "User-Agent" to profile.userAgent,
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/watch?v=$videoId"
            )
        } else {
            mapOf("User-Agent" to profile.userAgent)
        }
    }

    private fun ensureVisitorData(): String {
        val now = System.currentTimeMillis()
        if (cachedVisitorData.isNotBlank() && (now - visitorDataFetchedAtMs) < 30 * 60_000L) {
            return cachedVisitorData
        }
        runCatching {
            val req = Request.Builder()
                .url("https://www.youtube.com/sw.js_data")
                .header("User-Agent", webProfile.userAgent)
                .header("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+667")
                .build()
            okHttp.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    val match = VISITOR_SW_REGEX.find(raw)?.value
                    if (!match.isNullOrBlank()) {
                        cachedVisitorData = match
                        visitorDataFetchedAtMs = now
                    }
                }
            }
        }
        return cachedVisitorData
    }

    private fun fetchWatchPageSession(videoId: String): Pair<String, Int> {
        val existingVisitor = ensureVisitorData()
        var visitor = existingVisitor
        var sts = 0
        runCatching {
            val req = Request.Builder()
                .url("https://www.youtube.com/watch?v=$videoId")
                .header("User-Agent", webProfile.userAgent)
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+667")
                .build()
            okHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val html = resp.body?.string().orEmpty()
                val vMatch = WATCH_VISITOR_REGEX.find(html)?.groupValues?.getOrNull(1)
                if (!vMatch.isNullOrBlank()) {
                    visitor = vMatch
                    cachedVisitorData = vMatch
                    visitorDataFetchedAtMs = System.currentTimeMillis()
                }
                val stsMatch = WATCH_STS_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (stsMatch != null && stsMatch > 0) {
                    sts = stsMatch
                }
            }
        }
        return visitor to sts
    }

    private fun browseChannelTab(
        channelId: String,
        params: String,
        fallbackChannelName: String,
        fallbackHandle: String,
        fallbackAvatar: String,
        forceLiveFlag: Boolean
    ): List<YouTubeVideoItem> {
        val body = JSONObject().apply {
            put("context", buildContextJson(webProfile))
            put("browseId", channelId)
            put("params", params)
        }
        val json = postInnerTube("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false", body, webProfile)
            ?: return emptyList()

        val headerAvatar = extractChannelAvatar(json).ifBlank { fallbackAvatar }
        val headerTitle = extractChannelTitle(json).ifBlank { fallbackChannelName }

        val result = mutableListOf<YouTubeVideoItem>()
        collectChannelGridVideos(
            node = json,
            out = result,
            channelId = channelId,
            channelName = headerTitle,
            channelHandle = fallbackHandle,
            channelAvatar = headerAvatar,
            forceLiveFlag = forceLiveFlag
        )
        return result
    }

    private fun collectChannelGridVideos(
        node: Any?,
        out: MutableList<YouTubeVideoItem>,
        channelId: String,
        channelName: String,
        channelHandle: String,
        channelAvatar: String,
        forceLiveFlag: Boolean
    ) {
        when (node) {
            is JSONObject -> {
                if (node.has("reelItemRenderer") || node.has("shortsLockupViewModel") || node.has("reelShelfRenderer")) {
                    return
                }
                node.optJSONObject("videoRenderer")?.let { vr ->
                    parseVideoRenderer(
                        vr = vr,
                        fallbackChannelId = channelId,
                        fallbackChannelName = channelName,
                        fallbackHandle = channelHandle,
                        fallbackAvatar = channelAvatar,
                        forceLiveFlag = forceLiveFlag
                    )?.let { out += it }
                    return
                }
                node.optJSONObject("gridVideoRenderer")?.let { vr ->
                    parseVideoRenderer(
                        vr = vr,
                        fallbackChannelId = channelId,
                        fallbackChannelName = channelName,
                        fallbackHandle = channelHandle,
                        fallbackAvatar = channelAvatar,
                        forceLiveFlag = forceLiveFlag
                    )?.let { out += it }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key == "reelShelfRenderer" || key == "shortsLockupViewModel") continue
                    collectChannelGridVideos(
                        node.opt(key),
                        out,
                        channelId,
                        channelName,
                        channelHandle,
                        channelAvatar,
                        forceLiveFlag
                    )
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectChannelGridVideos(
                        node.opt(i),
                        out,
                        channelId,
                        channelName,
                        channelHandle,
                        channelAvatar,
                        forceLiveFlag
                    )
                }
            }
        }
    }

    private fun collectVideoRenderersFromSearch(node: Any?, out: MutableList<YouTubeVideoItem>) {
        when (node) {
            is JSONObject -> {
                if (node.has("reelShelfRenderer") ||
                    node.has("reelItemRenderer") ||
                    node.has("shortsLockupViewModel") ||
                    node.has("adSlotRenderer") ||
                    node.has("promotedSparklesWebRenderer") ||
                    node.has("searchPyvRenderer")
                ) {
                    return
                }
                node.optJSONObject("videoRenderer")?.let { vr ->
                    parseVideoRenderer(vr = vr)?.let { out += it }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    collectVideoRenderersFromSearch(node.opt(key), out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectVideoRenderersFromSearch(node.opt(i), out)
                }
            }
        }
    }

    internal fun parseVideoRenderer(
        vr: JSONObject,
        fallbackChannelId: String = "",
        fallbackChannelName: String = "",
        fallbackHandle: String = "",
        fallbackAvatar: String = "",
        forceLiveFlag: Boolean = false
    ): YouTubeVideoItem? {
        val videoId = vr.optString("videoId", "").trim()
        if (videoId.isBlank()) return null

        val title = readTextField(vr.optJSONObject("title"))
        if (title.isBlank()) return null

        val navEndpoint = vr.optJSONObject("navigationEndpoint")
        if (navEndpoint?.has("reelWatchEndpoint") == true) return null
        val navUrl = navEndpoint?.optJSONObject("commandMetadata")
            ?.optJSONObject("webCommandMetadata")
            ?.optString("url", "")
            .orEmpty()

        // Inspect overlays for SHORTS or LIVE
        var overlayStyle = ""
        var overlayText = ""
        val overlays = vr.optJSONArray("thumbnailOverlays")
        if (overlays != null) {
            for (i in 0 until overlays.length()) {
                val timeStatus = overlays.optJSONObject(i)?.optJSONObject("thumbnailOverlayTimeStatusRenderer")
                    ?: continue
                val style = timeStatus.optString("style", "")
                val text = readTextField(timeStatus.optJSONObject("text"))
                if (style.isNotBlank()) overlayStyle = style
                if (text.isNotBlank()) overlayText = text
            }
        }

        // Inspect badges for LIVE / UPCOMING
        var isBadgeLive = false
        var isUpcoming = false
        val badges = vr.optJSONArray("badges")
        if (badges != null) {
            for (i in 0 until badges.length()) {
                val badge = badges.optJSONObject(i)?.optJSONObject("metadataBadgeRenderer") ?: continue
                val bStyle = badge.optString("style", "")
                val bLabel = badge.optString("label", "")
                if (bStyle.contains("LIVE", ignoreCase = true) || bLabel.equals("LIVE", ignoreCase = true) ||
                    bLabel.equals("EN VIVO", ignoreCase = true)
                ) {
                    isBadgeLive = true
                }
            }
        }
        if (vr.has("upcomingEventData")) {
            isUpcoming = true
        }
        val publishedText = readTextField(vr.optJSONObject("publishedTimeText"))
        val lengthText = readTextField(vr.optJSONObject("lengthText")).ifBlank {
            if (overlayStyle.equals("DEFAULT", ignoreCase = true)) overlayText else ""
        }
        val isLive = isBadgeLive ||
            overlayStyle.equals("LIVE", ignoreCase = true) ||
            (forceLiveFlag && lengthText.isBlank() && publishedText.isBlank())
        if (isUpcoming && !isLive) {
            // Skip future unstarted premiere countdowns
            return null
        }

        // Thumbnail & dimension check (reject vertical Shorts/vertical live)
        val thumbs = vr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        var bestThumb = ""
        var thumbW = 0
        var thumbH = 0
        if (thumbs != null && thumbs.length() > 0) {
            val lastThumb = thumbs.optJSONObject(thumbs.length() - 1)
            bestThumb = lastThumb?.optString("url", "").orEmpty()
            thumbW = lastThumb?.optInt("width", 0) ?: 0
            thumbH = lastThumb?.optInt("height", 0) ?: 0
        }
        if (bestThumb.startsWith("//")) bestThumb = "https:$bestThumb"

        if (!YouTubeFilter.isNormal16by9Video(
                videoId = videoId,
                title = title,
                navigationUrl = navUrl,
                overlayStyle = overlayStyle,
                isShortEndpoint = navEndpoint?.has("reelWatchEndpoint") == true,
                thumbnailWidth = thumbW,
                thumbnailHeight = thumbH,
                isLive = isLive
            )
        ) {
            return null
        }

        val durationSec = YouTubeFilter.parseDurationSeconds(lengthText)

        val ownerTextObj = vr.optJSONObject("ownerText") ?: vr.optJSONObject("shortBylineText")
        val parsedChannelName = readTextField(ownerTextObj).ifBlank { fallbackChannelName }
        var parsedChannelId = fallbackChannelId
        var parsedHandle = fallbackHandle
        val ownerBrowse = ownerTextObj?.optJSONArray("runs")?.optJSONObject(0)
            ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        if (ownerBrowse != null) {
            val bId = ownerBrowse.optString("browseId", "")
            if (bId.startsWith("UC")) parsedChannelId = bId
            val canonical = ownerBrowse.optString("canonicalBaseUrl", "")
            if (canonical.startsWith("/@")) parsedHandle = canonical.removePrefix("/")
        }

        var avatarUrl = fallbackAvatar
        val avatarThumbs = vr.optJSONObject("channelThumbnailSupportedRenderers")
            ?.optJSONObject("channelThumbnailWithLinkRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        if (avatarThumbs != null && avatarThumbs.length() > 0) {
            avatarUrl = avatarThumbs.optJSONObject(avatarThumbs.length() - 1)?.optString("url", "").orEmpty()
            if (avatarUrl.startsWith("//")) avatarUrl = "https:$avatarUrl"
        }

        val publishedTimestampMs = if (isLive) {
            System.currentTimeMillis()
        } else {
            YouTubeFilter.parsePublishedTimestampMs(publishedText)
        }
        val viewCountText = readTextField(vr.optJSONObject("shortViewCountText"))
            .ifBlank { readTextField(vr.optJSONObject("viewCountText")) }
        val descSnippet = readTextField(vr.optJSONObject("descriptionSnippet"))
            .ifBlank {
                val snippets = vr.optJSONArray("detailedMetadataSnippets")
                readTextField(snippets?.optJSONObject(0)?.optJSONObject("snippetText"))
            }

        return YouTubeVideoItem(
            videoId = videoId,
            title = title,
            channelId = parsedChannelId,
            channelName = parsedChannelName,
            channelHandle = parsedHandle,
            channelAvatarUrl = avatarUrl,
            thumbnailUrl = bestThumb.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
            durationSeconds = durationSec,
            publishedText = publishedText,
            publishedTimestampMs = publishedTimestampMs,
            viewCountText = viewCountText,
            isLive = isLive,
            description = descSnippet
        )
    }

    private fun fetchChannelRssFallback(sub: YouTubeChannelSubscription): List<YouTubeVideoItem> {
        val channelId = sub.channelId.trim()
        if (channelId.isBlank()) return emptyList()
        val url = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", webProfile.userAgent)
                .build()
            okHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val xml = resp.body?.string().orEmpty()
                parseChannelRssXml(xml, sub)
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseChannelRssXml(xml: String, sub: YouTubeChannelSubscription): List<YouTubeVideoItem> {
        if (xml.isBlank()) return emptyList()
        val items = mutableListOf<YouTubeVideoItem>()
        runCatching {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var eventType = parser.eventType
            var inEntry = false
            var videoId = ""
            var title = ""
            var linkHref = ""
            var published = ""
            var thumbUrl = ""
            var currentTag = ""

            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.orEmpty()
                        if (currentTag == "entry") {
                            inEntry = true
                            videoId = ""
                            title = ""
                            linkHref = ""
                            published = ""
                            thumbUrl = ""
                        } else if (inEntry && currentTag == "link") {
                            linkHref = parser.getAttributeValue(null, "href").orEmpty()
                        } else if (inEntry && currentTag.endsWith("thumbnail")) {
                            thumbUrl = parser.getAttributeValue(null, "url").orEmpty()
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inEntry) {
                            val text = parser.text.orEmpty().trim()
                            when {
                                currentTag.endsWith("videoId") -> videoId += text
                                currentTag == "title" -> title += text
                                currentTag == "published" -> published += text
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "entry" && inEntry) {
                            inEntry = false
                            if (YouTubeFilter.isNormal16by9Video(
                                    videoId = videoId.trim(),
                                    title = title.trim(),
                                    navigationUrl = linkHref
                                )
                            ) {
                                val cleanPublished = published.trim()
                                val dateShort = cleanPublished.take(10)
                                val isoTsMs = YouTubeFilter.parseIsoTimestampMs(cleanPublished)
                                    .takeIf { it > 0L }
                                    ?: YouTubeFilter.parsePublishedTimestampMs(cleanPublished)
                                items += YouTubeVideoItem(
                                    videoId = videoId.trim(),
                                    title = title.trim(),
                                    channelId = sub.channelId,
                                    channelName = sub.name,
                                    channelHandle = sub.normalizedHandle,
                                    channelAvatarUrl = sub.avatarUrl,
                                    thumbnailUrl = thumbUrl.ifBlank { "https://i.ytimg.com/vi/${videoId.trim()}/hqdefault.jpg" },
                                    publishedText = dateShort,
                                    publishedTimestampMs = isoTsMs
                                )
                            }
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        }
        return items
    }

    private fun resolveBrowseIdViaInnerTube(youtubeUrl: String): String? {
        val body = JSONObject().apply {
            put("context", buildContextJson(webProfile))
            put("url", youtubeUrl)
        }
        val json = postInnerTube("https://www.youtube.com/youtubei/v1/navigation/resolve_url?prettyPrint=false", body, webProfile)
            ?: return null
        val browseId = json.optJSONObject("endpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId", "")
            ?.trim()
        return browseId?.takeIf { it.startsWith("UC") }
    }

    private data class HtmlChannelMeta(
        val channelId: String,
        val name: String,
        val avatarUrl: String
    )

    private fun fetchChannelPageMeta(url: String): HtmlChannelMeta? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", webProfile.userAgent)
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+667")
                .build()
            okHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string().orEmpty()
                val channelId = EXTERNAL_ID_REGEX
                    .find(html)?.groupValues?.getOrNull(1)
                    ?: CHANNEL_ID_REGEX
                        .find(html)?.groupValues?.getOrNull(1)
                    ?: ""
                val ogTitle = OG_TITLE_REGEX
                    .find(html)?.groupValues?.getOrNull(1).orEmpty()
                val ogImage = OG_IMAGE_REGEX
                    .find(html)?.groupValues?.getOrNull(1).orEmpty()
                if (channelId.isBlank() && ogImage.isBlank()) return@use null
                HtmlChannelMeta(
                    channelId = channelId,
                    name = ogTitle.replace("&amp;", "&").replace("&#39;", "'"),
                    avatarUrl = ogImage
                )
            }
        }.getOrNull()
    }

    private fun extractChannelAvatar(browseJson: JSONObject): String {
        val header = browseJson.optJSONObject("header") ?: return ""
        val c4Thumbs = header.optJSONObject("c4TabbedHeaderRenderer")
            ?.optJSONObject("avatar")
            ?.optJSONArray("thumbnails")
        if (c4Thumbs != null && c4Thumbs.length() > 0) {
            return c4Thumbs.optJSONObject(c4Thumbs.length() - 1)?.optString("url", "").orEmpty()
        }
        val pageAvatar = header.optJSONObject("pageHeaderRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("pageHeaderViewModel")
            ?.optJSONObject("image")
            ?.optJSONObject("decoratedAvatarViewModel")
            ?.optJSONObject("avatar")
            ?.optJSONObject("avatarViewModel")
            ?.optJSONObject("image")
            ?.optJSONArray("sources")
        if (pageAvatar != null && pageAvatar.length() > 0) {
            return pageAvatar.optJSONObject(pageAvatar.length() - 1)?.optString("url", "").orEmpty()
        }
        return ""
    }

    private fun extractChannelTitle(browseJson: JSONObject): String {
        val header = browseJson.optJSONObject("header") ?: return ""
        header.optJSONObject("c4TabbedHeaderRenderer")
            ?.optString("title", "")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        header.optJSONObject("pageHeaderRenderer")
            ?.optString("pageTitle", "")
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return ""
    }

    private fun postInnerTube(
        url: String,
        body: JSONObject,
        profile: InnerTubeClientProfile,
        visitorDataOverride: String = ""
    ): JSONObject? {
        for (attempt in 0..1) {
            val result = runCatching {
                val visitor = if (attempt == 0) {
                    visitorDataOverride.ifBlank { cachedVisitorData }
                } else {
                    cachedVisitorData = ""
                    ensureVisitorData()
                }
                val bodyToSend = if (attempt == 0) {
                    body
                } else {
                    JSONObject(body.toString()).apply {
                        put("context", buildContextJson(profile, visitor))
                    }
                }
                val originBase = if (profile.name == YouTubeStrategyHealth.STRATEGY_MWEB) {
                    "https://m.youtube.com"
                } else {
                    "https://www.youtube.com"
                }
                val reqBuilder = Request.Builder()
                    .url(url)
                    .post(bodyToSend.toString().toRequestBody(jsonMediaType))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", profile.userAgent)
                    .header("X-YouTube-Client-Name", profile.clientNameHeaderId)
                    .header("X-YouTube-Client-Version", profile.clientVersion)
                if (profile.isBrowserClient) {
                    reqBuilder.header("Origin", originBase)
                    reqBuilder.header("Referer", "$originBase/")
                }
                if (visitor.isNotBlank()) {
                    reqBuilder.header("X-Goog-Visitor-Id", visitor)
                }
                okHttp.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        if (attempt == 0 && (resp.code == 403 || resp.code == 429 || resp.code in 500..599)) {
                            return@use RetrySignal
                        }
                        return@use null
                    }
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isBlank()) null else JSONObject(raw).also { json ->
                        val respVisitor = json.optJSONObject("responseContext")?.optString("visitorData", "").orEmpty()
                        if (respVisitor.isNotBlank() && cachedVisitorData.isBlank()) {
                            cachedVisitorData = respVisitor
                            visitorDataFetchedAtMs = System.currentTimeMillis()
                        }
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "InnerTube request failed ($url, attempt=$attempt): ${e.message}")
            }.getOrNull()

            if (result === RetrySignal) {
                runCatching { Thread.sleep(240L) }
                continue
            }
            if (result != null) return result as JSONObject
            if (attempt == 0) {
                runCatching { Thread.sleep(200L) }
            }
        }
        return null
    }

    private object RetrySignal

    private fun buildContextJson(
        profile: InnerTubeClientProfile,
        visitorDataOverride: String = ""
    ): JSONObject {
        val visitor = visitorDataOverride.ifBlank { cachedVisitorData }
        val clientObj = JSONObject().apply {
            put("clientName", profile.clientName)
            put("clientVersion", profile.clientVersion)
            put("hl", "es")
            put("gl", "US")
            if (visitor.isNotBlank()) {
                put("visitorData", visitor)
            }
            profile.extraClientFields.forEach { (k, v) -> put(k, v) }
        }
        return JSONObject().apply {
            put("client", clientObj)
            if (profile.name == "WEB_EMBEDDED_PLAYER" || profile.name == "TVHTML5_SIMPLY_EMBEDDED_PLAYER") {
                put("thirdParty", JSONObject().apply {
                    put("embedUrl", "https://www.youtube.com/")
                })
            }
        }
    }

    private fun readTextField(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "").trim()
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
        }
        return sb.toString().trim()
    }

    companion object {
        private const val TAG = "YouTubeInnerTube"
        private val VISITOR_SW_REGEX = Regex("""Cg[a-zA-Z0-9_%-]{10,}""")
        private val WATCH_VISITOR_REGEX = Regex(""""visitorData"\s*:\s*"([^"]+)"""")
        private val WATCH_STS_REGEX = Regex(""""STS"\s*:\s*(\d{4,6})""")
        private val EXTERNAL_ID_REGEX = Regex("\"externalId\"\\s*:\\s*\"(UC[a-zA-Z0-9_-]{18,})\"")
        private val CHANNEL_ID_REGEX = Regex("\"channelId\"\\s*:\\s*\"(UC[a-zA-Z0-9_-]{18,})\"")
        private val OG_TITLE_REGEX = Regex("<meta\\s+property=\"og:title\"\\s+content=\"([^\"]+)\"")
        private val OG_IMAGE_REGEX = Regex("<meta\\s+property=\"og:image\"\\s+content=\"([^\"]+)\"")
    }
}
