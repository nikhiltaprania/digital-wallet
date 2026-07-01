// UI building blocks: toast, modal, drawer, the top bar + notifications bell, the app
// shell, the reconciliation bar chart, the saga stepper, and the AG Grid wrapper. All the
// reusable presentation pieces live here so views/flows compose from one place.
import { h, clear, formatDateTime } from "./utils.js";
import { getState, isAdmin } from "./store.js";
import { logout } from "./api.js";
import { navigate } from "./router.js";
import {
  getItems, onBadge, onList, ensureStarted, markRead, markAllRead, removeNotification,
  stop as stopNotifications
} from "./notifications.js";

// ---------------------------------------------------------------- toast
// Transient feedback via the #toast-root aria-live container.
export function toast(message, { type = "info", timeout = 3500 } = {}) {
  const root = document.getElementById("toast-root");
  if (!root) return;
  const el = h("div", { class: `toast toast--${type}`, role: "status" }, [message]);
  root.append(el);
  setTimeout(() => {
    el.classList.add("toast--out");
    setTimeout(() => el.remove(), 220);
  }, timeout);
}

// ---------------------------------------------------------------- overlays (modal / drawer)
// Shared focus trap for both dialogs: Tab/Shift+Tab cycle within the container.
function trapFocus(e, container) {
  const f = container.querySelectorAll(
    'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
  );
  if (f.length === 0) return;
  const first = f[0];
  const last = f[f.length - 1];
  if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
  else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
}

// Centered modal dialog: role=dialog + aria-modal, focus trap, Esc/backdrop close, focus
// restored to the trigger on close.
export function openModal({ title, render, onClose }) {
  const root = document.getElementById("overlay-root");
  const previouslyFocused = document.activeElement;

  const closeBtn = h("button", { class: "modal__close", "aria-label": "Close", text: "✕" });
  const body = h("div", { class: "modal__body" });
  const dialog = h("div", { class: "modal", role: "dialog", "aria-modal": "true", "aria-label": title }, [
    h("div", { class: "modal__head" }, [h("h2", { class: "modal__title", text: title }), closeBtn]),
    body
  ]);
  const backdrop = h("div", { class: "modal-backdrop" }, [dialog]);

  function close() {
    document.removeEventListener("keydown", onKey);
    backdrop.remove();
    previouslyFocused?.focus?.();
    onClose?.();
  }
  function onKey(e) {
    if (e.key === "Escape") { e.preventDefault(); close(); }
    else if (e.key === "Tab") trapFocus(e, dialog);
  }

  closeBtn.addEventListener("click", close);
  backdrop.addEventListener("mousedown", (e) => { if (e.target === backdrop) close(); });
  document.addEventListener("keydown", onKey);

  body.append(render(close));
  root.append(backdrop);
  (dialog.querySelector('input, select, textarea, button:not(.modal__close)') || closeBtn).focus?.();
  return { close };
}

// Side drawer / bottom sheet: same a11y contract as the modal; slides in from the right on
// desktop, up from the bottom on mobile (CSS). Used for the money flows.
export function openDrawer({ title, render, onClose }) {
  const root = document.getElementById("overlay-root");
  const previouslyFocused = document.activeElement;

  const closeBtn = h("button", { class: "modal__close", "aria-label": "Close", text: "✕" });
  const body = h("div", { class: "drawer__body" });
  const panel = h("aside", { class: "drawer", role: "dialog", "aria-modal": "true", "aria-label": title }, [
    h("div", { class: "drawer__head" }, [h("h2", { class: "drawer__title", text: title }), closeBtn]),
    body
  ]);
  const backdrop = h("div", { class: "drawer-backdrop" }, [panel]);

  function close() {
    document.removeEventListener("keydown", onKey);
    backdrop.remove();
    previouslyFocused?.focus?.();
    onClose?.();
  }
  function onKey(e) {
    if (e.key === "Escape") { e.preventDefault(); close(); }
    else if (e.key === "Tab") trapFocus(e, panel);
  }

  closeBtn.addEventListener("click", close);
  backdrop.addEventListener("mousedown", (e) => { if (e.target === backdrop) close(); });
  document.addEventListener("keydown", onKey);

  body.append(render(close));
  root.append(backdrop);
  (panel.querySelector('input, select, textarea, button:not(.modal__close)') || closeBtn).focus?.();
  return { close };
}

// ---------------------------------------------------------------- bar chart
// Minimal SVG bar chart — the ONE chart in the product (reconciliation discrepancy trend).
// No chart library: a chart only beats a number for a trend over time.
const SVG_NS = "http://www.w3.org/2000/svg";

function svgEl(tag, attrs) {
  const e = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
  return e;
}

// values: numbers in chronological order (oldest → newest).
export function barChart(values, { height = 90 } = {}) {
  const max = Math.max(1, ...values);
  const n = values.length;
  const W = 320;
  const H = height;
  const pad = 4;
  const bw = (W - pad * (n + 1)) / n;

  const svg = svgEl("svg", {
    viewBox: `0 0 ${W} ${H}`,
    class: "bar-chart",
    role: "img",
    "aria-label": "Reconciliation discrepancies across recent runs",
    preserveAspectRatio: "none"
  });

  values.forEach((v, i) => {
    const bh = Math.max(2, (v / max) * (H - 14));
    const rect = svgEl("rect", {
      x: (pad + i * (bw + pad)).toFixed(2),
      y: (H - bh).toFixed(2),
      width: bw.toFixed(2),
      height: bh.toFixed(2),
      rx: 2,
      class: "bar " + (v > 0 ? "bar--warn" : "bar--ok")
    });
    const title = svgEl("title", {});
    title.textContent = `${v} discrepanc${v === 1 ? "y" : "ies"}`;
    rect.appendChild(title);
    svg.appendChild(rect);
  });

  return svg;
}

// ---------------------------------------------------------------- saga stepper
// Renders the payment saga as a lifecycle stepper. Two narratives: the happy path
// (Started → Debited → Confirmed → Completed) and the compensation path (Started → Debited
// → Money returned). Reflects the real saga state — no faked progress.
const SAGA_SUCCESS_ORDER = ["STARTED", "WALLET_DEBITED", "PSP_CONFIRMED", "COMPLETED"];

function buildSteps(state) {
  if (state === "COMPENSATING" || state === "COMPENSATED") {
    return [
      { label: "Payment started", done: true },
      { label: "Wallet debited", done: true },
      { label: "Money returned", done: state === "COMPENSATED", active: state === "COMPENSATING" }
    ];
  }
  const idx = SAGA_SUCCESS_ORDER.indexOf(state);
  return [
    { label: "Payment started", done: idx >= 0 },
    { label: "Wallet debited", done: idx >= 1, active: idx === 1 },
    { label: "Payment confirmed", done: idx >= 2, active: idx === 2 },
    { label: "Completed", done: idx >= 3 }
  ];
}

export function renderStepper(state) {
  return h("div", { class: "stepper" }, buildSteps(state).map((s) => {
    const cls = s.done ? "step step--done" : s.active ? "step step--active" : "step step--pending";
    return h("div", { class: cls }, [
      h("div", { class: "step__marker", "aria-hidden": "true", text: s.done ? "✓" : "•" }),
      h("div", { class: "step__label", text: s.label })
    ]);
  }));
}

// ---------------------------------------------------------------- top bar + shell
const NOTIF_TYPE_ICON = {
  ACCOUNT_CREATED: "👛", TRANSFER_SENT: "↗", TRANSFER_RECEIVED: "↙", PAYMENT_COMPLETED: "✓",
  PAYMENT_FAILED: "↩", MERCHANT_PAYMENT_RECEIVED: "🏪", RECONCILIATION_ALERT: "⚠️"
};

function switchBtn(label, path, active) {
  return h("button", {
    class: "role-switch__btn" + (active ? " is-active" : ""),
    onClick: () => navigate(path),
    "aria-current": active ? "page" : null
  }, [label]);
}

function notificationsBell() {
  const wrap = h("div", { class: "notif" });
  const badge = h("span", { class: "notif-badge", hidden: true, "aria-hidden": "true" });
  const btn = h("button", { class: "icon-btn", title: "Notifications", "aria-label": "Notifications", "aria-haspopup": "true", "aria-expanded": "false" }, ["🔔"]);
  const panel = h("div", { class: "notif-panel", role: "menu", hidden: true });
  wrap.append(btn, badge, panel);

  onBadge((count) => {
    badge.textContent = count > 99 ? "99+" : String(count);
    badge.hidden = count === 0;
    btn.setAttribute("aria-label", count ? `Notifications (${count} unread)` : "Notifications");
  });
  onList(() => { if (open) renderPanel(panel); });
  ensureStarted(); // initial load + live SSE stream

  let open = false, docH = null, keyH = null;
  const setOpen = (o) => {
    open = o;
    panel.hidden = !open;
    btn.setAttribute("aria-expanded", String(open));
    if (open) {
      renderPanel(panel);
      docH = (e) => { if (!wrap.contains(e.target)) setOpen(false); };
      keyH = (e) => { if (e.key === "Escape") { setOpen(false); btn.focus(); } };
      document.addEventListener("click", docH);
      document.addEventListener("keydown", keyH);
    } else {
      if (docH) document.removeEventListener("click", docH);
      if (keyH) document.removeEventListener("keydown", keyH);
      docH = keyH = null;
    }
  };
  btn.addEventListener("click", (e) => { e.stopPropagation(); setOpen(!open); });
  return wrap;
}

function renderPanel(container) {
  clear(container);
  const items = getItems();
  const unread = items.filter((n) => !n.read).length;
  container.append(h("div", { class: "notif-panel__head" }, [
    h("strong", { text: "Notifications" }),
    unread ? h("button", { class: "link-btn", onClick: () => markAllRead() }, ["Mark all read"]) : null
  ]));
  if (!items.length) {
    container.append(h("div", { class: "notif-empty muted", text: "No notifications yet." }));
    return;
  }
  const list = h("div", { class: "notif-list" });
  items.slice(0, 30).forEach((n) => list.append(notifItem(n)));
  container.append(list);
}

function notifItem(n) {
  return h("div", { class: "notif-item" + (n.read ? "" : " notif-item--unread") }, [
    h("div", { class: "notif-item__icon", "aria-hidden": "true", text: NOTIF_TYPE_ICON[n.type] || "🔔" }),
    h("button", {
      class: "notif-item__body", title: n.read ? "" : "Mark as read",
      onClick: () => { if (!n.read) markRead(n.id); }
    }, [
      h("div", { class: "notif-item__title", text: n.title || prettyType(n.type) }),
      n.message ? h("div", { class: "notif-item__msg muted", text: n.message }) : null,
      h("div", { class: "notif-item__time", text: formatDateTime(n.createdAt) })
    ]),
    h("button", {
      class: "notif-item__del", "aria-label": "Delete notification", title: "Delete",
      onClick: (e) => { e.stopPropagation(); removeNotification(n.id); }
    }, ["×"])
  ]);
}

function prettyType(t) {
  return String(t || "").replace(/_/g, " ").toLowerCase().replace(/^./, (c) => c.toUpperCase());
}

function accountMenu(user) {
  const wrap = h("div", { class: "account" });
  const initial = (user?.username || "?").slice(0, 1).toUpperCase();

  const btn = h("button", { class: "account__btn", "aria-haspopup": "true", "aria-expanded": "false" }, [
    h("span", { class: "avatar", "aria-hidden": "true", text: initial }),
    h("span", { class: "account__name", text: user?.username || "Account" })
  ]);

  const menu = h("div", { class: "account__menu", role: "menu", hidden: true }, [
    h("div", { class: "account__id" }, [
      h("div", { class: "account__id-name", text: user?.username || "" }),
      h("div", { class: "account__id-sub muted tiny", text: (user?.roles || []).join(" · ") })
    ]),
    h("button", { class: "menu-item", role: "menuitem", onClick: () => { stopNotifications(); logout(); navigate("/login"); } }, ["Sign out"])
  ]);

  let open = false, docHandler = null, keyHandler = null;
  const setOpen = (o) => {
    open = o;
    menu.hidden = !open;
    btn.setAttribute("aria-expanded", String(open));
    if (open) {
      docHandler = (e) => { if (!wrap.contains(e.target)) setOpen(false); };
      keyHandler = (e) => { if (e.key === "Escape") { setOpen(false); btn.focus(); } };
      document.addEventListener("click", docHandler);
      document.addEventListener("keydown", keyHandler);
    } else {
      if (docHandler) document.removeEventListener("click", docHandler);
      if (keyHandler) document.removeEventListener("keydown", keyHandler);
      docHandler = keyHandler = null;
    }
  };
  btn.addEventListener("click", (e) => { e.stopPropagation(); setOpen(!open); });

  wrap.append(btn, menu);
  return wrap;
}

// Top app bar: brand, role switch (admin only), notifications bell + panel, account menu.
function renderTopBar() {
  const user = getState().user;
  const path = location.hash.replace(/^#/, "") || "/";

  const brand = h("button", { class: "topbar__brand", onClick: () => navigate(isAdmin() ? "/admin" : "/") }, [
    h("span", { class: "brand-mark", "aria-hidden": "true", text: "◈" }),
    h("span", { class: "brand-name", text: "Wallet" })
  ]);

  const roleSwitch = isAdmin()
    ? h("nav", { class: "role-switch", "aria-label": "Sections" }, [
        switchBtn("My Wallet", "/", path === "/" || path.startsWith("/payments")),
        switchBtn("Admin", "/admin", path.startsWith("/admin"))
      ])
    : null;

  const actions = h("div", { class: "topbar__actions" }, [notificationsBell(), accountMenu(user)]);
  return h("header", { class: "topbar" }, [brand, roleSwitch, actions]);
}

// The authenticated chrome: top bar + main outlet.
export function renderShell(viewEl) {
  return h("div", { class: "app-shell" }, [
    renderTopBar(),
    h("main", { id: "main", class: "app-main", tabindex: "-1" }, [viewEl])
  ]);
}

// ---------------------------------------------------------------- AG Grid (Community)
// AG Grid Community is the ONE library — used only where tabular data earns sort/filter/
// paginate (Transactions, Admin reconciliation). Loaded LAZILY from the official Community
// CDN on first use, and wrapped here so views never touch AG Grid's API directly.
const AG_VERSION = "32.3.3";
const AG_BASE = `https://cdn.jsdelivr.net/npm/ag-grid-community@${AG_VERSION}`;
let agGridLoad = null;

function addStylesheet(href) {
  if (document.querySelector(`link[href="${href}"]`)) return;
  const link = document.createElement("link");
  link.rel = "stylesheet";
  link.href = href;
  link.crossOrigin = "anonymous";
  document.head.appendChild(link);
}

function loadAgGrid() {
  if (agGridLoad) return agGridLoad;
  agGridLoad = new Promise((resolve, reject) => {
    addStylesheet(`${AG_BASE}/styles/ag-grid.css`);
    addStylesheet(`${AG_BASE}/styles/ag-theme-quartz.css`);
    if (window.agGrid?.createGrid) return resolve(window.agGrid);
    const s = document.createElement("script");
    s.src = `${AG_BASE}/dist/ag-grid-community.min.js`;
    s.async = true;
    s.crossOrigin = "anonymous";
    s.onload = () => (window.agGrid?.createGrid ? resolve(window.agGrid) : reject(new Error("AG Grid API unavailable")));
    s.onerror = () => reject(new Error("Couldn't load the data grid (offline or blocked)."));
    document.head.appendChild(s);
  });
  return agGridLoad;
}

export async function createDataGrid(container, { columnDefs, rowData, paginationPageSize = 20, onRowClicked, onCellClicked }) {
  const agGrid = await loadAgGrid();
  container.classList.add("ag-theme-quartz");
  if (onRowClicked) container.classList.add("grid--clickable");
  const grid = agGrid.createGrid(container, {
    columnDefs,
    rowData,
    defaultColDef: { sortable: true, resizable: true, flex: 1, minWidth: 110 },
    pagination: true,
    paginationPageSize,
    paginationPageSizeSelector: [20, 50, 100],
    domLayout: "autoHeight",
    suppressCellFocus: true,
    animateRows: false,
    onRowClicked: onRowClicked ? (e) => onRowClicked(e.data) : undefined,
    onCellClicked: onCellClicked ? (e) => onCellClicked(e.colDef?.colId || e.colDef?.field, e.data) : undefined
  });
  return {
    setQuickFilter: (text) => grid.setGridOption("quickFilterText", text || ""),
    destroy: () => { try { grid.destroy(); } catch { /* already gone */ } }
  };
}
