package com.borba.gravador

import android.content.Context

object Prefs {
    fun bool(ctx: Context, chave: String, padrao: Boolean): Boolean {
        return ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
            .getBoolean(chave, padrao)
    }

    fun salvar(ctx: Context, chave: String, valor: Boolean) {
        ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
            .edit().putBoolean(chave, valor).apply()
    }

    fun texto(ctx: Context, chave: String, padrao: String): String {
        return ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
            .getString(chave, padrao) ?: padrao
    }

    fun salvarTexto(ctx: Context, chave: String, valor: String) {
        ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
            .edit().putString(chave, valor).apply()
    }
}
