// Remote commands for a device + a log of recent commands and their results.
import { api } from '../api.js';
import { html, timeAgo, fileSize, useState } from '../lib.js';
import { Badge, Button, Empty, Field, Icon, Input, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';

export function CommandsTab({ id, d, commands, reload }) {
  const run = async (type, args, msg) => {
    try {
      await api.post(`/devices/${id}/command`, { type, args: args || null });
      toast(msg || (d.live ? 'נשלח למכשיר' : 'נשלח · יבוצע כשהמכשיר יתחבר'));
      setTimeout(reload, 800);
    } catch (err) { toastError(err); }
  };

  return html`<div class="commands">
    <div class="cmd-group">
      <h3><${Icon} name="play" size=${16} /> פעולות מהירות</h3>
      <div class="cmd-buttons">
        <${Button} kind="secondary" icon="eyeOff" onClick=${() => run('lock')}>כיבוי מסך (נעילה)<//>
        <${Button} kind="secondary" icon="play" onClick=${() => run('wake')}>הדלקת מסך<//>
        <${Button} kind="secondary" icon="mic" onClick=${() => run('ring', null, 'צלצול נשלח')}>צלצול לאיתור<//>
        <${Button} kind="ghost" icon="stop" onClick=${() => run('stop_ring')}>עצירת צלצול<//>
        <${Button} kind="secondary" icon="pin" onClick=${() => run('locate', null, 'בקשת מיקום נשלחה')}>אתר עכשיו<//>
        <${Button} kind="secondary" icon="refresh" onClick=${() => run('refresh')}>רענון נתונים<//>
        <${Button} kind="secondary" icon="download" onClick=${() => run('update_now', null, 'בקשת עדכון נשלחה')}>עדכון עכשיו<//>
        <${Button} kind="danger" icon="history" onClick=${async () => { if (await confirm({ title: 'הפעלה מחדש', body: 'להפעיל מחדש את המכשיר?', confirmLabel: 'הפעלה מחדש' })) run('reboot'); }}>הפעלה מחדש<//>
      </div>
    </div>

    <div class="cmd-group">
      <h3><${Icon} name="settings" size=${16} /> חיבורים ושמע</h3>
      <div class="cmd-buttons">
        <${Button} kind="ghost" onClick=${() => run('wifi_on')}>Wi‑Fi הפעלה<//>
        <${Button} kind="ghost" onClick=${() => run('wifi_off')}>Wi‑Fi כיבוי<//>
        <${Button} kind="ghost" onClick=${() => run('bt_on')}>Bluetooth הפעלה<//>
        <${Button} kind="ghost" onClick=${() => run('bt_off')}>Bluetooth כיבוי<//>
        <${Button} kind="ghost" onClick=${() => run('volume', { mute: true }, 'הושתק')}>השתקה<//>
        <${Button} kind="ghost" onClick=${() => run('lock_local', null, 'ניהול מקומי נסגר')}>סגירת ניהול במכשיר<//>
      </div>
    </div>

    <${WifiCommand} run=${run} />
    <${ApnCommand} run=${run} id=${id} d=${d} />
    <${ValueCommands} run=${run} />
    <${TextCommands} run=${run} />
    <${InstallFromLibrary} run=${run} />
    <${RemoveManagement} id=${id} d=${d} run=${run} />

    <div class="cmd-group">
      <h3><${Icon} name="history" size=${16} /> היסטוריית פקודות</h3>
      ${(!commands || commands.length === 0) ? html`<p class="muted small">אין פקודות אחרונות.</p>` : html`
        <div class="cmd-log">
          ${commands.map((c) => html`<div class="cmd-log-row" key=${c.id}>
            <${Badge} tone=${c.ok ? 'success' : c.done_at ? 'danger' : 'neutral'}>${c.ok ? 'בוצע' : c.done_at ? 'נכשל' : 'ממתין'}<//>
            <span class="cmd-type" dir="ltr">${c.type}</span>
            <span class="muted small grow" dir="auto">${c.result || ''}</span>
            <span class="muted small">${timeAgo(c.created_at)}</span>
          </div>`)}
        </div>`}
    </div>
  </div>`;
}

function WifiCommand({ run }) {
  const [ssid, setSsid] = useState('');
  const [pass, setPass] = useState('');
  return html`<div class="cmd-group">
    <h3><${Icon} name="plus" size=${16} /> הוספת רשת Wi‑Fi</h3>
    <div class="cmd-form">
      <${Input} placeholder="שם הרשת (SSID)" dir="ltr" value=${ssid} onInput=${setSsid} />
      <${Input} placeholder="סיסמה" dir="ltr" value=${pass} onInput=${setPass} />
      <${Button} kind="primary" small disabled=${!ssid.trim()} onClick=${() => { run('add_wifi', { ssid: ssid.trim(), password: pass }, 'נשלח'); setPass(''); }}>הוספה<//>
      <${Button} kind="ghost" small disabled=${!ssid.trim()} onClick=${() => run('remove_wifi', { ssid: ssid.trim() }, 'נשלח')}>הסרה<//>
    </div>
  </div>`;
}

function ApnCommand({ run, id, d }) {
  const [name, setName] = useState('xphone');
  const [apn, setApn] = useState('internet');
  const [type, setType] = useState('default');
  const [protocol, setProtocol] = useState('IPV4V6');
  const [locked, setLocked] = useState(d?.policy?.block_mobile_config === true);
  const st = d?.info?.apn;
  const list = Array.isArray(st?.list) ? st.list : [];
  const setLock = async (v) => {
    setLocked(v);
    try { await api.post(`/devices/${id}/policy`, { block_mobile_config: v }); toast(v ? 'עריכת APN במכשיר ננעלה' : 'עריכת APN במכשיר שוחררה'); }
    catch (err) { setLocked(!v); toastError(err); }
  };
  // Full release: remove the override on the device AND make sure the lock policy is off, so a
  // later sync does not re-grey the APN editor.
  const releaseApn = async () => {
    try {
      await api.post(`/devices/${id}/command`, { type: 'remove_apn', args: null });
      await api.post(`/devices/${id}/policy`, { block_mobile_config: false });
      setLocked(false);
      toast('שחרור APN נשלח — ה‑override יוסר והעריכה במכשיר תשוחרר');
    } catch (err) { toastError(err); }
  };
  return html`<div class="cmd-group">
    <h3><${Icon} name="settings" size=${16} /> הגדרת גלישה סלולרית (APN)</h3>
    <p class="muted small">מגדיר את נקודת הגישה לאינטרנט הסלולרי מרחוק (אנדרואיד 9+). משפיע רק על הסלולרי — לא על ה‑Wi‑Fi.</p>

    <div class="apn-status">
      ${st ? html`
        <div class="apn-status-head">
          <${Badge} tone=${st.enabled && list.length ? 'success' : 'neutral'}>
            ${st.enabled && list.length ? 'APN מותאם פעיל' : st.enabled ? 'מצב מותאם פעיל' : 'כבוי'}
          <//>
          <span class="muted small">דיווח מהמכשיר</span>
        </div>
        ${list.length ? html`<div class="apn-list">
          ${list.map((a, k) => html`<div class="apn-row" key=${k}>
            <b dir="ltr">${a.apn || '—'}</b>${a.name ? html`<span class="muted small" dir="ltr">· ${a.name}</span>` : ''}
          </div>`)}
        </div>` : html`<p class="muted small">אין APN מותאם שהוגדר דרך הניהול.</p>`}
      ` : html`<p class="muted small">המכשיר עדיין לא דיווח על מצב APN (או אנדרואיד מתחת ל‑9).</p>`}
    </div>

    <${Toggle} label="לאפשר הגדרת APN רק דרך הניהול"
      hint="נעילת עריכת רשתות סלולריות במכשיר — המשתמש לא יוכל לשנות APN ידנית. אופציונלי."
      checked=${locked} onChange=${setLock} />

    <div class="cmd-form">
      <${Input} placeholder="שם" dir="ltr" value=${name} onInput=${setName} />
      <${Input} placeholder="APN" dir="ltr" value=${apn} onInput=${setApn} />
    </div>
    <div class="cmd-form">
      <${Input} placeholder="סוג APN (default)" dir="ltr" value=${type} onInput=${setType} />
      <${Input} placeholder="פרוטוקול (IPV4V6)" dir="ltr" value=${protocol} onInput=${setProtocol} />
    </div>
    <div class="cmd-form">
      <${Button} kind="primary" small disabled=${!apn.trim()}
        onClick=${() => run('add_apn', { name: name.trim(), apn: apn.trim(), type: type.trim() || 'default', protocol: protocol.trim() || 'IPV4V6', roaming: protocol.trim() || 'IPV4V6' }, 'הגדרת APN נשלחה')}>שליחת APN<//>
      <${Button} kind="ghost" small onClick=${releaseApn}>שחרור הגדרות APN (ביטול והסרת נעילה)<//>
    </div>
  </div>`;
}

function ValueCommands({ run }) {
  const [vol, setVol] = useState(50);
  const [br, setBr] = useState(50);
  const [to, setTo] = useState(30);
  return html`<div class="cmd-group">
    <h3><${Icon} name="settings" size=${16} /> בקרה</h3>
    <div class="slider-row"><label>עוצמת שמע</label>
      <input type="range" min="0" max="100" value=${vol} onInput=${(e) => setVol(+e.currentTarget.value)} />
      <b>${vol}%</b><${Button} small kind="ghost" onClick=${() => run('volume', { level: vol })}>החל<//></div>
    <div class="slider-row"><label>בהירות</label>
      <input type="range" min="0" max="100" value=${br} onInput=${(e) => setBr(+e.currentTarget.value)} />
      <b>${br}%</b><${Button} small kind="ghost" onClick=${() => run('brightness', { level: br })}>החל<//></div>
    <div class="slider-row"><label>כיבוי מסך</label>
      <input type="range" min="15" max="600" step="15" value=${to} onInput=${(e) => setTo(+e.currentTarget.value)} />
      <b>${to} שנ׳</b><${Button} small kind="ghost" onClick=${() => run('screen_timeout', { seconds: to })}>החל<//></div>
    <${TimezoneRow} run=${run} />
  </div>`;
}

function TimezoneRow({ run }) {
  const [tz, setTz] = useState('Asia/Jerusalem');
  return html`<div class="cmd-form" style="margin-top:10px">
    <${Input} dir="ltr" placeholder="אזור זמן, למשל Asia/Jerusalem" value=${tz} onInput=${setTz} />
    <${Button} small kind="ghost" onClick=${() => tz.trim() && run('timezone', { tz: tz.trim() })}>החלת אזור זמן<//>
  </div>`;
}

function InstallFromLibrary({ run }) {
  const { data, loading } = useLoad(() => api.get('/library'), []);
  const files = data?.files || [];
  return html`<div class="cmd-group">
    <h3><${Icon} name="download" size=${16} /> התקנת אפליקציה מהספרייה</h3>
    ${loading ? null : files.length === 0 ? html`<p class="muted small">הספרייה ריקה. העלו APK בלשונית "התקנות".</p>` : html`
      <div class="install-list">
        ${files.map((f) => html`<div class="install-row" key=${f.id}>
          <div class="install-id"><b dir="auto">${f.name}</b><small class="muted" dir="ltr">${f.pkg || ''} · ${fileSize(f.size)}</small></div>
          <${Button} kind="secondary" small icon="download" onClick=${() => run('install', { file: f.id }, 'נשלח להתקנה')}>התקנה<//>
        </div>`)}
      </div>`}
  </div>`;
}

function TextCommands({ run }) {
  const [say, setSay] = useState('');
  const [url, setUrl] = useState('');
  const [msg, setMsg] = useState('');
  const openUrl = () => {
    const u = url.trim();
    if (!/^https?:\/\//.test(u)) return toast('קישור צריך להתחיל ב‑https://', 'error');
    run('open_url', { url: u }); setUrl('');
  };
  return html`<div class="cmd-group">
    <h3><${Icon} name="send" size=${16} /> הודעות וקישורים</h3>
    <div class="cmd-form">
      <${Input} placeholder="טקסט להקראה במכשיר" value=${say} onInput=${setSay} />
      <${Button} kind="primary" small disabled=${!say.trim()} onClick=${() => { run('say', { text: say.trim() }); setSay(''); }}>הקראה<//>
    </div>
    <div class="cmd-form">
      <${Input} placeholder="https://…" dir="ltr" value=${url} onInput=${setUrl} />
      <${Button} kind="primary" small disabled=${!url.trim()} onClick=${openUrl}>פתיחת קישור<//>
    </div>
    <div class="cmd-form">
      <${Input} placeholder="הודעה שתוצג על מסך המכשיר" value=${msg} onInput=${setMsg} />
      <${Button} kind="primary" small disabled=${!msg.trim()} onClick=${() => { run('message', { text: msg.trim() }, 'נשלח'); setMsg(''); }}>הצגה על המסך<//>
    </div>
  </div>`;
}

function RemoveManagement({ id, d, run }) {
  const release = async () => {
    if (!(await confirm({ title: 'שחרור המכשיר', body: 'כל החסימות יוסרו והמכשיר ישוחרר כך שאפשר להסיר את האפליקציה. להמשיך?', danger: true, confirmLabel: 'שחרור' }))) return;
    run('release', null, 'פקודת שחרור נשלחה');
  };
  return html`<div class="cmd-group danger-group">
    <h3><${Icon} name="logout" size=${16} /> הסרת הניהול</h3>
    <p class="muted small">שחרור מבטל את כל החסימות ומאפשר להסיר את האפליקציה מהמכשיר.</p>
    <div class="cmd-buttons">
      <${Button} kind="danger" icon="logout" onClick=${release}>שחרור המכשיר מרחוק<//>
    </div>
    ${d.release_code_val && html`<p class="muted small">קוד שחרור ידני (ללא אינטרנט): <code dir="ltr">${d.release_code_val}</code></p>`}
  </div>`;
}
