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
    onRenameSaved: (SavedDevice) -> Unit,
    onDeleteSaved: (SavedDevice) -> Unit,
    onSelectOnline: (OnlineLanDevice) -> Unit,
    onWakeOnline: (OnlineLanDevice) -> Unit,
    onRefreshServer: (Boolean) -> Unit,
    onRewakeHistory: (WakeHistoryItem) -> Unit,
    onClearHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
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
            // Drawer Header (Matches Screenshot 1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(Modifier.size(36.dp))
                    Spacer(Modifier.width(10.dp))
                    BrandTitle()
                }
                CircleAction(icon = "close", description = "关闭") { onClose() }
            }

            Spacer(Modifier.height(18.dp))

            // Primary "+ 新建设备" Pill Button (Matches "+ 新建预设")
            PrimaryPillButton(
                text = "新建设备",
                icon = "plus",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onNewDevice()
                    onClose()
                }
            )

            Spacer(Modifier.height(14.dp))

            // Search Field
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
                                Text("搜索设备、MAC 或历史", fontSize = 13.5.sp, color = Ink.Muted)
                            }
                            inner()
                        }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 3 Tabs: Saved / Server Online / History
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Ink.Pale)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DrawerTabButton("已保存", activeTab == DrawerTab.SAVED, Modifier.weight(1f)) {
                    activeTab = DrawerTab.SAVED
                }
                DrawerTabButton("服务端列表", activeTab == DrawerTab.SERVER_ONLINE, Modifier.weight(1f)) {
                    activeTab = DrawerTab.SERVER_ONLINE
                    if (state.onlineLanDevices.isEmpty() && state.activeServer != null) {
                        onRefreshServer(false)
                    }
                }
                DrawerTabButton("历史记录", activeTab == DrawerTab.HISTORY, Modifier.weight(1f)) {
                    activeTab = DrawerTab.HISTORY
                }
            }

            Spacer(Modifier.height(12.dp))

            // Section Header + Action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = when (activeTab) {
                        DrawerTab.SAVED -> "已保存设备 (${state.savedDevices.size})"
                        DrawerTab.SERVER_ONLINE -> "服务端与局域网 (${state.serverDevices.size + state.onlineLanDevices.size})"
                        DrawerTab.HISTORY -> "唤醒历史 (${state.history.size})"
                    },
                    fontSize = 12.5.sp,
                    color = Ink.Muted
                )
                when (activeTab) {
                    DrawerTab.SERVER_ONLINE -> {
                        Text(
                            text = if (state.isScanningLan) "扫描中..." else "扫描内网",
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
                            text = "清空",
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

            // List Content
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
                            item { EmptyHint("还没有保存的设备\n在主页填好 MAC 后点击保存即可") }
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
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = dev.name.ifBlank { "未命名设备" },
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Ink.Dark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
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
                                        IconButton(onClick = { onRenameSaved(dev) }, modifier = Modifier.size(34.dp)) {
                                            Glyph("edit", modifier = Modifier.size(17.dp), tint = Ink.Muted)
                                        }
                                        IconButton(onClick = { onDeleteSaved(dev) }, modifier = Modifier.size(34.dp)) {
                                            Glyph("trash", modifier = Modifier.size(17.dp), tint = Ink.Muted)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DrawerTab.SERVER_ONLINE -> {
                        if (state.activeServer == null) {
                            item { EmptyHint("尚未配置服务端\n点击右下角齿轮添加 FRP / 公网服务端") }
                        } else {
                            val srvDevs = state.serverDevices.filter {
                                q.isEmpty() || it.name.lowercase().contains(q) || it.mac.lowercase().contains(q)
                            }
                            val onlineDevs = state.onlineLanDevices.filter {
                                q.isEmpty() || it.hostname.lowercase().contains(q) ||
                                    it.mac.lowercase().contains(q) || it.ip.lowercase().contains(q)
                            }
                            if (srvDevs.isEmpty() && onlineDevs.isEmpty()) {
                                item { EmptyHint("暂未获取到服务端设备\n点击上方「扫描内网」刷新列表") }
                            }
                            if (srvDevs.isNotEmpty()) {
                                item {
                                    Text("服务端已保存", fontSize = 11.5.sp, color = Ink.Muted, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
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
                                                Text(dev.name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                                                Text("${dev.mac} · ${dev.ip}", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Ink.Muted)
                                            }
                                            TinyTag("服务端")
                                        }
                                    }
                                }
                            }
                            if (onlineDevs.isNotEmpty()) {
                                item {
                                    Text("局域网在线发现", fontSize = 11.5.sp, color = Ink.Muted, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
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
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(if (lan.online) Ink.Green else Ink.Muted)
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    lan.hostname.ifBlank { lan.ip },
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Ink.Dark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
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
                            item { EmptyHint("暂无唤醒历史记录") }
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
                                                    text = if (h.mode == WakeMode.SERVER) "服务端" else "直连",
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

            // Drawer Footer (Matches Screenshot 1 bottom "保存在本机" + circular settings button)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (state.mode == WakeMode.SERVER && !state.serverConnected) Ink.Danger else Ink.Green)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (state.mode == WakeMode.DIRECT) "保存在本机" else (state.activeServer?.name ?: "未连接服务端"),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Ink.Dark
                        )
                        Text(
                            text = if (state.mode == WakeMode.DIRECT) "设备与历史，随时唤醒" else state.serverStatusText,
                            fontSize = 11.5.sp,
                            color = Ink.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                CircleAction(icon = "settings", description = "设置") {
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
