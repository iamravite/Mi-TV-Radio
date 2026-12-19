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
    fun dnsXResolver_resolvesIpv4LiteralsDirectlyWithoutDoh() {
        val ips = DnsXResolver.lookup("1.1.1.1")
        assertEquals(1, ips.size)
        assertEquals("1.1.1.1", ips.first().hostAddress)
    }

    @Test
    fun magisPortalClient_generatesRandomNonGenericDeviceProfileAndMac() {
        val profileA = MagisPortalClient.generateRandomDeviceProfile()
        val profileB = MagisPortalClient.generateRandomDeviceProfile()
        val forbiddenTokens = listOf("sdk_gphone64_arm64", "ranchu", "goldfish_arm64", "emu64a", "abfarm")
        val macRegex = Regex("^[0-9a-f]{2}(:[0-9a-f]{2}){5}$")

        for (p in listOf(profileA, profileB)) {
            assertTrue(p.macAddr.matches(macRegex))
            assertTrue(p.etheMac.matches(macRegex))
            assertTrue(p.gatewayMac.matches(macRegex))
            assertTrue(p.wifiMac.matches(macRegex))
            assertTrue("MAC must not be generic 02:00:00:00:00:00", p.macAddr != "02:00:00:00:00:00")
            val firstOctet = p.macAddr.substringBefore(':').toInt(16)
            assertEquals("First octet must be locally administered unicast", 0x02, firstOctet and 0x03)
            val combined = listOf(p.model, p.product, p.device, p.board, p.hardware, p.display, p.fingerprint, p.host)
                .joinToString(" ").lowercase()
            forbiddenTokens.forEach { bad ->
                assertTrue("Profile must not contain emulator token $bad", bad !in combined)
            }
            assertTrue(p.drmId.isNotBlank())
            assertEquals(48, p.reserve1.length)
        }
        assertTrue(profileA.macAddr != profileB.macAddr)
        assertTrue(profileA.androidId != profileB.androidId)
        assertTrue(profileA.drmId != profileB.drmId)
        assertTrue(profileA.reserve1 != profileB.reserve1)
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
                url.endsWith("getSlbInfo") -> JSONObject().apply {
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
    fun rangerCodec_matchesExactArm64Vectors() {
        // 1) Key derivation, IV derivation (Murmur3 x64 128), AES-128-CBC + custom alphabet Base64
        data class CryptoVec(
            val mode: cu.mitvplus.raat.data.portal.RangerMode,
            val seed: String,
            val keyHex: String,
            val ivHex: String,
            val response: Boolean,
            val plain: String,
            val encoded: String
        )
        val vectors = listOf(
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "", "3fa377639b0c9e6c563143e9e3149b16", "8f17c4dfd8c3b78f76758eead24b65f1", false, "", "MiMsCb9nL5gX5IRfJVkREc"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "", "3fa377639b0c9e6c563143e9e3149b16", "a16d14f0818d600444ed433e886fbb1a", true, "", "n6iYj-iLwaK0-l738YkgZj"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "a", "4e7465a3f78ea4c57d0756cb8f450274", "7d7301596a00a06c42014b14d66fb603", false, "a", "TYwnoHm0EinfP5FToBFtiR"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "a", "4e7465a3f78ea4c57d0756cb8f450274", "93c607ce4558a56c3353d6b7cde1de8a", true, "a", "Z5-h6Qp7CneNnc6gsoZZAc"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "test-key", "b51d650998fbfd81f3a9d418729f8f3f", "0340dd15e31166969843d3d3c8539242", false, "channel-test", "L2F1YTuJQByeIe7LT4Jz8R"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "test-key", "b51d650998fbfd81f3a9d418729f8f3f", "dbd03d3379fe3144a7b2705cb09f4dec", true, "channel-test", "NTxTWJ-6UwDvm1g5pVJItj"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "test-request-12345", "7a4e8d2aa48f1c4a3b0164039cba856d", "869cafc5da9448f92055b9365e1fe361", false, "request-16-bytes", "WHTxwSbfUsdWXSx9wRq8oQrqlwoBDZh6KwyzifBMa2M"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.LIVE, "test-request-12345", "7a4e8d2aa48f1c4a3b0164039cba856d", "e3012aedc0252e9689250b80e05f0665", true, "request-16-bytes", "UMDG8bYOh-zKag__FlDf4WjaJXTlIOeRL8ALl7AYdYj"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "", "6d2ee82450f89279645d2b8c67f1ee7b", "10c5437b4ac6c683557e92e6b6fede51", false, "", "JNvO1hvV_nq1imNJpaYVgR"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "", "6d2ee82450f89279645d2b8c67f1ee7b", "4243a1a8be9fc0c44286a969dc14d4ab", true, "", "HVs-h-ocGmdTGo4qCBqlDR"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "a", "843f1086984751e6644fb16986105ede", "8202269dda09f57a88c12229dd86f386", false, "a", "KnnyAvguciLwDkpOrcX1kj"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "a", "843f1086984751e6644fb16986105ede", "e15f17125918c682b911ae33e08668e5", true, "a", "PO_29NFFvpbPlDe6H9dut6"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "test-key", "13c1f89735883bb83a6084e87e5d249d", "4c4def826b7a62864df7f1ad9a030f76", false, "channel-test", "_QfD2QIs-5MAndbkP7bBO6"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "test-key", "13c1f89735883bb83a6084e87e5d249d", "ed4fb657c83bac9bf37e140fef8d0e79", true, "channel-test", "1VMjzuq75WfStsQuWhgSIj"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "test-request-12345", "787a5e1c0508de960eaa69b744c25488", "9fa8e20a0b10cbf475482a6e2d2d3dc4", false, "request-16-bytes", "76T8FZoknZNjSDMhNr1jv6oGcUTk9J5TERRTKpPAXKn"),
            CryptoVec(cu.mitvplus.raat.data.portal.RangerMode.VOD, "test-request-12345", "787a5e1c0508de960eaa69b744c25488", "c8475dbaf4996f783e1efd894438ccbd", true, "request-16-bytes", "qC7zTAhuqW__ilssHw5-AWpqYCkX8JxHrPPgOuNzIiV")
        )
        for (v in vectors) {
            val keyHex = cu.mitvplus.raat.data.portal.RangerCodec.rangerKeyHex(v.seed, v.mode)
            assertEquals(v.keyHex, keyHex)
            val resource = (if (v.response) "resp:" else "req:") + v.mode.route
            assertEquals(v.ivHex, cu.mitvplus.raat.data.portal.RangerCodec.rangerIvHex(keyHex, resource))
            assertEquals(v.encoded, cu.mitvplus.raat.data.portal.RangerCodec.encode(v.seed, v.mode, v.plain, v.response))
            assertEquals(v.plain, cu.mitvplus.raat.data.portal.RangerCodec.decode(v.seed, v.mode, v.encoded, v.response))
        }
        // '='-padded responses must decode too
        assertEquals(
            "a",
            cu.mitvplus.raat.data.portal.RangerCodec.decode(
                "a",
                cu.mitvplus.raat.data.portal.RangerMode.LIVE,
                "Z5-h6Qp7CneNnc6gsoZZAc==\r\n",
                response = true
            )
        )

        // 2) Ranger-Id ARM64 vectors
        assertEquals(
            "40KTePH_BB8jnBBBBBBBBBBY43E_BBBBBB",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerRequestId(1234L, 0L, 1793548800L, 0L)
        )
        assertEquals(
            "78fuL-YwKtaEbnBIzKiZzwEZAVbEaRNUcr",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerRequestId(987654L, 1161981756646125696L, 1793548801L, 305419896L)
        )
        assertEquals(
            "7fuycoDZZZZZZZZZZZZZZZZHFC5VRZZZZZ",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerRequestId(0xFFFFFFFFL, -1L, 1793548802L, 0xFFFFFFFFL)
        )

        // 3) Live Content-Auth & cdn_type=1 path builder ARM64 vectors
        assertEquals(
            "/live/test?token=synthetic&media_code=abc&sign2_method=sign_o3&instance=0&start_moment=1793548800123&sign2=1c4541c23a023d11d20979e6351aa3ae",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerLiveContentAuth("/live/test?token=synthetic&media_code=abc", 0, 1793548800123L)
        )
        assertEquals(
            "/live/%2Fcam?tag=alpha&token=a%2Fb%3D%3D&expires=1793550000&sign2_method=sign_o3&instance=7&start_moment=1793548800456&sign2=39084718f9df2931391989f8f05c9de4",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerLiveContentAuth("/live/%2Fcam?tag=alpha&token=a%2Fb%3D%3D&expires=1793550000", 7, 1793548800456L)
        )
        assertEquals(
            "/live/test?token=abc&sign2_method=sign_o3&instance=-1&start_moment=1793548800789&sign2=b5db6ede744e9c4d0f0bad97c3bb9f86",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerLiveContentAuth("/live/test?token=abc", -1, 1793548800789L)
        )
        assertEquals(
            "/watch.m3u8?sig=a%2Fb&expires=123",
            cu.mitvplus.raat.data.portal.RangerCodec.rangerLiveContentAuth("/watch.m3u8?sig=a%2Fb&expires=123", 0, 1793548800000L)
        )
        assertEquals("/live/channel-001.ts", cu.mitvplus.raat.data.portal.RangerCodec.rangerSlbLivePath("channel-001", ""))
        assertEquals("/live/channel-mp4.mp4", cu.mitvplus.raat.data.portal.RangerCodec.rangerSlbLivePath("channel-mp4", "mp4"))
        assertEquals(
            "https://edge.ranger.invalid/live/ch_1.ts?token=abc&expires=99",
            cu.mitvplus.raat.data.portal.RangerCodec.rewriteSlbLiveMediaUrl(
                "https://edge.ranger.invalid/orig/path?token=abc&expires=99",
                "ch_1",
                "ts"
            )
        )
    }

    @Test
    fun magisPortalClient_resolvesRangerLiveAndVodSlbType1_andSendsOfficialHeaders() = runBlocking {
        val seed = "213f24ac-14b7-4c03-a209-383ead1b014f"
        var sawLiveSlbHeaders = false
        var sawVodSlbHeaders = false
        val slbJson = JSONObject().apply {
            put("error_code", "0")
            put(
                "cdn_list",
                JSONArray()
                    .put(JSONObject().apply {
                        put("tag", "live")
                        put("cdn_type", "4")
                        put("main_addr", "direct-live.example.net")
                        put("url_list", JSONArray().put(JSONObject().apply {
                            put("tag", "free")
                            put("sign_type", "cfl")
                            put("url", "/live?token=0123456789abcdef0123456789abcdef&sign_type=cfl")
                        }))
                    })
                    .put(JSONObject().apply {
                        put("tag", "live")
                        put("cdn_type", "1")
                        put("main_addr", "slb-live.example.net")
                        put("url_list", JSONArray().put(JSONObject().apply {
                            put("tag", "free")
                            put("url", "app_id=com.android.msandroid&tag=free&token=slb_live_tok")
                        }))
                    })
                    .put(JSONObject().apply {
                        put("tag", "vod")
                        put("cdn_type", "1")
                        put("main_addr", "slb-vod.example.net")
                        put("url_list", JSONArray().put(JSONObject().apply {
                            put("tag", "free")
                            put("url", "app_id=com.android.msandroid&tag=free&token=slb_vod_tok")
                        }))
                    })
            )
        }

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            if (url.contains("/slb/v9/live")) {
                sawLiveSlbHeaders =
                    req.header("Content-Type")?.contains("application/octet-stream") == true &&
                        !req.header("Ranger-Id").isNullOrBlank() &&
                        !req.header("App").isNullOrBlank() &&
                        !req.header("App-Version").isNullOrBlank()
                val plainReq = cu.mitvplus.raat.data.portal.RangerCodec.decode(
                    seed,
                    cu.mitvplus.raat.data.portal.RangerMode.LIVE,
                    req.url.queryParameter("auth").orEmpty(),
                    response = false
                )
                assertTrue(plainReq?.contains("slb_live_tok") == true)
                val respPlain = JSONObject().put(
                    "servers",
                    JSONArray().put(
                        JSONObject().put("media_url", "https://akamai-live.example.net/raw/seg?token=0123456789abcdef0123456789abcdef")
                    )
                ).toString()
                val encodedResp = cu.mitvplus.raat.data.portal.RangerCodec.encode(
                    seed,
                    cu.mitvplus.raat.data.portal.RangerMode.LIVE,
                    respPlain,
                    response = true
                )!!
                return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(encodedResp.toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            if (url.contains("/slb/v11/vod")) {
                sawVodSlbHeaders =
                    req.header("Content-Type")?.contains("application/octet-stream") == true &&
                        !req.header("Ranger-Id").isNullOrBlank()
                val plainReq = cu.mitvplus.raat.data.portal.RangerCodec.decode(
                    seed,
                    cu.mitvplus.raat.data.portal.RangerMode.VOD,
                    req.url.queryParameter("auth").orEmpty(),
                    response = false
                )
                val arr = JSONArray(plainReq!!)
                assertEquals("movie_720", arr.getJSONObject(0).getString("media_code"))
                val respPlain = JSONObject().put(
                    "play_infos",
                    JSONArray().put(
                        JSONObject()
                            .put("media_code", "movie_720")
                            .put("status_code", "200")
                            .put("servers", JSONArray().put(
                                JSONObject().put("media_url", "https://akamai-vod.example.net/vod/movie_720_media.mp4?t=1")
                            ))
                    )
                ).toString()
                val encodedResp = cu.mitvplus.raat.data.portal.RangerCodec.encode(
                    seed,
                    cu.mitvplus.raat.data.portal.RangerMode.VOD,
                    respPlain,
                    response = true
                )!!
                return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(encodedResp.toResponseBody("text/plain".toMediaType()))
                    .build()
            }

            val payload = when {
                url.endsWith("v3/snToken") -> JSONObject().put("snToken", "tok").put("sn", "sn123")
                url.endsWith("v8/active") -> JSONObject().put("userId", "987654").put("userToken", "utok")
                url.contains("getSlbInfo") -> slbJson
                url.endsWith("startPlayLive") -> JSONObject().put(
                    "liveAddressList",
                    JSONArray().put(JSONObject().apply {
                        put("playCode", "ch_ranger_1")
                        put("license", "app_id=com.android.msandroid&tag=free&lic=abc")
                        put("tag", "free")
                        put("cdnType", "1")
                        put("AVFormat", "ts")
                    })
                )
                url.endsWith("v10/startPlayVOD") -> JSONObject().put(
                    "episodeList",
                    JSONArray().put(
                        JSONObject().put(
                            "totalMovieList",
                            JSONArray().put(
                                JSONObject().put(
                                    "movieList",
                                    JSONArray().put(JSONObject().apply {
                                        put("contentId", "movie_720")
                                        put("videoFormat", "mp4")
                                        put("height", 720)
                                        put("licenseList", JSONArray().put(
                                            JSONObject().put("license", "app_id=com.android.msandroid&tag=free&lic=v1")
                                        ))
                                    })
                                )
                            )
                        )
                    )
                )
                else -> JSONObject()
            }
            val wrapped = JSONObject()
                .put("returnCode", "0")
                .put("data", MagisPortalClient.encryptBody(payload.toString()))
                .toString()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val portal = MagisPortalClient(context = null, client = OkHttpClient.Builder().addInterceptor(interceptor).build())
        val live = portal.resolveLive("ch_ranger_1", force = true).getOrThrow()
        assertTrue(sawLiveSlbHeaders)
        assertEquals("akamai-x-cache-on", live.headers["Pragma"])
        assertTrue(!live.headers["Ranger-Id"].isNullOrBlank())
        val rangerBackup = live.backupUrls.firstOrNull { "akamai-live.example.net" in it.url }
        assertNotNull(rangerBackup)
        assertEquals("https://akamai-live.example.net/live/ch_ranger_1.ts?token=0123456789abcdef0123456789abcdef", rangerBackup!!.url)
        assertTrue(rangerBackup.headers["Content-Auth"]?.startsWith("/raw/seg?token=") == true)
        assertEquals("akamai-x-cache-on", rangerBackup.headers["Pragma"])

        val vod = portal.resolveVod("vod_1", force = true).getOrThrow()
        assertTrue(sawVodSlbHeaders)
        assertEquals("https://akamai-vod.example.net/vod/movie_720_media.mp4?t=1", vod.url)
        assertEquals("akamai-x-cache-on", vod.headers["Pragma"])
        assertTrue(!vod.headers["Ranger-Id"].isNullOrBlank())
    }
}
