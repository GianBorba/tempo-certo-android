package com.gian.tempocerto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class SourceKind(val label: String) {
    ECMWF("ECMWF (Europa)"),
    GFS("GFS / NOAA (EUA)"),
    ICON("ICON / DWD (Alemanha)"),
    CPTEC("CPTEC / INPE (Brasil)")
}

data class Place(val name: String, val region: String, val latitude: Double, val longitude: Double) {
    val label: String get() = if (region.isEmpty()) name else "$name, $region"
}

data class HourForecast(
    val time: Long,
    val temperature: Double?,
    val apparentTemperature: Double?,
    val humidity: Double?,
    val precipitationMM: Double,
    val precipitationChance: Double?,
    val windSpeedKMH: Double?,
    val windGustKMH: Double?,
    val condition: String
)

data class DayForecast(
    val date: Long,
    val minTemp: Double?,
    val maxTemp: Double?,
    val precipitationMM: Double,
    val precipitationChance: Double?,
    val uvMax: Double?,
    val sunrise: Long?,
    val sunset: Long?,
    val hours: List<HourForecast>
)

data class SourceForecast(val source: SourceKind, val days: List<DayForecast>, val note: String?)

data class DaySummary(
    val text: String,
    val medianMM: Double,
    val minMM: Double,
    val maxMM: Double,
    val sourcesWithRain: Int,
    val sourcesTotal: Int,
    val peakHours: List<HourForecast>,
    val confidence: String,
    val maxGustKMH: Double?
)

data class RainWindow(val start: Long, val end: Long, val totalMM: Double, val peakMM: Double)

data class InmetAlert(val title: String, val description: String, val link: String)

object Fmt {
    val ptBr: Locale = Locale("pt", "BR")
    fun mm(v: Double): String = String.format(ptBr, "%.1f", v)
    fun hour(t: Long): String = SimpleDateFormat("HH'h'", ptBr).format(Date(t))
    fun hourMinute(t: Long): String = SimpleDateFormat("HH:mm", ptBr).format(Date(t))
    fun dayShort(t: Long): String = SimpleDateFormat("EEE dd/MM", ptBr).format(Date(t))
    fun dayHour(t: Long): String = SimpleDateFormat("EEE HH'h'", ptBr).format(Date(t))
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
    fun startOfDay(offset: Int = 0, base: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = base
        c.add(Calendar.DAY_OF_YEAR, offset)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
    fun sameDay(a: Long, b: Long): Boolean = startOfDay(0, a) == startOfDay(0, b)
}

object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tempo_certo", Context.MODE_PRIVATE)

    fun place(ctx: Context): Place {
        val p = prefs(ctx)
        val name = p.getString("placeName", null) ?: return Place("Ijuí", "Rio Grande do Sul", -28.3878, -53.9150)
        return Place(
            name,
            p.getString("placeRegion", "") ?: "",
            p.getFloat("placeLat", -28.3878f).toDouble(),
            p.getFloat("placeLon", -53.9150f).toDouble()
        )
    }

    fun savePlace(ctx: Context, place: Place) {
        prefs(ctx).edit()
            .putString("placeName", place.name)
            .putString("placeRegion", place.region)
            .putFloat("placeLat", place.latitude.toFloat())
            .putFloat("placeLon", place.longitude.toFloat())
            .apply()
    }

    fun favorites(ctx: Context): List<Place> {
        val raw = prefs(ctx).getString("favorites", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Place(o.optString("name"), o.optString("region"), o.optDouble("lat"), o.optDouble("lon"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveFavorites(ctx: Context, favorites: List<Place>) {
        val arr = JSONArray()
        favorites.forEach {
            arr.put(JSONObject()
                .put("name", it.name).put("region", it.region)
                .put("lat", it.latitude).put("lon", it.longitude))
        }
        prefs(ctx).edit().putString("favorites", arr.toString()).apply()
    }
}
