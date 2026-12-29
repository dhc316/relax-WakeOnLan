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

internal fun JSONObject.device(source: String, lastWokenAt: Long?) = SavedDevice(
    id = getString("id"), name = getString("name"), mac = getString("mac"),
    ip = textOrNull("ip").orEmpty(), port = optInt("port", 9),
    note = textOrNull("note").orEmpty(), favorite = optBoolean("favorite", false),
    lastWokenAt = lastWokenAt, source = source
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
        return http.newCall(req).execute().use { response ->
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
                lastSeen = it.textOrNull("last_seen").orEmpty(), savedDeviceId = it.textOrNull("saved_device_id")
            )
        }
        LanResult(devices, response.textOrNull("warning"))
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
