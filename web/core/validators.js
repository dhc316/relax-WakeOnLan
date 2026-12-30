(function (root) {
  "use strict";

  function formatMacInput(raw) {
    const hex = String(raw ?? "").replace(/[^0-9a-f]/gi, "").slice(0, 12);
    return (hex.toUpperCase().match(/.{1,2}/g) || []).join(":");
  }

  function normalizeMac(raw) {
    if (typeof raw !== "string") return "";
    const mac = raw.trim().replace(/ +/g, " ");
    // Validate the complete address before using the deliberately lossy input formatter.
    const valid = /^[a-f0-9]{12}$/i.test(mac)
      || /^[a-f0-9]{4}(?:\.[a-f0-9]{4}){2}$/i.test(mac)
      || /^[a-f0-9]{2}([:. -])[a-f0-9]{2}(?:\1[a-f0-9]{2}){4}$/i.test(mac);
    return valid ? formatMacInput(mac) : "";
  }

  function isValidIpv4(raw) {
    if (raw == null) return true;
    if (typeof raw !== "string") return false;
    const ip = raw.trim();
    if (!ip) return true;
    const parts = ip.split(".");
    return parts.length === 4 && parts.every(
      (part) => /^(0|[1-9]\d{0,2})$/.test(part) && Number(part) <= 255
    );
  }

  function parsePort(raw, fallback = 9) {
    const value = typeof raw === "string" && /^-?\d+$/.test(raw.trim()) ? Number(raw) : raw;
    const port = Number.isSafeInteger(value) ? value : fallback;
    return Number.isSafeInteger(port) ? Math.min(65535, Math.max(1, port)) : 9;
  }

  function parseOptionalPort(raw) {
    if (raw == null) return null;
    if (typeof raw === "string") {
      if (!raw.trim()) return null;
      if (!/^\d+$/.test(raw.trim())) return NaN;
      raw = Number(raw);
    }
    return Number.isInteger(raw) && raw >= 1 && raw <= 65535 ? raw : NaN;
  }

  const isValidOptionalPort = (raw) => !Number.isNaN(parseOptionalPort(raw));

  function pairing(url, apiKey, name = "") {
    if (typeof url !== "string" || !/^https?:\/\/[^/]/i.test(url)
        || /[\s\\?#]/.test(url) || /^https?:\/\/[^/]*@/i.test(url)
        || typeof apiKey !== "string" || !apiKey.trim() || /[^\x20-\x7e]/.test(apiKey)
        || typeof name !== "string") throw new TypeError("无效的配对信息");
    const base = new URL(url);
    return { url: base.href.replace(/\/+$/, ""), apiKey, name };
  }

  function buildPairingUri({ url, apiKey, name }) {
    const data = pairing(url, apiKey, name);
    return "relaxwol://pair?url=" + encodeURIComponent(data.url)
      + "&key=" + encodeURIComponent(data.apiKey) + "&name=" + encodeURIComponent(data.name);
  }

  function parsePairingPayload(raw) {
    if (typeof raw !== "string") return null;
    try {
      const text = raw.trim();
      if (text.startsWith("{")) {
        const data = JSON.parse(text);
        return pairing(data.url, data.api_key ?? data.key, data.name);
      }
      if (!/^relaxwol:\/\/pair\?/i.test(text) || /[#\r\n\t]/.test(text)) return null;
      decodeURIComponent(text); // URLSearchParams silently repairs malformed escapes.
      const params = new URL(text).searchParams;
      if (["url", "key", "name"].some((key) => params.getAll(key).length > 1)) return null;
      return pairing(params.get("url"), params.get("key"), params.get("name") ?? "");
    } catch {
      return null;
    }
  }

  function isValidCron(expr) {
    if (typeof expr !== "string") return false;
    const fields = expr.trim().split(/\s+/);
    const ranges = [[0, 59], [0, 23], [1, 31], [1, 12], [0, 7]];
    return fields.length === 5 && fields.every((field, i) => {
      const [min, max] = ranges[i];
      return field.split(",").every((item) => {
        const match = /^(\*|(\d+)(?:-(\d+))?)(?:\/(\d+))?$/.exec(item);
        if (!match) return false;
        const [, base, start, end, step] = match;
        if (step && (!Number.isSafeInteger(+step) || +step < 1 || (base !== "*" && !end))) return false;
        return base === "*" || (+start >= min && +start <= max && (!end || (+end >= +start && +end <= max)));
      });
    });
  }

  const validators = { normalizeMac, formatMacInput, isValidMac: (raw) => !!normalizeMac(raw), isValidIpv4, parsePort,
    parseOptionalPort, isValidOptionalPort, buildPairingUri, parsePairingPayload, isValidCron };
  root.QuickWakeValidators = validators;
  if (typeof module !== "undefined") module.exports = validators;
})(globalThis);
