package cu.mitvplus.raat.data

import android.content.Context
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.M3uAddonSource
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.NetworkCheckResult
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor
import cu.mitvplus.raat.data.portal.MagisPortalClient
import cu.mitvplus.raat.data.portal.MovieZoneClient
import cu.mitvplus.raat.data.portal.TvPlusResolver
import cu.mitvplus.raat.data.portal.VodMediaCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class NetworkRepository(
    context: Context? = null,
    private val client: OkHttpClient = DnsXResolver.portalOkHttpClient()
) {

    val portalClient = MagisPortalClient(context, client)
    val tvPlusResolver = TvPlusResolver(client)
    val movieZoneClient = MovieZoneClient(client)

    suspend fun fetchPortalCatalogForTab(tab: HomeTab): Result<List<MediaItem>> =
        withContext(Dispatchers.IO + DnsXResolver.CatalogSyncTag()) {
        if (tab == HomeTab.LIVE || tab == HomeTab.YOUTUBE) return@withContext Result.success(emptyList())
        val roots = when (tab) {
            HomeTab.FEATURED -> listOf("featured")
            HomeTab.MOVIES -> listOf("movies", "free")
            HomeTab.SERIES -> listOf("series")
            HomeTab.ANIME -> listOf("anime")
            HomeTab.KIDS -> listOf("kids", "free")
            HomeTab.NOVELAS -> listOf("series")
            HomeTab.LIVE, HomeTab.YOUTUBE -> emptyList()
        }
        val mzRoot = when (tab) {
            HomeTab.FEATURED -> "featured"
            HomeTab.MOVIES -> "movies"
            HomeTab.SERIES, HomeTab.NOVELAS -> "series"
            HomeTab.ANIME -> "anime"
            HomeTab.KIDS -> "kids"
            HomeTab.LIVE, HomeTab.YOUTUBE -> "movies"
        }
        runCatching {
            currentCoroutineContext().ensureActive()
            val portalItems = withTimeoutOrNull(15_000L) {
                val sessionReady = portalClient.ensureSession()
                if (!sessionReady) return@withTimeoutOrNull emptyList()
                val sem = Semaphore(3)
                val batches = coroutineScope {
                    roots.map { root ->
                        async {
                            sem.withPermit {
                                portalClient.fetchHomeAllPages(rootKey = root).getOrDefault(emptyList())
                            }
                        }
                    }.awaitAll()
                }
                batches.flatten()
            }.orEmpty()

            if (portalItems.isNotEmpty()) {
                val normalized = M3uAndCatalogParser.normalizeCatalogItems(portalItems)
                val scoped = when (tab) {
                    HomeTab.FEATURED -> normalized.filter { HomeTab.FEATURED in it.sections }
                    HomeTab.MOVIES -> normalized.filter { HomeTab.MOVIES in it.sections }
                    HomeTab.SERIES -> normalized.filter { HomeTab.SERIES in it.sections }
                    HomeTab.ANIME -> normalized.filter { HomeTab.ANIME in it.sections }
                    HomeTab.KIDS -> normalized.filter { HomeTab.KIDS in it.sections }
                    HomeTab.NOVELAS -> {
                        val strict = normalized.filter { M3uAndCatalogParser.isNovelaCandidate(it) }
                        val pool = strict.ifEmpty {
                            normalized.filter { item ->
                                item.genres.any { g ->
                                    g.contains("roman", ignoreCase = true) ||
                                        g.contains("drama", ignoreCase = true)
                                } || item.railName.contains("roman", ignoreCase = true)
                            }
                        }
                        pool.map { item ->
                            if (HomeTab.NOVELAS in item.sections) item
                            else item.copy(sections = item.sections + HomeTab.NOVELAS)
                        }
                    }
                    HomeTab.LIVE, HomeTab.YOUTUBE -> emptyList()
                }
                if (scoped.isNotEmpty()) return@runCatching scoped
            }

            // Backup provider: MovieZone scoped strictly to the opened tab
            val mzItems = movieZoneClient.fetchHome(mzRoot, 1).getOrDefault(emptyList())
            if (mzItems.isNotEmpty()) {
                val normalizedMz = M3uAndCatalogParser.normalizeCatalogItems(mzItems)
                return@runCatching when (tab) {
                    HomeTab.NOVELAS -> normalizedMz
                        .filter { M3uAndCatalogParser.isNovelaCandidate(it) }
                        .map { if (HomeTab.NOVELAS in it.sections) it else it.copy(sections = it.sections + HomeTab.NOVELAS) }
                    else -> normalizedMz
                }
            }

            val rawErr = portalClient.status().lastError
            error(M3uAndCatalogParser.sanitizeUserErrorMessage(rawErr, "No se pudo sincronizar el catálogo en línea"))
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    suspend fun fetchPortalCatalogBundle(): Result<List<MediaItem>> =
        withContext(Dispatchers.IO + DnsXResolver.CatalogSyncTag()) {
        runCatching {
            val sessionReady = portalClient.ensureSession()
            if (sessionReady) {
                val roots = listOf("featured", "movies", "series", "anime", "kids", "free")
                val sem = Semaphore(3)
                val batches = coroutineScope {
                    roots.map { root ->
                        async {
                            sem.withPermit {
                                portalClient.fetchHomeAllPages(rootKey = root).getOrDefault(emptyList())
                            }
                        }
                    }.awaitAll()
                }
                val combined = batches.flatten()
                if (combined.isNotEmpty()) {
                    return@runCatching M3uAndCatalogParser.normalizeCatalogItems(combined)
                }
            }

            // Backup provider: MovieZone
            val mzMovies = movieZoneClient.fetchHome("movies", 1).getOrDefault(emptyList())
            val mzSeries = movieZoneClient.fetchHome("series", 1).getOrDefault(emptyList())
            val mzCombined = mzMovies + mzSeries
            if (mzCombined.isNotEmpty()) {
                return@runCatching M3uAndCatalogParser.normalizeCatalogItems(mzCombined)
            }

            val rawErr = portalClient.status().lastError
            error(M3uAndCatalogParser.sanitizeUserErrorMessage(rawErr, "No se pudo sincronizar el catálogo en línea"))
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    suspend fun searchRemote(query: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        coroutineScope {
            val portalDeferred = async {
                withTimeoutOrNull(4500L) {
                    portalClient.search(clean, 1).getOrDefault(emptyList())
                }.orEmpty()
            }
            val mzDeferred = async {
                withTimeoutOrNull(4500L) {
                    movieZoneClient.search(clean).getOrDefault(emptyList())
                }.orEmpty()
            }
            val portalResults = portalDeferred.await()
            val mzResults = mzDeferred.await()
            M3uAndCatalogParser.normalizeCatalogItems(portalResults + mzResults)
        }
    }

    suspend fun fetchMediaDetail(item: MediaItem): MediaItem = withContext(Dispatchers.IO) {
        if (item.isMovieZone || MovieZoneClient.isMovieZoneId(item.id)) {
            if (item.seasons.isNotEmpty() || !item.isSeriesLike) {
                return@withContext M3uAndCatalogParser.ensureConsistentMediaClassification(item)
            }
            val seasons = movieZoneClient.fetchSeasons(item.id, item.title).getOrDefault(emptyList())
            val enrichedMz = if (seasons.isNotEmpty()) item.copy(seasons = seasons, portalType = "teleplay") else item
            return@withContext M3uAndCatalogParser.ensureConsistentMediaClassification(enrichedMz)
        }

        if (!item.isPortal) return@withContext M3uAndCatalogParser.ensureConsistentMediaClassification(item)

        val detailed = portalClient.fetchDetail(item.id, item.isSeriesLike).getOrNull()
            ?: return@withContext M3uAndCatalogParser.ensureConsistentMediaClassification(item)
        M3uAndCatalogParser.ensureConsistentMediaClassification(
            item.copy(
                year = if (detailed.year > 1900) detailed.year else item.year,
                rating = if (detailed.rating > 0.0) detailed.rating else item.rating,
                durationMinutes = if (detailed.durationMinutes > 0) detailed.durationMinutes else item.durationMinutes,
                kind = detailed.kind,
                sections = (item.sections + detailed.sections),
                genres = detailed.genres.ifEmpty { item.genres },
                director = detailed.director.ifBlank { item.director },
                cast = detailed.cast.ifEmpty { item.cast },
                synopsis = detailed.synopsis.ifBlank { item.synopsis },
                posterUrl = detailed.posterUrl.ifBlank { item.posterUrl },
                backdropUrl = detailed.backdropUrl.ifBlank { item.backdropUrl },
                landscapeUrl = detailed.landscapeUrl.ifBlank { item.landscapeUrl },
                seasons = detailed.seasons.ifEmpty { item.seasons },
                portalType = detailed.portalType.ifBlank { item.portalType },
                alias = detailed.alias.ifBlank { item.alias },
                country = detailed.country.ifBlank { item.country },
                railNames = item.effectiveRailNames
            )
        )
    }

    suspend fun resolveVodStream(
        item: MediaItem,
        episode: EpisodeItem?,
        preferredHeight: Int,
        trackIndex: Int? = null,
        force: Boolean = false,
        autoResetOnBlock: Boolean = false
    ): Result<ResolvedStream> = withContext(Dispatchers.IO + DnsXResolver.PlaybackResolveTag()) {
        val directUrl = (episode?.streamUrl ?: item.streamUrl).trim()
            .takeUnless { it.contains("placeholder.internal", ignoreCase = true) }
            .orEmpty()
        if (directUrl.startsWith("http://", ignoreCase = true) ||
            directUrl.startsWith("https://", ignoreCase = true) ||
            directUrl.startsWith("content://", ignoreCase = true) ||
            directUrl.startsWith("file://", ignoreCase = true)
        ) {
            val variants = episode?.qualityVariants?.takeIf { it.isNotEmpty() } ?: item.qualityVariants
            if (variants.isNotEmpty()) {
                val chosenIdx = M3uAndCatalogParser.selectBestVariantIndex(variants, preferredHeight)
                val chosen = variants[chosenIdx]
                return@withContext Result.success(
                    ResolvedStream(
                        url = chosen.streamUrl,
                        headers = chosen.headers,
                        qualityVariants = variants,
                        selectedTrackIndex = chosenIdx,
                        sourceLabel = "Directo HD"
                    )
                )
            }
            return@withContext Result.success(
                ResolvedStream(
                    url = directUrl,
                    qualityVariants = variants,
                    sourceLabel = "Directo HD"
                )
            )
        }

        VodMediaCache.getCachedResolvedStream(
            mediaId = item.id,
            episodeId = episode?.id,
            preferredHeight = preferredHeight,
            trackIndex = trackIndex,
            force = force || autoResetOnBlock
        )?.let { cached ->
            return@withContext Result.success(cached)
        }

        val resolveNetworkBlock: suspend () -> Result<ResolvedStream> = {
            val shouldForceFresh = force || autoResetOnBlock
            if (item.isMovieZone || MovieZoneClient.isMovieZoneId(item.id)) {
                val targetId = episode?.id ?: item.id
                val seriesId = if (episode != null) item.id else null
                val mzResult = movieZoneClient.resolve(targetId, seriesId, force = shouldForceFresh)
                mzResult.getOrNull()?.let { resolved ->
                    VodMediaCache.putCachedResolvedStream(
                        mediaId = item.id,
                        episodeId = episode?.id,
                        preferredHeight = preferredHeight,
                        trackIndex = trackIndex,
                        stream = resolved
                    )
                }
                mzResult
            } else {
                val targetId = episode?.id ?: item.id
                val seriesId = if (episode != null) episode.seriesId.ifBlank { item.id } else null
                if (autoResetOnBlock && portalClient.resetIdentityIfCooledDown()) {
                    VodMediaCache.clearResolvedStreamCache()
                }
                var portalResult = portalClient.resolveVod(
                    contentId = targetId,
                    seriesContentId = seriesId,
                    preferredHeight = preferredHeight,
                    trackIndex = trackIndex,
                    force = shouldForceFresh
                )
                if (portalResult.isFailure &&
                    !autoResetOnBlock &&
                    isPortalOrBlockError(portalResult.exceptionOrNull()) &&
                    portalClient.resetIdentityIfCooledDown()
                ) {
                    VodMediaCache.clearResolvedStreamCache()
                    portalResult = portalClient.resolveVod(
                        contentId = targetId,
                        seriesContentId = seriesId,
                        preferredHeight = preferredHeight,
                        trackIndex = trackIndex,
                        force = true
                    )
                }
                if (portalResult.isSuccess) {
                    portalResult.getOrNull()?.let { resolved ->
                        VodMediaCache.putCachedResolvedStream(
                            mediaId = item.id,
                            episodeId = episode?.id,
                            preferredHeight = preferredHeight,
                            trackIndex = trackIndex,
                            stream = resolved
                        )
                    }
                    portalResult
                } else {
                    // Rescue via MovieZone when Magis fails for a movie/episode
                    val rescueResult = rescueVodViaMovieZone(item, episode)
                    if (rescueResult != null) {
                        val rescued = rescueResult.copy(sourceLabel = "Respaldo HD")
                        VodMediaCache.putCachedResolvedStream(
                            mediaId = item.id,
                            episodeId = episode?.id,
                            preferredHeight = preferredHeight,
                            trackIndex = trackIndex,
                            stream = rescued
                        )
                        Result.success(rescued)
                    } else {
                        portalResult
                    }
                }
            }
        }

        if (!force && !autoResetOnBlock && trackIndex == null) {
            VodMediaCache.awaitOrExecuteVodResolve(
                mediaId = item.id,
                episodeId = episode?.id,
                preferredHeight = preferredHeight,
                block = resolveNetworkBlock
            )
        } else {
            resolveNetworkBlock()
        }
    }

    suspend fun rescueVodToSeekableStream(
        item: MediaItem,
        episode: EpisodeItem?,
        excludedUrls: Set<String> = emptySet()
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        val rescued = rescueVodViaMovieZone(item, episode)
        if (rescued != null && rescued.url.isNotBlank() && rescued.url !in excludedUrls) {
            Result.success(rescued.copy(sourceLabel = "Respaldo HD"))
        } else {
            Result.failure(IllegalStateException("No hay fuente alternativa compatible con adelanto."))
        }
    }

    private suspend fun rescueVodViaMovieZone(item: MediaItem, episode: EpisodeItem?): ResolvedStream? {
        val queries = listOf(item.title, item.alias)
            .map { raw ->
                raw.replace(Regex("""\s*\(\d{4}\)$"""), "")
                    .replace(Regex("""\s*\[.*?\]$"""), "")
                    .trim()
            }
            .flatMap { q ->
                val simplified = q.replace(':', ' ').replace('-', ' ').replace(Regex("""\s+"""), " ").trim()
                if (simplified.isNotBlank() && !simplified.equals(q, ignoreCase = true)) listOf(q, simplified) else listOf(q)
            }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
        if (queries.isEmpty()) return null

        val expectSeries = episode != null || item.isSeriesLike
        var hits = emptyList<MediaItem>()
        for (q in queries) {
            val found = movieZoneClient.search(q).getOrDefault(emptyList())
            if (found.isNotEmpty()) {
                hits = found
                break
            }
        }
        if (hits.isEmpty()) return null

        val sortedHits = hits.sortedByDescending { if (it.isSeriesLike == expectSeries) 1 else 0 }
        val match = sortedHits.firstOrNull { candidate ->
            queries.any { q ->
                candidate.title.contains(q, ignoreCase = true) ||
                    q.contains(candidate.title, ignoreCase = true)
            }
        } ?: sortedHits.firstOrNull() ?: return null

        if (episode != null) {
            val seasons = movieZoneClient.fetchSeasons(match.id, item.title).getOrDefault(emptyList())
            val season = seasons.firstOrNull { it.seasonNumber == episode.seasonNumber } ?: seasons.firstOrNull()
            val epMatch = season?.episodes?.firstOrNull { it.episodeNumber == episode.episodeNumber }
                ?: season?.episodes?.firstOrNull()
            if (epMatch != null) {
                return movieZoneClient.resolve(epMatch.id, match.id).getOrNull()
            }
        }
        return movieZoneClient.resolve(match.id, null).getOrNull()
    }

    fun portalStatus(): MagisPortalClient.PortalStatus = portalClient.status()

    suspend fun fetchLiveCategories(forceRefresh: Boolean = false): List<LiveCategoryInfo> = withContext(Dispatchers.IO) {
        val portalCats = portalClient.getLiveCategories(forceRefresh = forceRefresh).getOrDefault(emptyList())
        if (portalCats.isNotEmpty()) portalCats else SampleCatalogProvider.defaultLiveCategories
    }

    suspend fun fetchLiveChannelsForCategory(
        category: LiveCategoryInfo,
        maxPages: Int = 150,
        pageSize: Int = 100,
        shouldPause: () -> Boolean = { false },
        onPageLoaded: suspend (List<LiveChannel>) -> Unit = {}
    ): Result<List<LiveChannel>> = withContext(Dispatchers.IO) {
        if (category.isDirectvEspn || category.id == "directv_espn_live") {
            val curated = SampleCatalogProvider.curatedDirectvEspnChannels
            onPageLoaded(curated)
            return@withContext Result.success(curated)
        }
        if (category.isAddon) {
            return@withContext Result.success(emptyList())
        }
        runCatching {
            val collected = mutableListOf<LiveChannel>()
            val seenCodes = HashSet<String>()
            var pageNum = 1
            while (pageNum <= maxPages) {
                while (shouldPause()) {
                    delay(450L)
                }
                var pageResult: Result<MagisPortalClient.LiveChannelsPage>? = null
                val maxAttempts = if (pageNum == 1) 1 else 3
                for (attempt in 1..maxAttempts) {
                    val res = portalClient.getLiveChannelsPage(
                        columnId = category.id,
                        categoryLabel = category.name,
                        pageNum = pageNum,
                        pageSize = pageSize
                    )
                    pageResult = res
                    if (res.isSuccess) break
                    if (attempt < maxAttempts) delay(600L)
                }

                val page = pageResult?.getOrElse { err ->
                    // If page 1 already delivered channels and a later page fails after retries,
                    // preserve everything collected so far instead of discarding hundreds of channels.
                    if (collected.isNotEmpty()) break
                    throw err
                } ?: break

                if (page.rawCount <= 0 || page.channels.isEmpty()) break

                var addedOnPage = 0
                for (ch in page.channels) {
                    val key = ch.channelCode.ifBlank { ch.id }
                    if (seenCodes.add(key)) {
                        collected += ch
                        addedOnPage++
                    }
                }
                if (addedOnPage == 0) break

                onPageLoaded(collected.toList())

                if (!page.hasMore) break
                if (page.totalCount > 0 && collected.size >= page.totalCount) break
                pageNum++
                currentCoroutineContext().ensureActive()
            }
            collected.toList()
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    suspend fun resolveLiveStream(
        channel: LiveChannel,
        preferredHeight: Int = 720,
        trackIndex: Int? = null,
        force: Boolean = false,
        autoResetOnBlock: Boolean = false
    ): Result<ResolvedStream> =
        withContext(Dispatchers.IO + DnsXResolver.PlaybackResolveTag()) {
            if (channel.isTvPlus || channel.streamUrl.startsWith("tvplus:", ignoreCase = true)) {
                val tvResult = tvPlusResolver.resolve(channel.streamUrl, force || autoResetOnBlock)
                if (tvResult.isSuccess) return@withContext tvResult
                if (channel.channelCode.isNotBlank()) {
                    if (autoResetOnBlock) {
                        portalClient.resetIdentityIfCooledDown()
                    }
                    var fallback = portalClient.resolveLive(
                        channelCode = channel.channelCode,
                        force = force || autoResetOnBlock,
                        preferredHeight = preferredHeight,
                        trackIndex = trackIndex
                    )
                    if (fallback.isFailure &&
                        !autoResetOnBlock &&
                        isPortalOrBlockError(fallback.exceptionOrNull()) &&
                        portalClient.resetIdentityIfCooledDown()
                    ) {
                        fallback = portalClient.resolveLive(
                            channelCode = channel.channelCode,
                            force = true,
                            preferredHeight = preferredHeight,
                            trackIndex = trackIndex
                        )
                    }
                    if (fallback.isSuccess) return@withContext fallback
                }
                return@withContext tvResult
            }

            if (channel.isPortal ||
                channel.streamUrl.startsWith("portal:", ignoreCase = true) ||
                channel.channelCode.isNotBlank()
            ) {
                val code = channel.channelCode.ifBlank { channel.streamUrl }
                if (autoResetOnBlock) {
                    portalClient.resetIdentityIfCooledDown()
                }
                var liveRes = portalClient.resolveLive(
                    channelCode = code,
                    force = force || autoResetOnBlock,
                    preferredHeight = preferredHeight,
                    trackIndex = trackIndex
                )
                if (liveRes.isFailure &&
                    !autoResetOnBlock &&
                    isPortalOrBlockError(liveRes.exceptionOrNull()) &&
                    portalClient.resetIdentityIfCooledDown()
                ) {
                    liveRes = portalClient.resolveLive(
                        channelCode = code,
                        force = true,
                        preferredHeight = preferredHeight,
                        trackIndex = trackIndex
                    )
                }
                return@withContext liveRes
            }

            val variants = channel.qualityVariants
            val chosenIdx = when {
                trackIndex != null && trackIndex in variants.indices -> trackIndex
                variants.isNotEmpty() -> M3uAndCatalogParser.selectBestVariantIndex(variants, preferredHeight)
                else -> 0
            }
            val chosen = variants.getOrNull(chosenIdx)
            Result.success(
                ResolvedStream(
                    url = chosen?.streamUrl ?: channel.streamUrl,
                    headers = chosen?.headers?.takeIf { it.isNotEmpty() } ?: channel.httpHeaders,
                    qualityVariants = variants,
                    selectedTrackIndex = chosenIdx,
                    sourceLabel = "M3U / Directo"
                )
            )
        }

    suspend fun fetchM3uChannels(
        source: M3uAddonSource,
        startingChannelNumber: Int
    ): Result<List<LiveChannel>> = withContext(Dispatchers.IO + DnsXResolver.CatalogSyncTag()) {
        if (source.url == "curated://directv_espn" || source.id == "directv_espn") {
            return@withContext Result.success(SampleCatalogProvider.curatedDirectvEspnChannels)
        }
        runCatching {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder()
                .url(source.url)
                .header(
                    "User-Agent",
                    "${if (cu.mitvplus.raat.BuildConfig.IS_MOBILE) "MiTVPlus-Movil" else "MiTVPlus-TV"}/${cu.mitvplus.raat.BuildConfig.VERSION_NAME}"
                )
                .build()
            DnsXResolver.executeCancellable(client, request).use { response ->
                if (!response.isSuccessful) {
                    error("No se pudo descargar la lista seleccionada")
                }
                val body = response.body?.string().orEmpty()
                val channels = M3uAndCatalogParser.parseM3uPlaylist(
                    rawContent = body,
                    sourceId = source.id,
                    startingChannelNumber = startingChannelNumber
                )
                if (channels.isEmpty()) {
                    error("La lista no contiene canales reproducibles")
                }
                channels
            }
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    fun setUpstreamProxy(spec: String): Boolean {
        val ok = DnsXResolver.setUpstreamProxy(spec)
        if (ok) {
            VodMediaCache.clearResolvedStreamCache()
        }
        return ok
    }

    fun setManualPortalSession(userId: String, userToken: String, sn: String = ""): Boolean {
        val ok = portalClient.setManualSession(userId, userToken, sn)
        if (ok) VodMediaCache.clearResolvedStreamCache()
        return ok
    }

    fun clearManualPortalSession() {
        portalClient.clearManualSession()
        VodMediaCache.clearResolvedStreamCache()
    }

    fun setKinoBearer(bearer: String) {
        portalClient.setKinoBearer(bearer)
    }

    suspend fun runDiagnostics(): List<NetworkCheckResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<NetworkCheckResult>()

        // Layer 1: Portal session state + mode (never expose internal hostnames, IDs, or seeds)
        val portalStart = System.currentTimeMillis()
        val sessionOk = runCatching { portalClient.ensureSession() }.getOrDefault(false)
        val portalStatus = portalClient.status()
        val portalElapsed = System.currentTimeMillis() - portalStart
        val sessionMode = when {
            !sessionOk -> M3uAndCatalogParser.sanitizeUserErrorMessage(
                portalStatus.lastError,
                "Sin sesión activa (usando catálogo local)"
            )
            portalStatus.isManual -> "En línea · Sesión manual"
            portalStatus.isShared -> "En línea · Cuenta compartida"
            portalStatus.usesSeed -> "En línea · Respaldo (${portalStatus.usableSeeds} tokens)"
            else -> "En línea · Activación propia"
        }
        val proxyTag = if (DnsXResolver.isUpstreamProxyActive()) " (Proxy activo)" else ""
        results += NetworkCheckResult(
            label = "Capa 1 · Servicio Principal (TV y VOD)",
            endpoint = "Sesión y catálogo cifrado$proxyTag",
            status = sessionMode,
            latencyMs = portalElapsed,
            isHealthy = sessionOk
        )

        // Layer 2: Multi-DoH resolver pool reachability
        val dohProbeStart = System.currentTimeMillis()
        val dohSummary = runCatching { DnsXResolver.probeDohReachability() }.getOrNull()
        val dohProbeMs = dohSummary?.fastestLatencyMs?.takeIf { it > 0L }
            ?: (System.currentTimeMillis() - dohProbeStart)
        results += NetworkCheckResult(
            label = "Capa 2 · Red DoH Multi-Proveedor",
            endpoint = "Pool cifrado DNS-over-HTTPS",
            status = if (dohSummary != null && dohSummary.reachableCount > 0) {
                "${dohSummary.reachableCount}/${dohSummary.totalChecked} activos"
            } else {
                "Sin acceso DoH"
            },
            latencyMs = dohProbeMs,
            isHealthy = (dohSummary?.reachableCount ?: 0) > 0
        )

        // Layer 3: ISP DNS Poisoning / Hijacking detector (System DNS vs Encrypted DoH)
        val dnsReport = runCatching {
            DnsXResolver.lookupSystemVsDoh(portalStatus.preferredHost)
        }.getOrNull()
        val (dnsStatusText, dnsHealthy) = when (dnsReport?.verdict) {
            "dns-distinto" -> "DNS del operador alterado — DoH activo" to true
            "dns-local-falla" -> "DNS local bloqueado — DoH activo" to true
            "ok" -> "Sin bloqueo DNS (Sistema y DoH coinciden)" to true
            else -> "No se pudo verificar DNS seguro" to false
        }
        results += NetworkCheckResult(
            label = "Capa 3 · Integridad DNS del Operador",
            endpoint = "Detección de bloqueo / secuestro DNS",
            status = dnsStatusText,
            latencyMs = dnsReport?.dohMs ?: 0L,
            isHealthy = dnsHealthy
        )

        // Layer 4a: Public IP egress / proxy verification
        val ipStart = System.currentTimeMillis()
        val ipResult = runCatching {
            val req = Request.Builder()
                .url("https://api.ipify.org/?format=json")
                .header(
                    "User-Agent",
                    "${if (cu.mitvplus.raat.BuildConfig.IS_MOBILE) "MiTVPlus-Movil" else "MiTVPlus-TV"}/${cu.mitvplus.raat.BuildConfig.VERSION_NAME}"
                )
                .build()
            DnsXResolver.executeCancellable(client, req).use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val ip = JSONObject(resp.body?.string().orEmpty()).optString("ip", "").trim()
                if (ip.isEmpty()) error("sin IP")
                ip
            }
        }
        val ipElapsed = System.currentTimeMillis() - ipStart
        results += NetworkCheckResult(
            label = "Capa 4 · Salida IP y Túnel HTTP",
            endpoint = if (DnsXResolver.isUpstreamProxyActive()) "Vía proxy HTTP configurado" else "Conexión directa de red",
            status = ipResult.getOrNull()?.let { "IP pública: $it" } ?: "Sin respuesta de salida",
            latencyMs = ipElapsed,
            isHealthy = ipResult.isSuccess
        )

        // Layer 4b: Secondary Streaming & Catalog Edge Checks
        val targets = listOf(
            Triple("Señal Deportiva HD", "Canales deportivos en línea", "https://www.tvplusgratis.org/espn-en-vivo.php"),
            Triple("Catálogo VOD Alternativo", "Biblioteca en línea", "https://lamovie.org/wp-api/v1/movies?page=1"),
            Triple("Listas de Canales IPTV", "Sincronización de listas M3U", "https://iptv-org.github.io")
        )
        for ((label, displayEndpoint, url) in targets) {
            val start = System.currentTimeMillis()
            results += try {
                val request = Request.Builder()
                    .url(url)
                    .head()
                    .header(
                        "User-Agent",
                        "${if (cu.mitvplus.raat.BuildConfig.IS_MOBILE) "MiTVPlus-Movil" else "MiTVPlus-TV"}/${cu.mitvplus.raat.BuildConfig.VERSION_NAME}"
                    )
                    .build()
                DnsXResolver.executeCancellable(client, request).use { resp ->
                    val elapsed = System.currentTimeMillis() - start
                    val healthy = resp.code in 200..499
                    NetworkCheckResult(
                        label = label,
                        endpoint = displayEndpoint,
                        status = if (healthy) "Disponible" else "No disponible",
                        latencyMs = elapsed,
                        isHealthy = healthy
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                val elapsed = System.currentTimeMillis() - start
                NetworkCheckResult(
                    label = label,
                    endpoint = displayEndpoint,
                    status = "Sin conexión",
                    latencyMs = elapsed,
                    isHealthy = false
                )
            }
        }

        // Layer 4c: Live Playback Telemetry Snapshot if active/recorded
        val snap = LiveHlsBufferInterceptor.telemetrySnapshot()
        if (snap.manifestCount > 0L || snap.errorCount > 0 || snap.updatedAtMs > 0L) {
            val sniNote = if (snap.sniMaskActive) " · Camuflaje SNI" else ""
            val flipNote = if (snap.protocolFlipCount > 0) " · ${snap.protocolFlipCount} cambios HTTP/HTTPS" else ""
            results += NetworkCheckResult(
                label = "Telemetría de Reproducción En Vivo",
                endpoint = "HLS en tiempo real$sniNote$flipNote",
                status = "${snap.manifestCount} listas · ${snap.errorCount} errores",
                latencyMs = snap.avgLatencyMs,
                isHealthy = snap.manifestCount > 0L && snap.lastHttpStatus in listOf(0, 200)
            )
        }

        results
    }

    suspend fun resetPortalIdentity(): NetworkCheckResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val ok = runCatching { portalClient.resetIdentity() }.getOrDefault(false)
        val statusInfo = portalClient.status()
        val elapsed = System.currentTimeMillis() - start
        val modeDesc = when {
            !ok -> M3uAndCatalogParser.sanitizeUserErrorMessage(
                statusInfo.lastError,
                "No se pudo activar una nueva identidad de conexión"
            )
            statusInfo.isShared -> "Sesión renovada (cuenta de respaldo activa)"
            statusInfo.usesSeed -> "Sesión renovada (token de respaldo activo)"
            else -> "Identidad renovada correctamente"
        }
        NetworkCheckResult(
            label = "Nueva Identidad de Conexión",
            endpoint = "Sesión del catálogo y señales",
            status = modeDesc,
            latencyMs = elapsed,
            isHealthy = ok
        )
    }

    private fun isPortalOrBlockError(err: Throwable?): Boolean {
        var cur: Throwable? = err
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is MagisPortalClient.PortalException) {
                val code = cur.portalCode.lowercase()
                if (code == "portal100024" || code == "portal200001" ||
                    code.startsWith("aaa100") || code == "session" || code == "live" || code == "vod"
                ) {
                    return true
                }
            }
            val msg = cur.message.orEmpty().lowercase()
            if (msg.contains("portal100024") ||
                msg.contains("aaa100") ||
                msg.contains("401") ||
                msg.contains("403") ||
                msg.contains("410") ||
                msg.contains("451") ||
                msg.contains("licencia") ||
                msg.contains("sesión") ||
                msg.contains("sesion") ||
                msg.contains("token") ||
                msg.contains("bloque")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }
}
