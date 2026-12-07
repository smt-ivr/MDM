// Time rules (apps open/blocked by hour & day) + dial codes + icon hiding.
import { html, useState } from '../lib.js';
import { AppPick, Button, Field, Icon, Input, Select, Toggle, confirm, toast, toastError } from '../ui.js';
import { labelOf } from './_shared.js';

const DAYS = ['א׳', 'ב׳', 'ג׳', 'ד׳', 'ה׳', 'ו׳', 'ש׳'];
const EMERGENCY = /^(100|101|102|104|110|112|911|999)$/;

export function TimesTab({ d, apps, savePolicy }) {
  const p = d.policy;
  const save = (patch) => savePolicy(patch).catch(toastError);
  return html`<div class="times-tab">
    <${Schedules} apps=${apps} rules=${p.schedules || []} save=${save} />
    <${DialCodes} apps=${apps} d=${d} save=${save} />
    <${HideSection} p=${p} save=${save} />
  </div>`;
}

function Schedules({ apps, rules, save }) {
  const [name, setName] = useState('');
  const [mode, setMode] = useState('block');
  const [from, setFrom] = useState('22:00');
  const [to, setTo] = useState('07:00');
  const [days, setDays] = useState([0, 1, 2, 3, 4, 5, 6]);
  const [pkgs, setPkgs] = useState([]);

  const toggleDay = (i) => setDays((s) => s.includes(i) ? s.filter((x) => x !== i) : [...s, i]);
  const add = () => {
    if (!pkgs.length) return toast('לא נבחרו אפליקציות', 'error');
    if (!days.length) return toast('לא נבחרו ימים', 'error');
    const r = { name: name.trim(), mode, from, to, days, pkgs: pkgs.includes('*') ? ['*'] : pkgs };
    save({ schedules: [...rules, r] }); setName(''); setPkgs([]);
  };
  const del = async (i) => {
    if (!(await confirm({ title: 'מחיקה', body: 'למחוק את חוק הזמנים?', danger: true, confirmLabel: 'מחיקה' }))) return;
    const r = rules.slice(); r.splice(i, 1); save({ schedules: r });
  };

  return html`<section class="info-card">
    <h3><${Icon} name="clock" size=${16} /> חוקי זמנים</h3>
    <p class="muted small">אפליקציות (או כל המכשיר) שיעבדו רק בשעות מסוימות, או ייחסמו בשעות מסוימות.</p>
    ${rules.length === 0 ? html`<p class="muted small">אין חוקי זמנים.</p>` : html`<div class="rule-list">
      ${rules.map((r, i) => html`<div class="rule-row" key=${i}>
        <div class="grow"><b>${r.name || (r.mode === 'only' ? 'פתוח בשעות' : 'חסום בשעות')}</b>
          <div class="muted small">${(r.pkgs || []).map((pk) => labelOf(apps, pk)).join(', ')} · ${r.mode === 'only' ? 'פתוח' : 'חסום'} <span dir="ltr">${r.from}–${r.to}</span> · ${r.days?.length === 7 ? 'כל יום' : (r.days || []).map((x) => DAYS[x]).join(' ')}</div></div>
        <${Button} kind="ghost" small icon="trash" onClick=${() => del(i)} aria-label="מחיקה" />
      </div>`)}</div>`}

    <div class="sub-form">
      <h4>חוק חדש</h4>
      <${Input} placeholder="שם (לא חובה), למשל: לילה" value=${name} onInput=${setName} />
      <div class="row" style="gap:8px;flex-wrap:wrap;margin-top:8px">
        <${Select} value=${mode} options=${[{ value: 'block', label: 'חסום בין השעות' }, { value: 'only', label: 'פתוח רק בין השעות' }]} onChange=${(v) => setMode(v)} />
        <input class="input" type="time" style="width:auto" value=${from} onInput=${(e) => setFrom(e.currentTarget.value)} />
        <span>עד</span>
        <input class="input" type="time" style="width:auto" value=${to} onInput=${(e) => setTo(e.currentTarget.value)} />
      </div>
      <div class="days-row">${DAYS.map((dn, i) => html`<label class=${'day-chip' + (days.includes(i) ? ' on' : '')} key=${i}>
        <input type="checkbox" checked=${days.includes(i)} onChange=${() => toggleDay(i)} />${dn}</label>`)}</div>
      <p class="muted small">על אילו אפליקציות:</p>
      <${AppPick} apps=${apps} value=${pkgs} onChange=${setPkgs} allOption />
      <div class="row-end"><${Button} kind="primary" small onClick=${add}>הוספת החוק<//></div>
    </div>
  </section>`;
}

function DialCodes({ apps, d, save }) {
  const groups = d.policy.dial_codes || [];
  const blockedNow = (d.info || {}).dialBlocked || [];
  const [edit, setEdit] = useState(null); // index being edited, or null
  const [name, setName] = useState('');
  const [single, setSingle] = useState(false);
  const [off, setOff] = useState('');
  const [on, setOn] = useState('');
  const [pkgs, setPkgs] = useState([]);

  const reset = () => { setEdit(null); setName(''); setSingle(false); setOff(''); setOn(''); setPkgs([]); };
  const startEdit = (i) => {
    const g = groups[i];
    setEdit(i); setName(g.name || ''); setSingle(g.off === g.on); setOff(g.off); setOn(g.off === g.on ? '' : g.on); setPkgs(g.pkgs || []);
  };
  const submit = () => {
    const onCode = single ? off : on;
    if (!/^[0-9]{3,16}$/.test(off) || !/^[0-9]{3,16}$/.test(onCode)) return toast('קודים: 3 עד 16 ספרות', 'error');
    if (EMERGENCY.test(off) || EMERGENCY.test(onCode)) return toast('אי אפשר להשתמש במספר חירום', 'error');
    if (!single && off === onCode) return toast('שני הקודים צריכים להיות שונים', 'error');
    if (!pkgs.length) return toast('לא נבחרו אפליקציות', 'error');
    const g = groups.slice();
    const clash = g.some((x, i) => i !== edit && [x.off, x.on].some((c) => c === off || c === onCode));
    if (clash) return toast('הקוד כבר בשימוש', 'error');
    const item = { name: name.trim(), off, on: onCode, pkgs };
    if (edit != null) g[edit] = item; else g.push(item);
    save({ dial_codes: g }); reset();
  };
  const del = async (i) => {
    if (!(await confirm({ title: 'מחיקה', body: `למחוק את "${groups[i].name || 'קבוצה'}"?`, danger: true, confirmLabel: 'מחיקה' }))) return;
    const g = groups.slice(); g.splice(i, 1); save({ dial_codes: g }); reset();
  };

  return html`<section class="info-card">
    <h3><${Icon} name="phone" size=${16} /> קודי חיוג</h3>
    <p class="muted small">מקלידים <b dir="ltr">*#*#קוד#*#*</b> בחייגן. קוד ההשבתה מסתיר את האפליקציות, קוד ההפעלה מחזיר. עובד גם בלי אינטרנט.</p>
    ${groups.length === 0 ? html`<p class="muted small">אין קודי חיוג.</p>` : html`<div class="rule-list">
      ${groups.map((g, i) => { const isOff = (g.pkgs || []).some((pk) => blockedNow.includes(pk)); return html`<div class="rule-row" key=${i}>
        <div class="grow"><b>${g.name || 'קבוצה'}</b>${isOff ? html` <span class="chip-tag">מושבתת עכשיו</span>` : ''}
          <div class="muted small">${(g.pkgs || []).map((pk) => labelOf(apps, pk)).join(', ')}</div>
          <div class="muted small">${g.off === g.on ? html`הפעלה/כיבוי: <code dir="ltr">${g.off}</code>` : html`השבתה: <code dir="ltr">${g.off}</code> · הפעלה: <code dir="ltr">${g.on}</code>`}</div></div>
        <${Button} kind="ghost" small icon="edit" onClick=${() => startEdit(i)} aria-label="עריכה" />
        <${Button} kind="ghost" small icon="trash" onClick=${() => del(i)} aria-label="מחיקה" />
      </div>`; })}</div>`}

    <div class="sub-form">
      <h4>${edit != null ? 'עריכת קבוצה' : 'קבוצה חדשה'}</h4>
      <${Input} placeholder="שם, למשל: משחקים" value=${name} onInput=${setName} />
      <${Toggle} label="קוד אחד שמפעיל ומכבה" checked=${single} onChange=${setSingle} />
      <div class="row" style="gap:8px;flex-wrap:wrap;margin-top:6px">
        <${Field} label=${single ? 'הקוד' : 'קוד השבתה'}><${Input} dir="ltr" inputmode="numeric" placeholder="1234" value=${off} onInput=${setOff} /><//>
        ${!single && html`<${Field} label="קוד הפעלה"><${Input} dir="ltr" inputmode="numeric" placeholder="5678" value=${on} onInput=${setOn} /><//>`}
      </div>
      <p class="muted small">אילו אפליקציות:</p>
      <${AppPick} apps=${apps} value=${pkgs} onChange=${setPkgs} />
      <div class="row" style="gap:8px;justify-content:flex-end;margin-top:8px">
        ${edit != null && html`<${Button} kind="ghost" small onClick=${reset}>ביטול<//>`}
        <${Button} kind="primary" small onClick=${submit}>${edit != null ? 'שמירה' : 'הוספה'}<//>
      </div>
    </div>
  </section>`;
}

function HideSection({ p, save }) {
  return html`<section class="info-card">
    <h3><${Icon} name="eyeOff" size=${16} /> הסתרה</h3>
    <${Toggle} label="הסתרת האייקון של אפליקציית הניהול" checked=${!!p.hide_icon} onChange=${(v) => save({ hide_icon: v })} />
    ${p.hide_icon && html`<${HideCode} value=${p.open_code || ''} onSave=${(v) => save({ open_code: v })} />`}
    <${Toggle} label="הסתרת ההתראה הקבועה" checked=${!!p.hide_notice} onChange=${(v) => save({ hide_notice: v })} />
    <${Toggle} label="אפשרות לפנות מהמכשיר (צ׳אט)" checked=${!!p.allow_contact} onChange=${(v) => save({ allow_contact: v })} />
  </section>`;
}
function HideCode({ value, onSave }) {
  const [v, setV] = useState(value);
  return html`<${Field} label="קוד פתיחה מוסתר" hint="מקישים *#*#קוד#*#* בחייגן כדי לפתוח">
    <div class="row" style="gap:8px"><${Input} dir="ltr" value=${v} onInput=${setV} placeholder="12345" />
      <${Button} kind="secondary" small onClick=${() => onSave(v.trim())}>שמירה<//></div>
  <//>`;
}
