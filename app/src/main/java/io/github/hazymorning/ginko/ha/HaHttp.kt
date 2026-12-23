package io.github.hazymorning.ginko.ha

import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.time.Duration
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** Plain http exposes the token, so it may only reach local addresses. */
class HaHttp(private val encrypted: OkHttpClient) {
    private val plain: OkHttpClient = encrypted.newBuilder().socketFactory(LocalOnlySocketFactory()).build()

    fun forUrl(url: HttpUrl): OkHttpClient = if (url.isHttps) encrypted else plain

    /** Sends nothing twice: Home Assistant may have acted on a request whose answer got lost. */
    fun once(): HaHttp {
        val alwaysNewConnections = ConnectionPool(0, 1, TimeUnit.SECONDS)
        return HaHttp(
            encrypted.newBuilder().retryOnConnectionFailure(false).connectionPool(alwaysNewConnections).build(),
        )
    }

    fun withTimeouts(connect: Duration, call: Duration): HaHttp =
        HaHttp(encrypted.newBuilder().connectTimeout(connect).callTimeout(call).build())

    companion object {
        fun allowsPlainHttp(address: InetAddress?): Boolean =
            address != null && (address.isLoopbackAddress || LocalNetwork.isLocalAddress(address))

        suspend fun isInsecure(url: HttpUrl): Boolean =
            !url.isHttps && withContext(Dispatchers.IO) { !LocalNetwork.isLocal(url.host) }

        fun errorOf(error: Throwable, host: String): HaError {
            val refused =
                generateSequence(error) { it.cause }
                    .flatMap { sequenceOf(it) + it.suppressed }
                    .firstNotNullOfOrNull { it as? PlainHttpRefusedException }
            return when {
                refused != null -> HaError.PlainHttpRefused(host, refused.address)
                error is LocalNetworkDeniedException -> HaError.LocalNetworkDenied
                else -> HaError.Unreachable(error.message ?: error.javaClass.simpleName)
            }
        }
    }
}

class PlainHttpRefusedException(val address: String) :
    ConnectException("plain http to $address outside the local network refused")

internal class LocalOnlySocketFactory : SocketFactory() {
    override fun createSocket(): Socket = LocalOnlySocket()

    override fun createSocket(host: String, port: Int): Socket = connectsLater()

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = connectsLater()

    override fun createSocket(host: InetAddress, port: Int): Socket = connectsLater()

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        connectsLater()

    private fun connectsLater(): Nothing = throw UnsupportedOperationException("OkHttp connects its sockets itself")
}

/** Checks the address it connects to, as a name can resolve to another one from one lookup to the next. */
private class LocalOnlySocket : Socket() {
    override fun connect(endpoint: SocketAddress, timeout: Int) {
        val address = (endpoint as? InetSocketAddress)?.address
        if (!HaHttp.allowsPlainHttp(address)) {
            close()
            throw PlainHttpRefusedException(address?.hostAddress ?: endpoint.toString())
        }
        super.connect(endpoint, timeout)
    }
}
