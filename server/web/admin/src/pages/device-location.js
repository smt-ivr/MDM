// Device location: a Leaflet map (loaded on demand), "locate now", and live usage/status.
import { api } from '../api.js';
import { html, timeAgo, fullDate, useEffect, useRef, useState } from '../lib.js';
import { Button, Empty, Icon, toast, toastError } from '../ui.js';

const LEAFLET_JS = 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.js';
const LEAFLET_CSS = 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.css';

let leafletPromise = null;
function loadLeaflet() {
  if (window.L) return Promise.resolve(window.L);
  if (leafletPromise) return leafletPromise;
  leafletPromise = new Promise((resolve, reject) => {
    const css = document.createElement('link');
    css.rel = 'stylesheet'; css.href = LEAFLET_CSS; document.head.appendChild(css);
    const js = document.createElement('script');
    js.src = LEAFLET_JS; js.onload = () => resolve(window.L); js.onerror = reject;
    document.head.appendChild(js);
  });
  return leafletPromise;
}

export function LocationTab({ id, d, track, reload }) {
  const l = d.loc;
  const mapRef = useRef();
  const mapObj = useRef(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!l) return;
    let dead = false;
    loadLeaflet().then((L) => {
      if (dead || !mapRef.current) return;
      if (mapObj.current) { mapObj.current.remove(); mapObj.current = null; }
      const map = L.map(mapRef.current).setView([l.lat, l.lng], 15);
      mapObj.current = map;
      L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19, attribution: '© OpenStreetMap', referrerPolicy: 'strict-origin-when-cross-origin',
      }).addTo(map);
      const pts = (track || []).map((t) => [t.lat, t.lng]);
      if (pts.length > 1) L.polyline(pts, { color: '#2f77bd', weight: 4, opacity: 0.7 }).addTo(map);
      L.marker([l.lat, l.lng]).addTo(map).bindPopup(`${d.name || ''}<br>${timeAgo(l.at)}`);
    }).catch(() => {});
    return () => { dead = true; if (mapObj.current) { mapObj.current.remove(); mapObj.current = null; } };
  }, [l?.lat, l?.lng, l?.at]);

  const locate = async () => {
    setBusy(true);
    try { await api.post(`/devices/${id}/command`, { type: 'locate' }); toast('מאתר… המפה תתעדכן תוך מספר שניות'); }
    catch (err) { toastError(err); }
    setBusy(false);
    setTimeout(reload, 6000); setTimeout(reload, 15000);
  };

  const i = d.info || {};
  return html`<div class="location">
    <div class="loc-head">
      <h3><${Icon} name="pin" size=${16} /> מיקום</h3>
      <span class="grow" />
      ${l && html`<a class="btn btn-ghost btn-sm" target="_blank" rel="noopener"
        href=${`https://www.google.com/maps?q=${l.lat},${l.lng}`}><${Icon} name="external" size=${16} /><span>Google Maps</span></a>`}
      <${Button} kind="primary" small icon="pin" loading=${busy} onClick=${locate}>אתר עכשיו<//>
    </div>

    ${l ? html`
      <div class="muted small loc-meta">
        נקלט ${timeAgo(l.at)} · ${fullDate(l.at)}${l.acc ? ` · דיוק ${l.acc} מ׳` : ''}${l.speed ? ` · ${l.speed} קמ״ש` : ''}
        ${d.live ? '' : ' · המיקום האחרון לפני ניתוק'}
      </div>
      <div class="map" ref=${mapRef} />`
    : html`<${Empty} icon="pin" title="עדיין אין מיקום">
        ${d.policy?.track_location ? 'המיקום יופיע לאחר שהמכשיר יקלוט GPS.' : 'מעקב המיקום כבוי. ניתן להפעיל בלשונית המדיניות.'}
      <//>`}

    ${(i.foreground || i.audio || i.inCall) && html`<div class="info-card">
      <h3>מה קורה כעת</h3>
      <div class="info-grid">
        ${i.foreground && html`<div class="kv"><span class="k">אפליקציה בחזית</span><span class="v" dir="auto">${i.foreground}</span></div>`}
        <div class="kv"><span class="k">שמע</span><span class="v">${i.audio ? 'מתנגן' : 'שקט'}${i.inCall ? ' · בשיחה' : ''}</span></div>
      </div>
    </div>`}

    ${Array.isArray(i.usage) && i.usage.length > 0 && html`<div class="info-card">
      <h3>שימוש היום</h3>
      <div class="usage-list">
        ${i.usage.map((u) => { const hh = Math.floor(u.min / 60), mm = u.min % 60;
          return html`<div class="usage-row"><span dir="auto">${u.pkg}</span>
            <span class="muted small">${hh ? hh + ' שע׳ ' : ''}${mm} דק׳</span></div>`; })}
      </div>
    </div>`}
  </div>`;
}
