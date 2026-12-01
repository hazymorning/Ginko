package io.github.hazymorning.ginko.ha

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A Home Assistant instance that announced itself in the local network. */
data class DiscoveredServer(val name: String, val url: String)

/**
 * Finds Home Assistant in the local network through its zeroconf announcement
 * (`_home-assistant._tcp`, https://www.home-assistant.io/integrations/zeroconf/).
 */
class HaDiscovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)

    /** The servers found so far, sorted by name; the search runs while the flow is collected. */
    fun servers(): Flow<List<DiscoveredServer>> = callbackFlow {
        val found = ConcurrentHashMap<String, DiscoveredServer>()

        fun publish() {
            trySend(found.values.sortedBy { it.name.lowercase() })
        }
        val resolver =
            Resolver(nsd) { serviceName, server ->
                found[serviceName] = server
                publish()
            }
        val listener =
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = publish()

                override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolver.resolve(serviceInfo)

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    found.remove(serviceInfo.serviceName)
                    publish()
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    close(DiscoveryFailed(errorCode))
                }

                // Stopping is driven by the collector going away; nothing is left to clean up here.
                override fun onDiscoveryStopped(serviceType: String) = Unit

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            stop(listener)
            resolver.stop()
        }
    }

    /** False if the system had already dropped [listener] after a failed start. */
    private fun stop(listener: NsdManager.DiscoveryListener): Boolean = try {
        nsd.stopServiceDiscovery(listener)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    /** Android refused to start the search, for example without the local network permission. */
    class DiscoveryFailed(val errorCode: Int) : Exception("discovery failed: $errorCode")

    /** Looks up address, port and TXT record of each found service. */
    private class Resolver(
        private val nsd: NsdManager,
        private val onResolved: (serviceName: String, server: DiscoveredServer) -> Unit,
    ) {
        // Guards everything below. Services can still be found after stop() until the system
        // confirms that discovery stopped; they must not register anything that stays behind.
        private val lock = Any()
        private var stopped = false
        private val callbacks = HashMap<String, NsdManager.ServiceInfoCallback>()
        private val queue = ArrayDeque<NsdServiceInfo>()
        private var resolving = false

        fun resolve(service: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                follow(service)
            } else {
                synchronized(lock) {
                    if (stopped) return
                    queue.addLast(service)
                    if (resolving) return
                    resolving = true
                }
                resolveNext()
            }
        }

        fun stop() {
            val registered =
                synchronized(lock) {
                    stopped = true
                    queue.clear()
                    callbacks.values.toList().also { callbacks.clear() }
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) registered.forEach { unfollow(it) }
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun follow(service: NsdServiceInfo) {
            val callback =
                object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        synchronized(lock) { callbacks.remove(service.serviceName) }
                    }

                    override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                        val hosts =
                            serviceInfo.hostAddresses.filterIsInstance<Inet4Address>().mapNotNull {
                                it.hostAddress
                            }
                        discoveredServer(service.serviceName, attributesOf(serviceInfo), hosts, serviceInfo.port)
                            ?.let { onResolved(service.serviceName, it) }
                    }

                    // Losing the service is reported to the discovery listener as well.
                    override fun onServiceLost() = Unit

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
            synchronized(lock) {
                if (stopped || service.serviceName in callbacks) return
                callbacks[service.serviceName] = callback
                nsd.registerServiceInfoCallback(service, Runnable::run, callback)
            }
        }

        /** False if the registration of [callback] had failed, so there is nothing to unregister. */
        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun unfollow(callback: NsdManager.ServiceInfoCallback): Boolean = try {
            nsd.unregisterServiceInfoCallback(callback)
            true
        } catch (_: IllegalArgumentException) {
            false
        }

        // resolveService and NsdServiceInfo.host are deprecated from API 34, where follow() is used;
        // below API 34 they are the only way to resolve a service. One resolution runs at a time.
        @Suppress("DEPRECATION")
        private fun resolveNext() {
            val next =
                synchronized(lock) {
                    queue.removeFirstOrNull().also { if (it == null) resolving = false }
                } ?: return
            nsd.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = resolveNext()

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val hosts = listOfNotNull((serviceInfo.host as? Inet4Address)?.hostAddress)
                        discoveredServer(next.serviceName, attributesOf(serviceInfo), hosts, serviceInfo.port)
                            ?.let { onResolved(next.serviceName, it) }
                        resolveNext()
                    }
                },
            )
        }

        private fun attributesOf(service: NsdServiceInfo): Map<String, String> =
            service.attributes.mapValues { (_, value) -> value?.decodeToString().orEmpty() }
    }

    companion object {
        const val SERVICE_TYPE = "_home-assistant._tcp"
    }
}

/**
 * The server from a zeroconf announcement: the URL Home Assistant names for its local network
 * first, otherwise its announced IPv4 address and port. Null if neither is usable.
 */
internal fun discoveredServer(
    serviceName: String,
    attributes: Map<String, String>,
    ipv4Hosts: List<String>,
    port: Int,
): DiscoveredServer? {
    val announced =
        listOf("internal_url", "base_url", "external_url").firstNotNullOfOrNull { key ->
            attributes[key]?.trim()?.toHttpUrlOrNull()
        }
    val url = announced ?: ipv4Hosts.firstOrNull()?.let { "http://$it:$port".toHttpUrlOrNull() } ?: return null
    val name = attributes["location_name"]?.trim()?.takeIf(String::isNotEmpty) ?: serviceName
    return DiscoveredServer(name, HaLoginPage.root(url).toString().removeSuffix("/"))
}
