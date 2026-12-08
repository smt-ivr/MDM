// Full device restrictions, grouped exactly like the server's policy, plus "copy settings".
import { api } from '../api.js';
import { html, useState } from '../lib.js';
import { Button, Field, Icon, Input, Modal, Select, Spinner, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';

// Mirrors the server's POLICY list: [key, label, hint, type?]. type: 'text' or (default) toggle.
// 'danger' marks a switch that can cut the device off from the panel.
const SECTIONS = [
  ['אפליקציות', [
    ['approve_new', 'אפליקציה חדשה חסומה עד שאאשר', 'כל התקנה חדשה מוסתרת ומופיעה כממתינה'],
    ['block_unknown_sources', 'חסימת התקנת קובצי APK', ''],
    ['block_uninstall', 'חסימת הסרת אפליקציות', ''],
    ['block_apps_control', 'חסימת עצירה/ניקוי נתונים של אפליקציות', ''],
  ]],
  ['מערכת', [
    ['remote_screen', 'צפייה ושליטה מרחוק במסך', 'מאפשר את לשונית "מסך"'],
    ['remote_camera', 'צפייה במצלמה מרחוק', 'עובד גם במכשירים ישנים'],
    ['remote_notice', 'התראה במכשיר בזמן צפייה', 'כבוי = צופים בלי התראה'],
    ['agent_always', 'אפליקציית הניהול פועלת כל הזמן', 'דלוק: שינויים מיידיים. כבוי: מתעורר לפי "תדירות הבדיקה" (חוסך סוללה)'],
    ['sync_minutes', 'תדירות בדיקה ברקע', 'כל כמה זמן המכשיר בודק עדכונים כשאינו פועל כל הזמן. "אף פעם" = סנכרון ידני בלבד (לטלפון מנהל)', 'choice', [
      [15, 'כל 15 דקות (ברירת מחדל)'], [30, 'כל 30 דקות'], [60, 'כל שעה'], [120, 'כל שעתיים'],
      [240, 'כל 4 שעות'], [480, 'כל 8 שעות'], [0, 'אף פעם — סנכרון ידני בלבד'],
    ]],
    ['no_lock_screen', 'בלי מסך נעילה', 'אחרי כיבוי המסך חוזר ישר לפעולה'],
    ['block_dev', 'חסימת אפשרויות מפתחים וניפוי', 'מונע עקיפה דרך ADB'],
    ['block_reset', 'חסימת איפוס להגדרות יצרן', ''],
    ['block_safe_boot', 'חסימת מצב בטוח', ''],
    ['block_add_user', 'חסימת הוספת משתמשים', ''],
    ['block_network_reset', 'חסימת איפוס הגדרות רשת', ''],
    ['block_date_time', 'חסימת שינוי תאריך ושעה', ''],
    ['block_locale', 'חסימת שינוי שפה', ''],
    ['block_status_bar', 'חסימת שורת ההתראות', 'אי אפשר למשוך את שורת ההתראות'],
  ]],
  ['Wi‑Fi ורשת', [
    ['wifi_allowed', 'רק רשתות Wi‑Fi אלו מותרות', 'שמות מופרדים בפסיק. ריק = הכול (אנדרואיד 13+)', 'text'],
    ['block_add_wifi', 'חסימת הוספת רשתות Wi‑Fi', 'אנדרואיד 13+'],
    ['block_wifi_config', 'חסימת שינוי הגדרות Wi‑Fi', ''],
    ['block_wifi_toggle', 'חסימת הדלקה/כיבוי Wi‑Fi', 'אנדרואיד 13+'],
    ['wifi_off', 'כיבוי Wi‑Fi', 'זהירות: אם האינטרנט מגיע רק מ‑Wi‑Fi המכשיר יתנתק מהממשק', 'danger'],
    ['block_tethering', 'חסימת נקודה חמה', ''],
    ['block_mobile_config', 'חסימת הגדרות רשת סלולרית', 'נועל את תפריט הרשת הסלולרית במכשיר (כולל עריכת APN). נפרד מהגדרת ה‑APN שבטאב אינטרנט'],
    ['block_airplane', 'חסימת מצב טיסה', ''],
  ]],
  ['חומרה', [
    ['block_bluetooth', 'חסימת Bluetooth', 'ברכב מנתק גם את הטלפון'],
    ['block_bt_sharing', 'חסימת שיתוף קבצים ב‑Bluetooth', ''],
    ['block_usb_media', 'חסימת דיסק‑און‑קי וכרטיסי זיכרון', ''],
    ['block_usb_file', 'חסימת העברת קבצים ב‑USB', ''],
    ['block_camera', 'חסימת מצלמה', ''],
    ['block_screenshot', 'חסימת צילומי מסך', ''],
    ['block_volume', 'חסימת שינוי עוצמת שמע', ''],
    ['block_brightness', 'חסימת שינוי בהירות', ''],
    ['block_sms', 'חסימת SMS', ''],
    ['block_calls', 'חסימת שיחות יוצאות', ''],
  ]],
  ['ניהול מהמכשיר עצמו', [
    ['local_admin', 'ניהול מתוך המכשיר', 'כפתור "ניהול המכשיר" באפליקציה, מאחורי קוד'],
    ['local_pin', 'קוד PIN לניהול במכשיר', 'ספרות בלבד, 4 עד 12', 'text'],
  ]],
  ['מיקום', [
    ['track_location', 'מעקב מיקום', 'המיקום נשלח בכל תזוזה'],
    ['block_location_config', 'חסימת כיבוי מיקום', ''],
  ]],
];

export function PolicyTab({ id, d, apps, savePolicy, reload }) {
  const policy = d.policy;
  const [copyOpen, setCopyOpen] = useState(false);
  const [saveTpl, setSaveTpl] = useState(false);
  const [applyTpl, setApplyTpl] = useState(false);

  const save = async (key, value) => {
    if (key === 'local_pin' && value && !/^[0-9]{4,12}$/.test(value)) return toast('הקוד צריך 4 עד 12 ספרות', 'error');
    try { await savePolicy({ [key]: value }); } catch (err) { toastError(err); }
  };
  const onToggle = async (key, danger, on) => {
    if (on && danger && !(await confirm({ title: 'אישור', body: 'המכשיר עלול להתנתק מהממשק. להמשיך?', danger: true, confirmLabel: 'כן' }))) return;
    save(key, on);
  };

  return html`<div class="policy">
    <div class="row" style="gap:8px;flex-wrap:wrap;margin-bottom:6px">
      <span class="muted small grow">כל שינוי נשלח למכשיר מיד.</span>
      <${Button} kind="secondary" small icon="copy" onClick=${() => setApplyTpl(true)}>החלת תבנית<//>
      <${Button} kind="secondary" small icon="plus" onClick=${() => setSaveTpl(true)}>שמירה כתבנית<//>
      <${Button} kind="secondary" small icon="copy" onClick=${() => setCopyOpen(true)}>העתקה למכשיר<//>
    </div>

    ${SECTIONS.map(([title, fields]) => html`<${Section} key=${title} title=${title}>
      ${fields.map(([key, label, hint, type, opts]) => type === 'text'
        ? html`<${TextRow} key=${key} label=${label} hint=${hint} value=${policy[key] || ''} onSave=${(v) => save(key, v)} />`
        : type === 'choice'
        ? html`<${ChoiceRow} key=${key} label=${label} hint=${hint} opts=${opts}
            value=${policy[key]} onChange=${(v) => save(key, v)} />`
        : html`<${Toggle} key=${key} label=${label} hint=${hint}
            checked=${!!policy[key]} onChange=${(on) => onToggle(key, type === 'danger', on)} />`)}
    <//>`)}

    ${copyOpen && html`<${CopyModal} id=${id} name=${d.name} onClose=${() => setCopyOpen(false)} />`}
    ${saveTpl && html`<${SaveTemplateModal} id=${id} name=${d.name} onClose=${() => setSaveTpl(false)} />`}
    ${applyTpl && html`<${ApplyTemplateModal} id=${id} onClose=${() => setApplyTpl(false)} onApplied=${() => reload && reload()} />`}
  </div>`;
}

/** Save this device's current restrictions as a new named template. */
function SaveTemplateModal({ id, name, onClose }) {
  const [tplName, setTplName] = useState(name ? `כמו ${name}` : '');
  const [busy, setBusy] = useState(false);
  const submit = async () => {
    setBusy(true);
    try { await api.post('/templates', { from_device: id, name: tplName.trim() }); toast('נשמרה תבנית · זמינה בלשונית "תבניות"'); onClose(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };
  return html`<${Modal} title="שמירת ההגדרות כתבנית" onClose=${onClose}>
    <p class="muted small">כל ההגבלות של המכשיר יישמרו כתבנית שאפשר להחיל על מכשירים אחרים.</p>
    <${Field} label="שם התבנית"><${Input} value=${tplName} onInput=${setTplName} placeholder="לדוגמה: מכשיר בסיסי" /><//>
    <div class="row-end" style="margin-top:14px;gap:8px">
      <${Button} kind="ghost" onClick=${onClose}>ביטול<//>
      <${Button} kind="primary" loading=${busy} onClick=${submit}>שמירה<//>
    </div>
  <//>`;
}

/** Apply an existing template's restrictions to this device. */
function ApplyTemplateModal({ id, onClose, onApplied }) {
  const { data, loading } = useLoad(() => api.get('/templates'), []);
  const [tid, setTid] = useState('');
  const [busy, setBusy] = useState(false);
  const templates = data?.templates || [];
  const submit = async () => {
    if (!tid) return toast('בחרו תבנית', 'error');
    setBusy(true);
    try { await api.post(`/templates/${tid}/apply`, { device: id }); toast('התבנית הוחלה ונשלחה למכשיר'); onApplied && onApplied(); onClose(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };
  return html`<${Modal} title="החלת תבנית על המכשיר" onClose=${onClose}>
    <p class="muted small">ההגבלות של התבנית יחליפו את ההגדרות הנוכחיות של המכשיר.</p>
    ${loading ? html`<${Spinner} />` : templates.length === 0
      ? html`<p class="muted small">אין תבניות עדיין. אפשר ליצור תבנית בלחצן "שמירה כתבנית".</p>`
      : html`<${Field} label="תבנית">
          <${Select} value=${tid} options=${templates.map((t) => ({ value: t.id, label: `${t.name} · ${t.keys} הגדרות` }))}
            onChange=${(v) => setTid(v == null ? '' : String(v))} placeholder="בחרו תבנית…" />
        <//>`}
    <div class="row-end" style="margin-top:14px;gap:8px">
      <${Button} kind="ghost" onClick=${onClose}>ביטול<//>
      <${Button} kind="primary" loading=${busy} disabled=${!tid} onClick=${submit}>החלה<//>
    </div>
  <//>`;
}

function Section({ title, children }) {
  const [open, setOpen] = useState(true);
  return html`<section class=${'policy-section' + (open ? '' : ' collapsed')}>
    <button class="section-head" onClick=${() => setOpen(!open)}>
      <span class="section-title"><b>${title}</b></span>
      <span class="section-chevron"><${Icon} name="chevron" size=${18} /></span>
    </button>
    ${open && html`<div class="section-body">${children}</div>`}
  </section>`;
}

/** A labelled dropdown for a numeric/choice policy value (e.g. the background check interval). */
function ChoiceRow({ label, hint, opts, value, onChange }) {
  const cur = value == null ? opts[0][0] : value;
  return html`<${Field} label=${label} hint=${hint}>
    <${Select} value=${String(cur)} options=${opts.map(([v, l]) => ({ value: String(v), label: l }))}
      onChange=${(v) => { if (v != null && v !== '') onChange(Number(v)); }} placeholder=${undefined} />
  <//>`;
}

function TextRow({ label, hint, value, onSave }) {
  const [v, setV] = useState(value);
  return html`<${Field} label=${label} hint=${hint}>
    <div class="row" style="gap:8px">
      <${Input} dir="ltr" value=${v} onInput=${setV} />
      <${Button} kind="secondary" small onClick=${() => onSave(v.trim())}>שמירה<//>
    </div>
  <//>`;
}

/** Copy this device's settings (and optionally its blocked apps) to other devices — a backup/clone. */
function CopyModal({ id, name, onClose }) {
  const { data, loading } = useLoad(() => api.get('/devices'), []);
  const targets = (data?.devices || []).filter((x) => x.id !== id && x.status === 'active');
  const [sel, setSel] = useState([]);
  const [withApps, setWithApps] = useState(true);
  const [busy, setBusy] = useState(false);

  const toggle = (tid) => setSel((s) => s.includes(tid) ? s.filter((x) => x !== tid) : [...s, tid]);
  const go = async () => {
    if (!sel.length) return toast('לא נבחרו מכשירים', 'error');
    setBusy(true);
    try { const r = await api.post(`/devices/${id}/copy`, { targets: sel, withApps }); toast(`הועתק ל־${r.count} מכשירים`); onClose(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };

  return html`<${Modal} title="העתקת ההגדרות" onClose=${onClose}
      footer=${html`<span class="grow" /><${Button} kind="ghost" onClick=${onClose}>ביטול<//>
        <${Button} kind="primary" loading=${busy} onClick=${go}>העתקה<//>`}>
    <p class="muted small">כל ההגבלות של "${name}" יועתקו — ללא השמטת פרטים — למכשירים שתסמנו.</p>
    ${loading ? html`<${Spinner} />` : targets.length === 0 ? html`<p class="muted">אין מכשירים פעילים אחרים.</p>` : html`
      <div class="copy-list">
        ${targets.map((t) => html`<label class="copy-row" key=${t.id}>
          <input type="checkbox" checked=${sel.includes(t.id)} onChange=${() => toggle(t.id)} />
          <span>${t.name || 'מכשיר'}</span></label>`)}
      </div>
      <${Toggle} label="להעתיק גם אילו אפליקציות חסומות" checked=${withApps} onChange=${setWithApps} />`}
  <//>`;
}
