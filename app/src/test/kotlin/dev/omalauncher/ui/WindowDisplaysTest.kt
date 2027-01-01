package dev.omalauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowDisplaysTest {
    private class Fake(
        override val displayWindow: Any,
    ) : WindowDisplay {
        var owner = false
        var claims = 0
        var yields = 0

        override fun claimDisplay() {
            owner = true
            claims++
        }

        override fun yieldDisplay() {
            owner = false
            yields++
        }
    }

    @Test
    fun panelTakesOverFromFullscreenAndGivesItBack() {
        val window = Any()
        val displays = WindowDisplays()
        val full = Fake(window)
        val panel = Fake(window)
        displays.fullscreenAttached(full)
        displays.fullscreenResumed(full)
        assertTrue(full.owner)

        displays.panelClaims(panel)
        assertTrue(panel.owner)
        assertFalse(full.owner)

        displays.panelReleased(panel)
        assertFalse(panel.owner)
        assertTrue(full.owner)
    }

    @Test
    fun fullscreenResumeTakesOverFromOpenPanelThenPauseReturnsIt() {
        val window = Any()
        val displays = WindowDisplays()
        val full = Fake(window)
        val panel = Fake(window)
        displays.panelClaims(panel)
        displays.fullscreenAttached(full)
        assertTrue(panel.owner)

        displays.fullscreenResumed(full)
        assertTrue(full.owner)
        assertFalse(panel.owner)
        assertFalse(displays.panelOwns(window))

        displays.fullscreenPaused(full)
        assertTrue(panel.owner)
        assertFalse(full.owner)
        assertTrue(displays.panelOwns(window))
    }

    @Test
    fun closingPanelWhileFullscreenOwnsItDoesNotStealBack() {
        val window = Any()
        val displays = WindowDisplays()
        val full = Fake(window)
        val panel = Fake(window)
        displays.fullscreenAttached(full)
        displays.panelClaims(panel)
        displays.fullscreenResumed(full)
        val claimsBefore = full.claims
        displays.panelReleased(panel)
        assertEquals(claimsBefore, full.claims)
        assertTrue(full.owner)
    }

    @Test
    fun otherWindowsAreIndependent() {
        val a = Any()
        val b = Any()
        val displays = WindowDisplays()
        val fullB = Fake(b)
        val panelA = Fake(a)
        displays.fullscreenAttached(fullB)
        displays.fullscreenResumed(fullB)
        displays.panelClaims(panelA)
        assertTrue(fullB.owner)
        assertTrue(panelA.owner)
    }
}
