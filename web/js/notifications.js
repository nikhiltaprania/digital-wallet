// Notifications controller (R2). Real-time via Server-Sent Events (fetch-based, so it sends
// a normal Bearer header and streams through the gateway), with server-side read state and
// delete. A single badge/list updater keeps the top-bar in sync without leaking
// subscriptions across shell rebuilds.
import { CONFIG } from "./config.js";
import { getState } from "./store.js";
import { notificationsApi } from "./api.js";

let items = [];
let badgeUpdater = null;
let listUpdater = null;
let streamController = null;
let streaming = false;
let stopped = false;

export function getItems() { return items; }
export function unreadCount() { return items.filter((n) => !n.read).length; }

function refresh() {
  if (badgeUpdater) badgeUpdater(unreadCount());
  if (listUpdater) listUpdater(items);
}
export function onBadge(fn) { badgeUpdater = fn; if (fn) fn(unreadCount()); }
export function onList(fn) { listUpdater = fn; }

export async function fetchNotifications() {
  if (!getState().token) return items;
  try {
    const data = await notificationsApi.list();
    items = Array.isArray(data) ? data : [];
  } catch { /* keep previous on transient error */ }
  refresh();
  return items;
}

// Optimistic local updates, then the server call (revert is unnecessary — these are low-risk).
export async function markRead(id) {
  const n = items.find((x) => x.id === id);
  if (n && !n.read) { n.read = true; refresh(); try { await notificationsApi.markRead(id); } catch { /* ignore */ } }
}
export async function markAllRead() {
  if (!items.some((n) => !n.read)) return;
  items.forEach((n) => (n.read = true));
  refresh();
  try { await notificationsApi.markAllRead(); } catch { /* ignore */ }
}
export async function removeNotification(id) {
  items = items.filter((n) => n.id !== id);
  refresh();
  try { await notificationsApi.remove(id); } catch { /* ignore */ }
}

// Start the live connection (idempotent): initial load + a single SSE stream.
export function ensureStarted() {
  stopped = false;
  fetchNotifications();
  if (!streaming) connectStream();
}

export function stop() {
  stopped = true;
  if (streamController) { streamController.abort(); streamController = null; }
  streaming = false;
  items = [];
  badgeUpdater = null;
  listUpdater = null;
}

async function connectStream() {
  if (stopped || !getState().token) { streaming = false; return; }
  streaming = true;
  streamController = new AbortController();
  try {
    const res = await fetch((CONFIG.gatewayBase || "") + "/api/v1/notifications/stream", {
      headers: { Authorization: "Bearer " + getState().token, Accept: "text/event-stream" },
      signal: streamController.signal
    });
    if (!res.ok || !res.body) throw new Error("stream " + res.status);
    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buf = "";
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      buf += decoder.decode(value, { stream: true });
      let i;
      while ((i = buf.indexOf("\n\n")) >= 0) {
        handleEvent(buf.slice(0, i));
        buf = buf.slice(i + 2);
      }
    }
  } catch { /* dropped or aborted */ }
  // The stream ended (idle timeout, network blip). Reconnect unless we've signed out.
  if (stopped || !getState().token) { streaming = false; return; }
  setTimeout(connectStream, 3000); // streaming stays true → ensureStarted won't open a 2nd stream
}

function handleEvent(block) {
  let event = "message";
  let data = "";
  for (const line of block.split("\n")) {
    if (line.startsWith("event:")) event = line.slice(6).trim();
    else if (line.startsWith("data:")) data += line.slice(5).replace(/^ /, "");
  }
  if (event !== "notification" || !data) return;
  try {
    const n = JSON.parse(data);
    if (!items.some((x) => x.id === n.id)) { items.unshift(n); refresh(); }
  } catch { /* ignore malformed frame */ }
}
