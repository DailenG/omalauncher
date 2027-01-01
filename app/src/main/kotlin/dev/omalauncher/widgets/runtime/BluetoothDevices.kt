package dev.omalauncher.widgets.runtime

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
 * isConnected are system APIs that reflection reaches with only the Bluetooth connect permission. The profiles a
 * device is connected on come from the profile proxies' connectedDevices.
 */
class BluetoothDevices(
    private val context: Context,
) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Android made Bluetooth connect a runtime permission in 12; before it, an install-time one. */
    val granted: Boolean
        get() = Build.VERSION.SDK_INT < 31 || context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)

    val enabled: Boolean get() = adapter?.isEnabled == true

    val present: Boolean get() = adapter != null

    @SuppressLint("MissingPermission")
    fun answer(): Value {
        if (!granted) return Lst(emptyList())
        if (!enabled) return Lst(emptyList())
        val bonded = adapter?.bondedDevices ?: return Lst(emptyList())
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
                val name = (if (Build.VERSION.SDK_INT >= 30) d.alias else null) ?: d.name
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
        // Android 13+ can take a LE Audio proxy request on a phone without LE Audio and never connect it.
        val wanted =
            PROFILE_ORDER.filter {
                it != BluetoothProfile.LE_AUDIO ||
                    (Build.VERSION.SDK_INT >= 33 && runCatching { a.isLeAudioSupported == BluetoothStatusCodes.FEATURE_SUPPORTED }.getOrDefault(false))
            }
        val proxies = ConcurrentHashMap<Int, BluetoothProfile>()
        val latch = CountDownLatch(wanted.size)
        var done = false
        val listener =
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    val late =
                        synchronized(proxies) {
                            if (done) true else { proxies[profile] = proxy; false }
                        }
                    if (late) runCatching { a.closeProfileProxy(profile, proxy) } else latch.countDown()
                }

                override fun onServiceDisconnected(profile: Int) {}
            }
        for (p in wanted) {
            val asked = runCatching { a.getProfileProxy(context, listener, p) }.getOrDefault(false)
            if (!asked) latch.countDown()
        }
        latch.await(PROXY_MS, TimeUnit.MILLISECONDS)
        return synchronized(proxies) {
            done = true
            proxies.entries.sortedBy { it.key }.map { (p, proxy) -> p to proxy }
        }
    }

    /** Android exposes getBatteryLevel only as a system API, the same in every release since 8.1. */
    private fun battery(device: BluetoothDevice): Int? =
        batteryLevel?.let { method ->
            runCatching { method.invoke(device) as Int }.getOrNull()?.takeIf { it in 0..100 }
        }

    /** Android's isConnected is hidden; without it, only the profiles say whether a device is connected. */
    private fun connectedNow(device: BluetoothDevice): Boolean =
        isConnected?.let { method -> runCatching { method.invoke(device) as Boolean }.getOrDefault(false) } == true

    @SuppressLint("MissingPermission")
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
            compareBy<Value>(
                { (it as Obj).fields["connected"] != bool(true) },
                { ((it as Obj).fields["name"] as? Str) == null },
                { ((it as Obj).fields["name"] as? Str)?.v?.lowercase() ?: "" },
                { ((it as Obj).fields["address"] as Str).v },
            )

        private const val TAG = "bluetooth"
        private const val PROXY_MS = 2_000L

        private const val HID_HOST = 4

        /** Android's profile constants are compile-time ints, so a phone without one just refuses the proxy. */
        private val PROFILE_ORDER = listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET, HID_HOST, BluetoothProfile.HEARING_AID, BluetoothProfile.LE_AUDIO)

        private val PROFILE_NAMES = mapOf(BluetoothProfile.A2DP to "a2dp", BluetoothProfile.HEADSET to "headset", HID_HOST to "hid", BluetoothProfile.HEARING_AID to "hearingAid", BluetoothProfile.LE_AUDIO to "leAudio")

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
