package dev.omalauncher.overlay

import java.io.File

object ChatHeadIcon {
    val PNG_SIZES = listOf(1024, 512, 384, 256, 192, 128, 96, 72, 64, 48, 32)

    fun desktopIconName(desktopText: String): String? =
        desktopText
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("Icon=") }
            ?.removePrefix("Icon=")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun desktopMatches(
        fileName: String,
        desktopText: String,
        query: String,
    ): Boolean {
        val q = normalize(query)
        if (q.isEmpty()) return false
        val stem = fileName.removeSuffix(".desktop")
        if (normalize(stem) == q) return true
        for (line in desktopText.lineSequence()) {
            val t = line.trim()
            val value =
                when {
                    t.startsWith("StartupWMClass=") -> t.removePrefix("StartupWMClass=")
                    t.startsWith("Name=") -> t.removePrefix("Name=")
                    t.startsWith("Icon=") -> t.removePrefix("Icon=")
                    t.startsWith("Exec=") -> t.removePrefix("Exec=").trim().substringBefore(' ').substringAfterLast('/')
                    else -> null
                } ?: continue
            if (normalize(value) == q) return true
        }
        return false
    }

    fun candidates(icon: String): List<String> {
        val name = icon.trim()
        if (name.isEmpty()) return emptyList()
        if (name.startsWith("/")) {
            val base = name.removePrefix("/")
            if (base.endsWith(".png") || base.endsWith(".svg")) return listOf(base)
            return listOf("$base.png", "$base.svg", base)
        }
        val stem = name.removeSuffix(".png").removeSuffix(".svg")
        val out = ArrayList<String>()
        for (size in PNG_SIZES) {
            out += "usr/share/icons/hicolor/${size}x$size/apps/$stem.png"
            out += "root/.local/share/icons/hicolor/${size}x$size/apps/$stem.png"
        }
        out += "usr/share/pixmaps/$stem.png"
        out += "root/.local/share/icons/$stem.png"
        out += "usr/share/icons/hicolor/scalable/apps/$stem.svg"
        out += "root/.local/share/icons/hicolor/scalable/apps/$stem.svg"
        out += "usr/share/pixmaps/$stem.svg"
        return out
    }

    fun resolve(
        rootfs: File,
        pinnedApp: String,
        pinnedCommand: String,
    ): File? {
        val queries = listOf(pinnedApp, pinnedCommand.trim().substringBefore(' ').substringAfterLast('/')).filter { it.isNotBlank() }
        val desktops = desktopFiles(rootfs)
        for (query in queries) {
            for (file in desktops) {
                val text = runCatching { file.readText() }.getOrNull() ?: continue
                if (!desktopMatches(file.name, text, query)) continue
                val icon = desktopIconName(text) ?: file.name.removeSuffix(".desktop")
                resolveIcon(rootfs, icon)?.let { return it }
            }
        }
        for (query in queries) resolveIcon(rootfs, query)?.let { return it }
        return null
    }

    fun resolveIcon(
        rootfs: File,
        icon: String,
    ): File? = candidates(icon).map { File(rootfs, it) }.firstOrNull { it.isFile }

    private fun desktopFiles(rootfs: File): List<File> =
        listOf(
            "usr/share/applications",
            "usr/local/share/applications",
            "root/.local/share/applications",
        ).flatMap { dir -> File(rootfs, dir).listFiles()?.filter { it.isFile && it.name.endsWith(".desktop") }.orEmpty() }
            .sortedBy { it.name }

    private fun normalize(value: String): String = value.filter { it.isLetterOrDigit() }.lowercase()
}
