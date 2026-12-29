package com.gian.tempocerto

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

object Notifier {
    private const val CHANNEL = "tempo_certo_alertas"

    fun ensureChannel(ctx: Context) {
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL) == null) {
            val channel = NotificationChannel(
                CHANNEL, "Alertas de chuva", NotificationManager.IMPORTANCE_DEFAULT
            )
            channel.description = "Chuva chegando, pico, tempo severo e resumo da manhã"
            manager.createNotificationChannel(channel)
        }
    }

    fun show(ctx: Context, title: String, body: String, id: Int) {
        ensureChannel(ctx)
        val openIntent = Intent(ctx, MainActivity::class.java)
        val contentIntent = PendingIntent.getActivity(
            ctx, id, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(id, notification)
        } catch (e: SecurityException) {
            // sem permissão de notificação
        }
    }

    private fun alarm(ctx: Context, code: Int, time: Long, title: String, body: String) {
        if (time <= System.currentTimeMillis() + 60_000L) return
        val intent = Intent(ctx, AlarmReceiver::class.java)
            .putExtra("title", title)
            .putExtra("body", body)
            .putExtra("id", code)
        val pending = PendingIntent.getBroadcast(
            ctx, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val manager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
    }

    fun scheduleRefresh(ctx: Context, delayMs: Long) {
        val intent = Intent(ctx, RefreshReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            ctx, 200, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val manager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        manager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + delayMs,
            pending
        )
    }

    fun scheduleAll(ctx: Context, place: Place, forecasts: List<SourceForecast>) {
        ensureChannel(ctx)
        val consensus = Logic.consensusHours(forecasts)
        val next24 = Logic.next24(consensus)

        val window = Logic.rainWindow(consensus)
        if (window != null) {
            alarm(
                ctx, 101, window.start - 3600_000L,
                "Chuva a caminho em ${place.name}",
                "Começa por volta das ${Fmt.hour(window.start)}, pico de ${Fmt.mm(window.peakMM)} mm/h, total perto de ${Fmt.mm(window.totalMM)} mm."
            )
        }

        val today = Logic.summary(forecasts, consensus, 0)
        val peak = today?.peakHours?.maxByOrNull { it.precipitationMM }
        if (peak != null && peak.precipitationMM >= 1) {
            alarm(
                ctx, 102, peak.time - 2 * 3600_000L,
                "Pico de chuva hoje",
                "Por volta das ${Fmt.hour(peak.time)}, cerca de ${Fmt.mm(peak.precipitationMM)} mm/h."
            )
        }

        val warnings = Logic.severeWarnings(next24)
        if (warnings.isNotEmpty()) {
            val prefs = ctx.getSharedPreferences("tempo_certo", Context.MODE_PRIVATE)
            val last = prefs.getLong("lastSevereNotify", 0L)
            if (System.currentTimeMillis() - last > 6 * 3600_000L) {
                prefs.edit().putLong("lastSevereNotify", System.currentTimeMillis()).apply()
                alarm(
                    ctx, 103, System.currentTimeMillis() + 5 * 60_000L,
                    "Atenção ao tempo em ${place.name}",
                    warnings.first()
                )
            }
        }

        val tomorrow = Logic.summary(forecasts, consensus, 1)
        if (tomorrow != null) {
            val morning = Calendar.getInstance()
            morning.add(Calendar.DAY_OF_YEAR, 1)
            morning.set(Calendar.HOUR_OF_DAY, 7)
            morning.set(Calendar.MINUTE, 0)
            morning.set(Calendar.SECOND, 0)
            alarm(
                ctx, 104, morning.timeInMillis,
                "Resumo de hoje em ${place.name}",
                "${tomorrow.text} Estimativa de ${Fmt.mm(tomorrow.medianMM)} mm no dia."
            )
        }

        // Atualiza a previsão em segundo plano a cada 6 horas e reagenda tudo.
        scheduleRefresh(ctx, 6 * 3600_000L)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "Tempo Certo"
        val body = intent.getStringExtra("body") ?: ""
        val id = intent.getIntExtra("id", 100)
        Notifier.show(context, title, body, id)
    }
}

class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                val place = Store.place(context)
                val (forecasts, _) = WeatherApi.fetchAll(place)
                if (forecasts.isNotEmpty()) {
                    Notifier.scheduleAll(context, place, forecasts)
                } else {
                    Notifier.scheduleRefresh(context, 6 * 3600_000L)
                }
                RainWidget.updateAll(context)
            } catch (e: Exception) {
                Notifier.scheduleRefresh(context, 6 * 3600_000L)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notifier.scheduleRefresh(context, 10 * 60_000L)
    }
}
