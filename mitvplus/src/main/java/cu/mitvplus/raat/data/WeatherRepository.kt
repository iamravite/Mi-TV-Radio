package cu.mitvplus.raat.data

import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class WeatherConditionGroup {
    CLEAR_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY_DAY,
    PARTLY_CLOUDY_NIGHT,
    CLOUDY,
    RAIN,
    THUNDERSTORM,
    SNOW,
    MIST
}

data class WeatherUiState(
    val coordinates: String = DEFAULT_COORDINATES,
    val cityName: String = "",
    val tempCelsius: Int? = null,
    val conditionGroup: WeatherConditionGroup? = null,
    val description: String = "",
    val isDaytime: Boolean = true,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val updatedAtMs: Long = 0L
) {
    companion object {
        const val DEFAULT_LATITUDE = 20.86123
        const val DEFAULT_LONGITUDE = -76.64218
        const val DEFAULT_COORDINATES = "20.86123, -76.64218"
        const val DEFAULT_LOCATION_NAME = "Buenaventura"
    }
}

class WeatherRepository {

    companion object {
        private const val CACHE_TTL_MS = 20L * 60_000L
        private const val DEFAULT_EPSILON = 0.0005
        private val NUMBER_REGEX = Regex("""-?\d+(?:\.\d+)?""")

        fun parseCoordinates(raw: String): Pair<Double, Double> {
            val matches = NUMBER_REGEX.findAll(raw.trim()).mapNotNull { it.value.toDoubleOrNull() }.toList()
            if (matches.size >= 2) {
                val lat = matches[0]
                val lon = matches[1]
                if (lat in -90.0..90.0 && lon in -180.0..180.0) {
                    return lat to lon
                }
            }
            return WeatherUiState.DEFAULT_LATITUDE to WeatherUiState.DEFAULT_LONGITUDE
        }

        fun formatCoordinates(lat: Double, lon: Double): String {
            return String.format(Locale.US, "%.5f, %.5f", lat, lon)
        }

        fun normalizeCoordinates(raw: String): String {
            val (lat, lon) = parseCoordinates(raw)
            return formatCoordinates(lat, lon)
        }

        fun isDefaultCoordinates(lat: Double, lon: Double): Boolean {
            return abs(lat - WeatherUiState.DEFAULT_LATITUDE) < DEFAULT_EPSILON &&
                abs(lon - WeatherUiState.DEFAULT_LONGITUDE) < DEFAULT_EPSILON
        }

        fun sanitizeCoordinatesDraft(raw: String): String {
            return raw.filter { it.isDigit() || it == '.' || it == '-' || it == ',' || it == ' ' }
                .take(28)
        }

        internal fun mapWmoCode(code: Int, isDay: Boolean): Pair<WeatherConditionGroup, String> = when (code) {
            0 -> (if (isDay) WeatherConditionGroup.CLEAR_DAY else WeatherConditionGroup.CLEAR_NIGHT) to "Despejado"
            1 -> (if (isDay) WeatherConditionGroup.PARTLY_CLOUDY_DAY else WeatherConditionGroup.PARTLY_CLOUDY_NIGHT) to "Mayormente despejado"
            2 -> (if (isDay) WeatherConditionGroup.PARTLY_CLOUDY_DAY else WeatherConditionGroup.PARTLY_CLOUDY_NIGHT) to "Parcialmente nublado"
            3 -> WeatherConditionGroup.CLOUDY to "Nublado"
            45, 48 -> WeatherConditionGroup.MIST to "Neblina"
            51, 53, 55, 56, 57 -> WeatherConditionGroup.RAIN to "Llovizna"
            61, 63, 65, 66, 67 -> WeatherConditionGroup.RAIN to "Lluvia"
            71, 73, 75, 77, 85, 86 -> WeatherConditionGroup.SNOW to "Nieve"
            80, 81, 82 -> WeatherConditionGroup.RAIN to "Chubascos"
            95, 96, 99 -> WeatherConditionGroup.THUNDERSTORM to "Tormenta eléctrica"
            else -> (if (isDay) WeatherConditionGroup.CLEAR_DAY else WeatherConditionGroup.CLEAR_NIGHT) to "Despejado"
        }
    }

    @Volatile
    private var cachedCoordinates: String = ""
    @Volatile
    private var cachedState: WeatherUiState? = null

    suspend fun fetchCurrentWeather(
        rawCoordinates: String,
        forceRefresh: Boolean = false
    ): WeatherUiState = withContext(Dispatchers.IO) {
        val (lat, lon) = parseCoordinates(rawCoordinates)
        val normalized = formatCoordinates(lat, lon)
        val displayLocation = if (isDefaultCoordinates(lat, lon)) {
            WeatherUiState.DEFAULT_LOCATION_NAME
        } else {
            normalized
        }

        val now = System.currentTimeMillis()
        val prev = cachedState
        if (!forceRefresh && prev != null && prev.tempCelsius != null &&
            cachedCoordinates == normalized && (now - prev.updatedAtMs) < CACHE_TTL_MS
        ) {
            return@withContext prev
        }

        val latStr = String.format(Locale.US, "%.5f", lat)
        val lonStr = String.format(Locale.US, "%.5f", lon)
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$latStr&longitude=$lonStr" +
            "&current=temperature_2m,weather_code,is_day" +
            "&timezone=auto"

        val result = runCatching {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .build()
            DnsXResolver.sharedOkHttpClient().newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val apiMsg = runCatching { JSONObject(body).optString("reason") }.getOrNull()
                    val readable = when (resp.code) {
                        400 -> "Coordenadas inválidas"
                        429 -> "Límite de consultas Open-Meteo alcanzado"
                        else -> apiMsg?.takeIf { it.isNotBlank() } ?: "Error HTTP ${resp.code}"
                    }
                    return@use WeatherUiState(
                        coordinates = normalized,
                        cityName = displayLocation,
                        errorMessage = readable
                    )
                }
                val json = JSONObject(body)
                val current = json.optJSONObject("current")
                val temp = current?.optDouble("temperature_2m", Double.NaN)
                if (temp == null || temp.isNaN()) {
                    return@use WeatherUiState(
                        coordinates = normalized,
                        cityName = displayLocation,
                        errorMessage = "Respuesta sin temperatura"
                    )
                }
                val weatherCode = current.optInt("weather_code", 0)
                val isDay = current.optInt("is_day", 1) == 1
                val (group, desc) = mapWmoCode(code = weatherCode, isDay = isDay)

                WeatherUiState(
                    coordinates = normalized,
                    cityName = displayLocation,
                    tempCelsius = temp.roundToInt(),
                    conditionGroup = group,
                    description = desc,
                    isDaytime = isDay,
                    isLoading = false,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
        }.getOrElse { err ->
            WeatherUiState(
                coordinates = normalized,
                cityName = prev?.takeIf { cachedCoordinates == normalized }?.cityName?.ifBlank { displayLocation }
                    ?: displayLocation,
                tempCelsius = prev?.takeIf { cachedCoordinates == normalized }?.tempCelsius,
                conditionGroup = prev?.takeIf { cachedCoordinates == normalized }?.conditionGroup,
                description = prev?.takeIf { cachedCoordinates == normalized }?.description.orEmpty(),
                isDaytime = prev?.takeIf { cachedCoordinates == normalized }?.isDaytime ?: true,
                errorMessage = err.message ?: "Error de red al consultar clima",
                updatedAtMs = prev?.takeIf { cachedCoordinates == normalized }?.updatedAtMs ?: 0L
            )
        }

        if (result.tempCelsius != null) {
            cachedCoordinates = normalized
            cachedState = result
        }
        result
    }
}
