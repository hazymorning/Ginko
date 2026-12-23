package io.github.hazymorning.ginko.ha

import androidx.annotation.WorkerThread
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Interceptor
import okhttp3.Response

class LocalNetwork(val permitted: () -> Boolean) : Interceptor {
    @WorkerThread
    fun isBlocked(host: String): Boolean = !permitted() && isLocal(host)

    override fun intercept(chain: Interceptor.Chain): Response {
        if (isBlocked(chain.request().url.host)) throw LocalNetworkDeniedException()
        return chain.proceed(chain.request())
    }

    companion object {
        private const val UNIQUE_LOCAL_PREFIX = 0xFC
        private const val UNIQUE_LOCAL_MASK = 0xFE

        @WorkerThread
        fun isLocal(host: String): Boolean {
            if (host.endsWith(".local", ignoreCase = true)) return true
            val addresses =
                try {
                    InetAddress.getAllByName(host)
                } catch (_: UnknownHostException) {
                    return false
                }
            return addresses.any(::isLocalAddress)
        }

        fun isLocalAddress(address: InetAddress): Boolean =
            address.isSiteLocalAddress || address.isLinkLocalAddress || isUniqueLocal(address)

        private fun isUniqueLocal(address: InetAddress): Boolean =
            address is Inet6Address && (address.address[0].toInt() and UNIQUE_LOCAL_MASK) == UNIQUE_LOCAL_PREFIX
    }
}

class LocalNetworkDeniedException : IOException("no permission for the local network")
