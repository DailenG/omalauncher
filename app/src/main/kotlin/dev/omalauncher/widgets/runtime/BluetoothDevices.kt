package dev.omalauncher.widgets.runtime

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.util.Log
import dev.omalauncher.system.hasPermission
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool

/**
 * Android has no public API for another device's Bluetooth battery or connection state: getBatteryLevel and
 * isConnected are system APIs that reflection reaches with only the Bluetooth connect permission; getBatteryLevel
 * the same way Volume.kt reads it for the audio devices. The profiles a device is connected on come from the
 * profile proxies' connectedDevices.
 */
class BluetoothDevices(
    private val context: Context,
) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Android made Bluetooth connect a runtime permission in 12; before it, an install-time one. */
    val granted: Boolean
        get() = Build.VERSION.SDK_INT < 31 || context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)

    val enabled: Boolean get() = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun answer(): Value {
        if (!granted) return Lst(emptyList())
        if (!enabled) return Lst(emptyList())
        val bonded = adapter?.bondedDevices?.sortedBy { it.address } ?: return Lst(emptyList())
        // Read while the proxies are still open; a closed proxy answers nothing.
        val proxies = profiles()
        val online =
            try {
                proxies.mapNotNull { (profile, proxy) ->
                    runCatching { proxy.connectedDevices }.getOrNull()?.mapNotNull { it.address }?.toSet()?.let { profile to it }
                }.toMap()
            } finally {
                for ((p, proxy) in proxies) runCatching { adapter?.closeProfileProxy(p, proxy) }
            }
        return Lst(
            bonded.map { d ->
                val name = d.name
                val address = d.address
                val profilesOn = online.filterValues { address in it }.keys
                val connected = profilesOn.isNotEmpty() || connectedNow(d)
                Obj(
                    mapOf(
                        "name" to (name?.takeIf { it.isNotBlank() }?.let(::Str) ?: Null),
                        "address" to Str(address),
                        "type" to Str(type(d)),
                        "bondState" to Str(bondState(d.bondState)),
                        "connected" to bool(connected),
                        "profiles" to Lst(PROFILE_ORDER.filter { it in profilesOn }.map { Str(PROFILE_NAMES.getValue(it)) }),
                        "battery" to (battery(d)?.let { Num(it.toDouble()) } ?: Null),
                    ),
                )
            }.sortedWith(compare)
        )
    }

    @SuppressLint("MissingPermission")
    private fun profiles(): List<Pair<Int, BluetoothProfile>> {
        val a = adapter ?: return emptyList()
        val proxies = java.util.concurrent.ConcurrentHashMap<Int, BluetoothProfile>()
        val latch = java.util.concurrent.CountDownLatch(PROFILE_ORDER.size)
        val listener =
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    proxies[profile] = proxy
                    latch.countDown()
                }

                override fun onServiceDisconnected(profile: Int) {}
            }
        for (p in PROFILE_ORDER) {
            val asked = runCatching { a.getProfileProxy(context, listener, p) }.getOrDefault(false)
            if (!asked) latch.countDown()
        }
        latch.await(PROXY_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        return proxies.entries.sortedBy { it.key }.map { (p, proxy) -> p to proxy }
    }

    /** Android exposes getBatteryLevel only as a system API, the same in every release since 8.1. */
    private fun battery(device: BluetoothDevice): Int? =
        batteryLevel?.let { method ->
            runCatching { method.invoke(device) as Int }.getOrNull()?.takeIf { it in 0..100 }
        }

    /** Android's isConnected is hidden; without it, unknown rather than not connected. */
    private fun connectedNow(device: BluetoothDevice): Boolean =
        isConnected?.let { method -> runCatching { method.invoke(device) as Boolean }.getOrDefault(false) } == true

    private fun type(device: BluetoothDevice) =
        when (device.type) {
            BluetoothDevice.DEVICE_TYPE_CLASSIC -> "classic"
            BluetoothDevice.DEVICE_TYPE_LE -> "le"
            BluetoothDevice.DEVICE_TYPE_DUAL -> "dual"
            else -> "unknown"
        }

    private fun bondState(state: Int) =
        when (state) {
            BluetoothDevice.BOND_BONDED -> "bonded"
            BluetoothDevice.BOND_BONDING -> "bonding"
            BluetoothDevice.BOND_NONE -> "none"
            else -> "unknown"
        }

    companion object {
        val compare =
            compareBy<Value>({ (it as Obj).fields["connected"] != bool(true) }, { (it.fields["name"] as? Str)?.v ?: "" }, { (it.fields["address"] as Str).v })

        private const val TAG = "bluetooth"
        private const val PROXY_MS = 2_000L

        /** Android's profile constants are compile-time ints, so a phone without one just refuses the proxy. */
        private val PROFILE_ORDER = listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.HID_HOST, BluetoothProfile.HEARING_AID, BluetoothProfile.LE_AUDIO)

        private val PROFILE_NAMES = mapOf(BluetoothProfile.A2DP to "a2dp", BluetoothProfile.HEADSET to "headset", BluetoothProfile.HID_DEVICE to "hid", BluetoothProfile.HEARING_AID to "hearing aid", BluetoothProfile.LE_AUDIO to "le audio")

        private val isConnected by lazy {
            runCatching { BluetoothDevice::class.java.getMethod("isConnected") }
                .onFailure { Log.w(TAG, "no isConnected: ${it.message}") }
                .getOrNull()
        }

        private val batteryLevel by lazy {
            runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel") }
                .onFailure { Log.w(TAG, "no getBatteryLevel: ${it.message}") }
                .getOrNull()
        }
    }
}
