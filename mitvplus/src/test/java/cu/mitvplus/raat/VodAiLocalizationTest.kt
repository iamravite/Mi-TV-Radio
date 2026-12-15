package cu.mitvplus.raat

import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import cu.mitvplus.raat.data.ai.GeminiVodLocalizationRepository
import cu.mitvplus.raat.data.ai.VodLocalizationRequestItem
import cu.mitvplus.raat.data.ai.VodSpanishHeuristic
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.SeasonalThemeMode
import cu.mitvplus.raat.ui.screens.WelcomeScreen
import cu.mitvplus.raat.ui.screens.XuperMobileTopBar
import cu.mitvplus.raat.ui.screens.XuperSideNavigationRail
import cu.mitvplus.raat.ui.theme.ActiveSeason
import cu.mitvplus.raat.ui.theme.XuperTVTheme
import cu.mitvplus.raat.ui.theme.resolveSeasonalPalette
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VodAiLocalizationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun spanishHeuristic_detectsNonSpanishAndLongSynopsesAccurately() {
        assertTrue(
            VodSpanishHeuristic.needsLocalization(
                rawTitle = "The Dark Knight",
                rawSynopsis = "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological tests."
            )
        )

        assertFalse(
            VodSpanishHeuristic.needsLocalization(
                rawTitle = "El secreto de sus ojos",
                rawSynopsis = "Un exoficial de justicia investiga un crimen sin resolver en Buenos Aires."
            )
        )

        val longSpanish = "En un futuro cercano, una tripulación internacional emprende una misión peligrosa más allá del sistema solar para descubrir el origen de una señal misteriosa que amenaza la estabilidad del planeta Tierra y a todas sus naciones."
        assertTrue(VodSpanishHeuristic.isSynopsisTooLong(longSpanish))
        assertTrue(VodSpanishHeuristic.needsLocalization("La señal", longSpanish))

        val compacted = VodSpanishHeuristic.compactLocally(longSpanish)
        assertTrue(compacted.length <= VodSpanishHeuristic.MAX_COMPACT_SYNOPSIS_CHARS)
    }

    @Test
    fun geminiRepository_translatesSummarizesCachesAndHydratesMediaItem() = runBlocking {
        val tempDir = Files.createTempDirectory("vod_ai_test").toFile()
        try {
            val mockJsonResponse = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {
                            "text": "{\"items\":[{\"id\":\"mv_1\",\"titleEs\":\"El Caballero de la Noche\",\"synopsisEs\":\"Batman enfrenta al caos desatado por el Joker en Ciudad Gótica.\"}]}"
                          }
                        ]
                      }
                    }
                  ]
                }
            """.trimIndent()

            var interceptedHeaderKey: String? = null
            val mockClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    interceptedHeaderKey = req.header("x-goog-api-key")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(mockJsonResponse.toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()

            val repo = GeminiVodLocalizationRepository(
                filesDir = tempDir,
                apiKeyProvider = { "test-gemini-key-123" },
                httpClient = mockClient
            )

            assertTrue(repo.hasConfiguredApiKey())
            val res = repo.localizeSingle(
                cacheKey = "mv_1",
                rawTitle = "The Dark Knight",
                rawSynopsis = "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological and physical tests of his ability to fight injustice."
            )
            assertTrue(res.isSuccess)
            assertEquals("test-gemini-key-123", interceptedHeaderKey)
            val entry = res.getOrThrow()
            assertEquals("El Caballero de la Noche", entry.title)
            assertEquals("Batman enfrenta al caos desatado por el Joker en Ciudad Gótica.", entry.synopsis)
            assertTrue(entry.titleWasTranslated)
            assertTrue(entry.synopsisWasProcessed)

            // Verify persistence into a fresh repository instance using the same filesDir
            val reloadedRepo = GeminiVodLocalizationRepository(
                filesDir = tempDir,
                apiKeyProvider = { "GEMINI_API_KEY_DEFAULT_VALUE" }
            )
            assertFalse(reloadedRepo.hasConfiguredApiKey())
            val sourceItem = MediaItem(
                id = "mv_1",
                title = "The Dark Knight",
                year = 2008,
                rating = 9.0,
                durationMinutes = 152,
                genres = listOf("Acción"),
                synopsis = "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological and physical tests of his ability to fight injustice.",
                posterUrl = "",
                backdropUrl = "",
                streamUrl = "",
                kind = MediaKind.MOVIE
            )
            val hydrated = reloadedRepo.applyCachedToMediaItem(sourceItem)
            assertEquals("El Caballero de la Noche", hydrated.title)
            assertEquals("Batman enfrenta al caos desatado por el Joker en Ciudad Gótica.", hydrated.synopsis)
            assertEquals("The Dark Knight", hydrated.alias)

            // Verify BuildConfig field generated by Secrets Gradle Plugin
            assertNotNull(BuildConfig.GEMINI_API_KEY)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun seasonalTheme_welcomeAndClock_hideHolidayTextWhileKeepingAesthetics() {
        val christmasPalette = resolveSeasonalPalette(
            mode = SeasonalThemeMode.CHRISTMAS
        )
        assertEquals(ActiveSeason.CHRISTMAS, christmasPalette.season)

        composeTestRule.setContent {
            XuperTVTheme(seasonalPalette = christmasPalette) {
                WelcomeScreen(onWelcomeFinished = {})
            }
        }
        composeTestRule.onNodeWithText(christmasPalette.splashGreeting, substring = true)
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(christmasPalette.shortBadgeLabel, substring = true)
            .assertDoesNotExist()
    }

    @Test
    fun topBars_doNotRenderSeasonalBadgeTextUnderClock() {
        val halloweenPalette = resolveSeasonalPalette(
            mode = SeasonalThemeMode.HALLOWEEN
        )
        assertEquals(ActiveSeason.HALLOWEEN, halloweenPalette.season)

        composeTestRule.setContent {
            XuperTVTheme(seasonalPalette = halloweenPalette) {
                if (BuildConfig.IS_MOBILE) {
                    XuperMobileTopBar(
                        activeTab = HomeTab.FEATURED,
                        onOpenSearch = {},
                        onOpenDownloads = {},
                        onOpenMyList = {},
                        onOpenSettings = {}
                    )
                } else {
                    XuperSideNavigationRail(
                        activeTab = HomeTab.FEATURED,
                        isCompactScale = false,
                        onSelectTab = {},
                        onOpenSearch = {},
                        onOpenMyList = {},
                        onOpenSettings = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("cuba_clock_badge").assertExists()
        composeTestRule.onNodeWithText(halloweenPalette.shortBadgeLabel, substring = true)
            .assertDoesNotExist()
    }
}
