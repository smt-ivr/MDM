// Kiosk mode: lock the device to chosen apps, and choose what stays reachable.
import { html, useState } from '../lib.js';
import { AppPick, Button, Icon, Toggle, confirm, toast, toastError } from '../ui.js';
import { labelOf } from './_shared.js';

const FEATURES = [
  ['kiosk_status', 'שורת מצב (שעה, סוללה)'],
  ['kiosk_power', 'תפריט כיבוי'],
  ['kiosk_home', 'כפתור בית (חוזר לקיוסק)'],
  ['kiosk_recents', 'כפתור אפליקציות אחרונות', 'דורש כפתור בית'],
  ['kiosk_notifications', 'מגירת התראות', 'דורש כפתור בית'],
];

export function KioskTab({ d, apps, savePolicy }) {
  const p = d.policy;
  const current = (p.kiosk_apps && p.kiosk_apps.length) ? p.kiosk_apps : (p.kiosk_pkg ? [p.kiosk_pkg] : []);
  const [sel, setSel] = useState(current);
  const on = current.length > 0;
  const save = (patch) => savePolicy(patch).catch(toastError);

  const apply = async () => {
    if (!sel.length) return toast('לא נבחרו אפליקציות', 'error');
    if (!(await confirm({ title: 'הפעלת קיוסק', body: `לנעול את המסך על ${sel.length} אפליקציות?`, confirmLabel: 'הפעלה' }))) return;
    await save({ kiosk_apps: sel, kiosk_pkg: '' }); toast('הקיוסק עודכן');
  };
  const off = async () => {
    if (!(await confirm({ title: 'כיבוי קיוסק', body: 'לכבות את מצב הקיוסק?', danger: true, confirmLabel: 'כיבוי' }))) return;
    await save({ kiosk_apps: [], kiosk_pkg: '' }); setSel([]); toast('הקיוסק כבוי');
  };

  return html`<div class="kiosk-tab">
    <div class=${'kiosk-status' + (on ? ' on' : '')}>
      <span class="kiosk-dot"><${Icon} name=${on ? 'check' : 'grid'} size=${18} /></span>
      <div><b>${on ? 'הקיוסק פעיל' : 'הקיוסק כבוי'}</b>
        ${on && html`<div class="muted small">${current.map((pk) => labelOf(apps, pk)).join(', ')}</div>`}
        <div class="muted small">המסך ננעל על האפליקציות הנבחרות בלבד. אפליקציה שתיבחר תותר ותופעל אוטומטית.</div></div>
    </div>

    <h4>אפליקציות בקיוסק</h4>
    <${AppPick} apps=${apps} value=${sel} onChange=${setSel} />

    <h4>מה מותר בזמן הקיוסק</h4>
    ${FEATURES.map(([key, label, hint]) => html`<${Toggle} key=${key} label=${label} hint=${hint}
      checked=${!!p[key]} onChange=${(v) => save({ [key]: v })} />`)}

    <div class="row" style="gap:8px;margin-top:14px">
      <${Button} kind="primary" onClick=${apply}>${on ? 'עדכון הקיוסק' : 'הפעלת קיוסק'}<//>
      ${on && html`<${Button} kind="danger" onClick=${off}>כיבוי הקיוסק<//>`}
    </div>
  </div>`;
}
