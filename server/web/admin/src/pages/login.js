// Sign-in screen. Reads /auth/options for the enabled methods and brand text,
// then offers Google, password, and email-code login as configured.
import { api } from '../api.js';
import { html, useEffect, useRef, useState } from '../lib.js';
import { Button, Field, Icon, Input, toastError } from '../ui.js';

export function LoginPage({ onLoggedIn }) {
  const [opt, setOpt] = useState(null);
  const [mode, setMode] = useState('pw'); // 'pw' | 'email'

  useEffect(() => {
    let alive = true;
    api.get('/auth/options').then((o) => alive && setOpt(o)).catch(() => alive && setOpt({}));
    return () => { alive = false; };
  }, []);

  const brand = opt?.brand_name || window.MDM?.brand_name || 'SMT MDM';
  const sub = opt?.brand_dev || window.MDM?.brand_dev || 'ניהול מכשירים';

  return html`<div class="login">
    <div class="login-card">
      <div class="login-head">
        <span class="login-logo"><${Icon} name="shield" size=${30} /></span>
        <div><h1>${brand}</h1><p>${sub}</p></div>
      </div>

      ${opt == null ? html`<div class="login-body"><div class="loading"><span class="spinner" /></div></div>` : html`
        <div class="login-body">
          ${opt.google_client_id && html`<${GoogleButton} clientId=${opt.google_client_id} onLoggedIn=${onLoggedIn} />`}
          ${opt.google_client_id && opt.email_enabled && html`<div class="or"><span>או</span></div>`}

          ${opt.email_enabled && html`<div class="login-tabs">
            <button class=${mode === 'pw' ? 'on' : ''} onClick=${() => setMode('pw')}>סיסמה</button>
            <button class=${mode === 'email' ? 'on' : ''} onClick=${() => setMode('email')}>קוד למייל</button>
          </div>`}

          ${mode === 'pw'
            ? html`<${PasswordForm} onLoggedIn=${onLoggedIn} />`
            : html`<${EmailForm} onLoggedIn=${onLoggedIn} />`}
        </div>`}
    </div>
    <a class="login-credit" href="https://smti.uk" target="_blank" rel="noopener">פותח ע״י SMT</a>
  </div>`;
}

function PasswordForm({ onLoggedIn }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    try { await api.post('/auth/login', { email: email.trim(), password }); onLoggedIn(); }
    catch (err) { toastError(err); setBusy(false); }
  };
  return html`<form class="form" onSubmit=${submit}>
    <${Field} label="כתובת מייל">
      <${Input} type="email" autocomplete="username" dir="ltr" placeholder="name@example.com"
        value=${email} onInput=${setEmail} /><//>
    <${Field} label="סיסמה">
      <${Input} type="password" autocomplete="current-password" placeholder="הסיסמה שלך"
        value=${password} onInput=${setPassword} /><//>
    <${Button} kind="primary" loading=${busy} onClick=${submit}>כניסה<//>
    <button type="submit" hidden />
  </form>`;
}

function EmailForm({ onLoggedIn }) {
  const [email, setEmail] = useState('');
  const [sent, setSent] = useState(false);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);

  const start = async (e) => {
    e.preventDefault();
    setBusy(true);
    try { await api.post('/auth/email/start', { email: email.trim() }); } catch {}
    setSent(true); setBusy(false);
  };
  const verify = async (e) => {
    e.preventDefault();
    setBusy(true);
    try { await api.post('/auth/email/verify', { email: email.trim(), code: code.trim() }); onLoggedIn(); }
    catch (err) { toastError(err); setBusy(false); }
  };

  if (!sent) return html`<form class="form" onSubmit=${start}>
    <${Field} label="כתובת מייל">
      <${Input} type="email" autocomplete="username" dir="ltr" placeholder="name@example.com"
        value=${email} onInput=${setEmail} /><//>
    <${Button} kind="primary" loading=${busy} onClick=${start}>שליחת קוד<//>
    <button type="submit" hidden />
  </form>`;

  return html`<form class="form" onSubmit=${verify}>
    <p class="muted small">אם המייל רשום במערכת, נשלח אליו קוד בן 6 ספרות.</p>
    <${Field} label="קוד אימות">
      <${Input} inputmode="numeric" dir="ltr" placeholder="______" class="code-input"
        value=${code} onInput=${setCode} /><//>
    <${Button} kind="primary" loading=${busy} onClick=${verify}>כניסה<//>
    <button class="link" type="button" onClick=${() => setSent(false)}>שינוי כתובת מייל</button>
    <button type="submit" hidden />
  </form>`;
}

/** Renders Google Identity Services' button into a host div and posts the credential. */
function GoogleButton({ clientId, onLoggedIn }) {
  const ref = useRef();
  useEffect(() => {
    let tries = 0;
    const init = () => {
      const g = window.google?.accounts?.id;
      if (!g) { if (tries++ < 40) setTimeout(init, 150); return; }
      try {
        g.initialize({
          client_id: clientId,
          callback: async (resp) => {
            try { await api.post('/auth/google', { credential: resp.credential }); onLoggedIn(); }
            catch (err) { toastError(err); }
          },
        });
        g.renderButton(ref.current, { theme: 'filled_blue', size: 'large', text: 'continue_with', locale: 'he', width: 300 });
      } catch {}
    };
    init();
  }, [clientId]);
  return html`<div class="gbtn" ref=${ref} />`;
}
