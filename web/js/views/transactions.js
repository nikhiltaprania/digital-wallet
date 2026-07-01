// Transactions tab (docs/15 §11.4 / F3, humanized in R5). A wallet-scoped ledger statement
// shown in plain language — a friendly type ("Top-up", "Sent", "Payment", "Refund"), the
// reference, a signed amount — with the full transaction id kept for traceability (hover to
// see it, click the Ref cell to copy). Desktop = AG Grid; mobile = a readable card list.
//
// Scope note: the statement endpoint paginates by page/size only, so we load the most recent
// batch (size=200) into AG Grid and let it sort/filter/paginate client-side; a caption shows
// if more exist.
import { h, clear, formatMoney, formatDateTime, formatWalletNumber } from "../utils.js";
import { wallets } from "../api.js";
import { createDataGrid, toast } from "../ui.js";

const FETCH_SIZE = 200;
const isMobile = () => window.matchMedia("(max-width: 640px)").matches;

export function renderTransactions(container) {
  clear(container);
  const wrap = h("div", { class: "stack" });
  container.append(wrap);

  let gridHandle = null;
  let current = null; // { accountId, host, caption }
  const mql = window.matchMedia("(max-width: 640px)");
  const onViewportChange = () => { if (current) loadStatement(current.accountId, current.host, current.caption); };
  mql.addEventListener?.("change", onViewportChange);

  function destroyGrid() { if (gridHandle) { gridHandle.destroy(); gridHandle = null; } }

  async function loadWallets() {
    clear(wrap);
    wrap.append(h("div", { class: "skeleton skeleton-card" }));
    try {
      const list = await wallets.list();
      if (!list || list.length === 0) {
        clear(wrap);
        wrap.append(emptyState("No wallets yet", "Create a wallet on the Overview tab to see its transactions."));
        return;
      }
      renderPicker(list);
    } catch (err) {
      clear(wrap);
      wrap.append(errorState(err, loadWallets));
    }
  }

  function renderPicker(list) {
    clear(wrap);
    const select = h("select", { class: "select" },
      list.map((w) => h("option", { value: w.accountId, text: `${formatWalletNumber(w.walletNumber) || shortId(w.accountId)} · ${formatMoney(w.balance, w.currency)}` })));
    const search = h("input", { class: "input tx-search", type: "search", placeholder: "Search…", "aria-label": "Search transactions" });
    const caption = h("div", { class: "muted tiny" });
    const host = h("div", { class: "tx-host" });

    select.addEventListener("change", () => loadStatement(select.value, host, caption));
    search.addEventListener("input", () => gridHandle?.setQuickFilter(search.value));

    const toolbar = h("div", { class: "tx-toolbar" }, [
      h("label", { class: "field" }, [h("span", { class: "field__label", text: "Wallet" }), select]),
      isMobile() ? null : h("label", { class: "field" }, [h("span", { class: "field__label", text: "Search" }), search])
    ]);

    wrap.append(toolbar, caption, host);
    loadStatement(select.value, host, caption);
  }

  async function loadStatement(accountId, host, caption) {
    current = { accountId, host, caption };
    destroyGrid();
    clear(host);
    caption.textContent = "";
    host.append(h("div", { class: "skeleton skeleton-card" }));
    try {
      const page = await wallets.statement(accountId, { page: 0, size: FETCH_SIZE });
      const rows = page.content || [];
      clear(host);
      if (rows.length === 0) {
        host.append(emptyState("No transactions yet", "Add money or send a transfer to see activity here."));
        return;
      }
      caption.textContent = page.totalElements > rows.length
        ? `Showing the most recent ${rows.length} of ${page.totalElements} entries.`
        : `${page.totalElements} entr${page.totalElements === 1 ? "y" : "ies"}.`;
      if (isMobile()) {
        host.append(renderCardList(rows));
      } else {
        gridHandle = await createDataGrid(host, {
          columnDefs: columnDefs(),
          rowData: rows,
          onCellClicked: (colId, data) => { if (colId === "ref") copyRef(data.transactionId); }
        });
      }
    } catch (err) {
      clear(host);
      host.append(errorState(err, () => loadStatement(accountId, host, caption)));
    }
  }

  loadWallets();

  return {
    cleanup: () => {
      destroyGrid();
      mql.removeEventListener?.("change", onViewportChange);
    }
  };
}

function columnDefs() {
  return [
    { headerName: "Date", field: "createdAt", valueFormatter: (p) => formatDateTime(p.value), sort: "desc", minWidth: 160 },
    { headerName: "Type", colId: "label", valueGetter: (p) => txLabel(p.data), tooltipValueGetter: (p) => p.data?.counterpartyVpa || null, minWidth: 160 },
    { headerName: "Description", field: "reference", valueFormatter: (p) => p.value || "—", minWidth: 160 },
    {
      headerName: "Amount", type: "rightAligned", minWidth: 130,
      valueGetter: (p) => (p.data.direction === "DEBIT" ? -1 : 1) * Number(p.data.amount),
      valueFormatter: (p) => signedMoney(p.data),
      cellClass: (p) => (p.data.direction === "CREDIT" ? "amt-credit" : "amt-debit")
    },
    {
      headerName: "Ref", colId: "ref", field: "transactionId", minWidth: 110,
      valueFormatter: (p) => shortId(p.value),
      tooltipValueGetter: (p) => `${p.value} — click to copy`,
      cellClass: "mono ref-cell"
    }
  ];
}

// Friendly, counterparty-aware label (B3): "Sent to Bob" / "Received from Alice".
function txLabel(e) {
  const credit = e.direction === "CREDIT";
  const who = e.counterpartyName;
  switch (e.type) {
    case "DEPOSIT": return "Top-up";
    case "TRANSFER": return who ? (credit ? `Received from ${who}` : `Sent to ${who}`) : (credit ? "Received" : "Sent");
    case "WITHDRAWAL": return credit ? "Refund" : "Payment";
    case "REVERSAL": return credit ? "Refund" : "Reversal";
    default: return credit ? "Credit" : "Debit";
  }
}

function renderCardList(rows) {
  const list = h("div", { class: "tx-list" });
  rows.forEach((e) => {
    list.append(h("div", { class: "tx-card" }, [
      h("div", { class: "tx-card__main" }, [
        h("div", { class: "tx-card__type", text: txLabel(e) }),
        e.counterpartyVpa ? h("div", { class: "tiny muted mono", text: e.counterpartyVpa }) : null,
        e.reference ? h("div", { class: "tiny muted", text: e.reference }) : null,
        h("div", { class: "tiny muted", text: formatDateTime(e.createdAt) })
      ]),
      h("div", { class: e.direction === "CREDIT" ? "amt-credit" : "amt-debit", text: signedMoney(e) })
    ]));
  });
  return list;
}

function copyRef(id) {
  if (!id) return;
  navigator.clipboard?.writeText(String(id))
    .then(() => toast("Reference copied", { type: "success" }))
    .catch(() => { /* clipboard blocked — ignore */ });
}

function signedMoney(entry) {
  const sign = entry.direction === "DEBIT" ? "−" : "+";
  return sign + formatMoney(entry.amount, entry.currency);
}

function shortId(id) { return id ? String(id).slice(0, 8) + "…" : ""; }

function emptyState(title, sub) {
  return h("div", { class: "empty-state" }, [
    h("div", { class: "empty-state__icon", "aria-hidden": "true", text: "🧾" }),
    h("h2", { text: title }),
    h("p", { class: "muted", text: sub })
  ]);
}

function errorState(err, retry) {
  return h("div", { class: "error-state" }, [
    h("div", { class: "empty-state__icon", "aria-hidden": "true", text: "⚠️" }),
    h("h2", { text: "Couldn't load transactions" }),
    h("p", { class: "muted", text: err?.detail || "Something went wrong." }),
    h("button", { class: "btn btn--ghost mt-2", onClick: retry }, ["Try again"])
  ]);
}
