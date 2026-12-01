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

/**
 * The HTTP clients for Home Assistant. Over plain http the token travels unencrypted, which the
 * settings accept only for addresses in the local network. They check that once, when the address
 * is entered; [forUrl] keeps it true for every connection: plain http only connects to addresses in
 * the local network or on this device. A name that later points elsewhere (away from home, through
 * another DNS server) fails before anything is sent. Covers REST, images and the WebSocket API alike.
 */
class HaHttp(private val encrypted: OkHttpClient) {
    private val plain: OkHttpClient = encrypted.newBuilder().socketFactory(LocalOnlySocketFactory()).build()

    /** The client for [url]: as configured for https, restricted to local addresses for plain http. */
    fun forUrl(url: HttpUrl): OkHttpClient = if (url.isHttps) encrypted else plain

    /**
     * The same, but each request goes out at most once, on a connection of its own. OkHttp would
     * otherwise send a request again when its connection broke after sending, and Home Assistant
     * may have run the action already: a door would open twice, a toggle switch back.
     */
    fun once(): HaHttp = HaHttp(
        encrypted
            .newBuilder()
            .retryOnConnectionFailure(false)
            // No kept connection, which may have gone stale and would then fail the only attempt.
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .build(),
    )

    /** The same with other timeouts, for images a page waits for. */
    fun withTimeouts(connect: Duration, call: Duration): HaHttp = HaHttp(
        encrypted
            .newBuilder()
            .connectTimeout(connect)
            .callTimeout(call)
            .build(),
    )

    companion object {
        /** Whether plain http may connect to [address]: the local network or this device. */
        fun allowsPlainHttp(address: InetAddress?): Boolean =
            address != null && (address.isLoopbackAddress || LocalNetwork.isLocalAddress(address))

        /**
         * What a failed connection to [host] means for the user; a refused plain http connection has
         * its own message, everything else counts as unreachable.
         */
        fun errorOf(error: Throwable, host: String): HaError =
            error.plainHttpRefusal()?.let { HaError.PlainHttpRefused(host, it.address) }
                ?: HaError.Unreachable(error.message ?: error.javaClass.simpleName)
    }
}

/** Plain http to Home Assistant would have left the local network; nothing was sent to [address]. */
class PlainHttpRefusedException(val address: String) :
    ConnectException("plain http to $address outside the local network refused")

/** The refusal behind this failure, also when OkHttp reports it as a cause or beside another failure. */
internal fun Throwable.plainHttpRefusal(): PlainHttpRefusedException? = generateSequence(this) { it.cause }
    .flatMap { sequenceOf(it) + it.suppressed.asSequence() }
    .filterIsInstance<PlainHttpRefusedException>()
    .firstOrNull()

/** Sockets that only connect to addresses [HaHttp.allowsPlainHttp] accepts. */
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

/** Checks the address right before connecting, after any name lookup, so no later lookup can change it. */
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
