// Live screen mirroring (interactive) and camera view over a WebSocket to the device.
import { api, siteUrl } from '../api.js';
import { html, useEffect, useRef, useState } from '../lib.js';
import { Button, Icon, toast, toastError } from '../ui.js';

function wsUrl(id) {
  return siteUrl('/api/admin/screen/' + encodeURIComponent(id)).replace(/^http/, 'ws');
}

export function ScreenTab({ id, d }) {
  const [mode, setMode] = useState('screen'); // 'screen' | 'camera'
  const p = d.policy || {};

  let warn = null;
  if (mode === 'screen') {
    if (p.remote_screen === false) warn = 'צפייה במסך כבויה במדיניות המכשיר. הפעילו "צפייה ושליטה במסך" בלשונית המדיניות.';
    else if (p.agent_always === false) warn = 'המכשיר במצב חיסכון ואינו מחובר כל הזמן. הפעילו "פעולה רציפה" כדי לצפות.';
  } else {
    if (p.remote_camera === false) warn = 'צפייה במצלמה כבויה במדיניות המכשיר.';
    else if (p.block_camera) warn = 'המצלמה חסומה בהגבלות המכשיר.';
  }

  const enableRemote = async () => {
    try { await api.post(`/devices/${id}/command`, { type: 'enable_remote' }); toast('בקשת הפעלה נשלחה למכשיר'); }
    catch (err) { toastError(err); }
  };

  return html`<div class="screen-tab">
    <div class="segmented">
      <button class=${mode === 'screen' ? 'on' : ''} onClick=${() => setMode('screen')}>מסך</button>
      <button class=${mode === 'camera' ? 'on' : ''} onClick=${() => setMode('camera')}>מצלמה</button>
    </div>
    ${warn && html`<div class="alert alert-warn">${warn}
      <${Button} small kind="ghost" onClick=${enableRemote}>שליחת הפעלה<//></div>`}
    ${mode === 'screen'
      ? html`<${ScreenView} key="s" id=${id} deviceId=${d.id} />`
      : html`<${CameraView} key="c" id=${id} deviceId=${d.id} />`}
  </div>`;
}

/** Opens the WebSocket, decodes frames whose first byte matches `want`, draws them to an <img>. */
function useFrames(deviceId, want, onOpen) {
  const imgRef = useRef();
  const wsRef = useRef(null);
  const [status, setStatus] = useState('מתחבר…');
  const stat = useRef({ frames: 0, last: 0, url: null });

  useEffect(() => {
    const ws = new WebSocket(wsUrl(deviceId));
    ws.binaryType = 'blob';
    wsRef.current = ws;
    ws.onopen = () => { setStatus('מחובר, ממתין לתמונה…'); onOpen(ws); };
    ws.onclose = () => setStatus('החיבור נסגר');
    ws.onerror = () => setStatus('שגיאת חיבור');
    ws.onmessage = async (e) => {
      if (!(e.data instanceof Blob)) return;
      const head = new Uint8Array(await e.data.slice(0, 1).arrayBuffer());
      if (head[0] !== want) return;
      const u = URL.createObjectURL(e.data.slice(1));
      const img = imgRef.current; if (!img) return;
      const prev = stat.current.url;
      img.onload = () => { if (prev && prev !== u) URL.revokeObjectURL(prev); };
      img.src = u; stat.current.url = u; stat.current.frames++; stat.current.last = Date.now();
    };
    const timer = setInterval(() => {
      const s = stat.current;
      if (s.last && Date.now() - s.last > 6000) setStatus('אין תמונה (המסך כבוי או המכשיר מנותק)');
      else if (s.last) setStatus('חי · ' + s.frames + ' תמונות');
    }, 1000);
    return () => { clearInterval(timer); try { ws.close(); } catch {} if (stat.current.url) URL.revokeObjectURL(stat.current.url); };
  }, [deviceId]);

  const send = (o) => { const ws = wsRef.current; if (ws && ws.readyState === 1) ws.send(JSON.stringify(o)); };
  return { imgRef, status, send };
}

function ScreenView({ id, deviceId }) {
  const { imgRef, status, send } = useFrames(deviceId, 83, (ws) => ws.send(JSON.stringify({ t: 'screen', on: true })));
  const down = useRef(null);
  const [text, setText] = useState('');

  const onDown = (e) => {
    e.preventDefault();
    const r = e.currentTarget.getBoundingClientRect();
    down.current = { x: (e.clientX - r.left) / r.width, y: (e.clientY - r.top) / r.height, t: Date.now() };
  };
  const onUp = (e) => {
    const dn = down.current; if (!dn) return;
    const r = e.currentTarget.getBoundingClientRect();
    const x = (e.clientX - r.left) / r.width, y = (e.clientY - r.top) / r.height, dt = Date.now() - dn.t;
    const moved = Math.abs(x - dn.x) > 0.02 || Math.abs(y - dn.y) > 0.02;
    if (moved) send({ t: 'swipe', x1: dn.x, y1: dn.y, x2: x, y2: y, ms: Math.max(150, Math.min(1500, dt)) });
    else send({ t: dt > 550 ? 'long' : 'tap', x: dn.x, y: dn.y });
    down.current = null;
  };

  const KEYS = [['back', 'חזרה'], ['home', 'בית'], ['recents', 'אחרונות'], ['notifications', 'התראות']];
  return html`<div class="mirror">
    <div class="mirror-bar">
      ${KEYS.map(([k, label]) => html`<${Button} key=${k} kind="ghost" small onClick=${() => send({ t: 'key', k })}>${label}<//>`)}
      <${Button} kind="ghost" small onClick=${() => api.post(`/devices/${id}/command`, { type: 'wake' })}>הדלקת מסך<//>
      <span class="grow" /><span class="muted small">${status}</span>
    </div>
    <div class="mirror-frame">
      <img ref=${imgRef} draggable="false" onPointerDown=${onDown} onPointerUp=${onUp} alt="" />
    </div>
    <div class="mirror-input">
      <input class="input" placeholder="טקסט להקלדה בשדה הפעיל" value=${text} onInput=${(e) => setText(e.currentTarget.value)} />
      <${Button} small onClick=${() => { if (text) { send({ t: 'text', s: text }); setText(''); } }}>הקלד<//>
      <${Button} small kind="ghost" onClick=${() => send({ t: 'enter' })}>אנטר<//>
    </div>
    <p class="muted small">לחיצה = הקשה · לחיצה ארוכה = לחיצה ארוכה · גרירה = החלקה · כ‑2–3 תמונות בשנייה.</p>
  </div>`;
}

function CameraView({ deviceId }) {
  const [facing, setFacing] = useState('back');
  const [zoom, setZoom] = useState(1);
  const { imgRef, status, send } = useFrames(deviceId, 67, (ws) => ws.send(JSON.stringify({ t: 'camera', on: true, facing: 'back', zoom: 1 })));
  const apply = (f, z) => send({ t: 'camera', on: true, facing: f, zoom: z });

  return html`<div class="mirror">
    <div class="mirror-bar">
      <div class="segmented">
        <button class=${facing === 'back' ? 'on' : ''} onClick=${() => { setFacing('back'); apply('back', zoom); }}>אחורית</button>
        <button class=${facing === 'front' ? 'on' : ''} onClick=${() => { setFacing('front'); apply('front', zoom); }}>קדמית</button>
      </div>
      <span class="grow" /><span class="muted small">${status}</span>
    </div>
    <div class="mirror-frame"><img ref=${imgRef} draggable="false" alt="" /></div>
    <div class="slider-row"><label>זום</label>
      <input type="range" min="1" max="8" step="0.5" value=${zoom}
        onInput=${(e) => { const z = +e.currentTarget.value; setZoom(z); apply(facing, z); }} />
      <b>${zoom}×</b></div>
  </div>`;
}
