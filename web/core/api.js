(function (root) {
  "use strict";

  function createApiClient({ baseUrl = "", token, apiKey, fetch: fetchImpl } = {}) {
    const base = baseUrl.trim().replace(/\/+$/, "");

    async function request(path, method = "GET", body) {
      const headers = { Accept: "application/json" };
      if (token) headers.Authorization = "Bearer " + token;
      if (apiKey) headers["X-API-Key"] = apiKey;
      const options = { method, headers, redirect: "error" };
      if (body !== undefined) {
        headers["Content-Type"] = "application/json";
        options.body = JSON.stringify(body);
      }

      const url = base + "/api" + path;
      const response = await (fetchImpl ? fetchImpl(url, options) : root.fetch(url, options));
      if (response.status === 204) return null;
      let data;
      try {
        data = await response.json();
      } catch {
        if (response.ok) {
          throw Object.assign(new Error("服务端未返回有效的 JSON"), {
            status: response.status, code: "INVALID_RESPONSE",
          });
        }
      }
      if (!response.ok) {
        const error = data?.error;
        throw Object.assign(new Error(error?.message || "HTTP " + response.status), {
          status: response.status, code: error?.code || "HTTP_ERROR",
        });
      }
      return data;
    }

    const devicePath = (id) => "/devices/" + encodeURIComponent(id);
    const schedulePath = (id) => "/schedules/" + encodeURIComponent(id);
    return {
      health: () => request("/health"),
      setup: (password) => request("/auth/setup", "POST", { password }),
      login: ({ password, apiKey }) => request("/auth/login", "POST",
        apiKey != null ? { api_key: apiKey } : { password }),
      me: () => request("/auth/me"),
      rotateKey: () => request("/auth/rotate-key", "POST"),
      changePassword: (currentPassword, newPassword) => request("/auth/password", "POST", {
        current_password: currentPassword, new_password: newPassword,
      }),
      wake: ({ mac, ip, port, device_id, device_name, repeat }) => request("/wake", "POST", {
        mac, ip, port, device_id, device_name, repeat,
      }),
      exportBackup: () => request("/backup"),
      importBackup: (payload) => request("/backup/import", "POST", payload),
      wakeBatch: (deviceIds, delayMs = 0) => request("/wake/batch", "POST", {
        device_ids: deviceIds, delay_ms: delayMs,
      }),
      getDevices: () => request("/devices"),
      getDeviceStatuses: () => request("/devices/status"),
      probeHost: (ip, ports, timeout) => request("/probe", "POST", {
        ip,
        ...(ports !== undefined ? { ports } : {}),
        ...(timeout !== undefined ? { timeout } : {}),
      }),
      createDevice: (payload) => request("/devices", "POST", payload),
      updateDevice: (id, payload) => request(devicePath(id), "PUT", payload),
      deleteDevice: (id) => request(devicePath(id), "DELETE"),
      getSchedules: () => request("/schedules"),
      createSchedule: (payload) => request("/schedules", "POST", payload),
      updateSchedule: (id, payload) => request(schedulePath(id), "PUT", payload),
      deleteSchedule: (id) => request(schedulePath(id), "DELETE"),
      runSchedule: (id) => request(schedulePath(id) + "/run", "POST"),
      getLanDevices: (refresh = false) => request("/lan/devices?refresh=" + Boolean(refresh)),
      scanLan: () => request("/lan/scan", "POST"),
      getHistory: (limit = 50) => request("/history?limit=" + encodeURIComponent(limit)),
      clearHistory: () => request("/history", "DELETE"),
      getServerInfo: () => request("/server/info"),
      updateServerSettings: (settings) => request("/server/settings", "PUT", settings),
    };
  }

  root.QuickWakeApi = createApiClient;
  if (typeof module !== "undefined") {
    module.exports = createApiClient;
    module.exports.createApiClient = createApiClient;
  }
})(globalThis);
