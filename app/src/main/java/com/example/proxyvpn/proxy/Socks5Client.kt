package com.example.proxyvpn.proxy

import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Минимальный SOCKS5-клиент (CONNECT, имя хоста передаётся прокси — DNS резолвится на удалённой стороне).
 * Используется только для проверки соединения: идём на локальный SOCKS5-вход sing-box
 * (127.0.0.1, случайный порт и пароль на каждую сессию), то есть ровно тем же путём, что и туннель.
 */
object Socks5Client {

    fun connect(
        proxyHost: String,
        proxyPort: Int,
        user: String?,
        pass: String?,
        destHost: String,
        destPort: Int,
        timeoutMs: Int = 15_000,
    ): Socket {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs)
            s.soTimeout = timeoutMs
            val out = s.getOutputStream()
            val inp = DataInputStream(s.getInputStream())

            val useAuth = !user.isNullOrEmpty()
            out.write(if (useAuth) byteArrayOf(5, 1, 2) else byteArrayOf(5, 1, 0))
            out.flush()
            val method = ByteArray(2)
            inp.readFully(method)
            if (method[0] != 5.toByte()) throw java.io.IOException("Не SOCKS5-ответ")
            when (method[1].toInt()) {
                0 -> Unit
                2 -> {
                    val u = (user ?: "").toByteArray()
                    val p = (pass ?: "").toByteArray()
                    val req = ByteArray(3 + u.size + p.size)
                    req[0] = 1
                    req[1] = u.size.toByte()
                    u.copyInto(req, 2)
                    req[2 + u.size] = p.size.toByte()
                    p.copyInto(req, 3 + u.size)
                    out.write(req); out.flush()
                    val r = ByteArray(2)
                    inp.readFully(r)
                    if (r[1] != 0.toByte()) throw java.io.IOException("SOCKS5: ошибка авторизации")
                }
                else -> throw java.io.IOException("SOCKS5: метод авторизации не поддерживается")
            }

            val h = destHost.toByteArray()
            val req = ByteArray(7 + h.size)
            req[0] = 5; req[1] = 1; req[2] = 0; req[3] = 3
            req[4] = h.size.toByte()
            h.copyInto(req, 5)
            req[5 + h.size] = (destPort shr 8).toByte()
            req[6 + h.size] = destPort.toByte()
            out.write(req); out.flush()

            val head = ByteArray(4)
            inp.readFully(head)
            if (head[1] != 0.toByte()) throw java.io.IOException("SOCKS5: прокси отказал (код ${head[1]})")
            val skip = when (head[3].toInt()) {
                1 -> 4 + 2
                4 -> 16 + 2
                3 -> inp.readUnsignedByte() + 2
                else -> throw java.io.IOException("SOCKS5: неверный ответ")
            }
            inp.readFully(ByteArray(skip))
            return s
        } catch (t: Throwable) {
            runCatching { s.close() }
            throw t
        }
    }
}
