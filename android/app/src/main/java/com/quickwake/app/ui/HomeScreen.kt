package com.quickwake.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickwake.app.core.*

@Composable
fun HomeScreen(
    state: AppUiState,
    onOpenDrawer: (DrawerTab) -> Unit,
    onOpenSettings: () -> Unit,
    onWakeClick: () -> Unit,
    onDraftNameChange: (String) -> Unit,
    onDraftMacChange: (String) -> Unit,
    onDraftIpChange: (String) -> Unit,
    onDraftPortChange: (String) -> Unit,
    onDraftProbePortChange: (String) -> Unit = {},
    onSaveDraft: () -> Unit,
    onNewDraft: () -> Unit,
    onSelectDevice: (SavedDevice) -> Unit,
    onModeChange: (WakeMode) -> Unit
) {
    val s = LocalStrings.current
    val activeList = remember(state.mode, state.savedDevices, state.serverDevices) {
        if (state.mode == WakeMode.SERVER && state.serverDevices.isNotEmpty()) {
            state.serverDevices
        } else {
            state.savedDevices
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                BrandMark(Modifier.size(38.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    BrandTitle(s.appTitle)
                    Text(
                        text = if (state.mode == WakeMode.DIRECT) {
                            s.subtitleDirect
                        } else {
                            state.activeServer?.let { "${s.subtitleServerPrefix}${it.name}" } ?: s.subtitleServerNone
                        },
                        fontSize = 12.5.sp,
                        color = Ink.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            CircleAction(icon = "menu", description = s.openMenuDesc) {
                onOpenDrawer(DrawerTab.SAVED)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Ink.Card.copy(alpha = 0.88f),
                modifier = Modifier.softShadow(20.dp, 0.06f, 5.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (state.mode == WakeMode.SERVER) Ink.Green else Ink.Blue)
                    )
                    Text(
                        text = state.draftName.ifBlank { state.draftMac.ifBlank { s.unnamedTarget } },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Ink.Dark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            HeroPowerButton(
                wakeState = state.wakeState,
                isWaitingOnline = state.isWaitingOnline,
                hostConfirmedOnline = state.hostConfirmedOnline,
                onClick = onWakeClick
            )

            Spacer(Modifier.height(14.dp))

            val statusColor = when (state.wakeState) {
                WakeVisualState.SUCCESS -> Ink.Green
                WakeVisualState.ERROR -> Ink.Danger
                else -> Ink.Muted
            }
            Text(
                text = s.tr(state.wakeStatusText),
                fontSize = 13.5.sp,
                fontWeight = if (state.wakeState == WakeVisualState.IDLE) FontWeight.Normal else FontWeight.Medium,
                color = statusColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (activeList.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    activeList.take(8).forEach { dev ->
                        val selected = dev.id == state.selectedDeviceId
                        Surface(
                            onClick = { onSelectDevice(dev) },
                            shape = RoundedCornerShape(17.dp),
                            color = if (selected) Ink.Blue else Ink.Card.copy(alpha = 0.88f),
                            modifier = Modifier.softShadow(17.dp, 0.06f, 4.dp)
                        ) {
                            Text(
                                text = dev.name.ifBlank { dev.mac },
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) Color.White else Ink.Muted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            TargetConfigCard(
                state = state,
                activeList = activeList,
                onDraftNameChange = onDraftNameChange,
                onDraftMacChange = onDraftMacChange,
                onDraftIpChange = onDraftIpChange,
                onDraftPortChange = onDraftPortChange,
                onDraftProbePortChange = onDraftProbePortChange,
                onSaveDraft = onSaveDraft,
                onNewDraft = onNewDraft,
                onOpenList = {
                    onOpenDrawer(
                        if (state.mode == WakeMode.SERVER) DrawerTab.SERVER_ONLINE else DrawerTab.SAVED
                    )
                }
            )

            Spacer(Modifier.height(18.dp))
        }

        BottomModeDock(
            mode = state.mode,
            activeServer = state.activeServer,
            serverConnected = state.serverConnected,
            onModeChange = onModeChange,
            onServerPillClick = onOpenSettings
        )
    }
}

@Composable
private fun HeroPowerButton(
    wakeState: WakeVisualState,
    isWaitingOnline: Boolean,
    hostConfirmedOnline: Boolean,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    val infinite = rememberInfiniteTransition(label = "wakePulse")
    val pulseScale by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    val topColor by animateColorAsState(
        targetValue = when (wakeState) {
            WakeVisualState.SUCCESS -> Color(0xFF6CA096)
            WakeVisualState.ERROR -> Color(0xFFD5717E)
            else -> Color(0xFF637CD1)
        },
        label = "btnTop"
    )
    val bottomColor by animateColorAsState(
        targetValue = when (wakeState) {
            WakeVisualState.SUCCESS -> Ink.Green
            WakeVisualState.ERROR -> Ink.Danger
            else -> Ink.Blue
        },
        label = "btnBottom"
    )

    Box(modifier = Modifier.size(192.dp), contentAlignment = Alignment.Center) {
        if (wakeState == WakeVisualState.SENDING || isWaitingOnline) {
            Box(
                modifier = Modifier
                    .size(174.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(Ink.Blue.copy(alpha = pulseAlpha))
            )
        }
        Box(
            modifier = Modifier
                .size(182.dp)
                .softShadow(91.dp, 0.11f, 10.dp)
                .clip(CircleShape)
                .background(Ink.Card.copy(alpha = 0.78f))
        )
        Box(
            modifier = Modifier
                .size(152.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(topColor, bottomColor)))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(name = "power", modifier = Modifier.size(48.dp), tint = Color.White, description = s.wakeBtnIdle)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        wakeState == WakeVisualState.SENDING -> s.wakeBtnSending
                        isWaitingOnline -> s.wakeBtnWaiting
                        hostConfirmedOnline -> s.wakeBtnOnline
                        wakeState == WakeVisualState.SUCCESS -> s.wakeBtnSuccess
                        wakeState == WakeVisualState.ERROR -> s.wakeBtnRetry
                        else -> s.wakeBtnIdle
                    },
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp
                )
            }
        }
    }
}

@Composable
private fun TargetConfigCard(
    state: AppUiState,
    activeList: List<SavedDevice>,
    onDraftNameChange: (String) -> Unit,
    onDraftMacChange: (String) -> Unit,
    onDraftIpChange: (String) -> Unit,
    onDraftPortChange: (String) -> Unit,
    onDraftProbePortChange: (String) -> Unit,
    onSaveDraft: () -> Unit,
    onNewDraft: () -> Unit,
    onOpenList: () -> Unit
) {
    val s = LocalStrings.current
    val selectedIdx = activeList.indexOfFirst { it.id == state.selectedDeviceId }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Ink.Card,
        modifier = Modifier
            .fillMaxWidth()
            .softShadow(26.dp, 0.10f, 9.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Ink.Blue))
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = state.draftName,
                    onValueChange = onDraftNameChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark),
                    cursorBrush = SolidColor(Ink.Blue),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.draftName.isEmpty()) {
                            Text(s.namePlaceholder, fontSize = 15.sp, color = Ink.Muted)
                        }
                        inner()
                    }
                )
                Spacer(Modifier.width(8.dp))
                Glyph("edit", modifier = Modifier.size(16.dp), tint = Ink.Muted)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (selectedIdx >= 0) "${selectedIdx + 1}/${activeList.size}" else s.counterNew,
                    fontSize = 12.sp,
                    color = Ink.Muted
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = Ink.Line)

            FlatField(
                label = s.labelMac,
                value = state.draftMac,
                placeholder = "AA:BB:CC:DD:EE:FF",
                onValueChange = onDraftMacChange,
                mono = true
            )

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlatField(
                    label = s.labelIp,
                    value = state.draftIp,
                    placeholder = "255.255.255.255",
                    onValueChange = onDraftIpChange,
                    mono = true,
                    modifier = Modifier.weight(1f)
                )
                FlatField(
                    label = s.labelPort,
                    value = state.draftPort,
                    placeholder = "9",
                    onValueChange = onDraftPortChange,
                    mono = true,
                    numeric = true,
                    modifier = Modifier.width(68.dp)
                )
                FlatField(
                    label = s.labelProbePort,
                    value = state.draftProbePort,
                    placeholder = s.probePortPh,
                    onValueChange = onDraftProbePortChange,
                    mono = true,
                    numeric = true,
                    modifier = Modifier.width(72.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = onSaveDraft,
                        shape = RoundedCornerShape(16.dp),
                        color = Ink.Blue.copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Glyph("check", modifier = Modifier.size(16.dp), tint = Ink.Blue)
                            Text(
                                text = if (selectedIdx >= 0) s.btnUpdateDevice else s.btnSaveDevice,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Ink.Blue
                            )
                        }
                    }

                    Surface(
                        onClick = onOpenList,
                        shape = RoundedCornerShape(16.dp),
                        color = Ink.Pale
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Glyph(
                                if (state.mode == WakeMode.SERVER) "globe" else "clock",
                                modifier = Modifier.size(16.dp),
                                tint = Ink.Dark
                            )
                            Text(
                                text = if (state.mode == WakeMode.SERVER) s.btnServerDevices else s.btnSavedList,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Ink.Dark
                            )
                        }
                    }
                }

                Surface(
                    onClick = onNewDraft,
                    shape = CircleShape,
                    color = Ink.Pale,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Glyph("plus", modifier = Modifier.size(17.dp), tint = Ink.Muted, description = s.newDeviceDesc)
                    }
                }
            }
        }
    }
}

@Composable
private fun FlatField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    numeric: Boolean = false
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = Ink.Muted,
            modifier = Modifier.padding(start = 2.dp, bottom = 5.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Ink.Pale)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Ascii
                ),
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif,
                    color = Ink.Dark
                ),
                cursorBrush = SolidColor(Ink.Blue),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 13.5.sp,
                            fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif,
                            color = Color(0xFF9DA4B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    inner()
                }
            )
        }
    }
}

@Composable
private fun BottomModeDock(
    mode: WakeMode,
    activeServer: ServerProfile?,
    serverConnected: Boolean,
    onModeChange: (WakeMode) -> Unit,
    onServerPillClick: () -> Unit
) {
    val s = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (mode == WakeMode.SERVER) {
            Surface(
                onClick = onServerPillClick,
                shape = RoundedCornerShape(999.dp),
                color = Ink.Card.copy(alpha = 0.92f),
                modifier = Modifier.softShadow(16.dp, 0.06f, 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    activeServer == null -> Ink.Danger
                                    serverConnected -> Ink.Green
                                    else -> Ink.Blue
                                }
                            )
                    )
                    Text(
                        text = activeServer?.let { "${it.name}${s.serverPillSwitchSuffix}" } ?: s.serverPillConfigure,
                        fontSize = 12.5.sp,
                        color = Ink.Dark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Ink.Card.copy(alpha = 0.92f),
            modifier = Modifier
                .fillMaxWidth()
                .softShadow(22.dp, 0.09f, 7.dp)
        ) {
            Row(
                modifier = Modifier.padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ModeSegmentButton(
                    text = s.modeDirect,
                    icon = "wifi",
                    selected = mode == WakeMode.DIRECT,
                    modifier = Modifier.weight(1f),
                    onClick = { onModeChange(WakeMode.DIRECT) }
                )
                ModeSegmentButton(
                    text = s.modeServer,
                    icon = "globe",
                    selected = mode == WakeMode.SERVER,
                    modifier = Modifier.weight(1f),
                    onClick = { onModeChange(WakeMode.SERVER) }
                )
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    text: String,
    icon: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(17.dp),
        color = if (selected) Ink.Blue else Color.Transparent,
        modifier = modifier.height(40.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Glyph(name = icon, modifier = Modifier.size(16.dp), tint = if (selected) Color.White else Ink.Muted)
            Spacer(Modifier.width(7.dp))
            Text(
                text = text,
                fontSize = 13.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) Color.White else Ink.Muted
            )
        }
    }
}
