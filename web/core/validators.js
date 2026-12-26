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

  const validators = { normalizeMac, formatMacInput, isValidMac: (raw) => !!normalizeMac(raw), isValidIpv4, parsePort };
  root.QuickWakeValidators = validators;
  if (typeof module !== "undefined") module.exports = validators;
})(globalThis);
