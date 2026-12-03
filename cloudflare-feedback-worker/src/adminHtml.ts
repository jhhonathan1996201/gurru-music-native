/* Panel web privado móvil para consultar reportes de Feedback en Cloudflare D1.
   La página nunca embebe reportes en el HTML inicial: exige ADMIN_API_TOKEN vía
   Authorization: Bearer y renderiza todo usando textContent para evitar XSS. */
export const ADMIN_PANEL_HTML = `<!doctype html>
<html lang="es">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <meta name="robots" content="noindex, nofollow" />
  <title>Gurru Music · Panel de Feedback</title>
  <style>
    :root {
      --bg: #04163c;
      --card: #0b224d;
      --field: #071a3e;
      --accent: #22d3ee;
      --soft: #bae6fd;
      --border: rgba(125, 211, 252, 0.22);
      --ok: #34d399;
      --warn: #fbbf24;
      --err: #fb4d6d;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
      background: var(--bg);
      color: #fff;
      min-height: 100vh;
    }
    .wrap { max-width: 760px; margin: 0 auto; padding: 16px; }
    header {
      display: flex; align-items: center; justify-content: space-between;
      gap: 12px; margin-bottom: 16px;
    }
    h1 { font-size: 20px; margin: 0; }
    .sub { font-size: 12px; color: var(--soft); margin-top: 2px; }
    .card {
      background: var(--card);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 14px;
      margin-bottom: 12px;
    }
    input[type="password"], input[type="text"], select {
      width: 100%;
      background: var(--field);
      color: #fff;
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 10px 12px;
      font-size: 14px;
    }
    button {
      background: var(--accent);
      color: var(--bg);
      border: 0;
      border-radius: 10px;
      padding: 10px 14px;
      font-weight: 700;
      font-size: 14px;
      cursor: pointer;
    }
    button.ghost {
      background: var(--field);
      color: var(--soft);
      border: 1px solid var(--border);
      font-weight: 600;
      padding: 7px 11px;
      font-size: 12.5px;
    }
    button.danger {
      background: rgba(251, 77, 109, 0.16);
      color: #fda4af;
      border: 1px solid rgba(251, 77, 109, 0.4);
      padding: 7px 11px;
      font-size: 12.5px;
    }
    .row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
    .between { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
    .pills { display: flex; gap: 8px; overflow-x: auto; padding-bottom: 4px; margin-bottom: 12px; }
    .pill {
      background: var(--field);
      color: var(--soft);
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 6px 12px;
      font-size: 12.5px;
      font-weight: 600;
      white-space: nowrap;
    }
    .pill.active {
      background: rgba(34, 211, 238, 0.2);
      color: var(--accent);
      border-color: var(--accent);
    }
    .badge {
      display: inline-block;
      font-size: 11.5px;
      font-weight: 700;
      padding: 3px 8px;
      border-radius: 999px;
      background: var(--field);
      color: var(--accent);
      border: 1px solid var(--border);
    }
    .badge.open { color: var(--warn); border-color: rgba(251,191,36,0.45); }
    .badge.in_progress { color: var(--accent); border-color: rgba(34,211,238,0.45); }
    .badge.resolved, .badge.closed { color: var(--ok); border-color: rgba(52,211,153,0.45); }
    .stars { color: var(--warn); font-size: 13px; letter-spacing: 1px; }
    .msg {
      background: var(--field);
      border-radius: 10px;
      padding: 10px 12px;
      margin: 10px 0;
      white-space: pre-wrap;
      line-height: 1.45;
      font-size: 14px;
    }
    .meta { font-size: 12px; color: var(--soft); line-height: 1.5; }
    .meta a { color: var(--accent); text-decoration: none; }
    .crash {
      background: #020b20;
      color: #fca5a5;
      padding: 10px;
      border-radius: 8px;
      font-family: ui-monospace, monospace;
      font-size: 11.5px;
      overflow-x: auto;
      white-space: pre-wrap;
      margin-top: 8px;
    }
    .shot {
      width: 100%;
      max-height: 460px;
      object-fit: contain;
      border-radius: 10px;
      border: 1px solid var(--border);
      background: #020b20;
      margin-top: 8px;
    }
    .err-text { color: #fda4af; font-size: 13px; margin-top: 8px; }
    .empty { text-align: center; color: var(--soft); padding: 36px 12px; }
    .hidden { display: none !important; }
    label.check { display: flex; align-items: center; gap: 8px; font-size: 13px; color: var(--soft); margin: 10px 0 14px; }
  </style>
</head>
<body>
  <div class="wrap">
    <header>
      <div>
        <h1>Gurru Music · Feedback</h1>
        <div class="sub" id="subtitle">Panel privado de reportes</div>
      </div>
      <div class="row hidden" id="headerActions">
        <button class="ghost" id="refreshBtn" type="button">Actualizar</button>
        <button class="ghost" id="logoutBtn" type="button">Salir</button>
      </div>
    </header>

    <section class="card" id="loginView">
      <div style="font-weight:700;margin-bottom:8px;">Acceso de administrador</div>
      <div class="sub" style="margin-bottom:12px;">Ingresa tu token de administrador para ver los reportes y capturas enviadas desde la app.</div>
      <form id="loginForm">
        <input id="tokenInput" type="password" placeholder="Pega tu ADMIN_API_TOKEN" autocomplete="current-password" required />
        <label class="check">
          <input id="rememberCheck" type="checkbox" checked />
          Recordar en este dispositivo
        </label>
        <button type="submit" style="width:100%;">Entrar al panel</button>
        <div class="err-text hidden" id="loginErr"></div>
      </form>
    </section>

    <section class="hidden" id="panelView">
      <div class="pills" id="filterBar">
        <button class="pill active" data-status="" type="button">Todos</button>
        <button class="pill" data-status="open" type="button">Abiertos</button>
        <button class="pill" data-status="in_progress" type="button">En progreso</button>
        <button class="pill" data-status="resolved" type="button">Resueltos</button>
      </div>
      <div id="listContainer"></div>
    </section>
  </div>

  <script>
    const STORAGE_KEY = "gurru_admin_token_v1";
    const CATEGORY_LABELS = {
      BUG: "Error / Fallo",
      SUGGESTION: "Sugerencia",
      IMPROVEMENT: "Mejora",
      OTHER: "Otro"
    };
    const STATUS_LABELS = {
      open: "Abierto",
      in_progress: "En progreso",
      resolved: "Resuelto",
      closed: "Cerrado"
    };

    let currentToken = "";
    let currentFilter = "";
    const detailCache = new Map();

    const loginView = document.getElementById("loginView");
    const panelView = document.getElementById("panelView");
    const headerActions = document.getElementById("headerActions");
    const subtitle = document.getElementById("subtitle");
    const loginErr = document.getElementById("loginErr");
    const tokenInput = document.getElementById("tokenInput");
    const rememberCheck = document.getElementById("rememberCheck");
    const listContainer = document.getElementById("listContainer");

    function getSavedToken() {
      return localStorage.getItem(STORAGE_KEY) || sessionStorage.getItem(STORAGE_KEY) || "";
    }

    function saveToken(token, remember) {
      localStorage.removeItem(STORAGE_KEY);
      sessionStorage.removeItem(STORAGE_KEY);
      if (remember) localStorage.setItem(STORAGE_KEY, token);
      else sessionStorage.setItem(STORAGE_KEY, token);
    }

    function clearSession() {
      currentToken = "";
      detailCache.clear();
      localStorage.removeItem(STORAGE_KEY);
      sessionStorage.removeItem(STORAGE_KEY);
      panelView.classList.add("hidden");
      headerActions.classList.add("hidden");
      loginView.classList.remove("hidden");
      subtitle.textContent = "Panel privado de reportes";
    }

    async function apiFetch(path, options = {}) {
      const headers = Object.assign({}, options.headers || {}, {
        Authorization: "Bearer " + currentToken
      });
      return fetch(path, Object.assign({}, options, { headers }));
    }

    function formatDate(ms) {
      if (!ms) return "";
      try {
        return new Date(ms).toLocaleString("es-MX", {
          day: "2-digit", month: "short", year: "numeric",
          hour: "2-digit", minute: "2-digit"
        });
      } catch {
        return new Date(ms).toISOString();
      }
    }

    function el(tag, className, text) {
      const node = document.createElement(tag);
      if (className) node.className = className;
      if (text !== undefined && text !== null) node.textContent = String(text);
      return node;
    }

    function renderItems(items) {
      listContainer.textContent = "";
      subtitle.textContent = items.length + (items.length === 1 ? " reporte" : " reportes");
      if (!items.length) {
        listContainer.appendChild(el("div", "card empty", "No hay reportes en esta vista todavía."));
        return;
      }

      for (const item of items) {
        const card = el("article", "card");

        const top = el("div", "between");
        const left = el("div", "row");
        left.appendChild(el("span", "badge", "#" + item.ticket_id));
        left.appendChild(el("span", "badge", CATEGORY_LABELS[item.category] || item.category));
        const stBadge = el("span", "badge " + (item.status || "open"), STATUS_LABELS[item.status] || item.status);
        left.appendChild(stBadge);
        top.appendChild(left);

        const stars = "★".repeat(Math.max(1, Math.min(5, item.rating || 5))) + "☆".repeat(5 - Math.max(1, Math.min(5, item.rating || 5)));
        top.appendChild(el("span", "stars", stars));
        card.appendChild(top);

        card.appendChild(el("div", "sub", formatDate(item.created_at)));
        card.appendChild(el("div", "msg", item.message));

        const meta = el("div", "meta");
        if (item.contact_email) {
          const line = el("div");
          line.appendChild(document.createTextNode("Contacto: "));
          const link = el("a", "", item.contact_email);
          link.href = "mailto:" + encodeURIComponent(item.contact_email) + "?subject=" + encodeURIComponent("Gurru Music · Seguimiento #" + item.ticket_id);
          line.appendChild(link);
          meta.appendChild(line);
        }
        const techParts = [];
        if (item.app_version) techParts.push("v" + item.app_version);
        if (item.device_info) techParts.push(item.device_info);
        if (techParts.length) meta.appendChild(el("div", "", techParts.join(" · ")));
        if (item.context_summary) meta.appendChild(el("div", "", "Contexto: " + item.context_summary));
        card.appendChild(meta);

        const detailArea = el("div");
        card.appendChild(detailArea);

        const controls = el("div", "between");
        controls.style.marginTop = "12px";

        const leftBtns = el("div", "row");
        if (item.has_screenshot || item.has_crash_log) {
          const label = item.has_screenshot && item.has_crash_log
            ? "Ver captura y log"
            : (item.has_screenshot ? "Ver captura" : "Ver registro de fallo");
          const detailBtn = el("button", "ghost", label);
          detailBtn.type = "button";
          detailBtn.addEventListener("click", () => toggleDetail(item.ticket_id, detailArea, detailBtn, label));
          leftBtns.appendChild(detailBtn);
        }
        controls.appendChild(leftBtns);

        const rightBtns = el("div", "row");
        const statusSel = el("select");
        statusSel.style.width = "auto";
        statusSel.style.padding = "6px 10px";
        statusSel.style.fontSize = "12.5px";
        for (const [val, txt] of [["open", "Abierto"], ["in_progress", "En progreso"], ["resolved", "Resuelto"]]) {
          const opt = document.createElement("option");
          opt.value = val;
          opt.textContent = txt;
          if (item.status === val) opt.selected = true;
          statusSel.appendChild(opt);
        }
        statusSel.addEventListener("change", async () => {
          statusSel.disabled = true;
          try {
            const res = await apiFetch("/api/admin/feedback/" + encodeURIComponent(item.ticket_id), {
              method: "PATCH",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({ status: statusSel.value })
            });
            if (res.ok) {
              item.status = statusSel.value;
              stBadge.className = "badge " + item.status;
              stBadge.textContent = STATUS_LABELS[item.status] || item.status;
            }
          } finally {
            statusSel.disabled = false;
          }
        });
        rightBtns.appendChild(statusSel);

        const delBtn = el("button", "danger", "Eliminar");
        delBtn.type = "button";
        delBtn.addEventListener("click", async () => {
          if (!confirm("¿Eliminar el reporte #" + item.ticket_id + "?")) return;
          delBtn.disabled = true;
          const res = await apiFetch("/api/admin/feedback/" + encodeURIComponent(item.ticket_id), { method: "DELETE" });
          if (res.ok) {
            detailCache.delete(item.ticket_id);
            card.remove();
          } else {
            delBtn.disabled = false;
          }
        });
        rightBtns.appendChild(delBtn);

        controls.appendChild(rightBtns);
        card.appendChild(controls);
        listContainer.appendChild(card);
      }
    }

    async function toggleDetail(ticketId, container, btn, defaultLabel) {
      if (container.childNodes.length > 0) {
        container.textContent = "";
        btn.textContent = defaultLabel;
        return;
      }
      btn.disabled = true;
      btn.textContent = "Cargando…";
      try {
        let detail = detailCache.get(ticketId);
        if (!detail) {
          const res = await apiFetch("/api/admin/feedback/" + encodeURIComponent(ticketId));
          if (!res.ok) throw new Error("No se pudo cargar detalle");
          const data = await res.json();
          detail = data.item;
          detailCache.set(ticketId, detail);
        }
        container.textContent = "";
        if (detail && detail.screenshot_base64) {
          const allowedMime = ["image/jpeg", "image/png", "image/webp"];
          const mime = allowedMime.includes(detail.screenshot_mime) ? detail.screenshot_mime : "image/jpeg";
          const cleanB64 = String(detail.screenshot_base64).replace(/[^A-Za-z0-9+/=]/g, "");
          const img = document.createElement("img");
          img.className = "shot";
          img.alt = "Captura adjunta de #" + ticketId;
          img.src = "data:" + mime + ";base64," + cleanB64;
          container.appendChild(img);
        }
        if (detail && detail.crash_log) {
          container.appendChild(el("pre", "crash", detail.crash_log));
        }
        btn.textContent = "Ocultar";
      } catch {
        btn.textContent = defaultLabel;
      } finally {
        btn.disabled = false;
      }
    }

    async function loadReports(showLoginError = false) {
      loginErr.classList.add("hidden");
      const query = currentFilter ? ("?status=" + encodeURIComponent(currentFilter) + "&limit=100") : "?limit=100";
      const res = await apiFetch("/api/admin/feedback" + query);
      if (res.status === 401) {
        if (showLoginError) {
          loginErr.textContent = "Token incorrecto. Verifica tu ADMIN_API_TOKEN.";
          loginErr.classList.remove("hidden");
        }
        clearSession();
        return false;
      }
      if (!res.ok) {
        listContainer.textContent = "";
        listContainer.appendChild(el("div", "card err-text", "No se pudieron cargar los reportes (" + res.status + ")."));
        return false;
      }
      const data = await res.json();
      loginView.classList.add("hidden");
      panelView.classList.remove("hidden");
      headerActions.classList.remove("hidden");
      renderItems(data.items || []);
      return true;
    }

    document.getElementById("loginForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const val = tokenInput.value.trim();
      if (!val) return;
      currentToken = val;
      const ok = await loadReports(true);
      if (ok) {
        saveToken(val, rememberCheck.checked);
        tokenInput.value = "";
      }
    });

    document.getElementById("refreshBtn").addEventListener("click", () => loadReports(false));
    document.getElementById("logoutBtn").addEventListener("click", clearSession);

    document.getElementById("filterBar").addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-status]");
      if (!btn) return;
      currentFilter = btn.getAttribute("data-status") || "";
      document.querySelectorAll("#filterBar .pill").forEach((p) => p.classList.toggle("active", p === btn));
      loadReports(false);
    });

    const saved = getSavedToken();
    if (saved) {
      currentToken = saved;
      loadReports(false);
    }
  </script>
</body>
</html>
`;
