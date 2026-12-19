package cu.mitvplus.raat.data

import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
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
    val cityId: String = DEFAULT_CITY_ID,
    val cityName: String = "",
    val tempCelsius: Int? = null,
    val conditionGroup: WeatherConditionGroup? = null,
    val description: String = "",
    val isDaytime: Boolean = true,
    val isLoading: Boolean = false,
    val hasApiKey: Boolean = false,
    val errorMessage: String? = null,
    val updatedAtMs: Long = 0L
) {
    companion object {
        const val DEFAULT_CITY_ID = "3553478" // La Habana
    }
}

class WeatherRepository {

    companion object {
        private const val CACHE_TTL_MS = 20L * 60_000L
    }

    @Volatile
    private var cachedCityId: String = ""
    @Volatile
    private var cachedState: WeatherUiState? = null

    fun hasConfiguredApiKey(): Boolean = BuildConfig.OPENWEATHER_API_KEY.isNotBlank()

    suspend fun fetchCurrentWeather(
        rawCityId: String,
        forceRefresh: Boolean = false
    ): WeatherUiState = withContext(Dispatchers.IO) {
        val cityId = rawCityId.trim().filter { it.isDigit() }.ifEmpty { WeatherUiState.DEFAULT_CITY_ID }
        val apiKey = BuildConfig.OPENWEATHER_API_KEY.trim()
        if (apiKey.isBlank()) {
            return@withContext WeatherUiState(
                cityId = cityId,
                hasApiKey = false,
                errorMessage = "Falta clave OPENWEATHER_API_KEY"
            )
        }

        val now = System.currentTimeMillis()
        val prev = cachedState
        if (!forceRefresh && prev != null && prev.tempCelsius != null &&
            cachedCityId == cityId && (now - prev.updatedAtMs) < CACHE_TTL_MS
        ) {
            return@withContext prev
        }

        val url = "https://api.openweathermap.org/data/2.5/weather?id=$cityId&appid=$apiKey&units=metric&lang=es"
        val result = runCatching {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .build()
            DnsXResolver.sharedOkHttpClient().newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val apiMsg = runCatching { JSONObject(body).optString("message") }.getOrNull()
                    val readable = when (resp.code) {
                        401 -> "Clave de OpenWeather inválida o inactiva"
                        404 -> "Ciudad ID $cityId no encontrada"
                        429 -> "Límite de consultas OpenWeather alcanzado"
                        else -> apiMsg?.takeIf { it.isNotBlank() } ?: "Error HTTP ${resp.code}"
                    }
                    return@use WeatherUiState(
                        cityId = cityId,
                        hasApiKey = true,
                        errorMessage = readable
                    )
                }
                val json = JSONObject(body)
                val main = json.optJSONObject("main")
                val temp = main?.optDouble("temp", Double.NaN)
                if (temp == null || temp.isNaN()) {
                    return@use WeatherUiState(
                        cityId = cityId,
                        hasApiKey = true,
                        errorMessage = "Respuesta sin temperatura"
                    )
                }
                val weatherArr = json.optJSONArray("weather")
                val weatherObj = if (weatherArr != null && weatherArr.length() > 0) weatherArr.optJSONObject(0) else null
                val conditionId = weatherObj?.optInt("id", 800) ?: 800
                val iconCode = weatherObj?.optString("icon", "01d") ?: "01d"
                val desc = weatherObj?.optString("description", "")
                    ?.trim()
                    ?.replaceFirstChar { it.uppercase() }
                    .orEmpty()
                val cityName = json.optString("name", "").trim()
                val isDay = !iconCode.endsWith("n", ignoreCase = true)
                val group = mapConditionGroup(conditionId = conditionId, isDay = isDay)

                WeatherUiState(
                    cityId = cityId,
                    cityName = cityName,
                    tempCelsius = temp.roundToInt(),
                    conditionGroup = group,
                    description = desc,
                    isDaytime = isDay,
                    isLoading = false,
                    hasApiKey = true,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
        }.getOrElse { err ->
            WeatherUiState(
                cityId = cityId,
                cityName = prev?.takeIf { cachedCityId == cityId }?.cityName.orEmpty(),
                tempCelsius = prev?.takeIf { cachedCityId == cityId }?.tempCelsius,
                conditionGroup = prev?.takeIf { cachedCityId == cityId }?.conditionGroup,
                description = prev?.takeIf { cachedCityId == cityId }?.description.orEmpty(),
                isDaytime = prev?.takeIf { cachedCityId == cityId }?.isDaytime ?: true,
                hasApiKey = true,
                errorMessage = err.message ?: "Error de red al consultar clima",
                updatedAtMs = prev?.takeIf { cachedCityId == cityId }?.updatedAtMs ?: 0L
            )
        }

        if (result.tempCelsius != null) {
            cachedCityId = cityId
            cachedState = result
        }
        result
    }

    private fun mapConditionGroup(conditionId: Int, isDay: Boolean): WeatherConditionGroup = when (conditionId) {
        in 200..299 -> WeatherConditionGroup.THUNDERSTORM
        in 300..599 -> WeatherConditionGroup.RAIN
        in 600..699 -> WeatherConditionGroup.SNOW
        in 700..799 -> WeatherConditionGroup.MIST
        800 -> if (isDay) WeatherConditionGroup.CLEAR_DAY else WeatherConditionGroup.CLEAR_NIGHT
        801, 802 -> if (isDay) WeatherConditionGroup.PARTLY_CLOUDY_DAY else WeatherConditionGroup.PARTLY_CLOUDY_NIGHT
        in 803..804 -> WeatherConditionGroup.CLOUDY
        else -> if (isDay) WeatherConditionGroup.CLEAR_DAY else WeatherConditionGroup.CLEAR_NIGHT
    }
}
