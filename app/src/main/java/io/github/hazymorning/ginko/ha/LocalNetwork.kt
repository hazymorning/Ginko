package io.github.hazymorning.ginko.ha

import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * Android 17 blocks traffic to the local network for apps targeting API 37 unless they hold
 * ACCESS_LOCAL_NETWORK. Home Assistant usually runs in the local network, so requests to it are
 * checked first and fail with a clear error instead of an opaque socket error.
 * https://developer.android.com/privacy-and-security/local-network-permission
 */
class LocalNetwork(private val enforced: Boolean, private val permitted: () -> Boolean) {
    /** Recent answers of [isLocal] by host, with the time they were found. */
    private val local = ConcurrentHashMap<String, Pair<Long, Boolean>>()

    /** Blocking: may resolve [host] (at most once a minute per host). */
    fun isBlocked(host: String): Boolean = enforced && !permitted() && isLocalRemembered(host)

    private fun isLocalRemembered(host: String): Boolean {
        val now = System.currentTimeMillis()
        local[host]?.let { (at, answer) -> if (now - at < REMEMBER_MILLIS) return answer }
        return isLocal(host).also { local[host] = now to it }
    }

    /** Whether the local network may be searched, for example for Home Assistant announcements. */
    fun searchAllowed(): Boolean = !enforced || permitted()

    companion object {
        private const val REMEMBER_MILLIS = 60_000L
        private const val UNIQUE_LOCAL_PREFIX = 0xFC
        private const val UNIQUE_LOCAL_MASK = 0xFE

        /** Blocking: may resolve [host]. ".local" names need mDNS, which itself is local traffic. */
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

        /** Private IPv4 ranges, link-local addresses and IPv6 unique local addresses; no lookup. */
        fun isLocalAddress(address: InetAddress): Boolean =
            address.isSiteLocalAddress || address.isLinkLocalAddress || isUniqueLocal(address)

        /** IPv6 unique local addresses (fc00::/7) are the IPv6 counterpart of private IPv4 ranges. */
        private fun isUniqueLocal(address: InetAddress): Boolean =
            address is Inet6Address && (address.address[0].toInt() and UNIQUE_LOCAL_MASK) == UNIQUE_LOCAL_PREFIX
    }
}
