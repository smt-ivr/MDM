import { Hub } from "./hub.js";
import { landingPage } from "./landing.js";
import adminHtml from "./admin.html";

export { Hub };

const BASE = "/mdm";
const MAX_APK = 100 * 1024 * 1024;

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

async function makeSession(env) {
  const exp = Date.now() + 30 * 24 * 3600 * 1000;
  return exp + "." + (await hmac(env.SESSION_KEY, "admin." + exp));
}

async function isAdmin(req, env) {
  const m = (req.headers.get("cookie") || "").match(/(?:^|;\s*)mdm_s=([0-9]+)\.([0-9a-f]{64})/);
  if (!m) return false;
  if (Number(m[1]) < Date.now()) return false;
  return safeEqual(m[2], await hmac(env.SESSION_KEY, "admin." + m[1]));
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

async function body(req) {
  try {
    return await req.json();
  } catch {
    return {};
  }
}

export default {
  async fetch(req, env) {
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
      return html(landingPage(rel));
    }
    if (path === "/admin" && method === "GET") return html(adminHtml);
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
    if (path === "/api/device/register" && method === "POST") {
      return json(await h.register(await body(req), ip));
    }
    if (path === "/api/device/ws" && method === "GET") {
      return h.fetch(req);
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

    // ----- admin -----
    if (path === "/api/admin/login" && method === "POST") {
      if (!(await h.loginAllowed(ip))) return json({ error: "יותר מדי ניסיונות. נסה שוב בעוד רבע שעה." }, 429);
      const b = await body(req);
      if (!env.ADMIN_PASSWORD || !safeEqual(b.password || "", env.ADMIN_PASSWORD)) {
        await h.loginFailed(ip);
        return json({ error: "סיסמה שגויה" }, 401);
      }
      await h.loginOk(ip);
      return json({ ok: true }, 200, {
        "set-cookie": `mdm_s=${await makeSession(env)}; Path=/mdm; Max-Age=2592000; HttpOnly; Secure; SameSite=Strict`,
      });
    }
    if (path === "/api/admin/logout" && method === "POST") {
      return json({ ok: true }, 200, { "set-cookie": "mdm_s=; Path=/mdm; Max-Age=0; HttpOnly; Secure; SameSite=Strict" });
    }

    if (path.startsWith("/api/admin/")) {
      if (!(await isAdmin(req, env))) return json({ error: "login" }, 401);
      if (/^\/api\/admin\/screen\/[A-Za-z0-9-]+$/.test(path) && method === "GET") {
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

      if (p === "/devices" && method === "GET") return json(await h.listDevices());
      m = p.match(/^\/devices\/([A-Za-z0-9-]+)(?:\/([a-z]+))?$/);
      if (m) {
        const id = m[1];
        const action = m[2] || "";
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
          if (action === "apps") return json(await h.setApps(id, Array.isArray(b.pkgs) ? b.pkgs : [], b.state));
          if (action === "command") return json(await h.addCommand(id, b.type, b.args || null));
          if (action === "copy") return json(await h.copySettings(id, Array.isArray(b.targets) ? b.targets : [], !!b.withApps));
        }
      }

      if (p === "/releases" && method === "GET") return json(await h.listReleases());
      if (p === "/releases/publish" && method === "POST") {
        const b = await body(req);
        return json(await h.publish(b.versionCode, !!b.auto));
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
