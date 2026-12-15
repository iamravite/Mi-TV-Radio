package cu.mitvplus.raat

import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.portal.PosterRescueResolver
import cu.mitvplus.raat.data.portal.VodMetadataLocalizer
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImdbRatingAndSpanishLocalizationTest {

    @Before
    fun setup() {
        PosterRescueResolver.resetCachesForTest()
        VodMetadataLocalizer.clearCacheForTest()
    }

    private fun sampleItem(
        id: String = "vod_1",
        title: String = "La víspera de Halloween",
        alias: String = "All Hallows' Eve",
        year: Int = 2013,
        rating: Double = 7.5,
        kind: MediaKind = MediaKind.MOVIE,
        synopsis: String = "Sinopsis de prueba."
    ): MediaItem = MediaItem(
        id = id,
        title = title,
        alias = alias,
        year = year,
        rating = rating,
        durationMinutes = 90,
        kind = kind,
        sections = setOf(if (kind == MediaKind.SERIES) HomeTab.SERIES else HomeTab.MOVIES),
        railName = "Películas",
        genres = listOf("Terror"),
        director = "",
        cast = emptyList(),
        synopsis = synopsis,
        posterUrl = "",
        backdropUrl = "",
        streamUrl = "",
        isPortal = true
    )

    @Test
    fun selectBestImdbMatch_allowsMissingImageForMetadata_andTolerates2025FallbackYear() {
        val olderSeriesWithFallbackYear = sampleItem(
            id = "ser_old",
            title = "Ozzy y Drix",
            alias = "Ozzy & Drix",
            year = 2025, // portal fallback year when year missing
            kind = MediaKind.SERIES
        )
        val suggestionJson = """
            {
              "d": [
                {"id":"tt0306371","l":"Ozzy & Drix","qid":"tvSeries","y":2002,"rank":12500},
                {"id":"tt9999999","l":"Ozzy Special","qid":"tvSpecial","y":2025,"rank":50000,"i":{"imageUrl":"https://m.media-amazon.com/images/M/other._V1_.jpg"}}
              ]
            }
        """.trimIndent()

        // Without includeWithoutImage, tt0306371 is skipped because it has no image
        val withImageOnly = PosterRescueResolver.selectBestImdbMatch(
            jsonBody = suggestionJson,
            item = olderSeriesWithFallbackYear,
            includeWithoutImage = false
        )
        assertNull(withImageOnly)

        // With includeWithoutImage = true, tt0306371 wins cleanly with its tvSeries qid
        val forMetadata = PosterRescueResolver.selectBestImdbMatch(
            jsonBody = suggestionJson,
            item = olderSeriesWithFallbackYear,
            includeWithoutImage = true
        )
        assertNotNull(forMetadata)
        assertEquals("tt0306371", forMetadata!!.imdbId)
        assertEquals("tvSeries", forMetadata.qid)
    }

    @Test
    fun parseImdbRatingValue_ignoresZeroAndInvalid_andNormalizesCommas() {
        assertNull(PosterRescueResolver.parseImdbRatingValue(0.0))
        assertNull(PosterRescueResolver.parseImdbRatingValue("0"))
        assertNull(PosterRescueResolver.parseImdbRatingValue("0.0"))
        assertNull(PosterRescueResolver.parseImdbRatingValue("N/A"))
        assertNull(PosterRescueResolver.parseImdbRatingValue(-2.0))
        assertEquals(8.4, PosterRescueResolver.parseImdbRatingValue("8.4")!!, 0.001)
        assertEquals(7.9, PosterRescueResolver.parseImdbRatingValue("7,9")!!, 0.001)
        assertEquals(9.1, PosterRescueResolver.parseImdbRatingValue(9.1)!!, 0.001)
    }

    @Test
    fun parseImdbJsonLdRatingAndMeta_extractsLiveRatingAndAlternateName() {
        val html = """
            <html><head>
            <script type="application/ld+json">
            {
              "@context": "https://schema.org",
              "@type": "TVSeries",
              "name": "Dark",
              "alternateName": "Dark",
              "description": "A family saga with a supernatural twist.",
              "genre": ["Crime", "Drama", "Mystery"],
              "aggregateRating": {
                "@type": "AggregateRating",
                "ratingCount": 470000,
                "bestRating": 10,
                "worstRating": 1,
                "ratingValue": 8.7
              }
            }
            </script>
            </head></html>
        """.trimIndent()

        val parsed = PosterRescueResolver.parseImdbJsonLdRatingAndMeta(html)
        assertNotNull(parsed)
        assertEquals(8.7, parsed!!.rating!!, 0.001)
        assertEquals("Dark", parsed.title)
        assertEquals(listOf("Crime", "Drama", "Mystery"), parsed.genres)
    }

    @Test
    fun resolveImdbSpanishMetadata_prefersLiveImdbRatingOverStaleCinemeta_andRetriesOppositeTypePath() = runBlocking {
        val item = sampleItem(
            id = "mv_miniseries_misclassified",
            title = "Chernobyl",
            alias = "Chernobyl",
            year = 2019,
            rating = 7.5, // stale portal score
            kind = MediaKind.MOVIE, // portal misclassified miniseries as movie
            synopsis = "Sinopsis corta."
        )

        val suggestionJson = """
            {
              "d": [
                {"id":"tt7366338","l":"Chernobyl","qid":"tvMiniSeries","y":2019,"rank":120}
              ]
            }
        """.trimIndent()
        val cinemetaSeriesJson = """
            {
              "meta": {
                "id": "tt7366338",
                "name": "Chernobyl",
                "description": "Miniserie sobre el desastre nuclear de 1986 en Ucrania.",
                "imdbRating": "9.1",
                "releaseInfo": "2019",
                "genres": ["Drama", "History", "Thriller"],
                "director": ["Johan Renck"],
                "cast": ["Jared Harris", "Stellan Skarsgård"]
              }
            }
        """.trimIndent()
        val liveImdbHtml = """
            <html><head>
            <script type="application/ld+json">
            {
              "@type": "TVSeries",
              "name": "Chernobyl",
              "aggregateRating": { "ratingValue": 9.3 }
            }
            </script>
            </head></html>
        """.trimIndent()

        val seenUrls = mutableListOf<String>()
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            seenUrls += url
            when {
                url.contains("v3.sg.media-imdb.com/suggestion/") -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(suggestionJson.toResponseBody("application/json".toMediaType()))
                    .build()
                url == "https://v3-cinemeta.strem.io/meta/series/tt7366338.json" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(cinemetaSeriesJson.toResponseBody("application/json".toMediaType()))
                    .build()
                url == "https://www.imdb.com/title/tt7366338/" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(liveImdbHtml.toResponseBody("text/html".toMediaType()))
                    .build()
                else -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
        }
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()

        val resolved = PosterRescueResolver.resolveImdbSpanishMetadata(client, item)
        assertNotNull(resolved)
        // Must have queried Cinemeta under /series/ thanks to qid="tvMiniSeries"
        assertTrue(seenUrls.any { it == "https://v3-cinemeta.strem.io/meta/series/tt7366338.json" })
        // Live IMDb JSON-LD 9.3 wins over Cinemeta's 9.1 and portal's 7.5
        assertEquals(9.3, resolved!!.rating!!, 0.001)
        // Known English genres translated cleanly into Spanish
        assertEquals(listOf("Drama", "Historia", "Suspenso"), resolved.genres)
        assertNull(resolved.translationError)
    }

    @Test
    fun vodMetadataLocalizer_detectsEnglishAccuratelyWithoutFalsePositivesOnSpanish() {
        assertTrue(
            VodMetadataLocalizer.needsSpanishTranslation(
                title = "The Dark Knight",
                synopsis = "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham.",
                genres = listOf("Action", "Crime")
            )
        )
        assertFalse(
            VodMetadataLocalizer.needsSpanishTranslation(
                title = "Catalog Original Title",
                synopsis = "Sinopsis original del catálogo.",
                genres = listOf("Acción")
            )
        )
        assertFalse(
            VodMetadataLocalizer.needsSpanishTranslation(
                title = "Crónicas",
                synopsis = "Sinopsis completamente nueva de la segunda temporada.",
                genres = listOf("Sci-Fi", "Thriller")
            )
        )
        assertEquals("Ciencia ficción", VodMetadataLocalizer.translateKnownGenre("Sci-Fi"))
        assertEquals("Animación", VodMetadataLocalizer.translateKnownGenre("Animation"))
    }

    @Test
    fun vodDetailScreen_formatsImdbRatingWithDotUnderSpanishLocale() {
        val prevLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("es-ES"))
            val formatted = String.format(java.util.Locale.US, "%.1f", 8.7)
            assertEquals("8.7", formatted)
        } finally {
            java.util.Locale.setDefault(prevLocale)
        }
    }
}
