(function (root) {
  "use strict";

  const commonJS = typeof module !== "undefined";
  const { normalizeMac, isValidIpv4, parsePort, parseOptionalPort, isValidOptionalPort, parsePairingPayload, isValidCron }
    = commonJS ? require("./validators.js") : root.QuickWakeValidators;
  const createApiClient = commonJS ? require("./api.js") : root.QuickWakeApi;
  const TOKEN = "qw_session_token";
  const SERVERS = "qw_remote_servers";
  const ACTIVE = "qw_active_server_id";
  const MODE = "qw_mode";

  function serverUrl(raw) {
    const url = new URL(raw.trim());
    if (!["http:", "https:"].includes(url.protocol) || url.username || url.password || /[?#]/.test(url.href)) {
      throw new Error("请输入有效的 HTTP 或 HTTPS 服务端地址");
    }
    return url.href.replace(/\/+$/, "");
  }

  function blankDraft(port) {
    return { selectedDeviceId: null, draftName: "", draftMac: "", draftIp: "", draftPort: port,
      draftProbePort: "", draftNote: "" };
  }

  function emptyTarget(port) {
    return {
      ...blankDraft(port), savedDevices: [], lanDevices: [], history: [], schedules: [], lanWarning: null,
      deviceStatuses: {}, checkingStatuses: false, wakeProbeState: "idle",
      wakeStatus: "idle", wakeMessage: "", scanningLan: false, loading: false, toast: null,
    };
  }

  function isUnicastProbeIp(ip) {
    const clean = (ip || "").trim();
    if (!clean || !isValidIpv4(clean)) return false;
    const last = Number(clean.split(".")[3]);
    return last !== 0 && last !== 255 && clean !== "255.255.255.255";
  }

  function createQuickWakeCore(options = {}) {
    const client = (config) => createApiClient({ fetch: options.fetch, ...config });
    const publicApi = client({});
    const listeners = new Set();
    let storage;
    try { storage = options.storage ?? options.localStorage ?? root.localStorage; } catch { /* unavailable */ }
    function read(key) {
      try { return storage?.getItem(key) ?? null; } catch { return null; }
    }
    function persist(key, value) {
      try {
        if (value == null) storage?.removeItem(key);
        else storage?.setItem(key, value);
      } catch { /* Keep the live session usable when storage is blocked or full. */ }
    }

    const servers = [];
    try {
      const profiles = JSON.parse(read(SERVERS));
      if (Array.isArray(profiles)) {
        for (const p of profiles) {
          if (![p?.id, p?.name, p?.url, p?.apiKey].every((s) => typeof s === "string" && s.trim())) continue;
          try { servers.push({ id: p.id, name: p.name, url: serverUrl(p.url), apiKey: p.apiKey }); }
          catch { /* Skip an invalid stored URL without dropping the other profiles. */ }
        }
      }
    } catch { /* Ignore corrupt JSON. */ }
    const activeId = read(ACTIVE);
    let state = {
      ready: false, health: null, authenticated: false, hasPassword: true, setupLocalOnly: true,
      needsSetup: false, authError: null, serverInfo: null,
      mode: read(MODE) === "remote" ? "remote" : "local", servers,
      activeServerId: servers.find((s) => s.id === activeId)?.id ?? servers[0]?.id ?? null,
      ...emptyTarget(9),
    };
    const probeIntervalMs = options.probeIntervalMs ?? 3000;
    const probeMaxAttempts = options.probeMaxAttempts ?? 15;
    let token = read(TOKEN);
    let admin = null;
    let target = null;
    let remotePort = 9;
    let pendingSave = null;
    let pendingStatusCheck = null;
    let pendingDeviceWakes = null;
    let authAttempt = 0;
    let toastId = 0;
    let wakeTimer;
    let probeTimer;
    let probeRunId = 0;

    function subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    }
    function patch(changes) {
      state = { ...state, ...changes };
      for (const listener of listeners) listener(state);
    }
    function toast(text, kind = "success") {
      patch({ toast: { id: ++toastId, text, kind } });
    }
    function defaultPort(mode = state.mode) {
      return mode === "remote" ? remotePort : parsePort(state.serverInfo?.default_port);
    }
    function cancelWakeProbe(resetUi = false) {
      ++probeRunId;
      clearTimeout(probeTimer);
      if (resetUi && state.wakeProbeState !== "idle") {
        patch({ wakeProbeState: "idle" });
      }
    }
    function logout(authError = null) {
      ++authAttempt;
      clearTimeout(wakeTimer);
      cancelWakeProbe(false);
      token = admin = target = null;
      persist(TOKEN, null);
      remotePort = 9;
      pendingSave = pendingStatusCheck = pendingDeviceWakes = null;
      patch({ ...emptyTarget(9), ready: true, authenticated: false, hasPassword: true, serverInfo: null, authError });
    }

    // Only the local session can administer this server. Each new route gets its
    // own client identity so old replies (even a 401) cannot affect a new route.
    async function perform(api, request, commit, fallback, onError) {
      if (!api) {
        const message = state.authenticated ? "请先添加或选择远程服务端" : "请先登录";
        if (onError) onError(message);
        else toast(message, "error");
        return fallback;
      }
      try {
        const result = await request(api);
        if (api !== target && api !== admin) return fallback;
        return commit(result);
      } catch (error) {
        if (api !== target && api !== admin) return fallback;
        if (error.status === 401 && (api === admin || state.mode === "local")) logout(error.message);
        else if (onError) onError(error.message);
        else toast(error.message, "error");
        return fallback;
      }
    }

    async function authenticate(credentials) {
      const attempt = ++authAttempt;
      patch({ authError: null, loading: true });
      try {
        let health = state.health;
        let hasPassword = true;
        if (!credentials) {
          health = await publicApi.health();
          if (attempt !== authAttempt) return false;
          // Keep the local hostname available to the login prompt even if /me rejects a stale session.
          patch({ health, needsSetup: !health.initialized, setupLocalOnly: health.setup_local_only ?? true });
          if (!health.initialized || !token) {
            if (!health.initialized) {
              token = null;
              persist(TOKEN, null);
            }
            patch({ ready: true, loading: false });
            return false;
          }
          const me = await client({ token }).me();
          if (attempt !== authAttempt) return false;
          if (!me.authenticated) throw Object.assign(new Error("请重新登录"), { status: 401 });
          hasPassword = me.has_password ?? true;
        } else {
          const session = await credentials();
          if (attempt !== authAttempt) return false;
          if (!session.token) throw new Error("服务端未返回登录凭据");
          token = session.token;
          persist(TOKEN, token);
          health = { ...health, initialized: true };
        }
        admin = client({ token });
        patch({ health, ready: true, needsSetup: false, authenticated: true, hasPassword });
        await routeTo(state.mode, state.activeServerId);
        return attempt === authAttempt && state.authenticated;
      } catch (error) {
        if (attempt !== authAttempt) return false;
        if (error.status === 401) logout(error.message);
        else patch({ ready: true, loading: false, authError: error.message,
          needsSetup: state.needsSetup && error.code !== "SETUP_ALREADY_DONE" });
        return false;
      }
    }

    async function routeTo(mode, activeServerId) {
      clearTimeout(wakeTimer);
      cancelWakeProbe(false);
      const profile = state.servers.find((s) => s.id === activeServerId);
      target = null;
      if (admin && mode === "local") target = client({ token });
      if (admin && mode === "remote" && profile) {
        target = client({ baseUrl: profile.url, apiKey: profile.apiKey });
      }
      persist(MODE, mode);
      persist(ACTIVE, activeServerId);
      remotePort = 9;
      pendingSave = pendingStatusCheck = pendingDeviceWakes = null;
      patch({ ...emptyTarget(defaultPort(mode)), mode, activeServerId });
      await refreshAll();
    }

    function applyInfo(info) {
      const useDefault = state.mode === "local" && !state.selectedDeviceId && state.draftPort === defaultPort();
      patch({ serverInfo: info, hasPassword: info.has_password ?? state.hasPassword,
        ...(useDefault ? { draftPort: parsePort(info.default_port) } : {}) });
    }

    function markWoken(devices, entry) {
      return devices.map((d) =>
        (entry.device_id ? d.id === entry.device_id : d.mac === entry.mac)
          ? { ...d, last_woken_at: entry.timestamp } : d);
    }

    let pendingRefresh;
    function refreshAll() {
      if (state.loading) return pendingRefresh;
      return pendingRefresh = loadAll();
    }

    async function loadAll() {
      if (!admin || state.loading) return;
      const current = target;
      const before = state;
      patch({ loading: true });
      const jobs = [];
      if (state.mode === "local" || !state.serverInfo) {
        jobs.push(perform(admin, (api) => api.getServerInfo(), (info) => {
          if (state.serverInfo === before.serverInfo) applyInfo(info);
        }));
      }
      if (current) {
        if (state.mode === "remote") {
          jobs.push(perform(current, (api) => api.getServerInfo(), (info) => {
            const useDefault = !state.selectedDeviceId && state.draftPort === remotePort;
            remotePort = parsePort(info.default_port);
            if (useDefault) patch({ draftPort: remotePort });
          }));
        }
        // Replay wakes even if the first device list hasn't arrived yet. CRUD invalidates the snapshot.
        const wakes = pendingDeviceWakes = [];
        // Do not overwrite edits, a wake, or an explicit scan completed during this refresh.
        jobs.push(
          perform(current, (api) => api.getSchedules().catch((error) => {
            if (error.status === 404) return { schedules: [] };
            throw error;
          }), ({ schedules }) => {
            if (state.schedules === before.schedules) patch({ schedules });
          }),
          perform(current, (api) => api.getDevices(), ({ devices }) => {
            if (pendingDeviceWakes === wakes) patch({ savedDevices: wakes.reduce(markWoken, devices) });
          }).finally(() => {
            if (pendingDeviceWakes === wakes) pendingDeviceWakes = null;
          }),
          perform(current, (api) => api.getLanDevices(), ({ devices, warning }) => {
            if (state.lanDevices === before.lanDevices) patch({ lanDevices: devices, lanWarning: warning ?? null });
          }),
          perform(current, (api) => api.getHistory(), ({ history }) => {
            if (state.history === before.history) patch({ history });
          })
        );
      }
      await Promise.all(jobs);
      if (current === target) {
        patch({ loading: false });
        if (current && state.savedDevices.length > 0 && options.autoProbeStatuses !== false) {
          void refreshDeviceStatuses();
        }
      }
    }

    function refreshDeviceStatuses() {
      const current = target;
      if (!current) return Promise.resolve();
      if (pendingStatusCheck) return pendingStatusCheck;
      patch({ checkingStatuses: true });
      const req = current.getDeviceStatuses()
        .then((res) => {
          if (current !== target) return;
          patch({ deviceStatuses: res?.statuses || {}, checkingStatuses: false });
        })
        .catch(() => {
          if (current === target) patch({ checkingStatuses: false });
        })
        .finally(() => {
          if (pendingStatusCheck === req) pendingStatusCheck = null;
        });
      pendingStatusCheck = req;
      return req;
    }

    async function scanLan() {
      if (state.scanningLan) return;
      const current = target;
      patch({ scanningLan: true });
      await perform(current, (api) => api.scanLan(), ({ devices, warning }) => {
        patch({ lanDevices: devices, lanWarning: warning ?? null });
      });
      if (current === target) patch({ scanningLan: false });
    }

    function exportBackup() {
      return perform(target, (api) => api.exportBackup(), (backup) => backup, null);
    }

    async function refreshAfterChange(request) {
      const current = target;
      const result = await perform(current, request, (data) => data, null);
      if (!result || current !== target) return null;
      // A refresh started before the mutation may still contain the old snapshot.
      if (state.loading) await pendingRefresh;
      if (current !== target) return null;
      await refreshAll();
      return current === target ? result : null;
    }

    async function importBackup(payload) {
      const result = await refreshAfterChange((api) => {
        const parsed = typeof payload === "string" ? JSON.parse(payload) : payload;
        if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
          throw new Error("备份格式无效");
        }
        return api.importBackup(parsed);
      });
      if (result) toast("备份已导入");
      return result;
    }

    async function wakeBatch(deviceIds, delayMs = 0) {
      const result = await refreshAfterChange((api) => api.wakeBatch(deviceIds, delayMs));
      if (result) {
        toast(`已批量唤醒 ${result.succeeded}/${result.total} 台设备`, result.failed ? "error" : "success");
      }
      return result;
    }

    function wakeAllSaved(delayMs = 0) {
      return wakeBatch(state.savedDevices.map((device) => device.id), delayMs);
    }

    async function clearHistory() {
      await perform(target, (api) => api.clearHistory(), () => {
        patch({ history: [] });
        toast("唤醒历史已清空");
      });
    }

    function saveSchedule(id, payload) {
      return perform(target, (api) => {
        if ((id == null || "cron" in payload) && !isValidCron(payload.cron)) {
          throw new Error("请输入有效的五段 Cron 表达式");
        }
        return id == null ? api.createSchedule(payload) : api.updateSchedule(id, payload);
      }, ({ schedule }) => {
        mergeSchedule(schedule);
        toast("定时任务已保存");
        return schedule;
      }, null);
    }
    function mergeSchedule(schedule) {
      const schedules = state.schedules.slice();
      const index = schedules.findIndex((s) => s.id === schedule.id);
      if (index < 0) schedules.unshift(schedule);
      else schedules[index] = schedule;
      patch({ schedules });
    }
    function deleteSchedule(id) {
      return perform(target, (api) => api.deleteSchedule(id), () => {
        patch({ schedules: state.schedules.filter((s) => s.id !== id) });
        toast("定时任务已删除");
        return true;
      }, false);
    }
    function runSchedule(id) {
      return perform(target, (api) => api.runSchedule(id), (result) => {
        mergeSchedule(result.schedule);
        toast(result.schedule.last_message || "定时任务已执行", result.ok ? "success" : "error");
        return result;
      }, null);
    }

    function setDraft({ name, mac, ip, port, probePort, note, selectedDeviceId }) {
      patch({
        draftName: name ?? state.draftName, draftMac: mac ?? state.draftMac,
        draftIp: ip ?? state.draftIp, draftNote: note ?? state.draftNote,
        draftPort: port === undefined ? state.draftPort : parsePort(port, defaultPort()),
        draftProbePort: probePort === undefined ? state.draftProbePort : String(probePort ?? ""),
        selectedDeviceId: selectedDeviceId === undefined ? state.selectedDeviceId : selectedDeviceId,
      });
    }
    function currentDevice() {
      return { id: state.selectedDeviceId, name: state.draftName, mac: state.draftMac,
        ip: state.draftIp, port: state.draftPort, probePort: state.draftProbePort, note: state.draftNote };
    }
    function selectDevice(device) {
      setDraft({ selectedDeviceId: device.id ?? null, name: device.name || "",
        mac: normalizeMac(device.mac), ip: device.ip || "", port: device.port ?? defaultPort(),
        probePort: device.probe_port ?? "", note: device.note || "" });
    }
    function selectLanDevice(device) {
      const mac = normalizeMac(device.mac);
      const saved = state.savedDevices.find((d) => d.id === device.saved_device_id || d.mac === mac);
      selectDevice({ ...saved, mac, ip: device.ip, name: saved?.name || device.hostname || device.ip });
    }
    function newBlankDevice() {
      patch(blankDraft(defaultPort()));
    }
    function validatedDevice(device) {
      const mac = normalizeMac(device.mac);
      const ip = (device.ip ?? "").trim();
      if (!mac) throw new Error("请输入有效的 MAC 地址");
      if (!isValidIpv4(ip)) throw new Error("请输入有效的 IPv4 地址");
      return { mac, ip, name: device.name?.trim() || mac, port: parsePort(device.port, defaultPort()) };
    }
    function replaceDevices(savedDevices) {
      pendingDeviceWakes = null;
      const byMac = new Map(savedDevices.map((d) => [d.mac, d.id]));
      const lanDevices = state.lanDevices.map((d) => ({ ...d, saved_device_id: byMac.get(d.mac) ?? null }));
      patch({ savedDevices, lanDevices });
    }
    function saveCurrentDevice() {
      if (pendingSave) return pendingSave;
      const draft = currentDevice();
      const save = perform(target, (api) => {
        if (!isValidOptionalPort(draft.probePort)) throw new Error("探测端口应为空或 1–65535 的整数");
        const payload = { ...validatedDevice(draft), note: draft.note, probe_port: parseOptionalPort(draft.probePort) };
        return draft.id ? api.updateDevice(draft.id, payload) : api.createDevice({ ...payload, favorite: false });
      }, ({ device }) => {
        replaceDevices([device, ...state.savedDevices.filter((d) => d.id !== device.id)]);
        const now = currentDevice();
        if (Object.keys(draft).every((key) => draft[key] === now[key])) selectDevice(device);
        toast("设备已保存");
        return device;
      }, null).finally(() => {
        if (pendingSave === save) pendingSave = null;
      });
      pendingSave = save;
      return save;
    }
    function renameDevice(id, name) {
      return perform(target, (api) => api.updateDevice(id, { name: name.trim() }), ({ device }) => {
        pendingDeviceWakes = null;
        patch({ savedDevices: state.savedDevices.map((d) => d.id === id ? device : d) });
        if (state.selectedDeviceId === id) setDraft({ name: device.name });
        toast("设备已重命名");
        return device;
      }, null);
    }
    function deleteDevice(id) {
      return perform(target, (api) => api.deleteDevice(id), () => {
        replaceDevices(state.savedDevices.filter((d) => d.id !== id));
        if (state.selectedDeviceId === id) newBlankDevice();
        toast("设备已删除");
        return true;
      }, false);
    }

    function finishWake(wakeStatus, wakeMessage, wakeProbeState = "idle") {
      clearTimeout(wakeTimer);
      patch({ wakeStatus, wakeMessage, wakeProbeState });
      wakeTimer = setTimeout(() => patch({ wakeStatus: "idle", wakeMessage: "", wakeProbeState: "idle" }), 3000);
      wakeTimer.unref?.();
    }
    function startWakeProbe(api, ip, deviceId, initialMessage) {
      if (!api || !isUnicastProbeIp(ip)) return false;
      const runId = ++probeRunId;
      clearTimeout(probeTimer);
      clearTimeout(wakeTimer);
      patch({ wakeStatus: "success", wakeProbeState: "waiting", wakeMessage: initialMessage || "魔术包已发送，正在等待主机上线..." });

      let attempts = 0;
      const poll = async () => {
        if (runId !== probeRunId || api !== target) return;
        attempts += 1;
        try {
          const res = await api.probeHost(ip);
          if (runId !== probeRunId || api !== target) return;
          if (res?.online) {
            const nextStatuses = deviceId
              ? { ...state.deviceStatuses, [deviceId]: res }
              : state.deviceStatuses;
            patch({ deviceStatuses: nextStatuses });
            finishWake("success", "主机已上线", "online");
            return;
          }
        } catch {
          // Older server without /api/probe or transient error: fall back cleanly.
          if (runId !== probeRunId || api !== target) return;
          if (attempts === 1) {
            finishWake("success", "魔术包已发送", "idle");
            return;
          }
        }
        if (attempts >= probeMaxAttempts) {
          finishWake("success", "魔术包已发送（主机暂未响应探测）", "timeout");
          return;
        }
        probeTimer = setTimeout(poll, probeIntervalMs);
        probeTimer.unref?.();
      };
      probeTimer = setTimeout(poll, probeIntervalMs);
      probeTimer.unref?.();
      return true;
    }
    function wakeCurrent() {
      const draft = currentDevice();
      const saved = state.savedDevices.find((d) => d.id === draft.id);
      if (!saved || normalizeMac(saved.mac) !== normalizeMac(draft.mac)) draft.id = undefined;
      return wakeDevice(draft);
    }
    async function wakeDevice(device) {
      if (state.wakeStatus === "sending" && state.wakeProbeState !== "waiting") return false;
      clearTimeout(wakeTimer);
      cancelWakeProbe(false);
      const current = target;
      let validatedIp = "";
      patch({ wakeStatus: "sending", wakeProbeState: "idle", wakeMessage: "正在发送魔术包…" });
      return perform(current, (api) => {
        const { name, mac, ip, port } = validatedDevice(device);
        validatedIp = ip;
        // Omit unspecified remote defaults so the relay applies its own settings.
        return api.wake({ mac, ip: ip || undefined, port, device_id: device.id, device_name: name,
          repeat: state.mode === "local" ? state.serverInfo?.default_repeat ?? 3 : undefined });
      }, ({ history_entry: entry, packets_sent }) => {
        if (entry) {
          pendingDeviceWakes?.push(entry);
          const savedDevices = markWoken(state.savedDevices, entry);
          patch({ savedDevices, history: [entry, ...state.history.filter((h) => h.id !== entry.id)].slice(0, 50) });
        }
        const initialMsg = entry?.message || "已发送 " + packets_sent + " 个魔术包";
        const probeIp = validatedIp || entry?.ip || "";
        const startedProbe = options.enablePostWakeProbe !== false && startWakeProbe(current, probeIp, entry?.device_id || device.id, initialMsg);
        if (!startedProbe) {
          finishWake("success", initialMsg);
        }
        return true;
      }, false, (message) => finishWake("error", message));
    }

    async function importPairingPayload(raw) {
      const profile = parsePairingPayload(raw);
      if (profile) return saveRemoteServer(profile);
      toast("无效的配对信息", "error");
      return null;
    }
    async function saveRemoteServer({ id, name, url, apiKey }) {
      let profile;
      try {
        if (!apiKey.trim()) throw new Error("请输入 API Key");
        const base = serverUrl(url);
        profile = { id: id || root.crypto?.randomUUID?.() || String(Date.now()) + "-" + Math.random(),
          name: name.trim() || base, url: base, apiKey: apiKey.trim() };
      } catch (error) {
        toast(error.message, "error");
        return null;
      }
      const servers = [...state.servers.filter((s) => s.id !== profile.id), profile];
      persist(SERVERS, JSON.stringify(servers));
      persist(ACTIVE, profile.id);
      patch({ servers, activeServerId: profile.id });
      if (state.mode === "remote") await routeTo("remote", profile.id);
      toast("远程服务端已保存");
      return profile;
    }
    function deleteRemoteServer(id) {
      const servers = state.servers.filter((s) => s.id !== id);
      const activeServerId = id === state.activeServerId ? servers[0]?.id ?? null : state.activeServerId;
      const reconnect = id === state.activeServerId && state.mode === "remote";
      persist(SERVERS, JSON.stringify(servers));
      persist(ACTIVE, activeServerId);
      patch({ servers, activeServerId });
      if (reconnect) void routeTo("remote", activeServerId);
    }
    async function selectRemoteServer(id) {
      if (!state.servers.some((s) => s.id === id)) return toast("找不到远程服务端", "error");
      await routeTo("remote", id);
    }
    async function testRemoteServer(url, apiKey) {
      try {
        if (!apiKey.trim()) throw new Error("请输入 API Key");
        const remote = client({ baseUrl: serverUrl(url), apiKey: apiKey.trim() });
        const { hostname } = await remote.health();
        if (!(await remote.me()).authenticated) throw new Error("远程服务端认证失败");
        return { ok: true, hostname, message: "连接成功：" + hostname };
      } catch (error) {
        return { ok: false, message: error.message };
      }
    }
    function rotateApiKey() {
      return perform(admin, (api) => api.rotateKey(), ({ api_key }) => {
        patch({ serverInfo: { ...state.serverInfo, api_key } });
        toast("API Key 已重置");
        return api_key;
      }, null);
    }
    function updatePassword(currentPassword, newPassword) {
      return perform(admin, (api) => api.changePassword(currentPassword, newPassword), () => {
        // Changing the password rotates the signing secret and invalidates all sessions.
        logout();
        toast("密码已更新，请重新登录", "info");
        return true;
      }, false);
    }
    function updateServerSettings(settings) {
      return perform(admin, (api) => api.updateServerSettings(settings), ({ ok, ...defaults }) => {
        applyInfo({ ...state.serverInfo, ...defaults });
        toast("默认唤醒参数已保存");
        return ok;
      }, false);
    }
    return {
      subscribe, getState: () => state,
      async init() { await authenticate(); },
      setupPassword: (password) => authenticate(() => publicApi.setup(password)),
      login: (credentials) => authenticate(() => publicApi.login(credentials)),
      logout: () => logout(),
      async setMode(mode) {
        if (mode !== "local" && mode !== "remote") return;
        if (mode !== state.mode) await routeTo(mode, state.activeServerId);
      },
      setDraft, selectDevice, selectLanDevice, newBlankDevice, saveCurrentDevice, renameDevice, deleteDevice,
      wakeCurrent, wakeDevice, refreshAll, refreshDeviceStatuses, cancelWakeProbe, scanLan, clearHistory,
      exportBackup, importBackup, wakeBatch, wakeAllSaved,
      createSchedule: (payload) => saveSchedule(null, payload),
      updateSchedule: saveSchedule,
      toggleSchedule: (id, enabled) => saveSchedule(id, { enabled }),
      deleteSchedule, runSchedule, importPairingPayload,
      saveRemoteServer, deleteRemoteServer, selectRemoteServer, testRemoteServer,
      rotateApiKey, updatePassword, updateServerSettings, dismissToast: () => patch({ toast: null }),
    };
  }

  root.QuickWakeCore = createQuickWakeCore();
  if (commonJS) module.exports.createQuickWakeCore = createQuickWakeCore;
})(globalThis);
