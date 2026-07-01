// Admin (S2) — the operations console (docs/15 §11.5). One screen: a lean dashboard band
// (system health, KPI cards, alerts strip, one trend chart) + two tabs (Reconciliation,
// Controls). Every widget is justified; no vanity metrics.
import { h, clear, formatMoney, formatDateTime } from "../utils.js";
import { admin } from "../api.js";
import { toast, createDataGrid, barChart } from "../ui.js";
import { field } from "../flows.js";

const PSP_MODES = ["NORMAL", "DECLINE", "TIMEOUT", "LATENCY", "ERROR_500"];

export function AdminView() {
  const dashboard = h("div", { class: "admin-dash" });
  const tabRecon = tabBtn("Reconciliation", true);
  const tabControls = tabBtn("Controls", false);
  const tabsBar = h("div", { class: "tabs", role: "tablist", "aria-label": "Operations" }, [tabRecon, tabControls]);
  const panel = h("div", { class: "tabpanel", role: "tabpanel", tabindex: "-1" });
  const refreshBtn = h("button", { class: "btn btn--ghost btn--sm", onClick: () => load() }, ["↻ Refresh"]);

  const root = h("section", { class: "page" }, [
    h("div", { class: "page__header" }, [h("h1", { class: "page__title", text: "Admin" }), refreshBtn]),
    dashboard, tabsBar, panel
  ]);

  let data = { runs: [], summary: null, psp: null, ops: [], health: [] };
  let activeCleanup = null;
  let activeTab = "recon";

  function selectTab(which) {
    activeTab = which;
    const recon = which === "recon";
    tabRecon.setAttribute("aria-selected", String(recon));
    tabControls.setAttribute("aria-selected", String(!recon));
    if (activeCleanup) { try { activeCleanup(); } catch { /* ignore */ } activeCleanup = null; }
    clear(panel);
    if (recon) activeCleanup = renderReconTab(panel, data, load)?.cleanup || null;
    else renderControlsTab(panel, data, load);
  }
  tabRecon.addEventListener("click", () => selectTab("recon"));
  tabControls.addEventListener("click", () => selectTab("controls"));

  async function load() {
    renderDashSkeleton(dashboard);
    const [runsR, sumR, pspR, opsR] = await Promise.allSettled([
      admin.listRuns(30), admin.summary(), admin.getFault(), admin.opsFeed()
    ]);
    data = {
      runs: val(runsR, []),
      summary: val(sumR, null),
      psp: val(pspR, null),
      ops: val(opsR, []),
      health: [
        { name: "Reconciliation", up: runsR.status === "fulfilled" },
        { name: "Payments", up: sumR.status === "fulfilled" },
        { name: "PSP", up: pspR.status === "fulfilled" },
        { name: "Notifications", up: opsR.status === "fulfilled" }
      ]
    };
    renderDashboard(dashboard, data);
    selectTab(activeTab);
  }

  load();
  return { el: root, cleanup: () => { if (activeCleanup) activeCleanup(); } };
}

const val = (r, d) => (r.status === "fulfilled" ? (r.value ?? d) : d);
const tabBtn = (label, sel) => h("button", { class: "tab", role: "tab", type: "button", "aria-selected": String(sel) }, [label]);

// --------------------------------------------------------------------- dashboard
function renderDashSkeleton(container) {
  clear(container);
  const row = h("div", { class: "kpi-row" });
  for (let i = 0; i < 3; i++) row.append(h("div", { class: "skeleton skeleton-card" }));
  container.append(row);
}

function renderDashboard(container, data) {
  clear(container);
  container.append(healthBar(data.health), kpiRow(data), alertsStrip(buildAlerts(data)), trendCard(data.runs));
}

function healthBar(health) {
  const wrap = h("div", { class: "health-bar" }, [h("span", { class: "muted tiny", text: "System health" })]);
  health.forEach((s) => wrap.append(h("span", { class: "health-pill health-pill--" + (s.up ? "up" : "down") }, [
    h("span", { class: "dot", "aria-hidden": "true" }), s.name
  ])));
  return wrap;
}

function kpiRow(data) {
  return h("div", { class: "kpi-row" }, [reconKpi(data.runs), paymentsKpi(data.summary), backlogKpi(data.summary)]);
}

function reconKpi(runs) {
  const latest = runs[0];
  if (!latest) return kpiCard("Reconciliation", [h("div", { class: "muted", text: "No runs yet." })]);
  const value = h("div", { class: "kpi__value" }, [
    String(latest.discrepancyCount),
    trendBadge(latest.discrepancyCount, runs[1]?.discrepancyCount, true)
  ]);
  return kpiCard("Discrepancies (latest run)", [value, h("div", { class: "kpi__sub muted tiny", text: settlementText(latest) })],
    latest.discrepancyCount > 0 ? "danger" : "ok");
}

function paymentsKpi(summary) {
  if (!summary) return kpiCard("Payments", [h("div", { class: "muted", text: "Unavailable." })]);
  const three = h("div", { class: "kpi-three" }, [
    miniStat("Completed", summary.completed, "ok"),
    miniStat("Compensated", summary.compensated, summary.compensated > 0 ? "warn" : "muted"),
    miniStat("Failed", summary.failed, summary.failed > 0 ? "danger" : "muted")
  ]);
  return kpiCard("Payments (all time)", [three]);
}

function backlogKpi(summary) {
  if (!summary) return kpiCard("Event backlog", [h("div", { class: "muted", text: "Unavailable." })]);
  return kpiCard("Event backlog", [
    h("div", { class: "kpi__value", text: String(summary.outboxPending) }),
    h("div", { class: "kpi__sub muted tiny", text: summary.outboxPending > 0 ? "events pending publish" : "outbox drained" })
  ], summary.outboxPending > 0 ? "warn" : "ok");
}

function kpiCard(title, body, tone) {
  return h("div", { class: "kpi-card" + (tone ? " kpi-card--" + tone : "") }, [
    h("div", { class: "kpi__title", text: title }),
    ...body
  ]);
}
function miniStat(label, value, tone) {
  return h("div", { class: "mini-stat" }, [
    h("div", { class: "mini-stat__value tone-" + tone, text: String(value) }),
    h("div", { class: "mini-stat__label muted tiny", text: label })
  ]);
}
function trendBadge(curr, prev, upIsBad) {
  if (prev == null || curr === prev) return null;
  const up = curr > prev;
  const tone = up === !!upIsBad ? "danger" : "success";
  return h("span", { class: "trend trend--" + tone, text: (up ? "▲" : "▼") + Math.abs(curr - prev) });
}
function settlementText(run) {
  if (run.settlementBalance == null || run.expectedSettlement == null) return `${run.sagasChecked} sagas, ${run.chargesChecked} charges checked`;
  const match = Number(run.settlementBalance) === Number(run.expectedSettlement);
  return match ? "Settlement balanced ✓" : `Settlement off: ${run.settlementBalance} vs ${run.expectedSettlement}`;
}

function buildAlerts(data) {
  const alerts = [];
  const latest = data.runs[0];
  if (latest && latest.discrepancyCount > 0) alerts.push({ sev: "warn", text: `${latest.discrepancyCount} reconciliation discrepanc${latest.discrepancyCount === 1 ? "y" : "ies"} in the latest run` });
  data.health.filter((s) => !s.up).forEach((s) => alerts.push({ sev: "danger", text: `${s.name} is unreachable` }));
  if (data.psp && data.psp.mode && data.psp.mode !== "NORMAL") alerts.push({ sev: "warn", text: `PSP fault injection active: ${data.psp.mode}` });
  if (data.summary && data.summary.outboxPending > 0) alerts.push({ sev: "warn", text: `${data.summary.outboxPending} event(s) pending in the outbox` });
  const failed = (data.ops || []).filter((n) => n.status === "FAILED").length;
  if (failed) alerts.push({ sev: "warn", text: `${failed} notification deliver${failed === 1 ? "y is" : "ies are"} failing` });
  if (alerts.length === 0) alerts.push({ sev: "ok", text: "All clear — no operational alerts." });
  return alerts;
}
function alertsStrip(alerts) {
  return h("div", { class: "alerts" }, alerts.map((a) =>
    h("div", { class: "alert alert--" + a.sev }, [h("span", { class: "alert__dot", "aria-hidden": "true" }), a.text])));
}

function trendCard(runs) {
  const card = h("div", { class: "card trend-card" }, [h("div", { class: "section-title-sm", text: "Reconciliation discrepancies (recent runs)" })]);
  if (runs.length < 2) {
    card.append(h("p", { class: "muted tiny", text: "Run reconciliation a few times to see a trend." }));
    return card;
  }
  const chrono = runs.slice(0, 20).reverse();
  card.append(barChart(chrono.map((r) => r.discrepancyCount)));
  card.append(h("p", { class: "muted tiny", text: `Oldest → newest, last ${chrono.length} runs.` }));
  return card;
}

// ------------------------------------------------------------ Reconciliation tab
function renderReconTab(panel, data, reload) {
  const runBtn = h("button", { class: "btn btn--primary" }, ["Run reconciliation now"]);
  runBtn.addEventListener("click", async () => {
    runBtn.disabled = true; runBtn.textContent = "Running…";
    try {
      const r = await admin.runNow();
      toast(`Reconciliation complete: ${r.discrepancyCount} discrepanc${r.discrepancyCount === 1 ? "y" : "ies"}`, { type: r.discrepancyCount ? "info" : "success" });
      reload();
    } catch (e) {
      toast(e?.detail || "Reconciliation failed", { type: "error" });
      runBtn.disabled = false; runBtn.textContent = "Run reconciliation now";
    }
  });

  const gridHost = h("div", { class: "tx-host" });
  const drill = h("div", { class: "drill" });
  panel.append(h("div", { class: "section-head" }, [h("h2", { class: "section-title", text: "Reconciliation runs" }), runBtn]), gridHost, drill);

  let gridHandle = null;
  if (!data.runs.length) {
    gridHost.append(emptyState("No runs yet", "Run reconciliation to check the books."));
  } else {
    createDataGrid(gridHost, {
      columnDefs: runColumns(),
      rowData: data.runs,
      onRowClicked: (row) => showDiscrepancies(drill, row.runId)
    }).then((handle) => { gridHandle = handle; });
    drill.append(h("p", { class: "muted tiny", text: "Select a run to view its discrepancies." }));
  }

  return { cleanup: () => { if (gridHandle) gridHandle.destroy(); } };
}

function runColumns() {
  return [
    { headerName: "Started", field: "startedAt", valueFormatter: (p) => formatDateTime(p.value), sort: "desc", minWidth: 160 },
    { headerName: "Status", field: "status", minWidth: 110 },
    { headerName: "Discrepancies", field: "discrepancyCount", type: "rightAligned", minWidth: 120, cellClass: (p) => (p.value > 0 ? "amt-debit" : "amt-credit") },
    { headerName: "Sagas", field: "sagasChecked", type: "rightAligned", minWidth: 90 },
    { headerName: "Charges", field: "chargesChecked", type: "rightAligned", minWidth: 90 },
    { headerName: "Settlement", valueGetter: (p) => settlementText(p.data), minWidth: 160 }
  ];
}

async function showDiscrepancies(host, runId) {
  clear(host);
  host.append(h("div", { class: "skeleton skeleton-card" }));
  try {
    const list = await admin.discrepancies(runId);
    clear(host);
    host.append(h("h3", { class: "section-title-sm", text: "Discrepancies" }));
    if (!list.length) {
      host.append(h("div", { class: "empty-state" }, [h("p", { class: "muted", text: "No discrepancies in this run — the books agree. 🎉" })]));
      return;
    }
    const wrap = h("div", { class: "disc-list" });
    list.forEach((d) => wrap.append(discCard(d)));
    host.append(wrap);
  } catch (e) {
    clear(host);
    host.append(h("p", { class: "muted", text: e?.detail || "Couldn't load discrepancies." }));
  }
}

function discCard(d) {
  const refs = [d.sagaId ? "saga " + shortId(d.sagaId) : null, d.chargeId ? "charge " + d.chargeId : null].filter(Boolean).join(" · ");
  return h("div", { class: "disc-card" }, [
    h("div", { class: "disc-card__top" }, [
      h("span", { class: "badge badge--" + severityTone(d.severity), text: d.type }),
      h("span", { class: "tiny muted", text: formatDateTime(d.detectedAt) })
    ]),
    d.detail ? h("div", { class: "tiny", text: d.detail }) : null,
    refs ? h("div", { class: "tiny muted mono", text: refs }) : null
  ]);
}
function severityTone(sev) {
  const s = String(sev || "").toUpperCase();
  return s.includes("CRITICAL") || s.includes("HIGH") ? "danger" : "warn";
}

// ------------------------------------------------------------------- Controls tab
function renderControlsTab(panel, data, reload) {
  const psp = data.psp || { mode: "NORMAL", latencyMs: 0, failureRate: 1.0 };

  const modeSel = h("select", { class: "select" }, PSP_MODES.map((m) => h("option", { value: m, text: m, selected: m === psp.mode })));
  const latency = h("input", { class: "input", type: "number", min: "0", step: "100", value: String(psp.latencyMs ?? 0) });
  const rate = h("input", { class: "input", type: "number", min: "0", max: "1", step: "0.1", value: String(psp.failureRate ?? 1) });
  const applyBtn = h("button", { class: "btn btn--primary", type: "submit" }, ["Apply"]);
  const pspForm = h("form", { class: "stack" }, [
    field("Fault mode", modeSel),
    field("Latency (ms)", latency),
    field("Failure rate (0–1)", rate),
    h("div", { class: "drawer__foot" }, [applyBtn])
  ]);
  pspForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    applyBtn.disabled = true;
    try {
      await admin.setFault({ mode: modeSel.value, latencyMs: Number(latency.value) || 0, failureRate: Number(rate.value) });
      toast(`PSP set to ${modeSel.value}`, { type: "success" });
      reload();
    } catch (err) {
      toast(err?.detail || "Couldn't update the PSP.", { type: "error" });
      applyBtn.disabled = false;
    }
  });

  const setDelivery = async (fail) => {
    try {
      await admin.setDeliveryFault(fail);
      toast(fail ? "Notification delivery set to FAIL" : "Notification delivery restored", { type: fail ? "info" : "success" });
      setTimeout(reload, 500);
    } catch (e) {
      toast(e?.detail || "Couldn't toggle delivery.", { type: "error" });
    }
  };
  const deliveryControls = h("div", { class: "row" }, [
    h("button", { class: "btn btn--ghost", onClick: () => setDelivery(true) }, ["Simulate failure"]),
    h("button", { class: "btn btn--ghost", onClick: () => setDelivery(false) }, ["Restore delivery"])
  ]);

  const ops = data.ops || [];
  const opsList = h("div", { class: "notif-list card" });
  if (!ops.length) opsList.append(h("div", { class: "notif-empty muted", text: "No operations notifications." }));
  else ops.slice(0, 20).forEach((n) => opsList.append(opsItem(n)));

  panel.append(
    h("div", { class: "controls-grid" }, [
      cardSection("Payment provider (mock PSP)", "Inject faults to demonstrate resilience & compensation.", pspForm),
      cardSection("Notification delivery", "Force outbound delivery to fail, then restore to watch it retry.", deliveryControls)
    ]),
    cardSection("Operations feed", "Reconciliation alerts and notification delivery status.", opsList)
  );
}

function cardSection(title, sub, content) {
  return h("div", { class: "card" }, [
    h("div", { class: "section-title-sm", text: title }),
    sub ? h("p", { class: "muted tiny", text: sub }) : null,
    h("div", { class: "mt-2" }, [content])
  ]);
}
function opsItem(n) {
  return h("div", { class: "notif-item" }, [
    h("div", { class: "notif-item__icon", "aria-hidden": "true", text: n.status === "FAILED" ? "⚠️" : "•" }),
    h("div", { class: "notif-item__body" }, [
      h("div", { class: "notif-item__title", text: n.title || n.type }),
      n.message ? h("div", { class: "notif-item__msg muted", text: n.message }) : null,
      h("div", { class: "notif-item__time", text: `${n.status} · ${formatDateTime(n.createdAt)}` })
    ])
  ]);
}

// ----------------------------------------------------------------------- helpers
function shortId(id) { return id ? String(id).slice(0, 8) + "…" : ""; }
function emptyState(title, sub) {
  return h("div", { class: "empty-state" }, [
    h("div", { class: "empty-state__icon", "aria-hidden": "true", text: "🧮" }),
    h("h2", { text: title }),
    h("p", { class: "muted", text: sub })
  ]);
}
