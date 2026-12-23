package com.music.bitchord.ui.player

import androidx.compose.runtime.Composable
import com.music.bitchord.sharedui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * What to call an output on screen.
 *
 * Bluetooth and USB devices carry their own name and keep it. The phone's own
 * speaker and a pair of wired headphones do not — `productName` gives the
 * *phone's* model for both, which is why the caption used to read "SM-S911B"
 * — so those get a label from here instead.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun outputLabel(device: AudioOutputDevice, accountName: String?): String = when {
    device.name.isNotBlank() -> device.name
    device.kind == AudioOutputKind.WIRED -> stringResource(Res.string.wired_headphones)
    device.kind == AudioOutputKind.USB -> stringResource(Res.string.usb_audio)
    device.kind == AudioOutputKind.HDMI -> stringResource(Res.string.hdmi_output)
    else -> stringResource(Res.string.this_phone)
}

@Composable
internal fun rememberAudioOutputName(accountName: String?): String {
    val outputs = rememberAudioOutputs()
    val active = outputs.firstOrNull { it.isActive }
        ?: return stringResource(Res.string.this_phone)
    return outputLabel(active, accountName)
}
