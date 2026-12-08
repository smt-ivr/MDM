// System settings (super admin): login methods, branding, contact, email provider.
import { api } from '../api.js';
import { html, useEffect, useState } from '../lib.js';
import { Button, Field, Icon, Input, Spinner, Toggle, toast, toastError } from '../ui.js';

export function SettingsPage() {
  const [cfg, setCfg] = useState(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => { api.get('/config').then(setCfg).catch(toastError); }, []);
  if (!cfg) return html`<div class="page"><${Spinner} /></div>`;

  const set = (k) => (v) => setCfg((c) => ({ ...c, [k]: v }));
  const bool = (k) => (v) => setCfg((c) => ({ ...c, [k]: v ? '1' : '0' }));

  const save = async () => {
    setSaving(true);
    const patch = {
      google_enabled: cfg.google_enabled, google_client_id: cfg.google_client_id || '',
      email_enabled: cfg.email_enabled, mail_from: cfg.mail_from || '',
      brand_name: cfg.brand_name || '', brand_dev: cfg.brand_dev || '',
      contact_phone: cfg.contact_phone || '', contact_email: cfg.contact_email || '', site_url: cfg.site_url || '',
      dev_org_name: cfg.dev_org_name || '', dev_support_short: cfg.dev_support_short || '',
      dev_support_long: cfg.dev_support_long || '', dev_lock_info: cfg.dev_lock_info || '',
    };
    if (cfg.resend_api_key) patch.resend_api_key = cfg.resend_api_key; // only when changed
    try { await api.post('/config', patch); toast('ההגדרות נשמרו'); setCfg((c) => ({ ...c, resend_api_key: '' })); }
    catch (err) { toastError(err); } finally { setSaving(false); }
  };

  const testMail = async () => {
    try { await api.post('/config/test-mail', {}); toast('מייל בדיקה נשלח'); }
    catch (err) { toastError(err); }
  };

  return html`<div class="page settings">
    <div class="page-head"><div class="page-title"><h1>הגדרות</h1></div>
      <${Button} kind="primary" icon="check" loading=${saving} onClick=${save}>שמירת הכול<//></div>

    <section class="settings-card">
      <h3><${Icon} name="key" size=${18} /> שיטות התחברות</h3>
      <p class="muted small">בחרו כיצד מנהלים וסוכנים נכנסים לפאנל. מומלץ להפעיל כניסת Google או קוד למייל לאבטחה גבוהה יותר מסיסמה בלבד.</p>

      <${Toggle} label="כניסה עם Google" hint="מאובטח ונוח — ללא סיסמה"
        checked=${cfg.google_enabled === '1'} onChange=${bool('google_enabled')} />
      ${cfg.google_enabled === '1' && html`<${Field} label="Google Client ID" hint="מתוך Google Cloud Console">
        <${Input} dir="ltr" value=${cfg.google_client_id} onInput=${set('google_client_id')} placeholder="xxxx.apps.googleusercontent.com" /><//>`}

      <${Toggle} label="כניסה בקוד חד‑פעמי למייל" hint="נשלח קוד בן 6 ספרות לכתובת המייל"
        checked=${cfg.email_enabled === '1'} onChange=${bool('email_enabled')} />
      ${cfg.email_enabled === '1' && html`<div class="indent">
        <${Field} label="Resend API Key" hint=${cfg.resend_api_key_set ? 'מוגדר (' + cfg.resend_api_key_hint + '). הקלידו חדש להחלפה' : 'נדרש לשליחת מיילים'}>
          <${Input} type="password" dir="ltr" value=${cfg.resend_api_key || ''} onInput=${set('resend_api_key')} placeholder=${cfg.resend_api_key_set ? '••••••••' : 're_...'} /><//>
        <${Field} label="כתובת שולח"><${Input} dir="ltr" value=${cfg.mail_from} onInput=${set('mail_from')} placeholder="SMT MDM <mdm@smti.uk>" /><//>
        <${Button} kind="ghost" small icon="mail" onClick=${testMail}>שליחת מייל בדיקה<//>
      </div>`}
    </section>

    <section class="settings-card">
      <h3><${Icon} name="building" size=${18} /> מיתוג</h3>
      <div class="form-row">
        <${Field} label="שם המערכת"><${Input} value=${cfg.brand_name} onInput=${set('brand_name')} /><//>
        <${Field} label="שורת פיתוח"><${Input} value=${cfg.brand_dev} onInput=${set('brand_dev')} /><//>
      </div>
      <${Field} label="כתובת האתר"><${Input} dir="ltr" value=${cfg.site_url} onInput=${set('site_url')} /><//>
    </section>

    <section class="settings-card">
      <h3><${Icon} name="shield" size=${18} /> הודעות מערכת במכשירים (ברירת מחדל)</h3>
      <p class="muted small">אלה מוצגים על ידי אנדרואיד בכל המכשירים — למשל כשמשתמש לוחץ על הגדרה שחסומה בניהול. אפשר להחריג מכשיר מסוים בטאב "ארגון והודעות" של אותו מכשיר.</p>
      <${Field} label="שם הארגון"><${Input} value=${cfg.dev_org_name || ''} onInput=${set('dev_org_name')} placeholder="לדוגמה: SMT ניהול מכשירים" /><//>
      <${Field} label="הודעה בלחיצה על הגדרה חסומה" hint="מופיעה כשהמשתמש לוחץ על ה‑(i) ליד הגדרה שחסומה בניהול">
        <textarea class="input" rows="2" value=${cfg.dev_support_short || ''} onInput=${(e) => set('dev_support_short')(e.currentTarget.value)} placeholder="ההגדרה הזו מנוהלת על ידי המערכת. לפרטים פנו למנהל." /><//>
      <${Field} label="מדיניות / הסבר ארוך" hint="בפרטי מנהל המכשיר בהגדרות">
        <textarea class="input" rows="3" value=${cfg.dev_support_long || ''} onInput=${(e) => set('dev_support_long')(e.currentTarget.value)} /><//>
      <${Field} label="טקסט על מסך הנעילה"><${Input} value=${cfg.dev_lock_info || ''} onInput=${set('dev_lock_info')} /><//>
    </section>

    <section class="settings-card">
      <h3><${Icon} name="phone" size=${18} /> פרטי יצירת קשר</h3>
      <p class="muted small">מוצגים למשתמש המכשיר כאשר הוא פונה דרך האפליקציה.</p>
      <div class="form-row">
        <${Field} label="טלפון"><${Input} dir="ltr" value=${cfg.contact_phone} onInput=${set('contact_phone')} /><//>
        <${Field} label="מייל"><${Input} dir="ltr" value=${cfg.contact_email} onInput=${set('contact_email')} /><//>
      </div>
    </section>
  </div>`;
}
