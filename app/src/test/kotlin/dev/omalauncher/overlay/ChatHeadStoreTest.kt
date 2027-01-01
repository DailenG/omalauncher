package dev.omalauncher.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHeadStoreTest {
    @Test
    fun buildBotUri_encodesAndValidates() {
        assertEquals(
            "grokbot://app/v1/agent?id=agent-123_abc.1",
            ChatHeadStore.buildBotUri("agent-123_abc.1"),
        )
        assertEquals(
            "grokbot://app/v1/agent?id=bot%20name%26x%3D1",
            ChatHeadStore.buildBotUri("  bot name&x=1  "),
        )
        assertNull(ChatHeadStore.buildBotUri(""))
        assertNull(ChatHeadStore.buildBotUri("   "))
        assertNull(ChatHeadStore.buildBotUri("bad\nid"))
        assertNull(ChatHeadStore.buildBotUri("bad\u0000id"))
    }

    @Test
    fun buildBotLaunchCommand_quotesUriSafely() {
        assertEquals(
            "grok-bot -- 'grokbot://app/v1/agent?id=neo-1'",
            ChatHeadStore.buildBotLaunchCommand("neo-1"),
        )
        assertEquals(
            "grok-bot -- 'grokbot://app/v1/agent?id=a%27%3Brm%20-rf%20%2F'",
            ChatHeadStore.buildBotLaunchCommand("a';rm -rf /"),
        )
        assertNull(ChatHeadStore.buildBotLaunchCommand(" "))
    }

    @Test
    fun matchesWindow_caseInsensitiveAndNormalized() {
        assertTrue(ChatHeadStore.matchesWindow("grok-bot", "Grok Bot", "grok-bot"))
        assertTrue(ChatHeadStore.matchesWindow("Grok Bot", "", "grok-bot"))
        assertTrue(ChatHeadStore.matchesWindow("", "Grok Bot — Neo", "grok-bot"))
        assertTrue(ChatHeadStore.matchesWindow("org.mozilla.firefox", "Firefox", "firefox"))
        assertFalse(ChatHeadStore.matchesWindow("foot", "Terminal", "grok-bot"))
        assertFalse(ChatHeadStore.matchesWindow("grok-bot", "Grok Bot", "   "))
    }

    @Test
    fun serializeAndParseBots_roundTripsAndDeduplicates() {
        val original =
            listOf(
                BotEntry("Neo", "agent-neo"),
                BotEntry("Tab\tAnd\nLine\\Slash", "agent-2"),
            )
        val raw = ChatHeadStore.serializeBots(original)
        val parsed = ChatHeadStore.parseBots(raw)
        assertEquals(original, parsed)

        val dupes = ChatHeadStore.parseBots("id1\tFirst\nid1\tDuplicate\nid2\tSecond")
        assertEquals(
            listOf(BotEntry("First", "id1"), BotEntry("Second", "id2")),
            dupes,
        )
        assertEquals(emptyList<BotEntry>(), ChatHeadStore.parseBots(null))
        assertEquals(emptyList<BotEntry>(), ChatHeadStore.parseBots(""))
    }

    @Test
    fun snapEdgeX_snapsToNearestSide() {
        assertEquals(8 to false, ChatHeadStore.snapEdgeX(currentX = 100, bubbleWidth = 64, screenWidth = 1080, margin = 8))
        assertEquals(1008 to true, ChatHeadStore.snapEdgeX(currentX = 600, bubbleWidth = 64, screenWidth = 1080, margin = 8))
        assertEquals(1008 to true, ChatHeadStore.snapEdgeX(currentX = 508, bubbleWidth = 64, screenWidth = 1080, margin = 8))
    }

    @Test
    fun isInDismissZone_respectsRadius() {
        assertTrue(ChatHeadStore.isInDismissZone(540f, 2100f, 540f, 2120f, 68f))
        assertFalse(ChatHeadStore.isInDismissZone(540f, 1900f, 540f, 2120f, 68f))
    }

    @Test
    fun panelConfigureSize_adaptsHeightWhenClientClampsMinWidth() {
        assertEquals(
            391 to 653,
            ChatHeadStore.panelConfigureSize(
                surfaceW = 782,
                surfaceH = 1021,
                outputScale = 2,
                committedLogicalW = 500,
                committedLogicalH = 510,
            ),
        )
        assertEquals(
            391 to 653,
            ChatHeadStore.panelConfigureSize(
                surfaceW = 782,
                surfaceH = 1021,
                outputScale = 2,
                committedLogicalW = 500,
                committedLogicalH = 653,
            ),
        )
        assertEquals(
            510 to 510,
            ChatHeadStore.panelConfigureSize(
                surfaceW = 1020,
                surfaceH = 1020,
                outputScale = 2,
                committedLogicalW = 500,
                committedLogicalH = 510,
            ),
        )
        assertEquals(
            459 to 300,
            ChatHeadStore.panelConfigureSize(
                surfaceW = 782,
                surfaceH = 600,
                outputScale = 2,
                committedLogicalW = 391,
                committedLogicalH = 352,
            ),
        )
    }

    @Test
    fun clampPanelSize_clampsWithinBounds() {
        assertEquals(240 to 260, ChatHeadStore.clampPanelSize(100, 100, 240, 260, 1000, 1800))
        assertEquals(1000 to 1800, ChatHeadStore.clampPanelSize(1500, 2500, 240, 260, 1000, 1800))
        assertEquals(500 to 700, ChatHeadStore.clampPanelSize(500, 700, 240, 260, 1000, 1800))
    }
}
