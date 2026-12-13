package dev.omalauncher.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeWallpaperTest {
    @Test fun kindIsOwnOnlyForThisPackage() {
        assertEquals(HomeWallpaper.Kind.Static, HomeWallpaper.kind(null, "dev.omalauncher"))
        assertEquals(HomeWallpaper.Kind.OwnLive, HomeWallpaper.kind("dev.omalauncher", "dev.omalauncher"))
        assertEquals(HomeWallpaper.Kind.OwnLive, HomeWallpaper.kind("dev.omalauncher.debug", "dev.omalauncher.debug"))
        assertEquals(HomeWallpaper.Kind.OtherLive, HomeWallpaper.kind("com.example.freeorca", "dev.omalauncher"))
    }

    @Test fun ownLiveWallpaperAlwaysShowsThrough() {
        for (follow in listOf(false, true)) {
            val d = HomeWallpaper.decide(HomeWallpaper.Kind.OwnLive, follow)
            assertFalse(d.drawTheme)
            assertTrue(d.forwardOffsets)
            // The service draws the same theme image, so a blur of it would match.
            assertTrue(d.frost)
            assertNull(d.hint)
        }
    }

    @Test fun otherLiveWallpaperShowsThroughOnlyWhenAsked() {
        val covered = HomeWallpaper.decide(HomeWallpaper.Kind.OtherLive, false)
        assertTrue(covered.drawTheme)
        assertFalse(covered.forwardOffsets)
        assertTrue(covered.frost)
        assertEquals("android has a live wallpaper; turn this on to show it", covered.hint)

        val shown = HomeWallpaper.decide(HomeWallpaper.Kind.OtherLive, true)
        assertFalse(shown.drawTheme)
        assertTrue(shown.forwardOffsets)
        // Its pixels can't be read, so frost must not blur the theme image.
        assertFalse(shown.frost)
        assertEquals("showing android's live wallpaper", shown.hint)
    }

    @Test fun staticWallpaperStaysBehindTheThemeImage() {
        for (follow in listOf(false, true)) {
            val d = HomeWallpaper.decide(HomeWallpaper.Kind.Static, follow)
            assertTrue(d.drawTheme)
            assertFalse(d.forwardOffsets)
            assertTrue(d.frost)
        }
        assertNull(HomeWallpaper.decide(HomeWallpaper.Kind.Static, false).hint)
        assertEquals(
            "no live wallpaper is set, so the theme image stays",
            HomeWallpaper.decide(HomeWallpaper.Kind.Static, true).hint,
        )
    }

    @Test fun settingDefaultsOffSoAnotherWallpaperStaysCovered() {
        assertFalse(Style()[Style.SYSTEM_WALLPAPER])
        val decoded = StyleFile.decode(mapOf("home.system-wallpaper" to true))
        assertTrue(decoded.style[Style.SYSTEM_WALLPAPER])
        assertEquals(emptyList<String>(), decoded.problems)
        val stored = StyleFile.encode(linkedMapOf("version" to 1.0), Style().with(Style.SYSTEM_WALLPAPER, true))
        assertEquals(true, stored["home.system-wallpaper"])
        assertFalse(StyleFile.encode(linkedMapOf("version" to 1.0), Style()).containsKey("home.system-wallpaper"))
    }
}
