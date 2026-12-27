package com.music.bitchord.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.playback.cast.DiscoveredTv
import com.music.bitchord.playback.cast.TvCastState
import com.music.bitchord.playback.cast.TvKaraokeServer
import com.music.bitchord.nfc.NfcRoleOverride
import com.music.bitchord.nfc.NfcTapController
import com.music.bitchord.nfc.NfcTapSync
import com.music.bitchord.nfc.NfcWarpPhase
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

@Composable
fun CastDialog(
    hazeState: HazeState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cast by CastController.state.collectAsStateWithLifecycle()
    val tvState by TvKaraokeServer.state.collectAsStateWithLifecycle()
    val nfcUi by NfcTapController.ui.collectAsStateWithLifecycle()
    val nfcIncoming by NfcTapController.incoming.collectAsStateWithLifecycle()
    val nfcWarp by NfcTapController.warp.collectAsStateWithLifecycle()
    val tapSync by NfcTapSync.session.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    var picked by remember { mutableStateOf(false) }

    DisposableEffect(cast.supported) {
        val stop = if (cast.supported) CastController.discover(active = true) else ({})
        onDispose(stop)
    }
    LaunchedEffect(Unit) {
        TvKaraokeServer.scanTvs(context)
    }
    LaunchedEffect(nfcIncoming, nfcWarp.phase) {
        if (nfcIncoming != null || nfcWarp.phase == NfcWarpPhase.BURST) onDismiss()
    }
    LaunchedEffect(cast.connectedName, picked) {
        if (picked && cast.connectedName != null) onDismiss()
    }

    AudioPopupCard(
        hazeState = hazeState,
        title = stringResource(R.string.cast_dialog_title),
        subtitle = "TV Karaoke Display & Google Cast",
        doneLabel = stringResource(R.string.done),
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxWidth()) {
            PipelineRule(Modifier)
            NfcTapShareSection(
                supported = nfcUi.supported,
                enabled = nfcUi.enabled,
                effectiveSending = nfcUi.effectiveSending,
                roleOverride = nfcUi.roleOverride,
                statusDetail = nfcUi.statusDetail,
                syncActive = tapSync.active,
                syncPeerName = tapSync.peerName,
                syncIsHost = tapSync.isHost,
                onSelectRole = { role ->
                    haptics.play(Haptic.Select)
                    NfcTapController.setRoleOverride(context, role)
                    NfcTapController.findActivity(context)?.let { NfcTapController.syncReaderMode(it, active = true, force = true) }
                },
                onPreviewWarp = {
                    haptics.play(Haptic.Select)
                    NfcTapController.triggerPreviewWarp(context, asSender = nfcUi.effectiveSending)
                    onDismiss()
                },
                onLeaveSync = {
                    haptics.play(Haptic.Select)
                    NfcTapSync.disconnect()
                    NfcTapController.dismissBanner()
                },
            )
            PipelineRule(Modifier)
            TvKaraokeSection(
                state = tvState,
                onStart = {
                    haptics.play(Haptic.Select)
                    scope.launch {
                        TvKaraokeServer.start().onFailure { err ->
                            Toast.makeText(context, err.message ?: "Failed to start TV Karaoke", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onStop = {
                    haptics.play(Haptic.Select)
                    TvKaraokeServer.stop()
                },
                onToggleAudioMode = { tvAudio ->
                    haptics.play(Haptic.Select)
                    TvKaraokeServer.setTvAudioMode(tvAudio)
                },
                onCopyUrl = { url ->
                    haptics.play(Haptic.Select)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Sentinel TV URL", url))
                    Toast.makeText(context, "Copied TV URL", Toast.LENGTH_SHORT).show()
                },
                onScan = {
                    haptics.play(Haptic.Select)
                    TvKaraokeServer.scanTvs(context)
                },
                onLaunchTv = { tv ->
                    haptics.play(Haptic.Select)
                    TvKaraokeServer.launchOnTv(context, tv)
                },
            )
            PipelineRule(Modifier)
            SectionHeader(label = "GOOGLE CAST")
            if (cast.devices.isEmpty()) {
                SearchingRow()
            } else {
                cast.devices.forEach { device ->
                    CastDeviceRow(
                        name = device.name,
                        connecting = device.connecting,
                        connected = cast.casting && device.connected,
                        onClick = {
                            if (!device.connected) {
                                haptics.play(Haptic.Select)
                                picked = true
                                CastController.connect(device.id)
                            }
                        },
                    )
                    PipelineRule(Modifier.padding(start = 56.dp))
                }
            }
            if (cast.casting) {
                CastActionRow(
                    label = stringResource(R.string.cast_stop),
                    onClick = {
                        haptics.play(Haptic.Select)
                        CastController.disconnect(resumeHere = true)
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun NfcTapShareSection(
    supported: Boolean,
    enabled: Boolean,
    effectiveSending: Boolean,
    roleOverride: NfcRoleOverride,
    statusDetail: String,
    syncActive: Boolean,
    syncPeerName: String,
    syncIsHost: Boolean,
    onSelectRole: (NfcRoleOverride) -> Unit,
    onPreviewWarp: () -> Unit,
    onLeaveSync: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Nfc,
                    contentDescription = null,
                    tint = when {
                        syncActive -> Color(0xFF4ADE80)
                        supported && enabled -> Color.White
                        else -> Color.White.copy(alpha = 0.5f)
                    },
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "NFC Tap-to-Share",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = Color.White,
                )
                Text(
                    text = when {
                        syncActive -> {
                            val peer = syncPeerName.ifBlank { "Nearby phone" }
                            if (syncIsHost) "Syncing live with $peer" else "Listening with $peer"
                        }
                        !supported -> "NFC hardware not detected"
                        !enabled -> "Turn on NFC in system settings"
                        statusDetail.isNotBlank() -> statusDetail
                        effectiveSending -> "Touch phones top-to-top • Sharing"
                        else -> "Touch phones top-to-top • Receiving"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (syncActive) Color(0xFFFF6B63).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = if (syncActive) onLeaveSync else onPreviewWarp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (syncActive) "Leave" else "Preview",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = if (syncActive) Color(0xFFFF837C) else Color.White,
                )
            }
        }
        if (supported) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                NfcRolePill("Auto", roleOverride == NfcRoleOverride.AUTO, { onSelectRole(NfcRoleOverride.AUTO) }, Modifier.weight(1f))
                NfcRolePill("Share", roleOverride == NfcRoleOverride.SEND, { onSelectRole(NfcRoleOverride.SEND) }, Modifier.weight(1f))
                NfcRolePill("Receive", roleOverride == NfcRoleOverride.RECEIVE, { onSelectRole(NfcRoleOverride.RECEIVE) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NfcRolePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.W600 else FontWeight.Normal,
            ),
            color = Color.White.copy(alpha = if (selected) 1f else 0.6f),
        )
    }
}

@Composable
private fun TvKaraokeSection(
    state: TvCastState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onToggleAudioMode: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit,
    onScan: () -> Unit,
    onLaunchTv: (DiscoveredTv) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = if (state.active) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "TV Karaoke Display",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = Color.White,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.active) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF4ADE80)),
                        )
                    }
                    Text(
                        text = when {
                            state.active && state.connectedClients > 0 ->
                                "${state.connectedClients} TV connected"
                            state.active -> "Live on Wi-Fi • Waiting for TV"
                            else -> "Samsung & Smart TVs (local Wi-Fi)"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (state.active) Color(0xFFFF6B63).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.14f))
                    .clickable(onClick = if (state.active) onStop else onStart)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (state.active) "Stop" else "Start",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = if (state.active) Color(0xFFFF837C) else Color.White,
                )
            }
        }

        if (state.active && !state.url.isNullOrBlank()) {
            val url = state.url
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCode(
                    content = url,
                    size = 144.dp,
                    quietZone = 10.dp,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { onCopyUrl(url) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.W600,
                        ),
                        color = Color.White.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    AudioModePill(
                        label = "Phone / Soundbar",
                        selected = !state.tvAudioMode,
                        icon = Icons.Rounded.PhoneAndroid,
                        onClick = { onToggleAudioMode(false) },
                        modifier = Modifier.weight(1f),
                    )
                    AudioModePill(
                        label = "TV Speakers",
                        selected = state.tvAudioMode,
                        icon = Icons.Rounded.VolumeUp,
                        onClick = { onToggleAudioMode(true) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "SMART TVS ON WI-FI",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.W700,
                    letterSpacing = 0.8.sp,
                ),
                color = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.weight(1f),
            )
            if (state.discovering) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(14.dp),
                    color = Color.White.copy(alpha = 0.7f),
                    strokeWidth = 1.6.dp,
                )
            } else {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onScan)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Scan",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
            }
        }

        if (state.discoveredTvs.isNotEmpty()) {
            state.discoveredTvs.forEach { tv ->
                val launching = state.launchingTvId == tv.id
                val launched = state.connectedTvName == tv.name
                TvDeviceRow(
                    tv = tv,
                    launching = launching,
                    launched = launched,
                    onClick = { onLaunchTv(tv) },
                )
            }
        } else if (!state.discovering) {
            Text(
                text = "Tap Start to show the QR code, or Scan to find your Samsung TV.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = Color.White.copy(alpha = 0.52f),
            )
        }

        val feedback = state.error ?: state.statusMessage
        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                color = if (state.error != null) Color(0xFFFF837C) else Color.White.copy(alpha = 0.65f),
            )
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun AudioModePill(
    label: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (selected) 1f else 0.55f),
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.W600 else FontWeight.Normal,
            ),
            color = Color.White.copy(alpha = if (selected) 1f else 0.62f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TvDeviceRow(
    tv: DiscoveredTv,
    launching: Boolean,
    launched: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = null,
                tint = Color.White.copy(alpha = if (tv.isSamsung || launched) 0.96f else 0.72f),
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = tv.name,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 14.5.sp,
                    fontWeight = if (launched) FontWeight.W600 else FontWeight.Normal,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                if (tv.isSamsung) append("Samsung Tizen")
                else if (!tv.model.isNullOrBlank()) append(tv.model)
                else append("Smart TV")
                append(" • ")
                append(tv.host)
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = Color.White.copy(alpha = 0.54f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            launching -> CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                color = Color.White.copy(alpha = 0.8f),
                strokeWidth = 1.6.dp,
            )
            launched -> Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color(0xFF4ADE80),
                modifier = Modifier.size(17.dp),
            )
            else -> Text(
                text = "Open",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.W600,
                ),
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun SectionHeader(label: String) {
    Text(
        text = label,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.W700,
            letterSpacing = 0.8.sp,
        ),
        color = Color.White.copy(alpha = 0.45f),
    )
}

@Composable
private fun CastDeviceRow(
    name: String,
    connecting: Boolean,
    connected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (connected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                contentDescription = null,
                tint = Color.White.copy(alpha = if (connected) 1f else 0.8f),
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = if (connected) FontWeight.W600 else FontWeight.Normal,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (connecting || connected) {
                Text(
                    text = stringResource(
                        if (connecting) R.string.cast_device_connecting else R.string.cast_device_connected,
                    ),
                    modifier = Modifier.padding(top = 1.dp),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = Color.White.copy(alpha = 0.6f),
                )
            }
        }
        when {
            connecting -> CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = Color.White.copy(alpha = 0.8f),
                strokeWidth = 1.75.dp,
            )
            connected -> Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SearchingRow() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = Color.White.copy(alpha = 0.7f),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.cast_searching),
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
            color = Color.White,
        )
        Text(
            text = stringResource(R.string.cast_searching_hint),
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = Color.White.copy(alpha = 0.56f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CastActionRow(label: String, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.W600,
            ),
            color = Color(0xFFFF6B63),
        )
    }
}
