// Internet control: in-app firewall, per-app internet, DNS server, blocked domains,
// per-app domain rules, a live view of where each app connects, and external VPN/DNS/proxy.
import { api } from '../api.js';
import { html, useMemo, useState } from '../lib.js';
import { AppIcon, AppPick, Badge, Button, Field, Icon, Input, Select, Spinner, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';
import { labelOf } from './_shared.js';

const DNS_UP = [
  ['1.1.1.1', 'רגיל (Cloudflare)'],
  ['1.1.1.3', 'משפחתי — חוסם תוכן למבוגרים וזדוני (Cloudflare)'],
  ['9.9.9.9', 'חוסם אתרים זדוניים (Quad9)'],
  ['8.8.8.8', 'רגיל (Google)'],
];
const NET_MODES = [['all', 'כל האפליקציות'], ['allow', 'רק האפליקציות שאסמן'], ['block', 'כל האפליקציות חוץ ממה שאסמן']];

export function NetTab({ id, d, apps, savePolicy }) {
  const p = d.policy;
  const [dnsBlock, setDnsBlock] = useState((p.dns_block || '').split(/[\s,]+/).filter(Boolean).join('\n'));
  const upKnown = DNS_UP.some((x) => x[0] === p.dns_upstream);
  const [upChoice, setUpChoice] = useState(upKnown ? p.dns_upstream : 'custom');
  const [upCustom, setUpCustom] = useState(upKnown ? '' : (p.dns_upstream || ''));

  const save = (patch) => savePolicy(patch).catch(toastError);
  const userApps = useMemo(() => apps.filter((a) => a.installed && (a.launcher || !a.system)), [apps]);

  return html`<div class="net-tab">
    <${Toggle} label="חומת אש פנימית" hint="סינון אינטרנט בתוך המכשיר, לכל אפליקציה (אנדרואיד 10+, ללא שרת חיצוני)"
      checked=${!!p.firewall} onChange=${(v) => save({ firewall: v })} />

    ${p.firewall && html`<div class="net-fw">
      <h4>מי מקבל אינטרנט</h4>
      <div class="radio-col">
        ${NET_MODES.map(([m, label]) => html`<label class="radio" key=${m}>
          <input type="radio" name="netmode" checked=${p.net_mode === m} onChange=${() => save({ net_mode: m })} />
          <span>${label}</span></label>`)}
      </div>
      ${p.net_mode !== 'all' && html`<div class="net-pick">
        <p class="muted small">${p.net_mode === 'allow' ? 'סמנו את האפליקציות שיקבלו אינטרנט:' : 'סמנו את האפליקציות שלא יקבלו אינטרנט:'}</p>
        <${AppPick} apps=${apps} value=${p.net_apps || []} onChange=${(v) => save({ net_apps: v })} />
      </div>`}

      <h4>שרת DNS</h4>
      <div class="row" style="gap:8px">
        <${Select} value=${upChoice} options=${[...DNS_UP.map(([v, l]) => ({ value: v, label: l })), { value: 'custom', label: 'אחר…' }]}
          onChange=${(v) => setUpChoice(v)} />
        ${upChoice === 'custom' && html`<${Input} dir="ltr" placeholder="כתובת IP" value=${upCustom} onInput=${setUpCustom} />`}
        <${Button} kind="secondary" small onClick=${() => {
          const v = upChoice === 'custom' ? upCustom.trim() : upChoice;
          if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(v)) return toast('כתובת IP לא תקינה', 'error');
          save({ dns_upstream: v });
        }}>שמירה<//>
      </div>

      <h4>כתובות חסומות לכל המכשיר</h4>
      <p class="muted small">דומיין בכל שורה. חוסם גם תתי‑דומיינים.</p>
      <textarea class="input" rows="4" dir="ltr" value=${dnsBlock} onInput=${(e) => setDnsBlock(e.currentTarget.value)} />
      <div class="row-end"><${Button} kind="secondary" small onClick=${() => save({ dns_block: dnsBlock.split(/[\s,]+/).filter(Boolean).join('\n') })}>שמירה<//></div>

      <h4>חוקים לאפליקציה</h4>
      <${AppRules} apps=${userApps} rules=${p.app_rules || []} save=${save} fullApps=${apps} />

      <h4>לאן האפליקציות פונות</h4>
      <${Toggle} label="איסוף הכתובות" checked=${!!p.dns_log} onChange=${(v) => save({ dns_log: v })} />
      <${DnsActivity} id=${id} apps=${apps} policy=${p} save=${save} />
    </div>`}

    <h4>גלישה סלולרית (APN)</h4>
    <${ApnSection} id=${id} d=${d} />

    <h4>מתקדם</h4>
    <${Field} label="VPN חיצוני קבוע" hint="לא פעיל כשחומת האש דלוקה">
      <${Select} value=${p.vpn_pkg || ''} placeholder="ללא"
        options=${userApps.map((a) => ({ value: a.pkg, label: a.label || a.pkg }))}
        onChange=${(v) => save({ vpn_pkg: v || '' })} /><//>
    <${Toggle} label="בלי אינטרנט בלי ה‑VPN החיצוני" checked=${!!p.vpn_lockdown} onChange=${(v) => save({ vpn_lockdown: v })} />
    <${Toggle} label="חסימת שינוי הגדרות VPN" checked=${!!p.block_vpn_config} onChange=${(v) => save({ block_vpn_config: v })} />
    <${TextSave} label="Private DNS" hint="שרת DNS מוצפן של המערכת (למשל family.cloudflare-dns.com)" value=${p.private_dns || ''} onSave=${(v) => save({ private_dns: v })} />
    <${TextSave} label="פרוקסי" placeholder="host:port" value=${p.proxy || ''} onSave=${(v) => save({ proxy: v })} />
  </div>`;
}

// Cellular APN. Setting one uses Android's device-owner "override APN", which forces the APN and —
// on many devices — greys out the APN editor while it is active. Removing it restores normal editing.
function ApnSection({ id, d }) {
  const [name, setName] = useState('xphone');
  const [apn, setApn] = useState('internet');
  const [type, setType] = useState('default');
  const [protocol, setProtocol] = useState('IPV4V6');
  const st = d.info?.apn;
  const list = Array.isArray(st?.list) ? st.list : [];
  const run = async (kind, args, msg) => {
    try { await api.post(`/devices/${id}/command`, { type: kind, args: args || null }); toast(msg || (d.live ? 'נשלח למכשיר' : 'נשלח · יבוצע בהתחברות')); }
    catch (err) { toastError(err); }
  };
  return html`<div class="apn-section">
    <p class="muted small">מגדיר את נקודת הגישה לאינטרנט הסלולרי מרחוק (אנדרואיד 9+). משפיע רק על הסלולרי, לא על ה‑Wi‑Fi.
      <b>שים לב:</b> אנדרואיד מאכף את ה‑APN המרוחק וברוב המכשירים נועל בזמן זה את עריכת ה‑APN במכשיר. ל"ביטול APN מותאם" מחזיר עריכה רגילה.</p>

    <div class="apn-status">
      ${st ? html`
        <div class="apn-status-head">
          <${Badge} tone=${st.enabled && list.length ? 'success' : 'neutral'}>
            ${st.enabled && list.length ? 'APN מותאם פעיל (נעול לעריכה במכשיר)' : st.enabled ? 'מצב מותאם פעיל' : 'כבוי — עריכה פתוחה במכשיר'}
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

    <div class="row" style="gap:8px;flex-wrap:wrap">
      <${Input} placeholder="שם" dir="ltr" value=${name} onInput=${setName} />
      <${Input} placeholder="APN" dir="ltr" value=${apn} onInput=${setApn} />
      <${Input} placeholder="סוג (default)" dir="ltr" value=${type} onInput=${setType} />
      <${Input} placeholder="פרוטוקול (IPV4V6)" dir="ltr" value=${protocol} onInput=${setProtocol} />
    </div>
    <div class="row-end" style="gap:8px;margin-top:8px">
      <${Button} kind="ghost" small onClick=${() => run('remove_apn', null, 'בקשת ביטול APN נשלחה — העריכה במכשיר תשוחרר')}>ביטול APN מותאם<//>
      <${Button} kind="primary" small disabled=${!apn.trim()}
        onClick=${() => run('add_apn', { name: name.trim(), apn: apn.trim(), type: type.trim() || 'default', protocol: protocol.trim() || 'IPV4V6', roaming: protocol.trim() || 'IPV4V6' }, 'הגדרת APN נשלחה')}>שליחת APN<//>
    </div>
  </div>`;
}

function TextSave({ label, hint, placeholder, value, onSave }) {
  const [v, setV] = useState(value);
  return html`<${Field} label=${label} hint=${hint}>
    <div class="row" style="gap:8px"><${Input} dir="ltr" placeholder=${placeholder} value=${v} onInput=${setV} />
      <${Button} kind="secondary" small onClick=${() => onSave(v.trim())}>שמירה<//></div>
  <//>`;
}

function AppRules({ apps, rules, save, fullApps }) {
  const [pkg, setPkg] = useState(apps[0]?.pkg || '');
  const [mode, setMode] = useState('block');
  const [domains, setDomains] = useState('');
  const add = () => {
    if (!domains.trim()) return toast('חסרות כתובות', 'error');
    save({ app_rules: [...rules, { pkg, mode, domains: domains.trim() }] }); setDomains('');
  };
  const del = async (i) => {
    if (!(await confirm({ title: 'מחיקת חוק', body: 'למחוק את החוק?', danger: true, confirmLabel: 'מחיקה' }))) return;
    const r = rules.slice(); r.splice(i, 1); save({ app_rules: r });
  };
  return html`<div class="app-rules">
    ${rules.length === 0 ? html`<p class="muted small">אין חוקים.</p>` : rules.map((r, i) => html`<div class="rule-row" key=${i}>
      <${AppIcon} pkg=${r.pkg} label=${labelOf(fullApps, r.pkg)} size=${26} />
      <b>${labelOf(fullApps, r.pkg)}</b>
      <span class="muted small grow">${r.mode === 'only' ? 'רק: ' : 'חסום: '}<code dir="ltr">${r.domains}</code></span>
      <${Button} kind="ghost" small icon="trash" onClick=${() => del(i)} aria-label="מחיקה" />
    </div>`)}
    <div class="rule-add">
      <${Select} value=${pkg} options=${apps.map((a) => ({ value: a.pkg, label: a.label || a.pkg }))} onChange=${(v) => setPkg(v)} />
      <${Select} value=${mode} options=${[{ value: 'block', label: 'חסום את הכתובות' }, { value: 'only', label: 'אפשר רק את הכתובות' }]} onChange=${(v) => setMode(v)} />
      <textarea class="input" rows="2" dir="ltr" placeholder="ads.example.com, video.example.com" value=${domains} onInput=${(e) => setDomains(e.currentTarget.value)} />
      <${Button} kind="primary" small onClick=${add}>הוספת חוק<//>
    </div>
  </div>`;
}

function DnsActivity({ id, apps, policy, save }) {
  const { data, loading, reload } = useLoad(() => api.get(`/devices/${id}/dns`), [id]);
  const groups = useMemo(() => {
    const by = {};
    for (const x of (data?.rows || [])) (by[x.pkg] = by[x.pkg] || []).push(x);
    return Object.keys(by).sort((a, b) => labelOf(apps, a).localeCompare(labelOf(apps, b), 'he'))
      .map((pkg) => ({ pkg, rows: by[pkg].sort((a, b) => b.n - a.n) }));
  }, [data, apps]);

  const blockInApp = async (pkg, dom) => {
    const rules = (policy.app_rules || []).slice();
    const r = rules.find((x) => x.pkg === pkg && x.mode === 'block');
    if (r) r.domains = r.domains ? r.domains + ', ' + dom : dom; else rules.push({ pkg, mode: 'block', domains: dom });
    await save({ app_rules: rules }); toast('נחסם ב' + labelOf(apps, pkg)); reload();
  };
  const blockAll = async (dom) => {
    const list = (policy.dns_block || '').split(/[\s,]+/).filter(Boolean);
    if (!list.includes(dom)) list.push(dom);
    await save({ dns_block: list.join('\n') }); toast('נחסם לכולם: ' + dom); reload();
  };

  if (loading) return html`<${Spinner} label="טוען פעילות…" />`;
  if (groups.length === 0) return html`<p class="muted small">עדיין אין נתונים. יופיעו מספר דקות אחרי שחומת האש תפעל.</p>`;
  return html`<div class="dns-activity">
    ${groups.map(({ pkg, rows }) => html`<details class="dns-group" key=${pkg}>
      <summary><${AppIcon} pkg=${pkg} label=${labelOf(apps, pkg)} size=${24} /><b class="grow">${labelOf(apps, pkg)}</b><span class="muted small">${rows.length} כתובות</span></summary>
      ${rows.slice(0, 200).map((x) => html`<div class="dns-row" key=${x.domain}>
        <code dir="ltr" class="grow">${x.domain}${x.blocked ? ' ⛔' : ''}</code>
        <span class="muted small">${x.n}</span>
        <${Button} kind="ghost" small onClick=${() => blockInApp(pkg, x.domain)}>חסום כאן<//>
        <${Button} kind="ghost" small onClick=${() => blockAll(x.domain)}>חסום לכולם<//>
      </div>`)}
    </details>`)}
  </div>`;
}
