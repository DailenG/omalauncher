package dev.omalauncher.overlay

import android.Manifest
import android.content.Context
import java.io.File
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import dev.omalauncher.ChatHeadService
import dev.omalauncher.system.declares
import dev.omalauncher.wayland.XdgToplevel

class ChatHeadController(
    private val context: Context,
    private val launchApp: (String) -> Unit,
    private val ensureLinuxStarted: () -> Unit,
    private val isLinuxRunning: () -> Boolean,
    private val openSettingsPage: () -> Unit,
    val rootfs: () -> File,
) {
    val store = ChatHeadStore(context)
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean
        get() = context.declares(Manifest.permission.SYSTEM_ALERT_WINDOW)

    val hasPermission: Boolean
        get() = available && Settings.canDrawOverlays(context)

    var enabled by mutableStateOf(store.enabled)
        private set

    var running by mutableStateOf(false)
        internal set

    var expanded by mutableStateOf(false)
        internal set

    var pinnedApp by mutableStateOf(store.pinnedApp)
        private set

    var pinnedCommand by mutableStateOf(store.pinnedCommand)
        private set

    var bots by mutableStateOf(store.bots)
        private set

    @Volatile
    private var suppressUntilUptimeMs = 0L

    @Volatile
    private var suppressQuery: String? = null

    internal var serviceHooks: ServiceHooks? = null

    interface ServiceHooks {
        fun expand()
        fun collapse()
        fun pulse()
        fun onWindowListChanged()

        fun refreshAppearance()
    }

    fun enable(): Boolean {
        if (!available) return false
        if (!hasPermission) return false
        store.enabled = true
        enabled = true
        ensureLinuxStarted()
        startService()
        return true
    }

    fun disable() {
        store.enabled = false
        enabled = false
        expanded = false
        stopService()
    }

    fun startIfEnabled() {
        if (!available || !store.enabled || !hasPermission) return
        enabled = true
        startService()
    }

    fun openOverlayPermissionSettings() {
        val intent =
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:${context.packageName}".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { Log.w(TAG, "cannot open overlay settings", it) }
    }

    fun openSettings() = openSettingsPage()

    fun expand() {
        main.post {
            if (!running) {
                if (!enable()) return@post
                main.postDelayed({ serviceHooks?.expand() }, 250L)
            } else {
                serviceHooks?.expand()
            }
        }
    }

    fun collapse() {
        main.post { serviceHooks?.collapse() }
    }

    fun pulse() {
        if (!running) return
        main.post { serviceHooks?.pulse() }
    }

    fun setPinned(
        appMatch: String,
        command: String? = null,
    ) {
        store.pinnedApp = appMatch
        pinnedApp = store.pinnedApp
        if (!command.isNullOrBlank()) {
            store.pinnedCommand = command
            pinnedCommand = store.pinnedCommand
        }
        main.post { serviceHooks?.onWindowListChanged() }
        refreshAppearance()
    }

    fun refreshAppearance() {
        main.post { serviceHooks?.refreshAppearance() }
    }

    fun addBot(
        name: String,
        id: String,
    ): Boolean {
        val cleanId = id.trim()
        if (ChatHeadStore.buildBotUri(cleanId) == null) return false
        val cleanName = name.trim().ifEmpty { cleanId }
        val updated = bots.filterNot { it.id == cleanId } + BotEntry(name = cleanName, id = cleanId)
        store.bots = updated
        bots = store.bots
        return true
    }

    fun removeBot(id: String): Boolean {
        val cleanId = id.trim()
        val updated = bots.filterNot { it.id == cleanId }
        if (updated.size == bots.size) return false
        store.bots = updated
        bots = store.bots
        return true
    }

    fun clearBots() {
        store.bots = emptyList()
        bots = emptyList()
    }

    fun launchPinnedApp() {
        if (!isLinuxRunning()) {
            ensureLinuxStarted()
            return
        }
        markSuppress(pinnedApp)
        launchApp(pinnedCommand)
    }

    fun launchBot(bot: BotEntry): Boolean {
        val cmd = ChatHeadStore.buildBotLaunchCommand(bot.id) ?: return false
        if (!isLinuxRunning()) ensureLinuxStarted()
        markSuppress(ChatHeadStore.DEFAULT_PINNED_APP)
        launchApp(cmd)
        expand()
        return true
    }

    fun onWindowCreated(window: XdgToplevel) {
        if (!running) return
        main.post { serviceHooks?.onWindowListChanged() }
    }

    fun shouldSuppressFullActivity(window: XdgToplevel?): Boolean {
        if (window == null || !running) return false
        val activePanelMatch = expanded && ChatHeadStore.matchesWindow(window.appId, window.title, pinnedApp)
        if (activePanelMatch) return true
        val query = suppressQuery ?: return false
        if (SystemClock.uptimeMillis() > suppressUntilUptimeMs) {
            suppressQuery = null
            return false
        }
        return ChatHeadStore.matchesWindow(window.appId, window.title, query)
    }

    private fun markSuppress(query: String) {
        suppressQuery = query
        suppressUntilUptimeMs = SystemClock.uptimeMillis() + SUPPRESS_WINDOW_MS
    }

    private fun startService() {
        val intent = Intent(context, ChatHeadService::class.java).setAction(ChatHeadService.ACTION_START)
        runCatching { context.startForegroundService(intent) }.onFailure { Log.w(TAG, "cannot start ChatHeadService", it) }
    }

    private fun stopService() {
        val intent = Intent(context, ChatHeadService::class.java)
        runCatching { context.stopService(intent) }.onFailure { Log.w(TAG, "cannot stop ChatHeadService", it) }
    }

    companion object {
        private const val TAG = "chat-head"
        private const val SUPPRESS_WINDOW_MS = 10_000L
    }
}
