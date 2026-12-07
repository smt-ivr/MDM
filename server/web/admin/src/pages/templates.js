// Reusable device-setting presets: save a device's restrictions as a named
// template, then apply it to any device (incl. a brand-new one) in one click,
// or mark one as the default every new device starts from.
import { api } from '../api.js';
import { html, fullDate, useState } from '../lib.js';
import { Badge, Button, Empty, ErrorBox, Field, Icon, Input, Modal, Select, Spinner, confirm, toast, toastError, useLoad } from '../ui.js';

export function TemplatesPage({ me }) {
  const { data, error, loading, reload } = useLoad(() => api.get('/templates'), []);
  const { data: devData } = useLoad(() => api.get('/devices'), []);
  const devices = devData?.devices || [];
  const [make, setMake] = useState(false);     // create-from-device modal
  const [apply, setApply] = useState(null);     // template being applied
  const [refresh, setRefresh] = useState(null); // template being refreshed from a device
  const [rename, setRename] = useState(null);   // template being renamed

  const templates = data?.templates || [];
  const defaultId = data?.default_id || null;

  const del = async (t) => {
    if (!(await confirm({ title: 'מחיקת תבנית', body: `למחוק את "${t.name}"? הפעולה אינה הפיכה.`, danger: true, confirmLabel: 'מחיקה' }))) return;
    try { await api.del('/templates/' + t.id); toast('התבנית נמחקה'); reload(); }
    catch (err) { toastError(err); }
  };
  const setDefault = async (t, on) => {
    try { await api.post(`/templates/${t.id}/default`, { on }); toast(on ? 'התבנית תוחל על כל מכשיר חדש' : 'בוטלה ברירת המחדל'); reload(); }
    catch (err) { toastError(err); }
  };

  return html`<div class="page">
    <div class="page-head"><div class="page-title"><h1>תבניות</h1>
      <span class="muted small">הגדרות מוכנות להחלה מהירה על מכשיר</span></div>
      <div class="row" style="gap:8px">
        <${Button} kind="ghost" small icon="refresh" onClick=${reload}>רענון<//>
        <${Button} kind="primary" small icon="plus" onClick=${() => setMake(true)}>תבנית חדשה<//>
      </div>
    </div>

    <div class="info-card">
      <p class="muted small" style="margin:0">תבנית שומרת את כל ההגבלות של מכשיר (אפליקציות, אינטרנט, קיוסק, זמנים, קודי חיוג ועוד) כך שאפשר להחיל אותן על מכשיר אחר בלחיצה. תבנית שתוגדר כ<b>ברירת מחדל</b> תוחל אוטומטית על כל מכשיר חדש שמתחבר.</p>
    </div>

    <${ErrorBox} error=${error} onRetry=${reload} />
    ${loading && !data ? html`<${Spinner} />` : templates.length === 0 ? html`
      <${Empty} icon="copy" title="עדיין אין תבניות">
        צרו תבנית ממכשיר שכבר מוגדר, והחילו אותה על מכשירים חדשים.
      <//>` : html`
      <div class="tpl-list">
        ${templates.map((t) => html`<article class="tpl-row" key=${t.id}>
          <div class="tpl-main">
            <div class="tpl-name">
              <b dir="auto">${t.name}</b>
              ${t.id === defaultId ? html`<${Badge} tone="success">ברירת מחדל<//>` : null}
            </div>
            <div class="muted small">
              ${t.keys} הגדרות · נוצרה ${fullDate(t.created_at)}${me.is_super && t.owner ? ` · ${t.owner}` : ''}
            </div>
          </div>
          <div class="tpl-actions">
            <${Button} kind="primary" small icon="check" onClick=${() => setApply(t)}>החלה על מכשיר<//>
            <${Button} kind="ghost" small icon="refresh" onClick=${() => setRefresh(t)}>עדכון ממכשיר<//>
            <${Button} kind="ghost" small icon="edit" onClick=${() => setRename(t)} aria-label="שם" />
            ${me.is_super && html`<${Button} kind="ghost" small
              onClick=${() => setDefault(t, t.id !== defaultId)}>${t.id === defaultId ? 'ביטול ברירת מחדל' : 'קבע כברירת מחדל'}<//>`}
            <${Button} kind="ghost" small icon="trash" onClick=${() => del(t)} aria-label="מחיקה" />
          </div>
        </article>`)}
      </div>`}

    ${make && html`<${PickModal} title="תבנית חדשה ממכשיר" devices=${devices}
      note="בחרו מכשיר מוגדר שממנו תיווצר התבנית, ותנו לה שם."
      withName onClose=${() => setMake(false)}
      save=${(deviceId, name) => api.post('/templates', { from_device: deviceId, name })}
      onDone=${() => { toast('התבנית נוצרה'); reload(); }} />`}

    ${apply && html`<${PickModal} title=${`החלת "${apply.name}" על מכשיר`} devices=${devices}
      note="ההגבלות של התבנית יוחלו על המכשיר שתבחרו, וישלחו אליו מיד." confirmLabel="החלה"
      onClose=${() => setApply(null)}
      save=${(deviceId) => api.post(`/templates/${apply.id}/apply`, { device: deviceId })}
      onDone=${() => toast('התבנית הוחלה ונשלחה למכשיר')} />`}

    ${refresh && html`<${PickModal} title=${`עדכון "${refresh.name}" ממכשיר`} devices=${devices}
      note="התבנית תעודכן לפי ההגבלות הנוכחיות של המכשיר שתבחרו." confirmLabel="עדכון"
      onClose=${() => setRefresh(null)}
      save=${(deviceId) => api.post(`/templates/${refresh.id}/update_from`, { device: deviceId })}
      onDone=${() => toast('התבנית עודכנה')} />`}

    ${rename && html`<${RenameModal} t=${rename} onClose=${() => setRename(null)}
      onDone=${() => { toast('השם עודכן'); reload(); }} />`}
  </div>`;
}

// A modal that picks a device (and optionally a name), then runs `save(deviceId, name)`.
function PickModal({ title, note, devices, withName, confirmLabel, onClose, save, onDone }) {
  const [device, setDevice] = useState('');
  const [name, setName] = useState('');
  const [busy, setBusy] = useState(false);
  const options = devices
    .filter((d) => d.status !== 'rejected')
    .map((d) => ({ value: d.id, label: `${d.name || 'מכשיר'}${d.status === 'pending' ? ' · ממתין' : d.online ? '' : ' · לא מקוון'}` }));

  const submit = async () => {
    if (!device) return toast('בחרו מכשיר', 'error');
    setBusy(true);
    try { await save(String(device), name.trim()); onDone && onDone(); onClose(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };

  return html`<${Modal} title=${title} onClose=${onClose}>
    <p class="muted small">${note}</p>
    ${withName && html`<${Field} label="שם התבנית"><${Input} value=${name} onInput=${setName} placeholder="לדוגמה: מכשיר בסיסי" /><//>`}
    <${Field} label="מכשיר">
      ${options.length === 0
        ? html`<p class="muted small">אין מכשירים זמינים.</p>`
        : html`<${Select} value=${device} options=${options} onChange=${setDevice} placeholder="בחרו מכשיר…" />`}
    <//>
    <div class="row-end" style="margin-top:14px;gap:8px">
      <${Button} kind="ghost" onClick=${onClose}>ביטול<//>
      <${Button} kind="primary" loading=${busy} disabled=${!device} onClick=${submit}>${confirmLabel || 'שמירה'}<//>
    </div>
  <//>`;
}

function RenameModal({ t, onClose, onDone }) {
  const [name, setName] = useState(t.name || '');
  const [busy, setBusy] = useState(false);
  const submit = async () => {
    if (!name.trim()) return toast('שם ריק', 'error');
    setBusy(true);
    try { await api.post(`/templates/${t.id}/rename`, { name: name.trim() }); onDone && onDone(); onClose(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };
  return html`<${Modal} title="שם התבנית" onClose=${onClose}>
    <${Field} label="שם"><${Input} value=${name} onInput=${setName} /><//>
    <div class="row-end" style="margin-top:14px;gap:8px">
      <${Button} kind="ghost" onClick=${onClose}>ביטול<//>
      <${Button} kind="primary" loading=${busy} onClick=${submit}>שמירה<//>
    </div>
  <//>`;
}
