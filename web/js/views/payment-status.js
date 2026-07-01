// Payment status (S3): the saga outcome shown as a reassuring lifecycle, not a table row.
// Used two ways: (1) a drawer opened right after Pay (preloaded saga), and (2) a deep-link
// route #/payments/{id} that fetches + polls until terminal. Both reuse renderPaymentStatus.
import { h, clear, formatMoney } from "../utils.js";
import { openDrawer, renderStepper } from "../ui.js";
import { payments } from "../api.js";

const TERMINAL = new Set(["COMPLETED", "COMPENSATED", "FAILED"]);

function outcome(state) {
  switch (state) {
    case "COMPLETED": return { cls: "success", icon: "✓", title: "Payment completed" };
    case "COMPENSATED": return { cls: "returned", icon: "↩", title: "Payment didn’t go through" };
    case "FAILED": return { cls: "failed", icon: "✕", title: "Payment failed" };
    default: return { cls: "pending", icon: null, title: "Processing payment…" };
  }
}

function subline(saga) {
  const amt = formatMoney(saga.amount, saga.currency);
  const to = saga.merchantName ? ` to ${saga.merchantName}` : "";
  switch (saga.state) {
    case "COMPLETED": return `You paid ${amt}${to}.`;
    case "COMPENSATED": return `Your ${amt} payment${to} didn’t go through — your money was returned.`;
    case "FAILED": return saga.failureReason || "The payment could not be completed.";
    default: return `Paying ${saga.merchantName || "the merchant"}…`;
  }
}

// Shared renderer (drawer body and route page both call this).
export function renderPaymentStatus(container, saga, { actions } = {}) {
  clear(container);
  const o = outcome(saga.state);
  const banner = h("div", { class: `outcome outcome--${o.cls}` }, [
    h("span", { class: "outcome__icon", "aria-hidden": "true" }, [o.icon || h("span", { class: "spinner" })]),
    h("div", {}, [
      h("div", { class: "outcome__title", text: o.title }),
      h("div", { class: "outcome__sub", text: subline(saga) })
    ])
  ]);

  const details = h("div", { class: "kv-list" }, [
    kv("Amount", formatMoney(saga.amount, saga.currency)),
    saga.merchantName ? kv("Merchant", `${saga.merchantName} · ${saga.merchantIdentifier || ""}`) : null,
    kv("Payment id", saga.paymentId),
    saga.chargeId ? kv("Charge id", saga.chargeId) : null,
    saga.debitTransactionId ? kv("Debit transaction", saga.debitTransactionId) : null
  ]);

  container.append(banner, renderStepper(saga.state), details);
  if (actions) container.append(actions(saga));
}

function kv(k, v) {
  return h("div", { class: "kv" }, [h("span", { class: "kv__k", text: k }), h("span", { class: "kv__v", text: String(v) })]);
}

// (1) Drawer right after Pay — saga already known from the POST response.
export function showPaymentStatusDrawer(saga, { onDone } = {}) {
  openDrawer({
    title: "Payment",
    onClose: onDone,
    render: (close) => {
      const body = h("div", { class: "stack" });
      renderPaymentStatus(body, saga, {
        actions: () => h("div", { class: "drawer__foot" }, [
          h("button", { class: "btn btn--primary", type: "button", onClick: close }, ["Done"])
        ])
      });
      return body;
    }
  });
}

// (2) Deep-link route #/payments/:id — fetch and poll until terminal.
export function PaymentStatusView({ params }) {
  const content = h("div", { class: "card" }, [h("div", { class: "skeleton skeleton-card" })]);
  const el = h("section", { class: "page" }, [
    h("a", { href: "#/", class: "back-link", text: "← Back to Home" }),
    h("h1", { class: "page__title", text: "Payment" }),
    content
  ]);

  let timer = null;
  let stopped = false;

  async function poll() {
    try {
      const saga = await payments.get(params.id);
      if (stopped) return;
      renderPaymentStatus(content, saga, {
        actions: () => h("div", { class: "row mt-4" }, [h("a", { href: "#/", class: "btn btn--ghost", text: "Done" })])
      });
      if (!TERMINAL.has(saga.state)) timer = setTimeout(poll, 1200);
    } catch (err) {
      if (stopped) return;
      clear(content);
      content.append(h("div", { class: "error-state" }, [
        h("h2", { text: "Couldn’t load this payment" }),
        h("p", { class: "muted", text: err?.detail || "It may not exist, or the server is unreachable." }),
        h("a", { href: "#/", class: "btn btn--ghost mt-2", text: "Back to Home" })
      ]));
    }
  }

  poll();
  return { el, cleanup: () => { stopped = true; if (timer) clearTimeout(timer); } };
}
