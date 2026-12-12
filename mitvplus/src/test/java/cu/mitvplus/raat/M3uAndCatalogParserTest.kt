package cu.mitvplus.raat

import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uAndCatalogParserTest {

    @Test
    fun parseM3uPlaylist_extractsChannelMetadata() {
        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://example.com/logo.png" group-title="Cine",Cine Clásico HD
            https://example.com/stream.m3u8
            #EXTINF:-1 group-title="Deportes",Deportes Live
            http://example.com/sports.ts
        """.trimIndent()

        val channels = M3uAndCatalogParser.parseM3uPlaylist(sampleM3u, sourceId = "test", startingChannelNumber = 200)
        assertEquals(2, channels.size)
        assertEquals(200, channels[0].number)
        assertEquals("Cine Clásico HD", channels[0].name)
        assertEquals("Cine", channels[0].category)
        assertEquals("https://example.com/logo.png", channels[0].logoUrl)
        assertEquals("Deportes Live", channels[1].name)
    }

    @Test
    fun normalizeCatalog_movesFamilyCartoonsFromAnimeToKids_andKeepsFirstRow() {
        val raw = listOf(
            MediaItem(
                id = "1",
                title = "Mickey: Mi pobre angelito",
                year = 2026,
                rating = 7.5,
                durationMinutes = 80,
                kind = MediaKind.ANIME,
                sections = setOf(HomeTab.ANIME),
                railName = "Película de Anime",
                genres = listOf("Animación"),
                director = "Disney",
                cast = emptyList(),
                synopsis = "Test",
                posterUrl = "",
                backdropUrl = "",
                streamUrl = "https://example.com/1.mp4"
            ),
            MediaItem(
                id = "2",
                title = "Chainsaw Man",
                year = 2026,
                rating = 9.0,
                durationMinutes = 100,
                kind = MediaKind.ANIME,
                sections = setOf(HomeTab.ANIME),
                railName = "Novedades 2026",
                genres = listOf("Anime"),
                director = "MAPPA",
                cast = emptyList(),
                synopsis = "Test",
                posterUrl = "",
                backdropUrl = "",
                streamUrl = "https://example.com/2.mp4",
                is2026Release = true
            ),
            MediaItem(
                id = "2",
                title = "Chainsaw Man",
                year = 2026,
                rating = 9.0,
                durationMinutes = 100,
                kind = MediaKind.ANIME,
                sections = setOf(HomeTab.FEATURED),
                railName = "Otras",
                genres = listOf("Anime"),
                director = "MAPPA",
                cast = emptyList(),
                synopsis = "Test",
                posterUrl = "",
                backdropUrl = "",
                streamUrl = "https://example.com/2.mp4"
            )
        )

        val normalized = M3uAndCatalogParser.normalizeCatalogItems(raw)
        assertEquals(2, normalized.size)
        val mickey = normalized.first { it.id == "1" }
        assertFalse(HomeTab.ANIME in mickey.sections)
        assertTrue(HomeTab.KIDS in mickey.sections)

        val chainsaw = normalized.first { it.id == "2" }
        assertEquals("Novedades 2026", chainsaw.railName)
        assertTrue(HomeTab.FEATURED in chainsaw.sections)
    }

    @Test
    fun unseenHeroRotation_excludesDisplayedHeroTiles() {
        val items = (1..8).map { i ->
            MediaItem(
                id = "id_$i",
                title = "Title $i",
                year = 2026,
                rating = 8.0,
                durationMinutes = 90,
                kind = MediaKind.MOVIE,
                sections = setOf(HomeTab.MOVIES),
                railName = "Estrenos",
                genres = listOf("Acción"),
                director = "Dir",
                cast = emptyList(),
                synopsis = "Sinopsis",
                posterUrl = "",
                backdropUrl = "",
                streamUrl = "https://example.com/$i.mp4"
            )
        }
        val shown = items.take(5)
        val rotation = M3uAndCatalogParser.unseenHeroRotation(items, shown)
        assertEquals(listOf("id_6", "id_7", "id_8"), rotation.map { it.id })
    }
}
