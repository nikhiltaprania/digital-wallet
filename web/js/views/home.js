// Home (S1) — the customer's whole product in one screen, two in-page tabs (docs/15 §11.4):
//   Overview     — wallets, per-currency totals, create-wallet + money actions (F1/F2)
//   Transactions — wallet-scoped ledger statement in AG Grid (F3)
import { h, clear, formatMoney, formatWalletNumber } from "../utils.js";
import { wallets } from "../api.js";
import { openModal, toast } from "../ui.js";
import { openCreateWallet, openAddMoney, openSend, openPay, requestStepUp } from "../flows.js";
import { renderTransactions } from "./transactions.js";

export function HomeView() {
  const panel = h("div", { class: "tabpanel", role: "tabpanel", tabindex: "-1" });
  const tabOverview = tabButton("Overview", true);
  const tabTransactions = tabButton("Transactions", false);
  const tabs = h("div", { class: "tabs", role: "tablist", "aria-label": "Home sections" }, [tabOverview, tabTransactions]);

  let activeCleanup = null;

  function select(which) {
    const overview = which === "overview";
    tabOverview.setAttribute("aria-selected", String(overview));
    tabTransactions.setAttribute("aria-selected", String(!overview));
    if (activeCleanup) { try { activeCleanup(); } catch { /* ignore */ } activeCleanup = null; }
    clear(panel);
    if (overview) renderOverview(panel);
    else activeCleanup = renderTransactions(panel)?.cleanup || null;
  }

  tabOverview.addEventListener("click", () => select("overview"));
  tabTransactions.addEventListener("click", () => select("transactions"));

  const root = h("section", { class: "page" }, [
    h("div", { class: "page__header" }, [h("h1", { class: "page__title", text: "Home" })]),
    tabs,
    panel
  ]);

  select("overview");
  return { el: root, cleanup: () => { if (activeCleanup) activeCleanup(); } };
}

function tabButton(label, selected) {
  return h("button", { class: "tab", role: "tab", type: "button", "aria-selected": String(selected) }, [label]);
}

// ----------------------------------------------------------------- Overview tab
function renderOverview(panel) {
  const content = h("div", { class: "home-content" });
  const head = h("div", { class: "section-head" }, [
    h("h2", { class: "section-title", text: "Your wallets" }),
    h("button", { class: "btn btn--primary", onClick: () => openCreateWallet(load) }, ["+ New wallet"])
  ]);
  panel.append(head, content);

  async function load() {
    renderSkeleton(content);
    try {
      renderWallets(content, await wallets.list(), load);
    } catch (err) {
      renderError(content, err, load);
    }
  }
  load();
}

function renderSkeleton(container) {
  clear(container);
  const grid = h("div", { class: "wallet-grid" });
  for (let i = 0; i < 3; i++) grid.append(h("div", { class: "skeleton skeleton-card" }));
  container.append(grid);
}

function renderWallets(container, list, reload) {
  clear(container);
  if (!list || list.length === 0) {
    container.append(emptyState(reload));
    return;
  }
  container.append(totals(list));
  const grid = h("div", { class: "wallet-grid" });
  list.forEach((w) => grid.append(walletCard(w, list, reload)));
  container.append(grid);
}

// Group balances by currency; one total per currency (never a cross-currency sum).
function totals(list) {
  const byCurrency = new Map();
  for (const w of list) byCurrency.set(w.currency, (byCurrency.get(w.currency) || 0) + Number(w.balance));
  const wrap = h("div", { class: "totals" });
  const multi = byCurrency.size > 1;
  for (const [currency, sum] of byCurrency) {
    wrap.append(h("div", { class: "total" }, [
      h("div", { class: "total__label", text: multi ? `Total ${currency}` : "Total balance" }),
      h("div", { class: "total__value", text: formatMoney(sum, currency) })
    ]));
  }
  return wrap;
}

function walletCard(w, myWallets, reload) {
  const status = String(w.status).toUpperCase();
  const disabled = status !== "ACTIVE";
  return h("article", { class: "wallet-card" + (status === "CLOSED" ? " wallet-card--closed" : "") }, [
    h("div", { class: "wallet-card__top" }, [
      h("span", { class: "currency-tag", text: w.currency }),
      statusBadge(w.status)
    ]),
    h("div", { class: "wallet-card__balance", text: formatMoney(w.balance, w.currency) }),
    vpaLine(w),
    h("div", { class: "wallet-card__id mono tiny muted", text: w.walletNumber ? "No. " + formatWalletNumber(w.walletNumber) : shortId(w.accountId) }),
    h("div", { class: "wallet-card__actions" }, [
      h("button", { class: "btn btn--ghost btn--sm", disabled, onClick: () => openAddMoney(w, reload) }, ["Add money"]),
      h("button", { class: "btn btn--ghost btn--sm", disabled, onClick: () => openSend(w, myWallets, reload) }, ["Send"]),
      h("button", { class: "btn btn--ghost btn--sm", disabled, onClick: () => openPay(w, reload) }, ["Pay"])
    ]),
    lifecycleRow(w, status, reload)
  ]);
}

// The wallet's shareable UPI-style address (P2, docs/18): "alice@wallet", click to copy.
function vpaLine(w) {
  if (!w.vpa) return null;
  const btn = h("button", {
    class: "wallet-card__vpa", type: "button", title: "Copy your wallet address",
    onClick: async () => {
      try { await navigator.clipboard.writeText(w.vpa); toast("Copied " + w.vpa, { type: "success" }); }
      catch { toast("Couldn't copy", { type: "error" }); }
    }
  }, [h("span", { class: "mono", text: w.vpa }), h("span", { class: "wallet-card__vpa-copy", "aria-hidden": "true", text: "⧉" })]);
  return h("div", { class: "wallet-card__vpa-row" }, [
    h("span", { class: "tiny muted", text: "Pay me at" }), btn
  ]);
}

// Freeze / unfreeze / close — wallets are never deleted (docs/16 §A4).
function lifecycleRow(w, status, reload) {
  const row = h("div", { class: "wallet-card__lifecycle" });
  const empty = Number(w.balance) === 0;
  if (status === "ACTIVE") {
    row.append(
      h("button", { class: "link-btn", onClick: () => setFrozen(w, true, reload) }, ["Freeze"]),
      h("button", {
        class: "link-btn link-btn--danger", disabled: !empty,
        title: empty ? "" : "Balance must be zero to close",
        onClick: () => confirmClose(w, reload)
      }, ["Close"])
    );
  } else if (status === "FROZEN") {
    row.append(h("button", { class: "link-btn", onClick: () => setFrozen(w, false, reload) }, ["Unfreeze"]));
    if (empty) row.append(h("button", { class: "link-btn link-btn--danger", onClick: () => confirmClose(w, reload) }, ["Close"]));
  } else {
    row.append(h("span", { class: "muted tiny", text: "Closed" }));
  }
  return row;
}

async function setFrozen(w, frozen, reload) {
  try {
    await (frozen ? wallets.freeze(w.accountId) : wallets.unfreeze(w.accountId));
    toast(frozen ? "Wallet frozen" : "Wallet unfrozen", { type: "success" });
    reload();
  } catch (e) {
    toast(e?.detail || "Couldn't update the wallet.", { type: "error" });
  }
}

function confirmClose(w, reload) {
  openModal({
    title: "Close wallet",
    render: (close) => {
      const error = h("div", { class: "form-error", role: "alert", hidden: true });
      const confirmBtn = h("button", { class: "btn btn--danger", type: "button" }, ["Close wallet"]);
      confirmBtn.addEventListener("click", async () => {
        // Closing a wallet is high-risk and irreversible — require PIN step-up (P1, docs/18).
        const stepUp = await requestStepUp({ actionLabel: "Confirm & close" });
        if (!stepUp) return; // user cancelled the PIN prompt
        confirmBtn.disabled = true;
        try {
          await wallets.close(w.accountId, stepUp);
          toast("Wallet closed", { type: "success" });
          close();
          reload();
        } catch (e) {
          error.textContent = e?.detail || "Couldn't close the wallet."; error.hidden = false;
          confirmBtn.disabled = false;
        }
      });
      return h("div", { class: "stack" }, [
        error,
        h("p", { text: `Close your ${w.currency} wallet? This is permanent and can't be undone.` }),
        h("p", { class: "muted tiny", text: "A wallet can only be closed when its balance is zero." }),
        h("div", { class: "modal__foot" }, [
          h("button", { class: "btn btn--ghost", type: "button", onClick: close }, ["Cancel"]),
          confirmBtn
        ])
      ]);
    }
  });
}

function statusBadge(status) {
  const s = String(status || "").toUpperCase();
  const cls = s === "ACTIVE" ? "active" : s === "FROZEN" ? "frozen" : "closed";
  const label = s ? s.charAt(0) + s.slice(1).toLowerCase() : "Unknown";
  return h("span", { class: `status-badge status-badge--${cls}`, text: label });
}

function shortId(id) { return id ? id.slice(0, 8) + "…" : ""; }

function emptyState(reload) {
  return h("div", { class: "empty-state" }, [
    h("div", { class: "empty-state__icon", "aria-hidden": "true", text: "👛" }),
    h("h2", { text: "Create your first wallet" }),
    h("p", { class: "muted", text: "A wallet holds a balance in one currency. Add money and send payments once it's created." }),
    h("button", { class: "btn btn--primary mt-2", onClick: () => openCreateWallet(reload) }, ["+ New wallet"])
  ]);
}

function renderError(container, err, retry) {
  clear(container);
  container.append(h("div", { class: "error-state" }, [
    h("div", { class: "empty-state__icon", "aria-hidden": "true", text: "⚠️" }),
    h("h2", { text: "Couldn't load your wallets" }),
    h("p", { class: "muted", text: err?.detail || "Something went wrong." }),
    h("button", { class: "btn btn--ghost mt-2", onClick: retry }, ["Try again"])
  ]));
}
