package com.borba.gravador

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object RecorderEngine {
    private const val TAG = "GravadorBorba"
    private var recorder: MediaRecorder? = null
    private var arquivoAtual: File? = null
    private var speakerAnterior: Boolean? = null
    private var volumeAnterior: Int? = null
    private var inicioMs: Long = 0L
    private var paradaManualTipo: String = ""
    private var paradaManualEm: Long = 0L

    @Volatile
    var gravando: Boolean = false
        private set

    @Volatile
    var tipoAtual: String = ""
        private set

    val arquivoAtualNome: String
        get() = arquivoAtual?.name ?: ""

    // Ultimo estado do viva-voz, pra mostrar na tela e o usuario
    // conseguir me dizer o que aconteceu no teste.
    @Volatile
    var vivaVozStatus: String = ""
        private set

    fun definirVivaVozStatus(texto: String) {
        vivaVozStatus = texto
    }

    @Suppress("DEPRECATION")
    fun vivaVozLigado(ctx: Context): Boolean {
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= 31) {
                val dev = am.communicationDevice
                if (dev != null) {
                    return dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
            }
            am.isSpeakerphoneOn
        } catch (_: Exception) {
            false
        }
    }

    fun segundosGravando(): Long {
        if (!gravando || inicioMs == 0L) return 0L
        return (System.currentTimeMillis() - inicioMs) / 1000
    }

    // Se o usuario parou na mao no meio da ligacao, o monitor nao
    // pode religar a gravacao sozinho na mesma chamada.
    fun paradaManualNesta(tipo: String): Boolean {
        return paradaManualTipo == tipo
    }

    fun limparParadaManual(tipo: String) {
        if (paradaManualTipo == tipo) {
            paradaManualTipo = ""
            paradaManualEm = 0L
        }
    }

    @Synchronized
    fun iniciar(context: Context, tipo: String): Boolean {
        if (gravando) return false
        limparParadaManual(tipo)
        val ctx = context.applicationContext
        var rec: MediaRecorder? = null
        var arquivo: File? = null
        return try {
            if (tipo != "Manual" && Prefs.bool(ctx, "viva_voz", true)) {
                ligarVivaVoz(ctx)
            }
            val dir = File(
                ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
                "Gravacoes"
            ).apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            arquivo = File(dir, tipo + "_" + stamp + ".m4a")

            // v1.2.3: fonte padrao vira MIC. VOICE_RECOGNITION usa
            // cancelamento de eco, que apaga justamente a voz do
            // outro lado saindo do alto-falante. MIC capta a sala.
            if (!Prefs.bool(ctx, "fonte_mic_v123", false)) {
                Prefs.salvarTexto(ctx, "fonte_audio", "MIC")
                Prefs.salvar(ctx, "fonte_mic_v123", true)
            }
            val fonteNome = Prefs.texto(ctx, "fonte_audio", "MIC")
            val fonte = when (fonteNome) {
                "MIC" -> MediaRecorder.AudioSource.MIC
                "VOICE_COMMUNICATION" -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
                "CAMCORDER" -> MediaRecorder.AudioSource.CAMCORDER
                "UNPROCESSED" -> MediaRecorder.AudioSource.UNPROCESSED
                else -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            }

            rec = if (Build.VERSION.SDK_INT >= 31) {
                MediaRecorder(ctx)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(fonte)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioChannels(1)
            rec.setAudioEncodingBitRate(128000)
            rec.setAudioSamplingRate(44100)
            rec.setOutputFile(arquivo.absolutePath)
            rec.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Erro durante gravacao what=" + what + " extra=" + extra)
            }
            rec.prepare()
            rec.start()

            recorder = rec
            arquivoAtual = arquivo
            tipoAtual = tipo
            inicioMs = System.currentTimeMillis()
            gravando = true
            Log.i(TAG, "Gravando " + tipo + " em " + arquivo.name + " fonte=" + fonteNome)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar gravacao", e)
            try { rec?.release() } catch (_: Exception) {}
            try { arquivo?.delete() } catch (_: Exception) {}
            recorder = null
            arquivoAtual = null
            tipoAtual = ""
            inicioMs = 0L
            gravando = false
            restaurarAudio(ctx)
            false
        }
    }

    @Synchronized
    fun parar(context: Context, manual: Boolean = false): File? {
        if (!gravando) return null
        val arquivo = arquivoAtual
        val tipo = tipoAtual
        var stopOk = true
        try {
            recorder?.stop()
        } catch (e: Exception) {
            stopOk = false
            Log.w(TAG, "stop() falhou (sem audio valido?)", e)
        }
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        arquivoAtual = null
        tipoAtual = ""
        inicioMs = 0L
        gravando = false
        if (manual) {
            paradaManualTipo = tipo
            paradaManualEm = System.currentTimeMillis()
        }
        restaurarAudio(context.applicationContext)

        // Arquivo que nao finalizou nao toca em lugar nenhum
        // (prepared failed). Apaga em vez de deixar na lista.
        if (!stopOk || arquivo == null || !arquivo.exists() || arquivo.length() < 4096) {
            Log.w(TAG, "Apagando gravacao invalida: " + arquivo?.name)
            try { arquivo?.delete() } catch (_: Exception) {}
            return null
        }
        Log.i(TAG, "Gravacao parada: " + arquivo.name + " " + (arquivo.length() / 1024) + " KB")
        return arquivo
    }

    @Suppress("DEPRECATION")
    private fun ligarVivaVoz(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            speakerAnterior = vivaVozLigado(ctx)
            // Volume da chamada no maximo: quanto mais alto o outro
            // lado sai no alto-falante, mais o microfone capta.
            // O volume anterior volta no fim da gravacao.
            try {
                volumeAnterior = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
                am.setStreamVolume(
                    AudioManager.STREAM_VOICE_CALL,
                    am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL),
                    0
                )
            } catch (_: Exception) {
            }
            var pedidoAceito = false
            if (Build.VERSION.SDK_INT >= 31) {
                val altoFalante = am.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (altoFalante != null) {
                    pedidoAceito = am.setCommunicationDevice(altoFalante)
                }
            }
            // Tenta dos dois jeitos. Na ligacao normal o Android pode
            // ignorar os dois (quem manda e o app de telefone); ai
            // quem resolve e o clique da acessibilidade no botao.
            try {
                am.isSpeakerphoneOn = true
            } catch (_: Exception) {
            }
            Log.i(TAG, "Pedido de viva-voz aceito=" + pedidoAceito)
            definirVivaVozStatus(
                if (vivaVozLigado(ctx)) {
                    "Viva-voz: ligado"
                } else {
                    "Viva-voz: pedindo ao sistema, aguardando botao na tela"
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Nao conseguiu ligar viva-voz", e)
            definirVivaVozStatus("Viva-voz: erro ao pedir ao sistema")
        }
    }

    @Suppress("DEPRECATION")
    private fun restaurarAudio(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            volumeAnterior?.let {
                try {
                    am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, it, 0)
                } catch (_: Exception) {
                }
            }
            // So desliga o viva-voz se ele estava desligado antes.
            // Se o usuario ja estava no viva-voz, nao mexe.
            if (speakerAnterior == false) {
                if (Build.VERSION.SDK_INT >= 31) {
                    am.clearCommunicationDevice()
                }
                try {
                    am.isSpeakerphoneOn = false
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        speakerAnterior = null
        volumeAnterior = null
    }
}
