package dev.omalauncher.overlay

class ManualLaunch(
    val keys: Set<String>,
    val atMs: Long,
)

object BackgroundWindows {
    const val MANUAL_LAUNCH_WINDOW_MS = 20_000L

    fun normalize(value: String): String = value.filter { it.isLetterOrDigit() }.lowercase()

    fun commandKeys(command: String): Set<String> {
        val keys = LinkedHashSet<String>()
        for (token in command.split(Regex("[\\s'\"]+"))) {
            val base = token.substringAfterLast('/')
            val key = normalize(base)
            if (key.isNotEmpty()) keys += key
        }
        return keys
    }

    fun autostartKeys(
        name: String,
        command: String,
    ): Set<String> = commandKeys(command) + normalize(name).let { if (it.isEmpty()) emptySet() else setOf(it) }

    fun windowKeys(
        appId: String,
        title: String,
    ): Set<String> = setOf(normalize(appId), normalize(title)).filter { it.length >= 3 }.toSet()

    fun keysMatch(
        windowKeys: Set<String>,
        launchKeys: Set<String>,
    ): Boolean = windowKeys.any { w -> launchKeys.any { l -> l == w || l.startsWith(w) || w.startsWith(l) && l.length >= 3 } }

    fun matchesPinned(
        appId: String,
        title: String,
        pinnedApp: String,
        pinnedCommand: String,
    ): Boolean {
        if (ChatHeadStore.matchesWindow(appId, title, pinnedApp)) return true
        return keysMatch(windowKeys(appId, title), commandKeys(pinnedCommand))
    }

    fun matchesAutostart(
        appId: String,
        title: String,
        autostart: List<Set<String>>,
    ): Boolean {
        val keys = windowKeys(appId, title)
        return autostart.any { keysMatch(keys, it) }
    }

    fun manualLaunchPending(
        appId: String,
        title: String,
        launches: List<ManualLaunch>,
        nowMs: Long,
    ): Boolean {
        val keys = windowKeys(appId, title)
        return launches.any { nowMs - it.atMs in 0..MANUAL_LAUNCH_WINDOW_MS && (keysMatch(keys, it.keys) || it.keys.any { k -> ChatHeadStore.matchesWindow(appId, title, k) }) }
    }

    fun suppressAutoOpen(
        chatHeadEnabled: Boolean,
        pinnedMatch: Boolean,
        autostartMatch: Boolean,
        manualLaunch: Boolean,
    ): Boolean {
        if (manualLaunch) return false
        return (chatHeadEnabled && pinnedMatch) || autostartMatch
    }
}
