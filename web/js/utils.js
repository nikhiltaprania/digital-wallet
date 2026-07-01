// Shared helpers: DOM building, money/date formatting, idempotency keys, a11y
// announcements, and recent-recipient storage. Small, dependency-light utilities used
// across the app.
import { getState } from "./store.js";

// ---------------------------------------------------------------- DOM
// Builds elements safely: text is set via textContent (never innerHTML), so interpolated
// values can't inject markup (XSS discipline).
export function h(tag, props = {}, children = []) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (v == null || v === false) continue;
    if (k === "class") node.className = v;
    else if (k === "text") node.textContent = v;
    else if (k === "dataset") Object.assign(node.dataset, v);
    else if (k.startsWith("on") && typeof v === "function") node.addEventListener(k.slice(2).toLowerCase(), v);
    else if (k in node && k !== "list" && k !== "for") node[k] = v;
    else node.setAttribute(k, v === true ? "" : v);
  }
  for (const c of [].concat(children)) {
    if (c == null || c === false) continue;
    node.append(c.nodeType ? c : document.createTextNode(String(c)));
  }
  return node;
}

export function clear(node) { while (node.firstChild) node.removeChild(node.firstChild); return node; }
export function mount(root, node) { clear(root); root.append(node); return node; }

// ---------------------------------------------------------------- money & dates
// ALL money crosses this boundary: the backend stores BIGINT minor units, so the UI never
// does ad-hoc /100 math elsewhere.
export function formatMoney(minorUnits, currency = "INR") {
  const amount = Number(minorUnits) / 100;
  try {
    return new Intl.NumberFormat(undefined, { style: "currency", currency }).format(amount);
  } catch {
    return `${amount.toFixed(2)} ${currency}`;
  }
}

// Parse a user-entered major-unit amount (e.g. "12.50") into integer minor units (1250).
export function toMinorUnits(input) {
  const n = Math.round(Number(input) * 100);
  return Number.isFinite(n) ? n : NaN;
}

export function formatDateTime(iso) {
  if (!iso) return "";
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? String(iso) : d.toLocaleString();
}

// Group a wallet number in 4s for readability: "48210033170" -> "4821 0033 170".
export function formatWalletNumber(n) {
  return n ? String(n).replace(/(\d{4})(?=\d)/g, "$1 ").trim() : "";
}

// ---------------------------------------------------------------- idempotency
// One idempotency key per user-initiated money action, reused across retries of THAT
// action — the client mirror of the backend's exactly-once guarantee.
export function newIdempotencyKey() {
  if (typeof crypto !== "undefined" && crypto.randomUUID) return crypto.randomUUID();
  return "idem-" + Date.now() + "-" + Math.random().toString(16).slice(2);
}

// ---------------------------------------------------------------- accessibility
// Polite screen-reader announcements (route changes, async outcomes). Resetting the text
// first ensures repeated identical messages are re-announced.
export function announce(message) {
  const el = document.getElementById("a11y-announcer");
  if (!el) return;
  el.textContent = "";
  requestAnimationFrame(() => { el.textContent = message || ""; });
}

// ---------------------------------------------------------------- recent recipients
// A discovery aid stored per-user in localStorage; saved on a successful send so the next
// transfer is a one-tap pick — like a real wallet.
const recipientsKey = () => `dw.recentRecipients.${getState().user?.sub || "anon"}`;
const MAX_RECIPIENTS = 6;

export function getRecentRecipients() {
  try { return JSON.parse(localStorage.getItem(recipientsKey()) || "[]"); } catch { return []; }
}

export function addRecentRecipient(handle, name) {
  if (!handle) return;
  const entry = { handle, name: name || handle };
  const list = getRecentRecipients().filter((r) => r.handle !== handle);
  list.unshift(entry);
  try { localStorage.setItem(recipientsKey(), JSON.stringify(list.slice(0, MAX_RECIPIENTS))); } catch { /* storage off */ }
}
