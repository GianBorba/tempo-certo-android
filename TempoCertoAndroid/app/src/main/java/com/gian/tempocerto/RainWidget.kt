package com.gian.tempocerto

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class RainWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        update(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, RainWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray
        ) {
            Thread {
                val place = Store.place(context)
                var main = "Sem dados"
                var sub = ""
                try {
                    val forecasts = WeatherApi.fetchModels(place)
                    val consensus = Logic.consensusHours(forecasts)
                    val next6 = consensus
                        .filter { it.time >= System.currentTimeMillis() - 1800_000L }
                        .take(6)
                    val total6 = next6.sumOf { it.precipitationMM }
                    val today = Logic.summary(forecasts, consensus, 0)
                    val window = Logic.rainWindow(consensus)
                    main = "Próximas 6h: ${Fmt.mm(total6)} mm"
                    sub = buildString {
                        if (today != null) append("Hoje: ${Fmt.mm(today.medianMM)} mm")
                        if (window != null) {
                            if (isNotEmpty()) append("  •  ")
                            append("Chuva ${Fmt.dayHour(window.start)}")
                        } else {
                            if (isNotEmpty()) append("  •  ")
                            append("Sem chuva próxima")
                        }
                    }
                } catch (e: Exception) {
                    sub = "Toque para abrir"
                }
                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_rain)
                    views.setTextViewText(R.id.widget_title, "Tempo Certo • ${place.name}")
                    views.setTextViewText(R.id.widget_main, main)
                    views.setTextViewText(R.id.widget_sub, sub)
                    val openIntent = Intent(context, MainActivity::class.java)
                    val pending = PendingIntent.getActivity(
                        context, id, openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_root, pending)
                    manager.updateAppWidget(id, views)
                }
            }.start()
        }
    }
}
