package com.example.proxyvpn.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Профили (с паролями/UUID) хранятся в EncryptedSharedPreferences, ключ — в Android Keystore. */
object SecurePrefs {
    private const val FILE = "secure_profiles"

    fun create(ctx: Context): SharedPreferences = try {
        open(ctx)
    } catch (_: Throwable) {
        // Повреждённый Keystore/файл (бывает после восстановления из бэкапа): начинаем с чистого листа
        ctx.deleteSharedPreferences(FILE)
        open(ctx)
    }

    private fun open(ctx: Context): SharedPreferences {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            ctx, FILE, key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }
}
