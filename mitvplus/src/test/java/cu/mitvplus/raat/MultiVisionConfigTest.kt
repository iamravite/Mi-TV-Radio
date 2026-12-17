package cu.mitvplus.raat

import cu.mitvplus.raat.data.portal.DnsXResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class MultiVisionConfigTest {

    @Test
    fun buildConfig_hasRequestedPackageAndCubaDateVersion() {
        assertEquals("cu.mitvplus.raat", BuildConfig.APPLICATION_ID)
        val expectedCubaYyMmDd = ZonedDateTime.now(ZoneId.of("America/Havana"))
            .format(DateTimeFormatter.ofPattern("yyMMdd"))
        assertEquals(expectedCubaYyMmDd, BuildConfig.VERSION_NAME)
        assertEquals(expectedCubaYyMmDd.toInt(), BuildConfig.VERSION_CODE)
        assertTrue(BuildConfig.VERSION_NAME.matches(Regex("\\d{6}")))
    }

    @Test
    fun playerStreamAndImageClients_haveIsolatedBoundedPools() {
        val playerClient = DnsXResolver.playerStreamOkHttpClient()
        val portalClient = DnsXResolver.portalOkHttpClient()
        val imageClient = DnsXResolver.imageOkHttpClient()

        assertNotSame(playerClient, portalClient)
        assertNotSame(playerClient, imageClient)
        assertNotSame(playerClient.dispatcher, portalClient.dispatcher)
        assertNotSame(playerClient.dispatcher, imageClient.dispatcher)
        assertTrue(playerClient.dispatcher.maxRequestsPerHost >= 12)
        assertTrue(imageClient.dispatcher.maxRequestsPerHost >= 8)

        val downloadClient = DnsXResolver.downloadOkHttpClient()
        assertNotSame(downloadClient, playerClient)
        assertEquals(10, cu.mitvplus.raat.data.VodDownloadQueueManager.MAX_CONCURRENT_DOWNLOADS)
        assertTrue(downloadClient.dispatcher.maxRequests >= 60)
        assertTrue(downloadClient.dispatcher.maxRequestsPerHost >= 32)
    }
}
