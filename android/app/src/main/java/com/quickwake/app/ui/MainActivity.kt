package com.quickwake.app.ui

import android.content.Intent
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
    private val pendingPairingUri = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        capturePairingIntent(intent)
        enableEdgeToEdge()
        setContent {
            QuickWakeTheme {
                QuickWakeRoot(
                    pendingPairingUri = pendingPairingUri.value,
                    onConsumePairingUri = { pendingPairingUri.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        capturePairingIntent(intent)
    }

    private fun capturePairingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme.equals("relaxwol", ignoreCase = true) && data.host.equals("pair", ignoreCase = true)) {
            pendingPairingUri.value = data.toString()
        }
    }
}

@Composable
private fun QuickWakeRoot(
    pendingPairingUri: String? = null,
    onConsumePairingUri: () -> Unit = {},
    vm: AppViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    var language by remember { mutableStateOf(LanguagePrefs.load(context)) }
    val strings = remember(language) { resolveStrings(language) }

    var showDrawer by remember { mutableStateOf(false) }
    var drawerInitialTab by remember { mutableStateOf(DrawerTab.SAVED) }
    var showSettings by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<ServerProfile?>(null) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showPairingDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var renamingDevice by remember { mutableStateOf<SavedDevice?>(null) }

    LaunchedEffect(pendingPairingUri) {
        if (!pendingPairingUri.isNullOrBlank()) {
            vm.importPairingPayload(pendingPairingUri)
            onConsumePairingUri()
        }
    }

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
                    onImportPairing = { showPairingDialog = true },
                    onEditServer = {
                        editingServer = it
                        showServerDialog = true
                    },
                    onSelectServer = { vm.selectServer(it) },
                    onDeleteServer = { vm.deleteServer(it) },
                    onAddSchedule = { showScheduleDialog = true },
                    onToggleSchedule = { id, enabled -> vm.toggleSchedule(id, enabled) },
                    onDeleteSchedule = { id -> vm.deleteSchedule(id) },
                    onRunSchedule = { id -> vm.runSchedule(id) },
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
                    onDraftProbePortChange = { vm.updateDraftProbePort(it) },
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
                    onPinQuickAction = { vm.pinDeviceForQuickAction(it.id) },
                    onRenameSaved = { renamingDevice = it },
                    onDeleteSaved = { vm.deleteSavedDevice(it.id) },
                    onSelectOnline = { vm.selectOnlineDevice(it) },
                    onWakeOnline = { lan -> vm.wakeOnlineDevice(lan) },
                    onRefreshServer = { scan -> vm.refreshServerData(scanLan = scan) },
                    onRewakeHistory = { h -> vm.replayHistory(h) },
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

            if (showPairingDialog) {
                PairingImportDialog(
                    onDismiss = { showPairingDialog = false },
                    onImport = { raw -> vm.importPairingPayload(raw) }
                )
            }

            if (showScheduleDialog) {
                AddScheduleDialog(
                    savedDevices = state.serverDevices.ifEmpty { state.savedDevices },
                    defaultName = state.draftName,
                    defaultMac = state.draftMac,
                    defaultIp = state.draftIp,
                    defaultPort = state.draftPort.toIntOrNull() ?: 9,
                    defaultDeviceId = state.selectedDeviceId,
                    onDismiss = { showScheduleDialog = false },
                    onSave = { name, mac, ip, port, cron, devId ->
                        vm.createSchedule(name, mac, ip, port, cron, devId)
                    }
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
