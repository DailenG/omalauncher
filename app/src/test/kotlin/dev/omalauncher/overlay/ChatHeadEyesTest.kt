package dev.omalauncher.overlay

import java.io.File
import java.nio.file.Files
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class ChatHeadEyesTest {
    @Test
    fun gazeIsClampedToUnitCircle() {
        val g = ChatHeadEyes.clampGaze(3f, 4f)
        assertEquals(1f, hypot(g.x, g.y), 0.0001f)
        assertEquals(0.6f, g.x, 0.0001f)
        val small = ChatHeadEyes.clampGaze(0.2f, -0.3f)
        assertEquals(0.2f, small.x)
        assertEquals(-0.3f, small.y)
    }

    @Test
    fun gazeTowardPointsAtTarget() {
        val g = ChatHeadEyes.gazeToward(100f, 100f, 100f, 0f, 200f)
        assertEquals(0f, g.x, 0.0001f)
        assertEquals(-0.5f, g.y, 0.0001f)
        val same = ChatHeadEyes.gazeToward(5f, 5f, 5f, 5f, 100f)
        assertEquals(Gaze(0f, 0f), same)
    }

    @Test
    fun dragGazeLooksTowardScreenCenter() {
        val right = ChatHeadEyes.dragGaze(1000f, 500f, 0f, 0f, 1080f, 2400f)
        assertTrue(right.x < 0f)
        val left = ChatHeadEyes.dragGaze(40f, 500f, 0f, 0f, 1080f, 2400f)
        assertTrue(left.x > 0f)
        val draggedDown = ChatHeadEyes.dragGaze(540f, 1200f, 0f, 400f, 1080f, 2400f)
        assertTrue(draggedDown.y > 0f)
        assertTrue(hypot(draggedDown.x, draggedDown.y) <= 1.0001f)
    }

    @Test
    fun blinkClosesAndReopens() {
        assertEquals(1f, ChatHeadEyes.blinkOpenness(-1L))
        assertEquals(1f, ChatHeadEyes.blinkOpenness(ChatHeadEyes.BLINK_MS))
        assertTrue(ChatHeadEyes.blinkOpenness(ChatHeadEyes.BLINK_MS / 2) < 0.1f)
        assertTrue(ChatHeadEyes.blinkOpenness(ChatHeadEyes.BLINK_MS / 4) in 0.4f..0.6f)
    }

    @Test
    fun schedulesStayWithinBounds() {
        val random = Random(7)
        repeat(200) {
            assertTrue(ChatHeadEyes.nextGlanceDelayMs(random) in 1400L..4600L)
            assertTrue(ChatHeadEyes.nextBlinkDelayMs(random) in 2200L..6400L)
            val g = ChatHeadEyes.idleGaze(random)
            assertTrue(hypot(g.x, g.y) <= 1.0001f)
        }
    }

    @Test
    fun alertBounceStartsAndEndsAtRest() {
        assertEquals(0f, ChatHeadEyes.alertBounce(-5L))
        assertEquals(0f, ChatHeadEyes.alertBounce(ChatHeadEyes.ALERT_MS))
        assertTrue(ChatHeadEyes.alertBounce(ChatHeadEyes.ALERT_MS / 6) > 0.5f)
    }

    @Test
    fun eyeStyleIsClamped() {
        val s = ChatHeadEyes.style(2f, -1f, 0f, 5f)
        assertEquals(0.9f, s.centerX)
        assertEquals(0.1f, s.centerY)
        assertEquals(0.05f, s.spacing)
        assertEquals(0.3f, s.size)
    }
}

class ChatHeadVisibilityTest {
    @Test
    fun hidesInImmersiveOnlyWhenEnabled() {
        assertTrue(ChatHeadVisibility.hidden(true, false, null, emptySet<String>()))
        assertFalse(ChatHeadVisibility.hidden(false, false, null, emptySet<String>()))
        assertFalse(ChatHeadVisibility.hidden(true, true, null, emptySet<String>()))
    }

    @Test
    fun hidesOverListedApps() {
        val apps = setOf("com.example.game")
        assertTrue(ChatHeadVisibility.hidden(true, true, "com.example.game", apps))
        assertTrue(ChatHeadVisibility.hidden(false, false, "COM.EXAMPLE.GAME", apps))
        assertFalse(ChatHeadVisibility.hidden(true, true, "com.other", apps))
        assertFalse(ChatHeadVisibility.hidden(true, true, null, apps))
    }

    @Test
    fun parsesPackageLists() {
        assertEquals(setOf("com.a", "com.b_c"), ChatHeadVisibility.parseApps(" com.a, com.b_c\ncom.a; "))
        assertEquals(emptySet<String>(), ChatHeadVisibility.parseApps(null))
        assertEquals(setOf("com.a"), ChatHeadVisibility.parseApps("com.a, bad/pkg"))
        val round = ChatHeadVisibility.parseApps(ChatHeadVisibility.serializeApps(linkedSetOf("x.y", "z.w")))
        assertEquals(setOf("x.y", "z.w"), round)
    }
}

class ChatHeadIconTest {
    @Test
    fun candidatesPreferLargestPng() {
        val c = ChatHeadIcon.candidates("grok-bot")
        assertEquals("usr/share/icons/hicolor/1024x1024/apps/grok-bot.png", c.first())
        assertTrue(c.indexOf("usr/share/icons/hicolor/512x512/apps/grok-bot.png") < c.indexOf("usr/share/icons/hicolor/256x256/apps/grok-bot.png"))
        assertTrue(c.indexOf("usr/share/pixmaps/grok-bot.png") < c.indexOf("usr/share/icons/hicolor/scalable/apps/grok-bot.svg"))
    }

    @Test
    fun absoluteIconPathStaysInsideRootfs() {
        assertEquals(listOf("opt/App/icon.png"), ChatHeadIcon.candidates("/opt/App/icon.png"))
    }

    @Test
    fun readsDesktopIconAndMatches() {
        val desktop = "[Desktop Entry]\nName=Grok Bot\nExec=grok-bot -- %U\nIcon=grok-bot\nStartupWMClass=grok-bot\n"
        assertEquals("grok-bot", ChatHeadIcon.desktopIconName(desktop))
        assertTrue(ChatHeadIcon.desktopMatches("grok-bot.desktop", desktop, "grok-bot"))
        assertTrue(ChatHeadIcon.desktopMatches("other.desktop", desktop, "Grok Bot"))
        assertFalse(ChatHeadIcon.desktopMatches("other.desktop", desktop, "firefox"))
        assertNull(ChatHeadIcon.desktopIconName("[Desktop Entry]\nName=x\n"))
    }

    @Test
    fun resolvesLargestInstalledIconThroughDesktopFile() {
        val root = Files.createTempDirectory("chathead-icon").toFile()
        try {
            File(root, "usr/share/applications").mkdirs()
            File(root, "usr/share/applications/grok-bot.desktop").writeText("[Desktop Entry]\nName=Grok Bot\nIcon=grok-bot\n")
            for (size in listOf(48, 256, 512)) {
                val f = File(root, "usr/share/icons/hicolor/${size}x$size/apps/grok-bot.png")
                f.parentFile.mkdirs()
                f.writeBytes(byteArrayOf(1))
            }
            val resolved = ChatHeadIcon.resolve(root, "grok-bot", "grok-bot")
            assertEquals(File(root, "usr/share/icons/hicolor/512x512/apps/grok-bot.png").path, resolved?.path)
            assertNull(ChatHeadIcon.resolve(root, "missing-app", "missing-app"))
        } finally {
            root.deleteRecursively()
        }
    }
}
