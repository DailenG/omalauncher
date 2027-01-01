package dev.omalauncher.overlay

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.math.hypot
import kotlin.math.roundToInt

data class BotEntry(
    val name: String,
    val id: String,
)

class ChatHeadStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_ENABLED, value) }

    var pinnedApp: String
        get() = prefs.getString(KEY_PINNED_APP, DEFAULT_PINNED_APP).orEmpty().ifBlank { DEFAULT_PINNED_APP }
        set(value) = prefs.edit { putString(KEY_PINNED_APP, value.trim().ifEmpty { DEFAULT_PINNED_APP }) }

    var pinnedCommand: String
        get() = prefs.getString(KEY_PINNED_COMMAND, DEFAULT_PINNED_COMMAND).orEmpty().ifBlank { DEFAULT_PINNED_COMMAND }
        set(value) = prefs.edit { putString(KEY_PINNED_COMMAND, value.trim().ifEmpty { DEFAULT_PINNED_COMMAND }) }

    var bubbleYFraction: Float
        get() = prefs.getFloat(KEY_BUBBLE_Y, DEFAULT_BUBBLE_Y).coerceIn(0.05f, 0.9f)
        set(value) = prefs.edit { putFloat(KEY_BUBBLE_Y, value.coerceIn(0.05f, 0.9f)) }

    var bubbleOnRight: Boolean
        get() = prefs.getBoolean(KEY_BUBBLE_RIGHT, true)
        set(value) = prefs.edit { putBoolean(KEY_BUBBLE_RIGHT, value) }

    var panelWidthDp: Int
        get() = prefs.getInt(KEY_PANEL_W_DP, DEFAULT_PANEL_W_DP).coerceIn(MIN_PANEL_W_DP, MAX_PANEL_W_DP)
        set(value) = prefs.edit { putInt(KEY_PANEL_W_DP, value.coerceIn(MIN_PANEL_W_DP, MAX_PANEL_W_DP)) }

    var panelHeightDp: Int
        get() = prefs.getInt(KEY_PANEL_H_DP, DEFAULT_PANEL_H_DP).coerceIn(MIN_PANEL_H_DP, MAX_PANEL_H_DP)
        set(value) = prefs.edit { putInt(KEY_PANEL_H_DP, value.coerceIn(MIN_PANEL_H_DP, MAX_PANEL_H_DP)) }

    var panelX: Int
        get() = prefs.getInt(KEY_PANEL_X, UNSET_POS)
        set(value) = prefs.edit { putInt(KEY_PANEL_X, value) }

    var panelY: Int
        get() = prefs.getInt(KEY_PANEL_Y, UNSET_POS)
        set(value) = prefs.edit { putInt(KEY_PANEL_Y, value) }

    var bots: List<BotEntry>
        get() = parseBots(prefs.getString(KEY_BOTS, null))
        set(value) = prefs.edit { putString(KEY_BOTS, serializeBots(value)) }

    var eyesEnabled: Boolean
        get() = prefs.getBoolean(KEY_EYES, true)
        set(value) = prefs.edit { putBoolean(KEY_EYES, value) }

    var eyeStyle: EyeStyle
        get() =
            ChatHeadEyes.style(
                prefs.getFloat(KEY_EYE_X, ChatHeadEyes.DEFAULT_STYLE.centerX),
                prefs.getFloat(KEY_EYE_Y, ChatHeadEyes.DEFAULT_STYLE.centerY),
                prefs.getFloat(KEY_EYE_SPACING, ChatHeadEyes.DEFAULT_STYLE.spacing),
                prefs.getFloat(KEY_EYE_SIZE, ChatHeadEyes.DEFAULT_STYLE.size),
            )
        set(value) =
            prefs.edit {
                putFloat(KEY_EYE_X, value.centerX)
                putFloat(KEY_EYE_Y, value.centerY)
                putFloat(KEY_EYE_SPACING, value.spacing)
                putFloat(KEY_EYE_SIZE, value.size)
            }

    var manualEyePlacement: Boolean
        get() = prefs.getBoolean(KEY_EYE_MANUAL, false)
        set(value) = prefs.edit { putBoolean(KEY_EYE_MANUAL, value) }

    var hideInImmersive: Boolean
        get() = prefs.getBoolean(KEY_HIDE_IMMERSIVE, true)
        set(value) = prefs.edit { putBoolean(KEY_HIDE_IMMERSIVE, value) }

    var hiddenApps: Set<String>
        get() = ChatHeadVisibility.parseApps(prefs.getString(KEY_HIDDEN_APPS, null))
        set(value) = prefs.edit { putString(KEY_HIDDEN_APPS, ChatHeadVisibility.serializeApps(ChatHeadVisibility.parseApps(value.joinToString(",")))) }

    companion object {
        const val PREFS = "chat_head"
        const val DEFAULT_PINNED_APP = "grok-bot"
        const val DEFAULT_PINNED_COMMAND = "grok-bot"
        const val DEFAULT_BUBBLE_Y = 0.28f
        const val DEFAULT_PANEL_W_DP = 340
        const val DEFAULT_PANEL_H_DP = 480
        const val MIN_PANEL_W_DP = 240
        const val MIN_PANEL_H_DP = 260
        const val MAX_PANEL_W_DP = 1200
        const val MAX_PANEL_H_DP = 1400
        const val UNSET_POS = Int.MIN_VALUE

        private const val KEY_ENABLED = "enabled"
        private const val KEY_PINNED_APP = "pinned_app"
        private const val KEY_PINNED_COMMAND = "pinned_command"
        private const val KEY_BUBBLE_Y = "bubble_y"
        private const val KEY_BUBBLE_RIGHT = "bubble_right"
        private const val KEY_PANEL_W_DP = "panel_w_dp"
        private const val KEY_PANEL_H_DP = "panel_h_dp"
        private const val KEY_PANEL_X = "panel_x"
        private const val KEY_PANEL_Y = "panel_y"
        private const val KEY_BOTS = "bots"
        private const val KEY_EYES = "eyes"
        private const val KEY_EYE_X = "eye_x"
        private const val KEY_EYE_Y = "eye_y"
        private const val KEY_EYE_SPACING = "eye_spacing"
        private const val KEY_EYE_SIZE = "eye_size"
        private const val KEY_HIDE_IMMERSIVE = "hide_immersive"
        private const val KEY_HIDDEN_APPS = "hidden_apps"
        private const val KEY_EYE_MANUAL = "eye_manual"

        
        fun buildBotUri(id: String): String? {
            val clean = id.trim()
            if (clean.isEmpty()) return null
            if (clean.any { it.code < 0x20 || it.code == 0x7F }) return null
            return "grokbot://app/v1/agent?id=${percentEncode(clean)}"
        }

        
        fun buildBotLaunchCommand(id: String): String? {
            val uri = buildBotUri(id) ?: return null
            return "grok-bot -- '$uri'"
        }

        
        fun matchesWindow(
            appId: String,
            title: String,
            query: String,
        ): Boolean {
            val q = query.trim()
            if (q.isEmpty()) return false
            if (appId.contains(q, ignoreCase = true) || title.contains(q, ignoreCase = true)) return true
            val normQ = normalize(q)
            if (normQ.isEmpty()) return false
            return normalize(appId).contains(normQ) || normalize(title).contains(normQ)
        }

        
        fun snapEdgeX(
            currentX: Int,
            bubbleWidth: Int,
            screenWidth: Int,
            margin: Int,
        ): Pair<Int, Boolean> {
            val centerX = currentX + bubbleWidth / 2
            val onRight = centerX >= screenWidth / 2
            val targetX = if (onRight) (screenWidth - bubbleWidth - margin).coerceAtLeast(margin) else margin
            return targetX to onRight
        }

        
        fun isInDismissZone(
            bubbleCenterX: Float,
            bubbleCenterY: Float,
            targetCenterX: Float,
            targetCenterY: Float,
            radius: Float,
        ): Boolean = hypot((bubbleCenterX - targetCenterX).toDouble(), (bubbleCenterY - targetCenterY).toDouble()) <= radius

        
        fun panelConfigureSize(
            surfaceW: Int,
            surfaceH: Int,
            outputScale: Int,
            committedLogicalW: Int,
            committedLogicalH: Int,
        ): Pair<Int, Int> {
            val scale = outputScale.coerceAtLeast(1)
            val baseW = (surfaceW / scale).coerceAtLeast(1)
            val baseH = (surfaceH / scale).coerceAtLeast(1)
            if (surfaceW <= 0 || surfaceH <= 0 || committedLogicalW <= 0 || committedLogicalH <= 0) {
                return baseW to baseH
            }
            if (committedLogicalW > baseW) {
                val targetH = (committedLogicalW.toFloat() * surfaceH / surfaceW).roundToInt().coerceAtLeast(baseH)
                return baseW to targetH
            }
            if (committedLogicalH > baseH) {
                val targetW = (committedLogicalH.toFloat() * surfaceW / surfaceH).roundToInt().coerceAtLeast(baseW)
                return targetW to baseH
            }
            return baseW to baseH
        }

        fun clampPanelSize(
            widthPx: Int,
            heightPx: Int,
            minW: Int,
            minH: Int,
            maxW: Int,
            maxH: Int,
        ): Pair<Int, Int> {
            val safeMaxW = maxOf(minW, maxW)
            val safeMaxH = maxOf(minH, maxH)
            return widthPx.coerceIn(minW, safeMaxW) to heightPx.coerceIn(minH, safeMaxH)
        }

        
        fun serializeBots(bots: List<BotEntry>): String =
            bots
                .mapNotNull { entry ->
                    val id = entry.id.trim()
                    val name = entry.name.trim().ifEmpty { id }
                    if (id.isEmpty()) null else "${escapeField(id)}\t${escapeField(name)}"
                }.joinToString("\n")

        fun parseBots(raw: String?): List<BotEntry> {
            if (raw.isNullOrBlank()) return emptyList()
            val seen = HashSet<String>()
            val out = ArrayList<BotEntry>()
            for (line in raw.lineSequence()) {
                if (line.isBlank()) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val id = unescapeField(line.substring(0, tab)).trim()
                val name = unescapeField(line.substring(tab + 1)).trim().ifEmpty { id }
                if (id.isNotEmpty() && seen.add(id)) {
                    out += BotEntry(name = name, id = id)
                }
            }
            return out
        }

        private fun normalize(value: String): String =
            buildString(value.length) {
                for (ch in value) {
                    if (ch.isLetterOrDigit()) append(ch.lowercaseChar())
                }
            }

        private fun percentEncode(value: String): String {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                val c = b.toInt() and 0xFF
                val unreserved =
                    (c in 'a'.code..'z'.code) ||
                        (c in 'A'.code..'Z'.code) ||
                        (c in '0'.code..'9'.code) ||
                        c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
                if (unreserved) {
                    sb.append(c.toChar())
                } else {
                    sb.append('%')
                    sb.append(HEX[c ushr 4])
                    sb.append(HEX[c and 0x0F])
                }
            }
            return sb.toString()
        }

        private fun escapeField(s: String): String =
            s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")

        private fun unescapeField(s: String): String {
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (val n = s[i + 1]) {
                        't' -> sb.append('\t')
                        'n' -> sb.append('\n')
                        '\\' -> sb.append('\\')
                        else -> sb.append(n)
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }

        private const val HEX = "0123456789ABCDEF"
    }
}
