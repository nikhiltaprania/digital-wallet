// Hash router with route guards and focus management (docs/15 §6.2). Hash routing needs
// zero server config and never 404s on refresh/deep-link of a static deploy.
import { getState, isAuthenticated, isAdmin } from "./store.js";
import { announce } from "./utils.js";

let routes = [];
let notFound = null;
let outlet = null;
let currentCleanup = null;

export function defineRoutes(config) {
  routes = config.routes;
  notFound = config.notFound;
  outlet = config.outlet;
}

function parseHash() {
  const raw = location.hash.replace(/^#/, "") || "/";
  return raw.split("?")[0];
}

function matchPath(pattern, path) {
  const pp = pattern.split("/").filter(Boolean);
  const ap = path.split("/").filter(Boolean);
  if (pp.length !== ap.length) return null;
  const params = {};
  for (let i = 0; i < pp.length; i++) {
    if (pp[i].startsWith(":")) params[pp[i].slice(1)] = decodeURIComponent(ap[i]);
    else if (pp[i] !== ap[i]) return null;
  }
  return params;
}

function match(path) {
  for (const r of routes) {
    const params = matchPath(r.path, path);
    if (params) return { route: r, params };
  }
  return null;
}

export function navigate(path) {
  if (location.hash !== "#" + path) location.hash = path;
  else render();
}

function hasAnyRole(roles) {
  const mine = getState().user?.roles || [];
  return roles.some((r) => mine.includes(r));
}

async function render() {
  const path = parseHash();
  let m = match(path);
  if (!m && notFound) m = { route: { view: notFound, public: true, chrome: false }, params: {} };
  if (!m) return;
  const { route, params } = m;

  // Guards
  if (!route.public && !isAuthenticated()) return navigate("/login");
  if (route.path === "/login" && isAuthenticated()) return navigate(isAdmin() ? "/admin" : "/");
  if (route.roles && !hasAnyRole(route.roles)) return navigate("/");

  if (currentCleanup) { try { currentCleanup(); } catch { /* ignore */ } currentCleanup = null; }

  const result = await route.view({ params, navigate });
  const el = result.el || result;
  currentCleanup = result.cleanup || null;
  outlet(el, route);

  // Reflect the route in the document title and announce it to assistive tech.
  document.title = route.title ? `${route.title} · Wallet` : "Wallet";
  announce(route.title || "");

  // Move focus to the main region (or the autofocus field) for keyboard/AT users.
  const focusEl = document.getElementById("main") || el.querySelector?.("[autofocus]");
  focusEl?.focus?.();
}

export function startRouter() {
  window.addEventListener("hashchange", render);
  render();
}
