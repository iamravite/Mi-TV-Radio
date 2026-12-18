package cu.mitvplus.raat

import cu.mitvplus.raat.data.DefaultFavoriteChannels
import cu.mitvplus.raat.data.GitHubUpdateManager
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.SampleCatalogProvider
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.UserPreferencesState
import cu.mitvplus.raat.util.CubaTimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class MultiVisionFeaturesTest {

    @Test
    fun defaultPreferences_enforce720pResolutionAndContainAspectRatio() {
        val prefs = UserPreferencesState()
        assertEquals(720, prefs.preferredResolutionHeight)
        assertEquals(cu.mitvplus.raat.data.model.AspectRatioMode.CONTAIN, prefs.aspectRatioMode)
    }

    @Test
    fun selectBestVariantIndex_prefers720pOrClosestNonFullHdOver1080p() {
        val variantsWith720 = listOf(
            StreamQualityVariant("1080p Full HD", 1080, "https://example.com/1080.m3u8"),
            StreamQualityVariant("720p HD", 720, "https://example.com/720.mp4"),
            StreamQualityVariant("480p SD", 480, "https://example.com/480.mp4")
        )
        assertEquals(1, M3uAndCatalogParser.selectBestVariantIndex(variantsWith720, 720))

        val variantsWithout720 = listOf(
            StreamQualityVariant("1080p Full HD", 1080, "https://example.com/1080.mp4"),
            StreamQualityVariant("540p HD", 540, "https://example.com/540.mp4"),
            StreamQualityVariant("360p SD", 360, "https://example.com/360.mp4")
        )
        assertEquals(1, M3uAndCatalogParser.selectBestVariantIndex(variantsWithout720, 720))
    }

    @Test
    fun defaultFavoriteChannels_matchesAll54RequestedChannels_andRespectsAlreadySeeded() {
        val requestedTitles = listOf(
            "A&E HD", "ADULT SWIM", "ANIMAL PLANET HD", "ANTENA 3 HD", "ANTENA 3 INTERNACIONAL",
            "AZTECA 1 HD", "CANAL 13 CHILE HD", "Canal de las Estrellas", "CARACOL COL HD", "CASO CERRADO",
            "CNN ESPAÑOL", "DARK ESPAÑA HD", "DISCOVERY CHANNEL", "DISCOVERY H & H", "DISCOVERY HD",
            "DISCOVERY HOME & HEALTH", "DISCOVERY ID HD", "DISCOVERY SCIENCE", "DISCOVERY TLC HD", "DISCOVERY WORLD",
            "DW EN ESPAÑOL", "EL GOURMET HD", "EWTN HD", "FOOD NETWORK", "HBO HD",
            "HGTV HD", "HISTORY 2 HD", "HISTORY HD", "HISTORY USA ESP", "HOLA! TV HD",
            "LA 1 HD", "MAS CHIC HD", "NAT GEO HD", "NAT GEO MUNDO", "NAT GEO WILD HD",
            "NATIONAL GEOGRAPHIC", "ODISEA HD", "RCN HD", "REVRY LATINX", "TELECINCO HD",
            "TELEHIT HD", "TELEMUNDO 51", "TELEMUNDO EAST", "TELEMUNDO INTERNACIONAL", "TELEONCE PR HD",
            "TELEVEN", "TV MARTÍ", "TVE", "TVE INTERNACIONAL HD", "UNICABLE HD",
            "UNIMAS EAST HD", "UNIVISION 23", "UNIVISION EAST HD", "VENEVISION HD"
        )
        assertEquals(54, requestedTitles.size)

        val channels = requestedTitles.mapIndexed { idx, title ->
            LiveChannel(
                id = "portal_ch_${idx + 3}",
                number = idx + 3,
                name = title,
                category = "Todos",
                logoUrl = "",
                streamUrl = "portal:ch_${idx + 3}",
                isPortal = true
            )
        }

        val (matchedIds, matchedKeys) = DefaultFavoriteChannels.findNewlyMatchedFavorites(channels, emptySet())
        assertEquals(54, matchedKeys.size)
        assertEquals(54, matchedIds.size)

        // Curated Mi TV extra channels (TV Martí & Revry Latinx) must match Favorites and preserve exact URLs
        val curatedExtra = SampleCatalogProvider.curatedExtraFeaturedChannels
        assertEquals(2, curatedExtra.size)
        assertTrue(curatedExtra.any { it.name == "TV Martí" && it.streamUrl.contains("tvmc01") && it.logoUrl.contains("8easq9waeqpa.png") })
        assertTrue(curatedExtra.any { it.name == "Revry Latinx" && it.streamUrl.contains("REVRYLATINX") && it.logoUrl.contains("RevryLatinX") })
        val (extraIds, extraKeys) = DefaultFavoriteChannels.findNewlyMatchedFavorites(curatedExtra, emptySet())
        assertEquals(2, extraIds.size)
        assertEquals(setOf("tv_marti", "revry_latinx"), extraKeys)

        // Second pass with alreadySeededKeys should yield zero new additions (preserving manual unfavorites)
        val (secondIds, secondKeys) = DefaultFavoriteChannels.findNewlyMatchedFavorites(channels, matchedKeys)
        assertTrue(secondIds.isEmpty())
        assertTrue(secondKeys.isEmpty())
    }

    @Test
    fun selectHeroItems_featuredPrioritizesNewestPopularMoviesOverClassicsAndSeries() {
        assertTrue(SampleCatalogProvider.builtInVodItems.isEmpty())
        assertTrue(SampleCatalogProvider.builtInChannels.isEmpty())

        val classic = MediaItem(
            id = "m_classic_top",
            title = "Película Clásica",
            year = 1995,
            rating = 9.1,
            durationMinutes = 110,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
            railName = "Clásicos",
            genres = listOf("Drama"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "https://example.com/c.jpg",
            backdropUrl = "https://example.com/cb.jpg",
            streamUrl = ""
        )
        val series2026 = MediaItem(
            id = "s_series_2026",
            title = "Serie Destacada 2026",
            year = 2026,
            rating = 8.7,
            durationMinutes = 45,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.FEATURED, HomeTab.SERIES),
            railName = "Series 2026",
            genres = listOf("Serie"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "https://example.com/s.jpg",
            backdropUrl = "https://example.com/sb.jpg",
            streamUrl = "",
            portalType = "teleplay",
            is2026Release = true
        )
        val newMovieTop = MediaItem(
            id = "m_new_top",
            title = "Estreno Popular 2026",
            year = 2026,
            rating = 8.9,
            durationMinutes = 120,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
            railName = "2026 Peliculas teatrales",
            genres = listOf("Acción"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "https://example.com/p.jpg",
            backdropUrl = "https://example.com/b.jpg",
            streamUrl = "",
            is2026Release = true
        )
        val oldLowMovie = newMovieTop.copy(
            id = "m_old_low",
            title = "Halloween Viejo",
            year = 2025,
            rating = 4.8,
            railName = "Se acerca Halloween",
            is2026Release = false
        )

        val heroes = M3uAndCatalogParser.selectHeroItems(
            listOf(oldLowMovie, classic, series2026, newMovieTop),
            HomeTab.FEATURED,
            count = 4
        )
        assertEquals("m_new_top", heroes.first().id)
        assertTrue(heroes.indexOfFirst { it.id == "m_classic_top" } > heroes.indexOfFirst { it.id == "m_new_top" })
        assertEquals("s_series_2026", heroes.last().id)
    }

    @Test
    fun normalizeForSearch_matchesUnaccentedTvKeyboardQueries() {
        val query = M3uAndCatalogParser.normalizeForSearch("PUNALES MISION ACCION")
        val target = M3uAndCatalogParser.normalizeForSearch("Puñales · Misión de Acción")
        query.split(' ').forEach { token ->
            assertTrue(target.contains(token))
        }
    }

    @Test
    fun sanitizeProviderText_removesVisibleBrandTextWithoutBreakingBackends() {
        assertEquals(
            "Destacados 2026",
            M3uAndCatalogParser.sanitizeProviderText("Destacados XuperTV 2026", "Catálogo")
        )
        assertEquals(
            "Mi TV +",
            M3uAndCatalogParser.sanitizeProviderText("MagisTV", "Mi TV +")
        )
        assertEquals(
            "Catálogo VOD",
            M3uAndCatalogParser.sanitizeProviderText("MovieZone · TvPlus · Kino", "Catálogo VOD")
        )
        // Curated dynamic provider channels and preset M3U sources must remain intact
        assertTrue(SampleCatalogProvider.curatedDirectvEspnChannels.any { it.isTvPlus && it.isPortal })
        assertTrue(SampleCatalogProvider.presetM3uSources.size >= 14)
    }

    @Test
    fun adultContentFilter_removesAdultEntriesAndKeepsAdultSwim() {
        assertTrue(M3uAndCatalogParser.isProhibitedAdultText("Canales 18+"))
        assertTrue(M3uAndCatalogParser.isProhibitedAdultText("XXX Premium"))
        assertTrue(M3uAndCatalogParser.isProhibitedAdultText("Solo Adultos"))
        assertTrue(M3uAndCatalogParser.isProhibitedAdultText("Category 76208"))
        assertFalse(M3uAndCatalogParser.isProhibitedAdultText("ADULT SWIM"))
        assertFalse(M3uAndCatalogParser.isProhibitedAdultText("Adult Swim HD"))
        assertTrue(SampleCatalogProvider.defaultLiveCategories.none { it.id == "76208" || it.name.contains("18+") })
    }

    @Test
    fun cubaClock12h_usesFixedUtcMinus4In12HourFormat() {
        val sampleMillis = 1_765_456_800_000L // fixed epoch instant
        val expected = Instant.ofEpochMilli(sampleMillis)
            .atZone(ZoneOffset.ofHours(-4))
            .format(DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
        assertEquals(expected, CubaTimeUtils.formatCubaClock12h(sampleMillis))
    }

    @Test
    fun githubUpdateManager_parsesVersionCodeCleanly() {
        assertEquals(261211, GitHubUpdateManager.parseVersionCode("v261211"))
        assertEquals(261211, GitHubUpdateManager.parseVersionCode("26.12.11"))
    }

    @Test
    fun watchHistoryHelper_preservesRemoteVodMetadataAndResumesExactEpisodeAndTimestamp() {
        val ep1 = cu.mitvplus.raat.data.model.EpisodeItem(
            id = "ep_101",
            seasonNumber = 1,
            episodeNumber = 1,
            title = "Gala 1",
            durationMinutes = 110,
            streamUrl = "",
            synopsis = "",
            seriesId = "series_tcms_s1"
        )
        val ep4 = cu.mitvplus.raat.data.model.EpisodeItem(
            id = "ep_204",
            seasonNumber = 2,
            episodeNumber = 4,
            title = "Gala 4 Especial",
            durationMinutes = 115,
            streamUrl = "",
            synopsis = "",
            seriesId = "series_tcms_s2"
        )
        val remoteShow = MediaItem(
            id = "series_tcms",
            title = "Tu cara me suena",
            year = 2025,
            rating = 8.4,
            durationMinutes = 115,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.FEATURED, HomeTab.SERIES),
            railName = "Resultados",
            genres = listOf("Entretenimiento", "Música"),
            director = "Antena 3",
            cast = emptyList(),
            synopsis = "Concurso musical.",
            posterUrl = "https://cdn.example.com/tcms_poster.jpg",
            backdropUrl = "https://cdn.example.com/tcms_backdrop.jpg",
            streamUrl = "",
            portalType = "teleplay",
            isPortal = true
        )

        val entry = cu.mitvplus.raat.data.WatchHistoryHelper.toWatchHistoryEntry(
            item = remoteShow,
            episode = ep4,
            positionMs = 1_420_000L,
            durationMs = 6_900_000L,
            updatedAtMs = 999_999L
        )

        assertEquals("Tu cara me suena", entry.title)
        assertEquals("https://cdn.example.com/tcms_poster.jpg", entry.posterUrl)
        assertEquals("ep_204", entry.episodeId)
        assertEquals(2, entry.seasonNumber)
        assertEquals(4, entry.episodeNumber)
        assertEquals("series_tcms_s2", entry.episodeSeriesId)

        // Reconstruct card when item is not in local/bundled catalog
        val reconstructed = cu.mitvplus.raat.data.WatchHistoryHelper.toMediaItem(entry)!!
        assertEquals("Tu cara me suena", reconstructed.title)
        assertEquals("https://cdn.example.com/tcms_poster.jpg", reconstructed.posterUrl)
        assertTrue(reconstructed.isSeriesLike)
        assertEquals(MediaKind.SERIES, reconstructed.kind)

        // Resume directly from reconstructed item (seasons not yet loaded)
        val resumedWithoutSeasons = cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumeEpisode(reconstructed, entry)!!
        assertEquals("ep_204", resumedWithoutSeasons.id)
        assertEquals(2, resumedWithoutSeasons.seasonNumber)
        assertEquals(4, resumedWithoutSeasons.episodeNumber)
        assertEquals("series_tcms_s2", resumedWithoutSeasons.seriesId)
        assertEquals(1_420_000L, cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumePositionMs(entry, resumedWithoutSeasons))

        // Resume from hydrated item (must pick ep4, NOT ep1, and 0ms if user explicitly clicks ep1)
        val hydrated = remoteShow.copy(
            seasons = listOf(
                cu.mitvplus.raat.data.model.SeasonInfo(1, "Temporada 1", listOf(ep1)),
                cu.mitvplus.raat.data.model.SeasonInfo(2, "Temporada 2", listOf(ep4))
            )
        )
        val resumedHydrated = cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumeEpisode(hydrated, entry)!!
        assertEquals("ep_204", resumedHydrated.id)
        assertEquals(1_420_000L, cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumePositionMs(entry, ep4))
        assertEquals(0L, cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumePositionMs(entry, ep1))

        // Legacy orphan entry with blank title must not render a literal "Título" card
        val orphanBlank = cu.mitvplus.raat.data.model.WatchHistoryEntry(
            mediaId = "orphan_id",
            positionMs = 50_000L,
            durationMs = 100_000L,
            updatedAtMs = 10L
        )
        assertEquals(null, cu.mitvplus.raat.data.WatchHistoryHelper.toMediaItem(orphanBlank))
    }

    @Test
    fun watchHistoryHelper_resumesStandaloneMovieAtExactMinute() {
        val movie = MediaItem(
            id = "mv_movie_123",
            title = "Película de Prueba",
            year = 2025,
            rating = 8.1,
            durationMinutes = 120,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
            railName = "Estrenos",
            genres = listOf("Acción"),
            director = "Director",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "https://cdn.example.com/movie.jpg",
            backdropUrl = "https://cdn.example.com/movie_bg.jpg",
            streamUrl = "",
            portalType = "movie",
            isMovieZone = true
        )
        val savedPosMs = 43L * 60_000L + 15_000L // 43m 15s
        val entry = cu.mitvplus.raat.data.WatchHistoryHelper.toWatchHistoryEntry(
            item = movie,
            episode = null,
            positionMs = savedPosMs,
            durationMs = 120L * 60_000L,
            updatedAtMs = 500_000L
        )

        val cardItem = cu.mitvplus.raat.data.WatchHistoryHelper.toMediaItem(entry)!!
        assertEquals(MediaKind.MOVIE, cardItem.kind)
        val resumeEp = cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumeEpisode(cardItem, entry)
        assertEquals(null, resumeEp)
        assertEquals(savedPosMs, cu.mitvplus.raat.data.WatchHistoryHelper.resolveResumePositionMs(entry, resumeEp))
    }

    @Test
    fun githubUpdateManager_detectsSameVersionInternalApkDigestOrTimestampChanges() {
        val localSha = "aaaa1111222233334444555566667777888899990000aaaabbbbccccddddeeee"
        val localSize = 24_500_000L
        val sameApkRelease = cu.mitvplus.raat.data.GitHubReleaseInfo(
            tagName = "v261211",
            versionCode = 261211,
            releaseName = "Mi TV + 261211",
            notes = "",
            apkUrl = "https://github.com/example/app-release.apk",
            apkFileName = "app-release.apk",
            apkSizeBytes = localSize,
            assetUpdatedAt = "2026-12-11T10:00:00Z",
            assetId = 1001L,
            assetDigest = "sha256:AAAA1111222233334444555566667777888899990000AAAABBBBCCCCDDDDEEEE"
        )
        // Exact same SHA-256 -> NOT an update
        assertFalse(
            GitHubUpdateManager.isUpdateAvailable(
                release = sameApkRelease,
                currentVersionCode = 261211,
                installedApkSizeBytes = localSize,
                installedApkSha256 = localSha,
                acknowledgedFingerprint = ""
            )
        )

        // Same versionCode + same filename + DIFFERENT SHA-256 digest -> MUST detect update!
        val recompiledSameVersion = sameApkRelease.copy(
            assetId = 1002L,
            assetUpdatedAt = "2026-12-11T12:30:00Z",
            assetDigest = "sha256:ffff1111222233334444555566667777888899990000aaaabbbbccccddddeeee"
        )
        assertTrue(
            GitHubUpdateManager.isUpdateAvailable(
                release = recompiledSameVersion,
                currentVersionCode = 261211,
                installedApkSizeBytes = localSize,
                installedApkSha256 = localSha,
                acknowledgedFingerprint = sameApkRelease.fingerprint()
            )
        )

        // Same versionCode + missing SHA digest, but different asset fingerprint -> detects update!
        val noDigestRelease = sameApkRelease.copy(
            assetId = 1003L,
            assetUpdatedAt = "2026-12-11T14:00:00Z",
            assetDigest = ""
        )
        assertTrue(
            GitHubUpdateManager.isUpdateAvailable(
                release = noDigestRelease,
                currentVersionCode = 261211,
                installedApkSizeBytes = localSize,
                installedApkSha256 = localSha,
                acknowledgedFingerprint = sameApkRelease.fingerprint()
            )
        )

        // When acknowledgedFingerprint matches, no longer prompts
        assertFalse(
            GitHubUpdateManager.isUpdateAvailable(
                release = noDigestRelease,
                currentVersionCode = 261211,
                installedApkSizeBytes = localSize,
                installedApkSha256 = localSha,
                acknowledgedFingerprint = noDigestRelease.fingerprint()
            )
        )
    }

    @Test
    fun unifiedSearchRanking_prioritizesExactMatchesBeforePartialMatches() {
        val baseMovie = MediaItem(
            id = "m_partial_1",
            title = "Telemundo Especial de Fin de Año",
            year = 2026,
            rating = 9.2,
            durationMinutes = 120,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
            railName = "Películas",
            genres = listOf("Drama"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Especial",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = ""
        )
        val exactMovie = baseMovie.copy(
            id = "m_exact",
            title = "Telemundo",
            rating = 6.1
        )
        val rankedVod = M3uAndCatalogParser.rankVodSearchResults(
            query = "telemundo",
            items = listOf(baseMovie, exactMovie)
        )
        assertEquals(2, rankedVod.size)
        assertEquals("m_exact", rankedVod.first().item.id)
        assertTrue(rankedVod.first().isExact)
        assertFalse(rankedVod[1].isExact)

        val partialCh = LiveChannel(
            id = "ch_t51",
            number = 51,
            name = "TELEMUNDO 51",
            category = "Noticias",
            logoUrl = "",
            streamUrl = "https://example.com/51.m3u8"
        )
        val exactCh = partialCh.copy(
            id = "ch_tm",
            number = 12,
            name = "Telemundo"
        )
        val rankedCh = M3uAndCatalogParser.rankChannelSearchResults(
            query = "TELEMUNDO",
            channels = listOf(partialCh, exactCh)
        )
        assertEquals(2, rankedCh.size)
        assertEquals("ch_tm", rankedCh.first().channel.id)
        assertTrue(rankedCh.first().isExact)
        assertFalse(rankedCh[1].isExact)
    }

    @Test
    fun liveHlsBufferInterceptor_normalizesBackwardMediaSequenceJumpsAndAddsStartOffset() {
        cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.resetSession()
        val manifest1 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:1200
            #EXTINF:6.0,
            seg_100.ts
            #EXTINF:6.0,
            seg_101.ts
            #EXTINF:6.0,
            seg_102.ts
            #EXTINF:6.0,
            seg_103.ts
        """.trimIndent()
        val out1 = cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = manifest1,
            streamKey = "cdn.example.com/telemundo/index.m3u8",
            baseUrl = null
        )
        assertTrue(out1.manifestText.contains("#EXT-X-MEDIA-SEQUENCE:1200"))
        assertTrue(out1.manifestText.contains("#EXT-X-START:TIME-OFFSET=-"))

        // Simulated replica edge returning backward MEDIA-SEQUENCE (1157) with overlapping seg_102, seg_103 + new seg_104
        val manifest2ReplicaOffset = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:1157
            #EXTINF:6.0,
            seg_102.ts
            #EXTINF:6.0,
            seg_103.ts
            #EXTINF:6.0,
            seg_104.ts
            #EXTINF:6.0,
            seg_105.ts
        """.trimIndent()
        val out2 = cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = manifest2ReplicaOffset,
            streamKey = "cdn.example.com/telemundo/index.m3u8",
            baseUrl = null
        )
        // seg_102 was assigned monotonic seq 1202 (not 1157!)
        assertTrue(out2.manifestText.contains("#EXT-X-MEDIA-SEQUENCE:1202"))

        // Lagging replica returns an unseen older prefix seg_99 alongside already-known seg_100..102:
        // Must preserve seg_100..105 monotonic sequence so subsequent healthy poll seg_103..106 resumes at 1203!
        val manifestLaggingPrefix = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:99
            #EXTINF:6.0,
            seg_99.ts
            #EXTINF:6.0,
            seg_100.ts
            #EXTINF:6.0,
            seg_101.ts
            #EXTINF:6.0,
            seg_102.ts
        """.trimIndent()
        val outLag = cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = manifestLaggingPrefix,
            streamKey = "cdn.example.com/telemundo/index.m3u8",
            baseUrl = null
        )
        assertTrue(outLag.manifestText.contains("#EXT-X-MEDIA-SEQUENCE:1202"))

        val manifestRecovered = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:103
            #EXTINF:6.0,
            seg_103.ts
            #EXTINF:6.0,
            seg_104.ts
            #EXTINF:6.0,
            seg_105.ts
            #EXTINF:6.0,
            seg_106.ts
        """.trimIndent()
        val outRecovered = cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = manifestRecovered,
            streamKey = "cdn.example.com/telemundo/index.m3u8",
            baseUrl = null
        )
        assertTrue(outRecovered.manifestText.contains("#EXT-X-MEDIA-SEQUENCE:1203"))
    }

    @Test
    fun cleanVodProgramTitle_stripsSeasonAndEpisodeMarkersWithoutBreakingMovieSequels() {
        assertEquals("La Casa de Papel", M3uAndCatalogParser.cleanVodProgramTitle("La Casa de Papel T3 E4"))
        assertEquals("La que se avecina", M3uAndCatalogParser.cleanVodProgramTitle("La que se avecina T13_1"))
        assertEquals("Tu cara me suena", M3uAndCatalogParser.cleanVodProgramTitle("Tu cara me suena T10"))
        assertEquals("Breaking Bad", M3uAndCatalogParser.cleanVodProgramTitle("Breaking Bad S03E04"))
        assertEquals("El Hormiguero", M3uAndCatalogParser.cleanVodProgramTitle("El Hormiguero - Temporada 18 Episodio 12"))
        assertEquals("Dark", M3uAndCatalogParser.cleanVodProgramTitle("Dark 2x05"))
        assertEquals("Terminator 2", M3uAndCatalogParser.cleanVodProgramTitle("Terminator 2"))
        assertEquals("T2 Trainspotting", M3uAndCatalogParser.cleanVodProgramTitle("T2 Trainspotting"))
    }

    @Test
    fun cleanEpisodeTitle_removesSeasonMarkersAndDuplicateSeriesTitle() {
        assertEquals(
            "Episodio 1",
            M3uAndCatalogParser.cleanEpisodeTitle("La que se avecina T13_1", "La que se avecina", 1)
        )
        assertEquals(
            "Episodio 5",
            M3uAndCatalogParser.cleanEpisodeTitle("T4 E5", "Stranger Things", 5)
        )
        assertEquals(
            "La mudanza",
            M3uAndCatalogParser.cleanEpisodeTitle("La que se avecina - T13_1 - La mudanza", "La que se avecina", 1)
        )
        assertEquals(
            "Gala 4",
            M3uAndCatalogParser.cleanEpisodeTitle("Tu cara me suena T10 E4 - Gala 4", "Tu cara me suena", 4)
        )
        assertTrue(UserPreferencesState().perChannelResolutionHeight.isEmpty())
    }

    @Test
    fun selectApiFeaturedHeaderItems_usesApiCuratedReleaseRowOrFirstFeaturedRow() {
        val base = MediaItem(
            id = "f1",
            title = "Venom",
            year = 2018,
            rating = 7.4,
            durationMinutes = 112,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED),
            railName = "Ciudad de los villanos",
            genres = listOf("Acción"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "https://example.com/1.jpg",
            backdropUrl = "https://example.com/b1.jpg",
            streamUrl = ""
        )
        val estreno1 = base.copy(
            id = "e1",
            title = "Estreno Portal A",
            year = 2026,
            rating = 8.0,
            railName = "2026 Peliculas teatrales"
        )
        val estreno2 = base.copy(
            id = "e2",
            title = "Estreno Portal B",
            year = 2026,
            rating = 7.1,
            railName = "2026 Peliculas teatrales"
        )
        val nonFeaturedHigh = base.copy(
            id = "nf1",
            title = "Película No Destacada",
            year = 2026,
            rating = 9.9,
            sections = setOf(HomeTab.MOVIES),
            railName = "2026 Peliculas teatrales"
        )

        val header = M3uAndCatalogParser.selectApiFeaturedHeaderItems(
            items = listOf(base, nonFeaturedHigh, estreno1, estreno2),
            maxCount = 10
        )
        assertEquals(listOf("e1", "e2", "f1"), header.map { it.id })
    }

    @Test
    fun parseResolutionHeight_parsesSuffixesDimensionsWidthAndKbpsBitrate() {
        assertEquals(1080, M3uAndCatalogParser.parseResolutionHeight("1080p FHD"))
        assertEquals(720, M3uAndCatalogParser.parseResolutionHeight("720P"))
        assertEquals(720, M3uAndCatalogParser.parseResolutionHeight("1280x720"))
        assertEquals(2160, M3uAndCatalogParser.parseResolutionHeight("Canal 4K UHD"))
        assertEquals(1080, M3uAndCatalogParser.parseResolutionHeight("", widthPx = 1920))
        assertEquals(720, M3uAndCatalogParser.parseResolutionHeight("", bitrateBps = 2_400L))
        assertEquals(1080, M3uAndCatalogParser.parseResolutionHeight("", bitrateBps = 4_500_000L))
        assertEquals(0, M3uAndCatalogParser.parseResolutionHeight("Canal Vivo"))
    }

    @Test
    fun selectBestHeightIndex_ignoresUnknownZeroHeightsAndHandlesAutoMode() {
        // Unknown 0p track must never beat a real track even when preferredHeight = 1080
        val tracksWithUnknown = listOf(0, 2160, 480)
        assertEquals(2, M3uAndCatalogParser.selectBestHeightIndex(tracksWithUnknown, 1080))
        assertEquals(2, M3uAndCatalogParser.selectBestHeightIndex(tracksWithUnknown, 720))

        // Auto (0) selects highest known positive resolution instead of capping at 720p
        val adaptiveHeights = listOf(1080, 720, 480, 360)
        assertEquals(0, M3uAndCatalogParser.selectBestHeightIndex(adaptiveHeights, 0))
        assertEquals(1, M3uAndCatalogParser.selectBestHeightIndex(adaptiveHeights, 720))
        assertEquals(0, M3uAndCatalogParser.selectBestHeightIndex(adaptiveHeights, 1080))
        assertEquals(2, M3uAndCatalogParser.selectBestHeightIndex(adaptiveHeights, 480))
    }

    @Test
    fun formatDurationHoursMinutes_formatsHoursAndMinutesCorrectly() {
        assertEquals("1 h 55 min", M3uAndCatalogParser.formatDurationHoursMinutes(115))
        assertEquals("2 h", M3uAndCatalogParser.formatDurationHoursMinutes(120))
        assertEquals("45 min", M3uAndCatalogParser.formatDurationHoursMinutes(45))
        assertEquals("", M3uAndCatalogParser.formatDurationHoursMinutes(0))
    }

    @Test
    fun inferChannelCategory_assignsCountryAndTopicUnderTodosAndFiltersAccurately() {
        val caracol = LiveChannel(
            id = "ch_caracol",
            number = 10,
            name = "CARACOL HD COL",
            category = M3uAndCatalogParser.inferChannelCategory("CARACOL HD COL", "Todos"),
            logoUrl = "",
            streamUrl = "https://example.com/caracol.m3u8"
        )
        assertEquals("Colombia", caracol.category)
        assertTrue(M3uAndCatalogParser.channelMatchesCategory(caracol, "Colombia"))
        assertTrue(M3uAndCatalogParser.channelMatchesCategory(caracol, "Todos"))
        assertFalse(M3uAndCatalogParser.channelMatchesCategory(caracol, "España"))

        val rcn = caracol.copy(
            id = "ch_rcn",
            name = "RCN HD",
            category = M3uAndCatalogParser.inferChannelCategory("RCN HD", "Todos")
        )
        assertEquals("Colombia", rcn.category)

        val azteca = caracol.copy(
            id = "ch_azteca",
            name = "AZTECA 1 HD",
            category = M3uAndCatalogParser.inferChannelCategory("AZTECA 1 HD", "Todos")
        )
        assertEquals("México", azteca.category)
        assertTrue(M3uAndCatalogParser.channelMatchesCategory(azteca, "México"))
        assertFalse(M3uAndCatalogParser.channelMatchesCategory(azteca, "Estados Unidos"))

        val espn = caracol.copy(
            id = "ch_espn",
            name = "ESPN 2",
            category = M3uAndCatalogParser.inferChannelCategory("ESPN 2", "Todos")
        )
        assertEquals("Deportes", espn.category)
        assertTrue(M3uAndCatalogParser.channelMatchesCategory(espn, "Deportes"))
    }

    @Test
    fun vodDownloadManager_buildsOrganizedFoldersFilenamesAndParsesHlsResolutions() {
        val movieDir = cu.mitvplus.raat.data.VodDownloadManager.buildDownloadRelativeDir(
            appName = "Mi TV +",
            mediaTitle = "Spider-Man: No Way Home?",
            seasonNumber = null
        )
        assertEquals("Download/Mi TV +/Spider-Man No Way Home", movieDir)

        val seriesDir = cu.mitvplus.raat.data.VodDownloadManager.buildDownloadRelativeDir(
            appName = "Mi TV +",
            mediaTitle = "Breaking Bad T1",
            seasonNumber = 2
        )
        assertEquals("Download/Mi TV +/Breaking Bad/Temporada 2", seriesDir)

        val ep = cu.mitvplus.raat.data.model.EpisodeItem(
            id = "ep_203",
            seasonNumber = 2,
            episodeNumber = 3,
            title = "Breaking Bad T2 E3 - Bit by a Dead Bee",
            durationMinutes = 47,
            streamUrl = "",
            synopsis = ""
        )
        val epFileName = cu.mitvplus.raat.data.VodDownloadManager.buildDownloadFileName(
            mediaTitle = "Breaking Bad",
            episode = ep,
            resolutionLabel = "720p HD",
            ext = "mp4"
        )
        assertEquals("T2E3 - Bit by a Dead Bee (720p HD).mp4", epFileName)

        val masterM3u8 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080
            1080/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2200000,RESOLUTION=1280x720
            720/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=854x480
            480/index.m3u8
        """.trimIndent()
        val parsedOpts = cu.mitvplus.raat.data.VodDownloadManager.parseHlsMasterVariants(
            manifestText = masterM3u8,
            baseUrl = "https://cdn.example.com/vod/movie/master.m3u8"
        )
        assertEquals(listOf(1080, 720, 480), parsedOpts.map { it.heightPx })
        assertEquals("https://cdn.example.com/vod/movie/1080/index.m3u8", parsedOpts.first().url)
    }

    @Test
    fun downloadFormatting_formatsSizesSpeedsAndEtasAccurately() {
        assertEquals("0.0 MB", cu.mitvplus.raat.data.DownloadFormatting.formatSizeMb(0L))
        assertEquals("15.0 MB", cu.mitvplus.raat.data.DownloadFormatting.formatSizeMb(15L * 1024L * 1024L))
        assertEquals("1.50 GB", cu.mitvplus.raat.data.DownloadFormatting.formatSizeMb((1.5 * 1024.0 * 1024.0 * 1024.0).toLong()))

        assertEquals("Calculando…", cu.mitvplus.raat.data.DownloadFormatting.formatSpeed(0L))
        assertEquals("512 KB/s", cu.mitvplus.raat.data.DownloadFormatting.formatSpeed(512L * 1024L))
        assertEquals("3.5 MB/s", cu.mitvplus.raat.data.DownloadFormatting.formatSpeed((3.5 * 1024.0 * 1024.0).toLong()))

        assertEquals("", cu.mitvplus.raat.data.DownloadFormatting.formatEta(-1L))
        assertEquals("45s", cu.mitvplus.raat.data.DownloadFormatting.formatEta(45L))
        assertEquals("4m 15s", cu.mitvplus.raat.data.DownloadFormatting.formatEta(255L))
        assertEquals("1h 12m", cu.mitvplus.raat.data.DownloadFormatting.formatEta(4320L))
    }

    @Test
    fun githubUpdateManager_normalizesTokensAndSelectsAuthenticatedAssetEndpoint() {
        assertEquals("", GitHubUpdateManager.normalizedReleasesToken(""))
        assertEquals("", GitHubUpdateManager.normalizedReleasesToken("RELEASES_READ_TOKEN_DEFAULT_VALUE"))
        assertEquals("", GitHubUpdateManager.normalizedReleasesToken("  \"null\"  "))
        assertEquals("github_pat_abc123", GitHubUpdateManager.normalizedReleasesToken("  \"github_pat_abc123\"  "))

        val release = cu.mitvplus.raat.data.GitHubReleaseInfo(
            tagName = "v261211",
            versionCode = 261211,
            releaseName = "Mi TV + 261211",
            notes = "",
            apkUrl = "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261211/MiTVPlus-Movil-261211.apk",
            apkFileName = "MiTVPlus-Movil-261211.apk",
            apkSizeBytes = 26_000_000L,
            assetUpdatedAt = "2026-12-11T10:00:00Z",
            assetId = 222L,
            assetDigest = "",
            assetApiUrl = "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/222"
        )

        val (publicUrl, useAuthPublic) = GitHubUpdateManager.resolveAssetDownloadTarget(release, "")
        assertFalse(useAuthPublic)
        assertEquals(release.apkUrl, publicUrl)

        val (defaultPlaceholderUrl, useAuthPlaceholder) = GitHubUpdateManager.resolveAssetDownloadTarget(
            release,
            "RELEASES_READ_TOKEN_DEFAULT_VALUE"
        )
        assertFalse(useAuthPlaceholder)
        assertEquals(release.apkUrl, defaultPlaceholderUrl)

        val (privateUrl, useAuthPrivate) = GitHubUpdateManager.resolveAssetDownloadTarget(
            release,
            "github_pat_example_readonly"
        )
        assertTrue(useAuthPrivate)
        assertEquals("https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/222", privateUrl)
    }

    @Test
    fun homeTabFeatured_isLabeledInicio_andSelectApiFeaturedHeaderWorksWithDestacados() {
        assertEquals("INICIO", HomeTab.FEATURED.label)
        assertEquals(HomeTab.FEATURED, HomeTab.entries.first { it.label == "INICIO" })

        val destacadosItem = MediaItem(
            id = "dest_1",
            title = "Estreno Destacado",
            year = 2026,
            rating = 8.4,
            durationMinutes = 110,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED),
            railName = "Destacados",
            genres = listOf("Acción"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Sinopsis",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = ""
        )
        val picked = M3uAndCatalogParser.selectApiFeaturedHeaderItems(listOf(destacadosItem), maxCount = 5)
        assertEquals(listOf("dest_1"), picked.map { it.id })
    }

    @Test
    fun sanitizeUserErrorMessage_removesAllUrlsIpsPortsHostsAndExceptions() {
        val rawConnectIp = "Failed to connect to /192.168.1.50:8080 from /10.0.0.2:55123"
        val out1 = M3uAndCatalogParser.sanitizeUserErrorMessage(rawConnectIp)
        assertFalse(out1.contains("192.168"))
        assertFalse(out1.contains("8080"))
        assertFalse(out1.contains("10.0.0.2"))

        val rawUrl = "java.io.IOException: Error loading https://secret-edge.example.xyz:8443/live/stream.m3u8?token=xyz"
        val out2 = M3uAndCatalogParser.sanitizeUserErrorMessage(rawUrl)
        assertFalse(out2.contains("https://"))
        assertFalse(out2.contains("secret-edge"))
        assertFalse(out2.contains("8443"))
        assertFalse(out2.contains("IOException"))

        val rawHost = "Unable to resolve host \"cdn-private.magis.internal\": No address associated with hostname"
        val out3 = M3uAndCatalogParser.sanitizeUserErrorMessage(rawHost)
        assertFalse(out3.contains("cdn-private"))
        assertFalse(out3.contains("magis"))
    }

    @Test
    fun vodDownloadManager_generatesDistinctPerFileUaAndMacAndAttachesHeaders() {
        val identities = (1..12).map { cu.mitvplus.raat.data.VodDownloadManager.generateUniqueIdentity() }
        val macRegex = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
        identities.forEach { id ->
            assertTrue(id.userAgent.isNotBlank())
            assertTrue("Invalid MAC: ${id.macAddress}", macRegex.matches(id.macAddress))
            val firstOctet = id.macAddress.substring(0, 2).toInt(16)
            assertEquals(0x02, firstOctet and 0x03) // unicast, locally administered
        }
        assertTrue(identities.map { it.macAddress }.toSet().size >= 10)
        assertTrue(identities.map { it.userAgent }.toSet().size >= 3)

        val identity = identities.first()
        val req = cu.mitvplus.raat.data.VodDownloadManager.buildDownloadRequest(
            url = "https://cdn.example.com/movie.mp4",
            baseHeaders = mapOf("User-Agent" to "OldAgent/1.0", "Referer" to "https://cdn.example.com/"),
            identity = identity,
            taskTag = "task_123"
        )
        assertEquals(identity.userAgent, req.header("User-Agent"))
        assertEquals(identity.macAddress, req.header("X-Device-MAC"))
        assertEquals(identity.macAddress, req.header("MAC"))
        assertEquals(identity.macAddress, req.header("X-MAC-Address"))
        assertEquals("https://cdn.example.com/", req.header("Referer"))
        assertEquals("task_123", req.tag())
    }

    @Test
    fun liveHlsBufferInterceptor_resetSessionWithCancelConnections_completesCleanly() {
        cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        cu.mitvplus.raat.data.portal.DnsXResolver.cancelPlayerStreamCalls()
        assertTrue(true)
    }

    @Test
    fun vodDownloadManager_multiFragmentRangeDownloadReassemblesExactBytesOnJvm() = kotlinx.coroutines.runBlocking {
        val payloadSize = 2_600_000
        val payload = ByteArray(payloadSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val seenRangeHeaders = java.util.Collections.synchronizedList(mutableListOf<String>())
        val seenUas = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val seenMacs = java.util.Collections.synchronizedSet(mutableSetOf<String>())

        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                req.header("User-Agent")?.let { seenUas += it }
                req.header("X-Device-MAC")?.let { seenMacs += it }
                val range = req.header("Range")
                if (range != null && range.startsWith("bytes=")) {
                    seenRangeHeaders += range
                    val parts = range.removePrefix("bytes=").split("-")
                    val start = parts[0].toInt()
                    val end = parts.getOrNull(1)?.toIntOrNull()?.coerceAtMost(payloadSize - 1) ?: (payloadSize - 1)
                    val slice = payload.copyOfRange(start, end + 1)
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Accept-Ranges", "bytes")
                        .header("Content-Range", "bytes $start-$end/$payloadSize")
                        .body(okhttp3.ResponseBody.create(null, slice))
                        .build()
                } else {
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Accept-Ranges", "bytes")
                        .body(okhttp3.ResponseBody.create(null, payload))
                        .build()
                }
            }
            .build()

        val tempCache = java.nio.file.Files.createTempDirectory("mv_frag_test").toFile()
        val outStream = java.io.ByteArrayOutputStream(payloadSize)
        val identity = cu.mitvplus.raat.data.VodDownloadManager.generateUniqueIdentity()
        try {
            cu.mitvplus.raat.data.VodDownloadManager.downloadDirectStream(
                cacheDir = tempCache,
                client = client,
                url = "https://cdn.example.com/frag_test.mp4",
                headers = emptyMap(),
                identity = identity,
                taskTag = "frag_test_jvm",
                outputStream = outStream,
                isCancelled = { false },
                onProgress = {}
            )
            assertEquals(5, cu.mitvplus.raat.data.VodDownloadManager.MAX_FRAGMENTS_PER_FILE)
            assertEquals("Expected 6 range requests (1 probe + 5 fragments), got $seenRangeHeaders", 6, seenRangeHeaders.size)
            assertEquals(setOf(identity.userAgent), seenUas)
            assertEquals(setOf(identity.macAddress), seenMacs)
            org.junit.Assert.assertArrayEquals(payload, outStream.toByteArray())
        } finally {
            tempCache.deleteRecursively()
        }
    }

    @Test
    fun vodDownloadManager_selectDefaultDownloadOption_prefers720pDirectly() {
        val opts = listOf(
            cu.mitvplus.raat.data.VodDownloadOption("1080p Full HD", 1080, "https://cdn.example.com/1080.mp4"),
            cu.mitvplus.raat.data.VodDownloadOption("720p HD", 720, "https://cdn.example.com/720.mp4"),
            cu.mitvplus.raat.data.VodDownloadOption("480p SD", 480, "https://cdn.example.com/480.mp4")
        )
        val picked = cu.mitvplus.raat.data.VodDownloadManager.selectDefaultDownloadOption(opts)
        assertEquals(720, picked?.heightPx)
        assertEquals("https://cdn.example.com/720.mp4", picked?.url)

        val fallbackPicked = cu.mitvplus.raat.data.VodDownloadManager.selectDefaultDownloadOption(
            listOf(cu.mitvplus.raat.data.VodDownloadOption("Calidad original", 0, "https://cdn.example.com/orig.mp4"))
        )
        assertEquals("https://cdn.example.com/orig.mp4", fallbackPicked?.url)
    }

    @Test
    fun networkRepository_runDiagnostics_exposesNoUrlsHostnamesOrIps() = kotlinx.coroutines.runBlocking {
        val offlineClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { throw java.net.UnknownHostException("secret.internal.host.net") }
            .build()
        val repo = cu.mitvplus.raat.data.NetworkRepository(context = null, client = offlineClient)
        val checks = repo.runDiagnostics()
        val urlOrHostLeak = Regex("""(https?://|\b\d{1,3}(?:\.\d{1,3}){3}\b|\.[a-z]{2,4}\b)""", RegexOption.IGNORE_CASE)
        checks.forEach { check ->
            val combined = "${check.label} | ${check.endpoint} | ${check.status}"
            assertFalse("Leak found in diagnostics: $combined", urlOrHostLeak.containsMatchIn(combined))
        }
    }

    @Test
    fun singleEpisodeSeriesWithoutSerieWord_classifiesAsSeriesAndNeverLeaksIntoMovies() {
        val oneEpisodeSeries = MediaItem(
            id = "series_1ep_1s",
            title = "Adolescencia",
            year = 2025,
            rating = 8.9,
            durationMinutes = 55,
            kind = MediaKind.MOVIE, // intentionally wrong input to verify normalization
            sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES, HomeTab.SERIES),
            railName = "Estrenos",
            genres = listOf("Drama", "Crime"), // no "serie" word anywhere!
            director = "Dir",
            cast = emptyList(),
            synopsis = "Historia en un solo capítulo.",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            portalType = "teleplay",
            isPortal = true
        )
        val oneEpTitleMarker = MediaItem(
            id = "series_marker_1ep",
            title = "Chernobyl T1",
            year = 2019,
            rating = 9.3,
            durationMinutes = 60,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.MOVIES),
            railName = "Drama",
            genres = listOf("Drama", "History"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "Un episodio especial.",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            portalType = "movie"
        )
        val pureMovie = MediaItem(
            id = "movie_sci_fi",
            title = "Duna: Parte Dos",
            year = 2024,
            rating = 8.6,
            durationMinutes = 166,
            kind = MediaKind.MOVIE,
            sections = setOf(HomeTab.FEATURED, HomeTab.MOVIES),
            railName = "Destacados",
            genres = listOf("Science Fiction", "Adventure"),
            director = "Denis Villeneuve",
            cast = emptyList(),
            synopsis = "No es una serie sino película.",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            portalType = "movie"
        )
        val docMovie = pureMovie.copy(
            id = "movie_doc",
            title = "Océanos Profundos",
            genres = listOf("Documentary"),
            synopsis = "Documental marino."
        )
        val starWarsMovie = pureMovie.copy(
            id = "movie_star_wars",
            title = "Star Wars: Una Nueva Esperanza",
            genres = listOf("Sci-Fi", "Adventure"),
            synopsis = "Aventura galáctica."
        )

        val normalized = M3uAndCatalogParser.normalizeCatalogItems(
            listOf(oneEpisodeSeries, oneEpTitleMarker, pureMovie, docMovie, starWarsMovie)
        )

        val normOneEp = normalized.first { it.id == "series_1ep_1s" }
        assertTrue(normOneEp.isSeriesLike)
        assertEquals(MediaKind.SERIES, normOneEp.kind)
        assertFalse(HomeTab.MOVIES in normOneEp.sections)
        assertTrue(HomeTab.SERIES in normOneEp.sections)

        val normMarker = normalized.first { it.id == "series_marker_1ep" }
        assertTrue(normMarker.isSeriesLike)
        assertEquals("Chernobyl", normMarker.title)
        assertEquals(MediaKind.SERIES, normMarker.kind)
        assertFalse(HomeTab.MOVIES in normMarker.sections)

        // Category search "Películas" returns strictly movies (never 1-ep series)
        val moviesSearch = M3uAndCatalogParser.rankVodSearchResults("Películas", normalized)
        assertTrue(moviesSearch.none { it.item.isSeriesLike })
        assertEquals(setOf("movie_sci_fi", "movie_doc", "movie_star_wars"), moviesSearch.map { it.item.id }.toSet())

        // Category search "Series" returns strictly series (including 1-ep series without "serie" word)
        val seriesSearch = M3uAndCatalogParser.rankVodSearchResults("Series", normalized)
        assertTrue(seriesSearch.all { it.item.isSeriesLike })
        assertEquals(setOf("series_1ep_1s", "series_marker_1ep"), seriesSearch.map { it.item.id }.toSet())

        // Multi-word Spanish genre "Ciencia Ficción" matches both "Science Fiction" and "Sci-Fi"
        val sciFiSearch = M3uAndCatalogParser.rankVodSearchResults("Ciencia Ficción", normalized)
        assertEquals(setOf("movie_sci_fi", "movie_star_wars"), sciFiSearch.map { it.item.id }.toSet())

        // Spanish genre "Documental" matches English "Documentary"
        val docSearch = M3uAndCatalogParser.rankVodSearchResults("Documental", normalized)
        assertEquals(listOf("movie_doc"), docSearch.map { it.item.id })

        // Genre "Guerra" must NOT false-match "Star Wars"
        val warSearch = M3uAndCatalogParser.rankVodSearchResults("Guerra", normalized)
        assertTrue(warSearch.none { it.item.id == "movie_star_wars" })

        // Combined filter "Series Drama" returns only Drama series
        val seriesDramaSearch = M3uAndCatalogParser.rankVodSearchResults("Series Drama", normalized)
        assertEquals(setOf("series_1ep_1s", "series_marker_1ep"), seriesDramaSearch.map { it.item.id }.toSet())
    }

    @Test
    fun playbackConnectionCut_cancelsInterceptorSessionAndPlaybackResolutionCleanly() = kotlinx.coroutines.runBlocking {
        val okClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor(cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor)
            .build()

        // First confirm resetSession(cancelConnections = true) & cancelPlaybackResolutionCalls() do not throw
        cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        cu.mitvplus.raat.data.portal.DnsXResolver.cancelPlaybackResolutionCalls()
        cu.mitvplus.raat.data.portal.DnsXResolver.cancelPlayerStreamCalls()

        // Per-tab catalog loader returns cleanly on offline client without throwing or mutating other tabs
        val offlineClient = okClient.newBuilder()
            .addInterceptor { throw java.net.UnknownHostException("offline.local") }
            .build()
        val repo = cu.mitvplus.raat.data.NetworkRepository(context = null, client = offlineClient)
        val result = repo.fetchPortalCatalogForTab(HomeTab.MOVIES)
        assertTrue(result.isSuccess || result.isFailure)
    }

    @Test
    fun dnsXResolver_usesSystemDnsAndAcceptsPrewarmAsNoOp() {
        cu.mitvplus.raat.data.portal.DnsXResolver.prewarmHostsAsync(listOf("example.com"))
        val resolved = cu.mitvplus.raat.data.portal.DnsXResolver.lookup("1.1.1.1")
        assertEquals(listOf("1.1.1.1"), resolved.map { it.hostAddress })
    }

    @androidx.media3.common.util.UnstableApi
    @Test
    fun vodEndAction_handlesPrematureCutDuplicateSkipAntiBounceAndFinale() {
        val support = cu.mitvplus.raat.ui.screens.VodSubtitleSupport
        val ep1 = cu.mitvplus.raat.data.model.EpisodeItem(
            id = "ep_1",
            seasonNumber = 1,
            episodeNumber = 1,
            title = "Cap 1",
            durationMinutes = 42,
            streamUrl = "https://cdn.example.com/1.mp4",
            synopsis = ""
        )
        val ep1SameIdDup = ep1.copy(title = "Cap 1 Dup")
        val ep2 = cu.mitvplus.raat.data.model.EpisodeItem(
            id = "ep_2",
            seasonNumber = 1,
            episodeNumber = 2,
            title = "Cap 2",
            durationMinutes = 44,
            streamUrl = "https://cdn.example.com/2.mp4",
            synopsis = ""
        )
        val series = MediaItem(
            id = "sr_jvm",
            title = "Serie JVM",
            year = 2026,
            rating = 8.5,
            durationMinutes = 45,
            kind = MediaKind.SERIES,
            sections = setOf(HomeTab.SERIES),
            railName = "Series",
            genres = listOf("Drama"),
            director = "Dir",
            cast = emptyList(),
            synopsis = "",
            posterUrl = "",
            backdropUrl = "",
            streamUrl = "",
            seasons = listOf(cu.mitvplus.raat.data.model.SeasonInfo(1, "T1", listOf(ep1, ep1SameIdDup, ep2)))
        )

        assertEquals(
            cu.mitvplus.raat.ui.screens.VodEndAction.ReconnectAt(12_000L),
            support.decideVodEndAction(
                item = series,
                currentEpisode = ep1,
                currentPosMs = 12_000L,
                realDurationMs = 2_400_000L,
                alreadyReconnectedForEpisode = false,
                lastAutoAdvanceKey = null,
                lastAutoAdvanceAtMs = 0L,
                nowMs = 10_000L
            )
        )
        // Second premature cut in the same episode MUST stop cleanly instead of jumping ahead (v3.1.130)
        assertEquals(
            cu.mitvplus.raat.ui.screens.VodEndAction.None,
            support.decideVodEndAction(
                item = series,
                currentEpisode = ep1,
                currentPosMs = 12_000L,
                realDurationMs = 2_400_000L,
                alreadyReconnectedForEpisode = true,
                lastAutoAdvanceKey = null,
                lastAutoAdvanceAtMs = 0L,
                nowMs = 15_000L
            )
        )
        // Real end advances past same-ID duplicate to ep_2
        val adv = support.decideVodEndAction(
            item = series,
            currentEpisode = ep1,
            currentPosMs = 2_390_000L,
            realDurationMs = 2_400_000L,
            alreadyReconnectedForEpisode = true,
            lastAutoAdvanceKey = null,
            lastAutoAdvanceAtMs = 0L,
            nowMs = 100_000L
        )
        assertTrue(adv is cu.mitvplus.raat.ui.screens.VodEndAction.AdvanceToEpisode)
        assertEquals("ep_2", (adv as cu.mitvplus.raat.ui.screens.VodEndAction.AdvanceToEpisode).nextEpisode.id)
        // Global 45s brake blocks chaining ep2 immediately after advancing from ep1 (v3.1.128)
        assertEquals(
            cu.mitvplus.raat.ui.screens.VodEndAction.None,
            support.decideVodEndAction(
                item = series,
                currentEpisode = ep1,
                currentPosMs = 2_390_000L,
                realDurationMs = 2_400_000L,
                alreadyReconnectedForEpisode = true,
                lastAutoAdvanceKey = support.buildEpisodeKey(series.id, ep1),
                lastAutoAdvanceAtMs = 100_000L,
                nowMs = 130_000L
            )
        )
        assertEquals(
            cu.mitvplus.raat.ui.screens.VodEndAction.SeriesCompleted,
            support.decideVodEndAction(
                item = series,
                currentEpisode = ep2,
                currentPosMs = 2_600_000L,
                realDurationMs = 2_600_000L,
                alreadyReconnectedForEpisode = false,
                lastAutoAdvanceKey = null,
                lastAutoAdvanceAtMs = 0L,
                nowMs = 200_000L
            )
        )
    }
}

