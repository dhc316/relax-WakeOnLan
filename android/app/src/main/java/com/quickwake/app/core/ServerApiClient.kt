package com.quickwake.app.core

import java.io.IOException
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun JSONObject.textOrNull(key: String) = if (isNull(key)) null else getString(key)

internal fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> =
    List(length()) { read(getJSONObject(it)) }

internal fun SavedDevice.fields() = JSONObject()
    .put("name", name).put("mac", mac).put("ip", ip).put("port", port)
    .put("note", note).put("favorite", favorite)
    .put("probe_port", probePort ?: JSONObject.NULL)

internal fun JSONObject.device(source: String, lastWokenAt: Long?) = SavedDevice(
    id = getString("id"), name = getString("name"), mac = getString("mac"),
    ip = textOrNull("ip").orEmpty(), port = optInt("port", 9),
    note = textOrNull("note").orEmpty(), favorite = optBoolean("favorite", false),
    lastWokenAt = lastWokenAt, source = source,
    probePort = if (isNull("probe_port")) null else optInt("probe_port").takeIf { it in 1..65535 }
)

internal fun normalizeBaseUrl(raw: String): String {
    val base = raw.trim().trimEnd('/')
    val url = base.toHttpUrlOrNull()
    require(url != null && url.query == null && url.fragment == null &&
        url.username.isEmpty() && url.password.isEmpty()) { "请输入有效的 HTTP(S) 服务端地址" }
    return url.toString().trimEnd('/')
}

class ServerApiException(val status: Int, val code: String?, message: String) : IOException(message)

class ServerApiClient(client: OkHttpClient = OkHttpClient()) {
    // Never forward the custom API key to a redirect destination or retry a wake POST.
    private val http = client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private suspend fun <T> request(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun ServerProfile.call(
        path: String, method: String = "GET", body: JSONObject? = null
    ): JSONObject {
        val key = apiKey.trim()
        require(key.isNotEmpty()) { "请填写 API Key" }
        val req = Request.Builder()
            .url(normalizeBaseUrl(baseUrl) + "/api/" + path)
            .header("X-API-Key", key)
            .header("Authorization", "Bearer $key")
            .method(method, body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val call = http.newCall(req)
        // A widget broadcast must also finish when a relay stalls across connection/read phases.
        if (path == "wake" && call.timeout().timeoutNanos() == 0L) call.timeout().timeout(8, TimeUnit.SECONDS)
        return call.execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val error = try { JSONObject(raw).optJSONObject("error") } catch (_: JSONException) { null }
                val code = error?.textOrNull("code")
                val message = error?.textOrNull("message")?.takeIf { it.isNotBlank() }
                throw ServerApiException(response.code, code, message ?: code ?: "HTTP ${response.code}")
            }
            JSONObject(raw)
        }
    }

    suspend fun testConnection(baseUrl: String, apiKey: String): Result<String> = request {
        val server = ServerProfile("", "", baseUrl, apiKey)
        val health = server.call("health")
        check(health.optString("status", "ok") == "ok") { "服务端状态异常" }
        // Health is public. Verify the credentials before reporting success.
        check(server.call("auth/me").getBoolean("authenticated")) { "API Key 验证失败" }
        health.getString("hostname")
    }

    private fun serverDevice(json: JSONObject) = json.device(
        "server", json.textOrNull("last_woken_at")?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    )

    suspend fun fetchDevices(server: ServerProfile): Result<List<SavedDevice>> = request {
        server.call("devices").getJSONArray("devices").objects(::serverDevice)
    }

    private fun devicePath(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9_-]+"))) { "设备 ID 无效" }
        return "devices/$id"
    }

    suspend fun saveDevice(server: ServerProfile, device: SavedDevice): Result<SavedDevice> = request {
        val response = if (device.source == "server" && device.id.isNotBlank()) {
            server.call(devicePath(device.id), "PUT", device.fields())
        } else {
            server.call("devices", "POST", device.fields())
        }
        serverDevice(response.getJSONObject("device"))
    }

    suspend fun deleteDevice(server: ServerProfile, deviceId: String): Result<Unit> = request {
        check(server.call(devicePath(deviceId), "DELETE").getBoolean("deleted")) { "删除设备失败" }
    }

    suspend fun fetchOnlineLanDevices(
        server: ServerProfile, refresh: Boolean = false
    ): Result<List<OnlineLanDevice>> = fetchLan(server, refresh).map { it.devices }

    suspend fun fetchLan(server: ServerProfile, refresh: Boolean = false, scan: Boolean = false): Result<LanResult> = request {
        val response = if (scan) server.call("lan/scan", "POST", JSONObject())
            else server.call("lan/devices?refresh=$refresh")
        val devices = response.getJSONArray("devices").objects {
            OnlineLanDevice(
                ip = it.getString("ip"), mac = it.getString("mac"),
                hostname = it.textOrNull("hostname").orEmpty(), online = it.optBoolean("online", true),
                lastSeen = it.textOrNull("last_seen").orEmpty(), savedDeviceId = it.textOrNull("saved_device_id"),
                reachability = it.optString("reachability", "arp_cache"),
                arpState = it.optString("arp_state", "arp_cache")
            )
        }
        LanResult(devices, response.textOrNull("warning"))
    }

    private fun schedulePath(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9_-]+"))) { "计划 ID 无效" }
        return "schedules/$id"
    }

    private fun schedule(json: JSONObject) = WakeSchedule(
        id = json.getString("id"), name = json.getString("name"), deviceId = json.textOrNull("device_id"),
        mac = json.getString("mac"), ip = json.getString("ip"), port = json.getInt("port"),
        cron = json.getString("cron"), enabled = json.getBoolean("enabled"),
        nextRunAt = json.textOrNull("next_run_at"), lastRunAt = json.textOrNull("last_run_at"),
        lastStatus = json.textOrNull("last_status"), lastMessage = json.textOrNull("last_message")
    )

    suspend fun fetchSchedules(server: ServerProfile): Result<List<WakeSchedule>> = request {
        server.call("schedules").getJSONArray("schedules").objects(::schedule)
    }

    suspend fun createSchedule(
        server: ServerProfile, name: String, mac: String, ip: String, port: Int, cron: String,
        deviceId: String? = null, enabled: Boolean = true
    ): Result<WakeSchedule> = request {
        val body = JSONObject().put("name", name).put("mac", mac).put("ip", ip).put("port", port)
            .put("cron", cron).put("device_id", deviceId ?: JSONObject.NULL).put("enabled", enabled)
        schedule(server.call("schedules", "POST", body).getJSONObject("schedule"))
    }

    suspend fun updateSchedule(
        server: ServerProfile, scheduleId: String, patch: JSONObject
    ): Result<WakeSchedule> = request {
        schedule(server.call(schedulePath(scheduleId), "PUT", patch).getJSONObject("schedule"))
    }

    suspend fun deleteSchedule(server: ServerProfile, scheduleId: String): Result<Unit> = request {
        check(server.call(schedulePath(scheduleId), "DELETE").getBoolean("deleted")) { "删除计划失败" }
    }

    suspend fun runSchedule(server: ServerProfile, scheduleId: String): Result<WakeSchedule> = request {
        val response = server.call(schedulePath(scheduleId) + "/run", "POST", JSONObject())
        check(response.getBoolean("ok")) { "执行计划失败" }
        schedule(response.getJSONObject("schedule"))
    }

    suspend fun fetchHistory(server: ServerProfile): Result<List<WakeHistoryItem>> = request {
        server.call("history?limit=50").getJSONArray("history").objects {
            WakeHistoryItem(
                id = it.getString("id"), deviceName = it.textOrNull("device_name").orEmpty(),
                mac = it.getString("mac"), ip = it.textOrNull("ip").orEmpty(), port = it.optInt("port", 9),
                mode = WakeMode.valueOf(it.optString("mode", "server").uppercase()), serverName = server.name,
                success = it.getBoolean("success"), message = it.getString("message"),
                timestampMs = OffsetDateTime.parse(it.getString("timestamp")).toInstant().toEpochMilli(),
                serverId = server.id
            )
        }
    }

    suspend fun wakeRemote(
        server: ServerProfile, mac: String, ip: String, port: Int, deviceId: String?, deviceName: String
    ): Result<String> = request {
        val body = JSONObject().put("mac", mac).put("ip", ip).put("port", port)
            .put("device_id", deviceId ?: JSONObject.NULL).put("device_name", deviceName).put("repeat", 3)
        val json = server.call("wake", "POST", body)
        check(json.getBoolean("ok")) { json.optJSONObject("error")?.textOrNull("message") ?: "服务端唤醒失败" }
        json.optJSONObject("history_entry")?.textOrNull("message")
            ?: "已通过服务端发送 ${json.getInt("packets_sent")} 个魔术包"
    }

    suspend fun probeHost(server: ServerProfile, ip: String): Result<Boolean> = request {
        val body = JSONObject().put("ip", ip).put("timeout", 1.2)
        server.call("probe", "POST", body).optBoolean("online", false)
    }

    suspend fun fetchDeviceStatuses(server: ServerProfile): Result<Map<String, Boolean>> = request {
        val statuses = server.call("devices/status").optJSONObject("statuses") ?: return@request emptyMap()
        val result = mutableMapOf<String, Boolean>()
        val keys = statuses.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val entry = statuses.optJSONObject(id) ?: continue
            if (entry.optBoolean("checked", false)) {
                result[id] = entry.optBoolean("online", false)
            }
        }
        result
    }
}
