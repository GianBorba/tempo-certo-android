package com.borba.gravador

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var lista: LinearLayout
    private lateinit var botaoManual: Button
    private var player: MediaPlayer? = null
    private var arquivoPlayerNome: String = ""
    private var barraPlayer: SeekBar? = null
    private var tempoPlayer: TextView? = null
    private var botaoPlayPause: Button? = null
    private var arrastandoBarra = false
    private val fontes = listOf(
        "VOICE_RECOGNITION", "MIC", "VOICE_COMMUNICATION", "CAMCORDER", "UNPROCESSED"
    )
    private val handler = Handler(Looper.getMainLooper())
    private var ultimoGravando = false
    private var importandoNativos = false
    private val atualizarRelogio = object : Runnable {
        override fun run() {
            if (::status.isInitialized) {
                atualizarStatus()
                val g = RecorderEngine.gravando
                if (g != ultimoGravando) {
                    ultimoGravando = g
                    montarLista()
                }
            }
            handler.postDelayed(this, 1000)
        }
    }
    private val atualizarPlayer = object : Runnable {
        override fun run() {
            atualizarPlayerUI()
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(32))
        }
        scroll.addView(root)
        setContentView(scroll)

        texto(root, "Gravador Borba v1.4", 26f, true)
        texto(
            root,
            "Ligação normal: automação do gravador nativo do celular " +
                "(Mais > Gravar) e a gravação aparece aqui na lista. " +
                "WhatsApp: microfone com viva-voz, sem fone Bluetooth.",
            15f
        )

        status = texto(root, "", 15f, true)

        criarSwitch(root, "Gravar ligação normal", "gravar_normal", true)
        criarSwitch(root, "Usar gravador nativo na ligação normal", "usar_nativo", true)
        criarSwitch(root, "Gravar ligação do WhatsApp", "gravar_whats", true)
        criarSwitch(root, "Ligar viva-voz automaticamente", "viva_voz", true)

        texto(root, "Fonte de áudio (só WhatsApp e plano B, deixe MIC)", 15f, true)
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            fontes
        )
        if (!Prefs.bool(this, "fonte_mic_v123", false)) {
            Prefs.salvarTexto(this, "fonte_audio", "MIC")
            Prefs.salvar(this, "fonte_mic_v123", true)
        }
        val fonteAtual = Prefs.texto(this, "fonte_audio", "MIC")
        spinner.setSelection(fontes.indexOf(fonteAtual).coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                Prefs.salvarTexto(this@MainActivity, "fonte_audio", fontes[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.addView(spinner)

        criarBotao(root, "1. Permitir microfone, telefone e áudios") { pedirPermissoes() }
        criarBotao(root, "2. Ativar Acessibilidade (obrigatório)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(
                this,
                "Procure Gravador Borba (ligações) e ligue",
                Toast.LENGTH_LONG
            ).show()
        }
        criarBotao(root, "3. Permitir aparecer sobre outros apps") {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + packageName)
                    )
                )
            } else {
                Toast.makeText(this, "Já está permitido", Toast.LENGTH_SHORT).show()
            }
        }
        criarBotao(root, "4. Ignorar otimização de bateria") {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + packageName)
                    )
                )
            } else {
                Toast.makeText(this, "Já está liberado", Toast.LENGTH_SHORT).show()
            }
        }

        botaoManual = criarBotao(root, "Gravar teste manual") {
            if (RecorderEngine.gravando) {
                RecordingService.parar(this, manual = true)
            } else {
                RecordingService.iniciar(this, "Manual")
            }
            root.postDelayed({ atualizar() }, 600)
        }
        criarBotao(root, "Atualizar lista") {
            atualizar()
            importarNativosAsync()
        }

        texto(root, "Gravações", 20f, true)
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(lista)

        pedirPermissoes()
        atualizar()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) atualizar()
        importarNativosAsync()
        handler.removeCallbacks(atualizarRelogio)
        handler.postDelayed(atualizarRelogio, 1000)
        handler.removeCallbacks(atualizarPlayer)
        handler.postDelayed(atualizarPlayer, 300)
    }

    override fun onPause() {
        handler.removeCallbacks(atualizarRelogio)
        handler.removeCallbacks(atualizarPlayer)
        super.onPause()
    }

    override fun onDestroy() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        super.onDestroy()
    }

    private fun atualizar() {
        atualizarStatus()
        montarLista()
    }

    private fun atualizarStatus() {
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val tel = checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        val acess = acessibilidadeAtiva()
        val sobrepor = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)
        val audios = NativeRecordings.temPermissao(this)

        status.text = buildString {
            append(if (mic) "✓" else "✗").append(" Microfone   ")
            append(if (tel) "✓" else "✗").append(" Telefone\n")
            append(if (acess) "✓" else "✗").append(" Acessibilidade   ")
            append(if (sobrepor) "✓" else "✗").append(" Sobrepor apps\n")
            append(if (audios) "✓" else "✗")
            append(" Áudios do celular (mostrar gravação nativa)")
            if (RecorderEngine.gravando) {
                val seg = RecorderEngine.segundosGravando()
                append("\n● Gravando agora: ").append(RecorderEngine.tipoAtual)
                append(" há ")
                append(String.format(Locale.US, "%02d:%02d", seg / 60, seg % 60))
            }
            if (RecorderEngine.vivaVozStatus.isNotEmpty()) {
                append("\n").append(RecorderEngine.vivaVozStatus)
            }
        }
        if (::botaoManual.isInitialized) {
            botaoManual.text = if (RecorderEngine.gravando) {
                "Parar gravação (" + RecorderEngine.tipoAtual + ")"
            } else {
                "Gravar teste manual"
            }
        }
    }

    private fun acessibilidadeAtiva(): Boolean {
        val habilitados = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return habilitados.contains(packageName)
    }

    private fun pedirPermissoes() {
        val permissoes = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 33) {
            permissoes.add(Manifest.permission.POST_NOTIFICATIONS)
            permissoes.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            permissoes.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(permissoes.toTypedArray(), 10)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        atualizar()
        importarNativosAsync()
    }

    // Procura gravacoes do gravador nativo (ultimos 30 dias) e
    // copia pra lista do app. Roda fora da tela pra nao travar.
    private fun importarNativosAsync() {
        if (importandoNativos) return
        if (!NativeRecordings.temPermissao(this)) return
        importandoNativos = true
        Thread {
            val desde = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
            val novos = try {
                NativeRecordings.importar(this, desde)
            } catch (_: Exception) {
                0
            }
            handler.post {
                importandoNativos = false
                if (novos > 0) {
                    Toast.makeText(
                        this,
                        if (novos == 1) {
                            "Gravação do gravador nativo apareceu na lista"
                        } else {
                            novos.toString() +
                                " gravações do gravador nativo na lista"
                        },
                        Toast.LENGTH_LONG
                    ).show()
                    montarLista()
                }
            }
        }.apply {
            name = "importar-nativos"
            isDaemon = true
            start()
        }
    }

    private fun montarLista() {
        if (!::lista.isInitialized) return
        lista.removeAllViews()
        val dir = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Gravacoes")
        val extensoes = setOf(
            "m4a", "mp3", "amr", "wav", "ogg", "aac", "3gp", "mp4", "opus"
        )
        val arquivos = dir.listFiles()
            ?.filter {
                it.isFile && it.extension.lowercase(Locale.US) in extensoes
            }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

        if (arquivos.isEmpty()) {
            texto(lista, "Nenhuma gravação ainda. Faça uma ligação de teste de 20 segundos.", 15f)
            return
        }

        for (arquivo in arquivos) {
            val caixa = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            texto(caixa, arquivo.name, 16f, true)
            val data = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
                .format(Date(arquivo.lastModified()))
            val gravandoEste = RecorderEngine.gravando &&
                arquivo.name == RecorderEngine.arquivoAtualNome
            texto(
                caixa,
                data + " • " + (arquivo.length() / 1024) + " KB" +
                    if (gravandoEste) " • ainda gravando" else "",
                14f
            )

            val linha = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            caixa.addView(linha)
            val botaoOuvir = botaoPequeno(
                linha,
                if (gravandoEste) "Gravando..." else "Ouvir"
            ) { ouvir(arquivo) }
            botaoOuvir.isEnabled = !gravandoEste
            botaoPequeno(linha, "Compartilhar") { compartilhar(arquivo) }
            botaoPequeno(linha, "Apagar") { confirmarApagar(arquivo) }
            if (arquivo.name == arquivoPlayerNome && !gravandoEste) {
                montarPlayer(caixa)
            }
            lista.addView(caixa)
        }
    }

    private fun ouvir(arquivo: File) {
        if (RecorderEngine.gravando && arquivo.name == RecorderEngine.arquivoAtualNome) {
            Toast.makeText(
                this,
                "Ainda está gravando esse arquivo, espera parar",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        // Tocando em Ouvir no mesmo arquivo de novo: pausa/continua
        if (arquivo.name == arquivoPlayerNome && player != null) {
            alternarPlayPause()
            return
        }
        try {
            try { player?.release() } catch (_: Exception) {}
            player = MediaPlayer().apply {
                setDataSource(arquivo.absolutePath)
                setOnCompletionListener {
                    // Nao libera o player no fim: assim da pra arrastar
                    // a barra pra tras e ouvir de novo sem reabrir.
                    atualizarPlayerUI()
                }
                prepare()
                start()
            }
            arquivoPlayerNome = arquivo.name
            montarLista()
        } catch (e: Exception) {
            arquivoPlayerNome = ""
            Toast.makeText(this, "Não conseguiu tocar: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    // Barra de tempo arrastavel + pausar/continuar + pular 10s,
    // embaixo da gravacao que esta tocando.
    private fun montarPlayer(caixa: LinearLayout) {
        tempoPlayer = texto(caixa, "00:00 / 00:00", 15f, true)
        val barra = SeekBar(this)
        barra.max = try { player?.duration ?: 0 } catch (_: Exception) { 0 }
        barra.progress = try { player?.currentPosition ?: 0 } catch (_: Exception) { 0 }
        barra.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tempoPlayer?.text = formatarTempo(progress) + " / " +
                        formatarTempo(bar?.max ?: 0)
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {
                arrastandoBarra = true
            }

            override fun onStopTrackingTouch(bar: SeekBar?) {
                arrastandoBarra = false
                try {
                    player?.seekTo(bar?.progress ?: 0)
                } catch (_: Exception) {
                }
                atualizarPlayerUI()
            }
        })
        caixa.addView(barra)
        barraPlayer = barra

        val linha = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        caixa.addView(linha)
        botaoPequeno(linha, "-10s") { pular(-10000) }
        botaoPlayPause = botaoPequeno(linha, "Pausar") { alternarPlayPause() }
        botaoPequeno(linha, "+10s") { pular(10000) }
        atualizarPlayerUI()
    }

    private fun alternarPlayPause() {
        val p = player ?: return
        try {
            if (p.isPlaying) {
                p.pause()
            } else {
                // Se tinha acabado de tocar, volta pro comeco
                if (p.duration > 0 && p.currentPosition >= p.duration - 300) {
                    p.seekTo(0)
                }
                p.start()
            }
        } catch (_: Exception) {
        }
        atualizarPlayerUI()
    }

    private fun pular(deltaMs: Int) {
        val p = player ?: return
        try {
            val destino = (p.currentPosition + deltaMs).coerceIn(0, p.duration)
            p.seekTo(destino)
        } catch (_: Exception) {
        }
        atualizarPlayerUI()
    }

    private fun atualizarPlayerUI() {
        val p = player ?: return
        val barra = barraPlayer ?: return
        try {
            if (barra.max != p.duration) barra.max = p.duration
            if (!arrastandoBarra) {
                barra.progress = p.currentPosition
                tempoPlayer?.text = formatarTempo(p.currentPosition) +
                    " / " + formatarTempo(p.duration)
            }
            botaoPlayPause?.text = if (p.isPlaying) "Pausar" else "Continuar"
        } catch (_: Exception) {
        }
    }

    private fun formatarTempo(ms: Int): String {
        val totalSeg = (ms / 1000).coerceAtLeast(0)
        val horas = totalSeg / 3600
        val minutos = (totalSeg % 3600) / 60
        val segundos = totalSeg % 60
        return if (horas > 0) {
            String.format(Locale.US, "%d:%02d:%02d", horas, minutos, segundos)
        } else {
            String.format(Locale.US, "%02d:%02d", minutos, segundos)
        }
    }

    private fun compartilhar(arquivo: File) {
        try {
            val uri = FileProvider.getUriForFile(
                this,
                packageName + ".fileprovider",
                arquivo
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = when (arquivo.extension.lowercase(Locale.US)) {
                    "mp3" -> "audio/mpeg"
                    "amr" -> "audio/amr"
                    "wav" -> "audio/wav"
                    "ogg", "opus" -> "audio/ogg"
                    "aac" -> "audio/aac"
                    "3gp" -> "audio/3gpp"
                    else -> "audio/mp4"
                }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Enviar gravação"))
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao compartilhar: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmarApagar(arquivo: File) {
        AlertDialog.Builder(this)
            .setTitle("Apagar gravação?")
            .setMessage(arquivo.name)
            .setPositiveButton("Apagar") { _, _ ->
                if (arquivo.name == arquivoPlayerNome) {
                    try { player?.release() } catch (_: Exception) {}
                    player = null
                    arquivoPlayerNome = ""
                    barraPlayer = null
                    tempoPlayer = null
                    botaoPlayPause = null
                }
                arquivo.delete()
                atualizar()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun dp(valor: Int): Int {
        return (valor * resources.displayMetrics.density).toInt()
    }

    private fun texto(
        parent: LinearLayout,
        txt: String,
        tamanho: Float = 16f,
        negrito: Boolean = false
    ): TextView {
        val tv = TextView(this).apply {
            text = txt
            textSize = tamanho
            if (negrito) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(8))
        }
        parent.addView(tv)
        return tv
    }

    private fun criarSwitch(
        parent: LinearLayout,
        label: String,
        chave: String,
        padrao: Boolean
    ): Switch {
        val sw = Switch(this).apply {
            text = label
            textSize = 17f
            isChecked = Prefs.bool(this@MainActivity, chave, padrao)
            setPadding(0, dp(10), 0, dp(10))
            setOnCheckedChangeListener { _, checked ->
                Prefs.salvar(this@MainActivity, chave, checked)
            }
        }
        parent.addView(sw)
        return sw
    }

    private fun criarBotao(
        parent: LinearLayout,
        label: String,
        acao: () -> Unit
    ): Button {
        val botao = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { acao() }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(8)
        parent.addView(botao, lp)
        return botao
    }

    private fun botaoPequeno(
        parent: LinearLayout,
        label: String,
        acao: () -> Unit
    ): Button {
        val botao = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { acao() }
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        parent.addView(botao, lp)
        return botao
    }
}
