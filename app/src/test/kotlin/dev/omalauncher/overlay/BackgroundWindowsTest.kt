package dev.omalauncher.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundWindowsTest {
    private val keepalive = BackgroundWindows.autostartKeys("grok-bot-keepalive", "/usr/local/bin/grok-bot-keepalive")

    @Test
    fun autostartKeepaliveMatchesGrokBotWindow() {
        assertTrue(BackgroundWindows.matchesAutostart("grok-bot", "Grok Bot", listOf(keepalive)))
        assertFalse(BackgroundWindows.matchesAutostart("firefox", "Mozilla Firefox", listOf(keepalive)))
    }

    @Test
    fun pinnedAppMatchesByAppIdTitleOrCommand() {
        assertTrue(BackgroundWindows.matchesPinned("grok-bot", "Grok Bot", "grok-bot", "grok-bot"))
        assertTrue(BackgroundWindows.matchesPinned("", "Grok Bot", "Grok Bot", "grok-bot"))
        assertFalse(BackgroundWindows.matchesPinned("firefox", "Mozilla Firefox", "grok-bot", "grok-bot"))
    }

    @Test
    fun backgroundStartsDoNotAutoOpen() {
        assertTrue(BackgroundWindows.suppressAutoOpen(chatHeadEnabled = true, pinnedMatch = true, autostartMatch = false, manualLaunch = false))
        assertTrue(BackgroundWindows.suppressAutoOpen(chatHeadEnabled = false, pinnedMatch = true, autostartMatch = true, manualLaunch = false))
        assertTrue(BackgroundWindows.suppressAutoOpen(chatHeadEnabled = true, pinnedMatch = true, autostartMatch = true, manualLaunch = false))
    }

    @Test
    fun manualLaunchesAndOtherAppsStillOpen() {
        assertFalse(BackgroundWindows.suppressAutoOpen(chatHeadEnabled = true, pinnedMatch = true, autostartMatch = true, manualLaunch = true))
        assertFalse(BackgroundWindows.suppressAutoOpen(chatHeadEnabled = false, pinnedMatch = true, autostartMatch = false, manualLaunch = false))
        assertFalse(BackgroundWindows.suppressAutoOpen(chatHeadEnabled = true, pinnedMatch = false, autostartMatch = false, manualLaunch = false))
    }

    @Test
    fun manualLaunchIsRecognizedUntilItExpires() {
        val launch = ManualLaunch(BackgroundWindows.commandKeys("grok-bot") + "grokbot", 1_000L)
        assertTrue(BackgroundWindows.manualLaunchPending("grok-bot", "Grok Bot", listOf(launch), 5_000L))
        assertFalse(BackgroundWindows.manualLaunchPending("firefox", "Mozilla Firefox", listOf(launch), 5_000L))
        assertFalse(BackgroundWindows.manualLaunchPending("grok-bot", "Grok Bot", listOf(launch), 1_000L + BackgroundWindows.MANUAL_LAUNCH_WINDOW_MS + 1))
        assertFalse(BackgroundWindows.manualLaunchPending("grok-bot", "Grok Bot", emptyList(), 2_000L))
    }

    @Test
    fun commandKeysUseProgramNames() {
        assertEquals(setOf("grokbot", "u"), BackgroundWindows.commandKeys("grok-bot -- %U"))
        assertTrue("grokbotkeepalive" in BackgroundWindows.commandKeys("/usr/local/bin/grok-bot-keepalive"))
    }
}
