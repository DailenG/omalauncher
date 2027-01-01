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
