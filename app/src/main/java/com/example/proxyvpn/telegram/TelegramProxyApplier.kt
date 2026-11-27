package com.example.proxyvpn.telegram

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.proxyvpn.proxy.ProxyProfile

/** MTProto не идёт через системный VPN: открываем deep-link, Telegram сам предложит включить прокси. */
object TelegramProxyApplier {

    fun apply(ctx: Context, p: ProxyProfile): Boolean {
        val tg = Uri.Builder().scheme("tg").authority("proxy")
            .appendQueryParameter("server", p.server)
            .appendQueryParameter("port", p.port.toString())
            .appendQueryParameter("secret", p.secret)
            .build()
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, tg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            val web = Uri.parse(
                "https://t.me/proxy?server=${Uri.encode(p.server)}&port=${p.port}&secret=${Uri.encode(p.secret)}"
            )
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, web).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }
}
