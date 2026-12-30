import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";
import { createHash } from "node:crypto";
import qr from "../web/core/qr.js";
import validators from "../web/core/validators.js";
import { createApiClient } from "../web/core/api.js";
import { createQuickWakeCore } from "../web/core/store.js";

const { normalizeMac, formatMacInput, isValidMac, isValidIpv4, parsePort } = validators;
const MAC = "AA:BB:CC:DD:EE:FF";
const REMOTE = "https://wol.example.com";
const profile = { name: "Home", url: REMOTE + "///", apiKey: "qw_home" };
const device = { name: "PC", mac: MAC, ip: "192.168.1.10", port: 7, note: "desk", favorite: false };
const defaults = { default_broadcast: "192.168.1.255", default_port: 7, default_repeat: 4 };
const json = (data, status = 200) => Response.json(data, { status });
const denied = () => json({ error: { code: "UNAUTHORIZED", message: "登录凭据无效" } }, 401);

test("classic scripts and CommonJS expose the same controller surface without a bundler", async () => {
  const context = vm.createContext({ URL, TextEncoder, setTimeout, clearTimeout });
  vm.runInContext("window = globalThis", context);
  for (const name of ["validators", "qr", "api", "store"]) {
    const source = await readFile(new URL("../web/core/" + name + ".js", import.meta.url), "utf8");
    vm.runInContext(source, context, { filename: name + ".js" });
  }
  const browser = context.window;
  assert.equal(browser.QuickWakeQr.toSvg("test"), qr.toSvg("test"));
  assert.equal(browser.QuickWakeValidators.normalizeMac("aabbccddeeff"), MAC);
  assert.equal(typeof browser.QuickWakeApi().getDevices, "function");
  assert.equal(globalThis.QuickWakeValidators, validators);
  assert.equal(globalThis.QuickWakeApi, createApiClient);
  assert.deepEqual(Object.keys(browser.QuickWakeCore), Object.keys(globalThis.QuickWakeCore));
  browser.fetch = async () => json({ initialized: false });
  await browser.QuickWakeCore.init();
  assert.equal(browser.QuickWakeCore.getState().needsSetup, true);
});

test("MAC normalization validates the full address, not just the first twelve hex digits", () => {
  for (const raw of ["aabbccDDEEFF", " aa:bb:cc:dd:ee:ff ", "aa-bb-cc-dd-ee-ff",
    "AA.BB.CC.DD.EE.FF", "aabb.ccdd.eeff", "aa bb cc dd ee ff"]) {
    assert.equal(normalizeMac(raw), MAC);
    assert.equal(isValidMac(raw), true);
  }
  for (const raw of [null, 123456789012, "", "aabbccddeef", "aabbccddeeff0", "aa_bb_cc_dd_ee_ff",
    "aabbccddeefg", "aa:bb:cc:dd:ee::ff", "aa:bb:cc:dd:ee:ff!"]) {
    assert.equal(normalizeMac(raw), "");
    assert.equal(isValidMac(raw), false);
  }
});

test("live formatting tolerates partial pairs, noise, and extra pasted digits", () => {
  for (const [raw, formatted] of [["", ""], ["z-", ""], ["a", "A"], ["aB:", "AB"],
    ["aab", "AA:B"], ["a.a-bb :zCcD", "AA:BB:CC:D"], ["Aabb.ccdD.eeff1122", MAC]]) {
    assert.equal(formatMacInput(raw), formatted);
    assert.equal(formatMacInput(formatted), formatted);
  }
});

test("optional IPv4 matches the server's strict decimal octets", () => {
  for (const ip of ["", " \t ", "0.0.0.0", " 10.0.1.254 ", "255.255.255.255"]) {
    assert.equal(isValidIpv4(ip), true, ip);
  }
  for (const ip of ["256.0.0.1", "1.2.3", "1.2.3.4.5", ".2.3.4", "1.2.03.4", "1.2. 3.4",
    "1.2.3.-1", "1.2.3.1e1", "localhost", "::1", "1.2.3.4/24"]) {
    assert.equal(isValidIpv4(ip), false, ip);
  }
});

test("port clamps integers and uses a valid fallback for malformed values", () => {
  for (const [input, expected] of [[1, 1], [" 007 ", 7], [0, 1], [-8, 1], ["65535", 65535], [90000, 65535]]) {
    assert.equal(parsePort(input), expected);
  }
  for (const input of ["", "  ", "9oops", "0x09", "1e3", 1.2, Infinity, NaN, null, undefined]) {
    assert.equal(parsePort(input), 9);
    assert.equal(parsePort(input, 123), 123);
  }
});

test("API implements every route, query, method and request body", async () => {
  const calls = [];
  const api = createApiClient({ fetch: async (url, { method, body, headers }) => {
    assert.equal(headers["Content-Type"], body ? "application/json" : undefined);
    assert.equal(headers.Authorization, undefined);
    assert.equal(headers["X-API-Key"], undefined);
    calls.push([method, url, body && JSON.parse(body)]);
    return json({ ok: true });
  } });
  const wake = { mac: MAC, ip: device.ip, port: 7, device_id: null, device_name: "PC", repeat: 3 };
  await api.health();
  await api.setup("pass");
  await api.login({ password: "secret" });
  await api.login({ apiKey: "qw_login" });
  await api.me();
  await api.rotateKey();
  await api.changePassword("old!", "new!");
  await api.wake(wake);
  await api.getDevices();
  await api.createDevice(device);
  await api.updateDevice("a/b", { name: "New" });
  await api.deleteDevice("a/b");
  await api.getLanDevices();
  await api.getLanDevices(true);
  await api.scanLan();
  await api.getHistory();
  await api.getHistory(10);
  await api.clearHistory();
  await api.getServerInfo();
  await api.updateServerSettings(defaults);
  assert.deepEqual(calls, [
    ["GET", "/api/health", undefined],
    ["POST", "/api/auth/setup", { password: "pass" }],
    ["POST", "/api/auth/login", { password: "secret" }],
    ["POST", "/api/auth/login", { api_key: "qw_login" }],
    ["GET", "/api/auth/me", undefined],
    ["POST", "/api/auth/rotate-key", undefined],
    ["POST", "/api/auth/password", { current_password: "old!", new_password: "new!" }],
    ["POST", "/api/wake", wake],
    ["GET", "/api/devices", undefined],
    ["POST", "/api/devices", device],
    ["PUT", "/api/devices/a%2Fb", { name: "New" }],
    ["DELETE", "/api/devices/a%2Fb", undefined],
    ["GET", "/api/lan/devices?refresh=false", undefined],
    ["GET", "/api/lan/devices?refresh=true", undefined],
    ["POST", "/api/lan/scan", undefined],
    ["GET", "/api/history?limit=50", undefined],
    ["GET", "/api/history?limit=10", undefined],
    ["DELETE", "/api/history", undefined],
    ["GET", "/api/server/info", undefined],
    ["PUT", "/api/server/settings", defaults],
  ]);
});

test("API trims base URL, separates credentials, and preserves error status and code", async () => {
  const fetch = async (url, { headers }) => {
    assert.equal(url, REMOTE + "/api/auth/me");
    assert.equal(headers["X-API-Key"], "qw_home");
    assert.equal(headers.Authorization, undefined);
    return denied();
  };
  await assert.rejects(createApiClient({ fetch, baseUrl: profile.url, apiKey: profile.apiKey }).me(),
    { name: "Error", message: "登录凭据无效", status: 401, code: "UNAUTHORIZED" });
  const api = createApiClient({ token: "signed", fetch: async (url, { headers }) => {
    assert.equal(headers.Authorization, "Bearer signed");
    assert.equal(headers["X-API-Key"], undefined);
    return new Response("<html>proxy failure</html>", { status: 502 });
  } });
  await assert.rejects(api.getHistory(), { message: "HTTP 502", status: 502, code: "HTTP_ERROR" });
  await assert.rejects(createApiClient({ fetch: async () => new Response("html") }).health(),
    { status: 200, code: "INVALID_RESPONSE" });
});

function deferred() {
  let resolve, reject;
  const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
  return { promise, resolve, reject };
}

function memoryStorage(initial = {}) {
  const items = new Map(Object.entries(initial));
  return {
    getItem: (key) => items.get(key) ?? null,
    setItem: (key, value) => items.set(key, String(value)),
    removeItem: (key) => items.delete(key),
  };
}

// Simulate two independent servers; the local session must never reach the relay.
function fixture({ initialized = true, storage = memoryStorage() } = {}) {
  const calls = [];
  const overrides = new Map();
  const fetch = async (url, { headers, method, body }) => {
    const remote = url.startsWith(REMOTE + "/");
    const route = method + " " + url.replace(REMOTE, "");
    const data = body && JSON.parse(body);
    calls.push({ route, url, headers, data });
    if (overrides.has(route)) return overrides.get(route)();
    if (route === "GET /api/health") return json({ initialized, hostname: remote ? "relay" : "local" });
    if (route === "POST /api/auth/setup" || route === "POST /api/auth/login") {
      if (data.password === "wrong") return denied();
      initialized = true;
      return json({ token: "signed", api_key: "qw_local" });
    }
    if (remote ? headers["X-API-Key"] !== "qw_home" : headers.Authorization !== "Bearer signed") return denied();
    switch (route) {
      case "GET /api/auth/me": return json({ authenticated: true });
      case "GET /api/server/info": return json({ hostname: "local", api_key: "qw_local", ...defaults });
      case "GET /api/devices": return json({ devices: remote ? [{ ...device, id: "r1" }] : [] });
      case "GET /api/schedules": return json({ schedules: [] });
      case "GET /api/lan/devices?refresh=false": return json({ devices: [], warning: null });
      case "GET /api/history?limit=50": return json({ history: remote ? [{ id: "old" }] : [] });
      case "POST /api/devices": return json({ device: { ...data, id: "d1" } }, 201);
      case "PUT /api/devices/d1": return json({ device: { ...device, ...data, id: "d1" } });
      case "DELETE /api/devices/d1": return json({ deleted: true, id: "d1" });
      case "POST /api/lan/scan": return json({ devices: [{ mac: MAC, ip: device.ip, hostname: "desktop" }],
        warning: "cache only" });
      case "POST /api/wake": return json({ ok: true, packets_sent: 6, history_entry: {
        ...data, id: "wake1", timestamp: "2026-01-01T00:00:00Z", message: "Sent 6", success: true,
      } });
      case "DELETE /api/history": return json({ cleared: true });
      case "POST /api/auth/rotate-key": return json({ api_key: "qw_replaced" });
      case "PUT /api/server/settings": return json({ ok: true, ...data });
      case "POST /api/auth/password": return json({ ok: true });
      default: throw new Error("Unexpected route " + route);
    }
  };
  const create = () => createQuickWakeCore({ fetch, storage });
  return { core: create(), storage, calls, overrides, create };
}

async function signedIn() {
  const f = fixture({ storage: memoryStorage({ qw_session_token: "signed" }) });
  await f.core.init();
  assert.equal(f.core.getState().authenticated, true);
  return f;
}

test("exportBackup returns the authenticated target's backup", async () => {
  const { core, overrides, calls } = await signedIn();
  const backup = { version: "1.3.0", devices: [device], schedules: [], settings: defaults };
  overrides.set("GET /api/backup", () => json(backup));
  assert.deepEqual(await core.exportBackup(), backup);
  assert.equal(calls.at(-1).headers.Authorization, "Bearer signed");
});

test("importBackup accepts objects and JSON and reloads devices, schedules and settings", async () => {
  const { core, overrides, calls } = await signedIn();
  const devices = [{ ...device, id: "d1" }];
  const schedules = [{ id: "s1" }];
  const settings = { ...defaults, default_port: 9 };
  const backup = { devices, schedules, settings };
  const result = { ok: true, devices_imported: 1, schedules_imported: 1, settings_updated: true };
  overrides.set("POST /api/backup/import", () => json(result));
  overrides.set("GET /api/devices", () => json({ devices }));
  overrides.set("GET /api/schedules", () => json({ schedules }));
  overrides.set("GET /api/server/info", () => json(settings));
  for (const input of [backup, JSON.stringify(backup)]) {
    assert.deepEqual(await core.importBackup(input), result);
    assert.deepEqual(calls.findLast(c => c.route === "POST /api/backup/import").data, backup);
    const state = core.getState();
    assert.deepEqual(state.savedDevices, devices);
    assert.deepEqual(state.schedules, schedules);
    assert.equal(state.serverInfo.default_port, 9);
    assert.equal(state.toast.kind, "success");
  }
});

test("wakeBatch reports partial success and refreshes history", async () => {
  const { core, overrides, calls } = await signedIn();
  const result = { ok: false, total: 2, succeeded: 1, failed: 1, results: [] };
  overrides.set("POST /api/wake/batch", () => json(result));
  overrides.set("GET /api/history?limit=50", () => json({ history: [{ id: "new" }] }));
  assert.deepEqual(await core.wakeBatch(["a", "b"]), result);
  assert.deepEqual(calls.find(c => c.route === "POST /api/wake/batch").data,
    { device_ids: ["a", "b"], delay_ms: 0 });
  assert.equal(core.getState().toast.text, "已批量唤醒 1/2 台设备");
  assert.equal(core.getState().history[0].id, "new");
});

test("wakeAllSaved sends every saved ID in order with the requested delay", async () => {
  const { core, overrides, calls } = await signedIn();
  overrides.set("GET /api/devices", () => json({ devices: [{ id: "b" }, { id: "a" }] }));
  await core.refreshAll();
  const result = { ok: true, total: 2, succeeded: 2, failed: 0, results: [] };
  overrides.set("POST /api/wake/batch", () => json(result));
  assert.deepEqual(await core.wakeAllSaved(250), result);
  assert.deepEqual(calls.find(c => c.route === "POST /api/wake/batch").data,
    { device_ids: ["b", "a"], delay_ms: 250 });
});

test("invalid backup JSON stays local and API errors return null", async () => {
  const { core, overrides, calls } = await signedIn();
  assert.equal(await core.importBackup("{"), null);
  assert.equal(calls.some(c => c.route === "POST /api/backup/import"), false);
  for (const route of ["GET /api/backup", "POST /api/backup/import", "POST /api/wake/batch"]) {
    overrides.set(route, () => json({ error: { message: "invalid" } }, 400));
  }
  assert.equal(await core.exportBackup(), null);
  assert.equal(await core.importBackup({}), null);
  assert.equal(await core.wakeBatch([]), null);
  assert.equal(core.getState().toast.kind, "error");
});

test("first setup → save → wake → relay → restore → logout", async () => {
  const { core, storage, calls, create } = fixture({ initialized: false });
  const state = core.getState;
  const events = [];
  const unsubscribe = core.subscribe((s) => events.push(s));
  await core.init();
  assert.equal(state().ready, true);
  assert.equal(state().needsSetup, true);
  assert.equal(state().authenticated, false);
  assert.equal(calls.length, 1);
  assert.equal(await core.setupPassword("1234"), true);
  assert.equal(storage.getItem("qw_session_token"), "signed");
  assert.equal(state().health.initialized, true);
  assert.equal(state().needsSetup, false);
  assert.equal(state().serverInfo.api_key, "qw_local");
  assert.equal(state().draftPort, 7);
  core.setDraft({ ...device, name: " PC ", mac: "aabb.ccdd.eeff" });
  const saved = await core.saveCurrentDevice();
  assert.deepEqual(saved, { ...device, probe_port: null, id: "d1" });
  assert.equal(state().selectedDeviceId, saved.id);
  assert.equal(state().draftMac, MAC);
  assert.equal(state().savedDevices.length, 1);
  assert.equal(await core.wakeCurrent(), true);
  assert.deepEqual(calls.at(-1).data, { device_id: "d1", device_name: "PC", mac: MAC, ip: device.ip, port: 7, repeat: 4 });
  assert.equal(state().wakeStatus, "success");
  assert.equal(state().wakeMessage, "Sent 6");
  assert.equal(state().savedDevices[0].last_woken_at, state().history[0].timestamp);
  assert.ok(events.some((s) => s.wakeStatus === "sending"));
  assert.ok(calls.slice(2).every((c) => c.headers.Authorization === "Bearer signed" && !c.headers["X-API-Key"]));

  const server = await core.saveRemoteServer(profile);
  assert.equal(server.url, REMOTE);
  assert.deepEqual(JSON.parse(storage.getItem("qw_remote_servers")), [server]);
  const firstRemote = calls.length;
  await core.selectRemoteServer(server.id);
  assert.equal(storage.getItem("qw_active_server_id"), server.id);
  assert.equal(storage.getItem("qw_mode"), "remote");
  assert.equal(state().selectedDeviceId, null);
  assert.equal(state().wakeStatus, "idle");
  assert.equal(state().savedDevices[0].id, "r1");
  assert.equal(state().history[0].id, "old");
  await core.scanLan();
  assert.equal(state().lanWarning, "cache only");
  assert.ok(events.some((s) => s.scanningLan));
  assert.equal(state().scanningLan, false);
  core.selectLanDevice(state().lanDevices[0]);
  assert.equal(state().selectedDeviceId, "r1");
  assert.equal(await core.wakeCurrent(), true);
  assert.equal(calls.at(-1).data.device_id, "r1");
  assert.equal(state().history.length, 2);
  await core.clearHistory();
  assert.deepEqual(state().history, []);
  assert.ok(calls.slice(firstRemote).every((c) => c.url.startsWith(REMOTE + "/api/") &&
    c.headers["X-API-Key"] === "qw_home" && !c.headers.Authorization));

  const restored = create();
  await restored.init();
  assert.equal(restored.getState().authenticated, true);
  assert.equal(restored.getState().mode, "remote");
  assert.equal(restored.getState().activeServerId, server.id);
  assert.equal(restored.getState().savedDevices[0].id, "r1");
  await restored.setMode("local");
  assert.equal(restored.getState().savedDevices.length, 0);
  assert.equal(storage.getItem("qw_mode"), "local");
  unsubscribe();
  const count = events.length;
  core.logout();
  assert.equal(events.length, count);
  assert.equal(storage.getItem("qw_session_token"), null);
  assert.equal(state().authenticated, false);
  assert.equal(state().serverInfo, null);
  assert.equal(state().draftMac, "");
  assert.deepEqual(state().savedDevices, []);
  assert.deepEqual(state().servers, [server]);
});

test("optional probe ports distinguish empty, valid and invalid without clamping", () => {
  for (const raw of [null, undefined, "", "  "]) {
    assert.equal(validators.parseOptionalPort(raw), null);
    assert.equal(validators.isValidOptionalPort(raw), true);
  }
  for (const raw of [1, " 443 ", "65535"]) {
    assert.equal(validators.parseOptionalPort(raw), Number(raw));
    assert.equal(validators.isValidOptionalPort(raw), true);
  }
  for (const raw of [0, "65536", "1.5", -1, "1e2", false, [], NaN]) {
    assert.ok(Number.isNaN(validators.parseOptionalPort(raw)));
    assert.equal(validators.isValidOptionalPort(raw), false);
  }
});

test("pairing URI and JSON round-trip reserved characters and reject invalid credentials", () => {
  const { buildPairingUri, parsePairingPayload } = validators;
  const input = { url: REMOTE, apiKey: "qw_+/%&=", name: "家庭 PC" };
  const uri = buildPairingUri(input);
  assert.equal(uri, "relaxwol://pair?url=https%3A%2F%2Fwol.example.com&key=qw_%2B%2F%25%26%3D&name=%E5%AE%B6%E5%BA%AD%20PC");
  assert.deepEqual(parsePairingPayload(uri), input);
  for (const field of ["key", "api_key"]) {
    assert.deepEqual(parsePairingPayload(JSON.stringify({
      url: input.url, [field]: input.apiKey, name: input.name,
    })), input);
  }
  for (const patch of [
    ...["ftp://host", "https://user@host", "https://@host", "https://host?", "http://host#x", "http:///"].map(url => ({ url })),
    ...["", " ", "a\nb", "密钥", "a\x7f"].map(apiKey => ({ apiKey })),
  ]) {
    const invalid = { ...input, ...patch };
    assert.throws(() => buildPairingUri(invalid));
    assert.equal(parsePairingPayload(JSON.stringify({ url: invalid.url, key: invalid.apiKey })), null);
  }
  for (const bad of [null, "{", uri + "&key=x", uri + "#x", uri.replace("pair?", "other?"), uri + "%zz"]) {
    assert.equal(parsePairingPayload(bad), null);
  }
});

test("cron fields enforce bounds, ordered ranges and positive steps", () => {
  for (const expr of ["* * * * *", "*/15 0,23 1-31/2 1,12 0-7", "59 23 31 12 7"]) {
    assert.ok(validators.isValidCron(expr), expr);
  }
  for (const expr of ["* * * *", "* * * * * *", "60 * * * *", "* 24 * * *", "* * 0 * *",
    "* * * 13 *", "* * * * 8", "*/0 * * * *", "2-1 * * * *", "1, * * * *", "2/3 * * * *"]) {
    assert.equal(validators.isValidCron(expr), false, expr);
  }
});

test("QR M byte capacities, finder patterns and reference matrices", () => {
  // SHA-256 of row-major 0/1 strings checked against qrcode-terminal's
  // independent byte encoder with masks 1, 0 and 0 respectively.
  const vectors = {
    1: "fe48bea0ca5d8d5a101dc0005756acfff3c8b99556d664914be4796b748e9c2c",
    8: "30299613ddcb50f5151cd4eedee943edd2bf38881d70d368de4cf9a43dbca797",
    10: "f673820bb5ccd3f0f6035d879c98fa30d6d1f03153cace0b9a23da4e0a681a53",
  };
  for (const [i, length] of [14, 26, 42, 62, 84, 106, 122, 152, 180, 213].entries()) {
    const { version, size, modules } = qr.encode("x".repeat(length));
    assert.equal(version, i + 1);
    assert.equal(size, 17 + 4 * version);
    assert.equal(modules.length, size);
    assert.ok(modules.every(row => row.length === size && row.every(bit => typeof bit === "boolean")));
    for (const [x, y] of [[0, 0], [0, size - 7], [size - 7, 0]]) {
      for (let r = 0; r < 7; r++) for (let c = 0; c < 7; c++) {
        assert.equal(modules[y + r][x + c], Math.max(Math.abs(r - 3), Math.abs(c - 3)) !== 2);
      }
    }
    if (vectors[version]) {
      assert.equal(createHash("sha256").update(modules.flat().map(Number).join("")).digest("hex"), vectors[version]);
    }
  }
  assert.equal(qr.encode("中".repeat(71)).version, 10);
  assert.throws(() => qr.encode("中".repeat(71) + "!"), RangeError);
});

test("pairing QR serializes as a single path with no raw credentials", () => {
  const uri = validators.buildPairingUri(profile);
  const n = qr.encode(uri).size + 4;
  const svg = qr.toSvg(uri);
  assert.ok(svg.startsWith('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + n + ' ' + n + '"'));
  assert.equal(svg.match(/<path /g).length, 1);
  assert.match(svg, /d="(?:M\d+ \d+h\d+v1H\d+z)+"\/><\/svg>$/);
  assert.ok(!svg.includes(profile.apiKey));
  assert.throws(() => qr.toSvg(uri, { dark: '"><script>' }));
});

test("device probe port persists, rejects invalid edits and clears with explicit null", async () => {
  const { core, calls } = await signedIn();
  core.setDraft({ ...device, probePort: "8443" });
  const saved = await core.saveCurrentDevice();
  assert.equal(saved.probe_port, 8443);
  core.newBlankDevice();
  assert.equal(core.getState().draftProbePort, "");
  core.selectDevice(saved);
  assert.equal(core.getState().draftProbePort, "8443");
  const count = calls.length;
  core.setDraft({ probePort: "65536" });
  assert.equal(await core.saveCurrentDevice(), null);
  assert.equal(calls.length, count);
  core.setDraft({ probePort: "" });
  assert.equal((await core.saveCurrentDevice()).probe_port, null);
  assert.equal(calls.at(-1).data.probe_port, null);
});

test("import pairing saves a profile only on valid input", async () => {
  const { core, create } = await signedIn();
  const saved = await core.importPairingPayload(validators.buildPairingUri(profile));
  assert.deepEqual(saved, { ...profile, url: REMOTE, id: saved.id });
  assert.equal(await core.importPairingPayload("not a pairing"), null);
  assert.equal(core.getState().toast.kind, "error");
  assert.deepEqual(create().getState().servers, [saved]);
});

test("schedule CRUD, toggle and manual run use encoded ids and server results", async () => {
  const { core, overrides, calls } = await signedIn();
  const payload = { name: "Morning", device_id: null, mac: MAC, ip: device.ip, port: 9, cron: "30 8 * * 1-5", enabled: true };
  const schedule = { ...payload, id: "a/b" };
  const path = "/api/schedules/a%2Fb";
  overrides.set("POST /api/schedules", () => json({ schedule }, 201));
  assert.deepEqual(await core.createSchedule(payload), schedule);
  assert.deepEqual(calls.at(-1).data, payload);
  const edited = { ...schedule, name: "New" };
  overrides.set("PUT " + path, () => json({ schedule: edited }));
  await core.updateSchedule(schedule.id, { name: "New" });
  assert.deepEqual(core.getState().schedules, [edited]);
  const off = { ...edited, enabled: false };
  overrides.set("PUT " + path, () => json({ schedule: off }));
  await core.toggleSchedule(schedule.id, false);
  assert.deepEqual(calls.at(-1).data, { enabled: false });
  assert.deepEqual(core.getState().schedules, [off]);
  const ran = { ...off, last_status: "ok" };
  overrides.set("POST " + path + "/run", () => json({ ok: true, schedule: ran, packets_sent: 3 }));
  assert.equal((await core.runSchedule(schedule.id)).packets_sent, 3);
  assert.deepEqual(core.getState().schedules, [ran]);
  overrides.set("DELETE " + path, () => json({ deleted: true, id: schedule.id }));
  assert.equal(await core.deleteSchedule(schedule.id), true);
  assert.deepEqual(core.getState().schedules, []);
});

test("schedule refresh supports older servers and does not swallow other errors", async () => {
  const { core, overrides } = await signedIn();
  overrides.set("GET /api/schedules", () => json({ schedules: [{ id: "s" }] }));
  await core.refreshAll();
  assert.deepEqual(core.getState().schedules, [{ id: "s" }]);
  overrides.set("GET /api/schedules", () => json({}, 404));
  await core.refreshAll();
  assert.deepEqual(core.getState().schedules, []);
  assert.equal(core.getState().toast, null);
  overrides.set("GET /api/schedules", () => json({}, 500));
  await core.refreshAll();
  assert.equal(core.getState().toast.kind, "error");
});

test("LAN drafts, validation, device updates, rename and delete stay in sync", async () => {
  const { core, calls } = await signedIn();
  const state = core.getState;
  await core.scanLan();
  core.selectLanDevice(state().lanDevices[0]);
  assert.equal(state().draftName, "desktop");
  assert.equal(state().selectedDeviceId, null);
  const count = calls.length;
  core.setDraft({ ip: "300.0.0.1" });
  assert.equal(await core.saveCurrentDevice(), null);
  assert.equal(state().toast.kind, "error");
  core.dismissToast();
  assert.equal(state().toast, null);
  assert.equal(await core.wakeCurrent(), false);
  assert.equal(calls.length, count);
  core.setDraft(device);
  await core.saveCurrentDevice();
  assert.equal(state().lanDevices[0].saved_device_id, "d1");
  core.setDraft({ port: "15", note: "edited" });
  assert.equal((await core.saveCurrentDevice()).port, 15);
  assert.equal(calls.at(-1).route, "PUT /api/devices/d1");
  assert.equal(state().savedDevices.length, 1);
  assert.equal(state().draftNote, "edited");
  core.newBlankDevice();
  assert.equal(state().selectedDeviceId, null);
  core.selectDevice(state().savedDevices[0]);
  assert.equal((await core.renameDevice("d1", "Office")).name, "Office");
  assert.equal(state().draftName, "Office");
  assert.equal(await core.deleteDevice("d1"), true);
  assert.equal(state().lanDevices[0].saved_device_id, null);
  assert.equal(state().draftMac, "");
  assert.deepEqual(state().savedDevices, []);
});

test("wake status timer cancels on retry, resets after success/error, and never holds Node open", async (t) => {
  const { core, calls, overrides } = await signedIn();
  const timers = [];
  t.mock.method(globalThis, "setTimeout", (callback, delay) => {
    const timer = { callback, delay, unref() { this.unrefed = true; } };
    timers.push(timer);
    return timer;
  });
  t.mock.method(globalThis, "clearTimeout", (timer) => { if (timer) timer.cancelled = true; });
  assert.equal(await core.wakeCurrent(), false);
  assert.equal(core.getState().wakeStatus, "error");
  const waking = core.wakeDevice({ ...device, ip: "" });
  assert.equal(await core.wakeDevice(device), false);
  assert.equal(await waking, true);
  assert.equal("ip" in calls.at(-1).data, false);
  assert.equal(timers[0].cancelled, true);
  assert.equal(timers[1].delay, 3000);
  assert.equal(timers[1].unrefed, true);
  timers[1].callback();
  assert.equal(core.getState().wakeStatus, "idle");
  overrides.set("POST /api/wake", () => json({ error: { message: "Send failed" } }, 500));
  assert.equal(await core.wakeDevice(device), false);
  assert.equal(core.getState().wakeMessage, "Send failed");
  timers[2].callback();
  assert.equal(core.getState().wakeStatus, "idle");
  assert.equal(core.getState().wakeMessage, "");
});

test("remote validation, profile edits and deletion never fall back to a local wake", async () => {
  const { core, storage, calls, overrides } = await signedIn();
  const count = calls.length;
  await core.setMode("remote");
  assert.equal(await core.wakeDevice(device), false);
  assert.equal((await core.testRemoteServer("file:///bad", "key")).ok, false);
  assert.equal(calls.length, count);
  assert.equal((await core.testRemoteServer(REMOTE, "bad")).ok, false);
  assert.equal((await core.testRemoteServer(REMOTE, profile.apiKey)).hostname, "relay");
  const server = await core.saveRemoteServer(profile);
  await core.saveRemoteServer({ ...server, name: "New" });
  assert.equal(core.getState().servers.length, 1);
  assert.equal(core.getState().servers[0].name, "New");
  overrides.set("POST /api/wake", denied);
  assert.equal(await core.wakeDevice(device), false);
  assert.equal(core.getState().authenticated, true);
  assert.equal(storage.getItem("qw_session_token"), "signed");
  core.deleteRemoteServer(server.id);
  assert.equal(storage.getItem("qw_active_server_id"), null);
  assert.deepEqual(core.getState().savedDevices, []);
  const after = calls.length;
  assert.equal(await core.wakeDevice(device), false);
  assert.equal(calls.length, after);
});

test("local login errors and expired tokens show login; password and API key both work", async () => {
  const storage = memoryStorage({ qw_session_token: "expired" });
  const { core, overrides, calls } = fixture({ storage });
  await core.init();
  assert.equal(core.getState().ready, true);
  assert.equal(core.getState().health.hostname, "local");
  assert.equal(core.getState().authenticated, false);
  assert.equal(storage.getItem("qw_session_token"), null);
  assert.equal(await core.login({ password: "wrong" }), false);
  assert.equal(core.getState().authError, "登录凭据无效");
  assert.equal(await core.login({ apiKey: "qw_local" }), true);
  assert.equal(core.getState().authError, null);
  overrides.set("GET /api/history?limit=50", denied);
  await core.refreshAll();
  assert.equal(storage.getItem("qw_session_token"), null);
  assert.equal(core.getState().authenticated, false);
  assert.equal(core.getState().serverInfo, null);
  assert.equal(core.getState().loading, false);
  overrides.clear();
  assert.equal(await core.login({ password: "pass" }), true);
  assert.equal(await core.rotateApiKey(), "qw_replaced");
  assert.equal(core.getState().serverInfo.api_key, "qw_replaced");
  assert.equal(await core.updateServerSettings({ ...defaults, default_port: 11 }), true);
  assert.equal(core.getState().draftPort, 11);
  assert.equal(core.getState().serverInfo.default_port, 11);
  await core.saveRemoteServer(profile);
  await core.setMode("remote");
  assert.equal(await core.updatePassword("pass", "new!"), true);
  assert.equal(calls.at(-1).url, "/api/auth/password");
  assert.equal(calls.at(-1).headers.Authorization, "Bearer signed");
  assert.equal(storage.getItem("qw_session_token"), null);
});

test("late replies cannot cross a mode switch or resurrect a logged-out session", async () => {
  const { core, storage, overrides } = await signedIn();
  const scan = deferred();
  overrides.set("POST /api/lan/scan", () => scan.promise);
  const scanning = core.scanLan();
  await core.saveRemoteServer(profile);
  await core.setMode("remote");
  scan.resolve(json({ devices: [device], warning: "stale" }));
  await scanning;
  assert.deepEqual(core.getState().lanDevices, []);
  assert.equal(core.getState().lanWarning, null);
  const wake = deferred();
  overrides.set("POST /api/wake", () => wake.promise);
  const waking = core.wakeDevice(device);
  core.logout();
  wake.resolve(json({ ok: true, history_entry: { id: "too-late" } }));
  assert.equal(await waking, false);
  assert.deepEqual(core.getState().history, []);
  assert.equal(core.getState().wakeStatus, "idle");
  const login = deferred();
  overrides.set("POST /api/auth/login", () => login.promise);
  const loggingIn = core.login({ password: "pass" });
  core.logout();
  login.resolve(json({ token: "signed" }));
  assert.equal(await loggingIn, false);
  assert.equal(storage.getItem("qw_session_token"), null);
});

test("late remote device lists retain concurrent wakes, including during initial load", async () => {
  const { core, overrides } = await signedIn();
  await core.saveRemoteServer(profile);
  const first = { ...device, id: "r1" };
  for (const initial of [true, false]) {
    const pending = deferred();
    overrides.set("GET /api/devices", () => pending.promise);
    const refresh = initial ? core.setMode("remote") : core.refreshAll();
    assert.equal(await core.wakeDevice(initial ? device : first), true);
    const devices = initial ? [first] : [{ ...first, name: "Updated" }, { id: "r2", mac: "00:11:22:33:44:55" }];
    pending.resolve(json({ devices }));
    await refresh;
    assert.deepEqual(core.getState().savedDevices, [
      { ...devices[0], last_woken_at: core.getState().history[0].timestamp }, ...devices.slice(1),
    ]);
  }
});

test("double save creates once and a subsequent edit updates the saved device", async () => {
  const { core, calls } = await signedIn();
  core.setDraft(device);
  await Promise.all([core.saveCurrentDevice(), core.saveCurrentDevice()]);
  assert.equal(calls.filter((c) => c.route === "POST /api/devices").length, 1);
  core.setDraft({ name: "Changed" });
  assert.equal((await core.saveCurrentDevice()).name, "Changed");
  assert.equal(calls.at(-1).route, "PUT /api/devices/d1");
});

test("draft wake only identifies the saved device for an equivalent MAC", async () => {
  const { core, calls } = await signedIn();
  core.setDraft(device);
  await core.saveCurrentDevice();
  core.setDraft({ mac: "001122334455" });
  assert.equal(await core.wakeCurrent(), true);
  assert.equal("device_id" in calls.at(-1).data, false);
  assert.equal(core.getState().savedDevices[0].last_woken_at, undefined);
  core.setDraft({ mac: "aabb.ccdd.eeff" });
  assert.equal(await core.wakeCurrent(), true);
  assert.equal(calls.at(-1).data.device_id, "d1");
});

test("wrong current password preserves the session; a local 401 clears it", async () => {
  const { core, storage, overrides } = await signedIn();
  overrides.set("POST /api/auth/password", () =>
    json({ error: { code: "INVALID_CURRENT_PASSWORD", message: "Incorrect" } }, 400));
  assert.equal(await core.updatePassword("wrong", "new!"), false);
  assert.equal(core.getState().authenticated, true);
  assert.equal(storage.getItem("qw_session_token"), "signed");
  assert.equal(core.getState().toast.text, "Incorrect");
  overrides.set("POST /api/auth/password", denied);
  assert.equal(await core.updatePassword("old!", "new!"), false);
  assert.equal(core.getState().authenticated, false);
  assert.equal(storage.getItem("qw_session_token"), null);
});

test("hasPassword honors local me or server info and defaults to true on older servers", async () => {
  const { core, overrides, create } = await signedIn();
  assert.equal(core.getState().hasPassword, true);
  overrides.set("GET /api/auth/me", () => json({ authenticated: true, has_password: false }));
  const restored = create();
  await restored.init();
  assert.equal(restored.getState().hasPassword, false);
  overrides.set("GET /api/server/info", () => json({ ...defaults, has_password: false }));
  await core.login({ apiKey: "qw_local" });
  assert.equal(core.getState().hasPassword, false);
});

test("remote drafts use relay defaults or 9, independent of local settings", async () => {
  const { core, overrides } = await signedIn();
  await core.saveRemoteServer(profile);
  overrides.set("GET /api/server/info", () => json({ default_port: 17, has_password: false }));
  await core.setMode("remote");
  assert.equal(core.getState().draftPort, 17);
  assert.equal(core.getState().serverInfo.default_port, 7);
  assert.equal(core.getState().hasPassword, true);
  await core.updateServerSettings({ ...defaults, default_port: 11 });
  core.newBlankDevice();
  assert.equal(core.getState().draftPort, 17);
  overrides.set("GET /api/server/info", () => json({}));
  await core.saveRemoteServer({ ...profile, name: "Other" });
  core.newBlankDevice();
  assert.equal(core.getState().draftPort, 9);
});

test("corrupt or inaccessible storage does not prevent in-memory operation", async () => {
  for (const storage of [memoryStorage({ qw_remote_servers: "{", qw_mode: "bad" }), {
    getItem() { throw new Error("blocked"); },
    setItem() { throw new Error("full"); },
    removeItem() { throw new Error("blocked"); },
  }]) {
    const { core } = fixture({ storage });
    await core.init();
    assert.equal(core.getState().mode, "local");
    assert.deepEqual(core.getState().servers, []);
    assert.equal(await core.login({ password: "pass" }), true);
    assert.equal(await core.wakeDevice(device), true);
    core.logout();
    assert.equal(core.getState().authenticated, false);
  }
});

test("post-wake unicast probe transitions waiting -> online and refreshDeviceStatuses updates map", async () => {
  let probeCalls = 0;
  const mockFetch = async (url) => {
    const path = new URL(url, "http://localhost").pathname;
    if (path === "/api/health") return json({ status: "ok", initialized: true, hostname: "lab", setup_local_only: true });
    if (path === "/api/auth/me") return json({ authenticated: true, has_password: true });
    if (path === "/api/server/info") return json({ hostname: "lab", default_port: 9, default_repeat: 3, has_password: true });
    if (path === "/api/devices") return json({ devices: [{ id: "d1", name: "PC", mac: "AA:BB:CC:DD:EE:FF", ip: "192.168.1.10", port: 9 }] });
    if (path === "/api/devices/status") return json({ statuses: { d1: { online: true, checked: true, method: "tcp_rst" } } });
    if (path === "/api/lan/devices") return json({ devices: [] });
    if (path === "/api/history") return json({ history: [] });
    if (path === "/api/wake") return json({
      ok: true, packets_sent: 3,
      history_entry: { id: "h1", device_id: "d1", device_name: "PC", mac: "AA:BB:CC:DD:EE:FF", ip: "192.168.1.10", port: 9, success: true, timestamp: "2026-12-30T00:00:00Z" },
    });
    if (path === "/api/probe") {
      probeCalls += 1;
      return json({
        ip: "192.168.1.10",
        online: probeCalls >= 2,
        checked: true,
        method: probeCalls >= 2 ? "tcp_rst" : "timeout",
      });
    }
    throw new Error("unexpected " + path);
  };
  const core = createQuickWakeCore({
    fetch: mockFetch,
    storage: memoryStorage({ qw_session_token: "tok" }),
    probeIntervalMs: 15,
    probeMaxAttempts: 5,
  });

  await core.init();
  await core.refreshDeviceStatuses();
  assert.equal(core.getState().deviceStatuses.d1.online, true);
  assert.equal(core.getState().setupLocalOnly, true);

  const ok = await core.wakeDevice({ id: "d1", name: "PC", mac: "AA:BB:CC:DD:EE:FF", ip: "192.168.1.10", port: 9 });
  assert.equal(ok, true);
  assert.equal(core.getState().wakeStatus, "success");
  assert.equal(core.getState().wakeProbeState, "waiting");

  await new Promise((r) => setTimeout(r, 80));
  assert.equal(core.getState().wakeProbeState, "online");
  assert.equal(core.getState().wakeMessage, "主机已上线");
  assert.ok(probeCalls >= 2);
  core.cancelWakeProbe(true);
});
