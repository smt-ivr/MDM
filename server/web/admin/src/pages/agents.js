// Agents (sub-admins): list, create, edit, enable/disable, enrollment code, device quota.
import { api } from '../api.js';
import { html, timeAgo, norm, useMemo, useState } from '../lib.js';
import { Avatar, Badge, Button, Empty, ErrorBox, Field, FormModal, Icon, Input, Meter, Search, Spinner, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';

export function AgentsPage() {
  const { data, error, loading, reload } = useLoad(() => api.get('/accounts'), []);
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState(null); // account | 'new' | null

  const accounts = data?.accounts || [];
  const shown = useMemo(() => {
    const nq = norm(q);
    return accounts.filter((a) => !nq || norm(a.name).includes(nq) || norm(a.email).includes(nq) || norm(a.enroll_code).includes(nq));
  }, [accounts, q]);

  return html`<div class="page">
    <div class="page-head">
      <div class="page-title"><h1>סוכנים</h1><span class="muted small">מנהלי משנה והקצאת מכשירים</span></div>
      <${Button} kind="primary" icon="userPlus" onClick=${() => setEditing('new')}>סוכן חדש<//>
    </div>

    <div class="toolbar"><${Search} value=${q} onInput=${setQ} placeholder="חיפוש סוכן…" /></div>
    <${ErrorBox} error=${error} onRetry=${reload} />

    ${loading && !data ? html`<${Spinner} />` : shown.length === 0 ? html`<${Empty} icon="users" title="אין סוכנים" />` : html`
      <div class="agent-grid">
        ${shown.map((a) => html`<${AgentCard} key=${a.id} a=${a} onEdit=${() => setEditing(a)} reload=${reload} />`)}
      </div>`}

    ${editing && html`<${AgentModal} account=${editing === 'new' ? null : editing}
      onClose=${() => setEditing(null)} onSaved=${reload} />`}
  </div>`;
}

function AgentCard({ a, onEdit, reload }) {
  const isSuper = a.role === 'super';
  const toggleDisabled = async () => {
    try { await api.post('/accounts/' + a.id, { disabled: a.disabled ? 0 : 1 }); reload(); }
    catch (err) { toastError(err); }
  };
  const remove = async () => {
    if (!(await confirm({ title: 'מחיקת סוכן', body: `למחוק את "${a.name}"? מכשירים משויכים יעברו לניהול הראשי.`, danger: true, confirmLabel: 'מחיקה' }))) return;
    try { await api.del('/accounts/' + a.id); toast('הסוכן נמחק'); reload(); }
    catch (err) { toastError(err); }
  };
  return html`<article class=${'agent-card' + (a.disabled ? ' is-off' : '')}>
    <div class="agent-top">
      <${Avatar} name=${a.name} size=${40} />
      <div class="agent-id">
        <b>${a.name}</b>
        <small class="muted" dir="ltr">${a.email}</small>
      </div>
      ${isSuper ? html`<${Badge} tone="info">מנהל ראשי<//>` : a.disabled ? html`<${Badge} tone="danger">מושבת<//>` : html`<${Badge} tone="success">פעיל<//>`}
    </div>

    <div class="agent-stats">
      <${Meter} label="מכשירים פעילים" used=${a.active_devices} max=${a.device_limit || a.devices || 0} />
      ${a.enroll_code && html`<div class="enroll"><span class="muted small">קוד שיוך</span><code dir="ltr">${a.enroll_code}</code></div>`}
      ${a.phone && html`<div class="muted small"><${Icon} name="phone" size=${12} /> ${a.phone}</div>`}
      <div class="muted small">${a.last_login ? 'כניסה ' + timeAgo(a.last_login) : 'טרם התחבר'}</div>
    </div>

    ${!isSuper && html`<div class="agent-actions">
      <${Button} kind="ghost" small icon="edit" onClick=${onEdit}>עריכה<//>
      <${Button} kind="ghost" small onClick=${toggleDisabled}>${a.disabled ? 'הפעלה' : 'השבתה'}<//>
      <span class="grow" />
      <${Button} kind="ghost" small icon="trash" onClick=${remove} aria-label="מחיקה" />
    </div>`}
  </article>`;
}

function AgentModal({ account, onClose, onSaved }) {
  const isNew = !account;
  const initial = isNew
    ? { name: '', email: '', password: '', phone: '', device_limit: 0, enroll_code: '' }
    : { name: account.name, phone: account.phone || '', device_limit: account.device_limit || 0, enroll_code: account.enroll_code || '', password: '' };

  const save = async (v) => {
    if (isNew) return api.post('/accounts', { name: v.name, email: v.email, password: v.password || undefined, phone: v.phone, device_limit: +v.device_limit || 0, enroll_code: v.enroll_code || undefined });
    const patch = { name: v.name, phone: v.phone, device_limit: +v.device_limit || 0, enroll_code: v.enroll_code };
    if (v.password) patch.password = v.password;
    return api.post('/accounts/' + account.id, patch);
  };

  return html`<${FormModal} title=${isNew ? 'סוכן חדש' : 'עריכת סוכן'} initial=${initial}
    onClose=${onClose} onSaved=${(r) => { onSaved(); toast(isNew ? (r.enroll_code ? 'נוצר · קוד שיוך ' + r.enroll_code : 'הסוכן נוצר') : 'נשמר'); }}
    save=${save}>
    ${({ values, set }) => html`
      <${Field} label="שם"><${Input} value=${values.name} onInput=${set('name')} /><//>
      ${isNew && html`<${Field} label="כתובת מייל"><${Input} type="email" dir="ltr" value=${values.email} onInput=${set('email')} /><//>`}
      <${Field} label=${isNew ? 'סיסמה (לא חובה)' : 'סיסמה חדשה (ריק = ללא שינוי)'}>
        <${Input} type="password" dir="ltr" autocomplete="new-password" value=${values.password} onInput=${set('password')} /><//>
      <div class="form-row">
        <${Field} label="טלפון"><${Input} dir="ltr" value=${values.phone} onInput=${set('phone')} /><//>
        <${Field} label="מגבלת מכשירים" hint="0 = ללא הגבלה"><${Input} type="number" min="0" value=${values.device_limit} onInput=${set('device_limit')} /><//>
      </div>
      <${Field} label="קוד שיוך" hint="מכשיר שנרשם עם הקוד ישויך לסוכן">
        <${Input} dir="ltr" value=${values.enroll_code} onInput=${set('enroll_code')} placeholder="אותיות וספרות" /><//>`}
  <//>`;
}
