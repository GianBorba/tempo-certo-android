package com.borba.gravador

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer
import java.util.Locale

class CallAccessibilityService : AccessibilityService() {

    private var phoneListener: PhoneStateListener? = null
    private val handlerPrincipal = Handler(Looper.getMainLooper())

    @Volatile
    private var rodando = false

    @Volatile
    private var whatsNaFrente = false

    @Volatile
    private var ultimoEventoWhats = 0L

    private var whatsGravando = false
    private var semAudioDesde = 0L
    private var ligacaoIdleDesde = 0L
    private var ultimaTentativaInicio = 0L
    private var ultimoTipoTentativa = ""

    // Controle do clique no botao de viva-voz (v1.2)
    @Volatile
    private var tentativasClique = 0

    @Volatile
    private var clicouVivaVoz = false

    @Volatile
    private var ultimoCliqueMs = 0L

    @Volatile
    private var gravacaoCliqueId = ""

    // Controle do gravador nativo (v1.3): clicar Mais > Gravar
    @Volatile
    private var nativoAtivo = false

    @Volatile
    private var nativoSucesso = false

    @Volatile
    private var nativoInicioMs = 0L

    @Volatile
    private var nativoTentativas = 0

    @Volatile
    private var ultimoCliqueNativoMs = 0L

    @Volatile
    private var menuMaisAbertoEm = 0L

    @Volatile
    private var nativoImportacaoAgendadaPara = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i("GravadorBorba", "Acessibilidade conectada")
        registrarTelefone()
        iniciarMonitor()
    }

    private fun registrarTelefone() {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val listener = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                tratarLigacaoNormal(state)
            }
        }
        phoneListener = listener
        @Suppress("DEPRECATION")
        tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
    }

    private fun tratarLigacaoNormal(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (Prefs.bool(this, "gravar_normal", true)) {
                    if (Prefs.bool(this, "usar_nativo", true)) {
                        iniciarFluxoNativo()
                    } else {
                        iniciarGravacao("Ligacao")
                    }
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                ligacaoIdleDesde = 0L
                agendarImportacaoNativo()
                nativoAtivo = false
                nativoSucesso = false
                menuMaisAbertoEm = 0L
                RecorderEngine.limparParadaManual("Ligacao")
                if (RecorderEngine.tipoAtual == "Ligacao") {
                    pararGravacao()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pacote = event?.packageName?.toString() ?: return
        if (pacote == "com.whatsapp" || pacote == "com.whatsapp.w4b") {
            whatsNaFrente = true
            ultimoEventoWhats = System.currentTimeMillis()
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            whatsNaFrente = false
        }
    }

    private fun iniciarMonitor() {
        if (rodando) return
        rodando = true
        Thread {
            while (rodando) {
                try {
                    verificarLigacaoNormal()
                    verificarWhats()
                    agendarCliqueNativo()
                    agendarCliqueVivaVoz()
                    Thread.sleep(700)
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    Log.w("GravadorBorba", "Monitor de ligacoes", e)
                }
            }
        }.apply {
            name = "monitor-ligacoes"
            isDaemon = true
            start()
        }
    }

    // Plano B: confere o estado da ligacao na marra a cada 700ms.
    // Na v1 a parada dependia so do aviso IDLE do PhoneStateListener
    // e em alguns aparelhos ele nao chega, ai gravava o ambiente
    // por minutos depois de desligar.
    private fun verificarLigacaoNormal() {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        @Suppress("DEPRECATION")
        val estado = tm.callState
        val agora = System.currentTimeMillis()

        if (estado == TelephonyManager.CALL_STATE_IDLE) {
            agendarImportacaoNativo()
            nativoAtivo = false
            nativoSucesso = false
            menuMaisAbertoEm = 0L
            RecorderEngine.limparParadaManual("Ligacao")
            if (RecorderEngine.gravando && RecorderEngine.tipoAtual == "Ligacao") {
                if (ligacaoIdleDesde == 0L) {
                    ligacaoIdleDesde = agora
                } else if (agora - ligacaoIdleDesde > 1500) {
                    ligacaoIdleDesde = 0L
                    Log.i("GravadorBorba", "Parando Ligacao pelo monitor (IDLE)")
                    pararGravacao()
                }
            } else {
                ligacaoIdleDesde = 0L
            }
            return
        }

        ligacaoIdleDesde = 0L
        if (estado == TelephonyManager.CALL_STATE_OFFHOOK &&
            Prefs.bool(this, "gravar_normal", true) &&
            !RecorderEngine.gravando &&
            !whatsGravando &&
            !RecorderEngine.paradaManualNesta("Ligacao")
        ) {
            if (Prefs.bool(this, "usar_nativo", true)) {
                if (!nativoAtivo && !nativoSucesso) iniciarFluxoNativo()
            } else {
                iniciarGravacao("Ligacao")
            }
        }
    }

    private fun verificarWhats() {
        if (!Prefs.bool(this, "gravar_whats", true)) return
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val emComunicacao = am.mode == AudioManager.MODE_IN_COMMUNICATION
        val whatsRecente = whatsNaFrente ||
            (System.currentTimeMillis() - ultimoEventoWhats < 15000)

        if (!emComunicacao && !whatsGravando) {
            RecorderEngine.limparParadaManual("WhatsApp")
        }

        if (emComunicacao && whatsRecente && !RecorderEngine.gravando &&
            !RecorderEngine.paradaManualNesta("WhatsApp")
        ) {
            whatsGravando = true
            semAudioDesde = 0L
            iniciarGravacao("WhatsApp")
        } else if (whatsGravando) {
            if (emComunicacao) {
                semAudioDesde = 0L
            } else if (semAudioDesde == 0L) {
                semAudioDesde = System.currentTimeMillis()
            } else if (System.currentTimeMillis() - semAudioDesde > 2000) {
                whatsGravando = false
                semAudioDesde = 0L
                RecorderEngine.limparParadaManual("WhatsApp")
                if (RecorderEngine.tipoAtual == "WhatsApp") {
                    pararGravacao()
                }
            }
        }
    }

    // ---- v1.2: clicar no botao de viva-voz na tela da ligacao ----
    // Pedir o alto-falante pelo AudioManager nao funcionou na ligacao
    // normal: o Android da prioridade pra quem controla a chamada
    // (o app de telefone) e ignora o nosso pedido. Entao a
    // acessibilidade procura o botao na tela e clica nele, igual
    // ao dedo do usuario.
    private fun agendarCliqueVivaVoz() {
        if (!RecorderEngine.gravando || RecorderEngine.tipoAtual == "Manual") {
            tentativasClique = 0
            clicouVivaVoz = false
            gravacaoCliqueId = ""
            return
        }
        if (!Prefs.bool(this, "viva_voz", true)) return
        val id = RecorderEngine.arquivoAtualNome
        if (id != gravacaoCliqueId) {
            gravacaoCliqueId = id
            tentativasClique = 0
            clicouVivaVoz = false
            ultimoCliqueMs = 0L
        }
        if (clicouVivaVoz || tentativasClique >= 30) return
        val agora = System.currentTimeMillis()
        if (agora - ultimoCliqueMs < 1200) return
        ultimoCliqueMs = agora
        handlerPrincipal.post { tentarClicarVivaVoz() }
    }

    private fun tentarClicarVivaVoz() {
        try {
            if (!RecorderEngine.gravando || RecorderEngine.tipoAtual == "Manual") return
            if (RecorderEngine.vivaVozLigado(this)) {
                clicouVivaVoz = true
                RecorderEngine.definirVivaVozStatus("Viva-voz: ligado")
                return
            }
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val emChamada = if (RecorderEngine.tipoAtual == "WhatsApp") {
                am.mode == AudioManager.MODE_IN_COMMUNICATION
            } else {
                val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
                @Suppress("DEPRECATION")
                tm.callState == TelephonyManager.CALL_STATE_OFFHOOK
            }
            if (!emChamada) return

            val raiz = rootInActiveWindow
            if (raiz == null) {
                RecorderEngine.definirVivaVozStatus(
                    "Viva-voz: nao consegui ler a tela da ligacao " +
                        "(se continuar assim, desliga e liga a acessibilidade)"
                )
                return
            }
            val pacote = raiz.packageName?.toString() ?: ""
            if (pacote == packageName) return

            tentativasClique++
            val achado = procurarBotao(raiz, 0, intArrayOf(0)) { ehBotaoVivaVoz(it) }
            if (achado == null) {
                val rotulos = mutableListOf<String>()
                coletarRotulos(raiz, 0, intArrayOf(0), rotulos)
                RecorderEngine.definirVivaVozStatus(
                    "Viva-voz: botao nao encontrado na tela (" + pacote +
                        "), tentativa " + tentativasClique +
                        if (rotulos.isEmpty()) "" else
                            ". Botoes na tela: " + rotulos.joinToString(" | ")
                )
                Log.i("GravadorBorba", "Botao viva-voz nao achado em " + pacote +
                    " rotulos=" + rotulos)
                return
            }
            val node = achado.first
            val descricao = achado.second.take(60)
            if (node.isSelected || node.isChecked || rotuloIndicaLigado(descricao)) {
                clicouVivaVoz = true
                RecorderEngine.definirVivaVozStatus("Viva-voz: ja estava ligado (" + descricao + ")")
                return
            }
            val clicavel = ancestralClicavel(node) ?: node
            // Alterna o jeito de clicar: clique de acessibilidade numa
            // tentativa, toque na tela (igual ao dedo) na outra. Tem
            // app de telefone que ignora um dos dois.
            var ok = if (tentativasClique % 2 == 0) {
                tocarNaTela(clicavel)
            } else {
                clicavel.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            if (!ok) {
                ok = if (tentativasClique % 2 == 0) {
                    clicavel.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } else {
                    tocarNaTela(clicavel)
                }
            }
            Log.i(
                "GravadorBorba",
                "Clique viva-voz em " + pacote + " [" + descricao + "] ok=" + ok
            )
            if (ok) {
                clicouVivaVoz = true
                RecorderEngine.definirVivaVozStatus(
                        "Viva-voz: cliquei no botao (" + descricao +
                            "), tentativa " + tentativasClique
                    )
                handlerPrincipal.postDelayed({
                    if (RecorderEngine.gravando) {
                        if (RecorderEngine.vivaVozLigado(this)) {
                            RecorderEngine.definirVivaVozStatus("Viva-voz: ligado")
                        } else {
                            clicouVivaVoz = false
                            RecorderEngine.definirVivaVozStatus(
                                "Viva-voz: cliquei mas ainda nao ligou, tentando de novo"
                            )
                        }
                    }
                }, 1500)
            } else {
                RecorderEngine.definirVivaVozStatus(
                    "Viva-voz: achei o botao mas o clique falhou (" + descricao + ")"
                )
            }
        } catch (e: Exception) {
            Log.w("GravadorBorba", "Tentativa de clicar no viva-voz", e)
        }
    }

    private fun procurarBotao(
        node: AccessibilityNodeInfo,
        profundidade: Int,
        contador: IntArray,
        criterio: (String) -> Boolean
    ): Pair<AccessibilityNodeInfo, String>? {
        if (profundidade > 14) return null
        contador[0]++
        if (contador[0] > 500) return null
        val texto = normalizar(
            listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
                node.viewIdResourceName
            ).joinToString(" ")
        )
        if (criterio(texto)) return Pair(node, texto)
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            val achado = procurarBotao(filho, profundidade + 1, contador, criterio)
            if (achado != null) return achado
        }
        return null
    }

    private fun ehBotaoVivaVoz(texto: String): Boolean {
        val positivos = listOf(
            "viva-voz", "viva voz", "alto-falante", "alto falante",
            "speaker", "loudspeaker", "altavoz", "haut-parleur",
            "maos livres", "hands-free", "handsfree",
            // Botao que abre a lista de saidas de audio: clicando nele
            // aparece a opcao alto-falante e a proxima tentativa pega.
            "saida de audio", "audio output"
        )
        return positivos.any { texto.contains(it) }
    }

    // Rotulo que indica viva-voz JA ligado (clicar desligaria).
    // " desativado" nao cai no " ativado" por causa do espaco.
    private fun rotuloIndicaLigado(texto: String): Boolean {
        val ligados = listOf(
            "desativar", "desligar", "turn off", "disable", "desactivar",
            " ativado", " ligado", " enabled", " is on"
        )
        return ligados.any { texto.contains(it) }
    }

    // Toque de verdade no meio do botao, igual ao dedo.
    private fun tocarNaTela(node: AccessibilityNodeInfo): Boolean {
        return try {
            val retangulo = Rect()
            node.getBoundsInScreen(retangulo)
            if (retangulo.isEmpty) return false
            val caminho = Path().apply {
                moveTo(retangulo.centerX().toFloat(), retangulo.centerY().toFloat())
            }
            val gesto = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(caminho, 0, 80))
                .build()
            dispatchGesture(
                gesto,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        Log.i("GravadorBorba", "Toque no viva-voz concluido")
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        Log.w("GravadorBorba", "Toque no viva-voz cancelado")
                    }
                },
                handlerPrincipal
            )
        } catch (e: Exception) {
            Log.w("GravadorBorba", "Falha no toque do viva-voz", e)
            false
        }
    }

    // Junta os rotulos dos botoes da tela pra diagnostico: se o botao
    // de viva-voz tiver outro nome no aparelho, aparece aqui.
    private fun coletarRotulos(
        node: AccessibilityNodeInfo,
        profundidade: Int,
        contador: IntArray,
        lista: MutableList<String>
    ) {
        if (profundidade > 14 || lista.size >= 14) return
        contador[0]++
        if (contador[0] > 500) return
        if (node.isClickable) {
            val rotulo = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
                node.viewIdResourceName?.substringAfterLast('/')
            ).joinToString(" ").trim()
            if (rotulo.isNotEmpty() && rotulo !in lista) {
                lista.add(rotulo.take(40))
            }
        }
        for (i in 0 until node.childCount) {
            val filho = node.getChild(i) ?: continue
            coletarRotulos(filho, profundidade + 1, contador, lista)
        }
    }

    private fun ancestralClicavel(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var atual: AccessibilityNodeInfo? = node
        repeat(5) {
            val a = atual ?: return null
            if (a.isClickable && a.isEnabled) return a
            atual = a.parent
        }
        return null
    }

    private fun normalizar(s: String): String {
        val semAcento = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return semAcento.lowercase(Locale.ROOT)
    }


    // ---- v1.3: gravador nativo do celular (Mais > Gravar) ----
    // O aparelho tem gravador de ligacao do sistema, mas ele fica
    // escondido no menu Mais e so funciona depois de atender.
    // A acessibilidade clica por ele: grava os dois lados por
    // dentro, sem viva-voz e sem depender do microfone.
    // Se nao conseguir em 30s, volta pro microfone + viva-voz.
    // Ligacao acabou e o nativo gravou: procura o arquivo dele
    // algumas vezes (pode demorar pra fechar/indexar) e copia pra
    // lista do Gravador Borba.
    private fun agendarImportacaoNativo() {
        if (!nativoSucesso || nativoInicioMs == 0L) return
        if (nativoImportacaoAgendadaPara == nativoInicioMs) return
        nativoImportacaoAgendadaPara = nativoInicioMs
        val desde = nativoInicioMs - 120000
        RecorderEngine.definirVivaVozStatus(
            "Gravador nativo: ligação acabou, procurando o arquivo " +
                "pra mostrar no app"
        )
        for ((atraso, ultima) in listOf(
            3000L to false, 9000L to false, 18000L to true
        )) {
            handlerPrincipal.postDelayed({
                Thread {
                    val novos = try {
                        NativeRecordings.importar(this, desde)
                    } catch (_: Exception) {
                        0
                    }
                    when {
                        novos > 0 -> RecorderEngine.definirVivaVozStatus(
                            "Gravador nativo: gravação apareceu na lista do app"
                        )
                        novos < 0 -> RecorderEngine.definirVivaVozStatus(
                            "Gravador nativo: falta permissão de áudios " +
                                "(botão 1) pra mostrar a gravação no app"
                        )
                        ultima -> RecorderEngine.definirVivaVozStatus(
                            "Gravador nativo: não achei o arquivo ainda, " +
                                "abre o app e toca em Atualizar lista"
                        )
                    }
                }.apply {
                    name = "importar-nativo-fim-ligacao"
                    isDaemon = true
                    start()
                }
            }, atraso)
        }
    }

    private fun iniciarFluxoNativo() {
        if (nativoAtivo || nativoSucesso) return
        nativoAtivo = true
        nativoSucesso = false
        nativoInicioMs = System.currentTimeMillis()
        nativoTentativas = 0
        ultimoCliqueNativoMs = 0L
        menuMaisAbertoEm = 0L
        RecorderEngine.definirVivaVozStatus(
            "Gravador nativo: procurando Mais > Gravar"
        )
        Log.i("GravadorBorba", "Fluxo gravador nativo iniciado")
    }

    private fun agendarCliqueNativo() {
        if (!nativoAtivo || nativoSucesso) return
        if (!Prefs.bool(this, "usar_nativo", true) ||
            !Prefs.bool(this, "gravar_normal", true)
        ) {
            nativoAtivo = false
            return
        }
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        @Suppress("DEPRECATION")
        if (tm.callState != TelephonyManager.CALL_STATE_OFFHOOK) return
        val agora = System.currentTimeMillis()
        if (agora - nativoInicioMs > 30000) {
            nativoAtivo = false
            menuMaisAbertoEm = 0L
            RecorderEngine.definirVivaVozStatus(
                "Gravador nativo: nao consegui clicar, usando microfone + viva-voz"
            )
            Log.w("GravadorBorba", "Gravador nativo desistiu, fallback microfone")
            iniciarGravacao("Ligacao")
            return
        }
        if (agora - ultimoCliqueNativoMs < 900) return
        ultimoCliqueNativoMs = agora
        handlerPrincipal.post { tentarCliqueNativo() }
    }

    private fun tentarCliqueNativo() {
        try {
            if (!nativoAtivo || nativoSucesso) return
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            @Suppress("DEPRECATION")
            if (tm.callState != TelephonyManager.CALL_STATE_OFFHOOK) return
            val raiz = rootInActiveWindow ?: return
            val pacote = raiz.packageName?.toString() ?: ""
            if (pacote == packageName ||
                pacote == "com.whatsapp" || pacote == "com.whatsapp.w4b"
            ) return
            nativoTentativas++

            // Ja esta gravando pelo nativo?
            val parar = procurarBotao(raiz, 0, intArrayOf(0)) {
                ehBotaoPararGravacao(it)
            }
            if (parar != null) {
                nativoSucesso = true
                nativoAtivo = false
                RecorderEngine.definirVivaVozStatus(
                    "Gravador nativo: gravando (" + parar.second.take(50) + ")"
                )
                return
            }

            // Botao Gravar visivel (menu Mais ja aberto ou na frente)?
            val gravar = procurarBotao(raiz, 0, intArrayOf(0)) {
                ehBotaoGravar(it)
            }
            if (gravar != null) {
                val node = gravar.first
                val descricao = gravar.second.take(60)
                val clicavel = ancestralClicavel(node)
                if (!node.isEnabled && clicavel == null) {
                    // Gravar desativado: ainda nao atendeu. Fecha o
                    // menu e tenta de novo daqui a pouco.
                    RecorderEngine.definirVivaVozStatus(
                        "Gravador nativo: achei o Gravar mas esta desativado, " +
                            "aguardando atender"
                    )
                    if (menuMaisAbertoEm != 0L &&
                        System.currentTimeMillis() - menuMaisAbertoEm > 2500
                    ) {
                        menuMaisAbertoEm = 0L
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                    return
                }
                val ok = clicarNode(node, nativoTentativas)
                Log.i("GravadorBorba", "Clique Gravar nativo [" + descricao + "] ok=" + ok)
                if (ok) {
                    // Nao clica de novo pra nao correr o risco de parar
                    // a gravacao que acabou de comecar.
                    nativoSucesso = true
                    nativoAtivo = false
                    menuMaisAbertoEm = 0L
                    RecorderEngine.definirVivaVozStatus(
                        "Gravador nativo: cliquei em Gravar (" + descricao + ")"
                    )
                } else {
                    RecorderEngine.definirVivaVozStatus(
                        "Gravador nativo: achei o Gravar mas o clique falhou, tentando de novo"
                    )
                }
                return
            }

            // Sem Gravar na tela: abre o menu Mais
            val mais = procurarBotao(raiz, 0, intArrayOf(0)) { ehBotaoMais(it) }
            if (mais != null) {
                val agora = System.currentTimeMillis()
                if (menuMaisAbertoEm != 0L && agora - menuMaisAbertoEm < 2500) {
                    return
                }
                val ok = clicarNode(mais.first, nativoTentativas)
                Log.i("GravadorBorba", "Clique Mais [" +
                    mais.second.take(60) + "] ok=" + ok)
                if (ok) {
                    menuMaisAbertoEm = agora
                    RecorderEngine.definirVivaVozStatus(
                        "Gravador nativo: cliquei em Mais, procurando Gravar"
                    )
                }
                return
            }

            val rotulos = mutableListOf<String>()
            coletarRotulos(raiz, 0, intArrayOf(0), rotulos)
            RecorderEngine.definirVivaVozStatus(
                "Gravador nativo: nao achei Mais nem Gravar (" + pacote +
                    "), tentativa " + nativoTentativas +
                    if (rotulos.isEmpty()) "" else
                        ". Botoes na tela: " + rotulos.joinToString(" | ")
            )
        } catch (e: Exception) {
            Log.w("GravadorBorba", "Tentativa gravador nativo", e)
        }
    }

    private fun clicarNode(node: AccessibilityNodeInfo, tentativa: Int): Boolean {
        val clicavel = ancestralClicavel(node) ?: node
        var ok = if (tentativa % 2 == 0) {
            tocarNaTela(clicavel)
        } else {
            clicavel.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        if (!ok) {
            ok = if (tentativa % 2 == 0) {
                clicavel.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } else {
                tocarNaTela(clicavel)
            }
        }
        return ok
    }

    private fun ehBotaoGravar(texto: String): Boolean {
        if (texto.contains("parar") || texto.contains("gravando") ||
            texto.contains("gravacoes") || texto.contains("recording")
        ) return false
        val positivos = listOf(
            "gravar chamada", "iniciar gravacao", "comecar gravacao",
            "record call", "start recording"
        )
        if (positivos.any { texto.contains(it) }) return true
        // "gravar" ou "record" como palavra, nao pedaco de outra
        return Regex("\\bgravar\\b").containsMatchIn(texto) ||
            Regex("\\brecord\\b").containsMatchIn(texto) ||
            texto.contains("_record") || texto.contains("record_")
    }

    private fun ehBotaoPararGravacao(texto: String): Boolean {
        val positivos = listOf(
            "parar gravacao", "parar de gravar", "stop recording",
            "gravando chamada", "gravacao em andamento"
        )
        return positivos.any { texto.contains(it) }
    }

    private fun ehBotaoMais(texto: String): Boolean {
        if (texto.contains("mais opcoes") || texto.contains("more options")) {
            return true
        }
        if (texto.contains("more_button") || texto.contains("overflow") ||
            texto.contains("menu_button")
        ) return true
        return texto.length < 40 && Regex("\\bmais\\b").containsMatchIn(texto)
    }

    private fun iniciarGravacao(tipo: String) {
        // NAO comeca a gravar aqui. Quem grava e o RecordingService,
        // depois de subir como servico em primeiro plano. Na v1 a
        // gravacao comecava aqui, antes do servico, e o Android
        // entregava silencio durante a chamada.
        val agora = System.currentTimeMillis()
        if (tipo == ultimoTipoTentativa && agora - ultimaTentativaInicio < 3000) return
        ultimoTipoTentativa = tipo
        ultimaTentativaInicio = agora
        Log.i("GravadorBorba", "Pedindo gravacao de " + tipo + " ao servico")
        RecordingService.iniciar(this, tipo)
    }

    private fun pararGravacao() {
        RecorderEngine.parar(this)
        RecordingService.parar(this)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        rodando = false
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            phoneListener?.let {
                @Suppress("DEPRECATION")
                tm.listen(it, PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
