package com.gian.tempocerto

object Logic {

    fun consensusHours(forecasts: List<SourceForecast>): List<HourForecast> {
        val byTime = mutableMapOf<Long, MutableList<HourForecast>>()
        for (forecast in forecasts) {
            if (forecast.source == SourceKind.CPTEC) continue
            for (day in forecast.days) {
                for (hour in day.hours) {
                    byTime.getOrPut(hour.time) { mutableListOf() }.add(hour)
                }
            }
        }
        return byTime.map { (time, hs) ->
            fun avg(values: List<Double>): Double? =
                if (values.isEmpty()) null else values.sum() / values.size
            HourForecast(
                time = time,
                temperature = avg(hs.mapNotNull { it.temperature }),
                apparentTemperature = avg(hs.mapNotNull { it.apparentTemperature }),
                humidity = avg(hs.mapNotNull { it.humidity }),
                precipitationMM = hs.sumOf { it.precipitationMM } / hs.size,
                precipitationChance = hs.mapNotNull { it.precipitationChance }.maxOrNull(),
                windSpeedKMH = hs.mapNotNull { it.windSpeedKMH }.maxOrNull(),
                windGustKMH = hs.mapNotNull { it.windGustKMH }.maxOrNull(),
                condition = hs.firstOrNull { it.condition.isNotEmpty() }?.condition ?: ""
            )
        }.sortedBy { it.time }
    }

    fun next24(consensus: List<HourForecast>): List<HourForecast> {
        val from = System.currentTimeMillis() - 3600_000L
        return consensus.filter { it.time >= from }.take(24)
    }

    fun summary(
        forecasts: List<SourceForecast>,
        consensus: List<HourForecast>,
        dayOffset: Int
    ): DaySummary? {
        val target = Fmt.startOfDay(dayOffset)
        val mms = mutableListOf<Double>()
        for (forecast in forecasts) {
            if (forecast.source == SourceKind.CPTEC) continue
            val day = forecast.days.firstOrNull { Fmt.sameDay(it.date, target) }
            if (day != null) mms.add(day.precipitationMM)
        }
        if (mms.isEmpty()) return null
        val sorted = mms.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        val dayHours = consensus.filter { Fmt.sameDay(it.time, target) }
        val peaks = dayHours.sortedByDescending { it.precipitationMM }
            .take(3)
            .filter { it.precipitationMM > 0 }
            .sortedBy { it.time }
        val spread = (sorted.lastOrNull() ?: 0.0) - (sorted.firstOrNull() ?: 0.0)
        val confidence = when {
            spread <= 2 -> "alta, modelos concordando"
            spread <= 10 -> "média, modelos divergindo um pouco"
            else -> "baixa, modelos bem divergentes"
        }
        val text = when {
            median < 0.5 -> "Provavelmente sem chuva relevante."
            median < 5 -> "Chuva fraca a isolada possível."
            median < 20 -> "Chuva provável ao longo do dia."
            else -> "Chuva forte / volume alto previsto."
        }
        return DaySummary(
            text = text,
            medianMM = median,
            minMM = sorted.firstOrNull() ?: 0.0,
            maxMM = sorted.lastOrNull() ?: 0.0,
            sourcesWithRain = mms.count { it >= 1 },
            sourcesTotal = mms.size,
            peakHours = peaks,
            confidence = confidence,
            maxGustKMH = dayHours.mapNotNull { it.windGustKMH }.maxOrNull()
        )
    }

    fun rainWindow(consensus: List<HourForecast>): RainWindow? {
        val future = consensus.filter { it.time >= System.currentTimeMillis() - 1800_000L }
        val startIndex = future.indexOfFirst {
            it.precipitationMM >= 0.2 || (it.precipitationChance ?: 0.0) >= 0.6
        }
        if (startIndex < 0) return null
        var endIndex = startIndex
        var dryStreak = 0
        for (i in startIndex until future.size) {
            if (future[i].precipitationMM >= 0.2) {
                endIndex = i
                dryStreak = 0
            } else {
                dryStreak++
                if (dryStreak >= 2) break
            }
        }
        val slice = future.subList(startIndex, endIndex + 1)
        return RainWindow(
            start = slice.first().time,
            end = slice.last().time + 3600_000L,
            totalMM = slice.sumOf { it.precipitationMM },
            peakMM = slice.maxOf { it.precipitationMM }
        )
    }

    fun dryWindowText(consensus: List<HourForecast>): String? {
        val future = consensus.filter { it.time >= System.currentTimeMillis() }.take(24)
        if (future.isEmpty()) return null
        var bestStart = 0
        var bestLength = 0
        var start = 0
        var length = 0
        for ((i, h) in future.withIndex()) {
            if (h.precipitationMM < 0.2) {
                if (length == 0) start = i
                length++
                if (length > bestLength) {
                    bestLength = length
                    bestStart = start
                }
            } else {
                length = 0
            }
        }
        if (bestLength < 3) return null
        val from = future[bestStart].time
        val to = future[bestStart + bestLength - 1].time + 3600_000L
        return "Maior janela seca nas próximas 24h: ${Fmt.dayHour(from)} até ${Fmt.dayHour(to)} (${bestLength}h)."
    }

    fun severeWarnings(next24: List<HourForecast>): List<String> {
        val warnings = mutableListOf<String>()
        val gust = next24.mapNotNull { it.windGustKMH }.maxOrNull()
        if (gust != null && gust >= 60) {
            warnings.add("Rajadas de até ${gust.toInt()} km/h nas próximas 24h.")
        }
        val peak = next24.maxOfOrNull { it.precipitationMM } ?: 0.0
        if (peak >= 20) {
            warnings.add("Pico de ${Fmt.mm(peak)} mm em uma hora: risco de alagamento pontual.")
        }
        val total = next24.sumOf { it.precipitationMM }
        if (total >= 50) {
            warnings.add("Acumulado de ${total.toInt()} mm em 24h no consenso.")
        }
        if (next24.any { it.condition.contains("Trovoada") }) {
            warnings.add("Trovoada prevista nas próximas 24h.")
        }
        return warnings
    }
}
