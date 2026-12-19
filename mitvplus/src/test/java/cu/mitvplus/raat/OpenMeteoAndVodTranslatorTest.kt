package cu.mitvplus.raat

import cu.mitvplus.raat.data.VodTranslator
import cu.mitvplus.raat.data.WeatherConditionGroup
import cu.mitvplus.raat.data.WeatherRepository
import cu.mitvplus.raat.data.WeatherUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenMeteoAndVodTranslatorTest {

    @Test
    fun defaultCoordinatesMatchBuenaventuraHolguinCuba() {
        assertEquals(20.86123, WeatherUiState.DEFAULT_LATITUDE, 0.00001)
        assertEquals(-76.64218, WeatherUiState.DEFAULT_LONGITUDE, 0.00001)
        assertEquals("20.86123, -76.64218", WeatherUiState.DEFAULT_COORDINATES)
        assertTrue(
            WeatherRepository.isDefaultCoordinates(
                WeatherUiState.DEFAULT_LATITUDE,
                WeatherUiState.DEFAULT_LONGITUDE
            )
        )
    }

    @Test
    fun parseCoordinatesSupportsCommaSpaceAndFallback() {
        val (lat1, lon1) = WeatherRepository.parseCoordinates("20.86123, -76.64218")
        assertEquals(20.86123, lat1, 0.00001)
        assertEquals(-76.64218, lon1, 0.00001)

        val (lat2, lon2) = WeatherRepository.parseCoordinates("20.86123 -76.64218")
        assertEquals(20.86123, lat2, 0.00001)
        assertEquals(-76.64218, lon2, 0.00001)

        val (lat3, lon3) = WeatherRepository.parseCoordinates("invalid coords")
        assertEquals(WeatherUiState.DEFAULT_LATITUDE, lat3, 0.00001)
        assertEquals(WeatherUiState.DEFAULT_LONGITUDE, lon3, 0.00001)

        val (lat4, lon4) = WeatherRepository.parseCoordinates("999.0, -76.0")
        assertEquals(WeatherUiState.DEFAULT_LATITUDE, lat4, 0.00001)
        assertEquals(WeatherUiState.DEFAULT_LONGITUDE, lon4, 0.00001)
    }

    @Test
    fun sanitizeCoordinatesDraftKeepsValidCharactersOnly() {
        assertEquals("20.86123, -76.64218", WeatherRepository.sanitizeCoordinatesDraft("20.86123, -76.64218abc!"))
    }

    @Test
    fun mapWmoCodeMapsConditionsAndSpanishDescriptions() {
        assertEquals(WeatherConditionGroup.CLEAR_DAY to "Despejado", WeatherRepository.mapWmoCode(0, true))
        assertEquals(WeatherConditionGroup.CLEAR_NIGHT to "Despejado", WeatherRepository.mapWmoCode(0, false))
        assertEquals(WeatherConditionGroup.PARTLY_CLOUDY_DAY to "Parcialmente nublado", WeatherRepository.mapWmoCode(2, true))
        assertEquals(WeatherConditionGroup.CLOUDY to "Nublado", WeatherRepository.mapWmoCode(3, true))
        assertEquals(WeatherConditionGroup.RAIN to "Lluvia", WeatherRepository.mapWmoCode(63, true))
        assertEquals(WeatherConditionGroup.THUNDERSTORM to "Tormenta eléctrica", WeatherRepository.mapWmoCode(95, false))
        assertEquals(WeatherConditionGroup.MIST to "Neblina", WeatherRepository.mapWmoCode(45, true))
    }

    @Test
    fun parseGoogleTranslateJoinsMultiSegmentResponses() {
        val raw = """[[["Dos astrónomos de bajo nivel deben realizar una gira mediática. ","Two low-level astronomers must go on a media tour. ",null,null,10],["Para advertir a la humanidad de un cometa.","To warn mankind of a comet.",null,null,10]],null,"en"]"""
        assertEquals(
            "Dos astrónomos de bajo nivel deben realizar una gira mediática. Para advertir a la humanidad de un cometa.",
            VodTranslator.parseGoogleTranslateResponse(raw)
        )
        assertNull(VodTranslator.parseGoogleTranslateResponse("not-json"))
    }

    @Test
    fun parseLingvaAndMyMemoryResponsesDecodeEntitiesAndRejectWarnings() {
        val lingva = VodTranslator.parseLingvaResponse("""{"translation":"El &quot;rey&quot; vuelve&#39;s"}""")
        assertEquals("El \"rey\" vuelve's", lingva)

        val myMemoryOk = VodTranslator.parseMyMemoryResponse(
            """{"responseStatus":200,"responseData":{"translatedText":"Una historia de acci&oacute;n"}}"""
        )
        assertEquals("Una historia de acción", myMemoryOk)

        val myMemoryWarn = VodTranslator.parseMyMemoryResponse(
            """{"responseStatus":200,"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS"}}"""
        )
        assertNull(myMemoryWarn)

        val myMemoryLimit = VodTranslator.parseMyMemoryResponse(
            """{"responseStatus":200,"responseData":{"translatedText":"QUERY LENGTH LIMIT EXCEEDED. MAX ALLOWED QUERY : 500 CHARS"}}"""
        )
        assertNull(myMemoryLimit)

        val myMemoryErr = VodTranslator.parseMyMemoryResponse(
            """{"responseStatus":403,"responseData":{"translatedText":"Forbidden"}}"""
        )
        assertNull(myMemoryErr)
    }

    @Test
    fun splitIntoChunksRespectsSentenceBoundariesAndMaxChars() {
        val longText = buildString {
            repeat(6) { idx ->
                append("Sentence number ").append(idx + 1)
                append(" describes an important turning point in the story for the main characters. ")
            }
        }.trim()
        val chunks = VodTranslator.splitIntoChunks(longText, maxChars = 180)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 180 })
        assertEquals(
            VodTranslator.normalizeForComparison(longText),
            VodTranslator.normalizeForComparison(chunks.joinToString(" "))
        )
    }

    @Test
    fun shouldSkipTranslationHandlesPlaceholdersAndShortStrings() {
        assertTrue(VodTranslator.shouldSkipTranslation(""))
        assertTrue(VodTranslator.shouldSkipTranslation("A"))
        assertTrue(VodTranslator.shouldSkipTranslation("Disponible en Mi TV + en HD"))
        assertFalse(VodTranslator.shouldSkipTranslation("A detective investigates a mystery in London."))
    }

    @Test
    fun normalizeForComparisonMatchesCaseAndExtraWhitespace() {
        assertEquals(
            VodTranslator.normalizeForComparison("  Hola   Mundo "),
            VodTranslator.normalizeForComparison("hola mundo")
        )
    }
}
