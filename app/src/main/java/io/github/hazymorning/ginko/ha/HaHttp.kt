package io.github.hazymorning.ginko.ha

import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.time.Duration
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** Plain http exposes the token, so it may only reach local addresses. */
class HaHttp(private val encrypted: OkHttpClient) {
    private val plain: OkHttpClient = encrypted.newBuilder().socketFactory(LocalOnlySocketFactory()).build()

    fun forUrl(url: HttpUrl): OkHttpClient = if (url.isHttps) encrypted else plain

    /** No retries: OkHttp may resend a request HA already acted on. */
    fun once(): HaHttp = HaHttp(
        encrypted
            .newBuilder()
            .retryOnConnectionFailure(false)
            // A stale pooled connection would fail the only attempt.
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .build(),
    )

    fun withTimeouts(connect: Duration, call: Duration): HaHttp = HaHttp(
        encrypted
            .newBuilder()
            .connectTimeout(connect)
            .callTimeout(call)
            .build(),
    )

    companion object {
        fun allowsPlainHttp(address: InetAddress?): Boolean =
            address != null && (address.isLoopbackAddress || LocalNetwork.isLocalAddress(address))

        fun errorOf(error: Throwable, host: String): HaError =
            error.plainHttpRefusal()?.let { HaError.PlainHttpRefused(host, it.address) }
                ?: HaError.Unreachable(error.message ?: error.javaClass.simpleName)
    }
}

class PlainHttpRefusedException(val address: String) :
    ConnectException("plain http to $address outside the local network refused")

internal fun Throwable.plainHttpRefusal(): PlainHttpRefusedException? = generateSequence(this) { it.cause }
    .flatMap { sequenceOf(it) + it.suppressed.asSequence() }
    .filterIsInstance<PlainHttpRefusedException>()
    .firstOrNull()

internal class LocalOnlySocketFactory : SocketFactory() {
    override fun createSocket(): Socket = LocalOnlySocket()

    override fun createSocket(host: String, port: Int): Socket =
        LocalOnlySocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        LocalOnlySocket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port))
        }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        LocalOnlySocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        LocalOnlySocket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port))
        }
}

/** Checks at connect time, after DNS, so no later lookup can change it. */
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
