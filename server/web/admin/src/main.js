// Entry point: boots the session, routes by hash, and draws the shell around each page.
import { api, onUnauthorized } from './api.js';
import { html, render, useCallback, useEffect, useState } from './lib.js';
import { Avatar, Button, Icon, Spinner, toast } from './ui.js';
import { LoginPage } from './pages/login.js';
import { DevicesPage } from './pages/devices.js';
import { DevicePage } from './pages/device.js';
import { ChatPage } from './pages/chat.js';
import { AgentsPage } from './pages/agents.js';
import { SettingsPage } from './pages/settings.js';
import { UpdatesPage } from './pages/updates.js';
import { LibraryPage } from './pages/library.js';
import { TemplatesPage } from './pages/templates.js';
import { MyPasswordModal } from './pages/account.js';

// ---------------------------------------------------------------- routing
/** Parses the hash into { name, param }. "#/device/abc" -> { name:'device', param:'abc' }. */
function parseHash() {
  const raw = (location.hash || '').replace(/^#\/?/, '');
  const [name, param] = raw.split('/');
  return { name: name || 'devices', param: param || null };
}
function useRoute() {
  const [route, setRoute] = useState(parseHash());
  useEffect(() => {
    const on = () => setRoute(parseHash());
    addEventListener('hashchange', on);
    return () => removeEventListener('hashchange', on);
  }, []);
  return route;
}

// Which nav entry is "active" for a given route name.
const GROUP = { device: 'devices' };

const NAV = [
  { name: 'devices', label: 'מכשירים', icon: 'shield' },
  { name: 'templates', label: 'תבניות', icon: 'copy' },
  { name: 'chat', label: 'צ׳אט תמיכה', icon: 'chat' },
  { name: 'updates', label: 'עדכונים', icon: 'download' },
  { name: 'library', label: 'התקנות', icon: 'inbox' },
  { name: 'agents', label: 'סוכנים', icon: 'users', super: true },
  { name: 'settings', label: 'הגדרות', icon: 'settings', super: true },
];

// ---------------------------------------------------------------- theme
const THEME_KEY = 'mdm.theme';
function initTheme() {
  let t = null;
  try { t = localStorage.getItem(THEME_KEY); } catch {}
  if (t) document.documentElement.dataset.theme = t;
  return t || 'auto';
}
function applyTheme(t) {
  if (t === 'auto') delete document.documentElement.dataset.theme;
  else document.documentElement.dataset.theme = t;
  try { t === 'auto' ? localStorage.removeItem(THEME_KEY) : localStorage.setItem(THEME_KEY, t); } catch {}
}

// ---------------------------------------------------------------- shell
function Sidebar({ me, route, unread, onNav, onClose }) {
  const items = NAV.filter((n) => !n.super || me.is_super);
  return html`<aside class="sidebar">
    <div class="brand">
      <span class="brand-logo"><${Icon} name="shield" size=${22} /></span>
      <div class="brand-text"><b>${window.MDM?.brand_name || 'SMT MDM'}</b><small>ניהול מכשירים</small></div>
    </div>
    <nav class="nav">
      ${items.map((n) => {
        const active = route.name === n.name || GROUP[route.name] === n.name;
        const count = n.name === 'chat' ? unread : 0;
        return html`<a key=${n.name} class=${'nav-link' + (active ? ' active' : '')}
            href=${'#/' + n.name} onClick=${() => onClose?.()}>
          <${Icon} name=${n.icon} size=${20} />
          <span>${n.label}</span>
          ${count ? html`<span class="nav-count">${count}</span>` : null}
        </a>`;
      })}
    </nav>
    <${SidebarFoot} me=${me} />
  </aside>`;
}

function SidebarFoot({ me }) {
  const [theme, setTheme] = useState(initTheme);
  const [pwOpen, setPwOpen] = useState(false);
  const cycle = () => {
    const next = theme === 'auto' ? 'light' : theme === 'light' ? 'dark' : 'auto';
    setTheme(next); applyTheme(next);
  };
  const logout = async () => { try { await api.post('/logout'); } catch {} location.reload(); };
  return html`<div class="sidebar-foot">
    <button class="foot-user" onClick=${() => setPwOpen(true)} title="שינוי הסיסמה שלי">
      <${Avatar} name=${me.name} size=${34} />
      <span class="foot-id"><b>${me.name}</b><small>${me.is_super ? 'מנהל ראשי' : 'סוכן'}</small></span>
    </button>
    <div class="foot-actions">
      <${Button} kind="ghost" small icon=${theme === 'dark' ? 'sun' : 'moon'} onClick=${cycle}
        title=${theme === 'auto' ? 'תצוגה: אוטומטי' : theme === 'light' ? 'תצוגה: בהיר' : 'תצוגה: כהה'} />
      <${Button} kind="ghost" small icon="logout" onClick=${logout} title="יציאה" />
    </div>
    ${pwOpen && html`<${MyPasswordModal} me=${me} onClose=${() => setPwOpen(false)} />`}
  </div>`;
}

function Page({ me, route, onUnread }) {
  switch (route.name) {
    case 'devices': return html`<${DevicesPage} me=${me} />`;
    case 'device': return html`<${DevicePage} me=${me} id=${route.param} />`;
    case 'chat': return html`<${ChatPage} me=${me} id=${route.param} onUnread=${onUnread} />`;
    case 'updates': return html`<${UpdatesPage} me=${me} />`;
    case 'library': return html`<${LibraryPage} me=${me} />`;
    case 'templates': return html`<${TemplatesPage} me=${me} />`;
    case 'agents': return me.is_super ? html`<${AgentsPage} me=${me} />` : html`<${DevicesPage} me=${me} />`;
    case 'settings': return me.is_super ? html`<${SettingsPage} me=${me} />` : html`<${DevicesPage} me=${me} />`;
    default: return html`<${DevicesPage} me=${me} />`;
  }
}

function Shell({ me }) {
  const route = useRoute();
  const [menuOpen, setMenuOpen] = useState(false);
  const [unread, setUnread] = useState(0);

  // Close the mobile drawer whenever the route changes.
  useEffect(() => { setMenuOpen(false); }, [route.name, route.param]);

  // Poll the unread support-chat count in the background.
  useEffect(() => {
    let alive = true;
    const tick = async () => {
      try {
        const r = await api.get('/chat');
        if (alive) setUnread((r.conversations || []).reduce((n, c) => n + (c.unread || 0), 0));
      } catch {}
    };
    tick();
    const t = setInterval(tick, 15000);
    return () => { alive = false; clearInterval(t); };
  }, []);

  const active = NAV.find((n) => n.name === route.name || n.name === GROUP[route.name]);
  return html`<div class=${'shell' + (menuOpen ? ' menu-open' : '')}>
    <div class="scrim" onClick=${() => setMenuOpen(false)} />
    <${Sidebar} me=${me} route=${route} unread=${unread} onClose=${() => setMenuOpen(false)} />
    <div class="main-col">
      <header class="topbar">
        <${Button} kind="ghost" icon="menu" class="only-mobile" onClick=${() => setMenuOpen(true)} aria-label="תפריט" />
        <span class="topbar-title">${active?.label || 'מכשירים'}</span>
        <span class="grow" />
      </header>
      <main class="content"><${Page} me=${me} route=${route} onUnread=${setUnread} /></main>
    </div>
  </div>`;
}

// ---------------------------------------------------------------- app root
function App() {
  const [state, setState] = useState({ loading: true, me: null });
  const boot = useCallback(async () => {
    setState({ loading: true, me: null });
    try {
      const r = await api.get('/me');
      if (r && r.account) setState({ loading: false, me: { ...r.account, is_super: !!r.is_super } });
      else setState({ loading: false, me: null });
    } catch {
      setState({ loading: false, me: null });
    }
  }, []);

  useEffect(() => { boot(); }, [boot]);
  useEffect(() => onUnauthorized(() => setState({ loading: false, me: null })), []);

  if (state.loading) return html`<div class="boot"><${Spinner} /></div>`;
  if (!state.me) return html`<${LoginPage} onLoggedIn=${boot} />`;
  return html`<${Shell} me=${state.me} />`;
}

render(html`<${App} />`, document.getElementById('app'));
