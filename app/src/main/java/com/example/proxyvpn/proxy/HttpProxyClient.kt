package com.example.proxyvpn.proxy

import java.io.ByteArrayOutputStream
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Простой HTTPS GET поверх SOCKS5-соединения (для кнопок "Проверить соединение" / "Проверить DNS").
 * Тело ответа ограничено 64 КБ. URL и ответы нигде не логируются.
 */
object TunnelHttp {

    fun httpsGet(host: String, path: String, socksPort: Int, user: String?, pass: String?): String {
        val raw = Socks5Client.connect("127.0.0.1", socksPort, user, pass, host, 443)
        raw.use {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(raw, host, 443, true) as SSLSocket
            val params: SSLParameters = ssl.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS" // проверка имени в сертификате
            ssl.sslParameters = params
            ssl.startHandshake()

            val req = "GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: ProxyVPN-check\r\n" +
                "Accept-Encoding: identity\r\nConnection: close\r\n\r\n"
            ssl.outputStream.write(req.toByteArray())
            ssl.outputStream.flush()

            val buf = ByteArrayOutputStream()
            val tmp = ByteArray(4096)
            while (buf.size() < 65536) {
                val n = ssl.inputStream.read(tmp)
                if (n < 0) break
                buf.write(tmp, 0, n)
            }
            val text = buf.toString(Charsets.UTF_8.name())
            val idx = text.indexOf("\r\n\r\n")
            require(idx >= 0) { "Пустой ответ" }
            val head = text.substring(0, idx)
            val status = head.lineSequence().firstOrNull().orEmpty()
            require(status.contains(" 200")) { "HTTP: $status" }
            var body = text.substring(idx + 4)
            if (head.contains("transfer-encoding: chunked", ignoreCase = true)) body = dechunk(body)
            return body.trim()
        }
    }

    private fun dechunk(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val eol = s.indexOf("\r\n", i)
            if (eol < 0) break
            val size = s.substring(i, eol).trim().substringBefore(';').toIntOrNull(16) ?: break
            if (size == 0) break
            val start = eol + 2
            val end = minOf(start + size, s.length)
            sb.append(s, start, end)
            i = end + 2
        }
        return sb.toString()
    }
}
