package com.example.proxyvpn.data

import android.content.Context
import java.io.File

/**
 * Служебный лог (подключение / ошибки). Никаких адресов, URL и трафика сюда не пишется.
 * Размер ограничен (64 КБ), файл старше 7 дней очищается при старте приложения.
 */
object ServiceLog {
    private const val MAX = 64 * 1024
    private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000

    private fun file(ctx: Context) = File(ctx.filesDir, "service.log")

    @Synchronized
    fun log(ctx: Context, level: String, msg: String) {
        try {
            val f = file(ctx)
            if (f.exists() && f.length() > MAX) f.writeText(f.readText().takeLast(MAX / 2))
            f.appendText("${System.currentTimeMillis()} $level ${msg.take(300)}\n")
        } catch (_: Throwable) {
        }
    }

    fun read(ctx: Context): String = runCatching { file(ctx).readText() }.getOrDefault("")

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
    }

    fun autoClean(ctx: Context) {
        runCatching {
            val f = file(ctx)
            if (f.exists() && System.currentTimeMillis() - f.lastModified() > MAX_AGE_MS) f.delete()
        }
    }
}
