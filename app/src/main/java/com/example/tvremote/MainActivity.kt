package com.example.tvremote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class Tv(val name: String, val host: String, val port: Int)

class MainActivity : ComponentActivity() {
    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private val tvs = mutableStateListOf<Tv>()
    private var status by mutableStateOf("Поиск телевизоров...")
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize().padding(24.dp)) {
                    Text("ТВ-пульт", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(status)
                    Spacer(Modifier.height(16.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(tvs) { tv ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(tv.name)
                                    Text("${tv.host}:${tv.port}")
                                }
                            }
                        }
                    }
                }
            }
        }
        startDiscovery()
    }

    private fun nextResolve() {
        if (resolving) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = true
        nsd?.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, code: Int) {
                resolving = false
                runOnUiThread { nextResolve() }
            }
            override fun onServiceResolved(s: NsdServiceInfo) {
                val host = s.host?.hostAddress ?: ""
                runOnUiThread {
                    if (host.isNotEmpty() && tvs.none { it.host == host }) {
                        tvs.add(Tv(s.serviceName, host, s.port))
                    }
                    status = "Найдено: ${tvs.size}"
                    resolving = false
                    nextResolve()
                }
            }
        })
    }

    private fun startDiscovery() {
        nsd = getSystemService(Context.NSD_SERVICE) as NsdManager
        listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(s: NsdServiceInfo) {
                runOnUiThread { queue.addLast(s); nextResolve() }
            }
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runOnUiThread { status = "Ошибка поиска: $errorCode" }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        nsd?.discoverServices("_androidtvremote2._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { listener?.let { nsd?.stopServiceDiscovery(it) } } catch (e: Exception) {}
    }
}
