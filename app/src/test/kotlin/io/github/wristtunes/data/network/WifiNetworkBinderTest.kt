package io.github.wristtunes.data.network

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory

class WifiNetworkBinderTest {

    private class FakeWifiNetworkHandle(
        override val socketFactory: SocketFactory = SocketFactory.getDefault(),
        private val resolved: List<InetAddress> = listOf(InetAddress.getLoopbackAddress())
    ) : WifiNetworkHandle {
        val lookupCalls = AtomicInteger(0)

        override fun lookup(hostname: String): List<InetAddress> {
            lookupCalls.incrementAndGet()
            return resolved
        }
    }

    private class FakeWifiNetworkTransport(
        var activeSatisfied: Boolean = false,
        var onRequest: (
            timeoutMs: Long,
            requireValidated: Boolean,
            onAvailable: (WifiNetworkHandle) -> Unit,
            onUnavailable: () -> Unit
        ) -> () -> Unit = { _, _, _, _ -> {} },
        var onRequestLocalIpv4: (
            timeoutMs: Long,
            onIpv4Available: (Inet4Address) -> Unit,
            onUnavailable: () -> Unit
        ) -> () -> Unit = { _, _, _ -> {} }
    ) : WifiNetworkTransport {
        val activeChecks = AtomicInteger(0)
        val requestCalls = AtomicInteger(0)
        val localIpv4RequestCalls = AtomicInteger(0)
        val lastRequireValidated = AtomicReference<Boolean?>(null)
        val lastTimeoutMs = AtomicReference<Long?>(null)

        override fun isActiveNetworkSatisfied(requireValidated: Boolean): Boolean {
            activeChecks.incrementAndGet()
            lastRequireValidated.set(requireValidated)
            return activeSatisfied
        }

        override fun requestWifiNetwork(
            timeoutMs: Long,
            requireValidated: Boolean,
            onAvailable: (WifiNetworkHandle) -> Unit,
            onUnavailable: () -> Unit
        ): () -> Unit {
            requestCalls.incrementAndGet()
            lastTimeoutMs.set(timeoutMs)
            lastRequireValidated.set(requireValidated)
            return onRequest(timeoutMs, requireValidated, onAvailable, onUnavailable)
        }

        override fun requestWifiLocalIpv4(
            timeoutMs: Long,
            onIpv4Available: (Inet4Address) -> Unit,
            onUnavailable: () -> Unit
        ): () -> Unit {
            localIpv4RequestCalls.incrementAndGet()
            lastTimeoutMs.set(timeoutMs)
            return onRequestLocalIpv4(timeoutMs, onIpv4Available, onUnavailable)
        }
    }

    @Test
    fun `returns null without requesting network when active network already satisfies criteria`() = runTest {
        val transport = FakeWifiNetworkTransport(activeSatisfied = true)
        val binder = WifiNetworkBinder(transport)

        val lease = binder.acquire(OkHttpClient(), timeoutMs = 5_000L, requireValidated = true)

        assertNull(lease)
        assertEquals(1, transport.activeChecks.get())
        assertEquals(true, transport.lastRequireValidated.get())
        assertEquals(0, transport.requestCalls.get())
    }

    @Test
    fun `returns null without checking transport when timeoutMs is non-positive`() = runTest {
        val transport = FakeWifiNetworkTransport(activeSatisfied = false)
        val binder = WifiNetworkBinder(transport)

        assertNull(binder.acquire(OkHttpClient(), timeoutMs = 0L))
        assertNull(binder.acquire(OkHttpClient(), timeoutMs = -10L))
        assertEquals(0, transport.activeChecks.get())
        assertEquals(0, transport.requestCalls.get())
    }

    @Test
    fun `binds scoped client with dedicated pool and releases idempotently`() = runTest {
        val baseClient = OkHttpClient()
        val handle = FakeWifiNetworkHandle()
        val unregisterCalls = AtomicInteger(0)
        val transport = FakeWifiNetworkTransport(
            onRequest = { _, _, onAvailable, _ ->
                onAvailable(handle)
                onAvailable(FakeWifiNetworkHandle()) // duplicate must be ignored
                val unregister: () -> Unit = { unregisterCalls.incrementAndGet() }
                unregister
            }
        )
        val binder = WifiNetworkBinder(transport)

        val lease = binder.acquire(baseClient, timeoutMs = 5_000L, requireValidated = false)
        assertNotNull(lease)
        lease!!

        assertEquals(false, transport.lastRequireValidated.get())
        assertNotSame(baseClient.connectionPool, lease.client.connectionPool)
        assertSame(handle.socketFactory, lease.client.socketFactory)
        assertEquals(listOf(InetAddress.getLoopbackAddress()), lease.client.dns.lookup("plex.local"))
        assertEquals(1, handle.lookupCalls.get())
        assertFalse(lease.isReleased)

        lease.release()
        lease.release()
        lease.close()

        assertTrue(lease.isReleased)
        assertEquals(1, unregisterCalls.get())
    }

    @Test
    fun `release swallows IllegalArgumentException from unregister callback`() = runTest {
        val unregisterCalls = AtomicInteger(0)
        val transport = FakeWifiNetworkTransport(
            onRequest = { _, _, onAvailable, _ ->
                onAvailable(FakeWifiNetworkHandle())
                val unregister: () -> Unit = {
                    unregisterCalls.incrementAndGet()
                    throw IllegalArgumentException("Callback already unregistered")
                }
                unregister
            }
        )
        val binder = WifiNetworkBinder(transport)

        val lease = binder.acquire(OkHttpClient(), timeoutMs = 5_000L)
        assertNotNull(lease)
        lease!!.close()
        lease.release()

        assertTrue(lease.isReleased)
        assertEquals(1, unregisterCalls.get())
    }

    @Test
    fun `returns null and unregisters once on synchronous or async onUnavailable`() = runTest {
        val syncUnregisterCalls = AtomicInteger(0)
        val syncTransport = FakeWifiNetworkTransport(
            onRequest = { _, _, _, onUnavailable ->
                onUnavailable()
                val unregister: () -> Unit = { syncUnregisterCalls.incrementAndGet() }
                unregister
            }
        )
        assertNull(WifiNetworkBinder(syncTransport).acquire(OkHttpClient(), timeoutMs = 5_000L))
        assertEquals(1, syncUnregisterCalls.get())

        val asyncUnregisterCalls = AtomicInteger(0)
        val capturedUnavailable = AtomicReference<(() -> Unit)?>(null)
        val asyncTransport = FakeWifiNetworkTransport(
            onRequest = { _, _, _, onUnavailable ->
                capturedUnavailable.set(onUnavailable)
                val unregister: () -> Unit = { asyncUnregisterCalls.incrementAndGet() }
                unregister
            }
        )
        val deferred = async {
            WifiNetworkBinder(asyncTransport).acquire(OkHttpClient(), timeoutMs = 5_000L)
        }
        testScheduler.runCurrent()
        assertNotNull(capturedUnavailable.get())
        capturedUnavailable.get()!!.invoke()

        assertNull(deferred.await())
        assertEquals(1, asyncUnregisterCalls.get())
    }

    @Test
    fun `returns null and unregisters callback on timeout`() = runTest {
        val unregisterCalls = AtomicInteger(0)
        val capturedAvailable = AtomicReference<((WifiNetworkHandle) -> Unit)?>(null)
        val transport = FakeWifiNetworkTransport(
            onRequest = { _, _, onAvailable, _ ->
                capturedAvailable.set(onAvailable)
                val unregister: () -> Unit = { unregisterCalls.incrementAndGet() }
                unregister
            }
        )
        val binder = WifiNetworkBinder(transport)

        val lease = binder.acquire(OkHttpClient(), timeoutMs = 250L, requireValidated = false)
        assertNull(lease)
        assertEquals(1, unregisterCalls.get())

        // Late callback arriving after timeout must not leak or throw.
        capturedAvailable.get()!!.invoke(FakeWifiNetworkHandle())
        assertEquals(1, unregisterCalls.get())
    }

    @Test
    fun `cancelling acquire unregisters callback cleanly`() = runTest {
        val unregisterCalls = AtomicInteger(0)
        val started = AtomicBoolean(false)
        val transport = FakeWifiNetworkTransport(
            onRequest = { _, _, _, _ ->
                started.set(true)
                val unregister: () -> Unit = { unregisterCalls.incrementAndGet() }
                unregister
            }
        )
        val binder = WifiNetworkBinder(transport)

        val job = async {
            binder.acquire(OkHttpClient(), timeoutMs = 10_000L)
        }
        testScheduler.runCurrent()
        assertTrue(started.get())

        job.cancel()
        delay(10)
        assertEquals(1, unregisterCalls.get())
    }

    @Test
    fun `acquireLocalWifiIpv4 requests wifi even when active and releases lease idempotently`() = runTest {
        val wifiIp = InetAddress.getByName("192.168.1.42") as Inet4Address
        val unregisterCalls = AtomicInteger(0)
        val transport = FakeWifiNetworkTransport(
            activeSatisfied = true,
            onRequestLocalIpv4 = { _, onIpv4Available, _ ->
                onIpv4Available(wifiIp)
                onIpv4Available(InetAddress.getByName("192.168.1.99") as Inet4Address)
                val unregister: () -> Unit = { unregisterCalls.incrementAndGet() }
                unregister
            }
        )
        val binder = WifiNetworkBinder(transport)

        val lease = binder.acquireLocalWifiIpv4(timeoutMs = 15_000L)
        assertNotNull(lease)
        lease!!
        assertEquals(wifiIp, lease.address)
        assertEquals(1, transport.localIpv4RequestCalls.get())
        assertEquals(0, transport.activeChecks.get())
        assertFalse(lease.isReleased)

        lease.release()
        lease.close()
        assertTrue(lease.isReleased)
        assertEquals(1, unregisterCalls.get())
    }

    @Test
    fun `acquireLocalWifiIpv4 returns null and unregisters on timeout or cancel`() = runTest {
        val timeoutUnregister = AtomicInteger(0)
        val timeoutTransport = FakeWifiNetworkTransport(
            onRequestLocalIpv4 = { _, _, _ ->
                val unregister: () -> Unit = { timeoutUnregister.incrementAndGet() }
                unregister
            }
        )
        assertNull(WifiNetworkBinder(timeoutTransport).acquireLocalWifiIpv4(timeoutMs = 200L))
        assertEquals(1, timeoutUnregister.get())

        val cancelUnregister = AtomicInteger(0)
        val cancelTransport = FakeWifiNetworkTransport(
            onRequestLocalIpv4 = { _, _, _ ->
                val unregister: () -> Unit = { cancelUnregister.incrementAndGet() }
                unregister
            }
        )
        val job = async { WifiNetworkBinder(cancelTransport).acquireLocalWifiIpv4(timeoutMs = 15_000L) }
        testScheduler.runCurrent()
        job.cancel()
        delay(10)
        assertEquals(1, cancelUnregister.get())
    }
}
