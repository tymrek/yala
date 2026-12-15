// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ssh

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Observes Android's active VPN transport (`NetworkCapabilities.TRANSPORT_VPN`, e.g. WireGuard).
 */
class VpnMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun isVpnActive(): Boolean {
        return cm.allNetworks.any { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }

    fun observeVpnActive(): Flow<Boolean> = callbackFlow {
        trySend(isVpnActive())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isVpnActive())
            }

            override fun onLost(network: Network) {
                trySend(isVpnActive())
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(isVpnActive())
            }
        }
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(req, callback) }
        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    fun openWireGuardApp(): Boolean {
        val intent = appContext.packageManager.getLaunchIntentForPackage(WIREGUARD_PACKAGE)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        return true
    }

    companion object {
        const val WIREGUARD_PACKAGE = "com.wireguard.android"
    }
}
