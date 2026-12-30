package io.github.wristtunes.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Simplified active network transport classification used by diagnostics, data usage
 * attribution, and OTA update transport labels.
 */
enum class NetworkTransport(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("LTE"),
    BLUETOOTH("BT"),
    OFFLINE("Offline"),
    OTHER("Other");

    companion object {
        fun fromCapabilities(
            hasNetwork: Boolean,
            hasWifi: Boolean,
            hasCellular: Boolean,
            hasBluetooth: Boolean
        ): NetworkTransport = when {
            !hasNetwork -> OFFLINE
            hasWifi -> WIFI
            hasCellular -> CELLULAR
            hasBluetooth -> BLUETOOTH
            else -> OTHER
        }

        fun fromNetworkCapabilities(caps: NetworkCapabilities?): NetworkTransport {
            if (caps == null) return OFFLINE
            return fromCapabilities(
                hasNetwork = true,
                hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                hasBluetooth = caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)
            )
        }

        fun current(context: Context): NetworkTransport = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching OFFLINE
            val active = cm.activeNetwork ?: return@runCatching OFFLINE
            fromNetworkCapabilities(cm.getNetworkCapabilities(active))
        }.getOrDefault(OFFLINE)
    }
}
