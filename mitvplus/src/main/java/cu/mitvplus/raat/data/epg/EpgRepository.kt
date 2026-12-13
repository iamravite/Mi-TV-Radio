package cu.mitvplus.raat.data.epg

import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Multi-source XMLTV EPG repository with:
 * - Country & feed-variant disambiguation (via [EpgChannelMatcher]).
 * - Multiple fallback sources per country so missing/down guides automatically roll to backup guides.
 * - Persistent 1-week (or max source horizon) disk cache (`epg_cache_v1.json`) to eliminate redundant requests.
 * - Strict bandwidth policy:
 *   1. Background preload (`syncFavoriteChannelsWhileWatchingVod`) ONLY targets [favoriteChannelIds] and
 *      ONLY executes while [shouldContinue] returns true (during VOD playback).
 *   2. Non-favorite channels load on-demand ONLY when opened via [loadSingleChannelOnDemand].
 */
class EpgRepository(
    private val cacheRootDir: File,
    httpClient: OkHttpClient = DnsXResolver.portalOkHttpClient(),
    private val customSources: List<EpgSourceSpec>? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val client: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(8_000, TimeUnit.MILLISECONDS)
        .readTimeout(20_000, TimeUnit.MILLISECONDS)
        .build()

    private val diskMutex = Mutex()
    private val guidesMap = ConcurrentHashMap<String, ChannelEpgGuide>()

    @Volatile
    private var loadedFromDisk = false

    companion object {
        private const val CACHE_FILE_NAME = "epg_cache_v1.json"

        val defaultSourcesByCountry: Map<String, List<EpgSourceSpec>> = mapOf(
            "es" to listOf(
                EpgSourceSpec("epgshare_es1", "https://epgshare01.online/epgshare01/epg_ripper_ES1.xml.gz", "es", "Europe/Madrid", priority = 1),
                EpgSourceSpec("openepg_es1", "https://www.open-epg.com/files/spain1.xml.gz", "es", "Europe/Madrid", priority = 2),
                EpgSourceSpec("openepg_es2", "https://www.open-epg.com/files/spain2.xml.gz", "es", "Europe/Madrid", priority = 3)
            ),
            "us" to listOf(
                EpgSourceSpec("epgshare_us1", "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz", "us", "America/New_York", priority = 1),
                EpgSourceSpec("epgshare_us2", "https://epgshare01.online/epgshare01/epg_ripper_US2.xml.gz", "us", "America/New_York", priority = 2),
                EpgSourceSpec("openepg_us1", "https://www.open-epg.com/files/unitedstates1.xml.gz", "us", "America/New_York", priority = 3),
                EpgSourceSpec("openepg_us4", "https://www.open-epg.com/files/unitedstates4.xml.gz", "us", "America/New_York", priority = 4),
                EpgSourceSpec("epgshare_us_locals", "https://epgshare01.online/epgshare01/epg_ripper_US_LOCALS1.xml.gz", "us", "America/New_York", priority = 5)
            ),
            "mx" to listOf(
                EpgSourceSpec("epgshare_mx1", "https://epgshare01.online/epgshare01/epg_ripper_MX1.xml.gz", "mx", "America/Mexico_City", priority = 1),
                EpgSourceSpec("openepg_mx1", "https://www.open-epg.com/files/mexico1.xml.gz", "mx", "America/Mexico_City", priority = 2)
            ),
            "co" to listOf(
                EpgSourceSpec("epgshare_co1", "https://epgshare01.online/epgshare01/epg_ripper_CO1.xml.gz", "co", "America/Bogota", priority = 1),
                EpgSourceSpec("openepg_co1", "https://www.open-epg.com/files/colombia1.xml.gz", "co", "America/Bogota", priority = 2)
            ),
            "ar" to listOf(
                EpgSourceSpec("epgshare_ar1", "https://epgshare01.online/epgshare01/epg_ripper_AR1.xml.gz", "ar", "America/Argentina/Buenos_Aires", priority = 1),
                EpgSourceSpec("openepg_ar1", "https://www.open-epg.com/files/argentina1.xml.gz", "ar", "America/Argentina/Buenos_Aires", priority = 2)
            ),
            "cl" to listOf(
                EpgSourceSpec("epgshare_cl1", "https://epgshare01.online/epgshare01/epg_ripper_CL1.xml.gz", "cl", "America/Santiago", priority = 1),
                EpgSourceSpec("openepg_cl1", "https://www.open-epg.com/files/chile1.xml.gz", "cl", "America/Santiago", priority = 2)
            ),
            "pe" to listOf(
                EpgSourceSpec("epgshare_pe1", "https://epgshare01.online/epgshare01/epg_ripper_PE1.xml.gz", "pe", "America/Lima", priority = 1),
                EpgSourceSpec("openepg_pe1", "https://www.open-epg.com/files/peru1.xml.gz", "pe", "America/Lima", priority = 2)
            ),
            "ve" to listOf(
                EpgSourceSpec("epgshare_ve1", "https://epgshare01.online/epgshare01/epg_ripper_VE1.xml.gz", "ve", "America/Caracas", priority = 1),
                EpgSourceSpec("openepg_ve1", "https://www.open-epg.com/files/venezuela1.xml.gz", "ve", "America/Caracas", priority = 2)
            ),
            "pr" to listOf(
                EpgSourceSpec("epgshare_pr1", "https://epgshare01.online/epgshare01/epg_ripper_PR1.xml.gz", "pr", "America/Puerto_Rico", priority = 1),
                EpgSourceSpec("epgshare_us1_pr", "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz", "us", "America/New_York", priority = 2)
            ),
            "do" to listOf(
                EpgSourceSpec("epgshare_do1", "https://epgshare01.online/epgshare01/epg_ripper_DO1.xml.gz", "do", "America/Santo_Domingo", priority = 1),
                EpgSourceSpec("openepg_do1", "https://www.open-epg.com/files/dominicanrepublic1.xml.gz", "do", "America/Santo_Domingo", priority = 2)
            ),
            "ec" to listOf(
                EpgSourceSpec("epgshare_ec1", "https://epgshare01.online/epgshare01/epg_ripper_EC1.xml.gz", "ec", "America/Guayaquil", priority = 1),
                EpgSourceSpec("openepg_ec1", "https://www.open-epg.com/files/ecuador1.xml.gz", "ec", "America/Guayaquil", priority = 2)
            ),
            "uy" to listOf(
                EpgSourceSpec("epgshare_uy1", "https://epgshare01.online/epgshare01/epg_ripper_UY1.xml.gz", "uy", "America/Montevideo", priority = 1),
                EpgSourceSpec("openepg_uy1", "https://www.open-epg.com/files/uruguay1.xml.gz", "uy", "America/Montevideo", priority = 2)
            ),
            "py" to listOf(
                EpgSourceSpec("epgshare_py1", "https://epgshare01.online/epgshare01/epg_ripper_PY1.xml.gz", "py", "America/Asuncion", priority = 1)
            ),
            "bo" to listOf(
                EpgSourceSpec("epgshare_bo1", "https://epgshare01.online/epgshare01/epg_ripper_BO1.xml.gz", "bo", "America/La_Paz", priority = 1)
            ),
            "pa" to listOf(
                EpgSourceSpec("epgshare_pa1", "https://epgshare01.online/epgshare01/epg_ripper_PA1.xml.gz", "pa", "America/Panama", priority = 1)
            ),
            "cr" to listOf(
                EpgSourceSpec("epgshare_cr1", "https://epgshare01.online/epgshare01/epg_ripper_CR1.xml.gz", "cr", "America/Costa_Rica", priority = 1)
            ),
            "hn" to listOf(
                EpgSourceSpec("epgshare_hn1", "https://epgshare01.online/epgshare01/epg_ripper_HN1.xml.gz", "hn", "America/Tegucigalpa", priority = 1)
            ),
            "sv" to listOf(
                EpgSourceSpec("epgshare_sv1", "https://epgshare01.online/epgshare01/epg_ripper_SV1.xml.gz", "sv", "America/El_Salvador", priority = 1)
            ),
            "cu" to listOf(
                EpgSourceSpec("epgshare_cu1", "https://epgshare01.online/epgshare01/epg_ripper_CU1.xml.gz", "cu", "America/Havana", priority = 1)
            ),
            "de" to listOf(
                EpgSourceSpec("epgshare_de1", "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz", "de", "Europe/Berlin", priority = 1)
            )
        )
    }

    suspend fun loadDiskCache(): Map<String, ChannelEpgGuide> = withContext(Dispatchers.IO) {
        diskMutex.withLock {
            if (!loadedFromDisk) {
                val now = clockMs()
                val file = File(cacheRootDir, CACHE_FILE_NAME)
                if (file.exists()) {
                    runCatching {
                        val parsed = deserializeCache(file.readText(), now)
                        guidesMap.clear()
                        guidesMap.putAll(parsed)
                    }
                }
                loadedFromDisk = true
            }
            snapshotValidGuides()
        }
    }

    fun currentSnapshot(): Map<String, ChannelEpgGuide> = snapshotValidGuides()

    private fun snapshotValidGuides(): Map<String, ChannelEpgGuide> {
        return guidesMap.entries
            .filter { it.value.programs.isNotEmpty() }
            .associate { it.key to it.value }
    }

    private fun candidateSourcesForChannel(channel: LiveChannel): List<EpgSourceSpec> {
        val sourcesPool = customSources
        if (!sourcesPool.isNullOrEmpty()) {
            val sig = EpgChannelMatcher.buildChannelSignature(channel)
            val compatible = sourcesPool.filter { src ->
                sig.countryCode.isEmpty() ||
                    sig.countryCode == "int" ||
                    sig.countryCode == "latam" ||
                    src.countryCode.isEmpty() ||
                    src.countryCode == sig.countryCode
            }
            val prioritized = if (compatible.isNotEmpty()) compatible else sourcesPool
            return prioritized.sortedBy { it.priority }
        }

        val countries = EpgChannelMatcher.preferredCountriesForChannel(channel)
        val out = linkedMapOf<String, EpgSourceSpec>()
        // Interleave primary sources across preferred countries first, then secondary backups
        val lists = countries.mapNotNull { defaultSourcesByCountry[it] }
        val maxDepth = lists.maxOfOrNull { it.size } ?: 0
        for (depth in 0 until maxDepth) {
            for (list in lists) {
                list.getOrNull(depth)?.let { spec ->
                    out.putIfAbsent(spec.url, spec)
                }
            }
        }
        return out.values.toList()
    }

    /**
     * Preloads and refreshes EPG schedules ONLY for [favoriteChannelIds], and ONLY while
     * [shouldContinue] returns true (during active VOD playback).
     */
    suspend fun syncFavoriteChannelsWhileWatchingVod(
        channels: List<LiveChannel>,
        favoriteChannelIds: Set<String>,
        shouldContinue: () -> Boolean,
        onProgress: (Map<String, ChannelEpgGuide>) -> Unit = {}
    ): Map<String, ChannelEpgGuide> = withContext(Dispatchers.IO) {
        loadDiskCache()
        if (!shouldContinue() || favoriteChannelIds.isEmpty() || channels.isEmpty()) {
            return@withContext snapshotValidGuides()
        }

        val now = clockMs()
        val pendingFavorites = channels
            .asSequence()
            .filter { it.id in favoriteChannelIds }
            .distinctBy { it.id }
            .filter { ch ->
                val existing = guidesMap[ch.id]
                existing == null || !existing.isCacheValidAt(now)
            }
            .toMutableList()

        if (pendingFavorites.isEmpty()) {
            return@withContext snapshotValidGuides()
        }

        syncPendingChannels(pendingFavorites, shouldContinue, now, onProgress)
        snapshotValidGuides()
    }

    /**
     * Loads EPG on-demand for a single opened channel (intended for non-favorite channels
     * opened directly by the user). Checks 1-week cache first before hitting network backups.
     */
    suspend fun loadSingleChannelOnDemand(
        channel: LiveChannel,
        shouldContinue: () -> Boolean = { true }
    ): ChannelEpgGuide? = withContext(Dispatchers.IO) {
        loadDiskCache()
        val now = clockMs()
        val existing = guidesMap[channel.id]
        if (existing != null && existing.isCacheValidAt(now)) {
            return@withContext existing.takeIf { it.programs.isNotEmpty() }
        }
        if (!shouldContinue()) return@withContext null

        val pending = mutableListOf(channel)
        syncPendingChannels(pending, shouldContinue, now) {}
        guidesMap[channel.id]?.takeIf { it.programs.isNotEmpty() }
    }

    private suspend fun syncPendingChannels(
        pendingChannels: MutableList<LiveChannel>,
        shouldContinue: () -> Boolean,
        nowMs: Long,
        onProgress: (Map<String, ChannelEpgGuide>) -> Unit
    ) {
        // Order sources by how many pending channels can match each source, keeping priority order per channel
        val orderedSources = linkedMapOf<String, Pair<EpgSourceSpec, Int>>()
        val candidateLists = pendingChannels.associate { ch -> ch.id to candidateSourcesForChannel(ch) }
        val maxTier = candidateLists.values.maxOfOrNull { it.size } ?: 0
        for (tier in 0 until maxTier) {
            val tierCounts = linkedMapOf<String, Pair<EpgSourceSpec, Int>>()
            for ((_, list) in candidateLists) {
                val spec = list.getOrNull(tier) ?: continue
                val prev = tierCounts[spec.url]
                tierCounts[spec.url] = spec to ((prev?.second ?: 0) + 1)
            }
            tierCounts.values
                .sortedByDescending { it.second }
                .forEach { (spec, count) ->
                    orderedSources.putIfAbsent(spec.url, spec to count)
                }
        }

        val triedChannelIds = pendingChannels.map { it.id }.toSet()
        var completedSourceFetch = false

        for ((_, pair) in orderedSources) {
            if (pendingChannels.isEmpty() || !shouldContinue()) break
            currentCoroutineContext().ensureActive()

            val source = pair.first
            val targetsForSource = pendingChannels.filter { ch ->
                candidateLists[ch.id]?.any { it.url == source.url } == true
            }
            if (targetsForSource.isEmpty()) continue

            val parsedGuides = fetchAndParseSource(
                source = source,
                targets = targetsForSource,
                nowMs = nowMs,
                shouldContinue = shouldContinue
            )
            completedSourceFetch = true

            if (parsedGuides.isNotEmpty()) {
                var addedAny = false
                for ((chId, guide) in parsedGuides) {
                    if (guide.programs.isNotEmpty()) {
                        guidesMap[chId] = guide
                        pendingChannels.removeAll { it.id == chId }
                        addedAny = true
                    }
                }
                if (addedAny) {
                    persistDiskCache(nowMs)
                    onProgress(snapshotValidGuides())
                }
            }
        }

        // Only negative-cache remaining channels if we actually completed the search pass cleanly
        if (completedSourceFetch && shouldContinue() && pendingChannels.isNotEmpty()) {
            var markedMissing = false
            for (ch in pendingChannels) {
                if (ch.id in triedChannelIds && (guidesMap[ch.id] == null || !guidesMap[ch.id]!!.isCacheValidAt(nowMs))) {
                    guidesMap[ch.id] = ChannelEpgGuide(
                        channelId = ch.id,
                        cachedAtMs = nowMs,
                        maxStopMs = 0L,
                        programs = emptyList()
                    )
                    markedMissing = true
                }
            }
            if (markedMissing) {
                persistDiskCache(nowMs)
            }
        }
    }

    private suspend fun fetchAndParseSource(
        source: EpgSourceSpec,
        targets: List<LiveChannel>,
        nowMs: Long,
        shouldContinue: () -> Boolean
    ): Map<String, ChannelEpgGuide> {
        if (!shouldContinue()) return emptyMap()
        val req = Request.Builder()
            .url(source.url)
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "Mozilla/5.0 (compatible; MiTVPlusEPG/1.0)")
            .build()
        val call = client.newCall(req)
        return try {
            val response = call.execute()
            response.use { resp ->
                if (!resp.isSuccessful || !shouldContinue()) {
                    return emptyMap()
                }
                val body = resp.body ?: return emptyMap()
                val result = EpgXmltvParser.parseStreamForTargets(
                    rawStream = body.byteStream(),
                    source = source,
                    targetChannels = targets,
                    nowMs = nowMs,
                    shouldContinue = {
                        val cont = shouldContinue()
                        if (!cont) {
                            runCatching { call.cancel() }
                        }
                        cont
                    }
                )
                result.guidesByChannelId
            }
        } catch (e: CancellationException) {
            runCatching { call.cancel() }
            throw e
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private suspend fun persistDiskCache(nowMs: Long) {
        diskMutex.withLock {
            runCatching {
                cacheRootDir.mkdirs()
                val outFile = File(cacheRootDir, CACHE_FILE_NAME)
                val tmpFile = File(cacheRootDir, "$CACHE_FILE_NAME.tmp")
                val payload = serializeCache(guidesMap, nowMs)
                tmpFile.writeText(payload)
                if (outFile.exists()) outFile.delete()
                tmpFile.renameTo(outFile)
            }
        }
    }

    private fun serializeCache(guides: Map<String, ChannelEpgGuide>, nowMs: Long): String {
        val windowMinMs = nowMs - 2L * 60L * 60L * 1000L
        val root = JSONObject()
        val channelsObj = JSONObject()
        for ((chId, guide) in guides) {
            if (!guide.isCacheValidAt(nowMs)) continue
            val obj = JSONObject()
            obj.put("matchedXmltvChannelId", guide.matchedXmltvChannelId)
            obj.put("matchedDisplayName", guide.matchedDisplayName)
            obj.put("sourceUrl", guide.sourceUrl)
            obj.put("countryCode", guide.countryCode)
            obj.put("cachedAtMs", guide.cachedAtMs)
            obj.put("maxStopMs", guide.maxStopMs)
            val progsArr = JSONArray()
            for (p in guide.programs) {
                if (p.stopMs <= windowMinMs) continue
                val pObj = JSONObject()
                pObj.put("title", p.title)
                pObj.put("startMs", p.startMs)
                pObj.put("stopMs", p.stopMs)
                if (p.description.isNotEmpty()) pObj.put("desc", p.description)
                if (p.category.isNotEmpty()) pObj.put("cat", p.category)
                progsArr.put(pObj)
            }
            obj.put("programs", progsArr)
            channelsObj.put(chId, obj)
        }
        root.put("version", 1)
        root.put("channels", channelsObj)
        return root.toString()
    }

    private fun deserializeCache(raw: String, nowMs: Long): Map<String, ChannelEpgGuide> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyMap()
        val root = JSONObject(trimmed)
        val channelsObj = root.optJSONObject("channels") ?: return emptyMap()
        val windowMinMs = nowMs - 2L * 60L * 60L * 1000L
        val out = HashMap<String, ChannelEpgGuide>()
        val keys = channelsObj.keys()
        while (keys.hasNext()) {
            val chId = keys.next()
            val obj = channelsObj.optJSONObject(chId) ?: continue
            val progsArr = obj.optJSONArray("programs") ?: JSONArray()
            val progs = ArrayList<EpgProgram>(progsArr.length())
            for (i in 0 until progsArr.length()) {
                val pObj = progsArr.optJSONObject(i) ?: continue
                val stopMs = pObj.optLong("stopMs", 0L)
                if (stopMs <= windowMinMs) continue
                val title = pObj.optString("title", "").trim()
                val startMs = pObj.optLong("startMs", 0L)
                if (title.isNotEmpty() && startMs > 0L) {
                    progs += EpgProgram(
                        channelId = chId,
                        title = title,
                        startMs = startMs,
                        stopMs = stopMs,
                        description = pObj.optString("desc", ""),
                        category = pObj.optString("cat", "")
                    )
                }
            }
            val guide = ChannelEpgGuide(
                channelId = chId,
                matchedXmltvChannelId = obj.optString("matchedXmltvChannelId", ""),
                matchedDisplayName = obj.optString("matchedDisplayName", ""),
                sourceUrl = obj.optString("sourceUrl", ""),
                countryCode = obj.optString("countryCode", ""),
                cachedAtMs = obj.optLong("cachedAtMs", 0L),
                maxStopMs = obj.optLong("maxStopMs", 0L),
                programs = progs.sortedBy { it.startMs }
            )
            if (guide.isCacheValidAt(nowMs)) {
                out[chId] = guide
            }
        }
        return out
    }
}
