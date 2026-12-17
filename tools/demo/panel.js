// Demo only (served by run.mjs, never deployed): a bar with one button per made-up person.
const { accounts } = window.LOTTO_DEMO;
const bar = document.createElement("div");
bar.style.cssText = "position:fixed;left:0;right:0;bottom:0;z-index:60;background:#2B2000;color:#FFEBB0;font:13px system-ui;padding:8px 12px;display:flex;gap:6px;align-items:center;flex-wrap:wrap";
bar.append("Local demo, made-up data. Sign in as:");
const wait = async (f) => { for (let i = 0; i < 100; i++) { const x = f(); if (x) return x; await new Promise((r) => setTimeout(r, 50)); } return null; };
for (const u of accounts.users) {
  const b = document.createElement("button");
  b.textContent = u.name + (u.role === "admin" ? " (admin)" : u.status === "pending" ? " (not approved)" : "");
  b.style.cssText = "border:0;border-radius:99px;padding:6px 12px;font:inherit;font-weight:600;cursor:pointer;background:#FFC83D;color:#2B2000";
  b.onclick = async () => {
    const out = document.querySelector("#signOutBtn");
    if (!document.querySelector("#authForm") && !out.hidden) out.click();
    const form = await wait(() => document.querySelector("#authForm"));
    if (!form) return;
    form.email.value = u.email; form.password.value = accounts.password; form.requestSubmit();
  };
  bar.append(b);
}
document.body.append(bar);
document.body.style.paddingBottom = "90px";
