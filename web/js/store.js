// A tiny observable store. State + pub/sub + session persistence, plus the JWT-reading
// helpers it needs (decode only — the server verifies). No framework: views subscribe and
// re-render on change.

const STORAGE_KEY = "dw.session";

// --- JWT payload decoding (NOT verification) — read sub/roles/exp client-side.
function b64urlDecode(input) {
  const pad = input.length % 4 ? "=".repeat(4 - (input.length % 4)) : "";
  const b64 = input.replace(/-/g, "+").replace(/_/g, "/") + pad;
  const bytes = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
  return new TextDecoder().decode(bytes);
}

function decodeJwt(token) {
  try {
    const part = String(token).split(".")[1];
    return part ? JSON.parse(b64urlDecode(part)) : null;
  } catch { return null; }
}

function isExpired(payload, skewSeconds = 0) {
  if (!payload || !payload.exp) return true;
  return Date.now() / 1000 >= payload.exp - skewSeconds;
}

function roles(payload) {
  const r = payload && payload.roles;
  return Array.isArray(r) ? r : (r ? [r] : []);
}

const state = {
  token: null,
  claims: null, // decoded JWT payload
  user: null,   // { sub, roles[], username }
  ready: false
};

const listeners = new Set();

export function getState() { return state; }
export function subscribe(fn) { listeners.add(fn); return () => listeners.delete(fn); }
function emit() { for (const fn of listeners) fn(state); }
export function setState(patch) { Object.assign(state, patch); emit(); }

export function isAuthenticated() { return !!state.token; }
export function isAdmin() { return (state.user?.roles || []).includes("ROLE_ADMIN"); }

export function setSession(token, username) {
  const claims = decodeJwt(token);
  const user = claims ? { sub: claims.sub, roles: roles(claims), username: username || claims.sub } : null;
  setState({ token, claims, user });
  try { sessionStorage.setItem(STORAGE_KEY, JSON.stringify({ token, username })); } catch { /* storage off */ }
}

export function clearSession() {
  setState({ token: null, claims: null, user: null });
  try { sessionStorage.removeItem(STORAGE_KEY); } catch { /* storage off */ }
}

// Restore a still-valid session on boot; drop it if the token is missing/expired.
export function rehydrate() {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (raw) {
      const { token, username } = JSON.parse(raw);
      const claims = decodeJwt(token);
      if (claims && !isExpired(claims)) {
        setState({ token, claims, user: { sub: claims.sub, roles: roles(claims), username } });
      } else {
        sessionStorage.removeItem(STORAGE_KEY);
      }
    }
  } catch { /* ignore */ }
  setState({ ready: true });
}
