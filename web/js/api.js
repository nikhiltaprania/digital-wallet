// The single HTTP layer. One centralized fetch wrapper (bearer injection, idempotency +
// step-up headers, timeout, RFC-7807 problem+json parsing) plus the grouped endpoint
// helpers (auth, wallets, payments, notifications, admin). Every network call goes through
// here — no component calls fetch directly (the notifications SSE stream is the one
// documented exception, see notifications.js).
import { CONFIG } from "./config.js";
import { getState, setSession, clearSession } from "./store.js";

export class ApiError extends Error {
  constructor(status, title, detail) {
    super(detail || title || "HTTP " + status);
    this.status = status;
    this.title = title;
    this.detail = detail;
  }
}

let onUnauthorized = null;
export function setUnauthorizedHandler(fn) { onUnauthorized = fn; }

export async function request(method, path, { body, idempotencyKey, stepUpToken, base, auth = true } = {}) {
  const url = (base || CONFIG.gatewayBase) + path;
  const headers = { Accept: "application/json" };
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (idempotencyKey) headers["Idempotency-Key"] = idempotencyKey;
  // PIN step-up token (P1): proof of a fresh transaction PIN on money mutations.
  if (stepUpToken) headers["X-Txn-Authorization"] = stepUpToken;
  if (auth && getState().token) headers.Authorization = "Bearer " + getState().token;

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), CONFIG.requestTimeoutMs);

  let res;
  try {
    res = await fetch(url, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: controller.signal
    });
  } catch (e) {
    clearTimeout(timer);
    if (e.name === "AbortError") {
      throw new ApiError(0, "Timeout", "The request timed out. Check your connection and that the platform is running.");
    }
    throw new ApiError(0, "Network error", "Can't reach the server. Is the backend running and CORS configured for this origin?");
  }
  clearTimeout(timer);

  if (res.status === 401) {
    clearSession();
    if (onUnauthorized) onUnauthorized();
    throw new ApiError(401, "Unauthorized", "Your session has expired. Please sign in again.");
  }

  const text = await res.text();
  const data = text ? safeJson(text) : null;

  if (!res.ok) {
    const title = data?.title || res.statusText || "Request failed";
    const detail = data?.detail || data?.message || `Request failed (${res.status}).`;
    throw new ApiError(res.status, title, detail);
  }
  return data;
}

function safeJson(t) { try { return JSON.parse(t); } catch { return { raw: t }; } }

export const api = {
  get:   (path, opts) => request("GET", path, opts),
  post:  (path, body, opts) => request("POST", path, { ...opts, body }),
  put:   (path, body, opts) => request("PUT", path, { ...opts, body }),
  patch: (path, body, opts) => request("PATCH", path, { ...opts, body }),
  del:   (path, opts) => request("DELETE", path, opts)
};

// ---------------------------------------------------------------- auth
// Login/registration hit the auth-server (routed through the gateway) with no bearer; on
// success the session is established in the store.
export async function login(username, password) {
  const data = await api.post("/auth/token", { grantType: "password", username, password },
    { base: CONFIG.authBase, auth: false });
  setSession(data.accessToken, username);
  return data;
}

// Self-registration (R1): creates a ROLE_USER account and returns a token (auto sign-in).
export async function register(username, password) {
  const data = await api.post("/auth/register", { username, password },
    { base: CONFIG.authBase, auth: false });
  setSession(data.accessToken, username);
  return data;
}

export function logout() { clearSession(); }

// Transaction PIN (P1): a second factor for money movement, separate from the login
// password. The user is identified from the session token, never the request body.
export function pinStatus() { return api.get("/auth/pin/status", { base: CONFIG.authBase }); }
export function setPin(pin) { return api.post("/auth/pin", { pin }, { base: CONFIG.authBase }); }

// Verify the PIN and obtain a short-lived step-up token to authorize ONE money action.
export async function verifyPin(pin) {
  const data = await api.post("/auth/verify-pin", { pin }, { base: CONFIG.authBase });
  return data.accessToken;
}

// ---------------------------------------------------------------- wallets / ledger
// Money mutations take amounts in MINOR UNITS and carry a client Idempotency-Key so a
// double-click or network retry of the SAME action moves money exactly once.
export const wallets = {
  list: () => api.get("/api/v1/accounts"),
  get: (id) => api.get(`/api/v1/accounts/${encodeURIComponent(id)}`),
  create: (currency) => api.post("/api/v1/accounts", { currency }),
  deposit: (accountId, body, idempotencyKey) =>
    api.post(`/api/v1/accounts/${encodeURIComponent(accountId)}/deposits`, body, { idempotencyKey }),
  // A transfer also carries a PIN step-up token (P1) in addition to the idempotency key.
  transfer: (body, idempotencyKey, stepUpToken) =>
    api.post("/api/v1/transfers", body, { idempotencyKey, stepUpToken }),
  statement: (accountId, { page = 0, size = 20 } = {}) =>
    api.get(`/api/v1/accounts/${encodeURIComponent(accountId)}/statement?page=${page}&size=${size}`),
  freeze: (accountId) => api.post(`/api/v1/accounts/${encodeURIComponent(accountId)}/freeze`),
  unfreeze: (accountId) => api.post(`/api/v1/accounts/${encodeURIComponent(accountId)}/unfreeze`),
  close: (accountId, stepUpToken) =>
    api.post(`/api/v1/accounts/${encodeURIComponent(accountId)}/close`, undefined, { stepUpToken }),
  // Resolve a recipient handle (username or wallet number) → { name, walletNumber }.
  resolveRecipient: (handle, currency = "INR") =>
    api.get(`/api/v1/transfers/recipient?handle=${encodeURIComponent(handle)}&currency=${encodeURIComponent(currency)}`)
};

// ---------------------------------------------------------------- payments (saga)
export const payments = {
  pay: (body, idempotencyKey, stepUpToken) => api.post("/api/v1/payments", body, { idempotencyKey, stepUpToken }),
  get: (id) => api.get(`/api/v1/payments/${encodeURIComponent(id)}`),
  merchants: () => api.get("/api/v1/payments/merchants")
};

// ---------------------------------------------------------------- notifications
// The caller's own notifications (owner-scoped by token sub).
export const notificationsApi = {
  list: () => api.get("/api/v1/notifications"),
  markRead: (id) => api.patch(`/api/v1/notifications/${encodeURIComponent(id)}/read`),
  markAllRead: () => api.post("/api/v1/notifications/read-all"),
  remove: (id) => api.del(`/api/v1/notifications/${encodeURIComponent(id)}`)
};

// ---------------------------------------------------------------- admin / operations
// All ROLE_ADMIN, all via the gateway: reconciliation, the payments summary read-model, PSP
// fault control (gateway-routed to the mock PSP), and the notification ops feed + toggle.
export const admin = {
  listRuns: (size = 30) => api.get(`/api/v1/reconciliation/runs?size=${size}`),
  runNow: () => api.post("/api/v1/reconciliation/runs"),
  discrepancies: (runId) => api.get(`/api/v1/reconciliation/runs/${encodeURIComponent(runId)}/discrepancies`),
  summary: () => api.get("/api/v1/payments/summary"),
  getFault: () => api.get("/api/v1/admin/psp/fault-config"),
  setFault: (body) => api.post("/api/v1/admin/psp/fault-config", body),
  opsFeed: () => api.get("/api/v1/notifications/admin?userId=operations"),
  setDeliveryFault: (fail) => api.post(`/api/v1/notifications/admin/delivery-fault?fail=${fail ? "true" : "false"}`)
};
