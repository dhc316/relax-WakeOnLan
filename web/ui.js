/**
 * Relax WakeOnLan (轻醒) — Pure Presentation & Bilingual UI Layer
 * Delegates all business logic, API calls, validation, and state to window.QuickWakeCore.
 */
(function () {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const i18n = window.RelaxI18n;
  const t = (key, ...args) => (i18n ? i18n.t(key, ...args) : key);
  const tr = (text) => (i18n ? i18n.translateDynamic(text) : text);

  let currentTab = "saved";
  let searchQuery = "";
  let authLoginMode = "password";
  let revealApiKey = false;
  let lastToastId = 0;
  let toastTimer = null;

  function escapeHtml(value) {
    return String(value == null ? "" : value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function formatTime(iso) {
    if (!iso) return "";
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return String(iso);
    const pad = (n) => String(n).padStart(2, "0");
    return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }

  function applyStaticTranslations() {
    document.title = t("pageTitle");
    document.querySelectorAll("[data-i18n]").forEach((el) => {
      el.textContent = t(el.dataset.i18n);
    });
    document.querySelectorAll("[data-i18n-placeholder]").forEach((el) => {
      el.placeholder = t(el.dataset.i18nPlaceholder);
    });
    const lang = i18n ? i18n.getLang() : "zh";
    $("btn-toggle-lang").textContent = lang === "zh" ? "EN" : "中文";
    $("lang-btn-zh").classList.toggle("is-active", lang === "zh");
    $("lang-btn-en").classList.toggle("is-active", lang === "en");
  }

  function openDrawer() {
    $("side-drawer").classList.add("is-open");
    const scrim = $("drawer-scrim");
    scrim.hidden = false;
    requestAnimationFrame(() => scrim.classList.add("is-open"));
  }

  function closeDrawer() {
    $("side-drawer").classList.remove("is-open");
    const scrim = $("drawer-scrim");
    scrim.classList.remove("is-open");
    setTimeout(() => {
      if (!scrim.classList.contains("is-open")) scrim.hidden = true;
    }, 220);
  }

  function showLocalToast(text, kind) {
    const el = $("toast");
    el.textContent = tr(text);
    el.className = "toast" + (kind === "success" ? " is-success" : kind === "error" ? " is-error" : "");
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      el.hidden = true;
    }, 2600);
  }

  async function copyText(text, label) {
    if (!text) return;
    try {
      await navigator.clipboard.writeText(text);
      showLocalToast(t("copied", label), "success");
    } catch {
      const ta = document.createElement("textarea");
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand("copy");
      document.body.removeChild(ta);
      showLocalToast(t("copied", label), "success");
    }
  }

  function setInputIfChanged(el, value) {
    const next = value == null ? "" : String(value);
    if (document.activeElement !== el && el.value !== next) {
      el.value = next;
    }
  }

  function renderDrawerList(state) {
    const listEl = $("drawer-list");
    const sectionLabel = $("drawer-section-label");
    const secondaryBtn = $("btn-drawer-secondary");
    const wakeAllBtn = $("btn-wake-all");
    const q = searchQuery.trim().toLowerCase();

    if (currentTab === "saved") {
      sectionLabel.textContent = t("savedSection", state.savedDevices.length);
      if (wakeAllBtn) wakeAllBtn.hidden = state.savedDevices.length < 2;
      secondaryBtn.hidden = state.savedDevices.length === 0;
      secondaryBtn.textContent = state.checkingStatuses ? t("checkingStatus") : t("checkStatus");
      secondaryBtn.disabled = !!state.checkingStatuses;

      const items = state.savedDevices.filter((d) => {
        if (!q) return true;
        return (
          (d.name || "").toLowerCase().includes(q) ||
          (d.mac || "").toLowerCase().includes(q) ||
          (d.ip || "").toLowerCase().includes(q)
        );
      });

      if (!items.length) {
        listEl.innerHTML = `<div class="empty-state">${t("emptySaved")}</div>`;
        return;
      }

      listEl.innerHTML = items
        .map((d) => {
          const selected = state.selectedDeviceId === d.id ? " is-selected" : "";
          const st = state.deviceStatuses?.[d.id];
          const dotHtml = st?.checked
            ? `<span class="status-dot ${st.online ? "is-online" : ""}" title="${st.online ? "Online" : "Offline"}"></span>`
            : "";
          return `
            <div class="drawer-item${selected}" data-action="select-saved" data-id="${escapeHtml(d.id)}">
              <div class="drawer-item-body">
                <div class="drawer-item-title">${dotHtml}<span>${escapeHtml(d.name || t("unnamedDevice"))}</span></div>
                <div class="drawer-item-sub mono">${escapeHtml(d.mac)} · ${escapeHtml(d.ip || t("autoBroadcast"))}</div>
              </div>
              <div class="drawer-item-actions">
                <button class="item-icon-btn" type="button" data-action="rename-saved" data-id="${escapeHtml(d.id)}" title="${escapeHtml(t("tooltipRename"))}">
                  <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M14 5L18 9M5 15L16 4Q17 3 18 4L20 6Q21 7 20 8L9 19L4 20Z"/></svg>
                </button>
                <button class="item-icon-btn is-danger" type="button" data-action="delete-saved" data-id="${escapeHtml(d.id)}" title="${escapeHtml(t("tooltipDelete"))}">
                  <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6M10 10V17M14 10V17"/></svg>
                </button>
              </div>
            </div>`;
        })
        .join("");
      return;
    }

    if (currentTab === "lan") {
      if (wakeAllBtn) wakeAllBtn.hidden = true;
      sectionLabel.textContent = t("lanSection", state.lanDevices.length);
      secondaryBtn.hidden = false;
      secondaryBtn.textContent = state.scanningLan ? t("scanning") : t("scanRefresh");
      secondaryBtn.disabled = !!state.scanningLan;

      const items = state.lanDevices.filter((d) => {
        if (!q) return true;
        return (
          (d.hostname || "").toLowerCase().includes(q) ||
          (d.mac || "").toLowerCase().includes(q) ||
          (d.ip || "").toLowerCase().includes(q)
        );
      });

      const warnBanner = state.lanWarning
        ? `<div class="empty-state" style="padding:10px 12px;text-align:left;font-size:12px;">${escapeHtml(tr(state.lanWarning))}</div>`
        : "";

      if (!items.length) {
        listEl.innerHTML = warnBanner + `<div class="empty-state">${t("emptyLan")}</div>`;
        return;
      }

      listEl.innerHTML =
        warnBanner +
        items
          .map((d) => {
            const title = d.hostname && d.hostname !== d.ip ? d.hostname : d.ip;
            const savedBadge = d.saved_device_id ? `<span class="tiny-badge">${escapeHtml(t("badgeSaved"))}</span>` : "";
            const confirmed = d.reachability === "confirmed";
            const reachBadge = `<span class="tiny-badge ${confirmed ? "is-ok" : "is-cache"}">${escapeHtml(
              confirmed ? t("badgeConfirmed") : t("badgeArpCache")
            )}</span>`;
            return `
              <div class="drawer-item" data-action="select-lan" data-mac="${escapeHtml(d.mac)}" data-ip="${escapeHtml(d.ip)}" data-host="${escapeHtml(title)}">
                <div class="drawer-item-body">
                  <div class="drawer-item-title">
                    <span class="status-dot ${confirmed ? "is-online" : ""}"></span>
                    <span>${escapeHtml(title)}</span>
                    ${reachBadge}
                    ${savedBadge}
                  </div>
                  <div class="drawer-item-sub mono">${escapeHtml(d.ip)} · ${escapeHtml(d.mac)}</div>
                </div>
                <div class="drawer-item-actions">
                  <button class="item-icon-btn" type="button" data-action="wake-lan" data-mac="${escapeHtml(d.mac)}" data-ip="${escapeHtml(d.ip)}" data-host="${escapeHtml(title)}" title="${escapeHtml(t("tooltipWakeNow"))}">
                    <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M12 3V12M7.2 6.8C4.7 8.8 3.9 12.2 5.2 15.1C6.5 18.1 9.6 19.9 12.9 19.5C16.4 19 19 16 19 12.5"/></svg>
                  </button>
                </div>
              </div>`;
          })
          .join("");
      return;
    }

    if (wakeAllBtn) wakeAllBtn.hidden = true;
    sectionLabel.textContent = t("historySection", state.history.length);
    secondaryBtn.hidden = state.history.length === 0;
    secondaryBtn.textContent = t("clearBtn");
    secondaryBtn.disabled = false;

    const items = state.history.filter((h) => {
      if (!q) return true;
      return (
        (h.device_name || "").toLowerCase().includes(q) ||
        (h.mac || "").toLowerCase().includes(q) ||
        (h.ip || "").toLowerCase().includes(q)
      );
    });

    if (!items.length) {
      listEl.innerHTML = `<div class="empty-state">${t("emptyHistory")}</div>`;
      return;
    }

    listEl.innerHTML = items
      .map((h) => {
        const badgeClass = h.success ? "is-ok" : "is-fail";
        const badgeText = h.success ? t("badgeSent") : t("badgeFailed");
        return `
          <div class="drawer-item" data-action="rewake-history" data-name="${escapeHtml(h.device_name || "")}" data-mac="${escapeHtml(h.mac)}" data-ip="${escapeHtml(h.ip || "")}" data-port="${escapeHtml(h.port || 9)}">
            <div class="drawer-item-body">
              <div class="drawer-item-title">
                <span>${escapeHtml(h.device_name || h.mac)}</span>
                <span class="tiny-badge ${badgeClass}">${escapeHtml(badgeText)}</span>
              </div>
              <div class="drawer-item-sub mono">${escapeHtml(h.mac)} · ${escapeHtml(formatTime(h.timestamp))}</div>
            </div>
            <div class="drawer-item-actions">
              <button class="item-icon-btn" type="button" data-action="rewake-history" data-name="${escapeHtml(h.device_name || "")}" data-mac="${escapeHtml(h.mac)}" data-ip="${escapeHtml(h.ip || "")}" data-port="${escapeHtml(h.port || 9)}" title="${escapeHtml(t("tooltipRewake"))}">
                <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M19 7C15 1 4 3 4 12C4 21 17 25 21 14M19 3V8H14"/></svg>
              </button>
            </div>
          </div>`;
      })
      .join("");
  }

  function renderQuickStrip(state) {
    const strip = $("quick-devices-strip");
    const topDevices = state.savedDevices.slice(0, 6);
    if (!topDevices.length) {
      strip.innerHTML = "";
      return;
    }
    strip.innerHTML = topDevices
      .map((d) => {
        const active = d.id === state.selectedDeviceId ? " is-active" : "";
        return `<button class="quick-chip${active}" type="button" data-quick-id="${escapeHtml(d.id)}">${escapeHtml(d.name || d.mac)}</button>`;
      })
      .join("");
  }

  function renderSettingsServers(state) {
    const container = $("settings-servers-list");
    if (!state.servers.length) {
      container.innerHTML = `<div class="empty-state" style="padding:20px 10px;">${escapeHtml(t("emptyServers"))}</div>`;
      return;
    }
    container.innerHTML = state.servers
      .map((s, idx) => {
        const isActive = state.activeServerId === s.id;
        const divider = idx > 0 ? `<div class="settings-divider"></div>` : "";
        return `
          ${divider}
          <div class="settings-row">
            <div class="row-icon">
              <svg viewBox="0 0 24 24" class="glyph glyph-accent"><circle cx="12" cy="12" r="9"/><path d="M3 12H21M12 3C7 8 7 16 12 21C17 16 17 8 12 3"/></svg>
            </div>
            <div class="row-body">
              <div class="row-title">${escapeHtml(s.name)} ${isActive ? `<span class="tiny-badge is-ok">${escapeHtml(t("badgeCurrent"))}</span>` : ""}</div>
              <div class="row-desc mono">${escapeHtml(s.url)}</div>
            </div>
            <div class="row-actions">
              <button class="tag-btn" type="button" data-server-edit="${escapeHtml(s.id)}">${escapeHtml(t("editBtn"))}</button>
              <button class="tag-btn is-accent" type="button" data-server-use="${escapeHtml(s.id)}">${escapeHtml(t("connectBtn"))}</button>
              <button class="item-icon-btn is-danger" type="button" data-server-del="${escapeHtml(s.id)}" title="${escapeHtml(t("tooltipDelete"))}">
                <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6"/></svg>
              </button>
            </div>
          </div>`;
      })
      .join("");
  }

  function renderPairingQr(state) {
    const box = $("pairing-qr-box");
    const urlInput = $("pairing-url-input");
    if (!box || !urlInput) return;
    const info = state.serverInfo;
    if (!info?.api_key) {
      box.innerHTML = "";
      return;
    }
    const originValid = window.location.origin && /^https?:/i.test(window.location.origin);
    const localHost = /^(localhost|127\.0\.0\.1|\[::1\])$/i.test(window.location.hostname || "");
    const lanUrls = info.lan_urls || [];
    const originIsLan = originValid && lanUrls.some((u) => u.replace(/\/+$/, "") === window.location.origin.replace(/\/+$/, ""));
    // If opened via FRP / public domain, prefer window.location.origin for the pairing QR!
    const preferredUrl =
      originValid && !localHost && !originIsLan
        ? window.location.origin
        : lanUrls[0] || (originValid ? window.location.origin : `http://127.0.0.1:${info.port || 8787}`);
    if (!urlInput.value && document.activeElement !== urlInput) {
      urlInput.value = preferredUrl;
    }
    const activeUrl = (urlInput.value || preferredUrl).trim();
    try {
      const uri = window.QuickWakeValidators.buildPairingUri({
        url: activeUrl,
        apiKey: info.api_key,
        name: info.hostname || "Relax WakeOnLan",
      });
      box.dataset.pairingUri = uri;
      box.innerHTML = window.QuickWakeQr ? window.QuickWakeQr.toSvg(uri, { margin: 2 }) : "";
    } catch {
      box.dataset.pairingUri = "";
      box.innerHTML = `<span style="font-size:11px;color:var(--ink-muted);text-align:center;">Invalid URL</span>`;
    }
  }

  function renderSchedules(state) {
    const container = $("settings-schedules-list");
    if (!container) return;
    const list = state.schedules || [];
    if (!list.length) {
      container.innerHTML = `<div class="empty-state" style="padding:20px 10px;">${escapeHtml(t("emptySchedules"))}</div>`;
      return;
    }
    container.innerHTML = list
      .map((s, idx) => {
        const divider = idx > 0 ? `<div class="settings-divider"></div>` : "";
        const nextDesc = s.enabled && s.next_run_at
          ? `${t("nextRunPrefix")}${formatTime(s.next_run_at)}`
          : t("schedulePaused");
        return `
          ${divider}
          <div class="settings-row">
            <button class="schedule-toggle ${s.enabled ? "is-on" : ""}" type="button" data-schedule-toggle="${escapeHtml(s.id)}" data-enabled="${s.enabled ? "1" : "0"}" aria-label="Toggle"></button>
            <div class="row-body">
              <div class="row-title">${escapeHtml(s.name)} <span class="tiny-badge mono">${escapeHtml(s.cron)}</span></div>
              <div class="row-desc mono">${escapeHtml(s.mac)} · ${escapeHtml(nextDesc)}</div>
            </div>
            <div class="row-actions">
              <button class="tag-btn is-accent" type="button" data-schedule-run="${escapeHtml(s.id)}">${escapeHtml(t("runNowBtn"))}</button>
              <button class="item-icon-btn is-danger" type="button" data-schedule-del="${escapeHtml(s.id)}" title="${escapeHtml(t("tooltipDelete"))}">
                <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6"/></svg>
              </button>
            </div>
          </div>`;
      })
      .join("");
  }

  function render(state) {
    applyStaticTranslations();

    const authOverlay = $("auth-overlay");
    if (state.ready && !state.authenticated) {
      authOverlay.hidden = false;
      if (state.needsSetup) {
        $("auth-modal-title").textContent = t("authSetupTitle");
        $("auth-modal-sub").textContent = t("authSetupSub");
        $("auth-mode-tabs").hidden = true;
        $("auth-password-wrap").hidden = false;
        $("auth-confirm-wrap").hidden = false;
        $("auth-apikey-wrap").hidden = true;
        $("auth-submit-btn").textContent = t("authSetupSubmit");
      } else {
        $("auth-modal-title").textContent = t("authLoginTitle");
        $("auth-modal-sub").textContent = state.health?.hostname
          ? t("authLoginSubHost", state.health.hostname)
          : t("authLoginSubDefault");
        $("auth-mode-tabs").hidden = false;
        $("auth-confirm-wrap").hidden = true;
        const useKey = authLoginMode === "apiKey";
        $("auth-password-wrap").hidden = useKey;
        $("auth-apikey-wrap").hidden = !useKey;
        $("auth-tab-password").classList.toggle("is-active", !useKey);
        $("auth-tab-apikey").classList.toggle("is-active", useKey);
        $("auth-submit-btn").textContent = t("authLoginSubmit");
      }
      const errEl = $("auth-error-msg");
      errEl.hidden = !state.authError;
      errEl.textContent = tr(state.authError || "");
    } else {
      authOverlay.hidden = true;
    }

    const activeRemote = state.servers.find((s) => s.id === state.activeServerId) || state.servers[0];
    if (state.mode === "remote") {
      $("top-subtitle").textContent = t("topSubRemote", activeRemote ? activeRemote.name : "");
      $("footer-status-title").textContent = activeRemote ? activeRemote.name : t("footerRemoteNone");
      $("footer-status-sub").textContent = activeRemote ? activeRemote.url : t("footerRemoteNoneSub");
      $("footer-status-dot").className = "status-dot " + (activeRemote ? "is-accent" : "is-error");
    } else {
      const host = state.serverInfo?.hostname || state.health?.hostname || t("localHostFallback");
      $("top-subtitle").textContent = t("topSubLocal", host);
      $("footer-status-title").textContent = t("footerLocalTitle");
      $("footer-status-sub").textContent = state.serverInfo?.lan_urls?.[0] || t("footerLocalSubDefault");
      $("footer-status-dot").className = "status-dot is-online";
    }

    const targetName = (state.draftName || "").trim() || (state.draftMac || "").trim() || t("fillTargetPrompt");
    $("hero-target-label").textContent = targetName;
    const orbit = $("power-orbit") || document.querySelector(".power-orbit");
    orbit.classList.remove("is-sending", "is-success", "is-error");
    if (state.wakeStatus === "sending") {
      orbit.classList.add("is-sending");
      $("power-button-label").textContent = t("heroBtnSending");
    } else if (state.wakeProbeState === "waiting") {
      orbit.classList.add("is-sending");
      $("power-button-label").textContent = t("heroBtnWaiting");
    } else if (state.wakeStatus === "success") {
      orbit.classList.add("is-success");
      $("power-button-label").textContent =
        state.wakeProbeState === "online" ? t("heroBtnOnline") : t("heroBtnSuccess");
    } else if (state.wakeStatus === "error") {
      orbit.classList.add("is-error");
      $("power-button-label").textContent = t("heroBtnError");
    } else {
      $("power-button-label").textContent = t("heroBtnIdle");
    }

    const statusEl = $("hero-status-text");
    statusEl.textContent = state.wakeMessage ? tr(state.wakeMessage) : t("heroStatusDefault");
    statusEl.className =
      "hero-status" +
      (state.wakeStatus === "success" ? " is-success" : state.wakeStatus === "error" ? " is-error" : "");

    setInputIfChanged($("input-device-name"), state.draftName);
    setInputIfChanged($("input-mac"), state.draftMac);
    setInputIfChanged($("input-ip"), state.draftIp);
    setInputIfChanged($("input-port"), state.draftPort || 9);
    setInputIfChanged($("input-probe-port"), state.draftProbePort ?? "");

    const idx = state.savedDevices.findIndex((d) => d.id === state.selectedDeviceId);
    $("device-counter").textContent = idx >= 0 ? `${idx + 1}/${state.savedDevices.length}` : t("counterNew");
    $("btn-save-label").textContent = idx >= 0 ? t("btnUpdateDevice") : t("btnSaveDevice");

    const isRemote = state.mode === "remote";
    $("mode-btn-local").classList.toggle("is-active", !isRemote);
    $("mode-btn-local").setAttribute("aria-selected", String(!isRemote));
    $("mode-btn-remote").classList.toggle("is-active", isRemote);
    $("mode-btn-remote").setAttribute("aria-selected", String(isRemote));

    const serverPill = $("btn-active-server-pill");
    serverPill.hidden = !isRemote;
    if (isRemote) {
      $("dock-server-name").textContent = activeRemote ? activeRemote.name : t("addServerShort");
      $("dock-server-dot").className = "status-dot " + (activeRemote ? "is-online" : "is-error");
    }

    if (state.serverInfo) {
      $("info-hostname").textContent = `${state.serverInfo.hostname} (${state.serverInfo.platform})`;
      $("info-lan-urls").textContent =
        (state.serverInfo.lan_urls || []).join("  ·  ") || t("portLabel", state.serverInfo.port);
      const rawKey = state.serverInfo.api_key || "";
      $("info-api-key").textContent = revealApiKey
        ? rawKey
        : rawKey
          ? `${rawKey.slice(0, 5)}••••••••${rawKey.slice(-4)}`
          : t("notGenerated");
      $("btn-toggle-key").textContent = revealApiKey ? t("hideBtn") : t("showBtn");

      setInputIfChanged($("setting-broadcast"), state.serverInfo.default_broadcast || "255.255.255.255");
      setInputIfChanged($("setting-port"), state.serverInfo.default_port || 9);
      setInputIfChanged($("setting-repeat"), state.serverInfo.default_repeat || 3);

      const clockEl = $("schedule-server-clock");
      if (clockEl) {
        if (state.serverInfo.server_time) {
          clockEl.hidden = false;
          const tz = state.serverInfo.timezone ? ` (${state.serverInfo.timezone})` : "";
          clockEl.textContent = `${t("serverClockPrefix")}${formatTime(state.serverInfo.server_time)}${tz}`;
        } else {
          clockEl.hidden = true;
        }
      }
    }

    renderQuickStrip(state);
    renderDrawerList(state);
    renderSettingsServers(state);
    renderPairingQr(state);
    renderSchedules(state);

    if (state.toast && state.toast.id !== lastToastId) {
      lastToastId = state.toast.id;
      showLocalToast(state.toast.text, state.toast.kind);
    }
  }

  function bindEvents(core) {
    $("btn-toggle-lang").addEventListener("click", () => {
      if (i18n) i18n.toggleLang();
    });
    $("lang-btn-zh").addEventListener("click", () => {
      if (i18n) i18n.setLang("zh");
    });
    $("lang-btn-en").addEventListener("click", () => {
      if (i18n) i18n.setLang("en");
    });
    if (i18n) {
      i18n.subscribe(() => render(core.getState()));
    }

    $("btn-open-drawer").addEventListener("click", openDrawer);
    $("btn-close-drawer").addEventListener("click", closeDrawer);
    $("drawer-scrim").addEventListener("click", closeDrawer);

    $("btn-new-device").addEventListener("click", () => {
      core.newBlankDevice();
      closeDrawer();
      $("input-device-name").focus();
    });

    $("drawer-search").addEventListener("input", (e) => {
      searchQuery = e.target.value;
      renderDrawerList(core.getState());
    });

    document.querySelectorAll(".drawer-tab").forEach((btn) => {
      btn.addEventListener("click", () => {
        currentTab = btn.dataset.tab;
        document.querySelectorAll(".drawer-tab").forEach((b) => {
          const active = b.dataset.tab === currentTab;
          b.classList.toggle("is-active", active);
          b.setAttribute("aria-selected", String(active));
        });
        if (currentTab === "lan" && core.getState().lanDevices.length === 0) {
          core.scanLan();
        }
        renderDrawerList(core.getState());
      });
    });

    $("btn-drawer-secondary").addEventListener("click", () => {
      if (currentTab === "saved") {
        core.refreshDeviceStatuses?.();
      } else if (currentTab === "lan") {
        core.scanLan();
      } else if (currentTab === "history") {
        core.clearHistory();
      }
    });

    $("btn-wake-all")?.addEventListener("click", async () => {
      const count = core.getState().savedDevices.length;
      if (count < 1) return;
      if (count >= 2 && !window.confirm(t("wakeAllConfirm", count))) return;
      await core.wakeAllSaved?.(250);
    });

    $("drawer-list").addEventListener("click", (e) => {
      const target = e.target.closest("[data-action]");
      if (!target) return;
      const action = target.dataset.action;
      if (action === "rename-saved") {
        e.stopPropagation();
        const dev = core.getState().savedDevices.find((d) => d.id === target.dataset.id);
        const nextName = window.prompt(t("promptRename"), dev ? dev.name : "");
        if (nextName && nextName.trim()) {
          core.renameDevice(target.dataset.id, nextName.trim());
        }
        return;
      }
      if (action === "delete-saved") {
        e.stopPropagation();
        core.deleteDevice(target.dataset.id);
        return;
      }
      if (action === "select-saved") {
        const dev = core.getState().savedDevices.find((d) => d.id === target.dataset.id);
        if (dev) {
          core.selectDevice(dev);
          closeDrawer();
        }
        return;
      }
      if (action === "wake-lan") {
        e.stopPropagation();
        core.wakeDevice({
          name: target.dataset.host,
          mac: target.dataset.mac,
          ip: target.dataset.ip,
          port: core.getState().draftPort || 9,
        });
        return;
      }
      if (action === "select-lan") {
        core.selectLanDevice({
          hostname: target.dataset.host,
          mac: target.dataset.mac,
          ip: target.dataset.ip,
        });
        closeDrawer();
        return;
      }
      if (action === "rewake-history") {
        e.stopPropagation();
        core.wakeDevice({
          name: target.dataset.name,
          mac: target.dataset.mac,
          ip: target.dataset.ip,
          port: Number(target.dataset.port) || 9,
        });
      }
    });

    $("quick-devices-strip").addEventListener("click", (e) => {
      const btn = e.target.closest("[data-quick-id]");
      if (!btn) return;
      const dev = core.getState().savedDevices.find((d) => d.id === btn.dataset.quickId);
      if (dev) core.selectDevice(dev);
    });

    $("btn-wake-hero").addEventListener("click", () => core.wakeCurrent());

    $("input-device-name").addEventListener("input", (e) => core.setDraft({ name: e.target.value }));
    $("input-mac").addEventListener("input", (e) => {
      const formatted = window.QuickWakeValidators
        ? window.QuickWakeValidators.formatMacInput(e.target.value)
        : e.target.value.toUpperCase();
      if (e.target.value !== formatted) e.target.value = formatted;
      core.setDraft({ mac: formatted });
    });
    $("input-ip").addEventListener("input", (e) => core.setDraft({ ip: e.target.value.trim() }));
    $("input-port").addEventListener("input", (e) => core.setDraft({ port: Number(e.target.value) || 9 }));
    $("input-probe-port")?.addEventListener("input", (e) => core.setDraft({ probePort: e.target.value.trim() }));
    $("btn-edit-name-focus").addEventListener("click", () => $("input-device-name").focus());

    $("btn-save-device").addEventListener("click", () => core.saveCurrentDevice());
    $("btn-clear-draft").addEventListener("click", () => core.newBlankDevice());
    $("btn-pick-lan").addEventListener("click", () => {
      currentTab = "lan";
      document.querySelectorAll(".drawer-tab").forEach((b) => {
        const active = b.dataset.tab === "lan";
        b.classList.toggle("is-active", active);
        b.setAttribute("aria-selected", String(active));
      });
      core.scanLan();
      openDrawer();
      renderDrawerList(core.getState());
    });
    $("btn-quick-scan").addEventListener("click", () => {
      currentTab = "lan";
      document.querySelectorAll(".drawer-tab").forEach((b) => {
        const active = b.dataset.tab === "lan";
        b.classList.toggle("is-active", active);
        b.setAttribute("aria-selected", String(active));
      });
      core.scanLan();
      renderDrawerList(core.getState());
    });

    $("mode-btn-local").addEventListener("click", () => core.setMode("local"));
    $("mode-btn-remote").addEventListener("click", () => core.setMode("remote"));
    $("btn-active-server-pill").addEventListener("click", () => {
      $("settings-overlay").hidden = false;
    });

    const openSettings = () => {
      closeDrawer();
      $("settings-overlay").hidden = false;
    };
    $("btn-open-settings").addEventListener("click", openSettings);
    $("btn-desktop-settings").addEventListener("click", openSettings);
    $("btn-close-settings").addEventListener("click", () => {
      $("settings-overlay").hidden = true;
    });

    $("btn-copy-url").addEventListener("click", () => {
      const url = core.getState().serverInfo?.lan_urls?.[0] || window.location.origin;
      copyText(url, t("copyLabelUrl"));
    });
    $("btn-toggle-key").addEventListener("click", () => {
      revealApiKey = !revealApiKey;
      render(core.getState());
    });
    $("btn-copy-key").addEventListener("click", () => {
      copyText(core.getState().serverInfo?.api_key || "", t("copyLabelKey"));
    });
    $("pairing-url-input")?.addEventListener("input", () => renderPairingQr(core.getState()));
    $("btn-copy-pairing")?.addEventListener("click", () => {
      const uri = $("pairing-qr-box")?.dataset.pairingUri;
      if (uri) copyText(uri, t("copyLabelPairing"));
    });
    $("btn-import-pairing")?.addEventListener("click", async () => {
      const raw = window.prompt(t("promptImportPairing"), "");
      if (raw && raw.trim()) {
        await core.importPairingPayload(raw.trim());
      }
    });

    $("btn-export-backup")?.addEventListener("click", async () => {
      const data = await core.exportBackup?.();
      if (!data) return;
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, "");
      a.href = url;
      a.download = `relax-wakeonlan-backup-${stamp}.json`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      showLocalToast(t("backupExported"), "success");
    });

    $("btn-import-backup")?.addEventListener("click", () => {
      const input = $("input-import-backup");
      if (input) {
        input.value = "";
        input.click();
      }
    });

    $("input-import-backup")?.addEventListener("change", async (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      try {
        const text = await file.text();
        await core.importBackup?.(text);
      } catch (err) {
        showLocalToast(err?.message || "Import failed", "error");
      }
    });

    $("btn-add-schedule")?.addEventListener("click", () => {
      const st = core.getState();
      const sel = $("schedule-device-select");
      sel.innerHTML =
        `<option value="">${escapeHtml(t("modalScheduleManual"))}</option>` +
        st.savedDevices
          .map((d) => `<option value="${escapeHtml(d.id)}">${escapeHtml(d.name || d.mac)} (${escapeHtml(d.mac)})</option>`)
          .join("");
      $("schedule-name-input").value = "";
      $("schedule-mac-input").value = st.draftMac || "";
      $("schedule-ip-input").value = st.draftIp || "";
      $("schedule-port-input").value = st.draftPort || 9;
      $("schedule-cron-input").value = "30 8 * * 1-5";
      $("schedule-modal").hidden = false;
    });
    $("btn-close-schedule-modal")?.addEventListener("click", () => {
      $("schedule-modal").hidden = true;
    });
    $("schedule-device-select")?.addEventListener("change", (e) => {
      const dev = core.getState().savedDevices.find((d) => d.id === e.target.value);
      if (dev) {
        $("schedule-name-input").value = $("schedule-name-input").value || dev.name || "";
        $("schedule-mac-input").value = dev.mac || "";
        $("schedule-ip-input").value = dev.ip || "";
        $("schedule-port-input").value = dev.port || 9;
      }
    });
    $("schedule-modal")?.addEventListener("click", (e) => {
      const preset = e.target.closest("[data-cron-preset]");
      if (preset) $("schedule-cron-input").value = preset.dataset.cronPreset;
    });
    $("schedule-form")?.addEventListener("submit", async (e) => {
      e.preventDefault();
      const selId = $("schedule-device-select").value || null;
      const created = await core.createSchedule({
        name: $("schedule-name-input").value.trim(),
        device_id: selId,
        mac: $("schedule-mac-input").value.trim(),
        ip: $("schedule-ip-input").value.trim(),
        port: Number($("schedule-port-input").value) || 9,
        cron: $("schedule-cron-input").value.trim(),
        enabled: true,
      });
      if (created) $("schedule-modal").hidden = true;
    });
    $("settings-schedules-list")?.addEventListener("click", (e) => {
      const toggle = e.target.closest("[data-schedule-toggle]");
      if (toggle) {
        core.toggleSchedule(toggle.dataset.scheduleToggle, toggle.dataset.enabled !== "1");
        return;
      }
      const runBtn = e.target.closest("[data-schedule-run]");
      if (runBtn) {
        core.runSchedule(runBtn.dataset.scheduleRun);
        return;
      }
      const delBtn = e.target.closest("[data-schedule-del]");
      if (delBtn) {
        core.deleteSchedule(delBtn.dataset.scheduleDel);
      }
    });
    $("btn-rotate-key").addEventListener("click", async () => {
      if (window.confirm(t("rotateKeyConfirm"))) {
        await core.rotateApiKey();
      }
    });
    $("btn-logout").addEventListener("click", () => {
      $("settings-overlay").hidden = true;
      core.logout();
    });

    $("btn-save-settings").addEventListener("click", () => {
      core.updateServerSettings({
        default_broadcast: $("setting-broadcast").value.trim() || "255.255.255.255",
        default_port: Number($("setting-port").value) || 9,
        default_repeat: Number($("setting-repeat").value) || 3,
      });
    });

    $("btn-add-server").addEventListener("click", () => {
      $("server-modal-title").textContent = t("modalServerTitle");
      $("server-edit-id").value = "";
      $("server-name-input").value = "";
      $("server-url-input").value = "";
      $("server-key-input").value = "";
      $("server-test-result").hidden = true;
      $("server-modal").hidden = false;
    });
    $("btn-close-server-modal").addEventListener("click", () => {
      $("server-modal").hidden = true;
    });
    $("btn-test-server").addEventListener("click", async () => {
      const resEl = $("server-test-result");
      resEl.hidden = false;
      resEl.className = "test-result";
      resEl.textContent = t("modalTesting");
      const res = await core.testRemoteServer(
        $("server-url-input").value.trim(),
        $("server-key-input").value.trim()
      );
      resEl.className = "test-result " + (res.ok ? "is-ok" : "is-fail");
      resEl.textContent = tr(res.message);
    });
    $("server-form").addEventListener("submit", async (e) => {
      e.preventDefault();
      const saved = await core.saveRemoteServer({
        id: $("server-edit-id").value || undefined,
        name: $("server-name-input").value.trim(),
        url: $("server-url-input").value.trim(),
        apiKey: $("server-key-input").value.trim(),
      });
      if (saved) $("server-modal").hidden = true;
    });

    $("settings-servers-list").addEventListener("click", (e) => {
      const editBtn = e.target.closest("[data-server-edit]");
      if (editBtn) {
        const srv = core.getState().servers.find((s) => s.id === editBtn.dataset.serverEdit);
        if (srv) {
          $("server-modal-title").textContent = t("modalServerEditTitle");
          $("server-edit-id").value = srv.id;
          $("server-name-input").value = srv.name || "";
          $("server-url-input").value = srv.url || "";
          $("server-key-input").value = srv.apiKey || "";
          $("server-test-result").hidden = true;
          $("server-modal").hidden = false;
        }
        return;
      }
      const useBtn = e.target.closest("[data-server-use]");
      if (useBtn) {
        core.selectRemoteServer(useBtn.dataset.serverUse);
        $("settings-overlay").hidden = true;
        return;
      }
      const delBtn = e.target.closest("[data-server-del]");
      if (delBtn) {
        core.deleteRemoteServer(delBtn.dataset.serverDel);
      }
    });

    $("btn-open-password-modal").addEventListener("click", () => {
      const hasPw = core.getState().hasPassword !== false;
      const curInput = $("pw-current");
      curInput.value = "";
      curInput.required = hasPw;
      curInput.closest(".field-group").hidden = !hasPw;
      $("pw-new").value = "";
      $("password-modal").hidden = false;
    });
    $("btn-close-password-modal").addEventListener("click", () => {
      $("password-modal").hidden = true;
    });
    $("password-form").addEventListener("submit", async (e) => {
      e.preventDefault();
      const ok = await core.updatePassword($("pw-current").value, $("pw-new").value);
      if (ok) $("password-modal").hidden = true;
    });

    $("auth-tab-password").addEventListener("click", () => {
      authLoginMode = "password";
      render(core.getState());
    });
    $("auth-tab-apikey").addEventListener("click", () => {
      authLoginMode = "apiKey";
      render(core.getState());
    });
    $("auth-form").addEventListener("submit", async (e) => {
      e.preventDefault();
      const st = core.getState();
      if (st.needsSetup) {
        const pw = $("auth-password-input").value;
        const confirmPw = $("auth-confirm-input").value;
        if (pw !== confirmPw) {
          $("auth-error-msg").hidden = false;
          $("auth-error-msg").textContent = t("authPwMismatch");
          return;
        }
        await core.setupPassword(pw);
      } else if (authLoginMode === "apiKey") {
        await core.login({ apiKey: $("auth-apikey-input").value.trim() });
      } else {
        await core.login({ password: $("auth-password-input").value });
      }
    });
  }

  window.addEventListener("DOMContentLoaded", () => {
    applyStaticTranslations();
    const core = window.QuickWakeCore;
    if (!core) {
      $("hero-status-text").textContent = t("coreMissing");
      return;
    }
    bindEvents(core);
    core.subscribe(render);
    render(core.getState());
    core.init();
    if ("serviceWorker" in navigator && /^https?:$/i.test(window.location.protocol)) {
      navigator.serviceWorker.register("/sw.js").catch(() => {});
    }
  });
})();
