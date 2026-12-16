// Single device: header + tabbed detail (overview, apps, policy, commands, location, live screen).
import { api, siteUrl } from '../api.js';
import { html, navigate, timeAgo, fullDate, fileSize, useState } from '../lib.js';
import { Badge, Button, Field, FormModal, Icon, Input, Select, Spinner, ErrorBox, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';
import { AppsTab } from './device-apps.js';
import { PolicyTab } from './device-policy.js';
import { NetTab } from './device-net.js';
import { KioskTab } from './device-kiosk.js';
import { TimesTab } from './device-times.js';
import { CommandsTab } from './device-commands.js';
import { LocationTab } from './device-location.js';
import { ScreenTab } from './device-screen.js';
import { BrandTab } from './device-brand.js';

const NET = { wifi: 'Wi‑Fi', cellular: 'סלולרי', ethernet: 'כבל', other: 'רשת' };

export function DevicePage({ me, id }) {
  const { data, error, loading, reload, setData } = useLoad(() => api.get('/devices/' + id), [id]);
  const [tab, setTab] = useState('overview');

  if (loading && !data) return html`<div class="page"><${Spinner} /></div>`;
  if (error) return html`<div class="page"><${BackBar} /><${ErrorBox} error=${error} onRetry=${reload} /></div>`;
  const d = data.device;
  const patchPolicy = (p) => setData((s) => ({ ...s, device: { ...s.device, policy: { ...s.device.policy, ...p } } }));
  // Central policy save: posts the patch, then stores the authoritative policy the server returns
  // (important for list-folding patches like per-app protection).
  const savePolicy = async (partial) => {
    const r = await api.post(`/devices/${id}/policy`, partial);
    if (r && r.policy) setData((s) => ({ ...s, device: { ...s.device, policy: r.policy } }));
    else patchPolicy(partial);
    toast(d.live ? 'נשמר ונשלח למכשיר' : 'נשמר · יגיע בהתחברות');
    return r?.policy;
  };

  const TABS = [
    ['overview', 'סקירה', 'home'],
    ['apps', 'אפליקציות', 'grid'],
    ['net', 'אינטרנט', 'shield'],
    ['kiosk', 'קיוסק', 'home'],
    ['times', 'זמנים וקודים', 'clock'],
    ['policy', 'הגבלות', 'settings'],
    ['brand', 'ארגון והודעות', 'shield'],
    ['commands', 'פקודות', 'play'],
    ['location', 'מיקום', 'pin'],
    ['screen', 'מסך חי', 'eye'],
  ];

  return html`<div class="page">
    <${BackBar} />
    <${DeviceHeader} d=${d} me=${me} reload=${reload} setData=${setData} />

    <div class="tabs">
      ${TABS.map(([k, label, icon]) => html`<button key=${k} class=${'tab' + (tab === k ? ' active' : '')} onClick=${() => setTab(k)}>
        <${Icon} name=${icon} size=${16} /><span>${label}</span></button>`)}
    </div>

    <div class="tab-body">
      ${tab === 'overview' && html`<${Overview} d=${d} me=${me} reload=${reload} patchPolicy=${patchPolicy} />`}
      ${tab === 'apps' && html`<${AppsTab} id=${id} d=${d} apps=${data.apps} savePolicy=${savePolicy} reload=${reload} />`}
      ${tab === 'net' && html`<${NetTab} id=${id} d=${d} apps=${data.apps} savePolicy=${savePolicy} />`}
      ${tab === 'kiosk' && html`<${KioskTab} d=${d} apps=${data.apps} savePolicy=${savePolicy} />`}
      ${tab === 'times' && html`<${TimesTab} d=${d} apps=${data.apps} savePolicy=${savePolicy} />`}
      ${tab === 'policy' && html`<${PolicyTab} id=${id} d=${d} apps=${data.apps} savePolicy=${savePolicy} reload=${reload} />`}
      ${tab === 'brand' && html`<${BrandTab} d=${d} savePolicy=${savePolicy} />`}
      ${tab === 'commands' && html`<${CommandsTab} id=${id} d=${d} commands=${data.commands} reload=${reload} />`}
      ${tab === 'location' && html`<${LocationTab} id=${id} d=${d} track=${data.track} reload=${reload} />`}
      ${tab === 'screen' && html`<${ScreenTab} id=${id} d=${d} />`}
    </div>
  </div>`;
}

const BackBar = () => html`<button class="back" onClick=${() => navigate('/devices')}>
  <${Icon} name="chevron" size=${18} /><span>כל המכשירים</span></button>`;

function DeviceHeader({ d, me, reload, setData }) {
  const [editName, setEditName] = useState(false);
  const [assign, setAssign] = useState(false);

  const act = async (action, label) => {
    try { await api.post(`/devices/${d.id}/${action}`); toast(label); reload(); }
    catch (err) { toastError(err); }
  };
  const remove = async () => {
    if (!(await confirm({ title: 'מחיקת מכשיר', body: `למחוק לצמיתות את "${d.name}"? הפעולה אינה הפיכה.`, danger: true, confirmLabel: 'מחיקה' }))) return;
    try { await api.del('/devices/' + d.id); toast('המכשיר נמחק'); navigate('/devices'); }
    catch (err) { toastError(err); }
  };

  const tone = d.status === 'pending' ? 'warn' : d.online ? 'success' : 'neutral';
  const statusText = d.status === 'pending' ? 'ממתין לאישור' : d.status === 'rejected' ? 'נדחה' : d.online ? (d.live ? 'מחובר כעת' : 'פעיל') : 'לא מקוון';
  const nf = d.info?.filter;

  return html`<div class="device-header">
    <div class="dh-top">
      <span class=${'dot dot-' + tone} />
      <div class="dh-title">
        <h1>${d.name || 'מכשיר ללא שם'}
          <button class="icon-btn" title="שינוי שם" onClick=${() => setEditName(true)}><${Icon} name="edit" size=${15} /></button>
        </h1>
        <div class="dh-sub">${[d.manufacturer, d.model].filter(Boolean).join(' ')} · אנדרואיד ${d.android || '?'} · אפליקציה ${d.version_name || '?'}</div>
      </div>
      <div class="dh-badges">
        <${Badge} tone=${tone}>${statusText}<//>
        ${nf && html`<${Badge} tone="info">רשת: ${nf}<//>`}
        ${!d.is_owner && html`<${Badge} tone="danger">לא מנהל מכשיר<//>`}
      </div>
    </div>

    <div class="dh-actions">
      ${d.status === 'pending' && html`
        <${Button} kind="primary" icon="check" onClick=${() => act('approve', 'המכשיר אושר')}>אישור<//>
        <${Button} kind="ghost" icon="close" onClick=${() => act('reject', 'המכשיר נדחה')}>דחייה<//>`}
      ${me.is_super && html`<${Button} kind="ghost" icon="swap" onClick=${() => setAssign(true)}>שיוך לסוכן<//>`}
      <${Button} kind="ghost" icon="refresh" onClick=${() => act('refresh', 'רענון נשלח')}>רענון נתונים<//>
      <span class="grow" />
      <${Button} kind="danger" icon="trash" onClick=${remove}>מחיקה<//>
    </div>

    ${editName && html`<${FormModal} title="שינוי שם המכשיר" initial=${{ name: d.name || '' }}
      onClose=${() => setEditName(false)}
      onSaved=${(_, v) => { setData((s) => ({ ...s, device: { ...s.device, name: v.name } })); toast('השם עודכן'); }}
      save=${(v) => api.post(`/devices/${d.id}/rename`, { name: v.name })}>
      ${({ values, set }) => html`<${Field} label="שם"><${Input} value=${values.name} onInput=${set('name')} /><//>`}
    <//>`}

    ${assign && html`<${AssignModal} d=${d} onClose=${() => setAssign(false)} reload=${reload} />`}
  </div>`;
}

function AssignModal({ d, onClose, reload }) {
  const { data } = useLoad(() => api.get('/accounts'), []);
  const accounts = (data?.accounts || []).filter((a) => a.role !== 'super');
  const options = [{ value: '', label: 'ללא שיוך (ניהול ראשי)' }, ...accounts.map((a) => ({ value: a.id, label: a.name + (a.email ? ` · ${a.email}` : '') }))];
  return html`<${FormModal} title="שיוך המכשיר לסוכן" initial=${{ account_id: d.account_id || '' }}
    onClose=${onClose} onSaved=${() => { toast('השיוך עודכן'); reload(); }}
    save=${(v) => api.post(`/devices/${d.id}/assign`, { account_id: v.account_id || null })}>
    ${({ values, set }) => html`<${Field} label="סוכן">
      <${Select} value=${values.account_id} options=${options} onChange=${set('account_id')} placeholder=${undefined} /><//>`}
  <//>`;
}

function Overview({ d, me, reload, patchPolicy }) {
  const i = d.info || {};
  const rows = [
    d.version_name && ['גרסת אפליקציה', `${d.version_name}${d.version_code ? ` (${d.version_code})` : ''}`],
    [d.manufacturer, d.model].filter(Boolean).length && ['דגם', [d.manufacturer, d.model].filter(Boolean).join(' ')],
    d.android && ['אנדרואיד', d.android],
    i.webview && ['מנוע דפדפן (WebView)', i.webview],
    i.abis && ['ארכיטקטורה', i.abis],
    i.securityPatch && ['עדכון אבטחה', i.securityPatch],
    i.battery != null && ['סוללה', `${i.battery}%${i.charging ? ' · בטעינה' : ''}`],
    i.net && ['רשת', (NET[i.net] || i.net) + (i.vpn ? ' · VPN' : '')],
    i.carrier && ['חברת סלולר', i.carrier + (i.roaming ? ' · בנדידה' : '') + (i.simCarrier ? ` (SIM: ${i.simCarrier})` : '')],
    i.noSim && ['כרטיס SIM', 'לא מזוהה כרטיס SIM'],
    i.ssid && ['רשת Wi‑Fi', i.ssid],
    i.ip && ['כתובת IP', i.ip],
    i.dns && ['DNS פרטי', i.dns],
    i.filter && ['סינון רשת', i.filter],
    (i.storageFree != null) && ['אחסון פנוי', `${fileSize(i.storageFree)} מתוך ${fileSize(i.storageTotal)}`],
    d.last_seen && ['נראה לאחרונה', fullDate(d.last_seen)],
    d.approved_at && ['אושר', fullDate(d.approved_at)],
    ['נרשם', fullDate(d.created_at)],
    ['מזהה', d.id.slice(0, 12)],
  ].filter(Boolean);

  return html`<div class="overview">
    ${d.last_error && html`<div class="alert alert-error"><b>שגיאה אחרונה:</b> ${d.last_error}</div>`}

    <div class="info-card">
      <div class="info-grid">
        ${rows.map(([k, v]) => html`<div class="kv"><span class="k">${k}</span><span class="v" dir="auto">${v}</span></div>`)}
      </div>
    </div>

    <${AdminMessage} d=${d} patchPolicy=${patchPolicy} />
    <${ContactToggle} d=${d} patchPolicy=${patchPolicy} />
    <${ReleaseCode} d=${d} reload=${reload} />
  </div>`;
}

function ContactToggle({ d, patchPolicy }) {
  const on = d.policy?.allow_contact !== false;
  const set = async (v) => {
    try { await api.post(`/devices/${d.id}/policy`, { allow_contact: v }); patchPolicy({ allow_contact: v }); toast(v ? 'הצ׳אט מהמכשיר מופעל' : 'הצ׳אט מהמכשיר נחסם'); }
    catch (err) { toastError(err); }
  };
  return html`<div class="info-card">
    <h3><${Icon} name="chat" size=${16} /> צ׳אט תמיכה מהמכשיר</h3>
    <${Toggle} label="אפשר למשתמש לשלוח הודעות למנהל"
      hint="כיבוי חוסם את הצ׳אט במכשיר — הכפתור נעלם והשליחה נדחית."
      checked=${on} onChange=${set} />
  </div>`;
}

function AdminMessage({ d, patchPolicy }) {
  const [text, setText] = useState(d.policy?.admin_reply || '');
  const [busy, setBusy] = useState(false);
  const save = async () => {
    setBusy(true);
    try { await api.post(`/devices/${d.id}/policy`, { admin_reply: text }); patchPolicy({ admin_reply: text }); toast('ההודעה נשמרה ותוצג במכשיר'); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };
  return html`<div class="info-card">
    <h3><${Icon} name="chat" size=${16} /> הודעה קבועה למכשיר</h3>
    <p class="muted small">תוצג בתוך האפליקציה למשתמש המכשיר. לשיחה דו‑כיוונית השתמשו בצ׳אט התמיכה.</p>
    <textarea class="input" rows="2" value=${text} onInput=${(e) => setText(e.currentTarget.value)} placeholder="לדוגמה: לפניות דחופות התקשרו 03‑0000000" />
    <div class="row-end"><${Button} kind="primary" small loading=${busy} onClick=${save}>שמירה<//></div>
  </div>`;
}

function ReleaseCode({ d, reload }) {
  const [code, setCode] = useState(d.release_code_val || '');
  const [busy, setBusy] = useState(false);
  const save = async () => {
    setBusy(true);
    try { await api.post(`/devices/${d.id}/release_code`, { code }); toast('קוד השחרור עודכן'); reload(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };
  return html`<div class="info-card">
    <h3><${Icon} name="key" size=${16} /> קוד שחרור</h3>
    <p class="muted small">קוד המאפשר הסרת ההגנה מהמכשיר. השאירו ריק כדי לבטל.</p>
    <div class="row">
      <${Input} dir="ltr" value=${code} onInput=${setCode} placeholder="ללא קוד" />
      <${Button} kind="primary" small loading=${busy} onClick=${save}>שמירה<//>
    </div>
  </div>`;
}
