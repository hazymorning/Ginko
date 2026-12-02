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

data class DiscoveredServer(val name: String, val url: String)

class HaDiscovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)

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

                override fun onDiscoveryStopped(serviceType: String) = Unit

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            stop(listener)
            resolver.stop()
        }
    }

    /** False if NSD already dropped [listener] after a failed start. */
    private fun stop(listener: NsdManager.DiscoveryListener): Boolean = try {
        nsd.stopServiceDiscovery(listener)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    class DiscoveryFailed(val errorCode: Int) : Exception("discovery failed: $errorCode")

    private class Resolver(
        private val nsd: NsdManager,
        private val onResolved: (serviceName: String, server: DiscoveredServer) -> Unit,
    ) {
        // Services can still be found after stop(); they must not register.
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

                    override fun onServiceLost() = Unit

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
            synchronized(lock) {
                if (stopped || service.serviceName in callbacks) return
                callbacks[service.serviceName] = callback
                nsd.registerServiceInfoCallback(service, Runnable::run, callback)
            }
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun unfollow(callback: NsdManager.ServiceInfoCallback): Boolean = try {
            nsd.unregisterServiceInfoCallback(callback)
            true
        } catch (_: IllegalArgumentException) {
            false
        }

        // Before API 34, NSD resolves only one service at a time.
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
