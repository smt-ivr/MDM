// Device list: search, status/network filters, quick approve for pending devices.
import { api } from '../api.js';
import { html, navigate, norm, timeAgo, useMemo, useState } from '../lib.js';
import { Badge, Button, Empty, ErrorBox, Icon, Search, Spinner, toastError, useLoad } from '../ui.js';

// Network transport label.
const NET = { wifi: 'Wi‑Fi', cellular: 'סלולרי', ethernet: 'כבל', other: 'רשת' };

/** A device reports info.filter as the kosher network it detected ("נטפרי" etc.). */
function netFilter(d) { return d.info && d.info.filter ? d.info.filter : null; }

function statusTone(d) {
  if (d.status === 'pending') return 'warn';
  if (!d.is_owner) return 'danger';
  return d.online ? 'success' : 'neutral';
}
function statusText(d) {
  if (d.status === 'pending') return 'ממתין לאישור';
  if (d.status === 'rejected') return 'נדחה';
  return d.online ? (d.live ? 'מחובר' : 'פעיל') : 'לא מקוון';
}

export function DevicesPage({ me }) {
  const { data, error, loading, reload, setData } = useLoad(() => api.get('/devices'), []);
  const [q, setQ] = useState('');
  const [tab, setTab] = useState('all'); // all | pending | netfree | offline

  const devices = data?.devices || [];
  const counts = useMemo(() => ({
    all: devices.length,
    pending: devices.filter((d) => d.status === 'pending').length,
    netfree: devices.filter((d) => netFilter(d)).length,
    offline: devices.filter((d) => d.status !== 'pending' && !d.online).length,
  }), [devices]);

  const shown = useMemo(() => {
    const nq = norm(q);
    return devices.filter((d) => {
      if (tab === 'pending' && d.status !== 'pending') return false;
      if (tab === 'netfree' && !netFilter(d)) return false;
      if (tab === 'offline' && (d.status === 'pending' || d.online)) return false;
      if (!nq) return true;
      return [d.name, d.model, d.manufacturer, d.account_name, netFilter(d), d.id].some((x) => norm(x).includes(nq));
    });
  }, [devices, q, tab]);

  const quickAct = async (d, action) => {
    try {
      await api.post(`/devices/${d.id}/${action}`);
      setData((s) => ({ ...s, devices: s.devices.map((x) => x.id === d.id ? { ...x, status: action === 'approve' ? 'active' : 'rejected' } : x) }));
    } catch (err) { toastError(err); }
  };

  const TABS = [
    ['all', 'הכול', counts.all],
    ['pending', 'ממתינים', counts.pending],
    ['netfree', 'נטפרי', counts.netfree],
    ['offline', 'לא מקוונים', counts.offline],
  ];

  return html`<div class="page">
    <div class="page-head">
      <div class="page-title"><h1>מכשירים</h1>
        ${data?.published && html`<span class="muted small">גרסה מפורסמת: ${data.published.versionName} (${data.published.versionCode})</span>`}</div>
      <${Button} kind="ghost" small icon="refresh" onClick=${reload}>רענון<//>
    </div>

    <div class="toolbar">
      <${Search} value=${q} onInput=${setQ} placeholder="חיפוש לפי שם, דגם, רשת…" />
      <div class="segmented">
        ${TABS.map(([k, label, n]) => html`<button key=${k} class=${tab === k ? 'on' : ''} onClick=${() => setTab(k)}>
          ${label}${n ? html` <span class="seg-count">${n}</span>` : ''}</button>`)}
      </div>
    </div>

    <${ErrorBox} error=${error} onRetry=${reload} />
    ${loading && !data ? html`<${Spinner} />` : shown.length === 0 ? html`
      <${Empty} icon="shield" title=${q || tab !== 'all' ? 'אין מכשירים התואמים לסינון' : 'עדיין אין מכשירים'}>
        ${tab === 'netfree' ? 'אף מכשיר לא דיווח על רשת נטפרי כרגע.' : 'מכשירים חדשים יופיעו כאן לאחר ההתקנה.'}
      <//>` : html`
      <div class="device-grid">
        ${shown.map((d) => html`<${DeviceCard} key=${d.id} d=${d} isSuper=${me.is_super} published=${data?.published} onAct=${quickAct} />`)}
      </div>`}
  </div>`;
}

function DeviceCard({ d, isSuper, published, onAct }) {
  const nf = netFilter(d);
  const net = d.info?.net;
  const open = () => navigate('/device/' + d.id);
  const outdated = published && d.version_code && d.version_code < published.versionCode;
  return html`<article class=${'device-card' + (d.status === 'pending' ? ' is-pending' : '')}>
    <button class="device-main" onClick=${open}>
      <span class=${'dot dot-' + statusTone(d)} />
      <div class="device-info">
        <div class="device-name">
          <b>${d.name || 'מכשיר ללא שם'}</b>
          ${nf && html`<span class="net-badge" title=${'רשת מסוננת: ' + nf}><${Icon} name="shield" size=${12} /> ${nf}</span>`}
        </div>
        <div class="device-sub">
          ${[d.manufacturer, d.model].filter(Boolean).join(' ') || 'מכשיר'} · אנדרואיד ${d.android || '?'}
          ${net ? ' · ' + (NET[net] || net) : ''}
          ${d.info?.ssid ? ` · ${d.info.ssid}` : ''}
        </div>
        <div class="device-meta">
          <${Badge} tone=${statusTone(d)}>${statusText(d)}<//>
          ${d.version_name ? html`<span class="muted small" dir="ltr" title="גרסת האפליקציה במכשיר">גרסה ${d.version_name}</span>` : null}
          ${outdated ? html`<${Badge} tone="warn">עדכון זמין<//>` : null}
          ${d.info?.battery != null && html`<span class="muted small">🔋 ${d.info.battery}%</span>`}
          ${d.pending_apps ? html`<${Badge} tone="warn">${d.pending_apps} אפליקציות ממתינות<//>` : null}
          ${!d.is_owner && d.status !== 'pending' ? html`<${Badge} tone="danger">לא מנהל מכשיר<//>` : null}
          ${isSuper && d.account_name ? html`<span class="muted small"><${Icon} name="user" size=${12} /> ${d.account_name}</span>` : null}
          <span class="muted small">${d.last_seen ? 'נראה ' + timeAgo(d.last_seen) : 'נרשם ' + timeAgo(d.created_at)}</span>
        </div>
      </div>
      <${Icon} name="chevron" size=${18} />
    </button>
    ${d.status === 'pending' && html`<div class="device-actions">
      <${Button} kind="primary" small icon="check" onClick=${() => onAct(d, 'approve')}>אישור<//>
      <${Button} kind="ghost" small icon="close" onClick=${() => onAct(d, 'reject')}>דחייה<//>
    </div>`}
  </article>`;
}
