package cu.mitvplus.raat

import cu.mitvplus.raat.data.portal.XuperRangerCodec
import cu.mitvplus.raat.data.portal.XuperRangerCodec.RangerMode
import cu.mitvplus.raat.data.portal.XuperSwitchLiveClient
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XuperSwitchLiveSystemTest {

    private data class RangerVector(
        val mode: RangerMode,
        val seed: String,
        val baseKey: String,
        val resource: String,
        val iv: String,
        val plain: String,
        val encoded: String
    )

    @Test
    fun rangerCodec_matchesAll16Arm64VectorsAndPaddingTolerance() {
        val vectors = listOf(
            RangerVector(RangerMode.LIVE, "", "3fa377639b0c9e6c563143e9e3149b16", "req:/slb/v9/live", "8f17c4dfd8c3b78f76758eead24b65f1", "", "MiMsCb9nL5gX5IRfJVkREc"),
            RangerVector(RangerMode.LIVE, "", "3fa377639b0c9e6c563143e9e3149b16", "resp:/slb/v9/live", "a16d14f0818d600444ed433e886fbb1a", "", "n6iYj-iLwaK0-l738YkgZj"),
            RangerVector(RangerMode.LIVE, "a", "4e7465a3f78ea4c57d0756cb8f450274", "req:/slb/v9/live", "7d7301596a00a06c42014b14d66fb603", "a", "TYwnoHm0EinfP5FToBFtiR"),
            RangerVector(RangerMode.LIVE, "a", "4e7465a3f78ea4c57d0756cb8f450274", "resp:/slb/v9/live", "93c607ce4558a56c3353d6b7cde1de8a", "a", "Z5-h6Qp7CneNnc6gsoZZAc"),
            RangerVector(RangerMode.LIVE, "test-key", "b51d650998fbfd81f3a9d418729f8f3f", "req:/slb/v9/live", "0340dd15e31166969843d3d3c8539242", "channel-test", "L2F1YTuJQByeIe7LT4Jz8R"),
            RangerVector(RangerMode.LIVE, "test-key", "b51d650998fbfd81f3a9d418729f8f3f", "resp:/slb/v9/live", "dbd03d3379fe3144a7b2705cb09f4dec", "channel-test", "NTxTWJ-6UwDvm1g5pVJItj"),
            RangerVector(RangerMode.LIVE, "test-request-12345", "7a4e8d2aa48f1c4a3b0164039cba856d", "req:/slb/v9/live", "869cafc5da9448f92055b9365e1fe361", "request-16-bytes", "WHTxwSbfUsdWXSx9wRq8oQrqlwoBDZh6KwyzifBMa2M"),
            RangerVector(RangerMode.LIVE, "test-request-12345", "7a4e8d2aa48f1c4a3b0164039cba856d", "resp:/slb/v9/live", "e3012aedc0252e9689250b80e05f0665", "request-16-bytes", "UMDG8bYOh-zKag__FlDf4WjaJXTlIOeRL8ALl7AYdYj"),
            RangerVector(RangerMode.VOD, "", "6d2ee82450f89279645d2b8c67f1ee7b", "req:/slb/v11/vod", "10c5437b4ac6c683557e92e6b6fede51", "", "JNvO1hvV_nq1imNJpaYVgR"),
            RangerVector(RangerMode.VOD, "", "6d2ee82450f89279645d2b8c67f1ee7b", "resp:/slb/v11/vod", "4243a1a8be9fc0c44286a969dc14d4ab", "", "HVs-h-ocGmdTGo4qCBqlDR"),
            RangerVector(RangerMode.VOD, "a", "843f1086984751e6644fb16986105ede", "req:/slb/v11/vod", "8202269dda09f57a88c12229dd86f386", "a", "KnnyAvguciLwDkpOrcX1kj"),
            RangerVector(RangerMode.VOD, "a", "843f1086984751e6644fb16986105ede", "resp:/slb/v11/vod", "e15f17125918c682b911ae33e08668e5", "a", "PO_29NFFvpbPlDe6H9dut6"),
            RangerVector(RangerMode.VOD, "test-key", "13c1f89735883bb83a6084e87e5d249d", "req:/slb/v11/vod", "4c4def826b7a62864df7f1ad9a030f76", "channel-test", "_QfD2QIs-5MAndbkP7bBO6"),
            RangerVector(RangerMode.VOD, "test-key", "13c1f89735883bb83a6084e87e5d249d", "resp:/slb/v11/vod", "ed4fb657c83bac9bf37e140fef8d0e79", "channel-test", "1VMjzuq75WfStsQuWhgSIj"),
            RangerVector(RangerMode.VOD, "test-request-12345", "787a5e1c0508de960eaa69b744c25488", "req:/slb/v11/vod", "9fa8e20a0b10cbf475482a6e2d2d3dc4", "request-16-bytes", "76T8FZoknZNjSDMhNr1jv6oGcUTk9J5TERRTKpPAXKn"),
            RangerVector(RangerMode.VOD, "test-request-12345", "787a5e1c0508de960eaa69b744c25488", "resp:/slb/v11/vod", "c8475dbaf4996f783e1efd894438ccbd", "request-16-bytes", "qC7zTAhuqW__ilssHw5-AWpqYCkX8JxHrPPgOuNzIiV")
        )
        for (v in vectors) {
            val isResp = v.resource.startsWith("resp:")
            assertEquals(v.baseKey, XuperRangerCodec.rangerKeyHex(v.seed, v.mode))
            assertEquals(v.iv, XuperRangerCodec.rangerIvHex(v.baseKey, v.resource))
            assertEquals(v.encoded, XuperRangerCodec.rangerEncode(v.seed, v.mode, v.plain, isResp))
            assertEquals(v.plain, XuperRangerCodec.rangerDecode(v.seed, v.mode, v.encoded, isResp))
            val padCount = (4 - v.encoded.length % 4) % 4
            if (padCount > 0) {
                val padded = v.encoded + "=".repeat(padCount) + "\r\n"
                assertEquals(v.plain, XuperRangerCodec.rangerDecode(v.seed, v.mode, padded, isResp))
            }
        }
        assertNull(XuperRangerCodec.rangerDecode("a", RangerMode.LIVE, "not-valid!!!", true))
    }

    @Test
    fun rangerRequestId_matchesAllArm64Vectors() {
        assertEquals(
            "40KTePH_BB8jnBBBBBBBBBBY43E_BBBBBB",
            XuperRangerCodec.rangerRequestId(1234u, 0uL, 1793548800u, 0u)
        )
        assertEquals(
            "78fuL-YwKtaEbnBIzKiZzwEZAVbEaRNUcr",
            XuperRangerCodec.rangerRequestId(987654u, 1161981756646125696uL, 1793548801u, 305419896u)
        )
        assertEquals(
            "7fuycoDZZZZZZZZZZZZZZZZHFC5VRZZZZZ",
            XuperRangerCodec.rangerRequestId(4294967295u, 18446744073709551615uL, 1793548802u, 4294967295u)
        )
    }

    @Test
    fun rangerLiveAuth_and_slbLivePath_matchAllArm64Vectors() {
        assertEquals(
            "/live/test?token=synthetic&media_code=abc&sign2_method=sign_o3&instance=0&start_moment=1793548800123&sign2=1c4541c23a023d11d20979e6351aa3ae",
            XuperRangerCodec.rangerLiveContentAuth("/live/test?token=synthetic&media_code=abc", 0, 1793548800123uL)
        )
        assertEquals(
            "/live/%2Fcam?tag=alpha&token=a%2Fb%3D%3D&expires=1793550000&sign2_method=sign_o3&instance=7&start_moment=1793548800456&sign2=39084718f9df2931391989f8f05c9de4",
            XuperRangerCodec.rangerLiveContentAuth("/live/%2Fcam?tag=alpha&token=a%2Fb%3D%3D&expires=1793550000", 7, 1793548800456uL)
        )
        assertEquals(
            "/live/test?token=abc&sign2_method=sign_o3&instance=-1&start_moment=1793548800789&sign2=b5db6ede744e9c4d0f0bad97c3bb9f86",
            XuperRangerCodec.rangerLiveContentAuth("/live/test?token=abc", -1, 1793548800789uL)
        )
        assertEquals(
            "/watch.m3u8?sig=a%2Fb&expires=123",
            XuperRangerCodec.rangerLiveContentAuth("/watch.m3u8?sig=a%2Fb&expires=123", 0, 1793548800000uL)
        )
        assertEquals("", XuperRangerCodec.rangerLiveContentAuth("/bad\r\nInjected: 1", 0, 0uL))

        assertEquals("/live/channel-001.ts", XuperRangerCodec.rangerSlbLivePath("channel-001", ""))
        assertEquals("/live/channel_ABC.ts", XuperRangerCodec.rangerSlbLivePath("channel_ABC", "ts"))
        assertEquals("/live/test-channel.ts", XuperRangerCodec.rangerSlbLivePath("test-channel", "mpegts"))
        assertEquals("/live/channel-mp4.mp4", XuperRangerCodec.rangerSlbLivePath("channel-mp4", "mp4"))
        for (invalid in listOf("", "../bad", "bad?token=x", "bad#x", "bad\\path")) {
            assertEquals("", XuperRangerCodec.rangerSlbLivePath(invalid, "ts"))
        }
    }

    @Test
    fun switchLiveClient_resolvesCdnType1WithOriginalResourceSignatureAndVersion43404() = runBlocking {
        val seenApkVersions = mutableListOf<String>()
        var seenSlbRangerId = ""
        var seenSlbContentType = ""

        val mockInterceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()

            if (req.method == "GET" && url.contains("/slb/v9/live")) {
                seenSlbRangerId = req.header("Ranger-Id").orEmpty()
                seenSlbContentType = req.header("Content-Type").orEmpty()
                assertEquals(XuperRangerCodec.APP_ID, req.header("App"))
                assertEquals("43404", req.header("App-Version"))
                val encodedAuth = req.url.queryParameter("auth").orEmpty()
                val decodedAuth = XuperRangerCodec.rangerDecode(
                    XuperRangerCodec.KEY_BASE64,
                    RangerMode.LIVE,
                    encodedAuth,
                    response = false
                )
                assertEquals("https://auth.example/live?token=slb_tok", decodedAuth)

                val slbRespJson = JSONObject().put(
                    "servers",
                    JSONArray().apply {
                        put(JSONObject().put("media_url", "http://edge1.example.com/orig/path?token=live_tok&media_code=abc"))
                        put(JSONObject().put("media_url", "http://edge2.example.com/orig/path?token=live_tok2&media_code=abc"))
                    }
                ).toString()
                val encodedResp = XuperRangerCodec.rangerEncode(
                    XuperRangerCodec.KEY_BASE64,
                    RangerMode.LIVE,
                    slbRespJson,
                    response = true
                )!!
                return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(encodedResp.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }

            req.header("apkVer")?.let { seenApkVersions += it }
            val buf = Buffer()
            req.body?.writeTo(buf)
            val reqJson = JSONObject(XuperRangerCodec.decodeResponseData(buf.readUtf8())!!)
            val payload = when {
                url.endsWith("/v3/snToken") -> {
                    assertEquals("43404", reqJson.getString("apkVersion"))
                    JSONObject().put("snToken", "tok123").put("isNew", "0")
                }
                url.endsWith("/v8/active") -> JSONObject()
                    .put("userId", "12345")
                    .put("userToken", "utok")
                    .put("hasPay", "0")
                    .put("userIdentity", "1")
                    .put("portalCodeList", JSONArray().put(JSONObject().put("portalCode", "masnew")))
                url.endsWith("/v4/startPlayLive") -> {
                    assertTrue(reqJson.isNull("columnId"))
                    assertEquals("ch_001", reqJson.getString("channelCode"))
                    JSONObject().put(
                        "liveAddressList",
                        JSONArray().apply {
                            put(
                                JSONObject()
                                    .put("playCode", "ch_001_hd")
                                    .put("license", "lic_4")
                                    .put("tag", "free")
                                    .put("cdnType", "4")
                                    .put("AVFormat", "hls")
                            )
                            put(
                                JSONObject()
                                    .put("playCode", "ch_001_slb1")
                                    .put("license", "lic_1")
                                    .put("tag", "free")
                                    .put("cdnType", "1")
                                    .put("AVFormat", "ts")
                            )
                        }
                    )
                }
                url.endsWith("/v15/getSlbInfo") -> {
                    assertEquals("43404", reqJson.getString("appVer"))
                    assertEquals(1, reqJson.getInt("encMediaSupported"))
                    JSONObject()
                        .put("error_code", "0")
                        .put(
                            "cdn_list",
                            JSONArray().apply {
                                put(
                                    JSONObject()
                                        .put("tag", "live")
                                        .put("cdn_type", "4")
                                        .put("main_addr", "https://cdn4.example.com")
                                        .put("url_list", JSONArray().put(JSONObject().put("tag", "free").put("url", "wrong")))
                                )
                                put(
                                    JSONObject()
                                        .put("tag", "live")
                                        .put("cdn_type", "1")
                                        .put("main_addr", "http://slb1.example.com")
                                        .put("url_list", JSONArray().put(JSONObject().put("tag", "free").put("url", "https://auth.example/live?token=slb_tok")))
                                )
                            }
                        )
                }
                else -> JSONObject()
            }
            val wrapped = JSONObject()
                .put("returnCode", "0")
                .put("data", XuperRangerCodec.encodeRequest(payload.toString())!!)
                .toString()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(wrapped.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val liveClient = XuperSwitchLiveClient(
            context = null,
            baseHttpClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build()
        )
        val resolved = liveClient.resolveLive("portal:ch_001").getOrThrow()

        assertTrue(seenApkVersions.all { it == "43404" })
        assertTrue(seenSlbRangerId.length == 34)
        assertEquals("application/octet-stream", seenSlbContentType)
        assertEquals("http://edge1.example.com/live/ch_001_slb1.ts?token=live_tok&media_code=abc", resolved.url)
        assertEquals("video/mp2t", resolved.mimeType)
        assertEquals("SLB Tipo 1", resolved.sourceLabel)
        assertEquals("lic_1", resolved.headers["Content-License"])
        assertEquals("43404", resolved.headers["App-Version"])
        assertEquals("akamai-x-cache-on", resolved.headers["Pragma"])
        assertEquals(seenSlbRangerId, resolved.headers["Ranger-Id"])
        assertNotNull(resolved.headers["Content-Auth"])
        assertTrue(resolved.headers["Content-Auth"]!!.startsWith("/orig/path?token=live_tok&media_code=abc&sign2_method=sign_o3&instance=0&start_moment="))
        assertEquals(1, resolved.backupUrls.size)
        assertEquals("http://edge2.example.com/live/ch_001_slb1.ts?token=live_tok2&media_code=abc", resolved.backupUrls.first().url)
    }
}
