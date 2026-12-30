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
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    onAddServer: () -> Unit,
    onImportPairing: () -> Unit = {},
    onEditServer: (ServerProfile) -> Unit,
    onSelectServer: (String) -> Unit,
    onDeleteServer: (String) -> Unit,
    onAddSchedule: () -> Unit = {},
    onToggleSchedule: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteSchedule: (String) -> Unit = {},
    onRunSchedule: (String) -> Unit = {},
    onSaveDirectSettings: (String, Int, Int) -> Unit
) {
    val s = LocalStrings.current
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleAction(icon = "back", description = s.backDesc, onClick = onBack)
            Spacer(Modifier.width(16.dp))
            BrandTitle(s.settingsTitle)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Language Switcher
            Column {
                Text(s.langSectionTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text(s.langSectionSub, fontSize = 12.5.sp, color = Ink.Muted)
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Ink.Card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .softShadow(22.dp, 0.09f, 7.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LangPill(s.langAuto, language == AppLanguage.AUTO, Modifier.weight(1f)) {
                            onLanguageChange(AppLanguage.AUTO)
                        }
                        LangPill(s.langZh, language == AppLanguage.ZH, Modifier.weight(1f)) {
                            onLanguageChange(AppLanguage.ZH)
                        }
                        LangPill(s.langEn, language == AppLanguage.EN, Modifier.weight(1f)) {
                            onLanguageChange(AppLanguage.EN)
                        }
                    }
                }
            }

            // Remote Servers
            Column {
                Text(s.remoteSectionTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text(s.remoteSectionSub, fontSize = 12.5.sp, color = Ink.Muted)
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
                                s.emptyServers,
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
                                            if (isActive) TinyTag(s.activeTag, Ink.Green)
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
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(onClick = onAddServer)
                                    .padding(vertical = 15.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Glyph("plus", modifier = Modifier.size(16.dp), tint = Ink.Blue)
                                Spacer(Modifier.width(5.dp))
                                Text(s.addServerBtn, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Ink.Blue)
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(onClick = onImportPairing)
                                    .padding(vertical = 15.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Glyph("globe", modifier = Modifier.size(15.dp), tint = Ink.Dark)
                                Spacer(Modifier.width(5.dp))
                                Text(s.importPairingBtn, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink.Dark)
                            }
                        }
                    }
                }
            }

            // Server Cron Schedules
            if (state.activeServer != null) {
                Column {
                    Text(s.schedulesTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                    Spacer(Modifier.height(4.dp))
                    Text(s.schedulesSub, fontSize = 12.5.sp, color = Ink.Muted)
                    Spacer(Modifier.height(12.dp))

                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = Ink.Card,
                        modifier = Modifier
                            .fillMaxWidth()
                            .softShadow(26.dp, 0.10f, 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            if (state.schedules.isEmpty()) {
                                Text(
                                    s.emptySchedules,
                                    fontSize = 13.5.sp,
                                    color = Ink.Muted,
                                    modifier = Modifier.padding(vertical = 18.dp, horizontal = 6.dp)
                                )
                            } else {
                                state.schedules.forEachIndexed { idx, sch ->
                                    if (idx > 0) HorizontalDivider(color = Ink.Line)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Switch(
                                            checked = sch.enabled,
                                            onCheckedChange = { onToggleSchedule(sch.id, it) }
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    sch.name,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Ink.Dark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                TinyTag(sch.cron, Ink.Blue)
                                            }
                                            Text(
                                                sch.mac,
                                                fontSize = 11.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = Ink.Muted
                                            )
                                        }
                                        TextButton(onClick = { onRunSchedule(sch.id) }) {
                                            Text(s.runNowBtn, fontSize = 12.5.sp, color = Ink.Blue)
                                        }
                                        IconButton(onClick = { onDeleteSchedule(sch.id) }, modifier = Modifier.size(32.dp)) {
                                            Glyph("trash", modifier = Modifier.size(16.dp), tint = Ink.Muted)
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = Ink.Line)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onAddSchedule)
                                    .padding(vertical = 15.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Glyph("plus", modifier = Modifier.size(16.dp), tint = Ink.Blue)
                                Spacer(Modifier.width(6.dp))
                                Text(s.addScheduleBtn, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink.Blue)
                            }
                        }
                    }
                }
            }

            // Direct WoL Defaults
            Column {
                Text(s.directSectionTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text(s.directSectionSub, fontSize = 12.5.sp, color = Ink.Muted)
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
                        SettingsFlatInput(s.labelDefaultBroadcast, broadcast, "255.255.255.255") { broadcast = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SettingsFlatInput(s.labelUdpPort, portText, "9", numeric = true, modifier = Modifier.weight(1f)) {
                                portText = it
                            }
                            SettingsFlatInput(s.labelRepeatCount, repeatText, "3", numeric = true, modifier = Modifier.weight(1f)) {
                                repeatText = it
                            }
                        }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            PrimaryPillButton(s.saveParamsBtn) {
                                val p = portText.trim().toIntOrNull() ?: -1
                                val r = repeatText.trim().toIntOrNull() ?: -1
                                onSaveDirectSettings(broadcast.trim(), p, r)
                            }
                        }
                    }
                }
            }

            // About
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(s.aboutTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Dark)
                Spacer(Modifier.height(4.dp))
                Text(s.aboutDesc, fontSize = 12.5.sp, color = Ink.Muted)
            }
        }
    }
}

@Composable
private fun LangPill(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) Ink.Blue else Ink.Pale,
        modifier = modifier.height(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) Color.White else Ink.Muted
            )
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
