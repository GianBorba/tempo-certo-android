package com.gian.tempocerto

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

object WeatherApi {

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "TempoCertoAndroid/1.0")
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun JSONArray?.d(i: Int): Double? =
        if (this == null || i >= length() || isNull(i)) null
        else optDouble(i).takeUnless { it.isNaN() }

    private fun JSONArray?.n(i: Int): Int? =
        if (this == null || i >= length() || isNull(i)) null else optInt(i)

    private fun JSONArray?.s(i: Int): String? =
        if (this == null || i >= length() || isNull(i)) null else optString(i)

    fun fetchModels(place: Place): List<SourceForecast> {
        val result = mutableListOf<SourceForecast>()
        val models = listOf(
            SourceKind.ECMWF to "ecmwf_ifs025",
            SourceKind.GFS to "gfs_seamless",
            SourceKind.ICON to "icon_seamless"
        )
        for ((source, model) in models) {
            try {
                result.add(openMeteo(source, model, place))
            } catch (e: Exception) {
                // segue com os outros modelos
            }
        }
        return result
    }

    fun fetchAll(place: Place): Pair<List<SourceForecast>, Map<SourceKind, String>> {
        val ok = mutableListOf<SourceForecast>()
        val pending = mutableMapOf<SourceKind, String>()
        val models = listOf(
            SourceKind.ECMWF to "ecmwf_ifs025",
            SourceKind.GFS to "gfs_seamless",
            SourceKind.ICON to "icon_seamless"
        )
        for ((source, model) in models) {
            try {
                ok.add(openMeteo(source, model, place))
            } catch (e: Exception) {
                pending[source] = e.message ?: "Falha ao buscar"
            }
        }
        try {
            ok.add(cptec(place))
        } catch (e: Exception) {
            pending[SourceKind.CPTEC] = e.message ?: "Falha ao buscar"
        }
        return ok to pending
    }

    private fun openMeteo(source: SourceKind, model: String, place: Place): SourceForecast {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${place.latitude}&longitude=${place.longitude}" +
            "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,precipitation_probability,weather_code,wind_speed_10m,wind_gusts_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,uv_index_max,sunrise,sunset" +
            "&timezone=auto&forecast_days=14&models=$model"
        val json = JSONObject(get(url))
        val hourly = json.getJSONObject("hourly")
        val daily = json.getJSONObject("daily")
        val hourFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        val times = hourly.getJSONArray("time")
        val hoursByDay = mutableMapOf<Long, MutableList<HourForecast>>()
        for (i in 0 until times.length()) {
            val date = try {
                hourFmt.parse(times.optString(i))?.time
            } catch (e: Exception) {
                null
            } ?: continue
            val hour = HourForecast(
                time = date,
                temperature = hourly.optJSONArray("temperature_2m").d(i),
                apparentTemperature = hourly.optJSONArray("apparent_temperature").d(i),
                humidity = hourly.optJSONArray("relative_humidity_2m").d(i),
                precipitationMM = hourly.optJSONArray("precipitation").d(i) ?: 0.0,
                precipitationChance = hourly.optJSONArray("precipitation_probability").d(i)?.div(100.0),
                windSpeedKMH = hourly.optJSONArray("wind_speed_10m").d(i),
                windGustKMH = hourly.optJSONArray("wind_gusts_10m").d(i),
                condition = weatherCodeText(hourly.optJSONArray("weather_code").n(i))
            )
            hoursByDay.getOrPut(Fmt.startOfDay(0, date)) { mutableListOf() }.add(hour)
        }

        val dayTimes = daily.getJSONArray("time")
        val days = mutableListOf<DayForecast>()
        for (i in 0 until dayTimes.length()) {
            val parsed = try {
                dayFmt.parse(dayTimes.optString(i))?.time
            } catch (e: Exception) {
                null
            } ?: continue
            val dayStart = Fmt.startOfDay(0, parsed)
            val hours = (hoursByDay[dayStart] ?: emptyList()).sortedBy { it.time }
            fun sun(key: String): Long? {
                val raw = daily.optJSONArray(key).s(i) ?: return null
                return try {
                    hourFmt.parse(raw)?.time
                } catch (e: Exception) {
                    null
                }
            }
            days.add(
                DayForecast(
                    date = dayStart,
                    minTemp = daily.optJSONArray("temperature_2m_min").d(i),
                    maxTemp = daily.optJSONArray("temperature_2m_max").d(i),
                    precipitationMM = daily.optJSONArray("precipitation_sum").d(i)
                        ?: hours.sumOf { it.precipitationMM },
                    precipitationChance = daily.optJSONArray("precipitation_probability_max").d(i)?.div(100.0),
                    uvMax = daily.optJSONArray("uv_index_max").d(i),
                    sunrise = sun("sunrise"),
                    sunset = sun("sunset"),
                    hours = hours
                )
            )
        }
        return SourceForecast(source, days, "Chuva hora a hora em mm via Open-Meteo.")
    }

    private fun weatherCodeText(code: Int?): String = when (code) {
        0 -> "Céu limpo"
        1, 2, 3 -> "Poucas nuvens a nublado"
        45, 48 -> "Neblina"
        51, 53, 55 -> "Garoa"
        61 -> "Chuva fraca"
        63 -> "Chuva moderada"
        65 -> "Chuva forte"
        80, 81, 82 -> "Pancadas de chuva"
        95 -> "Trovoada"
        96, 99 -> "Trovoada com granizo"
        else -> ""
    }

    private fun cptec(place: Place): SourceForecast {
        val plain = Fmt.normalize(place.name)
        val encoded = URLEncoder.encode(plain, "UTF-8").replace("+", "%20")
        val cities = JSONArray(get("https://brasilapi.com.br/api/cptec/v1/cidade/$encoded"))
        if (cities.length() == 0) throw Exception("Cidade não encontrada no CPTEC.")
        val id = cities.getJSONObject(0).optInt("id")
        val json = JSONObject(get("https://brasilapi.com.br/api/cptec/v1/clima/previsao/$id"))
        val clima = json.optJSONArray("clima") ?: JSONArray()
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val days = mutableListOf<DayForecast>()
        for (i in 0 until clima.length()) {
            val c = clima.getJSONObject(i)
            val parsed = try {
                dayFmt.parse(c.optString("data"))?.time
            } catch (e: Exception) {
                null
            } ?: continue
            days.add(
                DayForecast(
                    date = Fmt.startOfDay(0, parsed),
                    minTemp = if (c.isNull("min")) null else c.optDouble("min"),
                    maxTemp = if (c.isNull("max")) null else c.optDouble("max"),
                    precipitationMM = 0.0,
                    precipitationChance = null,
                    uvMax = null, sunrise = null, sunset = null,
                    hours = emptyList()
                )
            )
        }
        return SourceForecast(
            SourceKind.CPTEC, days,
            "CPTEC é diário e não traz mm por hora; mm vem dos modelos."
        )
    }

    fun inmetAlerts(place: Place): List<InmetAlert> {
        return try {
            val xml = get("https://apiprevmet3.inmet.gov.br/avisos/rss")
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(xml))
            val items = mutableListOf<InmetAlert>()
            var event = parser.eventType
            var inItem = false
            var tag = ""
            var title = ""
            var description = ""
            var link = ""
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name ?: ""
                        if (tag == "item") {
                            inItem = true
                            title = ""; description = ""; link = ""
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inItem) {
                            val text = parser.text?.trim() ?: ""
                            when (tag) {
                                "title" -> title += text
                                "description" -> description += text
                                "link" -> link += text
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "item" && inItem) {
                            items.add(InmetAlert(title.trim(), description.trim(), link.trim()))
                            inItem = false
                        }
                        tag = ""
                    }
                }
                event = parser.next()
            }
            val city = Fmt.normalize(place.name)
            val region = Fmt.normalize(place.region)
            items.filter {
                val text = Fmt.normalize(it.title + " " + it.description)
                (city.isNotEmpty() && text.contains(city)) ||
                    (region.isNotEmpty() && text.contains(region))
            }.take(5)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun searchCity(query: String): List<Place> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val json = JSONObject(
            get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=8&language=pt&format=json")
        )
        val results = json.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).map {
            val r = results.getJSONObject(it)
            Place(
                r.optString("name"),
                r.optString("admin1").ifEmpty { r.optString("country") },
                r.optDouble("latitude"),
                r.optDouble("longitude")
            )
        }
    }
}
