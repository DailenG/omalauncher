package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GuestAutostartTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun dir() = tmp.newFolder()

    private fun script(
        dir: File,
        name: String,
        executable: Boolean = true,
    ) = File(dir, name).apply {
        writeText("#!/bin/sh\n")
        setExecutable(executable)
    }

    private fun desktop(
        dir: File,
        name: String,
        body: String,
    ) = File(dir, name).writeText(body)

    @Test fun missingDirectoryHasNoEntries() {
        assertEquals(emptyList<GuestAutostart.Entry>(), GuestAutostart.entries(File(tmp.root, "missing")))
    }

    @Test fun executablesRunByTheirGuestPathInNameOrder() {
        val d = dir()
        script(d, "b-second")
        script(d, "a first")
        assertEquals(
            listOf(
                GuestAutostart.Entry("a first", "'/root/.config/omalauncher/autostart/a first'"),
                GuestAutostart.Entry("b-second", "'/root/.config/omalauncher/autostart/b-second'"),
            ),
            GuestAutostart.entries(d),
        )
    }

    @Test fun nonExecutableFilesHiddenFilesAndFoldersAreSkipped() {
        val d = dir()
        script(d, "readme.txt", executable = false)
        script(d, ".hidden")
        File(d, "folder").mkdirs()
        script(d, "keep")
        assertEquals(listOf("keep"), GuestAutostart.entries(d).map { it.name })
    }

    @Test fun desktopFilesUseTheirExecWithoutFieldCodes() {
        val d = dir()
        desktop(d, "grok-bot.desktop", "[Desktop Entry]\nType=Application\nExec=grok-bot --flag %U\n")
        assertEquals(listOf(GuestAutostart.Entry("grok-bot.desktop", "grok-bot --flag")), GuestAutostart.entries(d))
    }

    @Test fun hiddenOrNonApplicationDesktopFilesAreSkipped() {
        val d = dir()
        desktop(d, "off.desktop", "[Desktop Entry]\nExec=one\nHidden=true\n")
        desktop(d, "link.desktop", "[Desktop Entry]\nType=Link\nExec=two\n")
        desktop(d, "noexec.desktop", "[Desktop Entry]\nType=Application\n")
        desktop(d, "action.desktop", "[Desktop Entry]\nExec=three\n\n[Desktop Action x]\nHidden=true\nExec=four\n")
        assertEquals(listOf(GuestAutostart.Entry("action.desktop", "three")), GuestAutostart.entries(d))
    }

    @Test fun fieldCodes() {
        assertEquals("app --x", GuestAutostart.stripFieldCodes("app %U --x %f"))
        assertEquals("app 100%", GuestAutostart.stripFieldCodes("app 100%%"))
        assertEquals("app %Ux", GuestAutostart.stripFieldCodes("app %Ux"))
    }
}
