package dev.omalauncher.linux

import android.util.Log
import java.io.File
import kotlin.concurrent.thread

object GuestAutostart {
    const val GUEST_DIR = "/root/.config/omalauncher/autostart"
    private const val TAG = "autostart"

    data class Entry(
        val name: String,
        val command: String,
    )

    fun entries(dir: File): List<Entry> =
        dir.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { file ->
            when {
                !file.isFile || file.name.startsWith(".") -> null
                file.name.endsWith(".desktop") -> desktop(file)
                file.canExecute() -> Entry(file.name, shellQuote("$GUEST_DIR/${file.name}"))
                else -> null
            }
        }

    private fun desktop(file: File): Entry? {
        val lines = runCatching { file.readLines() }.getOrNull() ?: return null
        val group = lines.dropWhile { it.trim() != "[Desktop Entry]" }.drop(1).takeWhile { !it.trim().startsWith("[") }
        if (group.isEmpty() && lines.none { it.trim() == "[Desktop Entry]" }) return null
        fun value(key: String) = group.firstOrNull { it.substringBefore('=').trim() == key }?.substringAfter('=')?.trim()
        if (value("Hidden").equals("true", ignoreCase = true)) return null
        if (value("Type")?.let { it != "Application" } == true) return null
        val exec = value("Exec")?.takeIf { it.isNotEmpty() } ?: return null
        return stripFieldCodes(exec).takeIf { it.isNotBlank() }?.let { Entry(file.name, it) }
    }

    fun stripFieldCodes(exec: String): String =
        exec
            .replace(Regex("""(^|\s)%[fFuUdDnNickvm](?=\s|$)"""), "$1")
            .replace("%%", "%")
            .replace(Regex("""\s+"""), " ")
            .trim()

    fun launch(
        proot: Proot,
        stillRunning: () -> Boolean,
    ) {
        val entries = entries(File(proot.home, ".config/omalauncher/autostart"))
        if (entries.isEmpty()) return
        for (entry in entries) {
            thread(name = "guest-autostart-${entry.name}", isDaemon = true) {
                if (!stillRunning()) return@thread
                Log.i(TAG, "starting ${entry.name}")
                var lines = 0
                val code =
                    runCatching {
                        proot.run(entry.command, keepChildren = true) { lines++ }
                    }.getOrElse {
                        Log.w(TAG, "can't start ${entry.name}", it)
                        -1
                    }
                Log.i(TAG, "exited $code: ${entry.name}, $lines lines of output")
            }
        }
    }
}
