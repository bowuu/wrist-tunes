package io.github.wristtunes.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import io.github.wristtunes.playback.WalkLogExportServer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import kotlin.coroutines.resume

/**
 * Minimal abstraction over an Android [Network] so [WifiNetworkBinder] stays JVM-testable
 * without Robolectric.
 */
internal interface WifiNetworkHandle {
    val socketFactory: SocketFactory
    fun lookup(hostname: String): List<InetAddress>
}

/**
 * Platform transport seam backing [WifiNetworkBinder].
 */
internal interface WifiNetworkTransport {
    fun isActiveNetworkSatisfied(requireValidated: Boolean): Boolean
    fun requestWifiNetwork(
        timeoutMs: Long,
        requireValidated: Boolean,
        onAvailable: (WifiNetworkHandle) -> Unit,
        onUnavailable: () -> Unit
    ): () -> Unit
    fun requestWifiLocalIpv4(
        timeoutMs: Long,
        onIpv4Available: (Inet4Address) -> Unit,
        onUnavailable: () -> Unit
    ): () -> Unit = { }
}

/**
 * Holds a live `TRANSPORT_WIFI` [ConnectivityManager.NetworkCallback] lease keeping the watch's
 * Wi-Fi radio awake while a local LAN server (such as the Walk Log QR export server) is open,
 * even when Bluetooth proxy remains the default active network.
 *
 * Calling [close] or [release] is idempotent and immediately unregisters the callback so Wear OS
 * can put Wi-Fi back to sleep.
 */
class WifiIpv4Lease internal constructor(
    val address: Inet4Address,
    private val onUnregister: () -> Unit
) : AutoCloseable {
    private val released = AtomicBoolean(false)

    val isReleased: Boolean
        get() = released.get()

    fun release() {
        if (!released.compareAndSet(false, true)) return
        try {
            onUnregister()
        } catch (_: IllegalArgumentException) {
            // Already unregistered by ConnectivityManager.
        } catch (_: RuntimeException) {
            // Guard against platform binder failures during teardown.
        }
    }

    override fun close() = release()
}

/**
 * Holds a scoped [OkHttpClient] pinned to an explicitly requested `TRANSPORT_WIFI` network
 * with a dedicated [ConnectionPool] so sockets never pool across network handoffs.
 *
 * Calling [close] or [release] is idempotent: it evicts pooled connections and safely
 * unregisters the underlying `NetworkCallback`.
 */
class WifiNetworkLease internal constructor(
    val client: OkHttpClient,
    private val connectionPool: ConnectionPool,
    private val onUnregister: () -> Unit
) : AutoCloseable {
    private val released = AtomicBoolean(false)

    val isReleased: Boolean
        get() = released.get()

    fun release() {
        if (!released.compareAndSet(false, true)) return
        connectionPool.evictAll()
        try {
            onUnregister()
        } catch (_: IllegalArgumentException) {
            // Already unregistered by ConnectivityManager.
        } catch (_: RuntimeException) {
            // Guard against platform binder failures during teardown.
        }
    }

    override fun close() = release()
}

/**
 * Explicitly requests a `TRANSPORT_WIFI` network for bulk transfers (APK self-updates and
 * offline music downloads) so Wear OS avoids stalling on a slow Bluetooth proxy link.
 *
 * Returns `null` when the default active network already satisfies the requested Wi-Fi
 * criteria, when Wi-Fi is unavailable, when acquisition times out, or when permission is
 * missing—allowing callers to fall back to their default [OkHttpClient] or enforce
 * Wi-Fi-only policy.
 *
 * Set `requireValidated = false` for LAN media-server downloads where a Wi-Fi network may
 * lack `NET_CAPABILITY_VALIDATED` even though the server is reachable, and `true` for
 * public-internet transfers such as GitHub Releases APK downloads.
 */
class WifiNetworkBinder internal constructor(
    private val transport: WifiNetworkTransport
) {
    constructor(context: Context) : this(AndroidWifiNetworkTransport(context.applicationContext))

    suspend fun acquire(
        baseClient: OkHttpClient,
        timeoutMs: Long = DEFAULT_ACQUIRE_TIMEOUT_MS,
        requireValidated: Boolean = false,
        maxIdleConnections: Int = DEFAULT_MAX_IDLE_CONNECTIONS,
        keepAliveDurationSeconds: Long = DEFAULT_KEEP_ALIVE_SECONDS,
        eventListenerFactory: EventListener.Factory? = null
    ): WifiNetworkLease? {
        if (timeoutMs <= 0L) return null
        if (transport.isActiveNetworkSatisfied(requireValidated)) return null

        val pendingLease = AtomicReference<WifiNetworkLease?>(null)
        val lease = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<WifiNetworkLease?> { cont ->
                val resumed = AtomicBoolean(false)
                val unregistered = AtomicBoolean(false)
                val unregisterRef = AtomicReference<(() -> Unit)?>(null)

                fun safeUnregister() {
                    if (!unregistered.compareAndSet(false, true)) return
                    val fn = unregisterRef.get() ?: return
                    try {
                        fn()
                    } catch (_: IllegalArgumentException) {
                        // Already unregistered by ConnectivityManager.
                    } catch (_: RuntimeException) {
                        // Guard against platform binder failures during teardown.
                    }
                }

                fun buildLease(handle: WifiNetworkHandle): WifiNetworkLease {
                    val pool = ConnectionPool(
                        maxIdleConnections,
                        keepAliveDurationSeconds,
                        TimeUnit.SECONDS
                    )
                    val scopedClient = baseClient.newBuilder()
                        .socketFactory(handle.socketFactory)
                        .dns { host -> handle.lookup(host) }
                        .connectionPool(pool)
                        .apply {
                            if (eventListenerFactory != null) {
                                eventListenerFactory(eventListenerFactory)
                            }
                        }
                        .build()
                    return WifiNetworkLease(
                        client = scopedClient,
                        connectionPool = pool,
                        onUnregister = ::safeUnregister
                    )
                }

                val cancelRequest = transport.requestWifiNetwork(
                    timeoutMs = timeoutMs,
                    requireValidated = requireValidated,
                    onAvailable = { handle ->
                        if (!resumed.compareAndSet(false, true)) return@requestWifiNetwork
                        val created = buildLease(handle)
                        pendingLease.set(created)
                        if (cont.isActive) {
                            cont.resume(created)
                        } else {
                            pendingLease.compareAndSet(created, null)
                            created.release()
                        }
                    },
                    onUnavailable = {
                        if (!resumed.compareAndSet(false, true)) return@requestWifiNetwork
                        safeUnregister()
                        if (cont.isActive) {
                            cont.resume(null)
                        }
                    }
                )
                unregisterRef.set(cancelRequest)

                cont.invokeOnCancellation {
                    val orphaned = pendingLease.getAndSet(null)
                    if (orphaned != null) {
                        orphaned.release()
                    } else if (!resumed.get()) {
                        safeUnregister()
                    }
                }

                // Handle synchronous onUnavailable / cancellation firing before unregisterRef was set.
                if (unregistered.get()) {
                    try {
                        cancelRequest()
                    } catch (_: IllegalArgumentException) {
                        // Already unregistered by ConnectivityManager.
                    } catch (_: RuntimeException) {
                        // Guard against platform binder failures during teardown.
                    }
                }
            }
        }

        if (lease == null) {
            pendingLease.getAndSet(null)?.release()
            return null
        }
        pendingLease.compareAndSet(lease, null)
        return lease
    }

    /**
     * Explicitly requests a `TRANSPORT_WIFI` network and waits until it exposes a private
     * RFC1918 IPv4 address via `LinkProperties` (or `wlan*` interface fallback).
     *
     * Unlike [acquire], this always registers and returns a live [WifiIpv4Lease] even if Wi-Fi
     * is already connected so Wear OS does not sleep the radio mid-export, and works while
     * Bluetooth proxy remains `ConnectivityManager.activeNetwork`.
     */
    suspend fun acquireLocalWifiIpv4(
        timeoutMs: Long = DEFAULT_LOCAL_WIFI_TIMEOUT_MS
    ): WifiIpv4Lease? {
        if (timeoutMs <= 0L) return null

        val pendingLease = AtomicReference<WifiIpv4Lease?>(null)
        val lease = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<WifiIpv4Lease?> { cont ->
                val resumed = AtomicBoolean(false)
                val unregistered = AtomicBoolean(false)
                val unregisterRef = AtomicReference<(() -> Unit)?>(null)

                fun safeUnregister() {
                    if (!unregistered.compareAndSet(false, true)) return
                    val fn = unregisterRef.get() ?: return
                    try {
                        fn()
                    } catch (_: IllegalArgumentException) {
                        // Already unregistered by ConnectivityManager.
                    } catch (_: RuntimeException) {
                        // Guard against platform binder failures during teardown.
                    }
                }

                val cancelRequest = transport.requestWifiLocalIpv4(
                    timeoutMs = timeoutMs,
                    onIpv4Available = { ipv4 ->
                        if (!resumed.compareAndSet(false, true)) return@requestWifiLocalIpv4
                        val created = WifiIpv4Lease(
                            address = ipv4,
                            onUnregister = ::safeUnregister
                        )
                        pendingLease.set(created)
                        if (cont.isActive) {
                            cont.resume(created)
                        } else {
                            pendingLease.compareAndSet(created, null)
                            created.release()
                        }
                    },
                    onUnavailable = {
                        if (!resumed.compareAndSet(false, true)) return@requestWifiLocalIpv4
                        safeUnregister()
                        if (cont.isActive) {
                            cont.resume(null)
                        }
                    }
                )
                unregisterRef.set(cancelRequest)

                cont.invokeOnCancellation {
                    val orphaned = pendingLease.getAndSet(null)
                    if (orphaned != null) {
                        orphaned.release()
                    } else if (!resumed.get()) {
                        safeUnregister()
                    }
                }

                // Handle synchronous onUnavailable / cancellation firing before unregisterRef was set.
                if (unregistered.get()) {
                    try {
                        cancelRequest()
                    } catch (_: IllegalArgumentException) {
                        // Already unregistered by ConnectivityManager.
                    } catch (_: RuntimeException) {
                        // Guard against platform binder failures during teardown.
                    }
                }
            }
        }

        if (lease == null) {
            pendingLease.getAndSet(null)?.release()
            return null
        }
        pendingLease.compareAndSet(lease, null)
        return lease
    }

    companion object {
        const val DEFAULT_ACQUIRE_TIMEOUT_MS = 10_000L
        const val DEFAULT_LOCAL_WIFI_TIMEOUT_MS = 15_000L
        private const val DEFAULT_MAX_IDLE_CONNECTIONS = 1
        private const val DEFAULT_KEEP_ALIVE_SECONDS = 30L
    }
}

private class AndroidWifiNetworkTransport(
    context: Context
) : WifiNetworkTransport {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    override fun isActiveNetworkSatisfied(requireValidated: Boolean): Boolean {
        val cm = connectivityManager ?: return false
        val activeCaps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
            ?: return false
        return matchesCapabilities(activeCaps, requireValidated)
    }

    override fun requestWifiNetwork(
        timeoutMs: Long,
        requireValidated: Boolean,
        onAvailable: (WifiNetworkHandle) -> Unit,
        onUnavailable: () -> Unit
    ): () -> Unit {
        val cm = connectivityManager ?: run {
            onUnavailable()
            return {}
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun maybeDeliver(network: Network, caps: NetworkCapabilities?) {
                if (caps == null || !matchesCapabilities(caps, requireValidated)) return
                onAvailable(
                    object : WifiNetworkHandle {
                        override val socketFactory: SocketFactory
                            get() = network.socketFactory

                        override fun lookup(hostname: String): List<InetAddress> =
                            network.getAllByName(hostname).toList()
                    }
                )
            }

            override fun onAvailable(network: Network) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                maybeDeliver(network, caps)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                maybeDeliver(network, networkCapabilities)
            }

            override fun onUnavailable() {
                onUnavailable()
            }
        }

        val noop: () -> Unit = {}
        return try {
            cm.requestNetwork(
                request,
                callback,
                timeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            )
            val unregister: () -> Unit = { cm.unregisterNetworkCallback(callback) }
            unregister
        } catch (_: SecurityException) {
            onUnavailable()
            noop
        } catch (_: RuntimeException) {
            onUnavailable()
            noop
        }
    }

    override fun requestWifiLocalIpv4(
        timeoutMs: Long,
        onIpv4Available: (Inet4Address) -> Unit,
        onUnavailable: () -> Unit
    ): () -> Unit {
        val cm = connectivityManager ?: run {
            onUnavailable()
            return {}
        }

        // Request TRANSPORT_WIFI without requiring NET_CAPABILITY_INTERNET or VALIDATED so LAN-only
        // Wi-Fi routers work; RFC1918 filtering ensures only private LAN IPv4 addresses are accepted.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun maybeDeliver(
                network: Network,
                linkProperties: LinkProperties?,
                allowInterfaceFallback: Boolean
            ) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
                val ipv4 = WalkLogExportServer.findPrivateWifiIpv4FromLinkProperties(linkProperties)
                    ?: runCatching {
                        WalkLogExportServer.findPrivateWifiIpv4FromLinkProperties(cm.getLinkProperties(network))
                    }.getOrNull()
                    ?: if (allowInterfaceFallback) {
                        WalkLogExportServer.findPrivateWifiIpv4OnWlanInterface()
                    } else {
                        null
                    }
                if (ipv4 != null) {
                    onIpv4Available(ipv4)
                }
            }

            override fun onAvailable(network: Network) {
                // DHCP IPv4 assignment may arrive slightly later in onLinkPropertiesChanged; only
                // deliver immediately if LinkProperties already confirms the address, avoiding a
                // stale wlan* interface read before link/route readiness.
                maybeDeliver(network, null, allowInterfaceFallback = false)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                maybeDeliver(network, linkProperties, allowInterfaceFallback = true)
            }

            override fun onUnavailable() {
                onUnavailable()
            }
        }

        val noop: () -> Unit = {}
        return try {
            cm.requestNetwork(
                request,
                callback,
                timeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            )
            val unregister: () -> Unit = { cm.unregisterNetworkCallback(callback) }
            unregister
        } catch (_: SecurityException) {
            onUnavailable()
            noop
        } catch (_: RuntimeException) {
            onUnavailable()
            noop
        }
    }

    private fun matchesCapabilities(
        caps: NetworkCapabilities,
        requireValidated: Boolean
    ): Boolean = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        (!requireValidated || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
}
