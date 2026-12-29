package com.gian.tempocerto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.URLEncoder
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var container: LinearLayout
    private var place: Place = Place("Ijuí", "Rio Grande do Sul", -28.3878, -53.9150)
    private var forecasts: List<SourceForecast> = emptyList()
    private var pending: Map<SourceKind, String> = emptyMap()
    private var alerts: List<InmetAlert> = emptyList()
    private var loading = false
    private var lastUpdated: Long? = null
    private var dayOffset = 0
    private val expandedSources = mutableSetOf<SourceKind>()
    private val expandedDays = mutableSetOf<String>()

    private val bg = Color.parseColor("#0B1D33")
    private val cardBg = Color.parseColor("#162F4D")
    private val soft = Color.parseColor("#B9D2EE")
    private val accent = Color.parseColor("#1F6FEB")
    private val orange = Color.parseColor("#F5A524")
    private val green = Color.parseColor("#3FB68B")
    private val red = Color.parseColor("#E5484D")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        place = Store.place(this)
        Notifier.ensureChannel(this)

        val scroll = ScrollView(this)
        val gradient = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#0E3A6E"),
                Color.parseColor("#0A2748"),
                Color.parseColor("#06182E")
            )
        )
        scroll.background = gradient
        container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.setPadding(dp(16), dp(20), dp(16), dp(28))
        scroll.addView(container)
        setContentView(scroll)

        render()
        load()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radius).toFloat()
        d.setColor(color)
        return d
    }

    private fun text(
        parent: LinearLayout,
        value: String,
        size: Float = 15f,
        bold: Boolean = false,
        color: Int = Color.WHITE
    ): TextView {
        val tv = TextView(this)
        tv.text = value
        tv.textSize = size
        tv.setTextColor(color)
        if (bold) tv.setTypeface(tv.typeface, Typeface.BOLD)
        tv.setPadding(0, dp(2), 0, dp(2))
        parent.addView(tv)
        return tv
    }

    private fun card(title: String): LinearLayout {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        val glass = GradientDrawable()
        glass.shape = GradientDrawable.RECTANGLE
        glass.cornerRadius = dp(24).toFloat()
        glass.setColor(Color.parseColor("#1F2E4A66"))
        glass.setStroke(dp(1), Color.parseColor("#2EFFFFFF"))
        layout.background = glass
        layout.setPadding(dp(18), dp(16), dp(18), dp(16))
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(12)
        layout.layoutParams = params
        container.addView(layout)
        if (title.isNotEmpty()) {
            val titleView = text(layout, title.uppercase(), 12f, true, soft)
            titleView.letterSpacing = 0.12f
            titleView.setPadding(0, 0, 0, dp(8))
        }
        return layout
    }

    private fun button(parent: LinearLayout, label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.textSize = 14f
        val pill = GradientDrawable()
        pill.shape = GradientDrawable.RECTANGLE
        pill.cornerRadius = dp(999).toFloat()
        pill.setColor(Color.parseColor("#2E4A73"))
        pill.setStroke(dp(1), Color.parseColor("#33FFFFFF"))
        b.background = pill
        b.setPadding(dp(16), dp(8), dp(16), dp(8))
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(0, dp(4), dp(8), dp(4))
        b.layoutParams = params
        b.setOnClickListener { onClick() }
        parent.addView(b)
        return b
    }

    private fun row(parent: LinearLayout): LinearLayout {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.HORIZONTAL
        layout.gravity = Gravity.CENTER_VERTICAL
        parent.addView(layout)
        return layout
    }

    private fun load() {
        loading = true
        render()
        val currentPlace = place
        Thread {
            val (loaded, failed) = WeatherApi.fetchAll(currentPlace)
            val loadedAlerts = WeatherApi.inmetAlerts(currentPlace)
            runOnUiThread {
                forecasts = loaded
                pending = failed
                alerts = loadedAlerts
                loading = false
                lastUpdated = System.currentTimeMillis()
                render()
                if (loaded.isNotEmpty()) {
                    Notifier.scheduleAll(this, currentPlace, loaded)
                    RainWidget.updateAll(this)
                }
            }
        }.start()
    }

    private fun setPlace(newPlace: Place) {
        place = newPlace
        Store.savePlace(this, newPlace)
        load()
    }

    private fun render() {
        if (!::container.isInitialized) return
        container.removeAllViews()
        val consensus = Logic.consensusHours(forecasts)
        val next24 = Logic.next24(consensus)

        headerSection(consensus, next24)
        alertsSection(next24)
        chartSection(next24)
        rainWindowSection(consensus)
        summarySection(consensus)
        nextDaysSection(consensus)
        sourcesSection()
        favoritesSection()
        shortcutsSection()
        notificationsSection()
    }

    private fun headerSection(consensus: List<HourForecast>, next24: List<HourForecast>) {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(dp(4), dp(8), dp(4), dp(4))
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(12)
        layout.layoutParams = params
        container.addView(layout)

        val brand = text(layout, "TEMPO CERTO", 12f, true, soft)
        brand.letterSpacing = 0.25f
        text(layout, place.label, 30f, true)

        val now = consensus.minByOrNull {
            kotlin.math.abs(it.time - System.currentTimeMillis())
        }
        if (now != null) {
            val tempRow = row(layout)
            now.temperature?.let {
                text(tempRow, "${it.toInt()}°", 76f, false)
            }
            val side = LinearLayout(this)
            side.orientation = LinearLayout.VERTICAL
            side.setPadding(dp(14), dp(18), 0, 0)
            tempRow.addView(side)
            if (now.condition.isNotEmpty()) text(side, now.condition, 16f, true)
            now.apparentTemperature?.let {
                text(side, "Sensação de ${it.toInt()}°", 14f, false, soft)
            }
            val today = Logic.summary(forecasts, consensus, 0)
            if (today != null) {
                text(side, "Hoje: ${Fmt.mm(today.medianMM)} mm de chuva", 14f, false, soft)
            }
        }
        val total24 = next24.sumOf { it.precipitationMM }
        if (next24.isNotEmpty()) {
            text(
                layout,
                "💧 ${Fmt.mm(total24)} mm nas próximas 24h",
                15f, true, Color.parseColor("#7FC4FF")
            )
        }
        val updated = lastUpdated
        if (updated != null) {
            text(layout, "Atualizado às ${Fmt.hourMinute(updated)}", 12f, false, soft)
        }
        if (loading) text(layout, "Buscando fontes...", 14f, false, orange)
        val buttons = row(layout)
        button(buttons, "📍 GPS") { requestLocation() }
        button(buttons, "🔎 Cidade") { showSearch() }
        val favorites = Store.favorites(this)
        val isFavorite = favorites.any {
            it.name == place.name && it.latitude == place.latitude
        }
        button(buttons, if (isFavorite) "★ Favorito" else "☆ Favoritar") {
            val current = Store.favorites(this).toMutableList()
            if (isFavorite) {
                current.removeAll { it.name == place.name && it.latitude == place.latitude }
            } else {
                current.add(place)
            }
            Store.saveFavorites(this, current)
            render()
        }
        val buttons2 = row(layout)
        button(buttons2, "↻ Atualizar") { load() }
    }

    private fun alertsSection(next24: List<HourForecast>) {
        val warnings = Logic.severeWarnings(next24)
        if (warnings.isEmpty() && alerts.isEmpty()) return
        val layout = card("⚠ Alertas")
        warnings.forEach { text(layout, it, 15f, true, orange) }
        alerts.forEach { alert ->
            text(layout, "INMET: ${alert.title}", 15f, true)
            if (alert.description.isNotEmpty()) {
                val tv = text(layout, alert.description, 13f, false, soft)
                tv.maxLines = 4
            }
        }
    }

    private fun chartSection(next24: List<HourForecast>) {
        val layout = card("Chuva nas próximas 24h (mm por hora)")
        if (next24.isEmpty()) {
            text(layout, "Sem dados ainda. Toque em Atualizar.", 14f, false, soft)
            return
        }
        val chart = ChartView(this, next24)
        chart.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(190)
        )
        layout.addView(chart)
        next24.filter { it.precipitationMM >= 0.1 }.take(8).forEach { h ->
            val parts = mutableListOf<String>()
            parts.add(Fmt.hour(h.time))
            if (h.condition.isNotEmpty()) parts.add(h.condition)
            parts.add("${Fmt.mm(h.precipitationMM)} mm")
            h.precipitationChance?.let { parts.add("${(it * 100).toInt()}%") }
            h.temperature?.let { parts.add("${it.toInt()}°") }
            h.windGustKMH?.let { parts.add("rajada ${it.toInt()} km/h") }
            text(layout, parts.joinToString("  •  "), 13f, false, soft)
        }
    }

    private fun rainWindowSection(consensus: List<HourForecast>) {
        val layout = card("Janela de chuva")
        val window = Logic.rainWindow(consensus)
        if (window != null) {
            text(
                layout,
                "Próxima chuva: ${Fmt.dayHour(window.start)} até ${Fmt.hour(window.end)}",
                15f, true
            )
            text(
                layout,
                "Total perto de ${Fmt.mm(window.totalMM)} mm, pico de ${Fmt.mm(window.peakMM)} mm/h",
                14f, false, soft
            )
        } else {
            text(layout, "Nenhuma chuva relevante nas próximas horas no consenso.", 14f, false, soft)
        }
        Logic.dryWindowText(consensus)?.let {
            text(layout, it, 14f, false, green)
        }
    }

    private fun summarySection(consensus: List<HourForecast>) {
        val layout = card("Resumo do dia")
        val buttons = row(layout)
        button(buttons, if (dayOffset == 0) "● Hoje" else "Hoje") {
            dayOffset = 0
            render()
        }
        button(buttons, if (dayOffset == 1) "● Amanhã" else "Amanhã") {
            dayOffset = 1
            render()
        }
        val summary = Logic.summary(forecasts, consensus, dayOffset)
        if (summary == null) {
            text(layout, "Sem dados ainda.", 14f, false, soft)
            return
        }
        text(layout, summary.text, 18f, true)
        val bigRow = row(layout)
        text(bigRow, Fmt.mm(summary.medianMM), 44f, true, Color.parseColor("#7FC4FF"))
        text(bigRow, " mm", 18f, true, soft)
        text(
            layout,
            "Modelos entre ${Fmt.mm(summary.minMM)} e ${Fmt.mm(summary.maxMM)} mm"
        )
        text(layout, "${summary.sourcesWithRain} de ${summary.sourcesTotal} modelos indicam 1 mm ou mais")
        text(layout, "Confiança ${summary.confidence}", 14f, false, soft)
        summary.maxGustKMH?.let {
            text(layout, "Rajada máxima prevista: ${it.toInt()} km/h", 14f, false, soft)
        }
        summary.peakHours.forEach { h ->
            text(layout, "Pico às ${Fmt.hour(h.time)}: ${Fmt.mm(h.precipitationMM)} mm/h")
        }
    }

    private fun nextDaysSection(consensus: List<HourForecast>) {
        val layout = card("Próximos 14 dias (consenso)")
        var any = false
        for (offset in 0 until 14) {
            val summary = Logic.summary(forecasts, consensus, offset) ?: continue
            any = true
            val date = Fmt.startOfDay(offset)
            val color = when {
                summary.medianMM >= 20 -> red
                summary.medianMM >= 5 -> orange
                summary.medianMM >= 1 -> Color.parseColor("#4DA3FF")
                else -> soft
            }
            val bars = "█".repeat(
                (summary.medianMM / 3).toInt().coerceIn(0, 10)
            )
            text(
                layout,
                "${Fmt.dayShort(date)}   ${Fmt.mm(summary.medianMM)} mm  $bars",
                15f, summary.medianMM >= 1, color
            )
            text(
                layout,
                "modelos ${Fmt.mm(summary.minMM)} a ${Fmt.mm(summary.maxMM)} mm",
                12f, false, soft
            )
        }
        if (!any) text(layout, "Sem dados ainda.", 14f, false, soft)
    }

    private fun sourcesSection() {
        val layout = card("Por fonte")
        for (source in SourceKind.values()) {
            val active = forecasts.any { it.source == source }
            text(
                layout,
                "${source.label}: ${if (active) "ativa" else "pendente"}",
                14f, false, if (active) green else orange
            )
            pending[source]?.let { text(layout, it, 12f, false, soft) }
        }
        for (forecast in forecasts) {
            val expanded = expandedSources.contains(forecast.source)
            val header = text(
                layout,
                "${if (expanded) "▾" else "▸"} ${forecast.source.label}",
                16f, true
            )
            header.background = rounded(Color.parseColor("#2E4A73"), 14)
            header.setPadding(dp(14), dp(10), dp(14), dp(10))
            val headerParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            headerParams.topMargin = dp(10)
            header.layoutParams = headerParams
            header.setOnClickListener {
                if (expanded) expandedSources.remove(forecast.source)
                else expandedSources.add(forecast.source)
                render()
            }
            if (!expanded) continue
            for (day in forecast.days.take(14)) {
                val key = "${forecast.source}-${day.date}"
                val dayExpanded = expandedDays.contains(key)
                val temps = if (day.minTemp != null && day.maxTemp != null) {
                    "  ${day.minTemp.toInt()}°/${day.maxTemp.toInt()}°"
                } else {
                    ""
                }
                val mmText = if (forecast.source == SourceKind.CPTEC) {
                    ""
                } else {
                    "  ${Fmt.mm(day.precipitationMM)} mm"
                }
                val chance = day.precipitationChance?.let { "  ${(it * 100).toInt()}%" } ?: ""
                val uv = day.uvMax?.let { "  UV ${it.toInt()}" } ?: ""
                val dayRow = text(
                    layout,
                    "${if (dayExpanded) "▾" else "▸"} ${Fmt.dayShort(day.date)}$temps$mmText$chance$uv",
                    14f, false, soft
                )
                dayRow.setPadding(dp(12), dp(6), 0, dp(6))
                dayRow.setOnClickListener {
                    if (dayExpanded) expandedDays.remove(key) else expandedDays.add(key)
                    render()
                }
                if (dayExpanded) {
                    if (day.hours.isEmpty()) {
                        text(layout, "Sem detalhe por hora nesta fonte.", 13f, false, soft)
                            .setPadding(dp(24), dp(2), 0, dp(2))
                    }
                    for (h in day.hours) {
                        val parts = mutableListOf(Fmt.hour(h.time))
                        parts.add("${Fmt.mm(h.precipitationMM)} mm")
                        h.precipitationChance?.let { parts.add("${(it * 100).toInt()}%") }
                        h.temperature?.let { parts.add("${it.toInt()}°") }
                        h.humidity?.let { parts.add("umidade ${it.toInt()}%") }
                        if (h.condition.isNotEmpty()) parts.add(h.condition)
                        text(layout, parts.joinToString("  •  "), 13f, false, soft)
                            .setPadding(dp(24), dp(2), 0, dp(2))
                    }
                }
            }
            forecast.note?.let { text(layout, it, 12f, false, soft) }
        }
    }

    private fun favoritesSection() {
        val favorites = Store.favorites(this)
        if (favorites.isEmpty()) return
        val layout = card("Favoritos")
        text(layout, "Toque para abrir. Segure para remover.", 12f, false, soft)
        for (favorite in favorites) {
            val b = button(layout, favorite.label) { setPlace(favorite) }
            b.setOnLongClickListener {
                val current = Store.favorites(this).toMutableList()
                current.removeAll {
                    it.name == favorite.name && it.latitude == favorite.latitude
                }
                Store.saveFavorites(this, current)
                render()
                true
            }
        }
    }

    private fun shortcutsSection() {
        val layout = card("Conferir nas marcas")
        val buttons = row(layout)
        val query = URLEncoder.encode(place.name, "UTF-8")
        button(buttons, "Google Clima") {
            openUrl("https://www.google.com/search?q=tempo+$query")
        }
        button(buttons, "Climatempo") { openUrl("https://www.climatempo.com.br/") }
        val buttons2 = row(layout)
        button(buttons2, "MetSul") { openUrl("https://metsul.com/") }
        button(buttons2, "Alertas INMET") { openUrl("https://alertas2.inmet.gov.br/") }
    }

    private fun notificationsSection() {
        val layout = card("Notificações")
        val buttons = row(layout)
        button(buttons, "Ativar notificações") { requestNotificationPermission() }
        button(buttons, "Testar") {
            Notifier.show(this, "Tempo Certo", "Notificação funcionando.", 999)
        }
        text(
            layout,
            "Avisos: 1h antes da chuva começar, 2h antes do pico, tempo severo e resumo às 7h. A previsão é atualizada em segundo plano a cada 6 horas e os avisos são reagendados.",
            13f, false, soft
        )
        text(
            layout,
            "Widget: segure um espaço vazio da tela inicial, toque em Widgets e escolha Tempo Certo.",
            13f, false, soft
        )
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "Não consegui abrir o link.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSearch() {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(dp(20), dp(8), dp(20), dp(8))
        val input = EditText(this)
        input.hint = "Nome da cidade"
        layout.addView(input)
        val results = LinearLayout(this)
        results.orientation = LinearLayout.VERTICAL
        layout.addView(results)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Buscar cidade")
            .setView(layout)
            .setNegativeButton("Fechar", null)
            .create()

        val searchButton = Button(this)
        searchButton.text = "Buscar"
        searchButton.isAllCaps = false
        layout.addView(searchButton, 1)
        searchButton.setOnClickListener {
            val query = input.text.toString().trim()
            if (query.length < 2) return@setOnClickListener
            results.removeAllViews()
            text(results, "Buscando...", 14f, false, soft)
            Thread {
                val found = try {
                    WeatherApi.searchCity(query)
                } catch (e: Exception) {
                    emptyList()
                }
                runOnUiThread {
                    results.removeAllViews()
                    if (found.isEmpty()) {
                        text(results, "Nenhuma cidade encontrada.", 14f, false, soft)
                    }
                    for (result in found) {
                        button(results, result.label) {
                            dialog.dismiss()
                            setPlace(result)
                        }
                    }
                }
            }.start()
        }
        dialog.show()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
        } else {
            Toast.makeText(this, "Notificações já estão permitidas.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestLocation() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED &&
            coarse != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ), 10
            )
        } else {
            fetchLocation()
        }
    }

    private fun fetchLocation() {
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                val location = manager.getLastKnownLocation(provider)
                if (location != null &&
                    (best == null || location.time > best.time)
                ) {
                    best = location
                }
            } catch (e: SecurityException) {
                // sem permissão
            }
        }
        if (best != null) {
            useLocation(best)
            return
        }
        Toast.makeText(this, "Procurando localização...", Toast.LENGTH_SHORT).show()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                try {
                    manager.removeUpdates(this)
                } catch (e: Exception) {
                    // ignora
                }
                useLocation(location)
            }
        }
        try {
            manager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, 0L, 0f, listener
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Não consegui pegar a localização.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun useLocation(location: Location) {
        Thread {
            var name = "Minha localização"
            var region = ""
            try {
                val geocoder = Geocoder(this, Locale("pt", "BR"))
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(
                    location.latitude, location.longitude, 1
                )
                val address = addresses?.firstOrNull()
                if (address != null) {
                    name = address.locality ?: address.subAdminArea ?: name
                    region = address.adminArea ?: ""
                }
            } catch (e: Exception) {
                // mantém nome genérico
            }
            val newPlace = Place(name, region, location.latitude, location.longitude)
            runOnUiThread { setPlace(newPlace) }
        }.start()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        if (requestCode == 10 && granted) fetchLocation()
        if (requestCode == 11 && granted) {
            Toast.makeText(this, "Notificações ativadas.", Toast.LENGTH_SHORT).show()
        }
    }
}
