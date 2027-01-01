package dev.omalauncher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.card
import dev.omalauncher.ui.laysOutTextBeforeKeys

@Composable
internal fun ChatHeadSection(runtime: Runtime) {
    val chatHead = runtime.chatHead
    val on = chatHead.enabled && chatHead.hasPermission
    val subtitle =
        when {
            !chatHead.hasPermission -> stringResource(R.string.chathead_settings_needs_permission)
            on -> stringResource(R.string.chathead_settings_on, chatHead.pinnedApp)
            else -> stringResource(R.string.chathead_settings_off)
        }

    SwitchRow(
        title = stringResource(R.string.chathead_settings_title),
        status = subtitle,
        on = on,
        turnOn = {
            if (!chatHead.hasPermission) {
                chatHead.openOverlayPermissionSettings()
            } else {
                chatHead.enable()
            }
        },
        turnOff = { chatHead.disable() },
    )

    Spacer(Modifier.height(8.dp))

    var pinnedAppInput by remember(chatHead.pinnedApp) { mutableStateOf(chatHead.pinnedApp) }
    var pinnedCmdInput by remember(chatHead.pinnedCommand) { mutableStateOf(chatHead.pinnedCommand) }
    var botNameInput by remember { mutableStateOf("") }
    var botIdInput by remember { mutableStateOf("") }
    val store = chatHead.store
    var eyesOn by remember { mutableStateOf(store.eyesEnabled) }
    var immersiveHide by remember { mutableStateOf(store.hideInImmersive) }
    val style = store.eyeStyle
    var eyeX by remember { mutableStateOf(style.centerX.toString()) }
    var eyeY by remember { mutableStateOf(style.centerY.toString()) }
    var eyeSpacing by remember { mutableStateOf(style.spacing.toString()) }
    var eyeSize by remember { mutableStateOf(style.size.toString()) }
    var hiddenAppsInput by remember { mutableStateOf(store.hiddenApps.joinToString(", ")) }
    var hiddenAppsShown by remember { mutableStateOf(store.hiddenApps.joinToString(", ")) }

    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            stringResource(R.string.chathead_pinned_heading),
            style = Mono.copy(fontSize = TextSize.Item),
        )
        SettingsInputRow(
            label = stringResource(R.string.chathead_pinned_app_label),
            value = pinnedAppInput,
            onValueChange = { pinnedAppInput = it },
        )
        SettingsInputRow(
            label = stringResource(R.string.chathead_pinned_cmd_label),
            value = pinnedCmdInput,
            onValueChange = { pinnedCmdInput = it },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallChipButton(stringResource(R.string.chathead_save)) {
                chatHead.setPinned(pinnedAppInput, pinnedCmdInput)
            }
            if (chatHead.running) {
                SmallChipButton(stringResource(R.string.chathead_test_pulse)) {
                    chatHead.pulse()
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        BasicText(
            stringResource(R.string.chathead_bots_heading),
            style = Mono.copy(fontSize = TextSize.Item),
        )
        BasicText(
            stringResource(R.string.chathead_bots_hint),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        for (bot in chatHead.bots) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(bot.name, style = Mono.copy(fontSize = TextSize.Small))
                    BasicText(bot.id, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                }
                SmallChipButton(stringResource(R.string.chathead_remove)) {
                    chatHead.removeBot(bot.id)
                }
            }
        }
        SettingsInputRow(
            label = stringResource(R.string.chathead_bot_name_label),
            value = botNameInput,
            onValueChange = { botNameInput = it },
        )
        SettingsInputRow(
            label = stringResource(R.string.chathead_bot_id_label),
            value = botIdInput,
            onValueChange = { botIdInput = it },
        )
        SmallChipButton(stringResource(R.string.chathead_add_bot)) {
            if (chatHead.addBot(botNameInput, botIdInput)) {
                botNameInput = ""
                botIdInput = ""
            }
        }
    }

    Spacer(Modifier.height(8.dp))

    SwitchRow(
        title = stringResource(R.string.chathead_eyes_title),
        status = stringResource(R.string.chathead_eyes_status),
        on = eyesOn,
        turnOn = {
            store.eyesEnabled = true
            eyesOn = true
            chatHead.refreshAppearance()
        },
        turnOff = {
            store.eyesEnabled = false
            eyesOn = false
            chatHead.refreshAppearance()
        },
    )

    Spacer(Modifier.height(8.dp))

    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            stringResource(R.string.chathead_eye_place_heading),
            style = Mono.copy(fontSize = TextSize.Item),
        )
        BasicText(
            stringResource(R.string.chathead_eye_place_hint),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        SettingsInputRow(stringResource(R.string.chathead_eye_x_label), eyeX) { eyeX = it }
        SettingsInputRow(stringResource(R.string.chathead_eye_y_label), eyeY) { eyeY = it }
        SettingsInputRow(stringResource(R.string.chathead_eye_spacing_label), eyeSpacing) { eyeSpacing = it }
        SettingsInputRow(stringResource(R.string.chathead_eye_size_label), eyeSize) { eyeSize = it }
        SmallChipButton(stringResource(R.string.chathead_save)) {
            val x = eyeX.toFloatOrNull()
            val y = eyeY.toFloatOrNull()
            val spacing = eyeSpacing.toFloatOrNull()
            val size = eyeSize.toFloatOrNull()
            if (x != null && y != null && spacing != null && size != null) {
                store.eyeStyle = dev.omalauncher.overlay.ChatHeadEyes.style(x, y, spacing, size)
                store.manualEyePlacement = true
                chatHead.refreshAppearance()
            }
        }
        SmallChipButton(stringResource(R.string.chathead_eye_auto)) {
            store.manualEyePlacement = false
            chatHead.refreshAppearance()
        }
    }

    Spacer(Modifier.height(8.dp))

    SwitchRow(
        title = stringResource(R.string.chathead_immersive_title),
        status = stringResource(R.string.chathead_immersive_status),
        on = immersiveHide,
        turnOn = {
            store.hideInImmersive = true
            immersiveHide = true
            chatHead.refreshAppearance()
        },
        turnOff = {
            store.hideInImmersive = false
            immersiveHide = false
            chatHead.refreshAppearance()
        },
    )

    Spacer(Modifier.height(8.dp))

    Column(Modifier.card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            stringResource(R.string.chathead_hide_apps_heading),
            style = Mono.copy(fontSize = TextSize.Item),
        )
        BasicText(
            stringResource(R.string.chathead_hide_apps_hint),
            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
        )
        SettingsInputRow(stringResource(R.string.chathead_hide_apps_label), hiddenAppsInput) { hiddenAppsInput = it }
        SmallChipButton(stringResource(R.string.chathead_save)) {
            store.hiddenApps = dev.omalauncher.overlay.ChatHeadVisibility.parseApps(hiddenAppsInput)
            hiddenAppsShown = store.hiddenApps.joinToString(", ")
            hiddenAppsInput = hiddenAppsShown
            chatHead.refreshAppearance()
        }
        if (hiddenAppsShown.isNotEmpty()) {
            BasicText(hiddenAppsShown, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        }
    }
}

@Composable
private fun SettingsInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(label, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Small),
            cursorBrush = SolidColor(Palette.accent),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .laysOutTextBeforeKeys()
                    .background(Palette.background, RoundedCornerShape(6.dp))
                    .border(1.dp, Palette.muted.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun SmallChipButton(
    label: String,
    onClick: () -> Unit,
) {
    BasicText(
        text = label,
        style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small),
        modifier =
            Modifier
                .border(1.dp, Palette.accent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}
