package dev.omalauncher.ui

import androidx.annotation.MainThread

interface WindowDisplay {
    val displayWindow: Any

    fun claimDisplay()

    fun yieldDisplay()
}

@MainThread
class WindowDisplays {
    private val fullscreen = HashMap<Any, WindowDisplay>()
    private var panel: WindowDisplay? = null
    private var panelYielded = false

    fun fullscreenAttached(display: WindowDisplay) {
        fullscreen[display.displayWindow] = display
    }

    fun fullscreenDetached(display: WindowDisplay) {
        val window = display.displayWindow
        if (fullscreen[window] === display) fullscreen -= window
    }

    fun fullscreenResumed(display: WindowDisplay) {
        val window = display.displayWindow
        fullscreen[window] = display
        val p = panel
        if (p != null && p.displayWindow === window && !panelYielded) {
            panelYielded = true
            p.yieldDisplay()
        }
        display.claimDisplay()
    }

    fun fullscreenPaused(display: WindowDisplay) {
        val p = panel ?: return
        if (panelYielded && p.displayWindow === display.displayWindow) {
            panelYielded = false
            display.yieldDisplay()
            p.claimDisplay()
        }
    }

    fun panelClaims(display: WindowDisplay) {
        val previous = panel
        if (previous != null && previous !== display) previous.yieldDisplay()
        panel = display
        panelYielded = false
        fullscreen[display.displayWindow]?.yieldDisplay()
        display.claimDisplay()
    }

    fun panelReleased(display: WindowDisplay) {
        if (panel !== display) return
        val wasYielded = panelYielded
        panel = null
        panelYielded = false
        display.yieldDisplay()
        if (!wasYielded) fullscreen[display.displayWindow]?.claimDisplay()
    }

    fun panelOwns(window: Any): Boolean = panel?.displayWindow === window && !panelYielded
}
