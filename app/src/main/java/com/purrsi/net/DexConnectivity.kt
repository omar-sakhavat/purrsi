package com.purrsi.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.purrsi.diag.DexDiagLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * v13.14 — is the phone online at all?
 *
 * Used to go straight to the on-phone answers when there is no network, instead of waiting for several network
 * timeouts first. Deliberately optimistic: a network that exists but is not "validated" (some mobile networks in
 * the region block Google's connectivity check) still counts as online — only "no usable network" is offline.
 */
object DexConnectivity {
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online

    @Volatile private var registered = false

    /** Pure rule (unit-tested): a network with the INTERNET capability is usable. */
    fun isUsable(hasNetwork: Boolean, hasInternetCapability: Boolean): Boolean = hasNetwork && hasInternetCapability

    fun init(context: Context) {
        if (registered) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        synchronized(this) {
            if (registered) return
            registered = true
        }
        _online.value = check(cm)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = update(cm)
                override fun onLost(network: Network) = update(cm)
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = update(cm)
            })
        }.onFailure { DexDiagLog.record("NET", "network callback failed: ${it.javaClass.simpleName}") }
    }

    private fun update(cm: ConnectivityManager) {
        val now = check(cm)
        if (now != _online.value) {
            _online.value = now
            DexDiagLog.record("NET", if (now) "online" else "OFFLINE")
        }
    }

    private fun check(cm: ConnectivityManager): Boolean = runCatching {
        val n = cm.activeNetwork
        val caps = n?.let { cm.getNetworkCapabilities(it) }
        isUsable(n != null, caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
    }.getOrDefault(true)

    /** Current state (registers the listener on first use). Unknown → online, so nothing is ever blocked by mistake. */
    fun isOnline(context: Context): Boolean {
        init(context)
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return check(cm).also { _online.value = it }
    }
}
