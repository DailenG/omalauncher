package dev.omalauncher.linux

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.system.Os
import android.util.Log
import dev.omalauncher.upgrade.writeAtomically
import java.io.File
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.text.Normalizer
object GuestHostname {
    private const val TAG = "hostname"

    const val FALLBACK = "localhost"
    private val UNSET = setOf("alarm", FALLBACK)

    private const val MAX = 63
    const val HOSTS_TAG = "# omalauncher"
    fun prepare(
        context: Context,
        rootfs: File,
    ): String {
        val name = resolve(rootfs, deviceNames(context))
        if (rootfs.isDirectory) {
            runCatching { updateHosts(File(rootfs, "etc/hosts"), name) }.onFailure { Log.w(TAG, "can't update /etc/hosts", it) }
            runCatching { clearStaleLocks(rootfs, name) }.onFailure { Log.w(TAG, "can't check Chromium locks", it) }
        }
        return name
    }
    fun resolve(
        rootfs: File,
        deviceNames: List<String?>,
    ): String {
        userHostname(File(rootfs, "etc/hostname"))?.let { return it }
        for (raw in deviceNames) {
            val clean = clean(raw ?: continue)
            if (clean.isNotEmpty() && clean !in UNSET) return clean
        }
        return FALLBACK
    }
    fun userHostname(file: File): String? {
        if (!file.isFile) return null
        val line =
            runCatching { file.readLines() }.getOrNull()
                ?.map { it.substringBefore('#').trim() }
                ?.firstOrNull { it.isNotEmpty() } ?: return null
        if (line.lowercase() in UNSET) return null
        if (valid(line)) return line
        val clean = clean(line)
        if (clean.isEmpty() || clean in UNSET) {
            Log.w(TAG, "/etc/hostname says \"$line\", which isn't a hostname; ignoring it")
            return null
        }
        Log.w(TAG, "/etc/hostname says \"$line\", which isn't a hostname; using \"$clean\"")
        return clean
    }

    fun valid(name: String) = name.length in 1..MAX && Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?").matches(name) && "--" !in name
    fun clean(raw: String): String {
        val ascii =
            Normalizer.normalize(raw, Normalizer.Form.NFKD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("['\u2019\u02BC]"), "")
                .lowercase()
        var s = ascii.replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (s.length > MAX) s = s.take(MAX).trimEnd('-')
        return s
    }
    fun kernelRelease(
        name: String,
        sysname: String,
        release: String,
        version: String,
        machine: String,
    ): String {
        fun field(s: String) = s.replace('\\', '/').ifEmpty { "(none)" }
        return "\\" + listOf(field(sysname), name, field(release), field(version), field(machine), "(none)", "-1").joinToString("\\") + "\\"
    }

    fun kernelRelease(name: String): String =
        Os.uname().let { kernelRelease(name, it.sysname, it.release, it.version, it.machine) }

    private fun deviceNames(context: Context): List<String?> {
        fun setting(read: () -> String?) = runCatching(read).onFailure { Log.w(TAG, "can't read a device name", it) }.getOrNull()
        return listOf(
            setting { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) },
            setting { Settings.Secure.getString(context.contentResolver, "bluetooth_name") },
            Build.MODEL,
        )
    }

    fun updateHosts(
        file: File,
        name: String,
    ) {
        val old = if (file.isFile) file.readText() else "127.0.0.1 localhost\n::1 localhost\n"
        val new = mergeHosts(old, name)
        if (new != old || !file.isFile) writeAtomically(file, new.toByteArray())
    }
    fun mergeHosts(
        hosts: String,
        name: String,
    ): String {
        val lines = hosts.split('\n').toMutableList()
        val managed = lines.indices.filter { isManaged(lines[it]) }
        val mappedElsewhere =
            lines.indices.any { i -> i !in managed && mapsName(lines[i], name) }
        val wanted = if (name == FALLBACK || mappedElsewhere) null else "127.0.1.1 $name $HOSTS_TAG"
        if (managed.isEmpty()) {
            if (wanted == null) return hosts
            val sep = if (hosts.isEmpty() || hosts.endsWith("\n")) "" else "\n"
            return hosts + sep + wanted + "\n"
        }
        val first = managed.first()
        if (wanted == null) {
            for (i in managed.reversed()) lines.removeAt(i)
        } else {
            if (lines[first] == wanted) return hosts
            lines[first] = wanted
        }
        return lines.joinToString("\n")
    }

    private fun isManaged(line: String) = line.trimEnd().endsWith(HOSTS_TAG) && line.trimStart().startsWith("127.0.1.1")

    private fun mapsName(
        line: String,
        name: String,
    ): Boolean {
        val fields = line.substringBefore('#').trim().split(Regex("[ \\t]+"))
        return fields.size > 1 && fields.drop(1).any { it.equals(name, ignoreCase = true) }
    }
    fun clearStaleLocks(
        rootfs: File,
        name: String,
    ) {
        val home = File(rootfs, "root")
        if (!home.isDirectory) return
        Files.walkFileTree(
            home.toPath(),
            emptySet(),
            4,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (file.fileName.toString() == "SingletonLock" && attrs.isSymbolicLink) clearIfStale(file, name)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exc: java.io.IOException,
                ) = FileVisitResult.CONTINUE
            },
        )
    }

    private fun clearIfStale(
        lock: Path,
        name: String,
    ) {
        val target = runCatching { Files.readSymbolicLink(lock).toString() }.getOrNull() ?: return
        val dash = target.lastIndexOf('-')
        if (dash <= 0) return
        val host = target.substring(0, dash)
        val pid = target.substring(dash + 1).toIntOrNull() ?: return
        if (host == name) return
        if (pid > 0 && File("/proc/$pid").exists()) return
        Files.deleteIfExists(lock)
        for (sibling in listOf("SingletonSocket", "SingletonCookie")) {
            val f = lock.resolveSibling(sibling)
            if (Files.isSymbolicLink(f) || !Files.exists(f, LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(f)
        }
        Log.i(TAG, "removed a stale $lock from host $host")
    }
}
