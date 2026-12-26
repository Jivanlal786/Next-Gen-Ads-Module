package com.pridefulapps.ads.core

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Lets a user without internet carry on at once instead of watching a loading dialog. */
internal class Network(private val context: Context, private val errors: AdsErrors) {

    private var isCheckable = true

    // ACCESS_NETWORK_STATE comes with Google's SDKs. An app that removes it just loses this shortcut.
    @SuppressLint("MissingPermission")
    fun isOnline(): Boolean {
        if (!isCheckable) return true
        val isOnline = errors.guard("Network check") {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager.getNetworkCapabilities(manager.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false
        }
        isCheckable = isOnline != null
        return isOnline ?: true
    }
}
