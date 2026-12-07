// Device policy editor. Grouped sections; every change saves immediately and patches local state.
import { api } from '../api.js';
import { html, useMemo, useState } from '../lib.js';
import { Button, CheckList, Field, Icon, Input, Select, Toggle, toast, toastError } from '../ui.js';

export function PolicyTab({ id, policy, apps, patchPolicy }) {
  const [saving, setSaving] = useState(false);
  const save = async (partial) => {
    patchPolicy(partial); // optimistic
    setSaving(true);
    try { await api.post(`/devices/${id}/policy`, partial); }
    catch (err) { toastError(err); }
    finally { setSaving(false); }
  };

  const appOptions = useMemo(() => apps
    .filter((a) => a.installed && (a.launcher || !a.system))
    .map((a) => ({ value: a.pkg, label: a.label || a.pkg, sub: a.pkg }))
    .sort((a, b) => String(a.label).localeCompare(b.label, 'he')), [apps]);

  const T = (key, label, hint) => html`<${Toggle} label=${label} hint=${hint}
    checked=${!!policy[key]} onChange=${(v) => save({ [key]: v })} />`;

  return html`<div class="policy">
    ${saving && html`<div class="save-hint"><span class="spinner" /> שומר…</div>`}

    <${Section} icon="shield" title="רשת וסינון" desc="הגדרות חיבור, DNS וסינון אינטרנט">
      <${Field} label="DNS פרטי (Private DNS)" hint="כתובת שרת סינון, לדוגמה dns.netfree.link">
        <${Input} dir="ltr" value=${policy.private_dns} onInput=${(v) => save({ private_dns: v })} placeholder="ללא" /><//>
      <div class="toggle-grid">
        ${T('firewall', 'חומת אש פנימית', 'סינון אינטרנט לפי אפליקציה')}
        ${T('dns_log', 'תיעוד דומיינים', 'דיווח אילו דומיינים כל אפליקציה פונה אליהם')}
        ${T('block_add_wifi', 'חסימת הוספת רשתות Wi‑Fi')}
        ${T('block_tethering', 'חסימת שיתוף אינטרנט (Hotspot)')}
        ${T('block_vpn_config', 'חסימת שינוי הגדרות VPN')}
        ${T('vpn_lockdown', 'ללא אינטרנט ללא VPN')}
        ${T('block_mobile_config', 'חסימת שינוי הגדרות רשת סלולרית')}
        ${T('block_airplane', 'חסימת מצב טיסה')}
      </div>
      <${Field} label="דומיינים חסומים לכולם" hint="דומיין בכל שורה">
        <textarea class="input" rows="3" dir="ltr" value=${(policy.dns_block || '')}
          onChange=${(e) => save({ dns_block: e.currentTarget.value })} placeholder="example.com" /><//>
    <//>

    <${Section} icon="settings" title="חומרה והגבלות" desc="רכיבי המכשיר שהמשתמש רשאי להפעיל">
      <div class="toggle-grid">
        ${T('block_camera', 'חסימת מצלמה')}
        ${T('block_screenshot', 'חסימת צילום מסך')}
        ${T('block_bluetooth', 'חסימת Bluetooth')}
        ${T('block_bt_sharing', 'חסימת שיתוף ב‑Bluetooth')}
        ${T('block_usb_file', 'חסימת העברת קבצים ב‑USB')}
        ${T('block_usb_media', 'חסימת התקני אחסון USB')}
        ${T('block_volume', 'נעילת עוצמת שמע')}
        ${T('block_brightness', 'נעילת בהירות')}
        ${T('block_sms', 'חסימת SMS')}
        ${T('block_calls', 'חסימת שיחות')}
      </div>
    <//>

    <${Section} icon="pin" title="מיקום" desc="מעקב ואיתור המכשיר">
      <div class="toggle-grid">
        ${T('track_location', 'מעקב מיקום')}
        ${T('block_location_config', 'חסימת כיבוי מיקום')}
      </div>
    <//>

    <${Section} icon="eye" title="שלט רחוק" desc="צפייה ושליטה במכשיר מרחוק">
      <div class="toggle-grid">
        ${T('remote_screen', 'צפייה ושליטה במסך', 'דורש שירות נגישות במכשיר')}
        ${T('remote_camera', 'צפייה במצלמה')}
        ${T('remote_notice', 'הצגת התראה בעת צפייה')}
      </div>
    <//>

    <${Section} icon="shield" title="הסתרה והגנה" desc="התנהגות האפליקציה במכשיר">
      <div class="toggle-grid">
        ${T('agent_always', 'פעולה רציפה', 'כבוי = מתעורר כל 15 דקות בלבד')}
        ${T('hide_icon', 'הסתרת האייקון')}
        ${T('hide_notice', 'הסתרת ההתראה הקבועה')}
        ${T('allow_contact', 'אפשרות לפנות מהמכשיר')}
      </div>
      ${policy.hide_icon && html`<${Field} label="קוד פתיחה מוסתר" hint="מקישים *#*#קוד#*#* בחייגן כדי לפתוח">
        <${Input} dir="ltr" value=${policy.open_code} onInput=${(v) => save({ open_code: v })} placeholder="לדוגמה 12345" /><//>`}
    <//>

    <${Section} icon="trash" title="הגנת אפליקציות" desc="אילו אפליקציות מוגנות מפני שינוי">
      <${AppPicker} label="לא ניתנות להסרה" value=${policy.no_uninstall_apps || []} options=${appOptions} onChange=${(v) => save({ no_uninstall_apps: v })} />
      <${AppPicker} label="לא ניתנות לעצירה / ניקוי" value=${policy.no_control_apps || []} options=${appOptions} onChange=${(v) => save({ no_control_apps: v })} />
      <${AppPicker} label="מופעלות מחדש אם מושבתות" value=${policy.no_disable_apps || []} options=${appOptions} onChange=${(v) => save({ no_disable_apps: v })} />
    <//>

    <${Section} icon="grid" title="מצב קיוסק" desc="הגבלת המכשיר לאפליקציות נבחרות בלבד">
      <${AppPicker} label="אפליקציות הקיוסק" value=${policy.kiosk_apps || []} options=${appOptions} onChange=${(v) => save({ kiosk_apps: v })} />
      ${(policy.kiosk_apps || []).length > 0 && html`<div class="toggle-grid">
        ${T('kiosk_home', 'כפתור בית')}
        ${T('kiosk_recents', 'כפתור אפליקציות אחרונות')}
        ${T('kiosk_notifications', 'מגירת התראות')}
        ${T('kiosk_status', 'שורת מצב')}
        ${T('kiosk_power', 'תפריט כיבוי')}
      </div>`}
    <//>

    <${Section} icon="key" title="ניהול מקומי במכשיר" desc="מסך ניהול בתוך האפליקציה, מאחורי קוד">
      ${T('local_admin', 'הפעלת ניהול מקומי')}
      ${policy.local_admin && html`<${Field} label="קוד גישה (PIN)">
        <${Input} dir="ltr" value=${policy.local_pin} onInput=${(v) => save({ local_pin: v })} placeholder="קוד מספרי" /><//>`}
    <//>
  </div>`;
}

function Section({ icon, title, desc, children }) {
  const [open, setOpen] = useState(true);
  return html`<section class=${'policy-section' + (open ? '' : ' collapsed')}>
    <button class="section-head" onClick=${() => setOpen(!open)}>
      <span class="section-icon"><${Icon} name=${icon} size=${18} /></span>
      <span class="section-title"><b>${title}</b><small>${desc}</small></span>
      <span class="section-chevron"><${Icon} name="chevron" size=${18} /></span>
    </button>
    ${open && html`<div class="section-body">${children}</div>`}
  </section>`;
}

/** A labelled multi-select of apps, collapsed to a count until opened. */
function AppPicker({ label, value, options, onChange }) {
  const [open, setOpen] = useState(false);
  return html`<div class="app-picker">
    <button class="picker-head" onClick=${() => setOpen(!open)}>
      <span>${label}</span>
      <span class="muted small">${value.length ? `${value.length} נבחרו` : 'ללא'}</span>
    </button>
    ${open && html`<${CheckList} options=${options} value=${value} onChange=${onChange} searchable empty="אין אפליקציות" />`}
  </div>`;
}
