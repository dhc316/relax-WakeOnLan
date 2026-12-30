package com.quickwake.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.quickwake.app.core.SavedDevice
import com.quickwake.app.core.ServerProfile

@Composable
fun ServerEditDialog(
    initial: ServerProfile?,
    onDismiss: () -> Unit,
    onTest: (String, String, (Boolean, String) -> Unit) -> Unit,
    onSave: (String?, String, String, String) -> Boolean
) {
    val s = LocalStrings.current
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var url by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember(initial) { mutableStateOf(initial?.apiKey ?: "") }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testing by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Ink.Card,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (initial == null) s.dialogAddServerTitle else s.dialogEditServerTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink.Title
                )
                DialogInput(s.dialogNameLabel, name, s.dialogNamePh) { name = it }
                DialogInput(s.dialogUrlLabel, url, "http://1.2.3.4:18787", mono = true) {
                    url = it
                    testStatus = null
                }
                DialogInput("API Key", apiKey, "qw_...", mono = true) {
                    apiKey = it
                    testStatus = null
                }

                testStatus?.let { (ok, msg) ->
                    Text(
                        text = s.tr(msg),
                        fontSize = 12.5.sp,
                        color = if (ok) Ink.Green else Ink.Danger,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background((if (ok) Ink.Green else Ink.Danger).copy(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        enabled = !testing && url.isNotBlank(),
                        onClick = {
                            val reqUrl = url.trim()
                            val reqKey = apiKey.trim()
                            testing = true
                            testStatus = null
                            onTest(reqUrl, reqKey) { ok, msg ->
                                testing = false
                                if (url.trim() == reqUrl && apiKey.trim() == reqKey) {
                                    testStatus = ok to msg
                                }
                            }
                        }
                    ) {
                        Text(if (testing) s.dialogTestingBtn else s.dialogTestBtn, color = Ink.Blue)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) {
                            Text(s.dialogCancel, color = Ink.Muted)
                        }
                        PrimaryPillButton(
                            text = s.dialogSave,
                            enabled = url.isNotBlank() && apiKey.isNotBlank()
                        ) {
                            val saved = onSave(
                                initial?.id,
                                name.trim().ifBlank { s.dialogDefaultServerName },
                                url.trim(),
                                apiKey.trim()
                            )
                            if (saved) onDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RenameDeviceDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val s = LocalStrings.current
    var text by remember(currentName) { mutableStateOf(currentName) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Ink.Card,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(s.dialogRenameTitle, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink.Title)
                DialogInput(s.dialogNewNameLabel, text, s.dialogNewNamePh) { text = it }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text(s.dialogCancel, color = Ink.Muted) }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPillButton(s.dialogConfirm, enabled = text.isNotBlank()) {
                        onConfirm(text.trim())
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
fun PairingImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Boolean
) {
    val s = LocalStrings.current
    var raw by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Ink.Card,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(s.dialogPairingTitle, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink.Title)
                DialogInput(s.dialogPairingHint, raw, "relaxwol://pair?url=...&key=...", mono = true) { raw = it }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text(s.dialogCancel, color = Ink.Muted) }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPillButton(s.dialogConfirm, enabled = raw.isNotBlank()) {
                        if (onImport(raw.trim())) onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
fun AddScheduleDialog(
    savedDevices: List<SavedDevice> = emptyList(),
    defaultName: String,
    defaultMac: String,
    defaultIp: String,
    defaultPort: Int,
    defaultDeviceId: String?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Int, String, String?) -> Unit
) {
    val s = LocalStrings.current
    var name by remember { mutableStateOf(defaultName) }
    var mac by remember { mutableStateOf(defaultMac) }
    var ip by remember { mutableStateOf(defaultIp) }
    var portText by remember { mutableStateOf(defaultPort.toString()) }
    var selectedDevId by remember { mutableStateOf(defaultDeviceId) }
    var cron by remember { mutableStateOf("30 8 * * 1-5") }
    val presets = remember(s.isEnglish) {
        if (s.isEnglish) listOf("Weekdays 08:30" to "30 8 * * 1-5", "Daily 09:00" to "0 9 * * *", "Fri 20:00" to "0 20 * * 5")
        else listOf("工作日 08:30" to "30 8 * * 1-5", "每天 09:00" to "0 9 * * *", "周五 20:00" to "0 20 * * 5")
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Ink.Card,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(s.dialogScheduleTitle, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink.Title)
                if (savedDevices.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        savedDevices.take(8).forEach { dev ->
                            val picked = selectedDevId == dev.id
                            Surface(
                                onClick = {
                                    selectedDevId = dev.id
                                    if (name.isBlank() || savedDevices.any { it.name == name }) name = dev.name
                                    mac = dev.mac
                                    ip = dev.ip
                                    portText = dev.port.toString()
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (picked) Ink.Blue else Ink.Pale
                            ) {
                                Text(
                                    text = dev.name.ifBlank { dev.mac },
                                    fontSize = 12.sp,
                                    color = if (picked) Color.White else Ink.Dark,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                DialogInput(s.dialogNameLabel, name, "Weekday 08:30") { name = it }
                DialogInput(s.labelMac, mac, "AA:BB:CC:DD:EE:FF", mono = true) { mac = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        DialogInput(s.labelIp, ip, "192.168.1.100", mono = true) { ip = it }
                    }
                    Box(Modifier.width(76.dp)) {
                        DialogInput(s.labelPort, portText, "9", mono = true) { portText = it }
                    }
                }
                DialogInput(s.dialogCronLabel, cron, "30 8 * * 1-5", mono = true) { cron = it }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { (label, expr) ->
                        val active = cron.trim() == expr
                        Surface(
                            onClick = { cron = expr },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) Ink.Blue.copy(alpha = 0.16f) else Ink.Pale
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                color = if (active) Ink.Blue else Ink.Muted,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text(s.dialogCancel, color = Ink.Muted) }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPillButton(s.dialogSave, enabled = name.isNotBlank() && mac.isNotBlank() && cron.isNotBlank()) {
                        onSave(name.trim(), mac.trim(), ip.trim(), portText.toIntOrNull() ?: 9, cron.trim(), selectedDevId)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogInput(
    label: String,
    value: String,
    placeholder: String,
    mono: Boolean = false,
    onValueChange: (String) -> Unit
) {
    Column {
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
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif,
                    color = Ink.Dark
                ),
                cursorBrush = SolidColor(Ink.Blue),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text(placeholder, fontSize = 13.sp, color = Color(0xFF9DA4B8))
                    inner()
                }
            )
        }
    }
}
