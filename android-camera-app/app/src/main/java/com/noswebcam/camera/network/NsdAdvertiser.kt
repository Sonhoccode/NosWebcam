package com.noswebcam.camera.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.noswebcam.camera.diagnostics.DebugLogStore

class NsdAdvertiser(
    private val context: Context,
    private val onStateChanged: (Boolean) -> Unit = {}
) {
    private var nsdManager: NsdManager? = null
    private var listener: NsdManager.RegistrationListener? = null

    fun register(apiPort: Int = 28481) {
        unregister()
        runCatching {
            val mgr = context.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply {
                serviceName = "NosWebcam-${Build.MODEL.replace(" ", "-")}"
                serviceType = SERVICE_TYPE
                port = apiPort
            }
            val regListener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    DebugLogStore.log("INFO", "NSD registered: ${serviceInfo.serviceName} ($SERVICE_TYPE :$apiPort)")
                    onStateChanged(true)
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    DebugLogStore.log("WARN", "NSD registration failed: code=$errorCode")
                    onStateChanged(false)
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                    onStateChanged(false)
                }

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    onStateChanged(false)
                }
            }
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener)
            nsdManager = mgr
            listener = regListener
        }.onFailure { err ->
            DebugLogStore.log("WARN", "NSD unavailable: ${err.message}")
            onStateChanged(false)
        }
    }

    fun unregister() {
        val mgr = nsdManager
        val l = listener
        nsdManager = null
        listener = null
        if (mgr != null && l != null) {
            runCatching { mgr.unregisterService(l) }
        }
        onStateChanged(false)
    }

    companion object {
        const val SERVICE_TYPE = "_pcwebcam._tcp."
    }
}
