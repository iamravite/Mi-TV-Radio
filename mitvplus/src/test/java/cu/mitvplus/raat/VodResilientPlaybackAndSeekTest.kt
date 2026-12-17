package cu.mitvplus.raat

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.portal.DnsXResolver
import cu.mitvplus.raat.data.portal.LiveHlsBufferInterceptor
import cu.mitvplus.raat.data.portal.LiveMirrorEndpoint
import cu.mitvplus.raat.data.portal.LiveResilientDataSourceFactory
import cu.mitvplus.raat.data.portal.LiveSegmentMemoryCache
import cu.mitvplus.raat.data.portal.VodMediaCache
import cu.mitvplus.raat.data.portal.VodMirrorEndpoint
import cu.mitvplus.raat.data.portal.VodResilientDataSourceFactory
import cu.mitvplus.raat.ui.screens.VodSubtitleSupport
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VodResilientPlaybackAndSeekTest {

    @After
    fun tearDown() {
        VodMediaCache.clearDegradedVodCdnHosts()
        LiveSegmentMemoryCache.clear()
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
    }

    private class FakeRangeHttpDataSource(
        private val payload: ByteArray,
        private val supportRange: Boolean = true,
        private val failMidReadAtByte: Int? = null,
        private val failOnOpenWith503: Boolean = false,
        private val recordedRanges: MutableList<Pair<Long, Long>>? = null,
        private val recordedAuthHeaders: MutableList<String?>? = null,
        private val recordedHosts: MutableList<String?>? = null
    ) : BaseDataSource(true), HttpDataSource {

        private var activeUri: Uri? = null
        private var respHeaders: Map<String, List<String>> = emptyMap()
        private var pos = 0
        private var endExclusive = 0
        private var failedOnce = false

        override fun open(dataSpec: DataSpec): Long {
            activeUri = dataSpec.uri
            recordedRanges?.add(dataSpec.position to dataSpec.length)
            recordedAuthHeaders?.add(dataSpec.httpRequestHeaders["Content-Auth"])
            recordedHosts?.add(dataSpec.uri.host)

            if (failOnOpenWith503) {
                throw HttpDataSource.InvalidResponseCodeException(
                    503,
                    "Service Unavailable",
                    null,
                    emptyMap(),
                    dataSpec,
                    ByteArray(0)
                )
            }

            val start = dataSpec.position.coerceAtLeast(0L).toInt()
            if (start >= payload.size) {
                throw HttpDataSource.InvalidResponseCodeException(
                    416,
                    "Range Not Satisfiable",
                    null,
                    emptyMap(),
                    dataSpec,
                    ByteArray(0)
                )
            }

            if (!supportRange) {
                pos = start
                endExclusive = payload.size
                respHeaders = emptyMap()
                transferInitializing(dataSpec)
                transferStarted(dataSpec)
                return (payload.size - start).toLong()
            }

            val reqLen = if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length > 0L) {
                dataSpec.length.toInt()
            } else {
                payload.size - start
            }
            val actualLen = minOf(reqLen, payload.size - start)
            pos = start
            endExclusive = start + actualLen
            respHeaders = mapOf(
                "Content-Range" to listOf("bytes $start-${endExclusive - 1}/${payload.size}")
            )
            transferInitializing(dataSpec)
            transferStarted(dataSpec)
            return actualLen.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (pos >= endExclusive) return C.RESULT_END_OF_INPUT
            val failPoint = failMidReadAtByte
            if (failPoint != null && !failedOnce && pos >= failPoint) {
                failedOnce = true
                throw SocketTimeoutException("Simulated Starlink handover stall at byte $pos")
            }
            val toCopy = minOf(length, endExclusive - pos)
            System.arraycopy(payload, pos, buffer, offset, toCopy)
            pos += toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        override fun getUri(): Uri? = activeUri

        override fun close() {
            activeUri = null
        }

        override fun getResponseCode(): Int = if (supportRange) 206 else 200

        override fun getResponseHeaders(): Map<String, List<String>> = respHeaders

        override fun setRequestProperty(name: String, value: String) = Unit

        override fun clearRequestProperty(name: String) = Unit

        override fun clearAllRequestProperties() = Unit
    }

    private fun fakeHttpFactory(block: () -> HttpDataSource): HttpDataSource.Factory =
        object : HttpDataSource.Factory {
            override fun createDataSource(): HttpDataSource = block()
            override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory = this
        }

    @Test
    fun `chunked vod data source splits large progressive reads and recovers across mirrors without losing bytes`() {
        val totalBytes = 1024
        val fullPayload = ByteArray(totalBytes) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val primaryRanges = mutableListOf<Pair<Long, Long>>()
        val backupRanges = mutableListOf<Pair<Long, Long>>()
        val primaryAuths = mutableListOf<String?>()
        val backupAuths = mutableListOf<String?>()

        val primaryUrl = "https://cdn-primary.example.com/vod/inuyasha_1080.mp4?token=abc"
        val backupUrl = "https://cdn-backup.example.com/vod/inuyasha_1080.mp4?token=xyz"

        val factory = VodResilientDataSourceFactory(
            mirrors = listOf(
                VodMirrorEndpoint(
                    url = primaryUrl,
                    headers = mapOf("Content-Auth" to "auth_primary")
                ),
                VodMirrorEndpoint(
                    url = backupUrl,
                    headers = mapOf("Content-Auth" to "auth_backup")
                )
            ),
            chunkSizeBytes = 256L,
            endpointFactoryProvider = { mirror ->
                if (mirror.url == primaryUrl) {
                    fakeHttpFactory {
                        FakeRangeHttpDataSource(
                            payload = fullPayload,
                            supportRange = true,
                            failMidReadAtByte = 384,
                            recordedRanges = primaryRanges,
                            recordedAuthHeaders = primaryAuths
                        )
                    }
                } else {
                    fakeHttpFactory {
                        FakeRangeHttpDataSource(
                            payload = fullPayload,
                            supportRange = true,
                            failMidReadAtByte = null,
                            recordedRanges = backupRanges,
                            recordedAuthHeaders = backupAuths
                        )
                    }
                }
            }
        )

        val ds = factory.createDataSource()
        val reportedLength = ds.open(DataSpec(Uri.parse(primaryUrl), 0L, C.LENGTH_UNSET.toLong()))
        assertEquals(totalBytes.toLong(), reportedLength)
        assertEquals(Uri.parse(primaryUrl), ds.uri)

        val out = ByteArrayOutputStream()
        val buf = ByteArray(113)
        while (true) {
            val read = ds.read(buf, 0, buf.size)
            if (read == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, read)
        }
        ds.close()

        assertArrayEquals(fullPayload, out.toByteArray())
        assertTrue(primaryRanges.all { it.second <= 256L })
        assertTrue(primaryRanges.isNotEmpty())
        assertTrue(backupRanges.isNotEmpty())
        assertTrue(primaryAuths.all { it == "auth_primary" })
        assertTrue(backupAuths.all { it == "auth_backup" })
        assertTrue(VodMediaCache.isVodCdnHostDegraded(primaryUrl))
    }

    @Test
    fun `chunked vod data source starts accurately from arbitrary seek offset and handles unrangeable 200 ok streams`() {
        val totalBytes = 640
        val fullPayload = ByteArray(totalBytes) { i -> (i and 0xFF).toByte() }
        val rangeCalls = mutableListOf<Pair<Long, Long>>()
        val streamUrl = "https://cdn.example.com/vod/tcms_ep1.mp4"

        val seekFactory = VodResilientDataSourceFactory(
            mirrors = listOf(VodMirrorEndpoint(url = streamUrl)),
            chunkSizeBytes = 128L,
            endpointFactoryProvider = {
                fakeHttpFactory {
                    FakeRangeHttpDataSource(
                        payload = fullPayload,
                        supportRange = true,
                        recordedRanges = rangeCalls
                    )
                }
            }
        )
        val ds = seekFactory.createDataSource()
        val remainingLen = ds.open(DataSpec(Uri.parse(streamUrl), 200L, C.LENGTH_UNSET.toLong()))
        assertEquals(440L, remainingLen)
        val readOut = ByteArrayOutputStream()
        val buf = ByteArray(64)
        while (true) {
            val n = ds.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            readOut.write(buf, 0, n)
        }
        ds.close()
        assertArrayEquals(fullPayload.copyOfRange(200, totalBytes), readOut.toByteArray())
        assertEquals(200L, rangeCalls.first().first)

        val fullCalls = mutableListOf<Pair<Long, Long>>()
        val unrangeableFactory = VodResilientDataSourceFactory(
            mirrors = listOf(VodMirrorEndpoint(url = streamUrl)),
            chunkSizeBytes = 128L,
            endpointFactoryProvider = {
                fakeHttpFactory {
                    FakeRangeHttpDataSource(
                        payload = fullPayload,
                        supportRange = false,
                        recordedRanges = fullCalls
                    )
                }
            }
        )
        val ds2 = unrangeableFactory.createDataSource()
        assertEquals(totalBytes.toLong(), ds2.open(DataSpec(Uri.parse(streamUrl), 0L, C.LENGTH_UNSET.toLong())))
        val out2 = ByteArrayOutputStream()
        while (true) {
            val n = ds2.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out2.write(buf, 0, n)
        }
        ds2.close()
        assertArrayEquals(fullPayload, out2.toByteArray())
        assertEquals(1, fullCalls.size)
    }

    @Test
    fun `canonical vod cache key shares bytes across cdn mirrors and tokens while separating qualities and youtube`() {
        val mirrorA = Uri.parse("https://edge1.magiscdn.com/vod/inuyasha_peli1_1080p.mp4?token=tok1&expires=1799000")
        val mirrorB = Uri.parse("https://edge9.backupcdn.net/vod/inuyasha_peli1_1080p.mp4?auth=tok2&sig=zzz")
        val lowerRes = Uri.parse("https://edge1.magiscdn.com/vod/inuyasha_peli1_720p.mp4?token=tok1")
        assertEquals(VodMediaCache.canonicalVodCacheKey(mirrorA), VodMediaCache.canonicalVodCacheKey(mirrorB))
        assertNotEquals(VodMediaCache.canonicalVodCacheKey(mirrorA), VodMediaCache.canonicalVodCacheKey(lowerRes))

        val ytA = Uri.parse("https://rr1---sn.googlevideo.com/videoplayback?id=a&itag=18")
        val ytB = Uri.parse("https://rr2---sn.googlevideo.com/videoplayback?id=a&itag=22")
        assertNotEquals(VodMediaCache.canonicalVodCacheKey(ytA), VodMediaCache.canonicalVodCacheKey(ytB))
    }

    @Test
    fun `seek drift protection catches 1 minute jump and rejects clearing committed seek target until settled`() {
        assertTrue(VodSubtitleSupport.didVodSeekDrift(currentPosMs = 660_000L, targetSeekMs = 600_000L))
        assertFalse(VodSubtitleSupport.didVodSeekDrift(currentPosMs = 605_000L, targetSeekMs = 600_000L))

        val preserved = VodSubtitleSupport.preserveVodSeekRecoveryPositionMs(
            currentPosMs = 660_000L,
            lastSavedPosMs = 660_000L,
            resumeSeekTargetMs = 0L,
            lastCommittedSeekTargetMs = 600_000L,
            msSinceLastUserSeek = 3_000L
        )
        assertEquals(600_000L, preserved)

        assertFalse(
            VodSubtitleSupport.shouldClearCommittedVodSeek(
                isResolvingStream = false,
                isBuffering = false,
                isPlaying = true,
                isReadyState = true,
                currentPosMs = 660_000L,
                lastCommittedSeekTargetMs = 600_000L,
                msSinceLastUserSeek = 2_000L
            )
        )
        assertTrue(
            VodSubtitleSupport.shouldClearCommittedVodSeek(
                isResolvingStream = false,
                isBuffering = false,
                isPlaying = true,
                isReadyState = true,
                currentPosMs = 602_500L,
                lastCommittedSeekTargetMs = 600_000L,
                msSinceLastUserSeek = 2_000L
            )
        )
    }

    @Test
    fun `live resilient data source fails over across cdn mirrors mid segment preserves fallback headers and avoids blacklisting healthy hosts`() {
        val segPayload = ByteArray(512) { i -> ((i * 17 + 3) and 0xFF).toByte() }
        val playlistText = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:100
            #EXTINF:6.0,
            seg_100.ts
        """.trimIndent().toByteArray()

        val primaryLiveUrl = "http://live-edge1.example.com/live/ch10.m3u8"
        val backupLiveUrl = "http://live-edge2.example.com/live/ch10.m3u8"
        val hostsHit = mutableListOf<String?>()
        val authsSent = mutableListOf<String?>()
        val externalAuthsSent = mutableListOf<String?>()

        val fallbackWithHeaders = fakeHttpFactory {
            object : BaseDataSource(true), HttpDataSource {
                private var delegate = FakeRangeHttpDataSource(
                    payload = segPayload,
                    supportRange = true,
                    recordedHosts = hostsHit,
                    recordedAuthHeaders = externalAuthsSent
                )
                override fun open(dataSpec: DataSpec): Long {
                    externalAuthsSent.add("fallback_default_auth")
                    return delegate.open(dataSpec)
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int = delegate.read(buffer, offset, length)
                override fun getUri(): Uri? = delegate.uri
                override fun close() = delegate.close()
                override fun getResponseCode(): Int = delegate.responseCode
                override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }
        }

        val factory = LiveResilientDataSourceFactory(
            mirrors = listOf(
                LiveMirrorEndpoint(url = primaryLiveUrl, headers = mapOf("Content-Auth" to "live_auth_1")),
                LiveMirrorEndpoint(url = backupLiveUrl, headers = mapOf("Content-Auth" to "live_auth_2"))
            ),
            enableSegmentCache = false,
            fallbackFactory = fallbackWithHeaders,
            endpointFactoryProvider = { mirror ->
                if (mirror.url == primaryLiveUrl) {
                    fakeHttpFactory {
                        FakeRangeHttpDataSource(
                            payload = playlistText,
                            supportRange = false,
                            failOnOpenWith503 = true,
                            recordedHosts = hostsHit,
                            recordedAuthHeaders = authsSent
                        )
                    }
                } else {
                    fakeHttpFactory {
                        FakeRangeHttpDataSource(
                            payload = segPayload,
                            supportRange = true,
                            recordedHosts = hostsHit,
                            recordedAuthHeaders = authsSent
                        )
                    }
                }
            }
        )

        // 1. Segment download opens on edge1 -> 503 -> transparently rewrites host & auth to edge2
        val ds1 = factory.createDataSource()
        val segUrlEdge1 = Uri.parse("http://live-edge1.example.com/live/seg_100.ts?token=abc")
        ds1.open(DataSpec(segUrlEdge1))
        assertEquals("live-edge2.example.com", ds1.uri?.host)
        val out1 = ByteArrayOutputStream()
        val buf = ByteArray(128)
        while (true) {
            val r = ds1.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
            out1.write(buf, 0, r)
        }
        ds1.close()
        assertArrayEquals(segPayload, out1.toByteArray())
        assertTrue(VodMediaCache.isVodCdnHostDegraded(primaryLiveUrl))
        assertFalse(VodMediaCache.isVodCdnHostDegraded(backupLiveUrl))
        assertEquals(0L, LiveSegmentMemoryCache.currentSizeBytes())

        // 2. External/redirected segment host uses fallbackFactory (preserving default auth headers)
        val dsExternal = factory.createDataSource()
        dsExternal.open(DataSpec(Uri.parse("http://redirected-edge99.example.net/live/seg_101.ts")))
        dsExternal.close()
        assertTrue(externalAuthsSent.contains("fallback_default_auth"))
    }

    @Test
    fun `live hls buffer interceptor grants safe start cushion capped at 14s to avoid window eviction`() {
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        val widePlaylist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:500
            #EXTINF:6.0,
            s1.ts
            #EXTINF:6.0,
            s2.ts
            #EXTINF:6.0,
            s3.ts
            #EXTINF:6.0,
            s4.ts
            #EXTINF:6.0,
            s5.ts
            #EXTINF:6.0,
            s6.ts
            #EXTINF:6.0,
            s7.ts
        """.trimIndent()
        val processed = LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = widePlaylist,
            streamKey = "live_wide_test",
            baseUrl = null
        )
        val match = Regex("""#EXT-X-START:TIME-OFFSET=-(\d+(?:\.\d+)?)""").find(processed.manifestText)
        assertTrue(match != null)
        val offsetSec = match!!.groupValues[1].toDouble()
        assertTrue("Expected safe bounded cushion in 10s..14.5s for 42s window, got $offsetSec", offsetSec in 10.0..14.5)
    }

    @Test
    fun `live hls buffer interceptor avoids aggressive start offset on tight 3 segment windows`() {
        LiveHlsBufferInterceptor.resetSession(cancelConnections = true)
        val tight12s = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXT-X-MEDIA-SEQUENCE:200
            #EXTINF:4.0,
            s1.ts
            #EXTINF:4.0,
            s2.ts
            #EXTINF:4.0,
            s3.ts
        """.trimIndent()
        val processed12s = LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = tight12s,
            streamKey = "live_tight_12s",
            baseUrl = null
        )
        assertFalse(
            "Tight 12s 3-segment sliding window must not inject aggressive #EXT-X-START near eviction edge",
            processed12s.manifestText.contains("#EXT-X-START:")
        )

        val tight15s = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:5
            #EXT-X-MEDIA-SEQUENCE:300
            #EXTINF:5.0,
            a1.ts
            #EXTINF:5.0,
            a2.ts
            #EXTINF:5.0,
            a3.ts
        """.trimIndent()
        val processed15s = LiveHlsBufferInterceptor.normalizeLiveManifest(
            rawManifest = tight15s,
            streamKey = "live_tight_15s",
            baseUrl = null
        )
        val match15s = Regex("""#EXT-X-START:TIME-OFFSET=-(\d+(?:\.\d+)?)""").find(processed15s.manifestText)
        assertTrue(match15s != null)
        val offset15s = match15s!!.groupValues[1].toDouble()
        assertTrue("Expected bounded <= 5.0s offset for 15s 3-segment window, got $offset15s", offset15s in 3.0..5.0)
    }

    @Test
    fun `vodSubtitleSupport picks untried live h264 variant and rewrites cdn backup urls`() {
        val variants = listOf(
            StreamQualityVariant(
                label = "720p · H265",
                heightPx = 720,
                streamUrl = "http://cdn1.example.com/live/ch_720_hevc.m3u8",
                headers = mapOf("Content-Auth" to "a1", "Content-License" to "lic_hevc"),
                trackIndex = 0,
                codec = "H265"
            ),
            StreamQualityVariant(
                label = "1080p · H264",
                heightPx = 1080,
                streamUrl = "http://cdn1.example.com/live/ch_1080_h264.m3u8",
                headers = mapOf("Content-Auth" to "a1", "Content-License" to "lic_h264"),
                trackIndex = 1,
                codec = "H264"
            ),
            StreamQualityVariant(
                label = "480p · H265",
                heightPx = 480,
                streamUrl = "http://cdn1.example.com/live/ch_480_hevc.m3u8",
                headers = mapOf("Content-Auth" to "a1", "Content-License" to "lic_sd"),
                trackIndex = 2,
                codec = "H265"
            )
        )
        val nextIdx = VodSubtitleSupport.pickNextUntriedLiveVariantIndex(
            variants = variants,
            triedIndices = setOf(0),
            currentIdx = 0
        )
        assertEquals(1, nextIdx)

        val rewritten = VodSubtitleSupport.rewriteLiveBackupsForVariant(
            primaryUrl = variants[0].streamUrl,
            variantUrl = variants[1].streamUrl,
            variantHeaders = variants[1].headers,
            originalBackups = listOf(
                BackupStreamUrl("http://cdn2.example.com/live/ch_720_hevc.m3u8", mapOf("Content-Auth" to "a2", "Content-License" to "lic_hevc")),
                BackupStreamUrl("https://cdn1.example.com/live/ch_720_hevc.m3u8", mapOf("Content-Auth" to "a1", "Content-License" to "lic_hevc"))
            )
        )
        assertEquals(
            listOf(
                "http://cdn2.example.com/live/ch_1080_h264.m3u8",
                "https://cdn1.example.com/live/ch_1080_h264.m3u8"
            ),
            rewritten.map { it.url }
        )
        assertEquals("a2", rewritten[0].headers["Content-Auth"])
        assertEquals("lic_h264", rewritten[0].headers["Content-License"])
    }

    @Test
    fun `dnsXResolver falls back to system dns for localhost when doh unavailable`() {
        val addrs = DnsXResolver.lookup("localhost")
        assertTrue("Expected system DNS fallback to resolve localhost", addrs.isNotEmpty())
        assertTrue(addrs.any { it.hostAddress == "127.0.0.1" })
    }
}
