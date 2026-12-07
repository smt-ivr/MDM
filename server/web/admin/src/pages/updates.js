// App releases built by CI: publish/pin a version, auto-publish newest, remove a version.
import { api, siteUrl } from '../api.js';
import { html, fullDate, fileSize } from '../lib.js';
import { Badge, Button, Empty, ErrorBox, Icon, Spinner, Toggle, confirm, toast, toastError, useLoad } from '../ui.js';

export function UpdatesPage({ me }) {
  const { data, error, loading, reload } = useLoad(() => api.get('/releases'), []);

  const setAuto = async (on) => {
    try {
      if (on) await api.post('/releases/publish', { auto: true });
      else if (data.published) await api.post('/releases/publish', { versionCode: data.published });
      reload();
    } catch (err) { toastError(err); }
  };
  const publish = async (code) => {
    try { await api.post('/releases/publish', { versionCode: code }); toast('הגרסה פורסמה'); reload(); }
    catch (err) { toastError(err); }
  };
  const remove = async (code) => {
    if (!(await confirm({ title: 'מחיקת גרסה', body: `למחוק את גרסה ${code}? הקובץ יוסר לצמיתות.`, danger: true, confirmLabel: 'מחיקה' }))) return;
    try { await api.del('/releases/' + code); toast('הגרסה נמחקה'); reload(); }
    catch (err) { toastError(err); }
  };

  const releases = data?.releases || [];
  return html`<div class="page">
    <div class="page-head"><div class="page-title"><h1>עדכונים</h1>
      <span class="muted small">גרסאות האפליקציה שנבנו אוטומטית</span></div>
      <${Button} kind="ghost" small icon="refresh" onClick=${reload}>רענון<//></div>

    <${ErrorBox} error=${error} onRetry=${reload} />
    ${loading && !data ? html`<${Spinner} />` : html`
      <div class="info-card">
        <${Toggle} label="פרסום אוטומטי של הגרסה החדשה ביותר"
          hint="כבוי = נשארים על גרסה שנבחרה ידנית"
          checked=${data.autoPublish} onChange=${setAuto} />
      </div>

      ${releases.length === 0 ? html`<${Empty} icon="download" title="אין גרסאות עדיין" />` : html`
        <div class="release-list">
          ${releases.map((r) => {
            const isPub = r.version_code === data.published;
            return html`<article key=${r.version_code} class=${'release' + (isPub ? ' published' : '')}>
              <div class="release-main">
                <div class="release-ver"><b>${r.version_name}</b><span class="muted small">גרסה ${r.version_code}</span></div>
                <div class="release-meta">
                  ${isPub ? html`<${Badge} tone="success">מפורסמת<//>` : null}
                  <span class="muted small">${fileSize(r.size)} · ${fullDate(r.created_at)}</span>
                  ${r.notes ? html`<span class="muted small" dir="auto">${r.notes}</span>` : null}
                </div>
              </div>
              <div class="release-actions">
                <a class="btn btn-ghost btn-sm" href=${siteUrl('/apk/' + r.version_code + '.apk')} target="_blank" rel="noopener">
                  <${Icon} name="download" size=${16} /><span>APK</span></a>
                ${!isPub && html`<${Button} kind="secondary" small onClick=${() => publish(r.version_code)}>פרסום<//>`}
                ${me.is_super && html`<${Button} kind="ghost" small icon="trash" onClick=${() => remove(r.version_code)} aria-label="מחיקה" />`}
              </div>
            </article>`;
          })}
        </div>`}`}
  </div>`;
}
