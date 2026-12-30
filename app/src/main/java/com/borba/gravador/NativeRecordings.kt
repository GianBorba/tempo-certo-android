package com.borba.gravador

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Procura a gravacao que o gravador nativo do celular fez e copia
// pra pasta do Gravador Borba, pra ela aparecer na lista do app
// igual as outras. Cada fabricante salva num lugar: Samsung em
// Recordings/Call, Google/Motorola em Recordings/Call recordings,
// Xiaomi em MIUI/sound_recorder/call_rec, etc. Entao procura pelo
// MediaStore e tambem direto nas pastas conhecidas.
object NativeRecordings {

    private val extensoes = setOf(
        "m4a", "mp3", "amr", "wav", "ogg", "aac", "3gp", "mp4", "opus"
    )

    private data class Candidato(
        val chave: String,
        val nome: String,
        val modificadoMs: Long,
        val tamanho: Long,
        val uri: Uri?,
        val arquivo: File?
    )

    fun temPermissao(ctx: Context): Boolean {
        val permissao = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ctx.checkSelfPermission(permissao) ==
            PackageManager.PERMISSION_GRANTED
    }

    // Retorna quantas gravacoes novas entraram na lista,
    // ou -1 se falta a permissao de audios.
    fun importar(ctx: Context, desdeMs: Long): Int {
        if (!temPermissao(ctx)) return -1
        val candidatos = linkedMapOf<String, Candidato>()
        try {
            buscarMediaStore(ctx, desdeMs, candidatos)
        } catch (e: Exception) {
            Log.w("GravadorBorba", "Busca MediaStore nativo", e)
        }
        try {
            buscarPastas(desdeMs, candidatos)
        } catch (e: Exception) {
            Log.w("GravadorBorba", "Busca pastas nativo", e)
        }

        val ordenados = candidatos.values
            .filter { it.modificadoMs >= desdeMs && it.tamanho > 2048 }
            .sortedByDescending { it.modificadoMs }
            .take(30)
        if (ordenados.isEmpty()) return 0

        val importados = Prefs.texto(ctx, "nativos_importados", "")
            .split("\n")
            .filter { it.isNotBlank() }
            .toMutableSet()
        val dir = File(
            ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
            "Gravacoes"
        )
        if (!dir.exists()) dir.mkdirs()

        var novos = 0
        for (c in ordenados) {
            if (c.chave in importados) continue
            val ext = c.nome.substringAfterLast('.', "m4a").lowercase(Locale.US)
            val baseNome = sanitizar(c.nome.substringBeforeLast('.'))
            val carimbo = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(Date(c.modificadoMs))
            val destino = File(
                dir,
                "Ligacao-nativo_" + carimbo + "_" + baseNome.take(50) + "." + ext
            )
            if (destino.exists() && destino.length() > 2048) {
                importados.add(c.chave)
                continue
            }
            try {
                val entrada = if (c.uri != null) {
                    ctx.contentResolver.openInputStream(c.uri)
                } else if (c.arquivo != null) {
                    FileInputStream(c.arquivo)
                } else {
                    null
                }
                if (entrada == null) continue
                var copiados = 0L
                entrada.use { input ->
                    destino.outputStream().use { output ->
                        copiados = input.copyTo(output)
                    }
                }
                if (copiados > 2048) {
                    destino.setLastModified(c.modificadoMs)
                    importados.add(c.chave)
                    novos++
                    Log.i(
                        "GravadorBorba",
                        "Gravacao nativa importada: " + c.nome +
                            " -> " + destino.name
                    )
                } else {
                    destino.delete()
                }
            } catch (e: Exception) {
                Log.w("GravadorBorba", "Copiar gravacao nativa " + c.nome, e)
                try { destino.delete() } catch (_: Exception) {}
            }
        }
        Prefs.salvarTexto(
            ctx,
            "nativos_importados",
            importados.toList().takeLast(300).joinToString("\n")
        )
        return novos
    }

    private fun buscarMediaStore(
        ctx: Context,
        desdeMs: Long,
        candidatos: MutableMap<String, Candidato>
    ) {
        val colecao = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val colunas = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATA
        )
        if (Build.VERSION.SDK_INT >= 29) {
            colunas.add(MediaStore.Audio.Media.RELATIVE_PATH)
            colunas.add(MediaStore.Audio.Media.DURATION)
        }
        val cursor = ctx.contentResolver.query(
            colecao,
            colunas.toTypedArray(),
            MediaStore.Audio.Media.DATE_MODIFIED + " >= ?",
            arrayOf((desdeMs / 1000).toString()),
            MediaStore.Audio.Media.DATE_MODIFIED + " DESC"
        ) ?: return
        cursor.use {
            val iId = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iNome = it.getColumnIndexOrThrow(
                MediaStore.Audio.Media.DISPLAY_NAME
            )
            val iMod = it.getColumnIndexOrThrow(
                MediaStore.Audio.Media.DATE_MODIFIED
            )
            val iTam = it.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val iData = it.getColumnIndex(MediaStore.Audio.Media.DATA)
            val iRel = if (Build.VERSION.SDK_INT >= 29) {
                it.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else -1
            val iDur = if (Build.VERSION.SDK_INT >= 29) {
                it.getColumnIndex(MediaStore.Audio.Media.DURATION)
            } else -1
            while (it.moveToNext()) {
                val nome = it.getString(iNome) ?: continue
                val ext = nome.substringAfterLast('.', "")
                    .lowercase(Locale.US)
                if (ext !in extensoes) continue
                val caminhoData = if (iData >= 0) it.getString(iData) else null
                val caminho = when {
                    !caminhoData.isNullOrBlank() -> caminhoData
                    iRel >= 0 -> (it.getString(iRel) ?: "") + nome
                    else -> nome
                }
                if (!pareceGravacaoDeChamada(caminho)) continue
                val duracao = if (iDur >= 0) it.getLong(iDur) else 0L
                if (duracao in 1..999) continue
                val modificadoMs = it.getLong(iMod) * 1000
                val tamanho = it.getLong(iTam)
                val uri = ContentUris.withAppendedId(colecao, it.getLong(iId))
                val chave = "path:" + caminho + "|" + modificadoMs +
                    "|" + tamanho
                candidatos[chave] = Candidato(
                    chave, nome, modificadoMs, tamanho, uri, null
                )
            }
        }
    }

    private fun buscarPastas(
        desdeMs: Long,
        candidatos: MutableMap<String, Candidato>
    ) {
        @Suppress("DEPRECATION")
        val raiz = Environment.getExternalStorageDirectory() ?: return
        val pastas = mutableListOf(
            "Recordings/Call",
            "Recordings/Call recordings",
            "Recordings/Call Recordings",
            "Recordings/CallRecording",
            "Recordings/CallRecordings",
            "Recordings/Ligacoes",
            "Recordings/Gravacoes de chamada",
            "MIUI/sound_recorder/call_rec",
            "MIUI/sound_recorder/call_record",
            "Music/Recordings/Call",
            "Music/Recordings/Call Recordings",
            "Sounds/Call recordings",
            "Sounds/Call",
            "Documents/Recordings/Call",
            "CallRecordings",
            "Call recordings",
            "PhoneRecord",
            "Record/PhoneRecord"
        )
        // Subpastas de Recordings/Sounds com nome de chamada
        for (pai in listOf("Recordings", "Music/Recordings", "Sounds")) {
            val dirPai = File(raiz, pai)
            val filhos = try { dirPai.listFiles() } catch (_: Exception) { null }
            filhos?.filter { it.isDirectory }?.forEach { filho ->
                if (pareceGravacaoDeChamada(filho.name) ||
                    filho.name.contains("call", true) ||
                    filho.name.contains("ligac", true)
                ) {
                    pastas.add(pai + "/" + filho.name)
                }
            }
        }
        for (pasta in pastas.distinct()) {
            val dir = File(raiz, pasta)
            val arquivos = try { dir.listFiles() } catch (_: Exception) { null }
                ?: continue
            for (arquivo in arquivos) {
                if (!arquivo.isFile) continue
                val ext = arquivo.extension.lowercase(Locale.US)
                if (ext !in extensoes) continue
                if (arquivo.lastModified() < desdeMs) continue
                val chave = "path:" + arquivo.absolutePath + "|" +
                    arquivo.lastModified() + "|" + arquivo.length()
                if (chave !in candidatos) {
                    candidatos[chave] = Candidato(
                        chave,
                        arquivo.name,
                        arquivo.lastModified(),
                        arquivo.length(),
                        null,
                        arquivo
                    )
                }
            }
        }
    }

    private fun pareceGravacaoDeChamada(textoOriginal: String): Boolean {
        val texto = normalizar(textoOriginal)
        if (texto.contains("whatsapp")) return false
        if (texto.contains("voice notes")) return false
        if (texto.contains("com.borba.gravador")) return false
        if (texto.contains("ptt-")) return false
        val positivos = listOf(
            "call_rec", "call recordings", "call recording",
            "recordings/call", "recording/call", "callrecord",
            "gravacao de chamada", "gravacoes de chamada",
            "gravacao da ligacao", "gravacoes de ligacao",
            "ligacao gravada", "chamada gravada",
            "phone record", "record/phone", "/call/"
        )
        if (positivos.any { texto.contains(it) }) return true
        val nome = texto.substringAfterLast('/')
        return (nome.contains("gravacao") || nome.contains("gravada")) &&
            (nome.contains("chamada") || nome.contains("ligacao"))
    }

    private fun normalizar(texto: String): String {
        val semAcento = Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return semAcento.lowercase(Locale.US).replace('\\', '/')
    }

    private fun sanitizar(texto: String): String {
        val limpo = texto.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.', ' ')
        return if (limpo.isBlank()) "gravacao" else limpo
    }
}
