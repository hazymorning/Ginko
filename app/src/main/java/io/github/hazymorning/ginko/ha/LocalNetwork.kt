package io.github.hazymorning.ginko.ha

import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** Android 17 blocks local traffic without ACCESS_LOCAL_NETWORK. */
class LocalNetwork(private val enforced: Boolean, private val permitted: () -> Boolean) {
    private val local = ConcurrentHashMap<String, Pair<Long, Boolean>>()

    /** Blocking: may resolve [host]. */
    fun isBlocked(host: String): Boolean = enforced && !permitted() && isLocalRemembered(host)

    private fun isLocalRemembered(host: String): Boolean {
        val now = System.currentTimeMillis()
        local[host]?.let { (at, answer) -> if (now - at < REMEMBER_MILLIS) return answer }
        return isLocal(host).also { local[host] = now to it }
    }

    fun searchAllowed(): Boolean = !enforced || permitted()

    companion object {
        private const val REMEMBER_MILLIS = 60_000L
        private const val UNIQUE_LOCAL_PREFIX = 0xFC
        private const val UNIQUE_LOCAL_MASK = 0xFE

        /** Blocking: may resolve [host]. */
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

        /** fc00::/7, which isSiteLocalAddress does not cover. */
        private fun isUniqueLocal(address: InetAddress): Boolean =
            address is Inet6Address && (address.address[0].toInt() and UNIQUE_LOCAL_MASK) == UNIQUE_LOCAL_PREFIX
    }
}
