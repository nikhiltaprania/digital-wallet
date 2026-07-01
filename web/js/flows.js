// The money flows: create-wallet, add-money (deposit), send (wallet-to-wallet transfer),
// pay (merchant payment saga), and the PIN step-up prompt — plus the small form building
// blocks they share. Each flow opens a modal/drawer, validates input, calls the API, and
// reports success/failure. No money leaves without a PIN step-up.
import {
  h, clear, formatMoney, toMinorUnits, formatWalletNumber, newIdempotencyKey,
  getRecentRecipients, addRecentRecipient
} from "./utils.js";
import { openDrawer, openModal, toast } from "./ui.js";
import { wallets, payments, pinStatus, setPin, verifyPin } from "./api.js";
import { showPaymentStatusDrawer } from "./views/payment-status.js";

// ---------------------------------------------------------------- shared form pieces
export function field(label, input, hint) {
  return h("label", { class: "field" }, [
    h("span", { class: "field__label", text: label }),
    input,
    hint ? h("span", { class: "muted tiny", text: hint }) : null
  ]);
}

export function shortId(id) { return id ? id.slice(0, 8) + "…" : ""; }

// The source-wallet summary shown at the top of a money drawer (currency, id, balance).
export function walletContext(w, label = "From wallet") {
  return h("div", { class: "drawer-context" }, [
    h("span", { class: "currency-tag", text: w.currency }),
    h("div", {}, [
      h("div", { class: "tiny muted", text: label }),
      h("div", { class: "mono tiny", text: shortId(w.accountId) })
    ]),
    h("div", { class: "drawer-context__bal", text: formatMoney(w.balance, w.currency) })
  ]);
}

// A review-summary row (To / From / Reference …) used by the pay and send review steps.
function reviewRow(label, value, sub) {
  return h("div", { class: "review-row" }, [
    h("span", { class: "review-row__label muted", text: label }),
    h("span", { class: "review-row__value" }, [value, sub ? h("span", { class: "review-row__sub mono tiny muted", text: " · " + sub }) : null])
  ]);
}

// ---------------------------------------------------------------- PIN step-up
// Before a sensitive money action (transfer / payment / wallet close), the user confirms
// their 6-digit transaction PIN. This separates AUTHENTICATION (the login session) from
// TRANSACTION AUTHORIZATION (approving THIS movement). Resolves with a short-lived step-up
// token, or null if the user cancels (the caller should then abort the action).
export function requestStepUp({ actionLabel = "Confirm" } = {}) {
  return new Promise((resolve) => {
    let settled = false;
    const finish = (value) => { if (!settled) { settled = true; resolve(value); } };

    openModal({
      title: "Confirm with your PIN",
      onClose: () => finish(null), // closed via Esc / backdrop / ✕ without confirming
      render: (closeModal) => {
        const body = h("div", { class: "stack" });
        body.append(h("div", { class: "skeleton skeleton-line" }));

        // Decide create-vs-enter based on whether a PIN exists yet.
        pinStatus()
          .then((s) => renderForm(!!s.pinSet))
          .catch(() => renderError("Couldn't reach the server. Try again."));

        function renderError(msg) {
          clear(body);
          body.append(
            h("p", { class: "form-error", text: msg }),
            h("div", { class: "drawer__foot" }, [
              h("button", { class: "btn btn--ghost", type: "button", onClick: () => closeModal() }, ["Close"])
            ])
          );
        }

        function renderForm(hasPin) {
          clear(body);
          const error = h("div", { class: "form-error", role: "alert", hidden: true });
          const setError = (m) => { error.textContent = m || ""; error.hidden = !m; };

          const pin = pinInput("Transaction PIN");
          const confirm = hasPin ? null : pinInput("Confirm PIN");
          const submit = h("button", { class: "btn btn--primary", type: "submit" }, [actionLabel]);
          const cancel = h("button", { class: "btn btn--ghost", type: "button", onClick: () => closeModal() }, ["Cancel"]);

          const intro = hasPin
            ? "Enter your 6-digit transaction PIN to authorize this action."
            : "Set a 6-digit transaction PIN. You'll use it to authorize money movement.";

          const form = h("form", { class: "stack" }, [
            h("p", { class: "muted tiny", text: intro }),
            field("PIN", pin),
            confirm ? field("Confirm PIN", confirm) : null,
            error,
            h("div", { class: "drawer__foot" }, [cancel, submit])
          ]);

          form.addEventListener("submit", async (e) => {
            e.preventDefault();
            setError("");
            const value = pin.value.trim();
            if (!/^\d{6}$/.test(value)) { setError("Your PIN must be exactly 6 digits."); pin.focus(); return; }
            if (confirm && confirm.value.trim() !== value) { setError("The two PINs don't match."); confirm.focus(); return; }

            submit.disabled = true; cancel.disabled = true; submit.textContent = "Confirming…";
            try {
              if (!hasPin) await setPin(value);     // first-time: create it, then verify
              const token = await verifyPin(value); // → short-lived step-up token
              finish(token);   // settle BEFORE closing (close's onClose would otherwise finish(null) first)
              closeModal();
            } catch (err) {
              // 422 = incorrect PIN (distinct from a 401 session error, which logs out).
              setError(err?.status === 422 ? "Incorrect PIN. Please try again." : (err?.detail || "Couldn't verify your PIN."));
              pin.value = ""; if (confirm) confirm.value = "";
              submit.disabled = false; cancel.disabled = false; submit.textContent = actionLabel;
              pin.focus();
            }
          });

          body.append(form);
          pin.focus();
        }

        return body;
      }
    });
  });
}

function pinInput(label) {
  return h("input", {
    class: "input pin-input", type: "password", inputmode: "numeric", autocomplete: "off",
    maxlength: "6", pattern: "\\d{6}", placeholder: "••••••", "aria-label": label, spellcheck: "false"
  });
}

// ---------------------------------------------------------------- create wallet
// The platform is single-currency INR (R4), so there's no currency picker.
const WALLET_CURRENCY = "INR";

export function openCreateWallet(onCreated) {
  openModal({
    title: "New wallet",
    render: (close) => {
      const error = h("div", { class: "form-error", role: "alert", hidden: true });
      const cancel = h("button", { class: "btn btn--ghost", type: "button", onClick: close }, ["Cancel"]);
      const submit = h("button", { class: "btn btn--primary", type: "submit" }, ["Create wallet"]);

      const setLoading = (on) => {
        submit.disabled = on; cancel.disabled = on;
        submit.textContent = on ? "Creating…" : "Create wallet";
      };
      const setError = (m) => { error.textContent = m || ""; error.hidden = !m; };

      const form = h("form", { class: "stack" }, [
        error,
        h("div", { class: "field" }, [
          h("span", { class: "field__label", text: "Currency" }),
          h("div", { class: "currency-fixed" }, [
            h("span", { class: "currency-tag", text: WALLET_CURRENCY }),
            h("span", { class: "muted tiny", text: "Indian Rupee" })
          ])
        ]),
        h("p", { class: "muted tiny", text: "All wallets are held in INR." }),
        h("div", { class: "modal__foot" }, [cancel, submit])
      ]);

      form.addEventListener("submit", async (e) => {
        e.preventDefault();
        setError(""); setLoading(true);
        try {
          const w = await wallets.create(WALLET_CURRENCY);
          toast(`${w.currency} wallet created`, { type: "success" });
          close();
          onCreated?.();
        } catch (err) {
          setError(err?.detail || "Couldn't create the wallet.");
          setLoading(false);
        }
      });

      return form;
    }
  });
}

// ---------------------------------------------------------------- add money (deposit)
// Credits the wallet from the system funding account. Currency is fixed to the wallet.
export function openAddMoney(wallet, onDone) {
  openDrawer({
    title: "Add money",
    render: (close) => {
      let idemKey = newIdempotencyKey();
      const freshKey = () => { idemKey = newIdempotencyKey(); }; // edited intent → new key (avoid 409 replay)

      const error = h("div", { class: "form-error", role: "alert", hidden: true });
      const amount = h("input", { class: "input", type: "number", min: "0.01", step: "0.01", inputmode: "decimal", placeholder: "0.00", autofocus: true });
      const reference = h("input", { class: "input", type: "text", maxlength: "140", placeholder: "e.g. salary top-up" });
      amount.addEventListener("input", freshKey);
      reference.addEventListener("input", freshKey);

      const cancel = h("button", { class: "btn btn--ghost", type: "button", onClick: close }, ["Cancel"]);
      const submit = h("button", { class: "btn btn--primary", type: "submit" }, ["Add money"]);
      const setLoading = (on) => { [amount, reference, submit, cancel].forEach((x) => (x.disabled = on)); submit.textContent = on ? "Adding…" : "Add money"; };
      const setError = (m) => { error.textContent = m || ""; error.hidden = !m; };

      const form = h("form", { class: "stack" }, [
        walletContext(wallet),
        error,
        field(`Amount (${wallet.currency})`, amount),
        field("Reference (optional)", reference),
        h("div", { class: "drawer__foot" }, [cancel, submit])
      ]);

      form.addEventListener("submit", async (e) => {
        e.preventDefault();
        setError("");
        const minor = toMinorUnits(amount.value);
        if (!Number.isFinite(minor) || minor <= 0) { setError("Enter an amount greater than zero."); return; }
        setLoading(true);
        try {
          await wallets.deposit(
            wallet.accountId,
            { amount: minor, currency: wallet.currency, reference: reference.value.trim() || "Top-up" },
            idemKey
          );
          toast(`Added ${formatMoney(minor, wallet.currency)}`, { type: "success" });
          close();
          onDone?.();
        } catch (err) {
          setError(err?.detail || "Couldn't add money.");
          setLoading(false);
        }
      });

      return form;
    }
  });
}

// ---------------------------------------------------------------- send (transfer)
// A realistic recipient flow: enter a handle (username or wallet number) → it's looked up
// LIVE and the recipient's name is shown → review → confirm. Recent recipients + your own
// wallets are one-tap picks. No UUIDs, and you always see WHO before money leaves.
export function openSend(source, myWallets, onDone) {
  openDrawer({
    title: "Send money",
    render: (close) => {
      const root = h("div", { class: "stack" });
      const idemKey = newIdempotencyKey();
      const draft = { handle: "", recipient: null, amount: 0, reference: "" };

      showForm();
      return root;

      // step 1: form
      function showForm() {
        clear(root);
        const error = h("div", { class: "form-error", role: "alert", hidden: true });
        const setError = (m) => { error.textContent = m || ""; error.hidden = !m; };

        const handle = h("input", { class: "input", type: "text", placeholder: "Address, username, or wallet number", autocomplete: "off", spellcheck: "false", value: draft.handle, autofocus: true });
        const status = h("div", { class: "recipient-status tiny", hidden: true });
        const amount = h("input", { class: "input", type: "number", min: "0.01", step: "0.01", inputmode: "decimal", placeholder: "0.00", value: draft.amount ? (draft.amount / 100).toString() : "" });
        const reference = h("input", { class: "input", type: "text", maxlength: "140", placeholder: "e.g. rent", value: draft.reference });
        const cancel = h("button", { class: "btn btn--ghost", type: "button", onClick: close }, ["Cancel"]);
        const cont = h("button", { class: "btn btn--primary", type: "submit", disabled: !draft.recipient }, ["Continue"]);

        // Live recipient lookup (debounced).
        let timer = null;
        const setStatus = (cls, text) => { status.className = "recipient-status tiny " + cls; status.textContent = text; status.hidden = !text; };
        const lookup = async (value) => {
          draft.recipient = null;
          cont.disabled = true;
          const v = value.trim();
          if (!v) { setStatus("", ""); return; }
          if (source.walletNumber && v === source.walletNumber) { setStatus("recipient-bad", "That's this wallet — choose a different recipient."); return; }
          setStatus("muted", "Checking…");
          try {
            const r = await wallets.resolveRecipient(v, source.currency);
            if (handle.value.trim() !== v) return; // stale
            draft.recipient = { ...r, handle: v };
            setStatus("recipient-ok", `✓ ${r.name || "Wallet"} · ${r.vpa || formatWalletNumber(r.walletNumber)}`);
            cont.disabled = false;
          } catch (err) {
            if (handle.value.trim() !== v) return;
            setStatus("recipient-bad", err.status === 404 ? "No wallet found for that handle." : "Couldn't check the recipient.");
          }
        };
        handle.addEventListener("input", () => { clearTimeout(timer); draft.handle = handle.value; timer = setTimeout(() => lookup(handle.value), 350); });

        const picks = recipientPicks(source, myWallets, (picked) => { handle.value = picked; draft.handle = picked; lookup(picked); });

        const form = h("form", { class: "stack" }, [
          walletContext(source),
          error,
          field("To", handle, "A wallet address (e.g. bob@wallet), a username, or a wallet number."),
          status,
          picks,
          field(`Amount (${source.currency})`, amount),
          field("Reference (optional)", reference),
          h("div", { class: "drawer__foot" }, [cancel, cont])
        ]);
        form.addEventListener("submit", (e) => {
          e.preventDefault();
          setError("");
          if (!draft.recipient) { setError("Enter a valid recipient."); return; }
          const minor = toMinorUnits(amount.value);
          if (!Number.isFinite(minor) || minor <= 0) { setError("Enter an amount greater than zero."); return; }
          if (minor > Number(source.balance)) { setError("Amount exceeds the wallet balance."); return; }
          draft.amount = minor;
          draft.reference = reference.value.trim();
          showReview();
        });
        root.append(form);
        if (draft.handle) lookup(draft.handle);
      }

      // step 2: review
      function showReview() {
        clear(root);
        const r = draft.recipient;
        const error = h("div", { class: "form-error", role: "alert", hidden: true });
        const back = h("button", { class: "btn btn--ghost", type: "button" }, ["Back"]);
        const confirm = h("button", { class: "btn btn--primary", type: "button" }, ["Confirm & send"]);
        back.addEventListener("click", showForm);
        confirm.addEventListener("click", async () => {
          // Second factor: confirm the transaction PIN before money leaves the wallet (P1).
          const stepUp = await requestStepUp({ actionLabel: "Confirm & send" });
          if (!stepUp) return; // user cancelled the PIN prompt
          confirm.disabled = true; back.disabled = true; confirm.textContent = "Sending…";
          try {
            await wallets.transfer(
              { sourceAccountId: source.accountId, recipient: r.handle, amount: draft.amount, currency: source.currency, reference: draft.reference || "Transfer" },
              idemKey,
              stepUp
            );
            addRecentRecipient(r.handle, r.name);
            toast(`Sent ${formatMoney(draft.amount, source.currency)} to ${r.name || r.handle}`, { type: "success" });
            close();
            onDone?.();
          } catch (err) {
            error.textContent = err?.detail || "Couldn't send the transfer."; error.hidden = false;
            confirm.disabled = false; back.disabled = false; confirm.textContent = "Confirm & send";
          }
        });

        root.append(h("div", { class: "stack" }, [
          h("p", { class: "muted tiny", text: "Review and confirm" }),
          h("div", { class: "review-amount", text: formatMoney(draft.amount, source.currency) }),
          h("div", { class: "review-list" }, [
            reviewRow("To", `${r.name || r.handle}`, r.vpa || formatWalletNumber(r.walletNumber)),
            reviewRow("From", `${source.currency} wallet`, formatWalletNumber(source.walletNumber)),
            draft.reference ? reviewRow("Reference", draft.reference, "") : null
          ]),
          error,
          h("div", { class: "drawer__foot" }, [back, confirm])
        ]));
      }
    }
  });
}

function recipientPicks(source, myWallets, onPick) {
  const recents = getRecentRecipients();
  const own = (myWallets || []).filter((w) => w.accountId !== source.accountId && w.currency === source.currency && w.walletNumber);
  if (!recents.length && !own.length) return null;
  const wrap = h("div", { class: "stack picks" });
  if (recents.length) {
    wrap.append(h("div", { class: "tiny muted", text: "Recent" }),
      h("div", { class: "dest-chips" }, recents.map((r) => h("button", { type: "button", class: "chip", onClick: () => onPick(r.handle) }, [r.name || r.handle]))));
  }
  if (own.length) {
    wrap.append(h("div", { class: "tiny muted", text: "Your wallets" }),
      h("div", { class: "dest-chips" }, own.map((w) => h("button", { type: "button", class: "chip", onClick: () => onPick(w.walletNumber) }, [formatWalletNumber(w.walletNumber)]))));
  }
  return wrap;
}

// ---------------------------------------------------------------- pay a merchant
// A payment is made TO a validated MERCHANT (not free text): pick a merchant → review →
// confirm → the saga runs and the status view shows the outcome. Distinct from a transfer
// (User→User); a payment is User→Merchant, authorized via the PSP.
export function openPay(wallet, onDone) {
  openDrawer({
    title: "Pay a merchant",
    render: (close) => {
      const root = h("div", { class: "stack" });
      const idemKey = newIdempotencyKey();
      const draft = { merchant: null, amount: 0, reference: "" };

      // Load the merchant directory, then build the form.
      root.append(h("div", { class: "skeleton skeleton-card" }));
      payments.merchants()
        .then((list) => showForm(list || []))
        .catch(() => { clear(root); root.append(errorBox("Couldn't load merchants. Is the platform running?")); });
      return root;

      function showForm(merchants) {
        clear(root);
        const error = h("div", { class: "form-error", role: "alert", hidden: true });
        const select = h("select", { class: "select" }, [
          h("option", { value: "", text: "Select a merchant…" }),
          ...merchants.map((m) => h("option", { value: m.identifier, text: `${m.name} · ${m.category}` }))
        ]);
        if (draft.merchant) select.value = draft.merchant.identifier;
        const info = h("div", { class: "merchant-info tiny muted", hidden: true });
        const amount = h("input", { class: "input", type: "number", min: "0.01", step: "0.01", inputmode: "decimal", placeholder: "0.00", value: draft.amount ? (draft.amount / 100).toString() : "" });
        const reference = h("input", { class: "input", type: "text", maxlength: "140", placeholder: "e.g. order #1001", value: draft.reference });
        const cancel = h("button", { class: "btn btn--ghost", type: "button", onClick: close }, ["Cancel"]);
        const cont = h("button", { class: "btn btn--primary", type: "submit", disabled: !draft.merchant }, ["Continue"]);

        const byId = new Map(merchants.map((m) => [m.identifier, m]));
        select.addEventListener("change", () => {
          draft.merchant = byId.get(select.value) || null;
          cont.disabled = !draft.merchant;
          if (draft.merchant) { info.textContent = `Paying ${draft.merchant.name} (${draft.merchant.identifier})`; info.hidden = false; }
          else info.hidden = true;
        });

        const form = h("form", { class: "stack" }, [
          walletContext(wallet),
          error,
          field("Merchant", select),
          info,
          field(`Amount (${wallet.currency})`, amount),
          field("Note (optional)", reference),
          h("p", { class: "muted tiny", text: "Pays the merchant via the payment provider. If it can’t be completed, your money is automatically returned." }),
          h("div", { class: "drawer__foot" }, [cancel, cont])
        ]);
        form.addEventListener("submit", (e) => {
          e.preventDefault();
          error.hidden = true;
          if (!draft.merchant) { error.textContent = "Select a merchant."; error.hidden = false; return; }
          const minor = toMinorUnits(amount.value);
          if (!Number.isFinite(minor) || minor <= 0) { error.textContent = "Enter an amount greater than zero."; error.hidden = false; return; }
          if (minor > Number(wallet.balance)) { error.textContent = "Amount exceeds the wallet balance."; error.hidden = false; return; }
          draft.amount = minor;
          draft.reference = reference.value.trim();
          showReview();
        });
        root.append(form);
      }

      function showReview() {
        clear(root);
        const m = draft.merchant;
        const error = h("div", { class: "form-error", role: "alert", hidden: true });
        const back = h("button", { class: "btn btn--ghost", type: "button", onClick: () => payments.merchants().then((l) => showForm(l || [])) }, ["Back"]);
        const confirm = h("button", { class: "btn btn--primary", type: "button" }, ["Confirm & pay"]);
        confirm.addEventListener("click", async () => {
          // Second factor: confirm the transaction PIN before the payment saga runs (P1).
          const stepUp = await requestStepUp({ actionLabel: "Confirm & pay" });
          if (!stepUp) return; // user cancelled the PIN prompt
          confirm.disabled = true; back.disabled = true; confirm.textContent = "Processing…";
          try {
            const saga = await payments.pay(
              { walletId: wallet.accountId, merchant: m.identifier, amount: draft.amount, currency: wallet.currency, reference: draft.reference },
              idemKey,
              stepUp
            );
            close();
            showPaymentStatusDrawer(saga, { onDone });
          } catch (err) {
            error.textContent = err?.detail || "Couldn’t start the payment."; error.hidden = false;
            confirm.disabled = false; back.disabled = false; confirm.textContent = "Confirm & pay";
          }
        });

        root.append(h("div", { class: "stack" }, [
          h("p", { class: "muted tiny", text: "Review and confirm" }),
          h("div", { class: "review-amount", text: formatMoney(draft.amount, wallet.currency) }),
          h("div", { class: "review-list" }, [
            reviewRow("To", m.name, m.identifier),
            reviewRow("Category", m.category || "—", ""),
            draft.reference ? reviewRow("Note", draft.reference, "") : null
          ]),
          error,
          h("div", { class: "drawer__foot" }, [back, confirm])
        ]));
      }
    }
  });
}

function errorBox(msg) {
  return h("div", { class: "error-state" }, [h("p", { class: "muted", text: msg })]);
}
