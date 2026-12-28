package com.leslie.tvhome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Optional weather data engine. No access to location permission or network until the
 * user enables the card or explicitly searches for a city. No timer/service of its own.
 * Open-Meteo is the only provider; preserve its attribution and license conditions.
 */
object Weather {
    const val FRESH_MS = 30L * 60_000
    const val MAX_CACHE_MS = 6L * 60 * 60_000
    const val MAX_DAYS = 7

    /** Wind speed units for the card; data is always fetched and cached as km/h. */
    const val WIND_KMH = "kmh"
    const val WIND_MS = "ms"
    const val WIND_MPH = "mph"
    const val WIND_KN = "kn"
    val WIND_UNITS = listOf(WIND_KMH, WIND_MS, WIND_MPH, WIND_KN)

    /** Atmospheric pressure units for the card; data is always fetched and cached as hPa. */
    const val PRESSURE_HPA = "hpa"
    const val PRESSURE_MMHG = "mmhg"
    const val PRESSURE_INHG = "inhg"
    val PRESSURE_UNITS = listOf(PRESSURE_HPA, PRESSURE_MMHG, PRESSURE_INHG)

    data class City(val name: String, val latitude: Double, val longitude: Double)

    /** One forecast day. Precip in mm, snow in cm, wind km/h, direction in degrees, pressure hPa. */
    data class Day(val date: String, val code: Int, val high: Int, val low: Int,
                   val precipMm: Double, val precipProb: Int, val snowCm: Double,
                   val windKmh: Double, val windDir: Int, val pressureHpa: Double)

    data class Reading(val city: String, val latitude: Double, val longitude: Double,
                       val temperature: Int, val high: Int?, val low: Int?,
                       val code: Int, val timestamp: Long,
                       val feelsLike: Int = temperature, val humidity: Int = -1,
                       val windKmh: Double = -1.0, val windDir: Int = -1,
                       val pressureHpa: Double = -1.0,
                       val days: List<Day> = emptyList())

    private fun request(url: String): JSONObject {
        require(url.startsWith("https://api.open-meteo.com/") ||
                url.startsWith("https://geocoding-api.open-meteo.com/"))
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/json")
        return try {
            if (connection.responseCode !in 200..299) error("Weather HTTP ${connection.responseCode}")
            JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally { connection.disconnect() }
    }

    /** Called only after a user opens the City picker. Returns at most 8 matching cities. */
    fun search(query: String): List<City> {
        val search = query.trim().take(60)
        if (search.length < 2) return emptyList()
        val json = request("https://geocoding-api.open-meteo.com/v1/search?name=" +
            URLEncoder.encode(search, "UTF-8") + "&count=8&language=" +
            (if (I18n.isChinese()) "zh" else "en") + "&format=json")
        val rows = json.optJSONArray("results") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            val lat = o.optDouble("latitude", Double.NaN)
            val lon = o.optDouble("longitude", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) null
            else City(listOf(o.optString("name"), o.optString("admin1"), o.optString("country"))
                .filter { it.isNotBlank() }.distinct().joinToString(", "), lat, lon)
        }
    }

    private fun day(j: JSONObject): Day = Day(
        j.optString("date"), j.optInt("code"), j.optInt("high"), j.optInt("low"),
        j.optDouble("precip", 0.0), j.optInt("prob", 0), j.optDouble("snow", 0.0),
        j.optDouble("wind", -1.0), j.optInt("windDir", -1), j.optDouble("pressure", -1.0))

    private fun decode(text: String, city: City, now: Long, maxAge: Long): Reading? = runCatching {
        val j = JSONObject(text)
        if (j.optString("city") != city.name) return null
        if (j.optDouble("lat") != city.latitude || j.optDouble("lon") != city.longitude) return null
        val at = j.optLong("at")
        if (at <= 0 || now < at || now - at >= maxAge) return null
        val days = j.optJSONArray("days")?.let { arr ->
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::day) }
        } ?: emptyList()
        Reading(city.name, city.latitude, city.longitude, j.getInt("temp"),
            if (j.isNull("high")) null else j.getInt("high"),
            if (j.isNull("low")) null else j.getInt("low"),
            j.getInt("code"), at,
            j.optInt("feels", j.getInt("temp")), j.optInt("humidity", -1),
            j.optDouble("wind", -1.0), j.optInt("windDir", -1),
            j.optDouble("pressure", -1.0), days)
    }.getOrNull()

    fun cached(ctx: Context, city: City, maxAge: Long = MAX_CACHE_MS, minDays: Int = 0): Reading? {
        val saved = ctx.getSharedPreferences("weather-data", Context.MODE_PRIVATE)
            .getString("forecast", null) ?: return null
        return decode(saved, city, System.currentTimeMillis(), maxAge)?.takeIf { it.days.size >= minDays }
    }

    /** Run from a background executor. Returns a fresh or usable cached observation. */
    fun load(ctx: Context, city: City, days: Int = 5): Reading? {
        cached(ctx, city, FRESH_MS, days)?.let { return it }
        if (!city.latitude.isFinite() || !city.longitude.isFinite() ||
            city.latitude !in -90.0..90.0 || city.longitude !in -180.0..180.0) return null
        return try {
            val query = "https://api.open-meteo.com/v1/forecast?latitude=${city.latitude}" +
                "&longitude=${city.longitude}" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m," +
                "weather_code,wind_speed_10m,wind_direction_10m,surface_pressure" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum," +
                "precipitation_probability_max,snowfall_sum,wind_speed_10m_max," +
                "wind_direction_10m_dominant,pressure_msl_mean" +
                // At least one daily entry is needed even in instant mode (today's high/low).
                "&forecast_days=${days.coerceIn(1, MAX_DAYS)}&timezone=auto"
            val json = request(query)
            val current = json.getJSONObject("current")
            val temp = current.getDouble("temperature_2m")
            val code = current.getInt("weather_code")
            if (!temp.isFinite()) error("Missing temperature")
            val daily = json.optJSONObject("daily")
            val high = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, Double.NaN)
                ?.takeIf { it.isFinite() }?.let { it.roundToInt() }
            val low = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, Double.NaN)
                ?.takeIf { it.isFinite() }?.let { it.roundToInt() }
            val days = readDays(daily)
            val feels = current.optDouble("apparent_temperature", Double.NaN)
            val wind = current.optDouble("wind_speed_10m", Double.NaN)
            val windDir = current.optDouble("wind_direction_10m", Double.NaN)
            val pressure = current.optDouble("surface_pressure", Double.NaN)
            val at = System.currentTimeMillis()
            val data = Reading(city.name, city.latitude, city.longitude,
                temp.roundToInt(), high, low, code, at,
                if (feels.isFinite()) feels.roundToInt() else temp.roundToInt(),
                current.optInt("relative_humidity_2m", -1),
                if (wind.isFinite()) wind else -1.0,
                if (windDir.isFinite()) windDir.roundToInt() else -1,
                if (pressure.isFinite()) pressure else -1.0, days)
            val serialized = JSONObject()
                .put("v", 2)
                .put("city", city.name).put("lat", city.latitude).put("lon", city.longitude)
                .put("temp", data.temperature).put("code", code)
                .put("high", high ?: JSONObject.NULL).put("low", low ?: JSONObject.NULL)
                .put("feels", data.feelsLike).put("humidity", data.humidity)
                .put("wind", data.windKmh).put("windDir", data.windDir)
                .put("pressure", data.pressureHpa)
                .put("days", JSONArray().apply {
                    days.forEach { d ->
                        put(JSONObject().put("date", d.date).put("code", d.code)
                            .put("high", d.high).put("low", d.low)
                            .put("precip", d.precipMm).put("prob", d.precipProb)
                            .put("snow", d.snowCm).put("wind", d.windKmh)
                            .put("windDir", d.windDir).put("pressure", d.pressureHpa))
                    }
                })
                .put("at", at).toString()
            ctx.getSharedPreferences("weather-data", Context.MODE_PRIVATE)
                .edit().putString("forecast", serialized).apply()
            data
        } catch (_: Exception) { cached(ctx, city) }
    }

    private fun readDays(daily: JSONObject?): List<Day> {
        if (daily == null) return emptyList()
        val time = daily.optJSONArray("time") ?: return emptyList()
        val codes = daily.optJSONArray("weather_code")
        val highs = daily.optJSONArray("temperature_2m_max")
        val lows = daily.optJSONArray("temperature_2m_min")
        val precip = daily.optJSONArray("precipitation_sum")
        val prob = daily.optJSONArray("precipitation_probability_max")
        val snow = daily.optJSONArray("snowfall_sum")
        val wind = daily.optJSONArray("wind_speed_10m_max")
        val windDir = daily.optJSONArray("wind_direction_10m_dominant")
        val pressure = daily.optJSONArray("pressure_msl_mean")
        return (0 until time.length()).mapNotNull { i ->
            val hi = highs?.optDouble(i, Double.NaN) ?: Double.NaN
            val lo = lows?.optDouble(i, Double.NaN) ?: Double.NaN
            if (!hi.isFinite() || !lo.isFinite()) return@mapNotNull null
            Day(time.optString(i, ""),
                codes?.optInt(i, 3) ?: 3, hi.roundToInt(), lo.roundToInt(),
                precip?.optDouble(i, 0.0) ?: 0.0, prob?.optInt(i, 0) ?: 0,
                snow?.optDouble(i, 0.0) ?: 0.0, wind?.optDouble(i, -1.0) ?: -1.0,
                windDir?.optDouble(i, Double.NaN)?.takeIf { it.isFinite() }?.roundToInt() ?: -1,
                pressure?.optDouble(i, -1.0) ?: -1.0)
        }
    }

    /** Unit helpers for the card UI. */
    fun temp(celsius: Int, fahrenheit: Boolean): Int =
        if (fahrenheit) (celsius * 9.0 / 5.0 + 32.0).roundToInt() else celsius

    /** Wind speed shown independently of the temperature unit; values are km/h from Open-Meteo. */
    fun windText(kmh: Double, unit: String): String {
        if (kmh < 0) return "—"
        return when (unit) {
            WIND_MS -> "${(kmh / 3.6).roundToInt()} m/s"
            WIND_MPH -> "${(kmh * 0.621371).roundToInt()} mph"
            WIND_KN -> "${(kmh * 0.539957).roundToInt()} kn"
            else -> "${kmh.roundToInt()} km/h"
        }
    }

    /** Atmospheric pressure shown independently; values are hPa from Open-Meteo. */
    fun pressureText(hpa: Double, unit: String): String {
        if (hpa <= 0) return "—"
        return when (unit) {
            PRESSURE_MMHG -> "${(hpa * 0.750062).roundToInt()} mmHg"
            PRESSURE_INHG -> String.format(Locale.US, "%.2f inHg", hpa * 0.0295300)
            else -> "${hpa.roundToInt()} hPa"
        }
    }

    /** Settings labels for the wind and pressure unit cycles. */
    fun windLabel(unit: String) = when (unit) {
        WIND_MS -> "m/s"; WIND_MPH -> "mph"; WIND_KN -> "kn"; else -> "km/h"
    }

    fun pressureLabel(unit: String) = when (unit) {
        PRESSURE_MMHG -> "mmHg"; PRESSURE_INHG -> "inHg"; else -> "hPa"
    }

    /** Short localized weekday for an Open-Meteo ISO date such as 2026-12-28. */
    fun weekday(date: String): String = runCatching {
        LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }.getOrDefault("")

    fun glyph(code: Int) = when {
        code == 0 -> "☀"
        code <= 3 -> "⛅"
        code <= 48 -> "☁"
        code <= 67 || code in 80..82 -> "☂"
        code <= 77 || code in 85..86 -> "❄"
        code >= 95 -> "⚡"
        else -> "☁"
    }

    fun label(code: Int): String = I18n.text(when {
        code == 0 -> R.string.weather_clear
        code in 1..3 -> R.string.weather_partly
        code in 45..48 -> R.string.weather_fog
        code in 51..67 || code in 80..82 -> R.string.weather_rain
        code in 71..77 || code in 85..86 -> R.string.weather_snow
        code >= 95 -> R.string.weather_storm
        else -> R.string.weather_cloud
    })

    fun format(data: Reading, fahrenheit: Boolean): String {
        fun value(celsius: Int?): String {
            val n = celsius ?: return "—"
            return temp(n, fahrenheit).toString()
        }
        return I18n.text(R.string.weather_card_text, glyph(data.code), data.city,
            value(data.temperature), value(data.high), value(data.low), label(data.code),
            if (fahrenheit) "F" else "C")
    }
}
