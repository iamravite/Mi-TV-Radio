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
}
