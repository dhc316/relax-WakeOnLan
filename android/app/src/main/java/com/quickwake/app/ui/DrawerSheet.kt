package com.quickwake.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickwake.app.core.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DrawerSheet(
    state: AppUiState,
    initialTab: DrawerTab,
    onClose: () -> Unit,
    onNewDevice: () -> Unit,
    onSelectSaved: (SavedDevice) -> Unit,
    onPinQuickAction: (SavedDevice) -> Unit = {},
    onRenameSaved: (SavedDevice) -> Unit,
    onDeleteSaved: (SavedDevice) -> Unit,
    onSelectOnline: (OnlineLanDevice) -> Unit,
    onWakeOnline: (OnlineLanDevice) -> Unit,
    onRefreshServer: (Boolean) -> Unit,
    onRewakeHistory: (WakeHistoryItem) -> Unit,
    onClearHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val s = LocalStrings.current
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var query by remember { mutableStateOf("") }
    val timeFormatter = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.86f),
        shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        color = Ink.Drawer
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    BrandMark(Modifier.size(36.dp))
                    Spacer(Modifier.width(10.dp))
                    BrandTitle(s.appTitle)
                }
                CircleAction(icon = "close", description = s.closeDesc) { onClose() }
            }

            Spacer(Modifier.height(18.dp))

            PrimaryPillButton(
                text = s.btnNewDevice,
                icon = "plus",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onNewDevice()
                    onClose()
                }
            )

            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.78f))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph("search", modifier = Modifier.size(17.dp), tint = Ink.Muted)
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 14.sp, color = Ink.Dark),
                        cursorBrush = SolidColor(Ink.Blue),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(s.searchPlaceholder, fontSize = 13.5.sp, color = Ink.Muted)
                            }
                            inner()
                        }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Ink.Pale)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DrawerTabButton(s.tabSaved, activeTab == DrawerTab.SAVED, Modifier.weight(1f)) {
                    activeTab = DrawerTab.SAVED
                }
                DrawerTabButton(s.tabServer, activeTab == DrawerTab.SERVER_ONLINE, Modifier.weight(1f)) {
                    activeTab = DrawerTab.SERVER_ONLINE
                    if (state.onlineLanDevices.isEmpty() && state.activeServer != null) {
                        onRefreshServer(false)
                    }
                }
                DrawerTabButton(s.tabHistory, activeTab == DrawerTab.HISTORY, Modifier.weight(1f)) {
                    activeTab = DrawerTab.HISTORY
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = when (activeTab) {
                        DrawerTab.SAVED -> "${s.sectionSaved} (${state.savedDevices.size})"
                        DrawerTab.SERVER_ONLINE -> "${s.sectionServer} (${state.serverDevices.size + state.onlineLanDevices.size})"
                        DrawerTab.HISTORY -> "${s.sectionHistory} (${state.history.size})"
                    },
                    fontSize = 12.5.sp,
                    color = Ink.Muted
                )
                when (activeTab) {
                    DrawerTab.SERVER_ONLINE -> {
                        Text(
                            text = if (state.isScanningLan) s.scanningLan else s.scanLan,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Ink.Blue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !state.isScanningLan) { onRefreshServer(true) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    DrawerTab.HISTORY -> if (state.history.isNotEmpty()) {
                        Text(
                            text = s.clear,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Ink.Blue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onClearHistory() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    else -> {}
                }
            }

            Spacer(Modifier.height(8.dp))

            val q = query.trim().lowercase()
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (activeTab) {
                    DrawerTab.SAVED -> {
                        val list = state.savedDevices.filter {
                            q.isEmpty() || it.name.lowercase().contains(q) ||
                                it.mac.lowercase().contains(q) || it.ip.lowercase().contains(q)
                        }
                        if (list.isEmpty()) {
                            item { EmptyHint(s.emptySaved) }
                        } else {
                            items(list, key = { it.id }) { dev ->
                                val selected = dev.id == state.selectedDeviceId
                                Surface(
                                    onClick = {
                                        onSelectSaved(dev)
                                        onClose()
                                    },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (selected) Color(0xFFE4EAF9) else Color.Transparent,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val online = state.deviceStatuses[dev.id]
                                        if (online != null) {
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(if (online) Ink.Green else Ink.Muted.copy(alpha = 0.45f))
                                            )
                                            Spacer(Modifier.width(10.dp))
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = dev.name.ifBlank { s.unnamedDevice },
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Ink.Dark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (dev.id == state.pinnedWidgetDeviceId) {
                                                    TinyTag(s.pinnedTag, Ink.Blue)
                                                }
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = "${dev.mac} · ${dev.ip}",
                                                fontSize = 12.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = Ink.Muted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { onPinQuickAction(dev) }, modifier = Modifier.size(32.dp)) {
                                            Glyph(
                                                "power",
                                                modifier = Modifier.size(16.dp),
                                                tint = if (dev.id == state.pinnedWidgetDeviceId) Ink.Blue else Ink.Muted,
                                                description = s.pinWidgetDesc
                                            )
                                        }
                                        IconButton(onClick = { onRenameSaved(dev) }, modifier = Modifier.size(32.dp)) {
                                            Glyph("edit", modifier = Modifier.size(16.dp), tint = Ink.Muted)
                                        }
                                        IconButton(onClick = { onDeleteSaved(dev) }, modifier = Modifier.size(32.dp)) {
                                            Glyph("trash", modifier = Modifier.size(16.dp), tint = Ink.Muted)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DrawerTab.SERVER_ONLINE -> {
                        if (state.activeServer == null) {
                            item { EmptyHint(s.emptyServerUnconfigured) }
                        } else {
                            val srvDevs = state.serverDevices.filter {
                                q.isEmpty() || it.name.lowercase().contains(q) || it.mac.lowercase().contains(q)
                            }
                            val onlineDevs = state.onlineLanDevices.filter {
                                q.isEmpty() || it.hostname.lowercase().contains(q) ||
                                    it.mac.lowercase().contains(q) || it.ip.lowercase().contains(q)
                            }
                            state.lanWarning?.takeIf { it.isNotBlank() }?.let { warn ->
                                item {
                                    Text(
                                        text = s.tr(warn),
                                        fontSize = 12.sp,
                                        color = Ink.Danger,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (srvDevs.isEmpty() && onlineDevs.isEmpty()) {
                                item { EmptyHint(s.emptyServerDevices) }
                            }
                            if (srvDevs.isNotEmpty()) {
                                item {
                                    Text(s.serverSavedHeader, fontSize = 11.5.sp, color = Ink.Muted, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
                                }
                                items(srvDevs, key = { "srv_${it.id}" }) { dev ->
                                    Surface(
                                        onClick = {
                                            onSelectSaved(dev)
                                            onClose()
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        color = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(dev.name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                                                    if (dev.id == state.pinnedWidgetDeviceId) {
                                                        TinyTag(s.pinnedTag, Ink.Blue)
                                                    }
                                                }
                                                Text("${dev.mac} · ${dev.ip}", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Ink.Muted)
                                            }
                                            IconButton(onClick = { onPinQuickAction(dev) }, modifier = Modifier.size(30.dp)) {
                                                Glyph(
                                                    "power",
                                                    modifier = Modifier.size(15.dp),
                                                    tint = if (dev.id == state.pinnedWidgetDeviceId) Ink.Blue else Ink.Muted,
                                                    description = s.pinWidgetDesc
                                                )
                                            }
                                            IconButton(onClick = { onRenameSaved(dev) }, modifier = Modifier.size(30.dp)) {
                                                Glyph("edit", modifier = Modifier.size(15.dp), tint = Ink.Muted)
                                            }
                                            IconButton(onClick = { onDeleteSaved(dev) }, modifier = Modifier.size(30.dp)) {
                                                Glyph("trash", modifier = Modifier.size(15.dp), tint = Ink.Muted)
                                            }
                                        }
                                    }
                                }
                            }
                            if (onlineDevs.isNotEmpty()) {
                                item {
                                    Text(s.lanOnlineHeader, fontSize = 11.5.sp, color = Ink.Muted, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
                                }
                                items(onlineDevs, key = { "lan_${it.mac}_${it.ip}" }) { lan ->
                                    Surface(
                                        onClick = {
                                            onSelectOnline(lan)
                                            onClose()
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        color = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val confirmed = lan.reachability == "confirmed"
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(if (confirmed) Ink.Green else Ink.Muted.copy(alpha = 0.5f))
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        lan.hostname.ifBlank { lan.ip },
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Ink.Dark,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    TinyTag(
                                                        if (confirmed) s.badgeConfirmed else s.badgeArpCache,
                                                        if (confirmed) Ink.Green else Ink.Muted
                                                    )
                                                }
                                                Text("${lan.ip} · ${lan.mac}", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Ink.Muted)
                                            }
                                            IconButton(onClick = { onWakeOnline(lan) }, modifier = Modifier.size(34.dp)) {
                                                Glyph("power", modifier = Modifier.size(17.dp), tint = Ink.Blue)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DrawerTab.HISTORY -> {
                        val list = state.history.filter {
                            q.isEmpty() || it.deviceName.lowercase().contains(q) || it.mac.lowercase().contains(q)
                        }
                        if (list.isEmpty()) {
                            item { EmptyHint(s.emptyHistory) }
                        } else {
                            items(list, key = { it.id }) { h ->
                                Surface(
                                    onClick = { onRewakeHistory(h) },
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    h.deviceName.ifBlank { h.mac },
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Ink.Dark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                TinyTag(
                                                    text = if (h.mode == WakeMode.SERVER) s.modeBadgeServer else s.modeBadgeDirect,
                                                    color = if (h.success) Ink.Green else Ink.Danger
                                                )
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                "${h.mac} · ${timeFormatter.format(Date(h.timestampMs))}",
                                                fontSize = 11.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = Ink.Muted
                                            )
                                        }
                                        Glyph("reload", modifier = Modifier.size(17.dp), tint = Ink.Blue)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Ink.Line, modifier = Modifier.padding(vertical = 10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (state.mode == WakeMode.SERVER && !state.serverConnected) Ink.Danger else Ink.Green)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (state.mode == WakeMode.DIRECT) s.footerLocalTitle else (state.activeServer?.name ?: s.footerServerNone),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Ink.Dark
                        )
                        Text(
                            text = if (state.mode == WakeMode.DIRECT) s.footerLocalSub else s.tr(state.serverStatusText),
                            fontSize = 11.5.sp,
                            color = Ink.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                CircleAction(icon = "settings", description = s.settingsTitle) {
                    onClose()
                    onOpenSettings()
                }
            }
        }
    }
}

@Composable
private fun DrawerTabButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color.White else Color.Transparent,
        modifier = modifier.height(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) Ink.Blue else Ink.Muted
            )
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 13.sp, color = Ink.Muted, lineHeight = 20.sp)
    }
}
