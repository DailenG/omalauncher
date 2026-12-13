package dev.omalauncher.theme

/**
 * What home draws behind its tiles, from Android's wallpaper and [Style.SYSTEM_WALLPAPER].
 *
 * The launcher window is transparent and has `windowShowWallpaper`, so a wallpaper
 * Android is drawing shows through wherever home doesn't paint. [Decision.drawTheme]
 * is that paint: the theme image, slid with the pages.
 *
 * Our own live wallpaper always shows through; it draws the same theme image.
 * Another app's does only when the setting is on. A static system wallpaper
 * (`wallpaperInfo` is null) stays covered either way: home is the theme image,
 * and a still wallpaper can be picked as a background instead.
 *
 * [Decision.frost] is false only while another app's live wallpaper is what's
 * visible. A blur of the theme image would be the wrong picture, because a live
 * wallpaper's pixels can't be read, and tiles use their plain glass tint instead.
 * Nothing in this tree blurs the theme image; the flag is the rule a blur must follow.
 */
internal object HomeWallpaper {
    /** What [android.app.WallpaperManager.getWallpaperInfo] says, compared with our package. */
    enum class Kind {
        /** No live wallpaper: a still image, or none. */
        Static,

        /** The live wallpaper is this app's. */
        OwnLive,

        /** The live wallpaper is another app's. */
        OtherLive,
    }

    data class Decision(
        /** Home paints the theme image. False leaves the window clear for the system wallpaper. */
        val drawTheme: Boolean,
        /** Page swipes call `WallpaperManager.setWallpaperOffsets`, because that wallpaper is visible. */
        val forwardOffsets: Boolean,
        /**
         * A frost blur of the theme image would match the screen. False for another
         * app's live wallpaper: tiles keep the plain glass tint.
         */
        val frost: Boolean,
        /** Under the style flag. Null when the rest of the Style screen already says it. */
        val hint: String?,
    )

    /** [wallpaperPackage] is `wallpaperInfo.packageName`, null when the wallpaper isn't live. */
    fun kind(
        wallpaperPackage: String?,
        ownPackage: String,
    ): Kind =
        when (wallpaperPackage) {
            null -> Kind.Static
            ownPackage -> Kind.OwnLive
            else -> Kind.OtherLive
        }

    fun decide(
        kind: Kind,
        followSystem: Boolean,
    ): Decision {
        val showSystem = kind == Kind.OwnLive || (kind == Kind.OtherLive && followSystem)
        return Decision(
            drawTheme = !showSystem,
            forwardOffsets = showSystem,
            frost = !(kind == Kind.OtherLive && followSystem),
            hint = hint(kind, followSystem),
        )
    }

    private fun hint(
        kind: Kind,
        followSystem: Boolean,
    ): String? =
        when (kind) {
            Kind.OwnLive -> null
            Kind.OtherLive ->
                if (followSystem) {
                    "showing android's live wallpaper"
                } else {
                    "android has a live wallpaper; turn this on to show it"
                }
            Kind.Static -> if (followSystem) "no live wallpaper is set, so the theme image stays" else null
        }
}
