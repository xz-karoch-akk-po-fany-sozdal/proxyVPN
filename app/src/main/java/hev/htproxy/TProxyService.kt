package hev.htproxy

/**
 * JNI-прослойка для hev-socks5-tunnel. Имя пакета/класса фиксировано самой библиотекой
 * (регистрация натива идёт на hev/htproxy/TProxyService), менять нельзя.
 */
object TProxyService {
    external fun TProxyStartService(config_path: String, fd: Int): Boolean
    external fun TProxyStopService(): Boolean
    external fun TProxyIsRunning(): Boolean
    external fun TProxyGetStats(): LongArray

    init {
        System.loadLibrary("hev-socks5-tunnel")
    }
}
