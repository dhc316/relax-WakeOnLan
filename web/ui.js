/**
 * QuickWake (轻醒) — Pure Presentation & UI Interaction Layer
 * Delegates all business logic, API calls, validation, and state to window.QuickWakeCore
 * (implemented by Codex in web/core/ per CONTRACT.md).
 */
(function () {
  "use strict";

  const $ = (id) => document.getElementById(id);

  let currentTab = "saved"; // "saved" | "lan" | "history"
  let searchQuery = "";
  let authLoginMode = "password"; // "password" | "apiKey"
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
    el.textContent = text;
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
      showLocalToast(`已复制${label}`, "success");
    } catch {
      const ta = document.createElement("textarea");
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand("copy");
      document.body.removeChild(ta);
      showLocalToast(`已复制${label}`, "success");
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
    const q = searchQuery.trim().toLowerCase();

    if (currentTab === "saved") {
      sectionLabel.textContent = `已保存设备 (${state.savedDevices.length})`;
      secondaryBtn.hidden = true;

      const items = state.savedDevices.filter((d) => {
        if (!q) return true;
        return (
          (d.name || "").toLowerCase().includes(q) ||
          (d.mac || "").toLowerCase().includes(q) ||
          (d.ip || "").toLowerCase().includes(q)
        );
      });

      if (!items.length) {
        listEl.innerHTML = `<div class="empty-state">还没有保存的设备<br/>点击上方「新建设备」或直接填写下方卡片保存</div>`;
        return;
      }

      listEl.innerHTML = items
        .map((d) => {
          const selected = state.selectedDeviceId === d.id ? " is-selected" : "";
          return `
            <div class="drawer-item${selected}" data-action="select-saved" data-id="${escapeHtml(d.id)}">
              <div class="drawer-item-body">
                <div class="drawer-item-title">${escapeHtml(d.name || "未命名设备")}</div>
                <div class="drawer-item-sub mono">${escapeHtml(d.mac)} · ${escapeHtml(d.ip || "自动广播")}</div>
              </div>
              <div class="drawer-item-actions">
                <button class="item-icon-btn" type="button" data-action="rename-saved" data-id="${escapeHtml(d.id)}" title="重命名">
                  <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M14 5L18 9M5 15L16 4Q17 3 18 4L20 6Q21 7 20 8L9 19L4 20Z"/></svg>
                </button>
                <button class="item-icon-btn is-danger" type="button" data-action="delete-saved" data-id="${escapeHtml(d.id)}" title="删除">
                  <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6M10 10V17M14 10V17"/></svg>
                </button>
              </div>
            </div>`;
        })
        .join("");
      return;
    }

    if (currentTab === "lan") {
      sectionLabel.textContent = `局域网在线 (${state.lanDevices.length})`;
      secondaryBtn.hidden = false;
      secondaryBtn.textContent = state.scanningLan ? "扫描中..." : "刷新扫描";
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
        ? `<div class="empty-state" style="padding:10px 12px;text-align:left;font-size:12px;">${escapeHtml(state.lanWarning)}</div>`
        : "";

      if (!items.length) {
        listEl.innerHTML =
          warnBanner +
          `<div class="empty-state">暂未发现局域网设备<br/>点击右上角「刷新扫描」探测内网 ARP 表</div>`;
        return;
      }

      listEl.innerHTML =
        warnBanner +
        items
          .map((d) => {
            const title = d.hostname && d.hostname !== d.ip ? d.hostname : d.ip;
            const savedBadge = d.saved_device_id ? `<span class="tiny-badge">已保存</span>` : "";
            return `
              <div class="drawer-item" data-action="select-lan" data-mac="${escapeHtml(d.mac)}" data-ip="${escapeHtml(d.ip)}" data-host="${escapeHtml(title)}">
                <div class="drawer-item-body">
                  <div class="drawer-item-title">
                    <span class="status-dot ${d.online ? "is-online" : ""}"></span>
                    <span>${escapeHtml(title)}</span>
                    ${savedBadge}
                  </div>
                  <div class="drawer-item-sub mono">${escapeHtml(d.ip)} · ${escapeHtml(d.mac)}</div>
                </div>
                <div class="drawer-item-actions">
                  <button class="item-icon-btn" type="button" data-action="wake-lan" data-mac="${escapeHtml(d.mac)}" data-ip="${escapeHtml(d.ip)}" data-host="${escapeHtml(title)}" title="立即唤醒">
                    <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M12 3V12M7.2 6.8C4.7 8.8 3.9 12.2 5.2 15.1C6.5 18.1 9.6 19.9 12.9 19.5C16.4 19 19 16 19 12.5"/></svg>
                  </button>
                </div>
              </div>`;
          })
          .join("");
      return;
    }

    // History Tab
    sectionLabel.textContent = `唤醒历史 (${state.history.length})`;
    secondaryBtn.hidden = state.history.length === 0;
    secondaryBtn.textContent = "清空";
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
      listEl.innerHTML = `<div class="empty-state">暂无唤醒历史记录</div>`;
      return;
    }

    listEl.innerHTML = items
      .map((h) => {
        const badgeClass = h.success ? "is-ok" : "is-fail";
        const badgeText = h.success ? "已发送" : "失败";
        return `
          <div class="drawer-item" data-action="rewake-history" data-name="${escapeHtml(h.device_name || "")}" data-mac="${escapeHtml(h.mac)}" data-ip="${escapeHtml(h.ip || "")}" data-port="${escapeHtml(h.port || 9)}">
            <div class="drawer-item-body">
              <div class="drawer-item-title">
                <span>${escapeHtml(h.device_name || h.mac)}</span>
                <span class="tiny-badge ${badgeClass}">${badgeText}</span>
              </div>
              <div class="drawer-item-sub mono">${escapeHtml(h.mac)} · ${escapeHtml(formatTime(h.timestamp))}</div>
            </div>
            <div class="drawer-item-actions">
              <button class="item-icon-btn" type="button" data-action="rewake-history" data-name="${escapeHtml(h.device_name || "")}" data-mac="${escapeHtml(h.mac)}" data-ip="${escapeHtml(h.ip || "")}" data-port="${escapeHtml(h.port || 9)}" title="再次唤醒">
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
      container.innerHTML = `<div class="empty-state" style="padding:20px 10px;">尚未添加远程服务端</div>`;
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
              <div class="row-title">${escapeHtml(s.name)} ${isActive ? '<span class="tiny-badge is-ok">当前</span>' : ""}</div>
              <div class="row-desc mono">${escapeHtml(s.url)}</div>
            </div>
            <div class="row-actions">
              <button class="tag-btn is-accent" type="button" data-server-use="${escapeHtml(s.id)}">连接</button>
              <button class="item-icon-btn is-danger" type="button" data-server-del="${escapeHtml(s.id)}" title="删除">
                <svg viewBox="0 0 24 24" class="glyph glyph-sm"><path d="M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6"/></svg>
              </button>
            </div>
          </div>`;
      })
      .join("");
  }

  function render(state) {
    // 1. Auth Overlay
    const authOverlay = $("auth-overlay");
    if (state.ready && !state.authenticated) {
      authOverlay.hidden = false;
      if (state.needsSetup) {
        $("auth-modal-title").textContent = "首次设置管理员密码";
        $("auth-modal-sub").textContent = "为外网 / FRP 接入设置访问密码，系统将自动生成 API Key";
        $("auth-mode-tabs").hidden = true;
        $("auth-password-wrap").hidden = false;
        $("auth-confirm-wrap").hidden = false;
        $("auth-apikey-wrap").hidden = true;
        $("auth-submit-btn").textContent = "完成初始化";
      } else {
        $("auth-modal-title").textContent = "登录轻醒服务端";
        $("auth-modal-sub").textContent = state.health?.hostname
          ? `服务端：${state.health.hostname}`
          : "请输入密码或 API Key 进行身份鉴权";
        $("auth-mode-tabs").hidden = false;
        $("auth-confirm-wrap").hidden = true;
        const useKey = authLoginMode === "apiKey";
        $("auth-password-wrap").hidden = useKey;
        $("auth-apikey-wrap").hidden = !useKey;
        $("auth-tab-password").classList.toggle("is-active", !useKey);
        $("auth-tab-apikey").classList.toggle("is-active", useKey);
        $("auth-submit-btn").textContent = "登录";
      }
      const errEl = $("auth-error-msg");
      errEl.hidden = !state.authError;
      errEl.textContent = state.authError || "";
    } else {
      authOverlay.hidden = true;
    }

    // 2. Top subtitle & footer status
    const activeRemote = state.servers.find((s) => s.id === state.activeServerId) || state.servers[0];
    if (state.mode === "remote") {
      $("top-subtitle").textContent = activeRemote
        ? `远程服务端中继 · ${activeRemote.name}`
        : "远程服务端中继 · 请先添加服务端";
      $("footer-status-title").textContent = activeRemote ? activeRemote.name : "未选择远程服务端";
      $("footer-status-sub").textContent = activeRemote ? activeRemote.url : "点击右侧齿轮添加 FRP / 公网服务端";
      $("footer-status-dot").className = "status-dot " + (activeRemote ? "is-accent" : "is-error");
    } else {
      const host = state.serverInfo?.hostname || state.health?.hostname || "本机服务端";
      $("top-subtitle").textContent = `${host} · 内网直连唤醒`;
      $("footer-status-title").textContent = "本机服务端运行中";
      $("footer-status-sub").textContent = state.serverInfo?.lan_urls?.[0] || "已就绪，支持 FRP 映射";
      $("footer-status-dot").className = "status-dot is-online";
    }

    // 3. Hero Power Button & Target Label
    const targetName = (state.draftName || "").trim() || (state.draftMac || "").trim() || "请填写目标设备";
    $("hero-target-label").textContent = targetName;
    const orbit = $("power-orbit") || document.querySelector(".power-orbit");
    orbit.classList.remove("is-sending", "is-success", "is-error");
    if (state.wakeStatus === "sending") {
      orbit.classList.add("is-sending");
      $("power-button-label").textContent = "发送中...";
    } else if (state.wakeStatus === "success") {
      orbit.classList.add("is-success");
      $("power-button-label").textContent = "已唤醒";
    } else if (state.wakeStatus === "error") {
      orbit.classList.add("is-error");
      $("power-button-label").textContent = "发送失败";
    } else {
      $("power-button-label").textContent = "一键唤醒";
    }

    const statusEl = $("hero-status-text");
    statusEl.textContent = state.wakeMessage || "点击发送魔术包唤醒目标主机";
    statusEl.className =
      "hero-status" +
      (state.wakeStatus === "success" ? " is-success" : state.wakeStatus === "error" ? " is-error" : "");

    // 4. Draft Form Sync
    setInputIfChanged($("input-device-name"), state.draftName);
    setInputIfChanged($("input-mac"), state.draftMac);
    setInputIfChanged($("input-ip"), state.draftIp);
    setInputIfChanged($("input-port"), state.draftPort || 9);

    const idx = state.savedDevices.findIndex((d) => d.id === state.selectedDeviceId);
    $("device-counter").textContent = idx >= 0 ? `${idx + 1}/${state.savedDevices.length}` : "新建";
    $("btn-save-label").textContent = idx >= 0 ? "更新保存" : "保存设备";

    // 5. Mode Dock
    const isRemote = state.mode === "remote";
    $("mode-btn-local").classList.toggle("is-active", !isRemote);
    $("mode-btn-local").setAttribute("aria-selected", String(!isRemote));
    $("mode-btn-remote").classList.toggle("is-active", isRemote);
    $("mode-btn-remote").setAttribute("aria-selected", String(isRemote));

    const serverPill = $("btn-active-server-pill");
    serverPill.hidden = !isRemote;
    if (isRemote) {
      $("dock-server-name").textContent = activeRemote ? activeRemote.name : "添加服务端";
      $("dock-server-dot").className = "status-dot " + (activeRemote ? "is-online" : "is-error");
    }

    // 6. Settings Server Info
    if (state.serverInfo) {
      $("info-hostname").textContent = `${state.serverInfo.hostname} (${state.serverInfo.platform})`;
      $("info-lan-urls").textContent = (state.serverInfo.lan_urls || []).join("  ·  ") || `端口 ${state.serverInfo.port}`;
      const rawKey = state.serverInfo.api_key || "";
      $("info-api-key").textContent = revealApiKey
        ? rawKey
        : rawKey
          ? `${rawKey.slice(0, 5)}••••••••${rawKey.slice(-4)}`
          : "未生成";
      $("btn-toggle-key").textContent = revealApiKey ? "隐藏" : "显示";

      setInputIfChanged($("setting-broadcast"), state.serverInfo.default_broadcast || "255.255.255.255");
      setInputIfChanged($("setting-port"), state.serverInfo.default_port || 9);
      setInputIfChanged($("setting-repeat"), state.serverInfo.default_repeat || 3);
    }

    // 7. Lists & Quick Strip
    renderQuickStrip(state);
    renderDrawerList(state);
    renderSettingsServers(state);

    // 8. Toast from Core
    if (state.toast && state.toast.id !== lastToastId) {
      lastToastId = state.toast.id;
      showLocalToast(state.toast.text, state.toast.kind);
    }
  }

  function bindEvents(core) {
    // Drawer open/close
    $("btn-open-drawer").addEventListener("click", openDrawer);
    $("btn-close-drawer").addEventListener("click", closeDrawer);
    $("drawer-scrim").addEventListener("click", closeDrawer);

    // New device
    $("btn-new-device").addEventListener("click", () => {
      core.newBlankDevice();
      closeDrawer();
      $("input-device-name").focus();
    });

    // Search
    $("drawer-search").addEventListener("input", (e) => {
      searchQuery = e.target.value;
      renderDrawerList(core.getState());
    });

    // Drawer tabs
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

    // Secondary toolbar action (scan LAN or clear history)
    $("btn-drawer-secondary").addEventListener("click", () => {
      if (currentTab === "lan") {
        core.scanLan();
      } else if (currentTab === "history") {
        core.clearHistory();
      }
    });

    // Delegated clicks inside drawer list
    $("drawer-list").addEventListener("click", (e) => {
      const target = e.target.closest("[data-action]");
      if (!target) return;
      const action = target.dataset.action;
      if (action === "rename-saved") {
        e.stopPropagation();
        const dev = core.getState().savedDevices.find((d) => d.id === target.dataset.id);
        const nextName = window.prompt("输入新的设备名称", dev ? dev.name : "");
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

    // Quick device strip
    $("quick-devices-strip").addEventListener("click", (e) => {
      const btn = e.target.closest("[data-quick-id]");
      if (!btn) return;
      const dev = core.getState().savedDevices.find((d) => d.id === btn.dataset.quickId);
      if (dev) core.selectDevice(dev);
    });

    // Hero Power Button
    $("btn-wake-hero").addEventListener("click", () => {
      core.wakeCurrent();
    });

    // Draft Inputs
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

    // Mode Switcher
    $("mode-btn-local").addEventListener("click", () => core.setMode("local"));
    $("mode-btn-remote").addEventListener("click", () => core.setMode("remote"));
    $("btn-active-server-pill").addEventListener("click", () => {
      $("settings-overlay").hidden = false;
    });

    // Settings Overlay
    const openSettings = () => {
      closeDrawer();
      $("settings-overlay").hidden = false;
    };
    $("btn-open-settings").addEventListener("click", openSettings);
    $("btn-desktop-settings").addEventListener("click", openSettings);
    $("btn-close-settings").addEventListener("click", () => {
      $("settings-overlay").hidden = true;
    });

    // Server info actions
    $("btn-copy-url").addEventListener("click", () => {
      const url = core.getState().serverInfo?.lan_urls?.[0] || window.location.origin;
      copyText(url, "服务地址");
    });
    $("btn-toggle-key").addEventListener("click", () => {
      revealApiKey = !revealApiKey;
      render(core.getState());
    });
    $("btn-copy-key").addEventListener("click", () => {
      copyText(core.getState().serverInfo?.api_key || "", " API Key");
    });
    $("btn-rotate-key").addEventListener("click", async () => {
      if (window.confirm("重置后旧的 API Key 将立即失效，确定继续吗？")) {
        await core.rotateApiKey();
      }
    });
    $("btn-logout").addEventListener("click", () => {
      $("settings-overlay").hidden = true;
      core.logout();
    });

    // Default WoL settings save
    $("btn-save-settings").addEventListener("click", () => {
      core.updateServerSettings({
        default_broadcast: $("setting-broadcast").value.trim() || "255.255.255.255",
        default_port: Number($("setting-port").value) || 9,
        default_repeat: Number($("setting-repeat").value) || 3,
      });
    });

    // Remote server modal
    $("btn-add-server").addEventListener("click", () => {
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
      resEl.textContent = "正在连接测试...";
      const res = await core.testRemoteServer(
        $("server-url-input").value.trim(),
        $("server-key-input").value.trim()
      );
      resEl.className = "test-result " + (res.ok ? "is-ok" : "is-fail");
      resEl.textContent = res.message;
    });
    $("server-form").addEventListener("submit", async (e) => {
      e.preventDefault();
      await core.saveRemoteServer({
        id: $("server-edit-id").value || undefined,
        name: $("server-name-input").value.trim(),
        url: $("server-url-input").value.trim(),
        apiKey: $("server-key-input").value.trim(),
      });
      $("server-modal").hidden = true;
    });

    // Remote servers list click delegation
    $("settings-servers-list").addEventListener("click", (e) => {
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

    // Password modal
    $("btn-open-password-modal").addEventListener("click", () => {
      $("pw-current").value = "";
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

    // Auth overlay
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
          $("auth-error-msg").textContent = "两次输入的密码不一致";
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
    const core = window.QuickWakeCore;
    if (!core) {
      $("hero-status-text").textContent = "核心逻辑模块未加载，请启动完整服务端。";
      return;
    }
    bindEvents(core);
    core.subscribe(render);
    render(core.getState());
    core.init();
  });
})();
