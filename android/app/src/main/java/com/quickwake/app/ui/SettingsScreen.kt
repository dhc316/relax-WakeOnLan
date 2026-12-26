package com.quickwake.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
fun SettingsScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onAddServer: () -> Unit,
    onEditServer: (ServerProfile) -> Unit,
    onSelectServer: (String) -> Unit,
    onDeleteServer: (String) -> Unit,
    onSaveDirectSettings: (String, Int, Int) -> Unit
) {
    var broadcast by remember(state.directSettings) { mutableStateOf(state.directSettings.defaultBroadcast) }
    var portText by remember(state.directSettings) { mutableStateOf(state.directSettings.defaultPort.toString()) }
    var repeatText by remember(state.directSettings) { mutableStateOf(state.directSettings.repeatCount.toString()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        // Header (Matches Screenshot 3: circular back button + "设置")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleAction(icon = "back", description = "返回", onClick = onBack)
            Spacer(Modifier.width(16.dp))
            BrandTitle("设置")
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Section 1: Remote Servers (Matches "翻译模型" Card in Screenshot 3)
            Column {
                Text("远程服务端", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text("连接你通过 FRP 或公网 IP 开放的轻醒服务端", fontSize = 12.5.sp, color = Ink.Muted)
                Spacer(Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Ink.Card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .softShadow(26.dp, 0.10f, 8.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        if (state.servers.isEmpty()) {
                            Text(
                                "尚未添加任何服务端",
                                fontSize = 13.5.sp,
                                color = Ink.Muted,
                                modifier = Modifier.padding(vertical = 20.dp, horizontal = 6.dp)
                            )
                        } else {
                            state.servers.forEachIndexed { idx, srv ->
                                if (idx > 0) HorizontalDivider(color = Ink.Line)
                                val isActive = state.activeServer?.id == srv.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectServer(srv.id) }
                                        .padding(vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(Ink.Pale),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Glyph("globe", modifier = Modifier.size(20.dp), tint = Ink.Blue)
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                srv.name,
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Ink.Dark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isActive) TinyTag("当前", Ink.Green)
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            srv.baseUrl,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = Ink.Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onDeleteServer(srv.id) }, modifier = Modifier.size(34.dp)) {
                                        Glyph("trash", modifier = Modifier.size(17.dp), tint = Ink.Muted)
                                    }
                                    IconButton(onClick = { onEditServer(srv) }, modifier = Modifier.size(34.dp)) {
                                        Glyph("right", modifier = Modifier.size(17.dp), tint = Ink.Muted)
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Ink.Line)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onAddServer)
                                .padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Glyph("plus", modifier = Modifier.size(17.dp), tint = Ink.Blue)
                            Spacer(Modifier.width(6.dp))
                            Text("添加服务端", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink.Blue)
                        }
                    }
                }
            }

            // Section 2: Direct WoL Defaults
            Column {
                Text("直接 WoL 默认设置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text("本机在局域网 Wi-Fi 下直接发送魔术包的默认参数", fontSize = 12.5.sp, color = Ink.Muted)
                Spacer(Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Ink.Card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .softShadow(26.dp, 0.10f, 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SettingsFlatInput("默认广播地址", broadcast, "255.255.255.255") { broadcast = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SettingsFlatInput("UDP 端口", portText, "9", numeric = true, modifier = Modifier.weight(1f)) {
                                portText = it
                            }
                            SettingsFlatInput("连发包数 (1-10)", repeatText, "3", numeric = true, modifier = Modifier.weight(1f)) {
                                repeatText = it
                            }
                        }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            PrimaryPillButton("保存参数") {
                                val p = portText.toIntOrNull()?.coerceIn(1, 65535) ?: 9
                                val r = repeatText.toIntOrNull()?.coerceIn(1, 10) ?: 3
                                onSaveDirectSettings(broadcast.ifBlank { "255.255.255.255" }, p, r)
                            }
                        }
                    }
                }
            }

            // Section 3: About
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("关于轻醒", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text(
                    "QuickWake v1.0.0 · 支持直接局域网 UDP 魔术包与远程服务端中继唤醒",
                    fontSize = 12.5.sp,
                    color = Ink.Muted
                )
            }
        }
    }
}

@Composable
private fun SettingsFlatInput(
    label: String,
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    onValueChange: (String) -> Unit
) {
    Column(modifier = modifier) {
        Text(label, fontSize = 12.sp, color = Ink.Muted, modifier = Modifier.padding(bottom = 5.dp))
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
                textStyle = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace, color = Ink.Dark),
                cursorBrush = SolidColor(Ink.Blue),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text(placeholder, fontSize = 13.5.sp, color = Color(0xFF9DA4B8))
                    inner()
                }
            )
        }
    }
}
