// Per-device override of the global org/support messages. By default a device inherits the global
// defaults (set in Settings); here you can give this one device its own text, or none at all.
import { html, useState } from '../lib.js';
import { Button, Field, Icon, Select, toast, toastError } from '../ui.js';

const MODES = [
  ['inherit', 'ברירת מחדל כללית (מההגדרות)'],
  ['custom', 'מותאם למכשיר זה'],
  ['none', 'ללא הודעות'],
];

const FIELDS = [
  ['org_name', 'שם הארגון', 'input', 'לדוגמה: SMT ניהול מכשירים'],
  ['support_short', 'הודעה בלחיצה על הגדרה חסומה', 'area', 'ההגדרה הזו מנוהלת על ידי המערכת. לפרטים פנו למנהל.'],
  ['support_long', 'מדיניות / הסבר ארוך', 'area', ''],
  ['lock_info', 'טקסט על מסך הנעילה', 'input', ''],
];

export function BrandTab({ d, savePolicy }) {
  const mode = d.policy?.brand_mode || 'inherit';
  const setMode = (m) => savePolicy({ brand_mode: m }).catch(toastError);
  return html`<div class="overview">
    <div class="info-card">
      <h3><${Icon} name="shield" size=${16} /> ארגון והודעות מערכת</h3>
      <p class="muted small">הטקסטים האלה מוצגים על ידי אנדרואיד עצמו — למשל כשמשתמש לוחץ על הגדרה שחסומה בניהול. ברירת המחדל הכללית נקבעת ב"הגדרות".</p>
      <${Field} label="מקור ההודעות למכשיר זה">
        <${Select} value=${mode} options=${MODES.map(([v, l]) => ({ value: v, label: l }))}
          onChange=${(v) => v && setMode(v)} placeholder=${undefined} /><//>

      ${mode === 'custom' && html`<div class="brand-custom">
        ${FIELDS.map(([key, label, type, ph]) => html`<${BrandField}
          key=${key} label=${label} type=${type} placeholder=${ph}
          value=${d.policy?.[key] || ''} onSave=${(val) => savePolicy({ [key]: val })} />`)}
      </div>`}
      ${mode === 'inherit' && html`<p class="muted small">המכשיר מקבל את ההודעות הכלליות שמוגדרות בעמוד "הגדרות".</p>`}
      ${mode === 'none' && html`<p class="muted small">לא יוצגו הודעות מערכת מותאמות במכשיר זה.</p>`}
    </div>
  </div>`;
}

function BrandField({ label, type, placeholder, value, onSave }) {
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
