// Bootstrap: restore session, wire 401 handling + proactive session expiry, define routes,
// start the router.
import { rehydrate, subscribe, getState, clearSession } from "./store.js";
import { defineRoutes, startRouter, navigate } from "./router.js";
import { setUnauthorizedHandler } from "./api.js";
import { renderShell, toast } from "./ui.js";
import { mount, h } from "./utils.js";
import { LoginView } from "./views/login.js";
import { HomeView } from "./views/home.js";
import { AdminView } from "./views/admin.js";
import { PaymentStatusView } from "./views/payment-status.js";

// Mount a view into #app — bare for chrome:false routes (login), inside the shell otherwise.
function outlet(el, route) {
  const app = document.getElementById("app");
  mount(app, route.chrome === false ? el : renderShell(el));
}

rehydrate();
setUnauthorizedHandler(() => navigate("/login"));

defineRoutes({
  outlet,
  routes: [
    { path: "/login", view: LoginView, public: true, chrome: false, title: "Sign in" },
    { path: "/", view: HomeView, roles: ["ROLE_USER", "ROLE_ADMIN"], title: "Home" },
    { path: "/payments/:id", view: PaymentStatusView, roles: ["ROLE_USER", "ROLE_ADMIN"], title: "Payment" },
    { path: "/admin", view: AdminView, roles: ["ROLE_ADMIN"], title: "Admin" }
  ],
  notFound: () => ({ el: notFound() })
});

startRouter();

// --- Proactive session expiry (docs/15 §6.4): warn before, sign out at exp. The API client
// also handles 401s, but this covers an idle tab whose token quietly expires.
const WARN_BEFORE_MS = 60000;
let expiryTimer = null;
let warnTimer = null;
let lastToken = null;

function scheduleExpiry() {
  clearTimeout(expiryTimer);
  clearTimeout(warnTimer);
  const exp = getState().claims?.exp;
  if (!exp) return;
  const ms = exp * 1000 - Date.now();
  if (ms <= 0) { onExpire(); return; }
  if (ms > WARN_BEFORE_MS) warnTimer = setTimeout(() => toast("Your session expires soon.", { type: "info" }), ms - WARN_BEFORE_MS);
  expiryTimer = setTimeout(onExpire, Math.min(ms, 2147483647));
}

function onExpire() {
  if (!getState().token) return;
  clearSession();
  navigate("/login");
  toast("Your session expired. Please sign in again.", { type: "info" });
}

lastToken = getState().token;
scheduleExpiry();
subscribe((s) => { if (s.token !== lastToken) { lastToken = s.token; scheduleExpiry(); } });

function notFound() {
  return h("div", { class: "login-screen" }, [
    h("div", { class: "login-card text-center" }, [
      h("h1", { class: "login-title", text: "Page not found" }),
      h("p", { class: "muted", text: "That route doesn't exist." }),
      h("a", { href: "#/", class: "btn btn--ghost mt-4" }, ["Go home"])
    ])
  ]);
}
