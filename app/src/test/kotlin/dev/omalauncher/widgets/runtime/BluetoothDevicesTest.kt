package dev.omalauncher.widgets.runtime

import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.bool
import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothDevicesTest {
    private fun device(
        name: String?,
        address: String,
        connected: Boolean,
        battery: Int? = null,
    ) = Obj(
        mapOf(
            "name" to (name?.let(::Str) ?: Null),
            "address" to Str(address),
            "type" to Str("classic"),
            "bondState" to Str("bonded"),
            "connected" to bool(connected),
            "profiles" to Lst(emptyList()),
            "battery" to (battery?.let { Num(it.toDouble()) } ?: Null),
        ),
    )

    @Test fun connectedFirstThenByName() {
        val sorted =
            listOf(
                device("Zebra", "AA:BB:CC:DD:EE:01", connected = false),
                device("watch", "AA:BB:CC:DD:EE:02", connected = true),
                device("AirPods", "AA:BB:CC:DD:EE:03", connected = false),
                device(null, "AA:BB:CC:DD:EE:04", connected = true),
            ).sortedWith(BluetoothDevices.compare)
        assertEquals(
            listOf(null, "watch", "AirPods", "Zebra"),
            sorted.map { (it.fields["name"] as? Str)?.v },
        )
        assertEquals(
            listOf(true, true, false, false),
            sorted.map { it.fields["connected"] == bool(true) },
        )
    }

    @Test fun sameNameGoesByAddress() {
        val sorted =
            listOf(
                device("Earbuds", "AA:BB:CC:DD:EE:02", connected = false),
                device("Earbuds", "AA:BB:CC:DD:EE:01", connected = false),
            ).sortedWith(BluetoothDevices.compare)
        assertEquals("AA:BB:CC:DD:EE:01", (sorted[0].fields["address"] as Str).v)
    }
}
