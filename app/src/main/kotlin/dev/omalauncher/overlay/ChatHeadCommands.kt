package dev.omalauncher.overlay

import dev.omalauncher.ScreenAgent
import dev.omalauncher.linux.PhoneAnswer
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.bool

class ChatHeadCommands(
    private val chatHead: ChatHeadController,
) {
    fun handle(args: List<String>): PhoneAnswer {
        if (!chatHead.available) {
            return PhoneAnswer.Error("chathead is only available in the FOSS build")
        }
        val cmd = args.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return PhoneAnswer.Ok(status())
        return when (cmd) {
            "status" -> PhoneAnswer.Ok(status())
            "on" -> {
                if (!chatHead.hasPermission) {
                    return PhoneAnswer.Denied("draw over other apps permission is not granted; allow it in Omalauncher Settings > Permissions")
                }
                chatHead.enable()
                PhoneAnswer.Ok(status())
            }
            "off" -> {
                chatHead.disable()
                PhoneAnswer.Ok(status())
            }
            "open" -> {
                if (!chatHead.hasPermission) {
                    return PhoneAnswer.Denied("draw over other apps permission is not granted; allow it in Omalauncher Settings > Permissions")
                }
                chatHead.expand()
                PhoneAnswer.Ok(status())
            }
            "close" -> {
                chatHead.collapse()
                PhoneAnswer.Ok(status())
            }
            "pulse" -> {
                if (!chatHead.running) return PhoneAnswer.Error("chathead is not running")
                chatHead.pulse()
                PhoneAnswer.Ok(status())
            }
            "pin" -> {
                val app = args.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: return PhoneAnswer.Usage("chathead pin <app-match> [launch-command]")
                val launchCmd = args.getOrNull(2)?.takeIf { it.isNotBlank() }
                chatHead.setPinned(app, launchCmd)
                PhoneAnswer.Ok(status())
            }
            "bots" -> handleBots(args.drop(1))
            "eyes" -> handleEyes(args.drop(1))
            "immersive" -> handleImmersive(args.drop(1))
            "hide-apps" -> handleHideApps(args.drop(1))
            else -> PhoneAnswer.Usage(USAGE)
        }
    }

    private fun onOff(value: String?): Boolean? =
        when (value?.lowercase()) {
            "on", "true", "1" -> true
            "off", "false", "0" -> false
            else -> null
        }

    private fun handleEyes(args: List<String>): PhoneAnswer {
        val store = chatHead.store
        val sub = args.firstOrNull()?.takeIf { it.isNotEmpty() }
        if (sub == null) return PhoneAnswer.Ok(status())
        if (sub == "place") {
            val nums = args.drop(1).map { it.toFloatOrNull() }
            if (args.getOrNull(1) == "auto") {
                store.manualEyePlacement = false
                chatHead.refreshAppearance()
                return PhoneAnswer.Ok(status())
            }
            if (nums.size != 4 || nums.any { it == null }) return PhoneAnswer.Usage("chathead eyes place <center-x> <center-y> <spacing> <size> | auto")
            store.eyeStyle = ChatHeadEyes.style(nums[0]!!, nums[1]!!, nums[2]!!, nums[3]!!)
            store.manualEyePlacement = true
            chatHead.refreshAppearance()
            return PhoneAnswer.Ok(status())
        }
        val on = onOff(sub) ?: return PhoneAnswer.Usage("chathead eyes [on | off | place <center-x> <center-y> <spacing> <size> | place auto]")
        store.eyesEnabled = on
        chatHead.refreshAppearance()
        return PhoneAnswer.Ok(status())
    }

    private fun handleImmersive(args: List<String>): PhoneAnswer {
        val sub = args.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return PhoneAnswer.Ok(status())
        val on = onOff(sub) ?: return PhoneAnswer.Usage("chathead immersive [on | off]")
        chatHead.store.hideInImmersive = on
        chatHead.refreshAppearance()
        return PhoneAnswer.Ok(status())
    }

    private fun handleHideApps(args: List<String>): PhoneAnswer {
        val store = chatHead.store
        val sub = args.firstOrNull()?.takeIf { it.isNotEmpty() } ?: "list"
        when (sub) {
            "list" -> Unit
            "add" -> {
                val apps = ChatHeadVisibility.parseApps(args.drop(1).joinToString(","))
                if (apps.isEmpty()) return PhoneAnswer.Usage("chathead hide-apps add <package> [package...]")
                store.hiddenApps = store.hiddenApps + apps
            }
            "remove" -> {
                val apps = ChatHeadVisibility.parseApps(args.drop(1).joinToString(","))
                if (apps.isEmpty()) return PhoneAnswer.Usage("chathead hide-apps remove <package> [package...]")
                store.hiddenApps = store.hiddenApps - apps
            }
            "set" -> store.hiddenApps = ChatHeadVisibility.parseApps(args.drop(1).joinToString(","))
            "clear" -> store.hiddenApps = emptySet()
            else -> return PhoneAnswer.Usage("chathead hide-apps [list | add <package...> | remove <package...> | set <package...> | clear]")
        }
        chatHead.refreshAppearance()
        return PhoneAnswer.Ok(Lst(store.hiddenApps.map { Str(it) }))
    }

    private fun handleBots(args: List<String>): PhoneAnswer {
        val sub = args.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return PhoneAnswer.Ok(botsValue())
        return when (sub) {
            "list" -> PhoneAnswer.Ok(botsValue())
            "add" -> {
                val name = args.getOrNull(1)?.takeIf { it.isNotBlank() }
                val id = args.getOrNull(2)?.takeIf { it.isNotBlank() }
                if (name == null || id == null) return PhoneAnswer.Usage("chathead bots add <name> <agent-id>")
                if (!chatHead.addBot(name, id)) return PhoneAnswer.Usage("chathead bots add: invalid agent id")
                PhoneAnswer.Ok(botsValue())
            }
            "remove" -> {
                val id = args.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: return PhoneAnswer.Usage("chathead bots remove <agent-id>")
                if (!chatHead.removeBot(id)) return PhoneAnswer.Error("no bot with id '$id'")
                PhoneAnswer.Ok(botsValue())
            }
            "clear" -> {
                chatHead.clearBots()
                PhoneAnswer.Ok(botsValue())
            }
            else -> PhoneAnswer.Usage("chathead bots [list | add <name> <agent-id> | remove <agent-id> | clear]")
        }
    }

    private fun status(): Obj =
        Obj(
            mapOf(
                "available" to bool(chatHead.available),
                "permission" to bool(chatHead.hasPermission),
                "enabled" to bool(chatHead.enabled),
                "running" to bool(chatHead.running),
                "expanded" to bool(chatHead.expanded),
                "pinnedApp" to Str(chatHead.pinnedApp),
                "pinnedCommand" to Str(chatHead.pinnedCommand),
                "bots" to botsValue(),
                "eyes" to bool(chatHead.store.eyesEnabled),
                "manualEyePlacement" to bool(chatHead.store.manualEyePlacement),
                "hideInImmersive" to bool(chatHead.store.hideInImmersive),
                "hiddenApps" to Lst(chatHead.store.hiddenApps.map { Str(it) }),
                "screenReaderOn" to bool(ScreenAgent.on),
            ),
        )

    private fun botsValue(): Lst =
        Lst(
            chatHead.bots.map { bot ->
                Obj(
                    mapOf(
                        "name" to Str(bot.name),
                        "id" to Str(bot.id),
                    ),
                )
            },
        )

    companion object {
        const val USAGE = "chathead [status | on | off | open | close | pulse | pin <app> [cmd] | bots ... | eyes ... | immersive on|off | hide-apps ...]"
    }
}
