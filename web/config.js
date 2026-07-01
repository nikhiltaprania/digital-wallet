// Per-environment configuration. Default: SAME-ORIGIN — the SPA is served by the gateway,
// so the browser calls the gateway (/api/v1/**) and login (/auth/**) on its own origin
// (http://localhost:8080). No separate frontend port, no CORS (docs/16).
//
// To instead run the frontend from a separate static server (e.g. python -m http.server),
// set absolute origins here, e.g.:
//   gatewayBase: "http://localhost:8080", authBase: "http://localhost:8080"
window.APP_CONFIG = {
  gatewayBase: "",
  authBase: "",
  requestTimeoutMs: 12000
};
