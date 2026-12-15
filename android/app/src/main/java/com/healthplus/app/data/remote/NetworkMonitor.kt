package com.healthplus.app.data.remote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the phone has a connection. Uses the connectivity broadcast because NetworkCallback needs API 21
 * and the app supports 19. Screens re-fetch when this turns true after a failure.
 */
@Singleton
class NetworkMonitor @Inject constructor(@ApplicationContext private val context: Context) {

    @Suppress("DEPRECATION")
    val online: Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun current() = cm.activeNetworkInfo?.isConnected == true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                trySend(current())
            }
        }
        trySend(current())
        context.registerReceiver(receiver, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION))
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged().conflate()
}
