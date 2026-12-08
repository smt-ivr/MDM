// Admin-facing branding and system messages: the text Android shows when the user hits a blocked
// setting (the "controlled by your admin" message / the (i) on a greyed option), the organization
// name, a longer policy text, and lock-screen text. All stored as policy and enforced on the device.
import { html, useState } from '../lib.js';
import { Button, Icon, toast, toastError } from '../ui.js';

const FIELDS = [
  ['org_name', 'שם הארגון', 'מופיע במסכי הניהול של אנדרואיד', 'input', 'לדוגמה: SMT ניהול מכשירים'],
  ['support_short', 'הודעה בלחיצה על הגדרה חסומה', 'הטקסט שמופיע כשהמשתמש לוחץ על ה‑(i) ליד הגדרה שחסומה ע״י הניהול. קצר (עד ~200 תווים).', 'area', 'לדוגמה: ההגדרה הזו מנוהלת על ידי המערכת. לפרטים פנו למנהל.'],
  ['support_long', 'מדיניות / הסבר ארוך', 'מופיע בפרטי "מנהל המכשיר" בהגדרות. אפשר טקסט ארוך.', 'area', 'לדוגמה: מכשיר זה מנוהל במסגרת… כל שינוי בהגדרות מתבצע דרך הניהול.'],
  ['lock_info', 'טקסט על מסך הנעילה', 'מוצג על מסך הנעילה של המכשיר. ריק = ללא.', 'input', 'לדוגמה: טלפון מנוהל · לבירורים 03-0000000'],
];

export function BrandTab({ d, savePolicy }) {
  return html`<div class="overview">
    <div class="info-card">
      <h3><${Icon} name="shield" size=${16} /> ארגון והודעות מערכת</h3>
      <p class="muted small">הטקסטים האלה מוצגים על ידי אנדרואיד עצמו — למשל כשמשתמש מנסה לשנות הגדרה שחסומה בניהול. כל שדה נשמר בנפרד ונשלח למכשיר מיד.</p>
      ${FIELDS.map(([key, label, hint, type, ph]) => html`<${BrandField}
        key=${key} label=${label} hint=${hint} type=${type} placeholder=${ph}
        value=${d.policy?.[key] || ''} onSave=${(v) => savePolicy({ [key]: v })} />`)}
    </div>
  </div>`;
}

function BrandField({ label, hint, type, placeholder, value, onSave }) {
  const [v, setV] = useState(value);
  const [busy, setBusy] = useState(false);
  const dirty = v !== value;
  const save = async () => {
    setBusy(true);
    try { await onSave(v.trim()); toast('נשמר ונשלח למכשיר'); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };
  return html`<div class="brand-field">
    <label class="brand-label">${label}</label>
    ${hint ? html`<p class="muted small">${hint}</p>` : ''}
    ${type === 'area'
      ? html`<textarea class="input" rows="3" value=${v} placeholder=${placeholder}
          onInput=${(e) => setV(e.currentTarget.value)} />`
      : html`<input class="input" value=${v} placeholder=${placeholder}
          onInput=${(e) => setV(e.currentTarget.value)} />`}
    <div class="row-end" style="margin-top:8px">
      ${dirty ? html`<${Button} kind="ghost" small onClick=${() => setV(value)}>ביטול<//>` : ''}
      <${Button} kind="primary" small loading=${busy} disabled=${!dirty} onClick=${save}>שמירה<//>
    </div>
  </div>`;
}
