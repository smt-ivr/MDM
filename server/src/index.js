import { Hub } from "./hub.js";
import { landingPage } from "./landing.js";
import adminHtml from "./admin.html";
import { smtPass } from "./smt-pass.js";

export { Hub };

const BASE = "/mdm";
const MAX_APK = 100 * 1024 * 1024;

function esc(s) {
  return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers },
  });
}

function html(body) {
  return new Response(body, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "x-frame-options": "DENY",
      "referrer-policy": "strict-origin-when-cross-origin",
    },
  });
}

function hub(env) {
  return env.HUB.get(env.HUB.idFromName("main"));
}

async function hmac(key, text) {
  const k = await crypto.subtle.importKey("raw", new TextEncoder().encode(key), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const s = await crypto.subtle.sign("HMAC", k, new TextEncoder().encode(text));
  return [...new Uint8Array(s)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function sha256Hex(buf) {
  const d = await crypto.subtle.digest("SHA-256", buf);
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function safeEqual(a, b) {
  a = String(a);
  b = String(b);
  if (a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

function b64urlBytes(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  return Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
}

/**
 * Checks a GitHub Actions OIDC token: signed by GitHub, made for this worker, and coming from a push or manual run
 * on the main branch of smt-ivr/mdm. No shared secret is needed in GitHub.
 */
async function verifyGithub(req) {
  const tok = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
  const parts = tok.split(".");
  if (parts.length !== 3) return false;
  try {
    const header = JSON.parse(new TextDecoder().decode(b64urlBytes(parts[0])));
    const claims = JSON.parse(new TextDecoder().decode(b64urlBytes(parts[1])));
    if (header.alg !== "RS256") return false;
    const jwks = await (await fetch("https://token.actions.githubusercontent.com/.well-known/jwks", { cf: { cacheTtl: 3600 } })).json();
    const jwk = (jwks.keys || []).find((k) => k.kid === header.kid);
    if (!jwk) return false;
    const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
    const ok = await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5", key, b64urlBytes(parts[2]), new TextEncoder().encode(parts[0] + "." + parts[1])
    );
    if (!ok) return false;
    const now = Date.now() / 1000;
    return (
      claims.iss === "https://token.actions.githubusercontent.com" &&
      claims.aud === "smt-mdm" &&
      claims.exp > now &&
      String(claims.repository).toLowerCase() === "smt-ivr/mdm" &&
      claims.ref === "refs/heads/main" &&
      ["push", "workflow_dispatch"].includes(claims.event_name)
    );
  } catch {
    return false;
  }
}

async function ciAllowed(req, env) {
  const s = req.headers.get("x-ci-secret");
  if (s) return !!env.CI_SECRET && safeEqual(s, env.CI_SECRET);
  return verifyGithub(req);
}

async function makeSession(env, acctId) {
  const exp = Date.now() + 30 * 24 * 3600 * 1000;
  const payload = exp + "." + acctId;
  return payload + "." + (await hmac(env.SESSION_KEY, "acct." + payload));
}

/** The logged-in account, or null. Verifies the signed cookie and loads the account. */
async function currentAccount(req, env, h) {
  const m = (req.headers.get("cookie") || "").match(/(?:^|;\s*)mdm_s=([0-9]+)\.([0-9a-f]{8,16})\.([0-9a-f]{64})/);
  if (!m) return null;
  if (Number(m[1]) < Date.now()) return null;
  if (!safeEqual(m[3], await hmac(env.SESSION_KEY, "acct." + m[1] + "." + m[2]))) return null;
  const a = await h.account(m[2]);
  if (!a || a.disabled) return null;
  return { id: a.id, role: a.role, name: a.name, email: a.email };
}

const COOKIE_SET = (val) => `mdm_s=${val}; Path=/mdm; Max-Age=2592000; HttpOnly; Secure; SameSite=Lax`;
const COOKIE_CLEAR = "mdm_s=; Path=/mdm; Max-Age=0; HttpOnly; Secure; SameSite=Lax";

const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)));
function randSalt() {
  return b64(crypto.getRandomValues(new Uint8Array(16)));
}
async function pbkdf2(password, salt) {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt: new TextEncoder().encode(salt), iterations: 100000 }, key, 256
  );
  return b64(bits);
}
async function hashPassword(password) {
  const salt = randSalt();
  return { hash: await pbkdf2(password, salt), salt };
}
const normEmail = (e) => String(e || "").trim().toLowerCase();

/** Verifies a Google ID token and returns the verified email, or null. */
async function verifyGoogle(credential, clientId) {
  if (!credential || !clientId) return null;
  const pass = await smtPass(credential, "mdm", clientId);
  if (pass) return normEmail(pass.email);
  try {
    const res = await fetch("https://oauth2.googleapis.com/tokeninfo?id_token=" + encodeURIComponent(credential));
    if (!res.ok) return null;
    const g = await res.json();
    if (!g.email || g.aud !== clientId || String(g.email_verified) !== "true" || Number(g.exp) * 1000 < Date.now()) return null;
    return normEmail(g.email);
  } catch {
    return null;
  }
}

/** Sends an email via Resend using the stored config. */
async function sendEmail(cfg, to, subject, html) {
  if (cfg.email_enabled !== "1" || !cfg.resend_api_key || !cfg.mail_from) return { error: "email_off" };
  const res = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: { Authorization: `Bearer ${cfg.resend_api_key}`, "content-type": "application/json" },
    body: JSON.stringify({ from: cfg.mail_from, to: [to], subject, html }),
  });
  if (!res.ok) return { error: "send_failed", detail: (await res.text()).slice(0, 200) };
  return { ok: true };
}

async function serveApk(env, key, filename) {
  const obj = await env.FILES.get(key);
  if (!obj) return new Response("לא נמצא", { status: 404 });
  return new Response(obj.body, {
    headers: {
      "content-type": "application/vnd.android.package-archive",
      "content-length": String(obj.size),
      "content-disposition": `attachment; filename="${filename}"`,
      "cache-control": "no-store",
    },
  });
}

// Content types for the admin SPA's static files (stored in R2 under admin/).
const ASSET_TYPES = {
  html: "text/html; charset=utf-8",
  js: "text/javascript; charset=utf-8",
  mjs: "text/javascript; charset=utf-8",
  css: "text/css; charset=utf-8",
  json: "application/json; charset=utf-8",
  svg: "image/svg+xml",
  png: "image/png",
  ico: "image/x-icon",
  woff2: "font/woff2",
  map: "application/json",
};

async function serveAsset(env, key) {
  const obj = await env.FILES.get(key);
  if (!obj) return new Response("Not found", { status: 404 });
  const ext = key.slice(key.lastIndexOf(".") + 1).toLowerCase();
  const type = ASSET_TYPES[ext] || "application/octet-stream";
  // The HTML shell must stay fresh (it points at the module graph); hashed-free
  // JS/CSS gets a short cache. All are safe to revalidate.
  const cache = ext === "html" ? "no-cache" : "public, max-age=300";
  return new Response(obj.body, { headers: { "content-type": type, "cache-control": cache } });
}

async function body(req) {
  try {
    return await req.json();
  } catch {
    return {};
  }
}

const smtPage = `<!doctype html><html lang="he" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><meta name="robots" content="noindex"><title>כניסה</title><body style="display:grid;place-items:center;min-height:90vh;font-family:system-ui">נכנסים…<script>
(async function () {
  function post(u, b) { return fetch(u, { method: "POST", headers: { "content-type": "application/json" }, credentials: "same-origin", body: JSON.stringify(b) }); }
  try {
    var r = await (await post("/my/api/pass", { to: "mdm" })).json();
    if (r.pass) await post("/mdm/api/admin/auth/google", { credential: r.pass });
  } catch (e) {}
  location.replace("/mdm/admin/");
})();
</script></body></html>`;

export default {
  async fetch(req, env, ctx) {
    const url = new URL(req.url);
    let path = url.pathname;
    if (!path.startsWith(BASE)) return new Response("Not found", { status: 404 });
    path = path.slice(BASE.length) || "/";
    const ip = req.headers.get("cf-connecting-ip") || "";
    const h = hub(env);
    const method = req.method;

    // ----- public pages and files -----
    if (path === "/" && method === "GET") {
      const rel = await h.latestRelease();
      const cfg = await h.getConfig();
      const code = (url.searchParams.get("a") || "").trim();
      const acc = code ? await h.accountByEnroll(code) : null;
      return html(landingPage(rel, cfg, acc ? acc.enroll_code : null));
    }
    // The admin panel: the new SPA (static files in R2 under admin/). A bare /admin
    // redirects to /admin/ so the SPA's relative asset URLs resolve correctly.
    if (path === "/admin" && method === "GET") return Response.redirect(url.origin + BASE + "/admin/", 302);
    // כניסה מהאזור האישי של SMT: מחליפים אישור חתום בחיבור רגיל, וממשיכים לפאנל
    if (path === "/smt" && method === "GET") return html(smtPage);
    if (path === "/admin-legacy" && method === "GET") return html(adminHtml);
    if (path.startsWith("/admin/") && method === "GET") {
      let key = "admin/" + path.slice("/admin/".length);
      if (key.endsWith("/")) key += "index.html";
      return serveAsset(env, key);
    }
    if (path === "/app.apk" && method === "GET") {
      const rel = await h.latestRelease();
      if (!rel) return new Response("עדיין אין גרסה של האפליקציה", { status: 404 });
      return serveApk(env, `apk/${rel.version_code}.apk`, `smt-mdm-${rel.version_name || rel.version_code}.apk`);
    }
    let m = path.match(/^\/apk\/(\d+)\.apk$/);
    if (m && method === "GET") {
      const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      if (auth) await h.updateDownloaded(req.headers.get("x-device-id"), auth, Number(m[1]));
      return serveApk(env, `apk/${m[1]}.apk`, `smt-mdm-${m[1]}.apk`);
    }

    // ----- device API -----
    if (path === "/logo.png" && method === "GET") {
      const obj = await env.FILES.get("branding/logo.png");
      if (!obj) return new Response("", { status: 404 });
      return new Response(obj.body, { headers: { "content-type": "image/png", "cache-control": "public, max-age=3600" } });
    }
    // Public branding + enrollment info, used by the app and the landing page.
    if (path === "/api/brand" && method === "GET") {
      const cfg = await h.getConfig();
      return json({
        brand_name: cfg.brand_name, brand_dev: cfg.brand_dev,
        contact_phone: cfg.contact_phone, contact_email: cfg.contact_email,
        logo: "/mdm/logo.png",
      });
    }
    if (path === "/api/device/register" && method === "POST") {
      return json(await h.register(await body(req), ip));
    }
    if (path === "/api/device/ws" && method === "GET") {
      return h.fetch(req);
    }
    // A device (its user) sends a message/inquiry to whoever manages it.
    if (path === "/api/device/message" && method === "POST") {
      const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      const dev = await h.authDevice(req.headers.get("x-device-id"), auth);
      if (!dev) return json({ error: "unauthorized" }, 401);
      // The manager can turn off inquiries from the device.
      try { if (JSON.parse(dev.policy || "{}").allow_contact === false) return json({ error: "disabled" }, 403); } catch {}
      const b = await body(req);
      if (!b.text || String(b.text).trim().length < 2) return json({ error: "empty" }, 400);
      const added = await h.addMessage({ account_id: dev.account_id, device_id: dev.id, from_name: dev.name, from_contact: b.contact, text: b.text });
      // Email the manager(s) about the new inquiry.
      ctx.waitUntil((async () => {
        try {
          const cfg = await h.getConfig();
          if (cfg.email_enabled !== "1") return;
          const emails = await h.notifyEmails(dev.account_id);
          const html = `<div style="font-family:system-ui;direction:rtl"><h3>פנייה חדשה ממכשיר</h3>
            <p><b>${esc(dev.name)}</b></p><p style="white-space:pre-wrap">${esc(b.text)}</p>
            ${b.contact ? `<p>ליצירת קשר: ${esc(b.contact)}</p>` : ""}
            <p><a href="${esc(cfg.site_url)}/admin">פתח בממשק הניהול</a></p></div>`;
          for (const to of emails) await sendEmail(cfg, to, "פנייה חדשה ממכשיר - " + cfg.brand_name, html);
        } catch (e) {}
      })());
      return json(added);
    }
    // A device fetches its support-chat thread (its own messages + manager replies).
    if (path === "/api/device/thread" && method === "GET") {
      const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      const dev = await h.authDevice(req.headers.get("x-device-id"), auth);
      if (!dev) return json({ error: "unauthorized" }, 401);
      const after = parseInt(url.searchParams.get("after") || "0", 10) || 0;
      return json(await h.deviceThread(dev, after));
    }
    if (path === "/api/device/icons" && method === "POST") {
      const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      const dev = await h.authDevice(req.headers.get("x-device-id"), auth);
      if (!dev) return json({ error: "unauthorized" }, 401);
      const b = await body(req);
      const icons = b && typeof b.icons === "object" ? b.icons : {};
      const ok = await h.devicePkgs(dev.id, Object.keys(icons));
      const saved = [];
      for (const pkg of ok) {
        try {
          const bin = Uint8Array.from(atob(String(icons[pkg])), (c) => c.charCodeAt(0));
          if (bin.length < 50 || bin.length > 40000 || bin[0] !== 0x89 || bin[1] !== 0x50) continue; // PNG only
          await env.FILES.put("icons/" + pkg + ".png", bin, { httpMetadata: { contentType: "image/png" } });
          saved.push(pkg);
        } catch {
          // skip a bad icon
        }
      }
      await h.iconsSaved(saved);
      return json({ ok: true, saved: saved.length });
    }
    m = path.match(/^\/icon\/([A-Za-z0-9._]+)\.png$/);
    if (m && method === "GET") {
      const obj = await env.FILES.get("icons/" + m[1] + ".png");
      if (!obj) return new Response("", { status: 404, headers: { "cache-control": "max-age=600" } });
      return new Response(obj.body, { headers: { "content-type": "image/png", "cache-control": "public, max-age=86400" } });
    }
    if (path === "/api/device/sync" && method === "POST") {
      const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      const res = await h.sync(req.headers.get("x-device-id"), auth, await body(req), ip);
      return json(res, res.status === "unknown" ? 401 : 200);
    }
    m = path.match(/^\/lib\/([0-9a-f]{32})\.apk$/);
    if (m && method === "GET") {
      // Library files go only to enrolled devices (or the admin).
      const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      const dev = await h.authDevice(req.headers.get("x-device-id"), auth);
      if (!dev && !(await isAdmin(req, env))) return new Response("Forbidden", { status: 403 });
      return serveApk(env, `lib/${m[1]}.apk`, `${m[1]}.apk`);
    }

    // ----- build upload from GitHub Actions -----
    if (path === "/api/ci/keystore" && method === "POST") {
      // The signing key stays in Cloudflare; the build fetches it so every version is signed the same way.
      if (!(await ciAllowed(req, env))) return json({ error: "forbidden" }, 403);
      const obj = await env.FILES.get("keys/release.jks");
      if (!obj) return json({ error: "no keystore" }, 500);
      const bytes = new Uint8Array(await obj.arrayBuffer());
      let bin = "";
      for (const b of bytes) bin += String.fromCharCode(b);
      return json({ keystore: btoa(bin), password: env.KEYSTORE_PASSWORD, alias: "mdm" });
    }
    if (path === "/api/ci/next-version" && method === "POST") {
      if (!(await ciAllowed(req, env))) return json({ error: "forbidden" }, 403);
      const rels = await h.listReleases();
      const top = rels.releases.length ? rels.releases[0].version_code : 0;
      return json({ versionCode: top + 1 });
    }
    if (path === "/api/ci/log" && method === "POST") {
      if (!(await ciAllowed(req, env))) return json({ error: "forbidden" }, 403);
      const text = (await req.text()).slice(-60000);
      await env.FILES.put("logs/last-build.txt", text);
      return json({ ok: true });
    }
    if (path === "/api/ci/upload" && method === "POST") {
      if (!(await ciAllowed(req, env))) return json({ error: "forbidden" }, 403);
      const versionCode = parseInt(req.headers.get("x-version-code") || "", 10);
      if (!(versionCode > 0)) return json({ error: "x-version-code" }, 400);
      const buf = await req.arrayBuffer();
      if (buf.byteLength < 1000 || buf.byteLength > MAX_APK) return json({ error: "size" }, 400);
      const sha = await sha256Hex(buf);
      await env.FILES.put(`apk/${versionCode}.apk`, buf);
      await h.addRelease({
        versionCode,
        versionName: req.headers.get("x-version-name") || String(versionCode),
        size: buf.byteLength,
        sha256: sha,
        notes: decodeURIComponent(req.headers.get("x-notes") || ""),
      });
      return json({ ok: true, versionCode, sha256: sha });
    }

    // ----- auth -----
    async function bootstrapSuper() {
      // The configured super email is created on first run, with the master password if given.
      const email = normEmail(env.SUPER_EMAIL);
      if (!email) return null;
      let pass = null;
      if (env.ADMIN_PASSWORD) pass = await hashPassword(env.ADMIN_PASSWORD);
      return h.ensureSuper(email, pass ? pass.hash : null, pass ? pass.salt : null);
    }

    if (path === "/api/admin/auth/options" && method === "GET") {
      const cfg = await h.getConfig();
      return json({
        google_client_id: cfg.google_enabled === "1" && cfg.google_client_id ? cfg.google_client_id : null,
        email_enabled: cfg.email_enabled === "1",
        brand_name: cfg.brand_name,
        brand_dev: cfg.brand_dev,
      });
    }

    if (path === "/api/admin/auth/login" && method === "POST") {
      if (!(await h.loginAllowed(ip))) return json({ error: "יותר מדי ניסיונות. נסה שוב בעוד רבע שעה." }, 429);
      await bootstrapSuper();
      const b = await body(req);
      const email = normEmail(b.email);
      let acct = email ? await h.accountByEmail(email) : null;
      let okPass = false;
      if (acct && acct.pass_hash && b.password) {
        okPass = safeEqual(acct.pass_hash, await pbkdf2(String(b.password), acct.pass_salt));
      }
      // Bootstrap: master password with no email logs in as the super admin.
      if (!okPass && !email && b.password && env.ADMIN_PASSWORD && safeEqual(String(b.password), env.ADMIN_PASSWORD)) {
        acct = await bootstrapSuper();
        okPass = !!acct;
      }
      if (!acct || acct.disabled || !okPass) {
        await h.loginFailed(ip);
        return json({ error: "פרטי כניסה שגויים" }, 401);
      }
      await h.loginOk(ip);
      await h.touchLogin(acct.id);
      return json({ ok: true, role: acct.role }, 200, { "set-cookie": COOKIE_SET(await makeSession(env, acct.id)) });
    }

    if (path === "/api/admin/auth/google" && method === "POST") {
      if (!(await h.loginAllowed(ip))) return json({ error: "יותר מדי ניסיונות." }, 429);
      await bootstrapSuper();
      const cfg = await h.getConfig();
      const b = await body(req);
      const email = await verifyGoogle(b.credential, cfg.google_enabled === "1" ? cfg.google_client_id : null);
      if (!email) {
        await h.loginFailed(ip);
        return json({ error: "האימות מול Google נכשל" }, 401);
      }
      const acct = await h.accountByEmail(email);
      if (!acct || acct.disabled) return json({ error: `אין חשבון פעיל עם המייל ${email}. פנה למנהל.` }, 401);
      await h.loginOk(ip);
      await h.touchLogin(acct.id);
      return json({ ok: true, role: acct.role }, 200, { "set-cookie": COOKIE_SET(await makeSession(env, acct.id)) });
    }

    if (path === "/api/admin/auth/email/start" && method === "POST") {
      if (!(await h.loginAllowed(ip))) return json({ error: "יותר מדי ניסיונות." }, 429);
      await bootstrapSuper();
      const cfg = await h.getConfig();
      const b = await body(req);
      const email = normEmail(b.email);
      const acct = email ? await h.accountByEmail(email) : null;
      // Always answer the same, so emails cannot be enumerated.
      if (acct && !acct.disabled && cfg.email_enabled === "1" && (await h.canSendCode(email))) {
        const code = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1000000).padStart(6, "0");
        await h.setEmailCode(email, await sha256Hex(new TextEncoder().encode(email + ":" + code)));
        const html = `<div style="font-family:system-ui;max-width:420px;margin:auto;text-align:center;direction:rtl">
          <h2 style="color:#1f4e79">${esc(cfg.brand_name)}</h2><p>קוד הכניסה שלך:</p>
          <div style="font-size:34px;font-weight:800;letter-spacing:6px;color:#1f4e79">${code}</div>
          <p style="color:#64748b;font-size:13px">הקוד תקף ל-10 דקות. אם לא ביקשת, התעלם מהמייל.</p></div>`;
        ctx.waitUntil(sendEmail(cfg, email, `קוד כניסה: ${code}`, html));
      }
      return json({ ok: true });
    }

    if (path === "/api/admin/auth/email/verify" && method === "POST") {
      if (!(await h.loginAllowed(ip))) return json({ error: "יותר מדי ניסיונות." }, 429);
      const b = await body(req);
      const email = normEmail(b.email);
      const code = String(b.code || "").replace(/[^0-9]/g, "");
      const acct = email ? await h.accountByEmail(email) : null;
      if (!acct || acct.disabled || code.length !== 6 || !(await h.checkEmailCode(email, await sha256Hex(new TextEncoder().encode(email + ":" + code))))) {
        await h.loginFailed(ip);
        return json({ error: "קוד שגוי או שפג תוקפו" }, 401);
      }
      await h.loginOk(ip);
      await h.touchLogin(acct.id);
      return json({ ok: true, role: acct.role }, 200, { "set-cookie": COOKIE_SET(await makeSession(env, acct.id)) });
    }

    if (path === "/api/admin/logout" && method === "POST") {
      return json({ ok: true }, 200, { "set-cookie": COOKIE_CLEAR });
    }

    if (path.startsWith("/api/admin/")) {
      const acct = await currentAccount(req, env, h);
      if (!acct) return json({ error: "login" }, 401);
      const isSuper = acct.role === "super";
      if (/^\/api\/admin\/screen\/[A-Za-z0-9-]+$/.test(path) && method === "GET") {
        const id = path.match(/screen\/([A-Za-z0-9-]+)$/)[1];
        if (!(await h.owns(id, acct))) return json({ error: "forbidden" }, 403);
        const origin = req.headers.get("origin");
        if (origin && origin !== url.origin) return json({ error: "origin" }, 403);
        return h.fetch(req);
      }
      // Requests that change things must come from the panel itself.
      if (method !== "GET") {
        const origin = req.headers.get("origin");
        if (origin && origin !== url.origin) return json({ error: "origin" }, 403);
      }
      const p = path.slice("/api/admin".length);

      if (p === "/me" && method === "GET") return json({ account: acct, is_super: isSuper });
      if (p === "/me/password" && method === "POST") {
        const b = await body(req);
        if (!b.password || String(b.password).length < 4) return json({ error: "סיסמה קצרה מדי (לפחות 4)" }, 400);
        const pass = await hashPassword(String(b.password));
        await h.updateAccount(acct.id, { pass_hash: pass.hash, pass_salt: pass.salt });
        return json({ ok: true });
      }

      if (p === "/devices" && method === "GET") return json(await h.listDevices(acct));
      m = p.match(/^\/devices\/([A-Za-z0-9-]+)(?:\/([a-z_]+))?$/);
      if (m) {
        const id = m[1];
        const action = m[2] || "";
        if (!(await h.owns(id, acct))) return json({ error: "המכשיר לא נמצא" }, 404);
        if (!action && method === "GET") {
          const d = await h.getDevice(id);
          return d ? json(d) : json({ error: "not found" }, 404);
        }
        if (!action && method === "DELETE") return json(await h.deleteDevice(id));
        if (action === "dns" && method === "GET") return json(await h.dnsStats(id));
        if (method === "POST") {
          const b = await body(req);
          if (action === "approve") return json(await h.approve(id));
          if (action === "reject") return json(await h.reject(id));
          if (action === "rename") return json(await h.rename(id, b.name));
          if (action === "policy") return json(await h.setPolicy(id, b || {}));
          if (action === "apps") return json(await h.setApps(id, Array.isArray(b.pkgs) ? b.pkgs : [], b.state, false, !!b.bulk));
          if (action === "undo_apps") return json(await h.undoApps(id));
          if (action === "command") return json(await h.addCommand(id, b.type, b.args || null));
          if (action === "copy") return json(await h.copySettings(id, Array.isArray(b.targets) ? b.targets : [], !!b.withApps));
          if (action === "assign" && isSuper) return json(await h.assignDevice(id, b.account_id || null));
          if (action === "release_code") return json(await h.setReleaseCode(id, b.code));
          if (action === "message") return json(await h.sendToDevice(id, b.text));
        }
      }

      // ----- templates (reusable device-setting presets) -----
      if (p === "/templates" && method === "GET") return json(await h.listTemplates(acct));
      if (p === "/templates" && method === "POST") {
        const b = await body(req);
        if (b.from_device) return json(await h.createTemplateFromDevice(acct, b.from_device, b.name));
        return json({ error: "bad request" }, 400);
      }
      m = p.match(/^\/templates\/([0-9a-f]{8,16})(?:\/([a-z_]+))?$/);
      if (m) {
        const tid = m[1];
        const action = m[2] || "";
        if (method === "DELETE") return json(await h.deleteTemplate(acct, tid));
        if (method === "POST") {
          const b = await body(req);
          if (action === "apply") return json(await h.applyTemplate(acct, tid, b.device));
          if (action === "rename") return json(await h.renameTemplate(acct, tid, b.name));
          if (action === "update_from") return json(await h.updateTemplateFromDevice(acct, tid, b.device));
          if (action === "default") return json(await h.setDefaultTemplate(acct, b.on ? tid : null));
        }
      }

      // ----- accounts (agents) — super admin only -----
      if (p === "/accounts" && method === "GET") {
        if (!isSuper) return json({ error: "forbidden" }, 403);
        return json({ accounts: await h.listAccounts() });
      }
      if (p === "/accounts" && method === "POST") {
        if (!isSuper) return json({ error: "forbidden" }, 403);
        const b = await body(req);
        let pass = null;
        if (b.password) pass = await hashPassword(String(b.password));
        return json(await h.createAccount({
          email: b.email, name: b.name, role: "agent", enroll_code: b.enroll_code,
          device_limit: b.device_limit, phone: b.phone, pass_hash: pass ? pass.hash : null, pass_salt: pass ? pass.salt : null,
        }));
      }
      m = p.match(/^\/accounts\/([0-9a-f]{8,16})$/);
      if (m && isSuper) {
        const aid = m[1];
        if (method === "DELETE") return json(await h.deleteAccount(aid));
        if (method === "POST") {
          const b = await body(req);
          const patch = {};
          for (const k of ["name", "phone", "device_limit", "disabled", "new_enroll", "clear_pass", "enroll_code", "policy_template"]) if (k in b) patch[k] = b[k];
          if (b.template_from) return json(await h.setTemplateFromDevice(aid, b.template_from));
          if (b.clear_template) return json(await h.clearTemplate(aid));
          if (b.password) {
            const pass = await hashPassword(String(b.password));
            patch.pass_hash = pass.hash;
            patch.pass_salt = pass.salt;
          }
          return json(await h.updateAccount(aid, patch));
        }
      }
      if ((p.startsWith("/accounts") ) && !isSuper) return json({ error: "forbidden" }, 403);

      // ----- config (Google / Resend / branding) — super admin only -----
      if (p === "/config" && method === "GET") {
        if (!isSuper) return json({ error: "forbidden" }, 403);
        return json(await h.publicConfig());
      }
      if (p === "/config" && method === "POST") {
        if (!isSuper) return json({ error: "forbidden" }, 403);
        return json(await h.setConfig(await body(req)));
      }
      if (p === "/config/test-mail" && method === "POST") {
        if (!isSuper) return json({ error: "forbidden" }, 403);
        const cfg = await h.getConfig();
        const b = await body(req);
        const r = await sendEmail(cfg, normEmail(b.to || acct.email), "בדיקת מייל - " + cfg.brand_name, "<p>המייל עובד. הודעת בדיקה מהמערכת.</p>");
        return json(r.ok ? { ok: true } : { error: r.detail || "שליחה נכשלה" }, r.ok ? 200 : 400);
      }

      // ----- contact messages -----
      if (p === "/messages" && method === "GET") return json(await h.listMessages(acct));
      m = p.match(/^\/messages\/(\d+)$/);
      if (m && method === "POST") {
        const b = await body(req);
        return json(await h.markMessage(+m[1], acct, b.reply != null ? String(b.reply) : null));
      }

      // ----- support chat (two-way) -----
      if (p === "/chat" && method === "GET") return json(await h.chatConversations(acct));
      m = p.match(/^\/chat\/([A-Za-z0-9-]+)$/);
      if (m && method === "GET") return json(await h.chatThread(acct, m[1]));
      if (m && method === "POST") {
        const b = await body(req);
        return json(await h.chatSendAdmin(acct, m[1], b.text));
      }

      if (p === "/releases" && method === "GET") return json(await h.listReleases());
      if (p === "/releases/publish" && method === "POST") {
        const b = await body(req);
        return json(await h.publish(b.versionCode, !!b.auto));
      }
      m = p.match(/^\/releases\/(\d+)$/);
      if (m && method === "DELETE") {
        if (!isSuper) return json({ error: "forbidden" }, 403);
        const code = +m[1];
        const r = await h.deleteRelease(code);
        try { await env.FILES.delete(`apk/${code}.apk`); } catch (e) {}
        return json(r);
      }

      if (p === "/library" && method === "GET") return json(await h.listLibrary());
      if (p === "/library" && method === "POST") {
        const buf = await req.arrayBuffer();
        if (buf.byteLength < 1000 || buf.byteLength > MAX_APK) return json({ error: "הקובץ גדול מדי או ריק (עד 100MB)" }, 400);
        const head = new Uint8Array(buf, 0, 2);
        if (head[0] !== 0x50 || head[1] !== 0x4b) return json({ error: "זה לא קובץ APK" }, 400);
        const id = [...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, "0")).join("");
        const sha = await sha256Hex(buf);
        await env.FILES.put(`lib/${id}.apk`, buf);
        return json(
          await h.addLibrary({
            id,
            name: decodeURIComponent(req.headers.get("x-name") || "") || "אפליקציה",
            pkg: req.headers.get("x-pkg") || null,
            version: null,
            size: buf.byteLength,
            sha256: sha,
          })
        );
      }
      m = p.match(/^\/library\/([0-9a-f]{32})$/);
      if (m && method === "DELETE") {
        await env.FILES.delete(`lib/${m[1]}.apk`);
        return json(await h.deleteLibrary(m[1]));
      }
      if (m && method === "POST") return json(await h.updateLibrary(m[1], await body(req)));

      return json({ error: "not found" }, 404);
    }

    return new Response("Not found", { status: 404 });
  },
};
