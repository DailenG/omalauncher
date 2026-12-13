package dev.omalauncher

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.applySystemBars
import dev.omalauncher.ui.LauncherRoot
import dev.omalauncher.ui.LauncherState
import dev.omalauncher.ui.PromptRequest
import dev.omalauncher.screensaver.ScreensaverPolicy
import dev.omalauncher.screensaver.pluggedIn
import dev.omalauncher.screensaver.screenOffMillis
import dev.omalauncher.theme.Style
import dev.omalauncher.widgets.market.Share

/** The home screen: widgets, pinned apps and the drawer; Linux windows open as their own tasks. */
class MainActivity : ComponentActivity() {
    private val runtime get() = (application as App).runtime
    private val state = LauncherState()
    private var idle: Job? = null
    private var swallowing = false
    private var powerReceiverRegistered = false
    private var wallpaperReceiverRegistered = false
    private val powerReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                updateKeepScreenOn()
                if (!state.screensaver) armIdle()
            }
        }

    /** WallpaperManager still broadcasts this when the component changes; nothing replaced it. */
    @Suppress("DEPRECATION")
    private fun wallpaperChangedAction() = Intent.ACTION_WALLPAPER_CHANGED

    private val wallpaperReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                lifecycleScope.launch { runtime.themes.refreshLiveWallpaper() }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars(this, Palette.isLight)
        runtime.start()
        setContent {
            LauncherRoot(runtime, state)
            LaunchedEffect(Palette.isLight, state.screensaver) {
                if (!state.screensaver) applySystemBars(this@MainActivity, Palette.isLight)
            }
        }
        lifecycleScope.launch {
            snapshotFlow { state.screensaver }.collect { showing ->
                updateKeepScreenOn()
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                if (showing) {
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    applySystemBars(this@MainActivity, Palette.isLight)
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        handleDebugExec(intent)
        handleSharedWidget(intent)
        // Asked on arriving at the home screen, not over the welcome screen of a fresh install,
        // and once nothing else is in front: not over the notification permission dialog that
        // opting into Linux there brings up.
        lifecycleScope.launch {
            snapshotFlow { runtime.launcherReady }.first { it }
            withResumed { requestHomeRole() }
        }
    }

    /** Asks once to become the default home app; Android shows its own chooser. */
    private fun requestHomeRole() {
        val roles = getSystemService(RoleManager::class.java)
        if (!roles.isRoleAvailable(RoleManager.ROLE_HOME) || roles.isRoleHeld(RoleManager.ROLE_HOME)) return
        val prefs = getSharedPreferences("launcher", MODE_PRIVATE)
        if (prefs.getBoolean("home_role_asked", false)) return
        prefs.edit().putBoolean("home_role_asked", true).apply()
        @Suppress("DEPRECATION")
        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
    }

    /**
     * Debug builds: `adb shell am start -n dev.omalauncher.debug/dev.omalauncher.MainActivity --es exec foot`,
     * or `--es theme kanagawa` to apply a theme (scripts/collage-captures.sh).
     */
    private fun handleDebugExec(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        intent.getStringExtra("exec")?.let(runtime::launch)
        intent.getStringExtra("theme")?.let { name ->
            lifecycleScope.launch {
                snapshotFlow { runtime.themes.loaded }.first { it }
                runtime.themes.themes.firstOrNull { it.name == name }?.let { runtime.themes.apply(it) }
                    ?: Log.w("debug", "no theme $name")
            }
        }
    }

    /**
     * A widget link (see [Share]): from the camera, a browser, or the store page's "open in Omalauncher" button,
     * which can't keep the link's fragment and passes the data as the `widget` extra instead.
     */
    private fun handleSharedWidget(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val data = intent.data
        val link =
            intent.getStringExtra("widget")
                ?: data?.takeIf { it.host == Share.HOST && it.path.orEmpty().startsWith(Share.PATH) }?.toString()
                ?: return
        state.shared = link
    }

    override fun onResume() {
        super.onResume()
        runtime.wm.focus(null)
        removeStaleWindowTasks()
        // Made the default home app (or no longer it) while away: only then does Android show us pinned shortcuts.
        runtime.androidApps.checkShortcutAccess()
        // The user may have set or replaced the wallpaper while we were in the background.
        lifecycleScope.launch { runtime.themes.refreshLiveWallpaper() }
        // A rotator can replace it while we're in front; onResume covers the one we missed while paused.
        if (!wallpaperReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                wallpaperReceiver,
                IntentFilter(wallpaperChangedAction()),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            wallpaperReceiverRegistered = true
        }
        if (!powerReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                powerReceiver,
                IntentFilter(Intent.ACTION_POWER_CONNECTED).apply {
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            powerReceiverRegistered = true
        }
        updateKeepScreenOn()
        armIdle()
    }

    override fun onPause() {
        super.onPause()
        idle?.cancel()
        idle = null
        swallowing = false
        state.screensaver = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (powerReceiverRegistered) {
            unregisterReceiver(powerReceiver)
            powerReceiverRegistered = false
        }
        if (wallpaperReceiverRegistered) {
            unregisterReceiver(wallpaperReceiver)
            wallpaperReceiverRegistered = false
            }
        }

    private fun armIdle() {
        idle?.cancel()
        val seconds = runtime.style.style[Style.SCREENSAVER_IDLE]
        val delayMillis = ScreensaverPolicy.delayMillis(seconds, screenOffMillis(), pluggedIn()) ?: return
        idle =
            lifecycleScope.launch {
                delay(delayMillis)
                if (runtime.launcherReady) state.screensaver = true
            }
    }

    private fun updateKeepScreenOn() {
        if (state.screensaver && pluggedIn()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** Drops Recents cards whose Linux window no longer exists (app exited or process restarted). */
    private fun removeStaleWindowTasks() {
        for (task in getSystemService(ActivityManager::class.java).appTasks) {
            val base = runCatching { task.taskInfo?.baseIntent }.getOrNull() ?: continue
            // By its data rather than its class: windows start through aliases too.
            if (base.data?.let { it.scheme == "omarchy" && it.host == "window" } != true) continue
            // A window that just closed removes its own task meanwhile; finishing it again throws.
            if (runtime.wm.windowByHandle(base.data?.lastPathSegment) == null) runCatching { task.finishAndRemoveTask() }
        }
    }

    /** Pressing Home while already home closes the menu, like other launchers. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        state.close()
        state.closeScreens()
        runtime.widgets.openScreen = null
        state.editing = null
        handleDebugExec(intent)
        handleSharedWidget(intent)
    }

    /** Launcher shortcuts (Super+key), then typing into a terminal tile that has the keyboard. Back stays the launcher's. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (state.screensaver && event.actionMasked == MotionEvent.ACTION_DOWN) {
            state.screensaver = false
            swallowing = true
            armIdle()
            return true
        }
        if (swallowing) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowing = false
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) armIdle()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (state.screensaver) {
            state.screensaver = false
            armIdle()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) armIdle()
        if (event.isMetaPressed && event.action == KeyEvent.ACTION_DOWN && shortcut(event.keyCode)) return true
        if (event.keyCode != KeyEvent.KEYCODE_BACK && runtime.terminals.active != null && runtime.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Widgets only refresh while the home screen is visible. */
    override fun onStart() {
        super.onStart()
        runtime.widgets.homeStarted()
        runtime.screenStarted()
    }

    override fun onStop() {
        super.onStop()
        state.closeNow()
        // An app was just opened from home: it moves to the front of the strip now, out of sight.
        runtime.usage.settle()
        runtime.widgets.homeStopped()
        runtime.screenStopped()
    }

    private fun shortcut(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_ENTER -> runtime.terminal(null, "Terminal")
            KeyEvent.KEYCODE_SPACE -> state.toggle()
            KeyEvent.KEYCODE_A -> state.promptRequest = PromptRequest.Type
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> state.requestedPage = keyCode - KeyEvent.KEYCODE_1
            else -> return false
        }
        return true
    }
}
