package cu.mitvplus.raat

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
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
    fun `live resilient data source tracks 302 redirect host for failover and skips leading bytes on 200 OK resume`() {
        val segPayload = ByteArray(1024) { i -> ((i * 19 + 5) and 0xFF).toByte() }
        val playlistText = "#EXTM3U\n#EXT-X-TARGETDURATION:6\nseg_1.ts\n".toByteArray()

        val mirror1Slb = "http://slb1.example.com/live/ch5.m3u8"
        val mirror2Slb = "http://slb2.example.com/live/ch5.m3u8"
        val edge1RedirectHost = "185.10.20.30"
        val seenHostsMirror2 = mutableListOf<String?>()
        val seenAuthsMirror2 = mutableListOf<String?>()

        // Redirecting upstream: SLB1 -> 302 edge1RedirectHost; edge1RedirectHost fails mid-read at byte 256
        val mirror1Factory = fakeHttpFactory {
            object : BaseDataSource(true), HttpDataSource {
                private var currentUri: Uri? = null
                private var activeBytes: ByteArray = ByteArray(0)
                private var readPos = 0
                override fun open(dataSpec: DataSpec): Long {
                    val reqUrl = dataSpec.uri.toString()
                    if (reqUrl.contains("/live/ch5.m3u8")) {
                        currentUri = Uri.parse("http://$edge1RedirectHost:8080/live/ch5.m3u8?t=redir1")
                        activeBytes = playlistText
                        readPos = 0
                        return activeBytes.size.toLong()
                    }
                    // Subsequent segment opened against edge1RedirectHost -> fail mid-segment at 256
                    currentUri = dataSpec.uri
                    activeBytes = segPayload
                    readPos = dataSpec.position.toInt().coerceAtLeast(0)
                    return (activeBytes.size - readPos).toLong()
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (activeBytes === segPayload && readPos >= 256) {
                        throw SocketTimeoutException("Simulated Starlink drop on redirected edge1")
                    }
                    if (readPos >= activeBytes.size) return C.RESULT_END_OF_INPUT
                    val n = minOf(length, activeBytes.size - readPos)
                    System.arraycopy(activeBytes, readPos, buffer, offset, n)
                    readPos += n
                    return n
                }
                override fun getUri(): Uri? = currentUri
                override fun close() = Unit
                override fun getResponseCode(): Int = 200
                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }
        }

        // Mirror2: returns 200 OK (ignoring Range header, starting from byte 0) when resuming mid-segment!
        val mirror2Factory = fakeHttpFactory {
            object : BaseDataSource(true), HttpDataSource {
                private var currentUri: Uri? = null
                private var readPos = 0
                override fun open(dataSpec: DataSpec): Long {
                    currentUri = dataSpec.uri
                    seenHostsMirror2 += dataSpec.uri.host
                    seenAuthsMirror2 += dataSpec.httpRequestHeaders["Content-Auth"]
                    readPos = 0 // Ignores Range and serves from byte 0 with 200 OK
                    return segPayload.size.toLong()
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (readPos >= segPayload.size) return C.RESULT_END_OF_INPUT
                    val n = minOf(length, segPayload.size - readPos)
                    System.arraycopy(segPayload, readPos, buffer, offset, n)
                    readPos += n
                    return n
                }
                override fun getUri(): Uri? = currentUri
                override fun close() = Unit
                override fun getResponseCode(): Int = 200
                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }
        }

        val factory = LiveResilientDataSourceFactory(
            mirrors = listOf(
                LiveMirrorEndpoint(url = mirror1Slb, headers = mapOf("Content-Auth" to "auth_m1")),
                LiveMirrorEndpoint(url = mirror2Slb, headers = mapOf("Content-Auth" to "auth_m2"))
            ),
            enableSegmentCache = false,
            endpointFactoryProvider = { mirror ->
                if (mirror.url == mirror1Slb) mirror1Factory else mirror2Factory
            }
        )

        // Step 1: Open root playlist -> 302 redirect to edge1RedirectHost is recorded on mirror 0
        val dsPlaylist = factory.createDataSource()
        dsPlaylist.open(DataSpec(Uri.parse(mirror1Slb)))
        assertEquals(edge1RedirectHost, dsPlaylist.uri?.host)
        dsPlaylist.close()

        // Step 2: Open segment against redirected edge1RedirectHost -> drops at 256 -> fails over to slb2 with 200 OK resume
        val dsSeg = factory.createDataSource()
        dsSeg.open(DataSpec(Uri.parse("http://$edge1RedirectHost:8080/live/seg_1.ts")))
        val received = ByteArrayOutputStream()
        val buf = ByteArray(128)
        while (true) {
            val r = dsSeg.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
            received.write(buf, 0, r)
        }
        dsSeg.close()

        assertArrayEquals(segPayload, received.toByteArray())
        assertTrue(seenHostsMirror2.contains("slb2.example.com"))
        assertTrue(seenAuthsMirror2.contains("auth_m2"))
    }

    @Test
    fun `live resilient data source resets redirected edge playlist path back to backup mirror root slb uri`() {
        val mirror1Playlist = "#EXTM3U\n#EXT-X-TARGETDURATION:4\nseg_1.ts\n".toByteArray()
        val mirror2Playlist = "#EXTM3U\n#EXT-X-TARGETDURATION:4\nseg_2.ts\n".toByteArray()
        val mirror1Root = "http://slb1.example.com/live/ch88.m3u8"
        val mirror2Root = "http://slb2.example.com/live/ch88.m3u8"
        val edgeRedirectPlaylist = "http://203.0.113.45:8080/hls/edge_session_99/index.m3u8?e=1799999999"
        val requestedUrlsMirror2 = mutableListOf<String>()
        var failEdgePlaylistOnce = true

        val mirror1Factory = fakeHttpFactory {
            object : BaseDataSource(true), HttpDataSource {
                private var currentUri: Uri? = null
                private var payload = mirror1Playlist
                private var pos = 0
                override fun open(dataSpec: DataSpec): Long {
                    if (dataSpec.uri.toString().contains("/live/ch88.m3u8")) {
                        currentUri = Uri.parse(edgeRedirectPlaylist)
                        payload = mirror1Playlist
                        pos = 0
                        return payload.size.toLong()
                    }
                    if (failEdgePlaylistOnce) {
                        failEdgePlaylistOnce = false
                        throw HttpDataSource.InvalidResponseCodeException(
                            503,
                            "Edge Overloaded",
                            null,
                            emptyMap(),
                            dataSpec,
                            ByteArray(0)
                        )
                    }
                    currentUri = dataSpec.uri
                    payload = mirror1Playlist
                    pos = 0
                    return payload.size.toLong()
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (pos >= payload.size) return C.RESULT_END_OF_INPUT
                    val n = minOf(length, payload.size - pos)
                    System.arraycopy(payload, pos, buffer, offset, n)
                    pos += n
                    return n
                }
                override fun getUri(): Uri? = currentUri
                override fun close() = Unit
                override fun getResponseCode(): Int = 200
                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }
        }

        val mirror2Factory = fakeHttpFactory {
            object : BaseDataSource(true), HttpDataSource {
                private var currentUri: Uri? = null
                private var pos = 0
                override fun open(dataSpec: DataSpec): Long {
                    requestedUrlsMirror2 += dataSpec.uri.toString()
                    currentUri = dataSpec.uri
                    pos = 0
                    return mirror2Playlist.size.toLong()
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (pos >= mirror2Playlist.size) return C.RESULT_END_OF_INPUT
                    val n = minOf(length, mirror2Playlist.size - pos)
                    System.arraycopy(mirror2Playlist, pos, buffer, offset, n)
                    pos += n
                    return n
                }
                override fun getUri(): Uri? = currentUri
                override fun close() = Unit
                override fun getResponseCode(): Int = 200
                override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
                override fun setRequestProperty(name: String, value: String) = Unit
                override fun clearRequestProperty(name: String) = Unit
                override fun clearAllRequestProperties() = Unit
            }
        }

        val factory = LiveResilientDataSourceFactory(
            mirrors = listOf(
                LiveMirrorEndpoint(url = mirror1Root, headers = mapOf("Content-Auth" to "auth_1")),
                LiveMirrorEndpoint(url = mirror2Root, headers = mapOf("Content-Auth" to "auth_2"))
            ),
            enableSegmentCache = false,
            endpointFactoryProvider = { mirror ->
                if (mirror.url == mirror1Root) mirror1Factory else mirror2Factory
            }
        )

        // Step 1: initial open redirects to edge worker with distinct path
        val ds1 = factory.createDataSource()
        ds1.open(DataSpec(Uri.parse(mirror1Root)))
        assertEquals(edgeRedirectPlaylist, ds1.uri.toString())
        ds1.close()

        // Step 2: subsequent poll on redirected edge URL gets 503 -> failover MUST call mirror2Root (/live/ch88.m3u8)
        val ds2 = factory.createDataSource()
        ds2.open(DataSpec(Uri.parse(edgeRedirectPlaylist)))
        ds2.close()
        assertEquals(listOf(mirror2Root), requestedUrlsMirror2)
    }

    @androidx.media3.common.util.UnstableApi
    @Test
    fun `live hls configuration detects access units disables chunkless prep and protects active buffering`() {
        val flags = VodSubtitleSupport.resolveLiveTsExtractorFlags()
        val auFlag = androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        val nonIdrFlag = androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
        assertTrue((flags and auFlag) != 0)
        assertTrue((flags and nonIdrFlag) != 0)
        assertFalse(VodSubtitleSupport.resolveLiveAllowChunklessPreparation())

        assertTrue(
            VodSubtitleSupport.isActivelyBufferingLiveDownload(
                isLiveTarget = true,
                isBufferingState = true,
                nowBufferedPosMs = 6_000L,
                lastBufferedPosMs = 4_000L,
                activeBufferingSeconds = 3
            )
        )
        assertFalse(
            VodSubtitleSupport.isActivelyBufferingLiveDownload(
                isLiveTarget = true,
                isBufferingState = true,
                nowBufferedPosMs = 4_050L,
                lastBufferedPosMs = 4_000L,
                activeBufferingSeconds = 3
            )
        )
    }
}


