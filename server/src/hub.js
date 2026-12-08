import { DurableObject } from "cloudflare:workers";

/** Restrictions a new device starts with. The admin can change them per device. */
export const DEFAULT_POLICY = {
  // apps
  approve_new: true, // apps installed after approval stay hidden until the admin allows them
  block_unknown_sources: false, // installing APK files at all
  block_uninstall: false, // removing apps
  block_apps_control: false, // force stop / clear data of other apps
  kiosk_pkg: "", // lock the screen to one app
  // system
  block_dev: true, // developer options and ADB
  block_reset: true, // factory reset from settings
  block_safe_boot: true,
  block_add_user: true,
  block_network_reset: false,
  block_date_time: false,
  block_locale: false,
  block_status_bar: false,
  no_lock_screen: true, // no keyguard: the screen comes back straight to the app
  // network
  wifi_off: false, // keep Wi-Fi turned off
  block_wifi_toggle: false, // turning Wi-Fi on/off (Android 13+)
  block_wifi_config: false, // changing Wi-Fi networks
  block_add_wifi: false, // adding new networks (Android 13+)
  wifi_allowed: "", // only these networks, comma separated (Android 13+)
  block_tethering: false, // hotspot
  block_mobile_config: false,
  block_airplane: false,
  // vpn / filtering
  vpn_pkg: "", // always-on VPN app
  vpn_lockdown: false, // no internet without that VPN
  block_vpn_config: false,
  private_dns: "", // DNS filtering host (Private DNS)
  proxy: "", // host:port
  // hardware
  block_bluetooth: false,
  block_bt_sharing: false,
  block_camera: false,
  block_screenshot: false,
  block_usb_file: false, // file transfer over USB
  block_usb_media: false, // USB sticks and memory cards
  block_volume: false,
  block_brightness: false,
  block_sms: false,
  block_calls: false,
  // location
  track_location: true,
  // internet firewall (a local VPN inside the app that filters DNS per app)
  firewall: false,
  net_mode: "all", // all | allow (only net_apps have internet) | block (net_apps have no internet)
  net_apps: [],
  dns_block: "", // domains blocked for everyone, comma/newline separated
  app_rules: [], // [{pkg, mode: "block"|"only", domains: "a.com, b.com"}]
  dns_upstream: "1.1.1.1",
  dns_log: true, // send which domains each app uses
  // per-app protection
  protect_apps: [], // old combined list (still honoured)
  no_uninstall_apps: [], // cannot be uninstalled
  no_control_apps: [], // cannot be force-stopped or have data cleared (Android 11+)
  no_disable_apps: [], // turned back on if someone disables them
  // kiosk
  kiosk_apps: [],
  kiosk_home: false,
  kiosk_recents: false,
  kiosk_notifications: false,
  kiosk_status: true,
  kiosk_power: true,
  // time rules: [{pkgs: ["*"] or [...], days: [0..6], from: "22:00", to: "07:00", mode: "block"|"only"}]
  schedules: [],
  // dial codes: [{name, pkgs, off: "1234", on: "5678"}] typed as *#*#code#*#* in the phone app
  dial_codes: [],
  hide_icon: false, // hide the app's launcher icon
  open_code: "", // a secret code typed in the dialer (*#*#code#*#*) opens the hidden app
  hide_notice: false, // hide the app's ongoing notification as much as the system allows
  allow_contact: true, // the device user may send inquiries from the app
  admin_reply: "", // a message shown to the device user (set from the panel)
  remote_screen: false, // the admin may view and control the screen (needs the accessibility service on the device)
  remote_camera: false, // the admin may view the camera
  remote_notice: false, // show a notice on the device while its screen is watched
  agent_always: true, // the agent runs all the time (instant changes); off = wakes every sync_minutes, nothing stays running
  sync_minutes: 15, // how often the device checks in when not always-on (minutes); 0 = never (manual sync only)
  // branding / admin-facing messages shown by the system
  brand_mode: "inherit", // inherit (use the global defaults) | custom (this device's values below) | none (empty)
  org_name: "", // organization name the system shows in admin screens
  support_short: "", // shown when the user taps a setting blocked by the admin (the (i) on a greyed option)
  support_long: "", // a longer policy/explanation shown in the device-admin details
  lock_info: "", // text shown on the lock screen
  // managing from the device itself
  local_admin: false, // a management screen inside the app, behind a PIN
  local_pin: "",
  block_location_config: false, // turning location off
};

const POLICY_STRINGS = ["kiosk_pkg", "wifi_allowed", "vpn_pkg", "private_dns", "proxy", "local_pin", "net_mode", "dns_block", "dns_upstream", "open_code", "admin_reply", "brand_mode", "org_name", "support_short", "support_long", "lock_info"];
const POLICY_LISTS = ["dial_codes", "net_apps", "protect_apps", "no_uninstall_apps", "no_control_apps", "no_disable_apps", "kiosk_apps", "app_rules", "schedules"];
// Integer policy values, with the allowed range; anything out of range is clamped.
const POLICY_INTS = { sync_minutes: [0, 1440] };

function clampInt(v, [lo, hi], dflt) {
  const n = Math.round(Number(v));
  if (!Number.isFinite(n)) return dflt;
  return Math.min(hi, Math.max(lo, n));
}

function cleanList(k, v) {
  if (!Array.isArray(v)) return [];
  if (k === "app_rules") {
    return v.slice(0, 200).filter((r) => r && r.pkg).map((r) => ({
      pkg: clip(r.pkg, 200), mode: r.mode === "only" ? "only" : "block", domains: clip(r.domains || "", 4000),
    }));
  }
  if (k === "dial_codes") {
    const code = (x) => (/^[0-9]{3,16}$/.test(String(x || "")) ? String(x) : "");
    // off === on means one code that switches the group on and off.
    return v.slice(0, 50).filter((r) => r && Array.isArray(r.pkgs) && code(r.off) && code(r.on)).map((r) => ({
      name: clip(r.name || "", 60), pkgs: r.pkgs.slice(0, 500).map((p) => clip(p, 200)), off: code(r.off), on: code(r.on),
    }));
  }
  if (k === "schedules") {
    const t = (x) => (/^\d{1,2}:\d{2}$/.test(String(x)) ? String(x).padStart(5, "0") : "00:00");
    return v.slice(0, 100).filter((r) => r && Array.isArray(r.pkgs)).map((r) => ({
      pkgs: r.pkgs.slice(0, 500).map((p) => clip(p, 200)),
      days: (Array.isArray(r.days) ? r.days : [0, 1, 2, 3, 4, 5, 6]).map((d) => d | 0).filter((d) => d >= 0 && d < 7),
      from: t(r.from), to: t(r.to), mode: r.mode === "only" ? "only" : "block", name: clip(r.name || "", 60),
    }));
  }
  return [...new Set(v.slice(0, 2000).map((x) => clip(x, 200)).filter(Boolean))];
}
/** Keys the device itself may never change. */
const ADMIN_ONLY = ["local_admin", "local_pin"];

const ONLINE_MS = 3 * 60 * 1000;

async function sha256(text) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function randomHex(bytes) {
  const a = crypto.getRandomValues(new Uint8Array(bytes));
  return [...a].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function releaseCode() {
  const a = crypto.getRandomValues(new Uint32Array(2));
  return String(a[0] % 10000).padStart(4, "0") + String(a[1] % 10000).padStart(4, "0");
}

/** A short numeric enrollment code (easy to type on a device). */
function randomCode() {
  return String(crypto.getRandomValues(new Uint32Array(1))[0] % 1000000).padStart(6, "0");
}
function cleanEnroll(v) {
  return String(v || "").trim().toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 16);
}

// Config (Google login, Resend email, branding). Stored in settings as cfg:*.
const CONFIG_FIELDS = {
  google_enabled: { max: 1 },
  google_client_id: { max: 200, keep: true },
  email_enabled: { max: 1 },
  resend_api_key: { max: 200, secret: true },
  mail_from: { max: 200, keep: true },
  brand_name: { max: 80 },
  brand_dev: { max: 120 },
  contact_phone: { max: 40 },
  contact_email: { max: 120 },
  site_url: { max: 200 },
  // Global defaults for the device-owner messages Android shows (per-device can override).
  dev_org_name: { max: 120 },
  dev_support_short: { max: 200 },
  dev_support_long: { max: 4000 },
  dev_lock_info: { max: 200 },
};
const CONFIG_DEFAULTS = {
  google_enabled: "0",
  google_client_id: "",
  email_enabled: "0",
  resend_api_key: "",
  mail_from: "SMT MDM <mdm@smti.uk>",
  brand_name: "SMT MDM",
  brand_dev: "פותח על ידי שימי טרייטל",
  contact_phone: "",
  contact_email: "",
  site_url: "https://smti.uk/mdm",
  dev_org_name: "",
  dev_support_short: "",
  dev_support_long: "",
  dev_lock_info: "",
};

function clip(v, n) {
  return v == null ? null : String(v).slice(0, n);
}

/** One instance ("main") holds every device, app, command and release in SQLite. */
export class Hub extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS devices (
        id TEXT PRIMARY KEY,
        token_hash TEXT NOT NULL,
        name TEXT NOT NULL,
        model TEXT, manufacturer TEXT, android TEXT, sdk INTEGER,
        version_code INTEGER, version_name TEXT,
        status TEXT NOT NULL DEFAULT 'pending',
        is_owner INTEGER DEFAULT 0,
        policy TEXT NOT NULL,
        release_code TEXT NOT NULL,
        apps_hash TEXT,
        created_at INTEGER NOT NULL,
        approved_at INTEGER,
        last_seen INTEGER,
        ip TEXT,
        last_error TEXT
      );
      CREATE TABLE IF NOT EXISTS apps (
        device_id TEXT NOT NULL,
        pkg TEXT NOT NULL,
        label TEXT,
        system INTEGER DEFAULT 0,
        launcher INTEGER DEFAULT 0,
        state TEXT NOT NULL,
        installed INTEGER DEFAULT 1,
        first_seen INTEGER NOT NULL,
        PRIMARY KEY (device_id, pkg)
      );
      CREATE TABLE IF NOT EXISTS commands (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        device_id TEXT NOT NULL,
        type TEXT NOT NULL,
        args TEXT,
        created_at INTEGER NOT NULL,
        sent_at INTEGER,
        done_at INTEGER,
        ok INTEGER,
        result TEXT
      );
      CREATE TABLE IF NOT EXISTS releases (
        version_code INTEGER PRIMARY KEY,
        version_name TEXT,
        size INTEGER,
        sha256 TEXT,
        notes TEXT,
        created_at INTEGER NOT NULL
      );
      CREATE TABLE IF NOT EXISTS library (
        id TEXT PRIMARY KEY,
        name TEXT,
        pkg TEXT,
        version TEXT,
        size INTEGER,
        sha256 TEXT,
        created_at INTEGER NOT NULL
      );
      CREATE TABLE IF NOT EXISTS locations (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        device_id TEXT NOT NULL,
        lat REAL, lng REAL, acc REAL, speed REAL,
        at INTEGER NOT NULL
      );
      CREATE INDEX IF NOT EXISTS locations_dev ON locations(device_id, at);
      CREATE TABLE IF NOT EXISTS icons (pkg TEXT PRIMARY KEY, at INTEGER);
      CREATE TABLE IF NOT EXISTS dns_stats (
        device_id TEXT NOT NULL, pkg TEXT NOT NULL, domain TEXT NOT NULL,
        n INTEGER DEFAULT 0, blocked INTEGER DEFAULT 0, last INTEGER,
        PRIMARY KEY (device_id, pkg, domain)
      );
      CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT);
      CREATE TABLE IF NOT EXISTS login_fail (key TEXT PRIMARY KEY, count INTEGER, since INTEGER);
      CREATE TABLE IF NOT EXISTS accounts (
        id TEXT PRIMARY KEY,
        email TEXT UNIQUE,
        name TEXT,
        role TEXT NOT NULL DEFAULT 'agent',
        pass_hash TEXT,
        pass_salt TEXT,
        device_limit INTEGER NOT NULL DEFAULT 5,
        enroll_code TEXT,
        phone TEXT,
        disabled INTEGER DEFAULT 0,
        created_at INTEGER NOT NULL,
        last_login INTEGER
      );
      CREATE TABLE IF NOT EXISTS email_codes (email TEXT PRIMARY KEY, code_hash TEXT, exp INTEGER, tries INTEGER DEFAULT 0, sent_at INTEGER);
      CREATE TABLE IF NOT EXISTS messages (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        account_id TEXT, device_id TEXT, from_name TEXT, from_contact TEXT,
        text TEXT, created_at INTEGER NOT NULL, read INTEGER DEFAULT 0, reply TEXT, replied_at INTEGER
      );
      CREATE TABLE IF NOT EXISTS chat (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        account_id TEXT, device_id TEXT NOT NULL,
        sender TEXT NOT NULL, text TEXT NOT NULL, created_at INTEGER NOT NULL,
        seen_device INTEGER DEFAULT 0, seen_admin INTEGER DEFAULT 0
      );
      CREATE INDEX IF NOT EXISTS chat_dev ON chat(device_id, id);
      CREATE TABLE IF NOT EXISTS templates (
        id TEXT PRIMARY KEY, account_id TEXT, name TEXT,
        policy TEXT NOT NULL, created_at INTEGER NOT NULL
      );
    `);
    // Seed the chat thread from older one-off messages, once.
    if (!this.one("SELECT value FROM settings WHERE key='mig_chat_seed'")) {
      for (const m of this.all("SELECT * FROM messages WHERE device_id IS NOT NULL ORDER BY id")) {
        this.sql.exec("INSERT INTO chat(account_id,device_id,sender,text,created_at,seen_device,seen_admin) VALUES(?,?,?,?,?,1,1)",
          m.account_id || null, m.device_id, "device", clip(m.text, 3000), m.created_at || Date.now());
        if (m.reply) this.sql.exec("INSERT INTO chat(account_id,device_id,sender,text,created_at,seen_device,seen_admin) VALUES(?,?,?,?,?,1,1)",
          m.account_id || null, m.device_id, "admin", clip(m.reply, 3000), m.replied_at || Date.now());
      }
      this.sql.exec("INSERT INTO settings(key,value) VALUES('mig_chat_seed','1')");
    }
    // One-shot: drop the abandoned "guard" releases (version codes 27–35);
    // the R2 APK objects are removed separately. Keeps 36+ and the pre-guard ≤26.
    if (!this.one("SELECT value FROM settings WHERE key='mig_del_guard'")) {
      this.sql.exec("DELETE FROM releases WHERE version_code>=27 AND version_code<=35");
      this.sql.exec("INSERT INTO settings(key,value) VALUES('mig_del_guard','1')");
    }
    // Columns added after the first version.
    for (const col of ["account_id TEXT"]) {
      try {
        this.sql.exec("ALTER TABLE devices ADD COLUMN " + col);
      } catch {}
    }
    for (const col of ["policy_template TEXT"]) {
      try {
        this.sql.exec("ALTER TABLE accounts ADD COLUMN " + col);
      } catch {
        // already there
      }
    }
    for (const col of ["info TEXT", "loc TEXT", "upd TEXT"]) {
      try {
        this.sql.exec("ALTER TABLE devices ADD COLUMN " + col);
      } catch {
        // already there
      }
    }
    for (const col of ["disabled INTEGER DEFAULT 0"]) {
      try {
        this.sql.exec("ALTER TABLE apps ADD COLUMN " + col);
      } catch {
        // already there
      }
    }
    // Once: apps that are disabled on the device count as blocked (allowing them turns them on).
    if (!this.one("SELECT value FROM settings WHERE key='mig_disabled_blocked'")) {
      this.sql.exec("UPDATE apps SET state='blocked' WHERE disabled=1 AND state='allowed'");
      this.sql.exec("INSERT INTO settings(key,value) VALUES('mig_disabled_blocked','1')");
    }
    // Devices answer "ping" without waking this object.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  // ---------- helpers ----------

  one(q, ...a) {
    const r = this.sql.exec(q, ...a).toArray();
    return r.length ? r[0] : null;
  }

  all(q, ...a) {
    return this.sql.exec(q, ...a).toArray();
  }

  setting(key, fallback = null) {
    const r = this.one("SELECT value FROM settings WHERE key=?", key);
    return r ? r.value : fallback;
  }

  setSetting(key, value) {
    this.sql.exec("INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", key, String(value));
  }

  // ---------- config (Google / Resend / branding), stored in settings as cfg:* ----------

  getConfig() {
    const out = { ...CONFIG_DEFAULTS };
    for (const r of this.all("SELECT key, value FROM settings WHERE key LIKE 'cfg:%'")) {
      out[r.key.slice(4)] = r.value;
    }
    return out;
  }

  setConfig(patch) {
    for (const k of Object.keys(CONFIG_FIELDS)) {
      if (!(k in patch)) continue;
      const v = patch[k];
      // Keep an existing secret when the field comes back empty (the panel never shows secrets).
      if ((CONFIG_FIELDS[k].secret || CONFIG_FIELDS[k].keep) && (v == null || v === "")) continue;
      this.setSetting("cfg:" + k, clip(v, CONFIG_FIELDS[k].max) || "");
    }
    return { ok: true };
  }

  /** Config safe to send to the browser: secrets become booleans + last 4 chars. */
  publicConfig() {
    const c = this.getConfig();
    const out = {};
    for (const k of Object.keys(CONFIG_FIELDS)) {
      if (CONFIG_FIELDS[k].secret) {
        out[k + "_set"] = !!c[k];
        out[k + "_hint"] = c[k] ? "•••" + String(c[k]).slice(-4) : "";
      } else {
        out[k] = c[k];
      }
    }
    return out;
  }

  // ---------- accounts ----------

  accountByEmail(email) {
    return this.one("SELECT * FROM accounts WHERE email=?", String(email || "").trim().toLowerCase());
  }

  account(id) {
    return this.one("SELECT * FROM accounts WHERE id=?", String(id || ""));
  }

  /** Ensures the super admin exists (called at every auth). pass set only on first creation. */
  ensureSuper(email, passHash, passSalt) {
    email = String(email || "").trim().toLowerCase();
    if (!email) return null;
    let a = this.accountByEmail(email);
    if (!a) {
      a = this.createAccountRow({ email, name: "מנהל ראשי", role: "super", pass_hash: passHash, pass_salt: passSalt, device_limit: 0 });
    } else if (a.role !== "super") {
      this.sql.exec("UPDATE accounts SET role='super', disabled=0 WHERE id=?", a.id);
      a = this.account(a.id);
    }
    return a;
  }

  createAccountRow(f) {
    const id = randomHex(8);
    this.sql.exec(
      `INSERT INTO accounts(id,email,name,role,pass_hash,pass_salt,device_limit,enroll_code,phone,disabled,created_at)
       VALUES(?,?,?,?,?,?,?,?,?,0,?)`,
      id, clip(f.email, 120), clip(f.name, 80) || "סוכן", f.role === "super" ? "super" : "agent",
      f.pass_hash || null, f.pass_salt || null, f.device_limit | 0, f.enroll_code || randomCode(), clip(f.phone, 40), Date.now()
    );
    return this.account(id);
  }

  /** Keeps only valid policy keys from a template object. */
  cleanTemplate(obj) {
    const out = {};
    for (const k of Object.keys(DEFAULT_POLICY)) {
      if (!(k in obj)) continue;
      if (POLICY_LISTS.includes(k)) out[k] = cleanList(k, obj[k]);
      else if (POLICY_STRINGS.includes(k)) out[k] = (clip(obj[k], 500) || "").trim();
      else if (POLICY_INTS[k]) out[k] = clampInt(obj[k], POLICY_INTS[k], DEFAULT_POLICY[k]);
      else out[k] = !!obj[k];
    }
    return out;
  }

  listAccounts() {
    const rows = this.all("SELECT * FROM accounts ORDER BY role='super' DESC, name COLLATE NOCASE");
    return rows.map((a) => ({
      id: a.id, email: a.email, name: a.name, role: a.role, device_limit: a.device_limit,
      enroll_code: a.enroll_code, phone: a.phone, disabled: !!a.disabled, created_at: a.created_at, last_login: a.last_login,
      has_pass: !!a.pass_hash,
      has_template: !!a.policy_template,
      devices: this.one("SELECT COUNT(*) AS n FROM devices WHERE account_id=?", a.id).n,
      active_devices: this.one("SELECT COUNT(*) AS n FROM devices WHERE account_id=? AND status='active'", a.id).n,
    }));
  }

  createAccount(f) {
    const email = String(f.email || "").trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[a-z]{2,}$/i.test(email)) return { error: "מייל לא תקין" };
    if (this.accountByEmail(email)) return { error: "כבר קיים חשבון עם המייל הזה" };
    let code = cleanEnroll(f.enroll_code);
    if (code) {
      if (code.length < 4) return { error: "קוד שיוך קצר מדי (לפחות 4)" };
      if (this.one("SELECT id FROM accounts WHERE enroll_code=?", code)) return { error: "קוד השיוך כבר בשימוש" };
    }
    const a = this.createAccountRow({ ...f, email, enroll_code: code || undefined });
    return { ok: true, id: a.id, enroll_code: a.enroll_code };
  }

  updateAccount(id, patch) {
    const a = this.account(id);
    if (!a) return { error: "not found" };
    if ("name" in patch) this.sql.exec("UPDATE accounts SET name=? WHERE id=?", clip(patch.name, 80) || a.name, id);
    if ("phone" in patch) this.sql.exec("UPDATE accounts SET phone=? WHERE id=?", clip(patch.phone, 40), id);
    if ("device_limit" in patch) this.sql.exec("UPDATE accounts SET device_limit=? WHERE id=?", Math.max(0, patch.device_limit | 0), id);
    if ("disabled" in patch && a.role !== "super") this.sql.exec("UPDATE accounts SET disabled=? WHERE id=?", patch.disabled ? 1 : 0, id);
    if (patch.new_enroll) this.sql.exec("UPDATE accounts SET enroll_code=? WHERE id=?", randomCode(), id);
    if ("enroll_code" in patch) {
      const code = cleanEnroll(patch.enroll_code);
      if (code.length >= 4) {
        const clash = this.one("SELECT id FROM accounts WHERE enroll_code=? AND id!=?", code, id);
        if (clash) return { error: "קוד השיוך כבר בשימוש" };
        this.sql.exec("UPDATE accounts SET enroll_code=? WHERE id=?", code, id);
      } else if (patch.enroll_code) {
        return { error: "קוד שיוך קצר מדי (לפחות 4)" };
      }
    }
    if ("policy_template" in patch) {
      let t = null;
      if (patch.policy_template) { try { t = JSON.stringify(this.cleanTemplate(patch.policy_template)); } catch {} }
      this.sql.exec("UPDATE accounts SET policy_template=? WHERE id=?", t, id);
    }
    if (patch.pass_hash) this.sql.exec("UPDATE accounts SET pass_hash=?, pass_salt=? WHERE id=?", patch.pass_hash, patch.pass_salt, id);
    if (patch.clear_pass) this.sql.exec("UPDATE accounts SET pass_hash=NULL, pass_salt=NULL WHERE id=?", id);
    return { ok: true };
  }

  touchLogin(id) {
    this.sql.exec("UPDATE accounts SET last_login=? WHERE id=?", Date.now(), id);
  }

  deleteAccount(id) {
    const a = this.account(id);
    if (!a) return { error: "not found" };
    if (a.role === "super") return { error: "אי אפשר למחוק את המנהל הראשי" };
    // Its devices become unassigned (the super admin can reassign them).
    this.sql.exec("UPDATE devices SET account_id=NULL WHERE account_id=?", id);
    this.sql.exec("DELETE FROM accounts WHERE id=?", id);
    return { ok: true };
  }

  accountByEnroll(code) {
    code = String(code || "").trim();
    if (!code) return null;
    return this.one("SELECT * FROM accounts WHERE enroll_code=? AND disabled=0", code);
  }

  // ownership
  deviceAccount(id) {
    const d = this.one("SELECT account_id FROM devices WHERE id=?", id);
    return d ? d.account_id : undefined;
  }

  owns(id, acct) {
    if (!acct) return false;
    if (acct.role === "super") return !!this.one("SELECT id FROM devices WHERE id=?", id);
    return !!this.one("SELECT id FROM devices WHERE id=? AND account_id=?", id, acct.id);
  }

  setReleaseCode(id, code) {
    code = String(code || "").replace(/[^0-9]/g, "").slice(0, 12);
    if (code.length < 4) return { error: "קוד קצר מדי (לפחות 4 ספרות)" };
    this.sql.exec("UPDATE devices SET release_code=? WHERE id=?", code, id);
    this.poke(id);
    return { ok: true };
  }

  /** Saves a device's current restrictions as an agent's install template. */
  setTemplateFromDevice(accountId, deviceId) {
    const a = this.account(accountId);
    const d = this.one("SELECT policy FROM devices WHERE id=?", deviceId);
    if (!a || !d) return { error: "not found" };
    const t = this.cleanTemplate(JSON.parse(d.policy));
    this.sql.exec("UPDATE accounts SET policy_template=? WHERE id=?", JSON.stringify(t), accountId);
    return { ok: true };
  }

  clearTemplate(accountId) {
    this.sql.exec("UPDATE accounts SET policy_template=NULL WHERE id=?", accountId);
    return { ok: true };
  }

  // ---------- named templates: reusable device‑setting presets ----------

  /** A template is visible to its owner and to any super admin. */
  templateVisible(acct, row) {
    return !!row && (acct.role === "super" || row.account_id === acct.id);
  }

  listTemplates(acct) {
    const rows = acct.role === "super"
      ? this.all("SELECT * FROM templates ORDER BY created_at DESC")
      : this.all("SELECT * FROM templates WHERE account_id=? ORDER BY created_at DESC", acct.id);
    const def = this.setting("default_template");
    return {
      default_id: def || null,
      templates: rows.map((r) => {
        let n = 0;
        try { n = Object.keys(JSON.parse(r.policy)).length; } catch {}
        return {
          id: r.id, name: r.name, created_at: r.created_at, account_id: r.account_id,
          owner: (this.account(r.account_id) || {}).name || null,
          keys: n, is_default: r.id === def,
        };
      }),
    };
  }

  insertTemplate(acct, name, policyObj) {
    const id = randomHex(8);
    this.sql.exec("INSERT INTO templates(id,account_id,name,policy,created_at) VALUES(?,?,?,?,?)",
      id, acct.id, (clip(name, 80) || "").trim() || "תבנית", JSON.stringify(policyObj), Date.now());
    return { ok: true, id };
  }

  /** Saves a device's current restrictions as a new named template. */
  createTemplateFromDevice(acct, deviceId, name) {
    if (!this.owns(deviceId, acct)) return { error: "המכשיר לא נמצא" };
    const d = this.one("SELECT policy FROM devices WHERE id=?", deviceId);
    if (!d) return { error: "not found" };
    return this.insertTemplate(acct, name, this.cleanTemplate(JSON.parse(d.policy)));
  }

  /** Refreshes an existing template from a device's current restrictions. */
  updateTemplateFromDevice(acct, id, deviceId) {
    const r = this.one("SELECT * FROM templates WHERE id=?", id);
    if (!this.templateVisible(acct, r)) return { error: "התבנית לא נמצאה" };
    if (!this.owns(deviceId, acct)) return { error: "המכשיר לא נמצא" };
    const d = this.one("SELECT policy FROM devices WHERE id=?", deviceId);
    if (!d) return { error: "not found" };
    this.sql.exec("UPDATE templates SET policy=? WHERE id=?",
      JSON.stringify(this.cleanTemplate(JSON.parse(d.policy))), id);
    return { ok: true };
  }

  renameTemplate(acct, id, name) {
    const r = this.one("SELECT * FROM templates WHERE id=?", id);
    if (!this.templateVisible(acct, r)) return { error: "התבנית לא נמצאה" };
    this.sql.exec("UPDATE templates SET name=? WHERE id=?", (clip(name, 80) || "").trim() || r.name, id);
    return { ok: true };
  }

  deleteTemplate(acct, id) {
    const r = this.one("SELECT * FROM templates WHERE id=?", id);
    if (!this.templateVisible(acct, r)) return { error: "התבנית לא נמצאה" };
    this.sql.exec("DELETE FROM templates WHERE id=?", id);
    if (this.setting("default_template") === id) this.sql.exec("DELETE FROM settings WHERE key='default_template'");
    return { ok: true };
  }

  /** Applies a template's restrictions to a device and pushes them. */
  applyTemplate(acct, id, deviceId) {
    const r = this.one("SELECT * FROM templates WHERE id=?", id);
    if (!this.templateVisible(acct, r)) return { error: "התבנית לא נמצאה" };
    if (!this.owns(deviceId, acct)) return { error: "המכשיר לא נמצא" };
    let t = {};
    try { t = JSON.parse(r.policy); } catch {}
    return this.setPolicy(deviceId, t);
  }

  /** Marks (or clears) the template every brand‑new device starts from. Super only. */
  setDefaultTemplate(acct, id) {
    if (acct.role !== "super") return { error: "forbidden" };
    if (id) {
      if (!this.one("SELECT id FROM templates WHERE id=?", id)) return { error: "התבנית לא נמצאה" };
      this.setSetting("default_template", id);
    } else {
      this.sql.exec("DELETE FROM settings WHERE key='default_template'");
    }
    return { ok: true };
  }

  assignDevice(id, accountId) {
    if (accountId && !this.account(accountId)) return { error: "חשבון לא קיים" };
    this.sql.exec("UPDATE devices SET account_id=? WHERE id=?", accountId || null, id);
    return { ok: true };
  }

  // ---------- email codes ----------

  /** Stores a login code (hashed) for an email. Caller sends it. */
  setEmailCode(email, codeHash) {
    email = String(email).trim().toLowerCase();
    this.sql.exec(
      "INSERT INTO email_codes(email,code_hash,exp,tries,sent_at) VALUES(?,?,?,0,?) ON CONFLICT(email) DO UPDATE SET code_hash=excluded.code_hash, exp=excluded.exp, tries=0, sent_at=excluded.sent_at",
      email, codeHash, Date.now() + 10 * 60 * 1000, Date.now()
    );
  }

  canSendCode(email) {
    const r = this.one("SELECT sent_at FROM email_codes WHERE email=?", String(email).trim().toLowerCase());
    return !r || Date.now() - r.sent_at > 30 * 1000; // at most one code every 30s
  }

  checkEmailCode(email, codeHash) {
    email = String(email).trim().toLowerCase();
    const r = this.one("SELECT * FROM email_codes WHERE email=?", email);
    if (!r || r.exp < Date.now()) return false;
    if (r.tries >= 6) return false;
    if (r.code_hash !== codeHash) {
      this.sql.exec("UPDATE email_codes SET tries=tries+1 WHERE email=?", email);
      return false;
    }
    this.sql.exec("DELETE FROM email_codes WHERE email=?", email);
    return true;
  }

  sendToDevice(id, text) {
    return this.setPolicy(id, { admin_reply: String(text || "").slice(0, 3000) });
  }

  // return the owning account + super emails, for notifying on a new message
  notifyEmails(deviceAccountId) {
    const out = [];
    const sup = this.one("SELECT email FROM accounts WHERE role='super' LIMIT 1");
    if (sup && sup.email) out.push(sup.email);
    if (deviceAccountId) {
      const a = this.account(deviceAccountId);
      if (a && a.email && out.indexOf(a.email) < 0) out.push(a.email);
    }
    return out;
  }

  // ---------- contact messages ----------

  addMessage(m) {
    const now = Date.now();
    this.sql.exec(
      "INSERT INTO messages(account_id,device_id,from_name,from_contact,text,created_at) VALUES(?,?,?,?,?,?)",
      m.account_id || null, m.device_id || null, clip(m.from_name, 80), clip(m.from_contact, 120), clip(m.text, 3000), now
    );
    if (m.device_id) {
      this.sql.exec(
        "INSERT INTO chat(account_id,device_id,sender,text,created_at,seen_device,seen_admin) VALUES(?,?,?,?,?,1,0)",
        m.account_id || null, m.device_id, "device", clip(m.text, 3000), now
      );
    }
    return { ok: true };
  }

  // ---------- support chat (two-way thread per device) ----------

  /** The device fetches its own thread; admin messages get marked seen. */
  deviceThread(dev, after) {
    const rows = this.all(
      "SELECT id,sender,text,created_at FROM chat WHERE device_id=? AND id>? ORDER BY id LIMIT 300",
      dev.id, after | 0
    );
    this.sql.exec("UPDATE chat SET seen_device=1 WHERE device_id=? AND sender='admin' AND seen_device=0", dev.id);
    return { messages: rows };
  }

  /** The manager sends a message to a device (from the panel). */
  chatSendAdmin(acct, deviceId, text) {
    const dev = this.one("SELECT * FROM devices WHERE id=?", deviceId);
    if (!dev) return { error: "not found" };
    if (acct.role !== "super" && dev.account_id !== acct.id) return { error: "forbidden" };
    const t = clip(String(text || "").trim(), 3000);
    if (!t) return { error: "empty" };
    this.sql.exec(
      "INSERT INTO chat(account_id,device_id,sender,text,created_at,seen_device,seen_admin) VALUES(?,?,?,?,?,0,1)",
      dev.account_id || null, dev.id, "admin", t, Date.now()
    );
    // Legacy field so an older device still surfaces the latest reply.
    this.setPolicy(dev.id, { admin_reply: t });
    return { ok: true };
  }

  /** The list of conversations for the panel, with the last line and unread count. */
  chatConversations(acct) {
    const mine = acct.role === "super" ? "" : "WHERE c.account_id=?";
    const args = acct.role === "super" ? [] : [acct.id];
    const rows = this.all(
      `SELECT c.device_id,
              d.name AS device_name, a.name AS account_name,
              (SELECT text FROM chat x WHERE x.device_id=c.device_id ORDER BY x.id DESC LIMIT 1) AS last_text,
              (SELECT sender FROM chat x WHERE x.device_id=c.device_id ORDER BY x.id DESC LIMIT 1) AS last_sender,
              (SELECT created_at FROM chat x WHERE x.device_id=c.device_id ORDER BY x.id DESC LIMIT 1) AS last_at,
              (SELECT COUNT(*) FROM chat x WHERE x.device_id=c.device_id AND x.sender='device' AND x.seen_admin=0) AS unread
       FROM chat c
       LEFT JOIN devices d ON d.id=c.device_id
       LEFT JOIN accounts a ON a.id=c.account_id
       ${mine}
       GROUP BY c.device_id
       ORDER BY last_at DESC LIMIT 200`,
      ...args
    );
    const unread = rows.reduce((n, r) => n + (r.unread || 0), 0);
    return { conversations: rows, unread };
  }

  /** The panel opens one device's thread; device messages get marked seen. */
  chatThread(acct, deviceId) {
    const dev = this.one("SELECT * FROM devices WHERE id=?", deviceId);
    if (!dev) return { error: "not found" };
    if (acct.role !== "super" && dev.account_id !== acct.id) return { error: "forbidden" };
    const rows = this.all("SELECT id,sender,text,created_at FROM chat WHERE device_id=? ORDER BY id LIMIT 500", dev.id);
    this.sql.exec("UPDATE chat SET seen_admin=1 WHERE device_id=? AND sender='device' AND seen_admin=0", dev.id);
    return { device_id: dev.id, device_name: dev.name, messages: rows };
  }

  listMessages(acct) {
    const where = acct.role === "super" ? "" : "WHERE m.account_id=?";
    const args = acct.role === "super" ? [] : [acct.id];
    const rows = this.all(
      `SELECT m.*, d.name AS device_name, a.name AS account_name FROM messages m
       LEFT JOIN devices d ON d.id=m.device_id LEFT JOIN accounts a ON a.id=m.account_id ${where} ORDER BY m.id DESC LIMIT 200`,
      ...args
    );
    return { messages: rows, unread: this.one(`SELECT COUNT(*) AS n FROM messages m ${where} ${where ? "AND" : "WHERE"} m.read=0`, ...args).n };
  }

  markMessage(id, acct, reply) {
    const m = this.one("SELECT * FROM messages WHERE id=?", id | 0);
    if (!m) return { error: "not found" };
    if (acct.role !== "super" && m.account_id !== acct.id) return { error: "forbidden" };
    if (reply != null) {
      this.sql.exec("UPDATE messages SET read=1, reply=?, replied_at=? WHERE id=?", clip(reply, 3000), Date.now(), id | 0);
      if (m.device_id) this.setPolicy(m.device_id, { admin_reply: clip(reply, 3000) });
    } else {
      this.sql.exec("UPDATE messages SET read=1 WHERE id=?", id | 0);
    }
    return { ok: true };
  }

  /** The release devices should run: the pinned one, or the newest when auto-publish is on. */
  publishedRelease() {
    const pinned = this.setting("published_version");
    if (this.setting("auto_publish", "1") === "1" || !pinned) {
      return this.one("SELECT * FROM releases ORDER BY version_code DESC LIMIT 1");
    }
    return this.one("SELECT * FROM releases WHERE version_code=?", Number(pinned));
  }

  // ---------- admin login throttling (the password is short) ----------

  loginAllowed(ip) {
    const now = Date.now();
    for (const key of ["ip:" + ip, "all"]) {
      const r = this.one("SELECT * FROM login_fail WHERE key=?", key);
      if (!r) continue;
      const limit = key === "all" ? 30 : 5;
      if (now - r.since > 15 * 60 * 1000) {
        this.sql.exec("DELETE FROM login_fail WHERE key=?", key);
      } else if (r.count >= limit) {
        return false;
      }
    }
    return true;
  }

  loginFailed(ip) {
    const now = Date.now();
    for (const key of ["ip:" + ip, "all"]) {
      this.sql.exec(
        "INSERT INTO login_fail(key,count,since) VALUES(?,1,?) ON CONFLICT(key) DO UPDATE SET count=count+1",
        key, now
      );
    }
  }

  loginOk(ip) {
    this.sql.exec("DELETE FROM login_fail WHERE key=?", "ip:" + ip);
  }

  // ---------- live connection to devices ----------

  /** WebSocket from a device: the server tells it "sync" the moment something changes. */
  async fetch(req) {
    if (req.headers.get("upgrade") !== "websocket") return new Response("expected websocket", { status: 426 });
    // The panel watching a device screen (the worker already checked the admin login).
    const sm = new URL(req.url).pathname.match(/\/api\/admin\/screen\/([A-Za-z0-9-]+)$/);
    if (sm) {
      const id = sm[1];
      if (!this.one("SELECT id FROM devices WHERE id=?", id)) return new Response("not found", { status: 404 });
      const pair = new WebSocketPair();
      this.ctx.acceptWebSocket(pair[1], ["admin:" + id]);
      pair[1].serializeAttachment({ admin: id, at: Date.now() });
      return new Response(null, { status: 101, webSocket: pair[0] });
    }
    const auth = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
    const d = await this.authDevice(req.headers.get("x-device-id"), auth);
    if (!d) return new Response("unauthorized", { status: 401 });
    for (const old of this.ctx.getWebSockets(d.id)) {
      try {
        old.close(1000, "replaced");
      } catch {
        // gone
      }
    }
    const pair = new WebSocketPair();
    this.ctx.acceptWebSocket(pair[1], [d.id]);
    pair[1].serializeAttachment({ at: Date.now() });
    this.sql.exec("UPDATE devices SET last_seen=? WHERE id=?", Date.now(), d.id);
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  toDevice(id, msg) {
    for (const ws of this.ctx.getWebSockets(id)) {
      try {
        ws.send(msg);
      } catch {
        // closed
      }
    }
  }

  /** Relays between the panel and the device: screen frames up, taps and keys down. */
  webSocketMessage(ws, msg) {
    const att = ws.deserializeAttachment() || {};
    if (att.admin) {
      if (typeof msg === "string" && msg.length < 4000) this.toDevice(att.admin, msg);
      return;
    }
    const id = this.ctx.getTags(ws)[0];
    if (!id || id.startsWith("admin:")) return;
    for (const a of this.ctx.getWebSockets("admin:" + id)) {
      try {
        a.send(msg);
      } catch {
        // closed
      }
    }
  }

  webSocketClose(ws, code) {
    try {
      ws.close(code === 1005 ? 1000 : code, "bye");
    } catch {
      // already closed
    }
    const att = ws.deserializeAttachment() || {};
    if (att.admin) {
      // Stop the screen when nobody watches any more.
      const left = this.ctx.getWebSockets("admin:" + att.admin).filter((x) => x !== ws && x.readyState === 1);
      if (!left.length) {
        this.toDevice(att.admin, JSON.stringify({ t: "screen", on: false }));
        this.toDevice(att.admin, JSON.stringify({ t: "camera", on: false }));
      }
    }
  }

  webSocketError(ws) {
    this.webSocketClose(ws, 1011);
  }

  /** Live = an open socket that answered a "ping" in the last 100 seconds (a sleeping car unit stops pinging). */
  connected(id) {
    const now = Date.now();
    for (const ws of this.ctx.getWebSockets(id)) {
      const ping = this.ctx.getWebSocketAutoResponseTimestamp(ws);
      const at = (ws.deserializeAttachment() || {}).at || 0;
      if (Math.max(ping ? ping.getTime() : 0, at) > now - 100 * 1000) return true;
    }
    return false;
  }

  pokeAll() {
    for (const ws of this.ctx.getWebSockets()) {
      try {
        ws.send("sync");
      } catch {
        // closed
      }
    }
  }

  poke(id) {
    for (const ws of this.ctx.getWebSockets(id)) {
      try {
        ws.send("sync");
      } catch {
        // closed
      }
    }
  }

  // ---------- device API ----------

  async register(body, ip) {
    const id = clip(body.deviceId, 64);
    if (!id || !/^[A-Za-z0-9-]{8,64}$/.test(id)) return { error: "bad device id" };
    const token = randomHex(32);
    const now = Date.now();
    const name = clip(body.name, 60) || clip(body.model, 40) || "מכשיר";
    // An enrollment code ties the device to an agent's account.
    const enroll = this.accountByEnroll(body.enroll);
    const existing = this.one("SELECT id, account_id FROM devices WHERE id=?", id);
    if (existing) {
      // A reinstall: needs approval again, keeps its name history and apps.
      this.sql.exec(
        `UPDATE devices SET token_hash=?, name=?, model=?, manufacturer=?, android=?, sdk=?, version_code=?, version_name=?,
         status='pending', approved_at=NULL, last_seen=?, ip=?, apps_hash=NULL WHERE id=?`,
        await sha256(token), name, clip(body.model, 60), clip(body.manufacturer, 60), clip(body.android, 20), body.sdk | 0,
        body.versionCode | 0, clip(body.versionName, 30), now, ip, id
      );
      // Keep its existing owner; set one only if it had none and a code was given.
      if (enroll && !existing.account_id) this.sql.exec("UPDATE devices SET account_id=? WHERE id=?", enroll.id, id);
      this.sql.exec("DELETE FROM commands WHERE device_id=? AND done_at IS NULL", id);
    } else {
      const count = this.one("SELECT COUNT(*) AS n FROM devices WHERE status='pending'").n;
      if (count >= 50) return { error: "too many pending devices" };
      let startPolicy = { ...DEFAULT_POLICY };
      if (enroll && enroll.policy_template) {
        try { startPolicy = { ...DEFAULT_POLICY, ...JSON.parse(enroll.policy_template) }; } catch {}
      } else {
        // No agent template: fall back to the global default template, if one is set.
        const def = this.setting("default_template");
        if (def) {
          const r = this.one("SELECT policy FROM templates WHERE id=?", def);
          if (r) { try { startPolicy = { ...DEFAULT_POLICY, ...JSON.parse(r.policy) }; } catch {} }
        }
      }
      this.sql.exec(
        `INSERT INTO devices(id, token_hash, name, model, manufacturer, android, sdk, version_code, version_name, status, policy,
         release_code, created_at, last_seen, ip, account_id) VALUES(?,?,?,?,?,?,?,?,?,'pending',?,?,?,?,?,?)`,
        id, await sha256(token), name, clip(body.model, 60), clip(body.manufacturer, 60), clip(body.android, 20), body.sdk | 0,
        body.versionCode | 0, clip(body.versionName, 30), JSON.stringify(startPolicy), releaseCode(), now, now, ip, enroll ? enroll.id : null
      );
    }
    return { token, status: "pending", name };
  }

  async authDevice(id, token) {
    if (!id || !token) return null;
    const d = this.one("SELECT * FROM devices WHERE id=?", String(id));
    if (!d) return null;
    if (d.token_hash !== (await sha256(String(token)))) return null;
    return d;
  }

  async sync(id, token, body, ip) {
    const d = await this.authDevice(id, token);
    if (!d) return { status: "unknown" };
    const now = Date.now();

    this.sql.exec(
      `UPDATE devices SET last_seen=?, ip=?, version_code=?, version_name=?, is_owner=?, last_error=? WHERE id=?`,
      now, ip, body.versionCode | 0, clip(body.versionName, 30), body.isOwner ? 1 : 0, clip(body.error, 500), d.id
    );

    if (body.info && typeof body.info === "object") {
      this.sql.exec("UPDATE devices SET info=? WHERE id=?", JSON.stringify(body.info).slice(0, 8000), d.id);
    }
    const loc = body.location;
    if (loc && typeof loc.lat === "number" && typeof loc.lng === "number") {
      const at = Math.min(Number(loc.time) || now, now);
      this.sql.exec("UPDATE devices SET loc=? WHERE id=?", JSON.stringify({ lat: loc.lat, lng: loc.lng, acc: loc.acc, speed: loc.speed, at }), d.id);
      const last = this.one("SELECT at FROM locations WHERE device_id=? ORDER BY at DESC LIMIT 1", d.id);
      if (!last || at > last.at) {
        this.sql.exec("INSERT INTO locations(device_id,lat,lng,acc,speed,at) VALUES(?,?,?,?,?,?)", d.id, loc.lat, loc.lng, Number(loc.acc) || null, Number(loc.speed) || null, at);
        this.sql.exec("DELETE FROM locations WHERE device_id=? AND at < ?", d.id, now - 7 * 86400 * 1000);
      }
    }

    // Which domains each app asked for (from the firewall).
    if (Array.isArray(body.dns)) {
      for (const e of body.dns.slice(0, 600)) {
        if (!e || !e.domain) continue;
        this.sql.exec(
          `INSERT INTO dns_stats(device_id,pkg,domain,n,blocked,last) VALUES(?,?,?,?,?,?)
           ON CONFLICT(device_id,pkg,domain) DO UPDATE SET n=n+excluded.n, blocked=excluded.blocked, last=excluded.last`,
          d.id, clip(e.pkg || "?", 200), clip(e.domain, 253), e.n | 0, e.blocked ? 1 : 0, now
        );
      }
      this.sql.exec("DELETE FROM dns_stats WHERE device_id=? AND last < ?", d.id, now - 14 * 86400 * 1000);
    }

    // Changes made on the device's own management screen (only when the admin allowed it).
    if (Array.isArray(body.localChanges)) {
      // Dial codes work on every device; only logged here.
      for (const ch of body.localChanges.slice(0, 50)) {
        if (ch && ch.type === "dial") this.logLocal(d.id, "קוד חיוג: " + (ch.action === "off" ? "השבית" : "הפעיל") + " " + clip(ch.name || "", 60), now);
      }
    }
    if (Array.isArray(body.localChanges) && body.localChanges.length) {
      const pol = { ...DEFAULT_POLICY, ...JSON.parse(d.policy) };
      if (d.status === "active" && pol.local_admin) {
        for (const ch of body.localChanges.slice(0, 200)) {
          if (ch && ch.type === "apps" && Array.isArray(ch.pkgs)) {
            this.setApps(d.id, ch.pkgs.slice(0, 500), ch.state, true);
            this.logLocal(d.id, (ch.state === "allowed" ? "התיר" : "חסם") + " " + (ch.label || ch.pkgs.join(", ")), now);
          } else if (ch && ch.type === "policy" && ch.patch && typeof ch.patch === "object") {
            const patch = {};
            for (const k of Object.keys(ch.patch)) if (!ADMIN_ONLY.includes(k)) patch[k] = ch.patch[k];
            this.setPolicy(d.id, patch, true);
            this.logLocal(d.id, "שינה הגבלה: " + Object.keys(patch).map((k) => k + "=" + patch[k]).join(", "), now);
          }
        }
      }
    }

    // Results of commands the device ran.
    for (const r of Array.isArray(body.results) ? body.results.slice(0, 50) : []) {
      this.sql.exec(
        "UPDATE commands SET done_at=?, ok=?, result=? WHERE id=? AND device_id=?",
        now, r.ok ? 1 : 0, clip(r.out, 2000), r.id | 0, d.id
      );
      // A finished install tells which package the library file holds.
      if (r.ok && r.pkg) {
        const c = this.one("SELECT type, args FROM commands WHERE id=? AND device_id=?", r.id | 0, d.id);
        if (c && c.type === "install") {
          const a = JSON.parse(c.args || "{}");
          this.updateLibrary(a.file, { pkg: r.pkg });
          this.sql.exec(
            `INSERT INTO apps(device_id,pkg,label,system,launcher,state,installed,first_seen) VALUES(?,?,?,0,1,'allowed',1,?)
             ON CONFLICT(device_id,pkg) DO UPDATE SET state='allowed'`, d.id, clip(r.pkg, 200), a.name || r.pkg, now);
        }
      }
    }

    // Installed apps (sent only when the list changed).
    let needApps = false;
    if (Array.isArray(body.apps)) {
      this.saveApps(d, body.apps.slice(0, 1500), now);
      this.sql.exec("UPDATE devices SET apps_hash=? WHERE id=?", clip(body.appsHash, 80), d.id);
    } else if (body.appsHash && body.appsHash !== d.apps_hash) {
      needApps = true;
    }

    const fresh = this.one("SELECT * FROM devices WHERE id=?", d.id);
    const res = { status: fresh.status, name: fresh.name, needApps, interval: this.connected(d.id) ? 300 : 60 };

    if (fresh.status === "active") {
      const policy = { ...DEFAULT_POLICY, ...JSON.parse(fresh.policy) };
      const apps = this.all("SELECT pkg, state FROM apps WHERE device_id=?", d.id);
      res.policy = {
        ...policy,
        allowed: apps.filter((a) => a.state === "allowed").map((a) => a.pkg),
        blocked: apps.filter((a) => a.state === "blocked").map((a) => a.pkg),
        releaseHash: await sha256(d.id + ":" + fresh.release_code),
        localPinHash: policy.local_pin ? await sha256(d.id + ":pin:" + policy.local_pin) : null,
      };
      delete res.policy.local_pin;
      // Branding / support messages: global defaults unless this device overrides them.
      const brand = this.effectiveBrand(policy);
      res.policy.org_name = brand.org_name;
      res.policy.support_short = brand.support_short;
      res.policy.support_long = brand.support_long;
      res.policy.lock_info = brand.lock_info;
      delete res.policy.brand_mode;
      // Dial codes go to the device only as hashes.
      res.policy.dialCodes = [];
      for (const g of policy.dial_codes || []) {
        res.policy.dialCodes.push({
          name: g.name, pkgs: g.pkgs,
          off: await sha256(d.id + ":dial:" + g.off), on: await sha256(d.id + ":dial:" + g.on),
        });
      }
      delete res.policy.dial_codes;
      // Momentary commands make no sense hours later (a ring at night): they expire after 10 minutes.
      this.sql.exec(
        `UPDATE commands SET done_at=?, ok=0, result='פג תוקף: המכשיר לא היה מחובר' WHERE device_id=? AND done_at IS NULL AND created_at < ?
         AND type IN ('ring','say','wake','lock','open_url','locate','message','launch','volume','stop_ring','brightness')`,
        now, d.id, now - 10 * 60 * 1000
      );
      const cmds = this.all(
        "SELECT id, type, args FROM commands WHERE device_id=? AND done_at IS NULL AND (sent_at IS NULL OR sent_at < ?) ORDER BY id LIMIT 10",
        d.id, now - 5 * 60 * 1000
      );
      for (const c of cmds) this.sql.exec("UPDATE commands SET sent_at=? WHERE id=?", now, c.id);
      res.commands = cmds.map((c) => ({ id: c.id, type: c.type, args: c.args ? JSON.parse(c.args) : {} }));
    }

    // Icons the panel does not have yet (apps with a launcher icon first).
    const missing = this.all(
      `SELECT a.pkg FROM apps a LEFT JOIN icons i ON i.pkg=a.pkg
       WHERE a.device_id=? AND a.installed=1 AND i.pkg IS NULL ORDER BY a.launcher DESC, a.system LIMIT 40`, d.id
    ).map((r) => r.pkg);
    if (missing.length) res.needIcons = missing;

    if (fresh.status === "active" || fresh.status === "pending") {
      const rel = this.publishedRelease();
      if (rel && rel.version_code > (body.versionCode | 0)) {
        res.update = { versionCode: rel.version_code, versionName: rel.version_name, sha256: rel.sha256, path: `/mdm/apk/${rel.version_code}.apk` };
      }
    }
    return res;
  }

  saveApps(d, apps, now) {
    // The first list a device sends is what it had before management: all of it stays allowed.
    const first = this.one("SELECT COUNT(*) AS n FROM apps WHERE device_id=?", d.id).n === 0;
    const approved = d.status === "active" && d.approved_at && !first;
    const policy = { ...DEFAULT_POLICY, ...JSON.parse(d.policy) };
    const seen = new Set();
    for (const a of apps) {
      const pkg = clip(a.pkg, 200);
      if (!pkg || seen.has(pkg)) continue;
      seen.add(pkg);
      const exists = this.one("SELECT state, disabled FROM apps WHERE device_id=? AND pkg=?", d.id, pkg);
      if (exists && a.disabled && !exists.disabled && exists.state === "allowed") {
        this.sql.exec("UPDATE apps SET state='blocked' WHERE device_id=? AND pkg=?", d.id, pkg);
      }
      if (exists) {
        this.sql.exec(
          "UPDATE apps SET label=?, system=?, launcher=MAX(launcher, ?), disabled=?, installed=1 WHERE device_id=? AND pkg=?",
          clip(a.label, 100), a.system ? 1 : 0, a.launcher ? 1 : 0, a.disabled ? 1 : 0, d.id, pkg
        );
      } else {
        // Apps that were there before approval are allowed. Later ones wait for the admin.
        const state = a.disabled ? "blocked" : approved && policy.approve_new ? "pending" : "allowed";
        this.sql.exec(
          "INSERT INTO apps(device_id,pkg,label,system,launcher,state,installed,first_seen,disabled) VALUES(?,?,?,?,?,?,1,?,?)",
          d.id, pkg, clip(a.label, 100), a.system ? 1 : 0, a.launcher ? 1 : 0, state, now, a.disabled ? 1 : 0
        );
      }
    }
    for (const r of this.all("SELECT pkg FROM apps WHERE device_id=? AND installed=1", d.id)) {
      if (!seen.has(r.pkg)) this.sql.exec("UPDATE apps SET installed=0 WHERE device_id=? AND pkg=?", d.id, r.pkg);
    }
  }

  /** Which of these packages this device really has (icons are accepted only for those). */
  devicePkgs(id, pkgs) {
    const out = [];
    for (const p of pkgs.slice(0, 60)) {
      if (this.one("SELECT 1 AS x FROM apps WHERE device_id=? AND pkg=?", id, String(p))) out.push(String(p));
    }
    return out;
  }

  /** The device downloaded an update file (shown in the panel to see updates moving). */
  async updateDownloaded(id, token, vc) {
    const d = await this.authDevice(id, token);
    if (!d) return;
    this.sql.exec("UPDATE devices SET upd=? WHERE id=?", JSON.stringify({ vc, at: Date.now() }), d.id);
  }

  iconsSaved(pkgs) {
    const now = Date.now();
    for (const p of pkgs) this.sql.exec("INSERT INTO icons(pkg,at) VALUES(?,?) ON CONFLICT(pkg) DO UPDATE SET at=excluded.at", p, now);
    return { ok: true };
  }

  dnsStats(id) {
    return { rows: this.all("SELECT pkg, domain, n, blocked, last FROM dns_stats WHERE device_id=? ORDER BY last DESC LIMIT 3000", id) };
  }

  // ---------- admin API ----------

  listDevices(acct) {
    const now = Date.now();
    const scope = acct && acct.role !== "super" ? "WHERE d.account_id=?" : "";
    const args = acct && acct.role !== "super" ? [acct.id] : [];
    const rows = this.all(`
      SELECT d.id, d.name, d.model, d.manufacturer, d.android, d.version_code, d.version_name, d.status, d.is_owner,
             d.created_at, d.approved_at, d.last_seen, d.last_error, d.info, d.loc, d.policy, d.account_id,
             (SELECT name FROM accounts a WHERE a.id=d.account_id) AS account_name,
             (SELECT COUNT(*) FROM apps a WHERE a.device_id=d.id AND a.state='pending' AND a.installed=1) AS pending_apps,
             (SELECT COUNT(*) FROM apps a WHERE a.device_id=d.id AND a.state='blocked' AND a.installed=1) AS blocked_apps
      FROM devices d ${scope} ORDER BY (d.status='pending') DESC, d.name`, ...args);
    const rel = this.publishedRelease();
    return {
      devices: rows.map((r) => ({
        ...r,
        info: r.info ? JSON.parse(r.info) : null,
        loc: r.loc ? JSON.parse(r.loc) : null,
        policy: undefined,
        local_admin: !!JSON.parse(r.policy || "{}").local_admin,
        online: this.connected(r.id) || (!!r.last_seen && now - r.last_seen < ONLINE_MS), live: this.connected(r.id) })),
      published: rel ? { versionCode: rel.version_code, versionName: rel.version_name } : null,
      is_super: !acct || acct.role === "super",
    };
  }

  getDevice(id) {
    const d = this.one("SELECT * FROM devices WHERE id=?", id);
    if (!d) return null;
    delete d.token_hash;
    d.policy = { ...DEFAULT_POLICY, ...JSON.parse(d.policy) };
    d.live = this.connected(id);
    d.online = d.live || (!!d.last_seen && Date.now() - d.last_seen < ONLINE_MS);
    d.info = d.info ? JSON.parse(d.info) : null;
    d.upd = d.upd ? JSON.parse(d.upd) : null;
    d.loc = d.loc ? JSON.parse(d.loc) : null;
    const track = this.all("SELECT lat, lng, at FROM locations WHERE device_id=? AND at > ? ORDER BY at", id, Date.now() - 86400 * 1000);
    const apps = this.all(
      "SELECT pkg, label, system, launcher, disabled, state, installed, first_seen FROM apps WHERE device_id=? ORDER BY installed DESC, launcher DESC, label COLLATE NOCASE",
      id
    );
    const commands = this.all("SELECT * FROM commands WHERE device_id=? ORDER BY id DESC LIMIT 20", id);
    if (d.account_id) {
      const acc = this.account(d.account_id);
      d.account = acc ? { id: acc.id, name: acc.name, device_limit: acc.device_limit } : null;
    }
    d.release_code_val = d.release_code;
    d.snapshot_at = this.hasSnapshot(id);
    return { device: d, apps, commands, track };
  }

  approve(id) {
    const d = this.one("SELECT account_id, status FROM devices WHERE id=?", id);
    if (!d) return { error: "not found" };
    // Enforce the agent's device limit (0 = unlimited; the super admin has no limit).
    if (d.account_id) {
      const acc = this.account(d.account_id);
      if (acc && acc.role !== "super" && acc.device_limit > 0) {
        const active = this.one("SELECT COUNT(*) AS n FROM devices WHERE account_id=? AND status='active' AND id!=?", d.account_id, id).n;
        if (active >= acc.device_limit) return { error: `הגעת למגבלת המכשירים (${acc.device_limit}). צור קשר עם המנהל כדי להגדיל.` };
      }
    }
    const r = this.sql.exec("UPDATE devices SET status='active', approved_at=? WHERE id=? AND status!='active'", Date.now(), id);
    this.poke(id);
    return { ok: r.rowsWritten > 0 };
  }

  reject(id) {
    this.sql.exec("UPDATE devices SET status='rejected' WHERE id=?", id);
    this.poke(id);
    return { ok: true };
  }

  rename(id, name) {
    name = clip(name, 60);
    if (!name) return { error: "שם ריק" };
    this.sql.exec("UPDATE devices SET name=? WHERE id=?", name, id);
    this.poke(id);
    return { ok: true };
  }

  logLocal(id, text, now) {
    this.sql.exec(
      "INSERT INTO commands(device_id,type,args,created_at,sent_at,done_at,ok,result) VALUES(?,?,?,?,?,?,1,?)",
      id, "local", JSON.stringify({ text: clip(text, 300) }), now, now, now, "בוצע במכשיר"
    );
  }

  /** The org/support messages a device should actually get: its own override, nothing, or the global defaults. */
  effectiveBrand(policy) {
    const mode = policy.brand_mode || "inherit";
    if (mode === "none") return { org_name: "", support_short: "", support_long: "", lock_info: "" };
    if (mode === "custom") return {
      org_name: policy.org_name || "", support_short: policy.support_short || "",
      support_long: policy.support_long || "", lock_info: policy.lock_info || "",
    };
    const cfg = this.getConfig();
    return {
      org_name: cfg.dev_org_name || "", support_short: cfg.dev_support_short || "",
      support_long: cfg.dev_support_long || "", lock_info: cfg.dev_lock_info || "",
    };
  }

  setPolicy(id, patch, fromDevice) {
    const d = this.one("SELECT policy FROM devices WHERE id=?", id);
    if (!d) return { error: "not found" };
    const p = { ...DEFAULT_POLICY, ...JSON.parse(d.policy) };
    for (const k of Object.keys(DEFAULT_POLICY)) {
      if (!(k in patch)) continue;
      if (POLICY_LISTS.includes(k)) p[k] = cleanList(k, patch[k]);
      else if (POLICY_STRINGS.includes(k)) p[k] = (clip(patch[k], k === "dns_block" ? 20000 : (k === "support_long" ? 4000 : 500)) || "").trim();
      else if (POLICY_INTS[k]) p[k] = clampInt(patch[k], POLICY_INTS[k], DEFAULT_POLICY[k]);
      else p[k] = !!patch[k];
    }
    this.sql.exec("UPDATE devices SET policy=? WHERE id=?", JSON.stringify(p), id);
    // Apps put in the kiosk must not stay blocked.
    if ("kiosk_apps" in patch) {
      for (const pkg of p.kiosk_apps) this.sql.exec("UPDATE apps SET state='allowed' WHERE device_id=? AND pkg=?", id, pkg);
    }
    if (!fromDevice) this.poke(id);
    return { ok: true, policy: p };
  }

  setApps(id, pkgs, state, fromDevice, snapshot) {
    if (!["allowed", "blocked"].includes(state)) return { error: "bad state" };
    if (snapshot) this.snapshotApps(id);
    for (const pkg of pkgs.slice(0, 2000)) {
      this.sql.exec("UPDATE apps SET state=? WHERE device_id=? AND pkg=?", state, id, String(pkg));
    }
    if (!fromDevice) this.poke(id);
    return { ok: true };
  }

  /** Saves every app's current state, so a bulk change can be undone. */
  snapshotApps(id) {
    const rows = this.all("SELECT pkg, state FROM apps WHERE device_id=?", id);
    this.setSetting("snap:" + id, JSON.stringify({ at: Date.now(), apps: rows }));
  }

  hasSnapshot(id) {
    const r = this.setting("snap:" + id);
    if (!r) return null;
    try { return JSON.parse(r).at; } catch { return null; }
  }

  undoApps(id) {
    const r = this.setting("snap:" + id);
    if (!r) return { error: "אין גיבוי לשחזור" };
    let snap;
    try { snap = JSON.parse(r); } catch { return { error: "הגיבוי פגום" }; }
    for (const a of snap.apps) this.sql.exec("UPDATE apps SET state=? WHERE device_id=? AND pkg=?", a.state, id, a.pkg);
    this.sql.exec("DELETE FROM settings WHERE key=?", "snap:" + id);
    this.poke(id);
    return { ok: true };
  }

  /** Copies the restrictions (and, if asked, which apps are blocked) from one device to others. */
  copySettings(fromId, targets, withApps) {
    const src = this.one("SELECT policy FROM devices WHERE id=?", fromId);
    if (!src) return { error: "not found" };
    const blocked = this.all("SELECT pkg FROM apps WHERE device_id=? AND state='blocked'", fromId).map((r) => r.pkg);
    const allowed = this.all("SELECT pkg FROM apps WHERE device_id=? AND state='allowed'", fromId).map((r) => r.pkg);
    let n = 0;
    for (const t of (targets || []).slice(0, 100)) {
      if (t === fromId || !this.one("SELECT id FROM devices WHERE id=?", t)) continue;
      this.sql.exec("UPDATE devices SET policy=? WHERE id=?", src.policy, t);
      if (withApps) {
        for (const pkg of blocked) this.sql.exec("UPDATE apps SET state='blocked' WHERE device_id=? AND pkg=?", t, pkg);
        for (const pkg of allowed) this.sql.exec("UPDATE apps SET state='allowed' WHERE device_id=? AND pkg=? AND state!='allowed'", t, pkg);
      }
      this.poke(t);
      n++;
    }
    return { ok: true, count: n };
  }

  addCommand(id, type, args) {
    if (!["lock", "wake", "reboot", "message", "release", "refresh", "install", "uninstall", "launch", "clear_data", "locate", "add_wifi", "remove_wifi", "add_apn", "remove_apn", "lock_local", "enable_app", "update_now", "enable_remote", "volume", "ring", "stop_ring", "say", "open_url", "wifi_on", "wifi_off", "bt_on", "bt_off", "brightness", "screen_timeout", "timezone"].includes(type)) return { error: "bad command" };
    if (type === "install") {
      const f = this.one("SELECT * FROM library WHERE id=?", String(args && args.file));
      if (!f) return { error: "הקובץ לא נמצא" };
      args = { file: f.id, path: `/mdm/lib/${f.id}.apk`, sha256: f.sha256, pkg: f.pkg, name: f.name };
      // Installing an app on purpose also allows it.
      if (f.pkg) {
        this.sql.exec(
          `INSERT INTO apps(device_id,pkg,label,system,launcher,state,installed,first_seen) VALUES(?,?,?,0,1,'allowed',0,?)
           ON CONFLICT(device_id,pkg) DO UPDATE SET state='allowed'`, id, f.pkg, f.name, Date.now());
      }
    }
    if (!this.one("SELECT id FROM devices WHERE id=?", id)) return { error: "not found" };
    this.sql.exec(
      "INSERT INTO commands(device_id,type,args,created_at) VALUES(?,?,?,?)",
      id, type, args ? JSON.stringify(args) : null, Date.now()
    );
    this.poke(id);
    return { ok: true };
  }

  deleteDevice(id) {
    this.sql.exec("DELETE FROM apps WHERE device_id=?", id);
    this.sql.exec("DELETE FROM commands WHERE device_id=?", id);
    this.sql.exec("DELETE FROM dns_stats WHERE device_id=?", id);
    this.sql.exec("DELETE FROM locations WHERE device_id=?", id);
    this.sql.exec("DELETE FROM devices WHERE id=?", id);
    return { ok: true };
  }

  // ---------- releases ----------

  addRelease(r) {
    this.sql.exec(
      `INSERT INTO releases(version_code,version_name,size,sha256,notes,created_at) VALUES(?,?,?,?,?,?)
       ON CONFLICT(version_code) DO UPDATE SET version_name=excluded.version_name, size=excluded.size, sha256=excluded.sha256, notes=excluded.notes, created_at=excluded.created_at`,
      r.versionCode, clip(r.versionName, 30), r.size, r.sha256, clip(r.notes, 500), Date.now()
    );
    this.pokeAll(); // devices check for the new version right away
    return { ok: true };
  }

  listReleases() {
    const rel = this.publishedRelease();
    return {
      releases: this.all("SELECT * FROM releases ORDER BY version_code DESC LIMIT 30"),
      autoPublish: this.setting("auto_publish", "1") === "1",
      published: rel ? rel.version_code : null,
    };
  }

  deleteRelease(versionCode) {
    this.sql.exec("DELETE FROM releases WHERE version_code=?", versionCode | 0);
    // If the published pin pointed here, fall back to auto-publish (newest).
    if (String(this.setting("published_version", "")) === String(versionCode | 0)) {
      this.setSetting("auto_publish", "1");
    }
    this.pokeAll();
    return { ok: true };
  }

  publish(versionCode, auto) {
    if (auto) {
      this.setSetting("auto_publish", "1");
    } else {
      if (!this.one("SELECT 1 AS x FROM releases WHERE version_code=?", versionCode | 0)) return { error: "not found" };
      this.setSetting("auto_publish", "0");
      this.setSetting("published_version", versionCode | 0);
    }
    this.pokeAll();
    return { ok: true };
  }

  // ---------- library of APKs to install remotely ----------

  addLibrary(f) {
    this.sql.exec(
      "INSERT INTO library(id,name,pkg,version,size,sha256,created_at) VALUES(?,?,?,?,?,?,?)",
      f.id, clip(f.name, 100), clip(f.pkg, 200), clip(f.version, 40), f.size, f.sha256, Date.now()
    );
    return { ok: true, id: f.id };
  }

  listLibrary() {
    return { files: this.all("SELECT * FROM library ORDER BY created_at DESC") };
  }

  updateLibrary(id, patch) {
    if (patch.pkg) this.sql.exec("UPDATE library SET pkg=? WHERE id=? AND pkg IS NULL", clip(patch.pkg, 200), id);
    if (patch.name) this.sql.exec("UPDATE library SET name=? WHERE id=?", clip(patch.name, 100), id);
    return { ok: true };
  }

  deleteLibrary(id) {
    this.sql.exec("DELETE FROM library WHERE id=?", id);
    return { ok: true };
  }

  latestRelease() {
    return this.publishedRelease();
  }
}
