package com.borba.gravador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat

class RecordingService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val canal = NotificationChannel(
            "gravacao",
            "Gravação de ligação",
            NotificationManager.IMPORTANCE_LOW
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(canal)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val acao = intent?.getStringExtra("acao") ?: "iniciar"
        val tipo = intent?.getStringExtra("tipo") ?: "Ligacao"
        val manual = intent?.getBooleanExtra("manual", false) ?: false

        // Primeiro sobe como servico em primeiro plano, SO DEPOIS
        // abre o microfone. Essa ordem e o conserto principal da
        // v1.1: gravando antes do servico subir, o Android entrega
        // silencio durante a chamada.
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(
                    1001,
                    criarNotificacao(tipo),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(1001, criarNotificacao(tipo))
            }
        } catch (e: Exception) {
            Log.e("GravadorBorba", "startForeground falhou", e)
        }

        if (acao == "parar") {
            RecorderEngine.parar(this, manual)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!RecorderEngine.gravando) {
            val ok = RecorderEngine.iniciar(this, tipo)
            if (!ok) {
                Toast.makeText(this, "Não conseguiu iniciar a gravação", Toast.LENGTH_LONG).show()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun criarNotificacao(tipo: String): Notification {
        val abrir = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pararIntent = Intent(this, RecordingService::class.java)
            .putExtra("acao", "parar")
            .putExtra("manual", true)
        val parar = PendingIntent.getService(
            this,
            2,
            pararIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "gravacao")
            .setContentTitle("Gravando " + tipo)
            .setContentText("Toque para abrir o Gravador Borba")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(abrir)
            .setOngoing(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setUsesChronometer(true)
            .addAction(android.R.drawable.ic_media_pause, "Parar", parar)
            .build()
    }

    companion object {
        fun iniciar(ctx: Context, tipo: String) {
            try {
                val i = Intent(ctx, RecordingService::class.java)
                    .putExtra("acao", "iniciar")
                    .putExtra("tipo", tipo)
                ContextCompat.startForegroundService(ctx, i)
            } catch (e: Exception) {
                Log.e("GravadorBorba", "Nao conseguiu iniciar servico", e)
            }
        }

        fun parar(ctx: Context, manual: Boolean = false) {
            val i = Intent(ctx, RecordingService::class.java)
                .putExtra("acao", "parar")
                .putExtra("manual", manual)
            try {
                ContextCompat.startForegroundService(ctx, i)
            } catch (e: Exception) {
                try {
                    ctx.startService(i)
                } catch (e2: Exception) {
                    Log.w("GravadorBorba", "Servico ja estava parado", e2)
                }
            }
        }
    }
}
