package dev.omalauncher.linux

import dev.omalauncher.overlay.ChatHeadCommands
import dev.omalauncher.overlay.ChatHeadController
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.runtime.Aap
import dev.omalauncher.widgets.runtime.AirPods
import dev.omalauncher.widgets.runtime.BluetoothDevices
import dev.omalauncher.widgets.runtime.StepCounter
import dev.omalauncher.widgets.runtime.Surroundings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class LauncherCommands(
    private val steps: StepCounter,
    private val airpods: () -> AirPods,
    private val bluetooth: () -> BluetoothDevices,
    private val history: HistoryCommands,
    private val surroundings: () -> Surroundings,
    private val link: () -> ComputerLink,
    private val deviceSync: () -> DeviceSync,
    private val chatHead: () -> ChatHeadController,
) {
    val all: Map<String, PhoneCommand> =
        linkedMapOf(
            "environment" to { _ -> environment() },
            "steps" to { _ -> steps() },
            "airpods" to { args -> airpods(args.getOrNull(0)?.takeIf { it.isNotEmpty() }, args.getOrNull(1)) },
            "bluetooth" to { args -> bluetooth(args.getOrNull(0)?.takeIf { it.isNotEmpty() }) },
            "calls" to { args -> history.calls(args) },
            "sms" to { args -> history.sms(args) },
            "link" to { args -> link().handle(args, deviceSync()) },
            "devices" to { args -> link().devices(args, deviceSync()) },
            "chathead" to { args -> ChatHeadCommands(chatHead()).handle(args) },
        )

    private suspend fun environment(): PhoneAnswer {
        val v = withTimeoutOrNull(ENVIRONMENT_MS) { surroundings().updates().first() } ?: return PhoneAnswer.Error("the sensors didn't answer")
        if ((v as Obj).fields.values.all { it == Null }) return PhoneAnswer.Error("this phone has no air pressure, light, temperature or humidity sensor")
        return PhoneAnswer.Ok(v)
    }

    private fun steps(): PhoneAnswer {
        steps.recheck()
        val v = steps.now() as Obj
        return when {
            v.fields["available"] != bool(true) -> PhoneAnswer.Error("no step counter: this phone has none, or this is the launcher from Google Play")
            v.fields["granted"] != bool(true) -> PhoneAnswer.Denied(NOT_ALLOWED.format("physical activity"))
            v.fields["since"] == Null -> PhoneAnswer.Error("no steps counted yet; the launcher counts from when it was allowed")
            else -> PhoneAnswer.Ok(v.without("granted", "available"))
        }
    }

    private suspend fun airpods(
        word: String?,
        arg: String?,
    ): PhoneAnswer {
        if (word != null && word !in CONTROLS) return PhoneAnswer.Usage("airpods: one of ${CONTROLS.joinToString(", ")}")
        val pods = airpods()
        pods.recheck()
        if (!pods.supported) return PhoneAnswer.Error("this phone can't link to AirPods (Android 16 QPR3 or later)")
        if (!pods.granted) return PhoneAnswer.Denied(NOT_ALLOWED.format("Bluetooth"))
        if (!pods.enabled) return PhoneAnswer.Error("Bluetooth is off")
        val updates = pods.updates()
        val v = updates.settle(AIRPODS_MS) { it.flag("connected") && (it.has("left") || it.has("right") || it.has("headset")) }
        if (v == null || !v.flag("connected")) return PhoneAnswer.Error("no AirPods connected")
        if (word == null) return PhoneAnswer.Ok(v.without("supported", "granted"))
        pods.control(word, arg?.takeIf { it.isNotEmpty() }?.let(::argument))
        // A listening mode comes back from the AirPods; the other settings stand as sent at once.
        val after = updates.settle(CONTROL_MS) { it != v } ?: v
        return PhoneAnswer.Ok(after.without("supported", "granted"))
    }

    private suspend fun bluetooth(only: String?): PhoneAnswer {
        if (only != null && only != CONNECTED) return PhoneAnswer.Usage("bluetooth: nothing, or connected")
        val d = bluetooth()
        if (!d.granted) return PhoneAnswer.Denied(NOT_ALLOWED.format("Bluetooth"))
        if (!d.present) return PhoneAnswer.Error("this phone has no Bluetooth")
        if (!d.enabled) return PhoneAnswer.Error("Bluetooth is off")
        val v = withContext(Dispatchers.IO) { d.answer() }
        if (only == CONNECTED) {
            val connected = (v as Lst).items.filter { it.flag("connected") }
            return PhoneAnswer.Ok(Lst(connected))
        }
        return PhoneAnswer.Ok(v)
    }

    companion object {
        val UNLISTED = setOf("link")

        private const val AIRPODS_MS = 12_000L
        private const val CONTROL_MS = 2_000L
        private const val ENVIRONMENT_MS = 3_000L
        private const val CONNECTED = "connected"
        private val CONTROLS = Aap.MODES + listOf("next", "conversation", "oneBud", "earDetection", "adaptiveLevel")

        private fun argument(text: String): Value =
            when (text) {
                "on" -> bool(true)
                "off" -> bool(false)
                else -> Json.parseOrText(text)
            }
    }
}
