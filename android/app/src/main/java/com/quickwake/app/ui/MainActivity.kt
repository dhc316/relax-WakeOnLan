package com.quickwake.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quickwake.app.core.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QuickWakeTheme {
                QuickWakeRoot()
            }
        }
    }
}

@Composable
private fun QuickWakeRoot(vm: AppViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    var language by remember { mutableStateOf(LanguagePrefs.load(context)) }
    val strings = remember(language) { resolveStrings(language) }

    var showDrawer by remember { mutableStateOf(false) }
    var drawerInitialTab by remember { mutableStateOf(DrawerTab.SAVED) }
    var showSettings by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<ServerProfile?>(null) }
    var showServerDialog by remember { mutableStateOf(false) }
    var renamingDevice by remember { mutableStateOf<SavedDevice?>(null) }

    LaunchedEffect(state.toastMessage) {
        if (state.toastMessage != null) {
            delay(2500)
            vm.clearToast()
        }
    }

    BackHandler(enabled = showDrawer || showSettings) {
        when {
            showDrawer -> showDrawer = false
            showSettings -> showSettings = false
        }
    }

    CompositionLocalProvider(LocalStrings provides strings) {
        Box(Modifier.fillMaxSize()) {
            MistBackground()

            if (showSettings) {
                SettingsScreen(
                    state = state,
                    language = language,
                    onLanguageChange = { next ->
                        language = next
                        LanguagePrefs.save(context, next)
                    },
                    onBack = { showSettings = false },
                    onAddServer = {
                        editingServer = null
                        showServerDialog = true
                    },
                    onEditServer = {
                        editingServer = it
                        showServerDialog = true
                    },
                    onSelectServer = { vm.selectServer(it) },
                    onDeleteServer = { vm.deleteServer(it) },
                    onSaveDirectSettings = { b, p, r -> vm.updateDirectSettings(b, p, r) }
                )
            } else {
                HomeScreen(
                    state = state,
                    onOpenDrawer = { tab ->
                        drawerInitialTab = tab
                        showDrawer = true
                    },
                    onOpenSettings = { showSettings = true },
                    onWakeClick = { vm.wakeCurrentTarget() },
                    onDraftNameChange = { vm.updateDraftName(it) },
                    onDraftMacChange = { vm.updateDraftMac(it) },
                    onDraftIpChange = { vm.updateDraftIp(it) },
                    onDraftPortChange = { vm.updateDraftPort(it) },
                    onSaveDraft = { vm.saveCurrentDraft() },
                    onNewDraft = { vm.createNewBlankDraft() },
                    onSelectDevice = { vm.selectSavedDevice(it) },
                    onModeChange = { vm.setMode(it) }
                )
            }

            AnimatedVisibility(visible = showDrawer, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF22283A).copy(alpha = 0.24f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showDrawer = false }
                )
            }

            AnimatedVisibility(
                visible = showDrawer,
                enter = slideInHorizontally(initialOffsetX = { -it }),
                exit = slideOutHorizontally(targetOffsetX = { -it })
            ) {
                DrawerSheet(
                    state = state,
                    initialTab = drawerInitialTab,
                    onClose = { showDrawer = false },
                    onNewDevice = { vm.createNewBlankDraft() },
                    onSelectSaved = { vm.selectSavedDevice(it) },
                    onRenameSaved = { renamingDevice = it },
                    onDeleteSaved = { vm.deleteSavedDevice(it.id) },
                    onSelectOnline = { vm.selectOnlineDevice(it) },
                    onWakeOnline = { lan ->
                        vm.wakeSpecific(
                            name = lan.hostname.ifBlank { lan.ip },
                            mac = lan.mac,
                            ip = lan.ip,
                            port = state.draftPort.toIntOrNull() ?: 9
                        )
                    },
                    onRefreshServer = { scan -> vm.refreshServerData(scanLan = scan) },
                    onRewakeHistory = { h ->
                        vm.wakeSpecific(
                            name = h.deviceName,
                            mac = h.mac,
                            ip = h.ip,
                            port = h.port
                        )
                    },
                    onClearHistory = { vm.clearHistory() },
                    onOpenSettings = { showSettings = true }
                )
            }

            if (showServerDialog) {
                ServerEditDialog(
                    initial = editingServer,
                    onDismiss = { showServerDialog = false },
                    onTest = { url, key, cb -> vm.testServer(url, key, cb) },
                    onSave = { id, name, url, key -> vm.upsertServer(id, name, url, key) }
                )
            }

            renamingDevice?.let { dev ->
                RenameDeviceDialog(
                    currentName = dev.name,
                    onDismiss = { renamingDevice = null },
                    onConfirm = { newName -> vm.renameSavedDevice(dev.id, newName) }
                )
            }

            AnimatedVisibility(
                visible = state.toastMessage != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 86.dp, start = 24.dp, end = 24.dp)
            ) {
                Surface(shape = RoundedCornerShape(999.dp), color = Ink.Dark) {
                    Text(
                        text = strings.tr(state.toastMessage.orEmpty()),
                        color = Color.White,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
