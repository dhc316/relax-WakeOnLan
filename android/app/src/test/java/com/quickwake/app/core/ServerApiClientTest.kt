package com.quickwake.app.core

import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ServerApiClientTest {
    private val http = MockWebServer()
    private val api = ServerApiClient()
    private lateinit var profile: ServerProfile
    private val mac = "AA:BB:CC:DD:EE:FF"
    private val device = """{"id":"s1","name":"书房","mac":"$mac","ip":"10.0.1.2","port":7,
        "note":"PC","favorite":true,"last_woken_at":"2026-01-01T08:00:00+08:00"}"""

    @Before fun start() {
        http.start()
        profile = ServerProfile("1", "家庭", http.url("/relay///").toString(), "qw_test")
    }

    @After fun stop() { http.shutdown() }

    private fun respond(json: String, status: Int = 200) {
        http.enqueue(MockResponse().setResponseCode(status).setBody(json))
    }

    private fun sent(path: String, method: String = "GET"): RecordedRequest {
        val req = http.takeRequest()
        assertEquals("/relay/api/$path", req.path)
        assertEquals(method, req.method)
        assertEquals("qw_test", req.getHeader("X-API-Key"))
        assertEquals("Bearer qw_test", req.getHeader("Authorization"))
        return req
    }

    @Test fun connectionChecksPublicHealthAndAuthenticates() = runBlocking {
        respond("""{"status":"ok","hostname":"HOME"}""")
        respond("""{"authenticated":true}""")
        assertEquals("HOME", api.testConnection(profile.baseUrl, profile.apiKey).getOrThrow())
        sent("health")
        sent("auth/me")
        Unit
    }

    @Test fun authenticationErrorPreservesStatusCodeAndMessage() = runBlocking {
        respond("""{"status":"ok","hostname":"HOME"}""")
        respond("""{"error":{"code":"UNAUTHORIZED","message":"密钥无效"}}""", 401)
        val ex = api.testConnection(profile.baseUrl, profile.apiKey).exceptionOrNull() as ServerApiException
        assertEquals(401, ex.status)
        assertEquals("UNAUTHORIZED", ex.code)
        assertEquals("密钥无效", ex.message)
    }

    @Test fun devicesAndCrudUseServerIdentityOnly() = runBlocking {
        respond("""{"devices":[$device]}""")
        val saved = api.fetchDevices(profile).getOrThrow().single()
        sent("devices")
        assertEquals("server", saved.source)
        assertEquals(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), saved.lastWokenAt)
        assertTrue(saved.favorite)
        assertEquals(7, saved.port)
        respond("""{"device":$device}""", 201)
        assertEquals(saved, api.saveDevice(profile, saved.copy(id = "local", source = "local")).getOrThrow())
        val body = JSONObject(sent("devices", "POST").body.readUtf8())
        assertEquals("书房", body.getString("name"))
        assertFalse(body.has("id"))
        assertFalse(body.has("source"))
        respond("""{"device":$device}""")
        api.saveDevice(profile, saved).getOrThrow()
        sent("devices/s1", "PUT")
        respond("""{"deleted":true,"id":"s1"}""")
        api.deleteDevice(profile, saved.id).getOrThrow()
        sent("devices/s1", "DELETE")
        Unit
    }

    @Test fun lanRequestUsesRefreshAndHandlesNulls() = runBlocking {
        respond("""{"devices":[{"mac":"$mac","ip":"10.1.2.3","hostname":null,"saved_device_id":null,
            "last_seen":"2026-01-01T00:00:00Z","online":true}]}""")
        val lan = api.fetchOnlineLanDevices(profile, true).getOrThrow().single()
        sent("lan/devices?refresh=true")
        assertEquals("", lan.hostname)
        assertNull(lan.savedDeviceId)
        assertEquals("2026-01-01T00:00:00Z", lan.lastSeen)
        assertTrue(lan.online)
    }

    @Test fun lanWarningsSurviveEmptyResultsAndClearWhenAbsent() = runBlocking {
        respond("""{"devices":[],"warning":"cached"}""")
        assertEquals("cached", api.fetchLan(profile).getOrThrow().warning)
        sent("lan/devices?refresh=false")
        respond("""{"devices":[],"warning":"limited"}""")
        assertEquals("limited", api.fetchLan(profile, scan = true).getOrThrow().warning)
        sent("lan/scan", "POST")
        respond("""{"devices":[]}""")
        assertNull(api.fetchLan(profile).getOrThrow().warning)
    }

    @Test fun wakeBodyAndHistoryMatchContract() = runBlocking {
        val entry = """{"id":"h","mac":"$mac","device_name":"书房","ip":"10.1.2.3","port":7,
            "mode":"server","timestamp":"2026-01-01T00:00:00Z","success":true,"message":"已发送"}"""
        respond("""{"ok":true,"packets_sent":9,"history_entry":$entry}""")
        assertEquals("已发送", api.wakeRemote(profile, mac, "10.1.2.3", 7, null, "书房").getOrThrow())
        val body = JSONObject(sent("wake", "POST").body.readUtf8())
        assertEquals(mac, body.getString("mac"))
        assertEquals(7, body.getInt("port"))
        assertEquals(3, body.getInt("repeat"))
        assertEquals("书房", body.getString("device_name"))
        assertTrue(body.has("device_id") && body.isNull("device_id"))
        respond("""{"history":[$entry]}""")
        val item = api.fetchHistory(profile).getOrThrow().single()
        sent("history?limit=50")
        assertEquals(profile.name, item.serverName)
        assertEquals(profile.id, item.serverId)
        assertEquals(WakeMode.SERVER, item.mode)
        assertEquals(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), item.timestampMs)
    }

    @Test fun malformedAndRedirectResponsesDoNotReportSuccess() = runBlocking {
        respond("not json", 502)
        assertEquals("HTTP 502", api.fetchDevices(profile).exceptionOrNull()?.message)
        respond("{}")
        assertTrue(api.fetchDevices(profile).isFailure)
        http.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/untrusted"))
        assertTrue(api.fetchDevices(profile).isFailure)
        assertEquals(3, http.requestCount)
    }
}
