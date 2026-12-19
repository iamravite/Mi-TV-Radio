package cu.mitvplus.raat.data

import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.youtube.YouTubeChannelSubscription
import cu.mitvplus.raat.data.youtube.YouTubeVideoItem
import cu.mitvplus.raat.util.CubaTimeUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * 24-hour disk cache (resetting daily at 12:00 AM midnight) for VOD tab freshness,
 * YouTube feed, Live TV categories/channels, and M3U playlists.
 * Stores metadata JSON only — never keeps any network socket or stream connection open.
 */
object CatalogDiskCache {

    const val CACHE_TTL_12H_MS: Long = 12L * 60L * 60L * 1000L
    const val CACHE_TTL_24H_MS: Long = 24L * 60L * 60L * 1000L
    private const val MIN_TV_FREE_BYTES: Long = 160L * 1024L * 1024L

    private const val VOD_META_FILE = "vod_tab_cache_meta_v3.json"
    private const val VOD_BY_TAB_FILE = "remote_catalog_by_tab_v3.json"
    private const val LIVE_PORTAL_FILE = "live_portal_cache.json"
    private const val M3U_CACHE_FILE = "m3u_channels_cache.json"
    private const val YOUTUBE_FEED_CACHE_FILE = "youtube_feed_cache_v1.json"

    data class YouTubeFeedCacheSnapshot(
        val savedAtMs: Long = 0L,
        val videos: List<YouTubeVideoItem> = emptyList()
    )

    data class LiveCategoryCacheEntry(
        val savedAtMs: Long,
        val channels: List<LiveChannel>
    )

    data class LivePortalCacheSnapshot(
        val categoriesSavedAtMs: Long = 0L,
        val categories: List<LiveCategoryInfo> = emptyList(),
        val channelsByCatId: Map<String, LiveCategoryCacheEntry> = emptyMap()
    )

    data class M3uCacheSnapshot(
        val savedAtMs: Long = 0L,
        val sourceSignature: String = "",
        val channels: List<LiveChannel> = emptyList()
    )

    fun startOfCurrentDayMidnightMs(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance(CubaTimeUtils.CUBA_TIMEZONE, Locale.US).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun isFresh(
        savedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = CACHE_TTL_24H_MS
    ): Boolean {
        if (savedAtMs <= 0L || nowMs < savedAtMs) return false
        if (ttlMs == CACHE_TTL_24H_MS) {
            return savedAtMs >= startOfCurrentDayMidnightMs(nowMs) &&
                (nowMs - savedAtMs) < CACHE_TTL_24H_MS
        }
        return (nowMs - savedAtMs) < ttlMs
    }

    private fun hasSafeDiskSpace(dir: File): Boolean {
        if (BuildConfig.IS_MOBILE) return true
        return runCatching { dir.usableSpace >= MIN_TV_FREE_BYTES }.getOrDefault(true)
    }

    // ---- VOD per-tab 24h midnight-aligned freshness ----

    fun readVodTabTimestamps(filesDir: File): Map<String, Long> {
        return runCatching {
            val file = File(filesDir, VOD_META_FILE)
            if (!file.exists()) return@runCatching emptyMap()
            val obj = JSONObject(file.readText())
            val out = mutableMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val ts = obj.optLong(key, 0L)
                if (ts > 0L) out[key] = ts
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun isVodTabFresh(
        filesDir: File,
        tab: HomeTab,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val ts = readVodTabTimestamps(filesDir)[tab.name] ?: 0L
        return isFresh(ts, nowMs)
    }

    fun markVodTabUpdated(
        filesDir: File,
        tab: HomeTab,
        nowMs: Long = System.currentTimeMillis()
    ) {
        runCatching {
            if (!hasSafeDiskSpace(filesDir)) return@runCatching
            val current = readVodTabTimestamps(filesDir).toMutableMap()
            current[tab.name] = nowMs
            val obj = JSONObject()
            for ((k, v) in current) {
                obj.put(k, v)
            }
            File(filesDir, VOD_META_FILE).writeText(obj.toString())
        }
    }

    fun readVodTabCatalogs(filesDir: File): Map<HomeTab, List<cu.mitvplus.raat.data.model.MediaItem>> {
        return runCatching {
            val file = File(filesDir, VOD_BY_TAB_FILE)
            if (!file.exists()) return@runCatching emptyMap()
            val obj = JSONObject(file.readText())
            val out = linkedMapOf<HomeTab, List<cu.mitvplus.raat.data.model.MediaItem>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val tab = runCatching { HomeTab.valueOf(key) }.getOrNull() ?: continue
                if (tab == HomeTab.LIVE) continue
                val arr = obj.optJSONArray(key) ?: continue
                val parsed = M3uAndCatalogParser.parseCatalogCacheJson(arr.toString())
                if (parsed.isNotEmpty()) {
                    out[tab] = parsed
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun writeVodTabCatalog(
        filesDir: File,
        tab: HomeTab,
        items: List<cu.mitvplus.raat.data.model.MediaItem>
    ) {
        if (tab == HomeTab.LIVE || items.isEmpty()) return
        runCatching {
            val file = File(filesDir, VOD_BY_TAB_FILE)
            if (!hasSafeDiskSpace(filesDir)) {
                if (file.exists() && !BuildConfig.IS_MOBILE) file.delete()
                return@runCatching
            }
            val current = readVodTabCatalogs(filesDir).toMutableMap()
            current[tab] = items.filter { it.isPortal || it.isExternalVod }.ifEmpty { items }
            val root = JSONObject()
            for ((k, list) in current) {
                root.put(k.name, JSONArray(M3uAndCatalogParser.serializeCatalogCacheJson(list)))
            }
            file.writeText(root.toString())
        }
    }

    /**
     * Retains a balanced quota across all VOD tabs (reserving slots for KIDS, ANIME, NOVELAS,
     * and FEATURED first) before filling remaining capacity, preventing large MOVIES/SERIES syncs
     * from evicting smaller categories on disk.
     */
    fun selectBalancedVodCacheItems(
        items: List<cu.mitvplus.raat.data.model.MediaItem>,
        maxItems: Int = Int.MAX_VALUE
    ): List<cu.mitvplus.raat.data.model.MediaItem> {
        if (items.size <= maxItems || maxItems <= 0) return items.take(maxItems.coerceAtLeast(0))
        val vodTabs = listOf(
            HomeTab.KIDS,
            HomeTab.ANIME,
            HomeTab.NOVELAS,
            HomeTab.FEATURED,
            HomeTab.MOVIES,
            HomeTab.SERIES
        )
        val perTabQuota = (maxItems / vodTabs.size).coerceAtLeast(1)
        val selected = ArrayList<cu.mitvplus.raat.data.model.MediaItem>(maxItems)
        val selectedIds = HashSet<String>(maxItems)

        for (tab in vodTabs) {
            var count = 0
            for (item in items) {
                if (count >= perTabQuota || selected.size >= maxItems) break
                if (tab in item.sections && selectedIds.add(item.id)) {
                    selected += item
                    count++
                }
            }
        }
        if (selected.size < maxItems) {
            for (item in items) {
                if (selected.size >= maxItems) break
                if (selectedIds.add(item.id)) {
                    selected += item
                }
            }
        }
        return selected
    }

    // ---- Live TV categories + channels 24h cache ----

    fun readLivePortalCache(filesDir: File): LivePortalCacheSnapshot {
        return runCatching {
            val file = File(filesDir, LIVE_PORTAL_FILE)
            if (!file.exists()) return@runCatching LivePortalCacheSnapshot()
            parseLivePortalCacheJson(file.readText())
        }.getOrDefault(LivePortalCacheSnapshot())
    }

    fun writeLivePortalCategories(
        filesDir: File,
        categories: List<LiveCategoryInfo>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (categories.isEmpty()) return
        runCatching {
            if (!hasSafeDiskSpace(filesDir)) return@runCatching
            val current = readLivePortalCache(filesDir)
            val updated = current.copy(
                categoriesSavedAtMs = nowMs,
                categories = categories
            )
            File(filesDir, LIVE_PORTAL_FILE).writeText(serializeLivePortalCacheJson(updated))
        }
    }

    fun writeLiveCategoryChannels(
        filesDir: File,
        catId: String,
        channels: List<LiveChannel>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (catId.isBlank() || channels.isEmpty()) return
        runCatching {
            val file = File(filesDir, LIVE_PORTAL_FILE)
            if (!hasSafeDiskSpace(filesDir)) {
                if (file.exists() && !BuildConfig.IS_MOBILE) file.delete()
                return@runCatching
            }
            val current = readLivePortalCache(filesDir)
            val updatedMap = current.channelsByCatId.toMutableMap()
            updatedMap[catId] = LiveCategoryCacheEntry(savedAtMs = nowMs, channels = channels)
            val updated = current.copy(channelsByCatId = updatedMap)
            file.writeText(serializeLivePortalCacheJson(updated))
        }
    }

    internal fun serializeLivePortalCacheJson(snapshot: LivePortalCacheSnapshot): String {
        val root = JSONObject()
        root.put("categoriesSavedAtMs", snapshot.categoriesSavedAtMs)
        val catsArr = JSONArray()
        for (cat in snapshot.categories) {
            val obj = JSONObject()
            obj.put("id", cat.id)
            obj.put("name", cat.name)
            obj.put("code", cat.code)
            obj.put("isDirectvEspn", cat.isDirectvEspn)
            obj.put("isAddon", cat.isAddon)
            catsArr.put(obj)
        }
        root.put("categories", catsArr)

        val byCatObj = JSONObject()
        for ((catId, entry) in snapshot.channelsByCatId) {
            val entryObj = JSONObject()
            entryObj.put("savedAtMs", entry.savedAtMs)
            entryObj.put("channels", serializeChannelsArray(entry.channels))
            byCatObj.put(catId, entryObj)
        }
        root.put("channelsByCatId", byCatObj)
        return root.toString()
    }

    internal fun parseLivePortalCacheJson(raw: String): LivePortalCacheSnapshot {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return LivePortalCacheSnapshot()
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return LivePortalCacheSnapshot()
        val catSavedAt = root.optLong("categoriesSavedAtMs", 0L)
        val catsArr = root.optJSONArray("categories")
        val categories = buildList {
            if (catsArr != null) {
                for (i in 0 until catsArr.length()) {
                    val obj = catsArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val name = obj.optString("name", "").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    if (id == "76208" || M3uAndCatalogParser.isProhibitedAdultText(name)) continue
                    add(
                        LiveCategoryInfo(
                            id = id,
                            name = name,
                            code = obj.optString("code", ""),
                            isDirectvEspn = obj.optBoolean("isDirectvEspn", false),
                            isAddon = obj.optBoolean("isAddon", false)
                        )
                    )
                }
            }
        }
        val byCatMap = linkedMapOf<String, LiveCategoryCacheEntry>()
        val byCatObj = root.optJSONObject("channelsByCatId")
        if (byCatObj != null) {
            val keys = byCatObj.keys()
            while (keys.hasNext()) {
                val catId = keys.next()
                val entryObj = byCatObj.optJSONObject(catId) ?: continue
                val savedAt = entryObj.optLong("savedAtMs", 0L)
                val chArr = entryObj.optJSONArray("channels") ?: continue
                val channels = parseChannelsArray(chArr)
                if (channels.isNotEmpty() && savedAt > 0L) {
                    byCatMap[catId] = LiveCategoryCacheEntry(savedAtMs = savedAt, channels = channels)
                }
            }
        }
        return LivePortalCacheSnapshot(
            categoriesSavedAtMs = catSavedAt,
            categories = categories,
            channelsByCatId = byCatMap
        )
    }

    // ---- M3U playlists 24h cache ----

    fun computeM3uSignature(sources: List<M3uAddonSource>): String {
        return sources
            .filter { it.isEnabled }
            .sortedBy { it.id }
            .joinToString(";") { "${it.id}|${it.url.trim()}" }
    }

    fun readM3uCache(filesDir: File): M3uCacheSnapshot {
        return runCatching {
            val file = File(filesDir, M3U_CACHE_FILE)
            if (!file.exists()) return@runCatching M3uCacheSnapshot()
            parseM3uCacheJson(file.readText())
        }.getOrDefault(M3uCacheSnapshot())
    }

    fun writeM3uCache(
        filesDir: File,
        sources: List<M3uAddonSource>,
        channels: List<LiveChannel>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        runCatching {
            val file = File(filesDir, M3U_CACHE_FILE)
            val sig = computeM3uSignature(sources)
            if (sig.isBlank() || channels.isEmpty()) {
                if (file.exists()) file.delete()
                return@runCatching
            }
            if (!hasSafeDiskSpace(filesDir)) return@runCatching
            val root = JSONObject()
            root.put("savedAtMs", nowMs)
            root.put("sourceSignature", sig)
            root.put("channels", serializeChannelsArray(channels))
            file.writeText(root.toString())
        }
    }

    internal fun parseM3uCacheJson(raw: String): M3uCacheSnapshot {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return M3uCacheSnapshot()
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return M3uCacheSnapshot()
        val savedAt = root.optLong("savedAtMs", 0L)
        val sig = root.optString("sourceSignature", "")
        val chArr = root.optJSONArray("channels") ?: return M3uCacheSnapshot()
        return M3uCacheSnapshot(
            savedAtMs = savedAt,
            sourceSignature = sig,
            channels = parseChannelsArray(chArr)
        )
    }

    private fun serializeChannelsArray(channels: List<LiveChannel>): JSONArray {
        val arr = JSONArray()
        for (ch in channels) {
            if (ch.isAdult || M3uAndCatalogParser.isProhibitedAdultEntry(ch.name, ch.category)) continue
            val obj = JSONObject()
            obj.put("id", ch.id)
            obj.put("number", ch.number)
            obj.put("name", ch.name)
            obj.put("category", ch.category)
            obj.put("logoUrl", ch.logoUrl)
            obj.put("streamUrl", ch.streamUrl)
            obj.put("is247", ch.is247)
            obj.put("sourceId", ch.sourceId)
            obj.put("channelCode", ch.channelCode)
            obj.put("isPortal", ch.isPortal)
            obj.put("isSportsBridge", ch.isSportsBridge)
            if (ch.httpHeaders.isNotEmpty()) {
                val headersObj = JSONObject()
                for ((k, v) in ch.httpHeaders) {
                    headersObj.put(k, v)
                }
                obj.put("httpHeaders", headersObj)
            }
            if (ch.qualityVariants.isNotEmpty()) {
                val qArr = JSONArray()
                for (q in ch.qualityVariants) {
                    val qObj = JSONObject()
                    qObj.put("label", q.label)
                    qObj.put("heightPx", q.heightPx)
                    qObj.put("streamUrl", q.streamUrl)
                    qObj.put("trackIndex", q.trackIndex)
                    qObj.put("audioInfo", q.audioInfo)
                    qObj.put("codec", q.codec)
                    qArr.put(qObj)
                }
                obj.put("qualityVariants", qArr)
            }
            arr.put(obj)
        }
        return arr
    }

    private fun parseChannelsArray(arr: JSONArray): List<LiveChannel> {
        val list = ArrayList<LiveChannel>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            val category = obj.optString("category", "General").trim()
            val streamUrl = obj.optString("streamUrl", "").trim()
            if (id.isEmpty() || name.isEmpty() || streamUrl.isEmpty()) continue
            if (M3uAndCatalogParser.isProhibitedAdultEntry(name, category)) continue

            val headersMap = linkedMapOf<String, String>()
            val headersObj = obj.optJSONObject("httpHeaders")
            if (headersObj != null) {
                val keys = headersObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val valStr = headersObj.optString(key, "")
                    if (valStr.isNotEmpty()) headersMap[key] = valStr
                }
            }

            val variants = mutableListOf<StreamQualityVariant>()
            val qArr = obj.optJSONArray("qualityVariants")
            if (qArr != null) {
                for (qIdx in 0 until qArr.length()) {
                    val qObj = qArr.optJSONObject(qIdx) ?: continue
                    val qUrl = qObj.optString("streamUrl", "").trim()
                    if (qUrl.isEmpty()) continue
                    variants += StreamQualityVariant(
                        label = qObj.optString("label", "HD"),
                        heightPx = qObj.optInt("heightPx", 0),
                        streamUrl = qUrl,
                        trackIndex = qObj.optInt("trackIndex", -1),
                        audioInfo = qObj.optString("audioInfo", ""),
                        codec = qObj.optString("codec", "")
                    )
                }
            }

            list += LiveChannel(
                id = id,
                number = obj.optInt("number", i + 1),
                name = name,
                category = category,
                logoUrl = obj.optString("logoUrl", ""),
                streamUrl = streamUrl,
                is247 = obj.optBoolean("is247", false),
                sourceId = obj.optString("sourceId", "portal"),
                isAdult = false,
                qualityVariants = variants,
                channelCode = obj.optString("channelCode", ""),
                isPortal = obj.optBoolean("isPortal", false),
                isSportsBridge = obj.optBoolean("isSportsBridge", false),
                httpHeaders = headersMap
            )
        }
        return list
    }

    // ---- YouTube subscribed feed metadata cache (never cleared on exit) ----

    fun readYouTubeFeedCache(filesDir: File): YouTubeFeedCacheSnapshot {
        return runCatching {
            val file = File(filesDir, YOUTUBE_FEED_CACHE_FILE)
            if (!file.exists()) return@runCatching YouTubeFeedCacheSnapshot()
            parseYouTubeFeedCacheJson(file.readText())
        }.getOrDefault(YouTubeFeedCacheSnapshot())
    }

    fun writeYouTubeFeedCache(
        filesDir: File,
        videos: List<YouTubeVideoItem>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (videos.isEmpty()) return
        runCatching {
            val file = File(filesDir, YOUTUBE_FEED_CACHE_FILE)
            if (!hasSafeDiskSpace(filesDir)) return@runCatching
            val root = JSONObject()
            root.put("savedAtMs", nowMs)
            root.put("videos", serializeYouTubeVideosArray(videos.take(120)))
            file.writeText(root.toString())
        }
    }

    fun filterYouTubeVideosForSubscriptions(
        videos: List<YouTubeVideoItem>,
        subscriptions: List<YouTubeChannelSubscription>
    ): List<YouTubeVideoItem> {
        if (videos.isEmpty() || subscriptions.isEmpty()) return emptyList()
        return videos.filter { video ->
            subscriptions.any { sub ->
                sub.matches(video.channelId, video.channelHandle, video.channelName) ||
                    (sub.name.isNotBlank() && sub.name.trim().equals(video.channelName.trim(), ignoreCase = true))
            }
        }
    }

    internal fun serializeYouTubeVideosArray(videos: List<YouTubeVideoItem>): JSONArray {
        val arr = JSONArray()
        for (v in videos) {
            if (v.videoId.isBlank() || v.title.isBlank()) continue
            val obj = JSONObject()
            obj.put("videoId", v.videoId)
            obj.put("title", v.title)
            obj.put("channelId", v.channelId)
            obj.put("channelName", v.channelName)
            obj.put("channelHandle", v.channelHandle)
            obj.put("channelAvatarUrl", v.channelAvatarUrl)
            obj.put("thumbnailUrl", v.thumbnailUrl)
            obj.put("durationSeconds", v.durationSeconds)
            obj.put("publishedText", v.publishedText)
            obj.put("publishedTimestampMs", v.publishedTimestampMs)
            obj.put("viewCountText", v.viewCountText)
            obj.put("isLive", v.isLive)
            obj.put("description", v.description)
            obj.put("relevanceScore", v.relevanceScore)
            arr.put(obj)
        }
        return arr
    }

    internal fun parseYouTubeFeedCacheJson(raw: String): YouTubeFeedCacheSnapshot {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return YouTubeFeedCacheSnapshot()
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return YouTubeFeedCacheSnapshot()
        val savedAt = root.optLong("savedAtMs", 0L)
        val arr = root.optJSONArray("videos") ?: return YouTubeFeedCacheSnapshot()
        val list = ArrayList<YouTubeVideoItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val videoId = obj.optString("videoId", "").trim()
            val title = obj.optString("title", "").trim()
            if (videoId.isEmpty() || title.isEmpty()) continue
            list += YouTubeVideoItem(
                videoId = videoId,
                title = title,
                channelId = obj.optString("channelId", "").trim(),
                channelName = obj.optString("channelName", "").trim(),
                channelHandle = obj.optString("channelHandle", "").trim(),
                channelAvatarUrl = obj.optString("channelAvatarUrl", "").trim(),
                thumbnailUrl = obj.optString("thumbnailUrl", "").trim(),
                durationSeconds = obj.optInt("durationSeconds", 0),
                publishedText = obj.optString("publishedText", "").trim(),
                publishedTimestampMs = obj.optLong("publishedTimestampMs", 0L),
                viewCountText = obj.optString("viewCountText", "").trim(),
                isLive = obj.optBoolean("isLive", false),
                description = obj.optString("description", ""),
                relevanceScore = obj.optInt("relevanceScore", 0)
            )
        }
        return YouTubeFeedCacheSnapshot(savedAtMs = savedAt, videos = list)
    }
}
