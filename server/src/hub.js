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
  // managing from the device itself
  local_admin: false, // a management screen inside the app, behind a PIN
  local_pin: "",
  block_location_config: false, // turning location off
};

const POLICY_STRINGS = ["kiosk_pkg", "wifi_allowed", "vpn_pkg", "private_dns", "proxy", "local_pin"];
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
      CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT);
      CREATE TABLE IF NOT EXISTS login_fail (key TEXT PRIMARY KEY, count INTEGER, since INTEGER);
    `);
    // Columns added after the first version.
    for (const col of ["info TEXT", "loc TEXT"]) {
      try {
        this.sql.exec("ALTER TABLE devices ADD COLUMN " + col);
      } catch {
        // already there
      }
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

  webSocketMessage() {}

  webSocketClose(ws, code) {
    try {
      ws.close(code === 1005 ? 1000 : code, "bye");
    } catch {
      // already closed
    }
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
    const existing = this.one("SELECT id FROM devices WHERE id=?", id);
    if (existing) {
      // A reinstall: needs approval again, keeps its name history and apps.
      this.sql.exec(
        `UPDATE devices SET token_hash=?, name=?, model=?, manufacturer=?, android=?, sdk=?, version_code=?, version_name=?,
         status='pending', approved_at=NULL, last_seen=?, ip=?, apps_hash=NULL WHERE id=?`,
        await sha256(token), name, clip(body.model, 60), clip(body.manufacturer, 60), clip(body.android, 20), body.sdk | 0,
        body.versionCode | 0, clip(body.versionName, 30), now, ip, id
      );
      this.sql.exec("DELETE FROM commands WHERE device_id=? AND done_at IS NULL", id);
    } else {
      const count = this.one("SELECT COUNT(*) AS n FROM devices WHERE status='pending'").n;
      if (count >= 50) return { error: "too many pending devices" };
      this.sql.exec(
        `INSERT INTO devices(id, token_hash, name, model, manufacturer, android, sdk, version_code, version_name, status, policy,
         release_code, created_at, last_seen, ip) VALUES(?,?,?,?,?,?,?,?,?,'pending',?,?,?,?,?)`,
        id, await sha256(token), name, clip(body.model, 60), clip(body.manufacturer, 60), clip(body.android, 20), body.sdk | 0,
        body.versionCode | 0, clip(body.versionName, 30), JSON.stringify(DEFAULT_POLICY), releaseCode(), now, now, ip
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
      this.sql.exec("UPDATE devices SET info=? WHERE id=?", JSON.stringify(body.info).slice(0, 2000), d.id);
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

    // Changes made on the device's own management screen (only when the admin allowed it).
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
      const exists = this.one("SELECT state FROM apps WHERE device_id=? AND pkg=?", d.id, pkg);
      if (exists) {
        this.sql.exec(
          "UPDATE apps SET label=?, system=?, launcher=MAX(launcher, ?), installed=1 WHERE device_id=? AND pkg=?",
          clip(a.label, 100), a.system ? 1 : 0, a.launcher ? 1 : 0, d.id, pkg
        );
      } else {
        // Apps that were there before approval are allowed. Later ones wait for the admin.
        const state = approved && policy.approve_new ? "pending" : "allowed";
        this.sql.exec(
          "INSERT INTO apps(device_id,pkg,label,system,launcher,state,installed,first_seen) VALUES(?,?,?,?,?,?,1,?)",
          d.id, pkg, clip(a.label, 100), a.system ? 1 : 0, a.launcher ? 1 : 0, state, now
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

  iconsSaved(pkgs) {
    const now = Date.now();
    for (const p of pkgs) this.sql.exec("INSERT INTO icons(pkg,at) VALUES(?,?) ON CONFLICT(pkg) DO UPDATE SET at=excluded.at", p, now);
    return { ok: true };
  }

  // ---------- admin API ----------

  listDevices() {
    const now = Date.now();
    const rows = this.all(`
      SELECT d.id, d.name, d.model, d.manufacturer, d.android, d.version_code, d.version_name, d.status, d.is_owner,
             d.created_at, d.approved_at, d.last_seen, d.last_error, d.info, d.loc, d.policy,
             (SELECT COUNT(*) FROM apps a WHERE a.device_id=d.id AND a.state='pending' AND a.installed=1) AS pending_apps,
             (SELECT COUNT(*) FROM apps a WHERE a.device_id=d.id AND a.state='blocked' AND a.installed=1) AS blocked_apps
      FROM devices d ORDER BY (d.status='pending') DESC, d.name`);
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
    d.loc = d.loc ? JSON.parse(d.loc) : null;
    const track = this.all("SELECT lat, lng, at FROM locations WHERE device_id=? AND at > ? ORDER BY at", id, Date.now() - 86400 * 1000);
    const apps = this.all(
      "SELECT pkg, label, system, launcher, state, installed, first_seen FROM apps WHERE device_id=? ORDER BY installed DESC, launcher DESC, label COLLATE NOCASE",
      id
    );
    const commands = this.all("SELECT * FROM commands WHERE device_id=? ORDER BY id DESC LIMIT 20", id);
    return { device: d, apps, commands, track };
  }

  approve(id) {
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

  setPolicy(id, patch, fromDevice) {
    const d = this.one("SELECT policy FROM devices WHERE id=?", id);
    if (!d) return { error: "not found" };
    const p = { ...DEFAULT_POLICY, ...JSON.parse(d.policy) };
    for (const k of Object.keys(DEFAULT_POLICY)) {
      if (!(k in patch)) continue;
      p[k] = POLICY_STRINGS.includes(k) ? (clip(patch[k], 500) || "").trim() : !!patch[k];
    }
    this.sql.exec("UPDATE devices SET policy=? WHERE id=?", JSON.stringify(p), id);
    if (!fromDevice) this.poke(id);
    return { ok: true, policy: p };
  }

  setApps(id, pkgs, state, fromDevice) {
    if (!["allowed", "blocked"].includes(state)) return { error: "bad state" };
    for (const pkg of pkgs.slice(0, 2000)) {
      this.sql.exec("UPDATE apps SET state=? WHERE device_id=? AND pkg=?", state, id, String(pkg));
    }
    if (!fromDevice) this.poke(id);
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
    if (!["lock", "wake", "reboot", "message", "release", "refresh", "install", "uninstall", "launch", "clear_data", "locate", "add_wifi", "remove_wifi", "lock_local"].includes(type)) return { error: "bad command" };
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
