package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class GuestHostnameTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun rootfs(hostname: String? = null): File {
        val root = tmp.newFolder()
        File(root, "etc").mkdirs()
        if (hostname != null) File(root, "etc/hostname").writeText(hostname)
        return root
    }

    @Test fun etcHostnameWinsOverTheDeviceName() {
        assertEquals("my-box", GuestHostname.resolve(rootfs("my-box\n"), listOf("Dailen's Pixel", "Pixel 10 Pro XL")))
    }

    @Test fun alarmAndLocalhostInEtcHostnameMeanUnset() {
        assertEquals("dailens-pixel", GuestHostname.resolve(rootfs("alarm\n"), listOf("Dailen's Pixel")))
        assertEquals("dailens-pixel", GuestHostname.resolve(rootfs("localhost\n"), listOf("Dailen's Pixel")))
    }

    @Test fun commentsAndBlankLinesAreIgnored() {
        assertEquals("my-box", GuestHostname.resolve(rootfs("\n# my guest\n\n  my-box  # trailing\nother\n"), emptyList()))
        assertNull(GuestHostname.userHostname(File(rootfs("# only a comment\n\n"), "etc/hostname")))
    }

    @Test fun deviceNameThenBluetoothNameThenModel() {
        assertEquals("dailens-pixel", GuestHostname.resolve(rootfs(), listOf("Dailen's Pixel", "bt-name", "Pixel 10 Pro XL")))
        assertEquals("bt-name", GuestHostname.resolve(rootfs(), listOf("", "bt-name", "Pixel 10 Pro XL")))
        assertEquals("bt-name", GuestHostname.resolve(rootfs(), listOf(null, "bt-name", "Pixel 10 Pro XL")))
        assertEquals("pixel-10-pro-xl", GuestHostname.resolve(rootfs(), listOf(null, " ", "Pixel 10 Pro XL")))
        assertEquals("localhost", GuestHostname.resolve(rootfs(), listOf(null, null, null)))
        assertEquals("localhost", GuestHostname.resolve(rootfs(), listOf("...", "localhost", "alarm")))
    }

    @Test fun cleaning() {
        assertEquals("dailens-pixel", GuestHostname.clean("Dailen's Pixel"))
        assertEquals("dailens-pixel", GuestHostname.clean("Dailen\u2019s Pixel"))
        assertEquals("joses-phone", GuestHostname.clean("José's Phone"))
        assertEquals("pixel-10-pro-xl", GuestHostname.clean("Pixel 10 Pro XL"))
        assertEquals("a-b-c", GuestHostname.clean("--a__b..c--"))
        assertEquals("", GuestHostname.clean("!!!"))
        val long = GuestHostname.clean("a".repeat(62) + " bcd")
        assertEquals(62, long.length)
        assertFalse(long.endsWith("-"))
        assertEquals(63, GuestHostname.clean("b".repeat(80)).length)
    }

    @Test fun invalidUserHostnameIsSanitized() {
        assertEquals("my-box", GuestHostname.resolve(rootfs("My Box!\n"), listOf("Pixel")))
        assertEquals("pixel", GuestHostname.resolve(rootfs("!!!\n"), listOf("Pixel")))
    }

    @Test fun kernelReleaseChangesOnlyTheNodename() {
        assertEquals(
            "\\Linux\\dailens-pixel\\6.6.57-android15\\#1 SMP PREEMPT\\aarch64\\(none)\\-1\\",
            GuestHostname.kernelRelease("dailens-pixel", "Linux", "6.6.57-android15", "#1 SMP PREEMPT", "aarch64"),
        )
    }

    private val fresh = "127.0.0.1 localhost\n::1 localhost\n"

    @Test fun hostsGetsOneTaggedLine() {
        assertEquals(fresh + "127.0.1.1 dailens-pixel # omalauncher\n", GuestHostname.mergeHosts(fresh, "dailens-pixel"))
    }

    @Test fun hostsMergeIsIdempotentAndFollowsARename() {
        val once = GuestHostname.mergeHosts(fresh, "dailens-pixel")
        assertEquals(once, GuestHostname.mergeHosts(once, "dailens-pixel"))
        assertEquals(fresh + "127.0.1.1 new-name # omalauncher\n", GuestHostname.mergeHosts(once, "new-name"))
    }

    @Test fun hostsKeepsTheUsersLines() {
        val user = "127.0.0.1 localhost\n::1 localhost ip6-localhost\n\n# my server\n192.168.1.20 nas nas.lan\n127.0.1.1 oldbox\n"
        val merged = GuestHostname.mergeHosts(user, "phone")
        assertEquals(user + "127.0.1.1 phone # omalauncher\n", merged)
        val renamed = GuestHostname.mergeHosts(merged, "phone2")
        for (line in user.lines().filter { it.isNotEmpty() }) assertTrue(line in renamed.lines())
        assertFalse("127.0.1.1 phone # omalauncher" in renamed.lines())
    }

    @Test fun hostsAddsNoDuplicateWhenTheUserMappedTheName() {
        val user = "127.0.0.1 localhost my-box\n::1 localhost\n"
        assertEquals(user, GuestHostname.mergeHosts(user, "my-box"))
        val managed = GuestHostname.mergeHosts(fresh, "my-box")
        assertEquals(user, GuestHostname.mergeHosts(managed.replace("127.0.0.1 localhost", "127.0.0.1 localhost my-box"), "my-box"))
    }

    @Test fun hostsHasNoLineForLocalhost() {
        assertEquals(fresh, GuestHostname.mergeHosts(fresh, "localhost"))
        assertEquals(fresh, GuestHostname.mergeHosts(GuestHostname.mergeHosts(fresh, "phone"), "localhost"))
    }

    @Test fun hostsWithoutTrailingNewline() {
        assertEquals("127.0.0.1 localhost\n127.0.1.1 phone # omalauncher\n", GuestHostname.mergeHosts("127.0.0.1 localhost", "phone"))
    }

    @Test fun updateHostsWritesTheFile() {
        val f = File(rootfs(), "etc/hosts")
        GuestHostname.updateHosts(f, "phone")
        assertEquals(fresh + "127.0.1.1 phone # omalauncher\n", f.readText())
    }

    private fun lock(dir: File, target: String): File {
        dir.mkdirs()
        val l = File(dir, "SingletonLock")
        Files.createSymbolicLink(l.toPath(), File(target).toPath())
        Files.createSymbolicLink(File(dir, "SingletonSocket").toPath(), File("/tmp/x/SingletonSocket").toPath())
        return l
    }

    private fun exists(f: File) = Files.exists(f.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)

    @Test fun staleChromiumLockFromTheOldHostnameIsCleared() {
        val root = rootfs()
        val dead = lock(File(root, "root/.config/chromium"), "localhost-999999")
        val live = lock(File(root, "root/.config/Code"), "localhost-" + ProcessHandle.current().pid())
        val current = lock(File(root, "root/.config/electron-app"), "phone-999999")
        GuestHostname.clearStaleLocks(root, "phone")
        assertFalse(exists(dead))
        assertFalse(exists(File(dead.parentFile, "SingletonSocket")))
        assertTrue(exists(live))
        assertTrue(exists(current))
    }
}
