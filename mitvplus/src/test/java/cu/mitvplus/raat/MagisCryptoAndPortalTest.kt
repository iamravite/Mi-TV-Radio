package cu.mitvplus.raat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cu.mitvplus.raat.data.NetworkRepository
import cu.mitvplus.raat.data.SampleCatalogProvider
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.MagisPortalClient
import cu.mitvplus.raat.data.portal.MovieZoneClient
import cu.mitvplus.raat.data.portal.TvPlusResolver
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MagisCryptoAndPortalTest {

    @Test
    fun encryptBody_and_signO3_matchMagisJsExactVectors() {
        val sampleJson = """{"hello":"xuper"}"""
        val expectedHex = "7946344d75646a504e4f4f674c63684979596f4d36536a73474f785a6b443079"

        val encrypted = MagisPortalClient.encryptBody(sampleJson)
        assertEquals(expectedHex, encrypted)
        assertEquals(sampleJson, MagisPortalClient.decryptBlob(encrypted))

        val o3 = MagisPortalClient.signO3("abc123", 1700000000000L)
        assertEquals("b568f4cbb1d567e52afd3dfa33bd9dbc", o3)
    }

    @Test
    fun dohParser_extractsOnlyValidIpv4Addresses() {
        val dohJson = """
            {"Status":0,"Answer":[{"name":"test.com","type":5,"data":"alias.test.com."},{"name":"alias.test.com","type":1,"data":"104.21.18.42"},{"name":"alias.test.com","type":1,"data":"172.67.155.10"}]}
        """.trimIndent()
        val addrs = DnsXResolver.parseDohJsonAddresses(dohJson)
        assertEquals(listOf("104.21.18.42", "172.67.155.10"), addrs.map { it.hostAddress })
    }

    @Test
    fun tvPlusParsers_extractBridgePlaylistAndExpiry() {
        val bridgeHtml = """<iframe src="https://www.tvplusgratis.org/live2/stream.php?canal=espn&t=123"></iframe>"""
        assertEquals(
            "https://www.tvplusgratis.org/live2/stream.php?canal=espn&t=123",
            TvPlusResolver.findStreamBridgeUrl(bridgeHtml)
        )
        val manifest = "https://cdn.example.net/playlist/9921/index.m3u8?token=abc-1800000000-xyz"
        assertEquals(manifest, TvPlusResolver.findPlaylistUrl("var url = '$manifest';"))
        assertEquals(1800000000_000L, TvPlusResolver.expiryFromTokenMs(manifest))
    }

    @Test
    fun movieZoneParsers_unpackDeanEdwards_andExtractGrant() {
        val hiddenHtml = """
            <form method="post">
              <input type="hidden" name="pg_challenge" value="tok&amp;1">
              <input type="hidden" name="ref" value="abc">
            </form>
        """.trimIndent()
        val inputs = MovieZoneClient.parseHiddenInputs(hiddenHtml)
        assertEquals(listOf("pg_challenge" to "tok&1", "ref" to "abc"), inputs)

        val credHex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val grantHtml = """
            <script>XVSPlaybackGuard.create({"playerId":"p1","url":"https://edge.vimeos.net/hls/master.m3u8","credential":"$credHex"})</script>
        """.trimIndent()
        val grant = MovieZoneClient.extractPlaybackGrant(grantHtml)
        assertNotNull(grant)
        assertEquals("https://edge.vimeos.net/hls/master.m3u8", grant?.first)
        assertEquals(credHex, grant?.second)

        val packed = "eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\\\b'+c.toString(a)+'\\\\b','g'),k[c]);return p}('0 1=\"2://3.4/5.6\";',7,7,'var|file|https|cdn|example|master|m3u8'.split('|'),0,{}))"
        val unpacked = MovieZoneClient.unpackDeanEdwards(packed)
        assertNotNull(unpacked)
        assertTrue(unpacked!!.contains("https://cdn.example/master.m3u8"))
    }

    @Test
    fun bundledAssets_loadFull610ItemPortalSnapshotAnd135FallbackSeeds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snapshot = SampleCatalogProvider.loadPortalSnapshot(context)
        assertEquals(610, snapshot.size)
        assertTrue(snapshot.any { HomeTab.MOVIES in it.sections })
        assertTrue(snapshot.any { HomeTab.SERIES in it.sections })
        assertTrue(snapshot.any { HomeTab.ANIME in it.sections })
        assertTrue(snapshot.any { HomeTab.KIDS in it.sections })
        assertTrue(snapshot.all { it.isPortal })
        assertTrue(snapshot.none { it.isSeriesLike && HomeTab.MOVIES in it.sections })
        assertTrue(snapshot.none { !it.isSeriesLike && HomeTab.SERIES in it.sections })

        val seedsRaw = context.assets.open("seeds_fallback.json").bufferedReader().use { it.readText() }
        val seedsArr = JSONObject(seedsRaw).getJSONArray("seeds")
        assertTrue("Expected >= 100 fallback seeds, got ${seedsArr.length()}", seedsArr.length() >= 100)
        assertTrue(SampleCatalogProvider.defaultLiveCategories.size >= 38)
        assertTrue(SampleCatalogProvider.curatedDirectvEspnChannels.size >= 20)
    }

    private fun buildMockPortalClient(totalChannels: Int, serverPageCap: Int): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val buf = Buffer()
            req.body?.writeTo(buf)
            val reqJson = if (buf.size > 0) JSONObject(MagisPortalClient.decryptBlob(buf.readUtf8())) else JSONObject()

            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().apply {
                    put("snToken", "mock_sn_tok")
                    put("sn", "mock_sn_1234")
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "mock_user_1")
                    put("userToken", "mock_token_1")
                }
                url.endsWith("v6/getLiveData") -> {
                    val pageNum = reqJson.optInt("pageNum", 1)
                    val requested = reqJson.optInt("pageSize", 100).coerceAtMost(serverPageCap)
                    val start = (pageNum - 1) * requested
                    val end = (start + requested).coerceAtMost(totalChannels)
                    val arr = JSONArray()
                    for (idx in start until end) {
                        arr.put(JSONObject().apply {
                            put("channelCode", "ch_code_${idx + 1}")
                            put("channelNumber", idx + 1)
                            put("name", "Canal Xuper ${idx + 1}")
                        })
                    }
                    JSONObject().apply {
                        put("channelList", arr)
                    }
                }
                else -> JSONObject()
            }

            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()

            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    @Test
    fun fetchLiveChannelsForCategory_streamsAll1150ChannelsAcrossMultiplePages() = runBlocking {
        val repo = NetworkRepository(context = null, client = buildMockPortalClient(totalChannels = 1150, serverPageCap = 100))
        val emissions = mutableListOf<Int>()
        val result = repo.fetchLiveChannelsForCategory(
            category = LiveCategoryInfo(id = "76182", name = "Todos")
        ) { partial ->
            emissions += partial.size
        }

        val channels = result.getOrThrow()
        assertEquals(1150, channels.size)
        assertEquals(listOf(100, 200, 300, 400, 500, 600, 700, 800, 900, 1000, 1100, 1150), emissions)
    }

    @Test
    fun fetchLiveChannelsForCategory_continuesWhenServerCapsPageAt20Items() = runBlocking {
        val repo = NetworkRepository(context = null, client = buildMockPortalClient(totalChannels = 110, serverPageCap = 20))
        val result = repo.fetchLiveChannelsForCategory(
            category = LiveCategoryInfo(id = "76189", name = "24/7")
        )
        assertEquals(110, result.getOrThrow().size)
    }

    @Test
    fun posterRescue_preservesSnapshotAlias_rewritesActiveMagisOrigin_andScoresImdbMatches() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snapshot = SampleCatalogProvider.loadPortalSnapshot(context)
        val halloweenItem = snapshot.firstOrNull { it.title == "La víspera de Halloween" }
        assertNotNull(halloweenItem)
        assertEquals("All Hallows' Eve", halloweenItem?.alias)
        assertTrue(cu.mitvplus.raat.data.portal.PosterRescueResolver.isKnownDeadUrl(halloweenItem!!.posterUrl))

        cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
        cu.mitvplus.raat.data.portal.PosterRescueResolver.recordActiveMagisImageOriginFromUrl(
            "https://livecdn.xuper-edge.xyz/public/images/demo-uuid.jpg"
        )
        val rewritten = cu.mitvplus.raat.data.portal.PosterRescueResolver.rewriteToActiveMagisOrigin(halloweenItem.posterUrl)
        assertTrue(rewritten?.startsWith("https://livecdn.xuper-edge.xyz/public/images/") == true)

        val imdbSampleJson = """
            {
              "d": [
                {"id":"tt00001","l":"Scary Good","qid":"movie","y":2026,"rank":50,"i":{"imageUrl":"https://m.media-amazon.com/images/M/wrong._V1_.jpg"}},
                {"id":"tt2900624","l":"All Hallows' Eve","qid":"movie","y":2013,"rank":1200,"i":{"imageUrl":"https://m.media-amazon.com/images/M/allhallows._V1_.jpg"}},
                {"id":"tt99999","l":"All Hallows' Eve: The Game","qid":"videoGame","y":2020,"rank":10,"i":{"imageUrl":"https://m.media-amazon.com/images/M/game._V1_.jpg"}}
              ]
            }
        """.trimIndent()
        val picked = cu.mitvplus.raat.data.portal.PosterRescueResolver.selectBestImdbSuggestion(
            imdbSampleJson,
            halloweenItem,
            preferredWidthPx = 500
        )
        assertEquals("https://m.media-amazon.com/images/M/allhallows._V1_UX500_.jpg", picked)

        val mockInterceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            when {
                url.contains("v3.sg.media-imdb.com/suggestion/") -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(imdbSampleJson.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                else -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
        }
        val mockClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build()
        cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
        val rescued = cu.mitvplus.raat.data.portal.PosterRescueResolver.resolvePosterUrl(
            item = halloweenItem,
            failedUrl = halloweenItem.posterUrl,
            preferWide = false,
            client = mockClient
        )
        assertEquals("https://m.media-amazon.com/images/M/allhallows._V1_UX500_.jpg", rescued)
    }

    @Test
    fun horizontalPreviewAndSecondaryBackdrop_resolveLightweightDistinctArtwork_andPreserveSnapshotLandscape() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snapshot = SampleCatalogProvider.loadPortalSnapshot(context)
        val trickItem = snapshot.firstOrNull { it.title == "Trick 'r Treat" }
        assertNotNull(trickItem)
        assertTrue(trickItem!!.landscapeUrl.isNotBlank())
        assertTrue(!trickItem.landscapeUrl.equals(trickItem.backdropUrl, ignoreCase = true))

        val imdbJson = """
            {
              "d": [
                {"id":"tt0862856","l":"Trick 'r Treat","qid":"movie","y":2007,"rank":500,"i":{"imageUrl":"https://m.media-amazon.com/images/M/trick._V1_.jpg","width":500,"height":750}}
              ]
            }
        """.trimIndent()
        val mzJson = """
            {
              "data": {
                "posts": [
                  {
                    "title": "Trick 'r Treat",
                    "images": {
                      "poster": "/2025/trick_poster.jpg",
                      "backdrop": "https://cdn.example.org/trick_mz_backdrop.jpg"
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val mockInterceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            when {
                url.contains("v3.sg.media-imdb.com/suggestion/") -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(imdbJson.toResponseBody("application/json".toMediaType()))
                    .build()
                url == "https://images.metahub.space/background/medium/tt0862856/img" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Content-Type", "image/jpeg")
                    .body("".toResponseBody("image/jpeg".toMediaType()))
                    .build()
                url == "https://images.metahub.space/logo/small/tt0862856/img" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Content-Type", "image/png")
                    .body("".toResponseBody("image/png".toMediaType()))
                    .build()
                url.contains("lamovie.org/wp-api/v1/search") -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(mzJson.toResponseBody("application/json".toMediaType()))
                    .build()
                else -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
        }
        val mockClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build()

        cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
        val tempDir = kotlin.io.path.createTempDirectory("hprev_cache_test").toFile()
        try {
            cu.mitvplus.raat.data.portal.PosterRescueResolver.initDiskCache(tempDir)
            val preview = cu.mitvplus.raat.data.portal.PosterRescueResolver.resolveHorizontalPreviewArtwork(
                item = trickItem,
                excludeUrls = setOf(trickItem.backdropUrl),
                client = mockClient
            )
            assertNotNull(preview)
            assertEquals("https://images.metahub.space/background/medium/tt0862856/img", preview!!.imageUrl)
            assertEquals("https://images.metahub.space/logo/small/tt0862856/img", preview.logoUrl)
            assertEquals("imdb_metahub", preview.source)

            // Secondary backdrop for fullscreen background must exclude the preview image and pick another provider
            val secondaryBackdrop = cu.mitvplus.raat.data.portal.PosterRescueResolver.resolveSecondaryBackdropUrl(
                item = trickItem,
                excludeUrls = setOf(preview.imageUrl),
                client = mockClient
            )
            assertEquals("https://cdn.example.org/trick_mz_backdrop.jpg", secondaryBackdrop)
            assertTrue(!secondaryBackdrop.equals(preview.imageUrl, ignoreCase = true))

            // Clear in-memory caches, reload from disk cache and verify persistence
            cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
            cu.mitvplus.raat.data.portal.PosterRescueResolver.initDiskCache(tempDir)
            val cachedCopy = cu.mitvplus.raat.data.portal.PosterRescueResolver.peekCachedHorizontalPreview(trickItem)
            assertEquals(preview, cachedCopy)
        } finally {
            cu.mitvplus.raat.data.portal.PosterRescueResolver.resetCachesForTest()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun githubUpdateManager_parsesLatestReleaseJson() {
        val sampleJson = """
            {
              "tag_name": "v261212",
              "name": "Mi TV + 261212",
              "body": "Mejoras de estabilidad Fire TV",
              "draft": false,
              "assets": [
                {
                  "name": "MiTVPlus-TV-261212.apk",
                  "size": 5800000,
                  "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-TV-261212.apk"
                },
                {
                  "name": "MiTVPlus-Movil-261212.apk",
                  "size": 5900000,
                  "browser_download_url": "https://github.com/iamravite/Mi-TV-Radio/releases/download/v261212/MiTVPlus-Movil-261212.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = cu.mitvplus.raat.data.GitHubUpdateManager.parseReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("v261212", parsed!!.tagName)
        assertEquals(261212, parsed.versionCode)
        val expectedApk = if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil-261212.apk" else "MiTVPlus-TV-261212.apk"
        assertEquals(expectedApk, parsed.apkFileName)
        assertTrue(parsed.apkUrl.endsWith(".apk"))
    }

    @Test
    fun magisPortalClient_separates1EpisodeSeriesFromMoviesAcrossSearchAndDetail() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val buf = Buffer()
            req.body?.writeTo(buf)
            val reqJson = if (buf.size > 0) JSONObject(MagisPortalClient.decryptBlob(buf.readUtf8())) else JSONObject()

            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().apply {
                    put("snToken", "mock_sn_tok")
                    put("sn", "mock_sn_1234")
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "mock_user_1")
                    put("userToken", "mock_token_1")
                }
                url.endsWith("v3/searchByName") -> {
                    val typeParam = reqJson.optString("type", "1")
                    val itemsArr = JSONArray()
                    if (typeParam == "1") {
                        // Movie returned cleanly
                        itemsArr.put(JSONObject().apply {
                            put("contentId", "mv_real_1")
                            put("name", "Open Season 2")
                            put("programType", "movie")
                            put("volumnCount", 1)
                            put("tags", "Animation,Comedy")
                        })
                        // 1-episode 1-season series WITHOUT "serie" in title or tags
                        itemsArr.put(JSONObject().apply {
                            put("contentId", "sr_1ep_1")
                            put("name", "El Caso Único")
                            put("programType", "")
                            put("volumnCount", 1)
                            put("tags", "Drama,Mystery")
                        })
                    } else {
                        // type="0" also returning an explicit movie (must NOT become a series!)
                        itemsArr.put(JSONObject().apply {
                            put("contentId", "mv_in_type0")
                            put("name", "Rescate Lunar")
                            put("programType", "movie")
                            put("tags", "Sci-Fi")
                        })
                        // 1-episode teleplay
                        itemsArr.put(JSONObject().apply {
                            put("contentId", "sr_teleplay_1ep")
                            put("name", "Capitulo Piloto")
                            put("programType", "teleplay")
                            put("volumnCount", 1)
                            put("tags", "Thriller")
                        })
                    }
                    JSONObject().apply {
                        put("searchItemList", JSONArray().put(JSONObject().apply {
                            put("itemList", itemsArr)
                        }))
                    }
                }
                url.endsWith("v4/getItemData") -> {
                    val cid = reqJson.optString("contentId")
                    if (cid == "mv_real_1") {
                        JSONObject().apply {
                            put("assetData", JSONObject().apply {
                                put("contentId", "mv_real_1")
                                put("name", "Open Season 2")
                                put("programType", "movie")
                                put("simpleProgramList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "mv_real_1_stream")
                                    put("name", "Open Season 2")
                                }))
                            })
                        }
                    } else {
                        JSONObject().apply {
                            put("assetData", JSONObject().apply {
                                put("contentId", cid)
                                put("name", "El Caso Único")
                                put("programType", "teleplay")
                                put("volumnCount", 1)
                                put("simpleProgramList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "${cid}_ep1")
                                    put("name", "Capítulo 1")
                                    put("seriesNumber", 1)
                                }))
                            })
                        }
                    }
                }
                else -> JSONObject()
            }

            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()

            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val client = MagisPortalClient(
            context = ApplicationProvider.getApplicationContext(),
            client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        )
        val searchResults = client.search("caso", 1).getOrThrow()

        val realMovie = searchResults.first { it.id == "mv_real_1" }
        assertTrue(!realMovie.isSeriesLike)
        assertTrue(HomeTab.MOVIES in realMovie.sections)
        assertTrue(HomeTab.SERIES !in realMovie.sections)

        val movieFromType0 = searchResults.first { it.id == "mv_in_type0" }
        assertTrue(!movieFromType0.isSeriesLike)
        assertTrue(HomeTab.MOVIES in movieFromType0.sections)
        assertTrue(HomeTab.SERIES !in movieFromType0.sections)

        val oneEpBlankType = searchResults.first { it.id == "sr_1ep_1" }
        assertTrue(oneEpBlankType.isSeriesLike)
        assertTrue(HomeTab.SERIES in oneEpBlankType.sections)
        assertTrue(HomeTab.MOVIES !in oneEpBlankType.sections)

        val oneEpTeleplay = searchResults.first { it.id == "sr_teleplay_1ep" }
        assertTrue(oneEpTeleplay.isSeriesLike)
        assertTrue(HomeTab.SERIES in oneEpTeleplay.sections)
        assertTrue(HomeTab.MOVIES !in oneEpTeleplay.sections)

        // Detail fetch on an explicit movie with 1 simpleProgramList entry must NOT turn it into a 1-ep series
        val movieDetail = client.fetchDetail("mv_real_1", isSeriesHint = false).getOrThrow()
        assertTrue(!movieDetail.isSeriesLike)
        assertTrue(movieDetail.seasons.isEmpty())

        // Detail fetch on a 1-episode series preserves its 1 season and 1 episode
        val seriesDetail = client.fetchDetail("sr_teleplay_1ep", isSeriesHint = true).getOrThrow()
        assertTrue(seriesDetail.isSeriesLike)
        assertEquals(1, seriesDetail.seasons.size)
        assertEquals(1, seriesDetail.seasons.first().episodes.size)
    }

    @Test
    fun dnsXResolver_includesControlDAndLibreDnsProviders() {
        val providerIps = DnsXResolver.providers.map { it.ip }.toSet()
        assertTrue("76.76.2.0" in providerIps)
        assertTrue("116.202.176.26" in providerIps)
    }

    @Test
    fun magisPortalClient_resetIdentity_acquiresFreshSessionAndSanitizedDiagnosticsResult() = runBlocking {
        var activationSeq = 0
        var seenLiveAppVersion = ""
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val payload = when {
                url.endsWith("v3/snToken") -> {
                    activationSeq += 1
                    JSONObject().apply {
                        put("snToken", "sn_tok_$activationSeq")
                        put("sn", "sn_val_$activationSeq")
                    }
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "uid_$activationSeq")
                    put("userToken", "utok_$activationSeq")
                }
                url.endsWith("v6/getSlbUrl") -> JSONObject().apply {
                    put("slbDomainList", JSONArray().put("edge.mockcdn.local"))
                }
                url.endsWith("v1/live/playUrl") -> {
                    seenLiveAppVersion = "49920"
                    JSONObject()
                }
                else -> JSONObject()
            }
            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()

            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = MagisPortalClient(context = context, client = httpClient)
        assertTrue(client.ensureSession())
        val firstUid = client.status().userId
        assertTrue(firstUid.isNotBlank())

        assertTrue(client.resetIdentity())
        val secondUid = client.status().userId
        assertTrue(secondUid.isNotBlank())
        assertTrue(firstUid != secondUid)

        val repo = NetworkRepository(context = context, client = httpClient)
        val diagResult = repo.resetPortalIdentity()
        assertTrue(diagResult.isHealthy)
        val leakRegex = Regex("""(https?://|\b\d{1,3}(?:\.\d{1,3}){3}\b|\.[a-z]{2,4}\b)""", RegexOption.IGNORE_CASE)
        val combined = "${diagResult.label} | ${diagResult.endpoint} | ${diagResult.status}"
        assertTrue("Leak found: $combined", !leakRegex.containsMatchIn(combined))
        assertTrue(seenLiveAppVersion.isEmpty() || seenLiveAppVersion == "49920")
    }

    @Test
    fun watchHistoryToMediaItem_resolvesRealPortalVodStream_andBatchPrewarmCachesAll() = runBlocking {
        cu.mitvplus.raat.data.portal.VodMediaCache.clearResolvedStreamCache()
        val entry = cu.mitvplus.raat.data.model.WatchHistoryEntry(
            mediaId = "cw_portal_movie_1",
            episodeId = null,
            positionMs = 120_000L,
            durationMs = 5_400_000L,
            updatedAtMs = 1_700_000_000_000L,
            title = "Película Continuar",
            portalType = "movie",
            isPortal = true,
            isMovieZone = false,
            streamUrl = ""
        )
        val mediaItem = cu.mitvplus.raat.data.WatchHistoryHelper.toMediaItem(entry)
        assertNotNull(mediaItem)
        assertEquals("", mediaItem!!.streamUrl)
        assertTrue(mediaItem.isPortal)

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            if (url.contains("cdn.mock.local/movie.mp4")) {
                return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(ByteArray(64).toResponseBody("video/mp4".toMediaType()))
                    .build()
            }
            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().apply {
                    put("snToken", "cw_sn_tok")
                    put("sn", "cw_sn_val")
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "cw_uid")
                    put("userToken", "cw_utok")
                }
                url.endsWith("v15/getSlbInfo") -> JSONObject().apply {
                    put("cdn_list", JSONArray().put(JSONObject().apply {
                        put("tag", "vod")
                        put("main_addr", "https://cdn.mock.local")
                        put("url_list", JSONArray().put(JSONObject().apply {
                            put("tag", "free")
                            put("sign_type", "cfl")
                            put("url", "?token=testtok")
                        }))
                    }))
                }
                url.endsWith("v10/startPlayVOD") -> JSONObject().apply {
                    put("episodeList", JSONArray().put(JSONObject().apply {
                        put("totalMovieList", JSONArray().put(JSONObject().apply {
                            put("movieList", JSONArray().put(JSONObject().apply {
                                put("contentId", "track_720")
                                put("videoHeight", 720)
                                put("encodeFormat", "H264")
                                put("videoFormat", "mp4")
                                put("licenseList", JSONArray().put(JSONObject().apply {
                                    put("license", "lic_test_123")
                                }))
                            }))
                        }))
                    }))
                }
                else -> JSONObject()
            }
            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = NetworkRepository(context = context, client = OkHttpClient.Builder().addInterceptor(interceptor).build())
        val job = cu.mitvplus.raat.data.portal.VodMediaCache.startBatchPrewarmAsync(
            context = context,
            candidates = listOf(
                cu.mitvplus.raat.data.portal.VodMediaCache.PrewarmCandidate(
                    mediaId = mediaItem.id,
                    episodeId = null,
                    preferredHeight = 720,
                    preferredAudioLanguage = "Español Latino"
                ) {
                    repo.resolveVodStream(
                        item = mediaItem,
                        episode = null,
                        preferredHeight = 720
                    )
                }
            )
        )
        job.join()

        val cached = cu.mitvplus.raat.data.portal.VodMediaCache.getCachedResolvedStream(
            mediaId = mediaItem.id,
            episodeId = null,
            preferredHeight = 720,
            trackIndex = null,
            force = false
        )
        assertNotNull(cached)
        assertEquals("https://cdn.mock.local/vod/track_720_media.mp4", cached!!.url)
    }

    @Test
    fun fetchPortalCatalogForTab_kidsIncludesMultiPageAndFreeKids_andBalancedDiskCachePreservesTabs() = runBlocking {
        val seenRoots = mutableListOf<String>()
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val buf = Buffer()
            req.body?.writeTo(buf)
            val reqJson = if (buf.size > 0) JSONObject(MagisPortalClient.decryptBlob(buf.readUtf8())) else JSONObject()

            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().apply {
                    put("snToken", "k_sn_tok")
                    put("sn", "k_sn_val")
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "k_uid")
                    put("userToken", "k_utok")
                }
                url.endsWith("getNextColumns") -> {
                    val colCode = reqJson.optString("columnCode")
                    val pageNum = reqJson.optInt("pageNum", 1)
                    seenRoots += "$colCode:$pageNum"
                    val recList = JSONArray()
                    if (colCode == "masnew_kids" && pageNum == 1) {
                        // Emit 20 columns so page 2 is fetched
                        for (c in 1..20) {
                            recList.put(JSONObject().apply {
                                put("name", "Kids Row $c")
                                put("assetList", JSONArray().put(JSONObject().apply {
                                    put("contentId", "kid_p1_$c")
                                    put("name", "Aventura Kids $c")
                                    put("programType", "movie")
                                }))
                            })
                        }
                        JSONObject().apply {
                            put("totalCount", 21)
                            put("recommendList", recList)
                        }
                    } else if (colCode == "masnew_kids" && pageNum == 2) {
                        recList.put(JSONObject().apply {
                            put("name", "Kids Page 2")
                            put("assetList", JSONArray().put(JSONObject().apply {
                                put("contentId", "kid_p2_1")
                                put("name", "Rescate Infantil P2")
                                put("programType", "movie")
                            }))
                        })
                        JSONObject().apply {
                            put("totalCount", 21)
                            put("recommendList", recList)
                        }
                    } else if (colCode == "masnew_free" && pageNum == 1) {
                        recList.put(JSONObject().apply {
                            put("name", "Free.Kids")
                            put("assetList", JSONArray().put(JSONObject().apply {
                                put("contentId", "free_kid_1")
                                put("name", "Pequeños Héroes")
                                put("programType", "movie")
                                put("tags", "Infantil,Aventura")
                            }))
                        })
                        JSONObject().apply {
                            put("totalCount", 1)
                            put("recommendList", recList)
                        }
                    } else {
                        JSONObject().apply { put("recommendList", JSONArray()) }
                    }
                }
                else -> JSONObject()
            }

            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = NetworkRepository(context = context, client = OkHttpClient.Builder().addInterceptor(interceptor).build())
        val kidsItems = repo.fetchPortalCatalogForTab(HomeTab.KIDS).getOrThrow()

        assertTrue(seenRoots.contains("masnew_kids:1"))
        assertTrue(seenRoots.contains("masnew_kids:2"))
        assertTrue(seenRoots.contains("masnew_free:1"))
        assertTrue(kidsItems.any { it.id == "kid_p2_1" && HomeTab.KIDS in it.sections })
        assertTrue(kidsItems.any { it.id == "free_kid_1" && HomeTab.KIDS in it.sections })

        // Verify balanced retention keeps KIDS and ANIME even when 1200 MOVIES items precede them
        val movies = (1..1200).map { idx ->
            cu.mitvplus.raat.data.model.MediaItem(
                id = "mv_$idx",
                title = "Movie $idx",
                year = 2025,
                rating = 7.5,
                durationMinutes = 100,
                kind = cu.mitvplus.raat.data.model.MediaKind.MOVIE,
                sections = setOf(HomeTab.MOVIES),
                railName = "Movies",
                genres = listOf("Cine"),
                director = "",
                cast = emptyList(),
                synopsis = "",
                posterUrl = "",
                backdropUrl = "",
                streamUrl = "",
                isPortal = true
            )
        }
        val kids = (1..40).map { idx ->
            movies.first().copy(
                id = "kd_$idx",
                title = "Kids $idx",
                kind = cu.mitvplus.raat.data.model.MediaKind.KIDS,
                sections = setOf(HomeTab.KIDS)
            )
        }
        val anime = (1..40).map { idx ->
            movies.first().copy(
                id = "an_$idx",
                title = "Anime $idx",
                kind = cu.mitvplus.raat.data.model.MediaKind.ANIME,
                sections = setOf(HomeTab.ANIME)
            )
        }
        val balanced = cu.mitvplus.raat.data.CatalogDiskCache.selectBalancedVodCacheItems(
            movies + kids + anime,
            maxItems = 300
        )
        assertEquals(300, balanced.size)
        assertEquals(40, balanced.count { HomeTab.KIDS in it.sections })
        assertEquals(40, balanced.count { HomeTab.ANIME in it.sections })
    }

    @Test
    fun resolveLive_prefersH264OverHevcAndBuildsHttpsFallbackMirrors() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().apply {
                    put("snToken", "mock_sn_tok")
                    put("sn", "mock_sn_1234")
                }
                url.endsWith("v8/active") -> JSONObject().apply {
                    put("userId", "mock_user_1")
                    put("userToken", "mock_token_1")
                }
                url.endsWith("v4/startPlayLive") -> JSONObject().apply {
                    put(
                        "liveAddressList",
                        JSONArray().apply {
                            put(JSONObject().apply {
                                put("playCode", "antena3_hevc_720")
                                put("license", "lic_hevc")
                                put("quality", "2")
                                put("encodeFormat", "H265")
                            })
                            put(JSONObject().apply {
                                put("playCode", "antena3_h264_720")
                                put("license", "lic_h264")
                                put("quality", "2")
                                put("encodeFormat", "H264")
                            })
                        }
                    )
                }
                url.endsWith("getSlbInfo") -> JSONObject().apply {
                    put(
                        "cdn_list",
                        JSONArray().apply {
                            put(JSONObject().apply {
                                put("tag", "live")
                                put("main_addr", "edge1.live-test.com")
                                put("spared_addr", "edge2.live-test.com")
                                put(
                                    "url_list",
                                    JSONArray().apply {
                                        put(JSONObject().apply {
                                            put("sign_type", "cfl")
                                            put("url", "token=0123456789abcdef0123456789abcdef")
                                        })
                                    }
                                )
                            })
                        }
                    )
                }
                else -> JSONObject()
            }
            val wrapped = JSONObject().apply {
                put("returnCode", "0")
                put("data", MagisPortalClient.encryptBody(payload.toString()))
            }.toString()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }
        val portal = MagisPortalClient(context = null, client = OkHttpClient.Builder().addInterceptor(interceptor).build())
        val stream = portal.resolveLive("antena3_code", force = true, preferredHeight = 720).getOrThrow()
        assertEquals("http://edge1.live-test.com/live/antena3_h264_720.m3u8", stream.url)
        assertEquals(2, stream.qualityVariants.size)
        assertTrue(stream.backupUrls.any { it.url == "http://edge2.live-test.com/live/antena3_h264_720.m3u8" })
        assertTrue(stream.backupUrls.any { it.url == "https://edge1.live-test.com/live/antena3_h264_720.m3u8" })
        assertTrue(stream.backupUrls.any { it.url == "https://edge2.live-test.com/live/antena3_h264_720.m3u8" })
    }
}
