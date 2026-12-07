// Apps installed on a device: allow / block / set-pending, plus launch / clear-data / uninstall.
import { api } from '../api.js';
import { html, norm, useMemo, useState } from '../lib.js';
import { Badge, Button, Empty, Icon, Search, confirm, toast, toastError } from '../ui.js';

const STATE_TONE = { allowed: 'success', blocked: 'danger', pending: 'warn' };
const STATE_TEXT = { allowed: 'מותרת', blocked: 'חסומה', pending: 'ממתינה' };

export function AppsTab({ id, apps, live, reload }) {
  const [q, setQ] = useState('');
  const [filter, setFilter] = useState('visible');
  const [busy, setBusy] = useState(null);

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
    try { await api.post(`/devices/${id}/command`, { type, args: args || null }); toast(msg || (live ? 'נשלח למכשיר' : 'נשלח · יבוצע בהתחברות')); }
    catch (err) { toastError(err); }
  };

  const pending = installed.filter((a) => a.state === 'pending');

  const FILTERS = [['visible', 'עם אייקון'], ['pending', 'ממתינות'], ['blocked', 'חסומות'], ['all', 'הכול']];

  return html`<div class="apps-tab">
    ${pending.length > 0 && html`<div class="bulk-bar">
      <span><b>${pending.length}</b> אפליקציות חדשות ממתינות להחלטה</span>
      <span class="grow" />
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

    ${shown.length === 0 ? html`<${Empty} icon="grid" title="אין אפליקציות להצגה" />` : html`
      <div class="app-list">
        ${shown.map((a) => html`<${AppRow} key=${a.pkg} a=${a} busy=${busy === a.pkg} onState=${(st) => setState([a.pkg], st)} onCommand=${command} />`)}
      </div>`}
  </div>`;
}

function AppRow({ a, busy, onState, onCommand }) {
  const tone = STATE_TONE[a.state] || 'neutral';
  const uninstall = async () => {
    if (!(await confirm({ title: 'הסרת אפליקציה', body: `להסיר את "${a.label || a.pkg}" מהמכשיר?`, danger: true, confirmLabel: 'הסרה' }))) return;
    onCommand('uninstall', { pkg: a.pkg }, 'נשלח להסרה');
  };
  return html`<div class="app-row">
    <div class="app-id">
      <b>${a.label || a.pkg}</b>
      <small dir="ltr" class="muted">${a.pkg}</small>
      <div class="app-tags">
        <${Badge} tone=${tone}>${STATE_TEXT[a.state] || a.state}<//>
        ${a.system ? html`<${Badge} tone="neutral">מערכת<//>` : null}
        ${a.launcher ? html`<${Badge} tone="info">בתפריט<//>` : null}
        ${a.disabled ? html`<${Badge} tone="warn">מושבתת<//>` : null}
      </div>
    </div>
    <div class="app-controls">
      ${a.state !== 'allowed' && html`<${Button} kind="ghost" small icon="check" loading=${busy} onClick=${() => onState('allowed')}>התרה<//>`}
      ${a.state !== 'blocked' && html`<${Button} kind="ghost" small icon="close" loading=${busy} onClick=${() => onState('blocked')}>חסימה<//>`}
      <div class="app-more">
        <${Button} kind="ghost" small icon="play" title="פתיחה" onClick=${() => onCommand('launch', { pkg: a.pkg })} />
        <${Button} kind="ghost" small icon="refresh" title="ניקוי נתונים" onClick=${() => onCommand('clear_data', { pkg: a.pkg }, 'נשלח ניקוי נתונים')} />
        ${!a.system && html`<${Button} kind="ghost" small icon="trash" title="הסרה" onClick=${uninstall} />`}
      </div>
    </div>
  </div>`;
}
