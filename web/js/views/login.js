// Login / Register screen (S-L). Sign in with credentials, or create a new wallet-owner
// account (R1). One card, two modes — registration is not a separate page.
import { h, clear } from "../utils.js";
import { login, register } from "../api.js";
import { navigate } from "../router.js";
import { isAdmin } from "../store.js";

const DEMO = [
  { username: "alice", label: "Alice · user" },
  { username: "bob", label: "Bob · user" },
  { username: "admin", label: "Admin · ops" }
];

export function LoginView() {
  const card = h("form", { class: "login-card", novalidate: true });
  let mode = "signin"; // "signin" | "register"

  function renderForm() {
    clear(card);
    const isRegister = mode === "register";

    const errorBox = h("div", { class: "form-error", role: "alert", hidden: true });
    const userInput = h("input", { class: "input", id: "username", name: "username", type: "text", autocomplete: "username", required: true, autofocus: true });
    const passInput = h("input", { class: "input", id: "password", name: "password", type: "password", autocomplete: isRegister ? "new-password" : "current-password", required: true });
    const submit = h("button", { class: "btn btn--primary btn--block", type: "submit" }, [isRegister ? "Create account" : "Sign in"]);

    const setError = (m) => { errorBox.textContent = m || ""; errorBox.hidden = !m; };
    const setLoading = (on) => {
      submit.disabled = on; userInput.disabled = on; passInput.disabled = on;
      submit.textContent = on ? (isRegister ? "Creating…" : "Signing in…") : (isRegister ? "Create account" : "Sign in");
    };

    card.onsubmit = async (e) => {
      e.preventDefault();
      setError("");
      const u = userInput.value.trim();
      const p = passInput.value;
      if (!u || !p) { setError("Enter a username and password."); return; }
      if (isRegister && u.length < 3) { setError("Username must be at least 3 characters."); return; }
      if (isRegister && p.length < 6) { setError("Password must be at least 6 characters."); return; }
      setLoading(true);
      try {
        if (isRegister) {
          await register(u, p);
          navigate("/"); // new accounts are ROLE_USER
        } else {
          await login(u, p);
          navigate(isAdmin() ? "/admin" : "/");
        }
      } catch (err) {
        if (!isRegister && err.status === 401) setError("Invalid username or password.");
        else if (isRegister && err.status === 409) setError("That username is already taken.");
        else setError(err.detail || (isRegister ? "Couldn't create the account." : "Sign in failed."));
        setLoading(false);
      }
    };

    const toggle = h("button", {
      type: "button", class: "link-btn",
      onClick: () => { mode = isRegister ? "signin" : "register"; renderForm(); }
    }, [isRegister ? "Already have an account? Sign in" : "New here? Create an account"]);

    card.append(
      h("div", { class: "login-head" }, [
        h("span", { class: "brand-mark brand-mark--lg", "aria-hidden": "true", text: "◈" }),
        h("h1", { class: "login-title", text: isRegister ? "Create account" : "Wallet" }),
        h("p", { class: "login-sub muted", text: isRegister ? "Open your digital wallet account" : "Sign in to your digital wallet" })
      ]),
      errorBox,
      field("Username", userInput),
      field("Password", passInput),
      submit,
      h("div", { class: "login-foot" }, [toggle]),
      isRegister ? null : demoChips(userInput, passInput)
    );
    userInput.focus();
  }

  renderForm();
  return { el: h("div", { class: "login-screen" }, [card]) };
}

function demoChips(userInput, passInput) {
  return h("div", { class: "login-demo" }, [
    h("p", { class: "muted tiny", text: "Demo identities (password: password)" }),
    h("div", { class: "demo-chips" }, DEMO.map((d) =>
      h("button", {
        type: "button", class: "chip",
        onClick: () => { userInput.value = d.username; passInput.value = "password"; passInput.focus(); }
      }, [d.label])))
  ]);
}

function field(label, input) {
  return h("label", { class: "field" }, [h("span", { class: "field__label", text: label }), input]);
}
