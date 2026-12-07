// Apps on a device: icons, status chips, bulk allow/block, and a full per-app detail modal.
import { api } from '../api.js';
import { html, norm, useMemo, useState } from '../lib.js';
import { AppIcon, Badge, Button, Empty, Icon, Modal, Search, Spinner, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';
import { PROT, protOf, protPatch, hasNet, netPatch } from './_shared.js';

const STATE_TONE = { allowed: 'success', blocked: 'danger', pending: 'warn' };
const STATE_TEXT = { allowed: 'מותרת', blocked: 'חסומה', pending: 'ממתינה' };

export function AppsTab({ id, d, apps, savePolicy, reload }) {
  const policy = d.policy;
  const [q, setQ] = useState('');
  const [filter, setFilter] = useState('visible');
  const [busy, setBusy] = useState(null);
  const [detail, setDetail] = useState(null); // pkg

  const installed = useMemo(() => apps.filter((a) => a.installed), [apps]);
  const counts = useMemo(() => ({
    visible: installed.filter((a) => a.launcher || a.disabled || (a.state !== 'allowed' && !a.system)).length,
    pending: installed.filter((a) => a.state === 'pending').length,
    blocked: installed.filter((a) => a.state === 'blocked').length,
    all: installed.length,
  }), [installed]);

  const shown = useMemo(() => {
    const nq = norm(q);
    return installed.filter((a) => {
      if (nq && !(norm(a.label).includes(nq) || norm(a.pkg).includes(nq))) return false;
      if (filter === 'visible') return a.launcher || a.disabled || (a.state !== 'allowed' && !a.system);
      if (filter === 'pending') return a.state === 'pending';
      if (filter === 'blocked') return a.state === 'blocked';
      return true;
    }).sort((a, b) => (b.launcher - a.launcher) || String(a.label).localeCompare(b.label, 'he'));
  }, [installed, q, filter]);

  const setState = async (pkgs, state) => {
    setBusy(pkgs.join());
    try { await api.post(`/devices/${id}/apps`, { pkgs, state, bulk: pkgs.length > 1 }); reload(); }
    catch (err) { toastError(err); } finally { setBusy(null); }
  };
  const command = async (type, args, msg) => {
    try { await api.post(`/devices/${id}/command`, { type, args: args || null }); toast(msg || (d.live ? 'נשלח למכשיר' : 'נשלח · יבוצע בהתחברות')); }
    catch (err) { toastError(err); }
  };
  const undo = async () => {
    if (!(await confirm({ title: 'ביטול פעולה', body: 'לשחזר את מצב האפליקציות לפני הפעולה הקבוצתית האחרונה?', confirmLabel: 'שחזור' }))) return;
    try { await api.post(`/devices/${id}/undo_apps`); toast('שוחזר'); reload(); } catch (err) { toastError(err); }
  };

  const pending = installed.filter((a) => a.state === 'pending');
  const FILTERS = [['visible', 'עם אייקון'], ['pending', 'ממתינות'], ['blocked', 'חסומות'], ['all', 'הכול']];

  return html`<div class="apps-tab">
    ${d.status !== 'active' && html`<div class="alert alert-info">החסימות יופעלו לאחר אישור המכשיר.</div>`}
    ${pending.length > 0 && html`<div class="bulk-bar">
      <span><b>${pending.length}</b> אפליקציות חדשות ממתינות</span><span class="grow" />
      <${Button} kind="primary" small onClick=${() => setState(pending.map((a) => a.pkg), 'allowed')}>אישור הכול<//>
      <${Button} kind="danger" small onClick=${() => setState(pending.map((a) => a.pkg), 'blocked')}>חסימת הכול<//>
    </div>`}

    <div class="toolbar">
      <${Search} value=${q} onInput=${setQ} placeholder="חיפוש אפליקציה…" />
      <div class="segmented">
        ${FILTERS.map(([k, label]) => html`<button key=${k} class=${filter === k ? 'on' : ''} onClick=${() => setFilter(k)}>
          ${label}${counts[k] ? html` <span class="seg-count">${counts[k]}</span>` : ''}</button>`)}
      </div>
    </div>

    <div class="row" style="gap:8px;flex-wrap:wrap;margin-bottom:8px">
      <span class="muted small grow">שינוי מגיע למכשיר מיד.</span>
      ${d.snapshot_at && html`<${Button} kind="ghost" small icon="history" onClick=${undo}>ביטול פעולה אחרונה<//>`}
      <${Button} kind="ghost" small onClick=${() => { if (shown.length) setState(shown.map((a) => a.pkg), 'allowed'); }}>אפשר את המוצגות<//>
      <${Button} kind="ghost" small onClick=${() => { if (shown.length) setState(shown.map((a) => a.pkg), 'blocked'); }}>חסום את המוצגות<//>
    </div>

    ${shown.length === 0 ? html`<${Empty} icon="grid" title="אין אפליקציות להצגה" />` : html`
      <div class="app-list">
        ${shown.map((a) => html`<${AppRow} key=${a.pkg} a=${a} policy=${policy} info=${d.info || {}}
          busy=${busy === a.pkg} onState=${(st) => setState([a.pkg], st)} onDetail=${() => setDetail(a.pkg)}
          onEnable=${() => command('enable_app', { pkg: a.pkg }, 'נשלח: הפעלת ' + (a.label || a.pkg))} />`)}
      </div>`}

    ${detail && html`<${AppDetail} id=${id} pkg=${detail} d=${d} apps=${apps}
      savePolicy=${savePolicy} setState=${setState} command=${command} reload=${reload} onClose=${() => setDetail(null)} />`}
  </div>`;
}

function AppRow({ a, policy, info, busy, onState, onDetail, onEnable }) {
  const chips = [];
  if (protOf(policy, a.pkg, 'no_uninstall_apps')) chips.push('לא ניתן להסיר');
  if (!hasNet(policy, a.pkg)) chips.push('בלי אינטרנט');
  if ((policy.kiosk_apps || []).includes(a.pkg)) chips.push('בקיוסק');
  if ((info.dialBlocked || []).includes(a.pkg)) chips.push('מושבתת בקוד');

  return html`<div class="app-row">
    <${AppIcon} pkg=${a.pkg} label=${a.label} size=${36} />
    <div class="app-id">
      <b>${a.label || a.pkg}</b>
      <small dir="ltr" class="muted">${a.pkg}</small>
      <div class="app-tags">
        ${a.state !== 'allowed' ? html`<${Badge} tone=${STATE_TONE[a.state]}>${STATE_TEXT[a.state]}<//>` : null}
        ${a.system ? html`<${Badge} tone="neutral">מערכת<//>` : null}
        ${a.disabled ? html`<${Badge} tone="warn">מושבתת<//>` : null}
        ${chips.map((c) => html`<span class="chip-tag">${c}</span>`)}
      </div>
    </div>
    <div class="app-controls">
      ${a.disabled && html`<${Button} kind="ghost" small onClick=${onEnable}>הפעל<//>`}
      <div class="seg2">
        <button class=${'seg2-a' + (a.state === 'allowed' ? ' on' : '')} disabled=${busy} onClick=${() => onState('allowed')}>מותרת</button>
        <button class=${'seg2-b' + (a.state !== 'allowed' ? ' on' : '')} disabled=${busy} onClick=${() => onState('blocked')}>חסומה</button>
      </div>
      <${Button} kind="ghost" small icon="chevron" onClick=${onDetail} aria-label="פרטים" />
    </div>
  </div>`;
}

function AppDetail({ id, pkg, d, apps, savePolicy, setState, command, reload, onClose }) {
  const a = apps.find((x) => x.pkg === pkg) || { pkg, label: pkg, state: 'allowed' };
  const policy = d.policy;
  const fw = policy.firewall && policy.net_mode !== 'all';
  const rules = (policy.app_rules || []).filter((r) => r.pkg === pkg);
  const times = (policy.schedules || []).filter((r) => (r.pkgs || []).includes(pkg) || (r.pkgs || []).includes('*'));
  const dns = useLoad(() => policy.firewall ? api.get(`/devices/${id}/dns`) : Promise.resolve({ rows: [] }), [id]);
  const dnsRows = ((dns.data?.rows) || []).filter((x) => x.pkg === pkg).sort((x, y) => y.n - x.n).slice(0, 30);

  const uninstall = async () => {
    if (!(await confirm({ title: 'הסרת אפליקציה', body: `להסיר את "${a.label || pkg}" מהמכשיר?`, danger: true, confirmLabel: 'הסרה' }))) return;
    command('uninstall', { pkg }, 'נשלח להסרה'); onClose();
  };
  const clearData = async () => {
    if (!(await confirm({ title: 'ניקוי נתונים', body: `למחוק את כל הנתונים של "${a.label || pkg}"?`, danger: true, confirmLabel: 'ניקוי' }))) return;
    command('clear_data', { pkg }, 'נשלח ניקוי נתונים');
  };

  return html`<${Modal} title=${a.label || pkg} onClose=${onClose}>
    <div class="appd-head">
      <${AppIcon} pkg=${pkg} label=${a.label} size=${52} />
      <div><div dir="ltr" class="muted small">${pkg}</div>
        <div class="app-tags">
          ${a.state !== 'allowed' ? html`<${Badge} tone=${STATE_TONE[a.state]}>${STATE_TEXT[a.state]}<//>` : html`<${Badge} tone="success">מותרת<//>`}
          ${a.system ? html`<${Badge} tone="neutral">מערכת<//>` : null}
          ${!a.installed ? html`<${Badge} tone="danger">הוסרה<//>` : null}
        </div></div>
    </div>

    <h4>מצב</h4>
    <div class="seg2 wide">
      <button class=${'seg2-a' + (a.state === 'allowed' ? ' on' : '')} onClick=${() => setState([pkg], 'allowed')}>מותרת</button>
      <button class=${'seg2-b' + (a.state !== 'allowed' ? ' on' : '')} onClick=${() => setState([pkg], 'blocked')}>חסומה</button>
    </div>

    <h4>הגנה</h4>
    ${PROT.map(([key, label, hint]) => html`<${Toggle} key=${key} label=${label} hint=${hint}
      checked=${protOf(policy, pkg, key)} onChange=${(on) => savePolicy(protPatch(policy, pkg, key, on))} />`)}

    <h4>אינטרנט</h4>
    ${fw
      ? html`<${Toggle} label="גישה לאינטרנט" checked=${hasNet(policy, pkg)}
          onChange=${(on) => savePolicy(netPatch(policy, pkg, on))} />`
      : html`<p class="muted small">${policy.firewall ? 'לכל האפליקציות יש אינטרנט (לשונית אינטרנט).' : 'חומת האש כבויה (לשונית אינטרנט).'}</p>`}
    ${rules.map((r) => html`<p class="muted small">${r.mode === 'only' ? 'רק: ' : 'חסום: '}<code dir="ltr">${r.domains}</code></p>`)}
    ${dnsRows.length > 0 && html`<details class="appd-dns"><summary class="muted small">כתובות שהאפליקציה פנתה אליהן (${dnsRows.length})</summary>
      ${dnsRows.map((x) => html`<div class="muted small"><code dir="ltr">${x.domain}</code>${x.blocked ? ' (חסום)' : ''}</div>`)}</details>`}

    ${times.length > 0 && html`<div class="appd-times"><h4>זמנים</h4>
      ${times.map((r) => html`<p class="muted small">${r.name || ''} ${r.mode === 'only' ? 'פתוח' : 'חסום'} <span dir="ltr">${r.from}–${r.to}</span></p>`)}
    </div>`}

    <h4>פעולות</h4>
    <div class="row" style="gap:8px;flex-wrap:wrap">
      ${a.installed && html`<${Button} kind="secondary" small icon="play" onClick=${() => command('launch', { pkg })}>פתיחה<//>`}
      ${a.installed && html`<${Button} kind="ghost" small icon="refresh" onClick=${clearData}>ניקוי נתונים<//>`}
      ${a.installed && !a.system && html`<${Button} kind="ghost" small icon="trash" onClick=${uninstall}>הסרה<//>`}
      ${a.disabled && html`<${Button} kind="primary" small onClick=${() => command('enable_app', { pkg }, 'נשלח: הפעלה')}>הפעלה במכשיר<//>`}
    </div>
  <//>`;
}
