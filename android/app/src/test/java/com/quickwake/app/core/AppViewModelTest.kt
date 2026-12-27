package com.quickwake.app.core

import android.app.Application
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
    private var raw: String? = null
    private val storage = LocalStorage({ raw }, { raw = it })
    private val mac = "AA:BB:CC:DD:EE:FF"
    private val dispatcher = StandardTestDispatcher()

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() { Dispatchers.resetMain() }

    private fun model(sender: WolSender = WolSender { error("Unexpected direct send") }) =
        AppViewModel(Application(), storage, sender, ServerApiClient())

    @Test fun snapshotRoundTripCapsHistoryAndExcludesTransientState() {
        val history = List(105) {
            WakeHistoryItem("$it", "台式机", mac, "10.0.0.1", 7, WakeMode.SERVER,
                "家", it % 2 == 0, "发送结果", 200L - it)
        }
        val server = ServerProfile("s", "家", "http://localhost", "qw_test", "PC", false)
        val snapshot = AppUiState(
            mode = WakeMode.SERVER, servers = listOf(server, server.copy(id = "b", lastConnectedOk = null)),
            activeServerId = "b", directSettings = DirectWolSettings("10.1.1.255", 7, 4),
            savedDevices = listOf(SavedDevice("d", "家", mac, note = "测试", favorite = true, lastWokenAt = 42L)),
            history = history
        )
        storage.save(snapshot.copy(wakeState = WakeVisualState.SENDING, toastMessage = "test", draftMac = mac))
        assertEquals(100, JSONObject(raw!!).getJSONArray("history").length())
        assertEquals(snapshot.copy(history = history.take(100)), storage.load())
        assertEquals("b", storage.load().activeServer?.id)
        assertEquals(server, snapshot.copy(activeServerId = "missing").activeServer)
        raw = "not json"
        assertEquals(AppUiState(), storage.load())
    }

    @Test fun managesDraftDefaultsAndLocalDevices() {
        val vm = model()
        vm.updateDirectSettings("10.1.1.255", 7, 2)
        vm.updateDraftMac("aa-bb-cc-dd-ee-ff")
        vm.updateDraftName("电脑")
        vm.saveCurrentDraft()
        val saved = storage.load().savedDevices.single()
        assertEquals(mac, saved.mac)
        assertEquals(7, saved.port)
        assertEquals("10.1.1.255", saved.ip)
        vm.renameSavedDevice(saved.id, "主机")
        assertEquals("主机", vm.uiState.value.draftName)
        vm.createNewBlankDraft()
        assertNull(vm.uiState.value.selectedDeviceId)
        vm.selectSavedDevice(storage.load().savedDevices.single())
        vm.updateDraftPort("65536")
        vm.saveCurrentDraft()
        assertEquals(7, storage.load().savedDevices.single().port)
        vm.deleteSavedDevice(saved.id)
        assertTrue(storage.load().savedDevices.isEmpty())
        assertEquals("", vm.uiState.value.draftMac)
        vm.clearToast()
        assertNull(vm.uiState.value.toastMessage)
    }

    @Test fun directWakeTransitionsAndIgnoresDuplicateTap() = runTest {
        var count = 0
        val vm = model(WolSender { count++ })
        vm.updateDraftMac(mac)
        vm.saveCurrentDraft()
        vm.wakeCurrentTarget()
        vm.wakeCurrentTarget()
        assertEquals(WakeVisualState.SENDING, vm.uiState.value.wakeState)
        val completed = vm.uiState.first { it.wakeState != WakeVisualState.SENDING }
        assertEquals(WakeVisualState.SUCCESS, completed.wakeState)
        assertEquals(3, count)
        val entry = storage.load().history.single()
        assertTrue(entry.success)
        assertEquals(WakeMode.DIRECT, entry.mode)
        assertEquals(entry.timestampMs, storage.load().savedDevices.single().lastWokenAt)
        advanceTimeBy(2799)
        assertEquals(WakeVisualState.SUCCESS, vm.uiState.value.wakeState)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(WakeVisualState.IDLE, vm.uiState.value.wakeState)
        vm.clearHistory()
        assertTrue(storage.load().history.isEmpty())
    }

    @Test fun failuresResetAndInvalidDraftNeverSends() = runTest {
        val vm = model(WolSender { throw IOException("offline") })
        vm.wakeCurrentTarget()
        assertEquals(WakeVisualState.ERROR, vm.uiState.value.wakeState)
        assertTrue(vm.uiState.value.history.isEmpty())
        advanceTimeBy(500)
        vm.wakeSpecific("PC", mac, "10.0.0.2", 9)
        val failed = vm.uiState.first { it.wakeState == WakeVisualState.ERROR }
        assertFalse(failed.history.single().success)
        assertEquals("offline", storage.load().history.single().message)
        advanceTimeBy(2400)
        assertEquals(WakeVisualState.ERROR, vm.uiState.value.wakeState)
        advanceTimeBy(401)
        assertEquals(WakeVisualState.IDLE, vm.uiState.value.wakeState)
        vm.setMode(WakeMode.SERVER)
        vm.wakeSpecific("PC", mac, "", 9)
        assertEquals(WakeVisualState.ERROR, vm.uiState.value.wakeState)
        assertEquals(1, vm.uiState.value.history.size)
    }

    @Test fun validationAndMissingRoutesNeverSend() {
        val vm = model()
        assertFalse(vm.upsertServer(null, "Home", "ftp://host", "key"))
        assertFalse(vm.upsertServer(null, "Home", "http://host", " "))
        assertFalse(vm.upsertServer(null, "Home", "http://host", "bad key"))
        assertTrue(vm.uiState.value.servers.isEmpty())
        assertFalse(vm.updateDirectSettings("invalid", 9, 1))
        assertFalse(vm.updateDirectSettings("10.0.0.255", 0, 1))
        assertTrue(vm.updateDirectSettings("10.0.0.255", 7, 2))
        vm.wakeOnlineDevice(OnlineLanDevice("10.0.0.2", mac, "NAS"))
        assertNotNull(vm.uiState.value.toastMessage)
        assertEquals(WakeVisualState.IDLE, vm.uiState.value.wakeState)
    }

    @Test fun replayResolvesExactIdOrUniqueLegacyNameWithoutChangingActiveServer() = runTest {
        MockWebServer().use { http ->
            http.start()
            val home = ServerProfile("home", "Home", http.url("/home").toString(), "key")
            val other = home.copy(id = "other", name = "Other", baseUrl = http.url("/other").toString())
            storage.save(AppUiState(servers = listOf(home, other), activeServerId = other.id))
            val vm = model()
            val legacy = WakeHistoryItem("h", "NAS", mac, "10.0.0.2", 7, WakeMode.SERVER,
                "Home", true, "ok", 1L)
            vm.replayHistory(legacy.copy(serverId = "deleted"))
            assertTrue(vm.uiState.value.toastMessage.orEmpty().contains("服务端"))
            assertEquals(WakeVisualState.IDLE, vm.uiState.value.wakeState)
            listOf(legacy, legacy.copy(serverId = home.id, serverName = other.name)).forEach { item ->
                http.enqueue(MockResponse().setBody("""{"ok":true,"packets_sent":3}"""))
                vm.replayHistory(item)
                val state = vm.uiState.first { it.wakeState != WakeVisualState.SENDING }
                assertEquals(WakeVisualState.SUCCESS, state.wakeState)
                assertEquals("/home/api/wake", http.takeRequest().path)
                assertEquals(home.id, storage.load().history.first().serverId)
                assertEquals(other.id, state.activeServerId)
                assertEquals(WakeMode.DIRECT, state.mode)
            }
        }
    }

    @Test fun onlineWakeIgnoresDirectModeAndPreservesLocalTimestamp() = runTest {
        MockWebServer().use { http ->
            http.start()
            val vm = model()
            vm.updateDraftMac(mac)
            vm.saveCurrentDraft()
            http.enqueue(MockResponse().setBody("""{"devices":[{"id":"s1","name":"NAS","mac":"$mac","port":7}]}"""))
            http.enqueue(MockResponse().setBody("""{"devices":[],"warning":"limited"}"""))
            assertTrue(vm.upsertServer("s", "Home", http.url("/").toString(), "key"))
            assertEquals("limited", vm.uiState.first { !it.isRefreshingServer }.lanWarning)
            http.enqueue(MockResponse().setBody("""{"ok":true,"packets_sent":3}"""))
            repeat(2) { http.enqueue(MockResponse().setBody("""{"devices":[]}""")) }
            val online = OnlineLanDevice("10.0.0.2", mac, "PC", savedDeviceId = "s1")
            vm.wakeOnlineDevice(online)
            val state = vm.uiState.first { it.history.isNotEmpty() && !it.isRefreshingServer }
            assertEquals(WakeMode.DIRECT, state.mode)
            assertEquals(WakeMode.SERVER, state.history.single().mode)
            assertEquals("s", storage.load().history.single().serverId)
            assertNull(state.savedDevices.single().lastWokenAt)
            assertNull(state.lanWarning)
            repeat(2) { http.takeRequest() }
            val body = JSONObject(http.takeRequest().body.readUtf8())
            assertEquals(7, body.getInt("port"))
            assertEquals("s1", body.getString("device_id"))
            vm.selectOnlineDevice(online.copy(savedDeviceId = null))
            repeat(2) { http.enqueue(MockResponse().setBody("""{"devices":[]}""")) }
            assertTrue(vm.upsertServer("s", "Home", http.url("/changed").toString(), "key"))
            assertEquals("", vm.uiState.first { !it.isRefreshingServer }.draftMac)
            vm.selectSavedDevice(state.savedDevices.single())
            assertEquals(WakeMode.DIRECT, vm.uiState.value.mode)
        }
    }

    @Test fun directReplayDoesNotDependOnConfiguredServer() = runTest {
        val vm = model(WolSender { })
        vm.setMode(WakeMode.SERVER)
        vm.replayHistory(WakeHistoryItem("d", "PC", mac, "10.0.0.255", 7,
            WakeMode.DIRECT, null, true, "ok", 1L))
        val state = vm.uiState.first { it.wakeState != WakeVisualState.SENDING }
        assertEquals(WakeMode.SERVER, state.mode)
        assertEquals(WakeMode.DIRECT, state.history.single().mode)
        assertTrue(state.history.single().success)
    }

    @Test fun rapidSaveCreatesOnce() = runTest {
        MockWebServer().use { http ->
            http.start()
            val vm = model()
            val device = """{"id":"s1","name":"NAS","mac":"$mac"}"""
            repeat(2) { http.enqueue(MockResponse().setBody("""{"devices":[]}""")) }
            vm.upsertServer("s", "Home", http.url("/").toString(), "key")
            vm.uiState.first { !it.isRefreshingServer }
            vm.selectOnlineDevice(OnlineLanDevice("10.0.0.2", mac, "NAS"))
            http.enqueue(MockResponse().setBody("""{"device":$device}"""))
            http.enqueue(MockResponse().setBody("""{"devices":[$device]}"""))
            http.enqueue(MockResponse().setBody("""{"devices":[]}"""))
            vm.saveCurrentDraft()
            vm.saveCurrentDraft()
            vm.uiState.first { it.selectedDeviceId == "s1" && !it.isRefreshingServer }
            assertEquals(5, http.requestCount)
            repeat(2) { http.takeRequest() }
            assertEquals("POST", http.takeRequest().method)
        }
    }

    @Test fun serverWakeUsesServerIdAndRefreshesBothLists() = runTest {
        MockWebServer().use { http ->
            http.start()
            fun queueLists() {
                http.enqueue(MockResponse().setBody("""{"devices":[{"id":"s1","name":"NAS","mac":"$mac","ip":"10.0.0.2"}]}"""))
                http.enqueue(MockResponse().setBody("""{"devices":[{"saved_device_id":"s1","mac":"$mac","ip":"10.0.0.2"}]}"""))
            }
            queueLists()
            val vm = model()
            vm.setMode(WakeMode.SERVER)
            vm.upsertServer(null, "Home", http.url("/").toString(), "qw_key")
            val ready = vm.uiState.first { !it.isRefreshingServer }
            assertTrue(ready.serverConnected)
            assertEquals("server", ready.serverDevices.single().source)
            vm.selectOnlineDevice(ready.onlineLanDevices.single())
            assertEquals("s1", vm.uiState.value.selectedDeviceId)
            http.enqueue(MockResponse().setBody("""{"ok":true,"packets_sent":9}"""))
            queueLists()
            vm.wakeCurrentTarget()
            val result = vm.uiState.first { it.history.isNotEmpty() && !it.isRefreshingServer }
            assertTrue(result.history.single().success)
            assertEquals("Home", storage.load().history.single().serverName)
            assertEquals(5, http.requestCount)
            http.takeRequest()
            http.takeRequest()
            val wake = http.takeRequest()
            assertEquals("/api/wake", wake.path)
            assertEquals("s1", JSONObject(wake.body.readUtf8()).getString("device_id"))
            vm.deleteServer(ready.activeServer!!.id)
            assertNull(storage.load().activeServer)
            assertTrue(vm.uiState.value.serverDevices.isEmpty())
            assertFalse(vm.uiState.value.serverConnected)
        }
    }
}
