// Reads the injected window.APP_CONFIG (from config.js) with safe defaults, so the same
// bundle runs locally and on a server by swapping config.js only.
const injected = (typeof window !== "undefined" && window.APP_CONFIG) || {};

// `??` (not `||`) so an empty string ("" = same origin) is honored, not replaced.
export const CONFIG = {
  gatewayBase: injected.gatewayBase ?? "http://localhost:8080",
  authBase: injected.authBase ?? "http://localhost:9000",
  requestTimeoutMs: injected.requestTimeoutMs || 12000
};
