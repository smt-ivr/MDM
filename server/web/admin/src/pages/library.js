// A library of APK files the manager uploads once and installs to devices remotely.
import { api, siteUrl } from '../api.js';
import { html, fullDate, fileSize, useRef, useState } from '../lib.js';
import { Button, Empty, ErrorBox, Icon, Spinner, confirm, toast, toastError, useLoad } from '../ui.js';

// Plain APK, or a split bundle (base + config splits) packed as a zip.
const APK_EXT = /\.(apk|apkx|xapk|apks|apkm)$/i;

/** Raw upload — the endpoint reads the body bytes directly, not JSON. */
async function uploadApk(file) {
  const res = await fetch(siteUrl('/api/admin/library'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'content-type': 'application/vnd.android.package-archive', 'x-name': encodeURIComponent(file.name.replace(APK_EXT, '')) },
    body: file,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.error) throw new Error(data.error || 'ההעלאה נכשלה');
  return data;
}

export function LibraryPage() {
  const { data, error, loading, reload } = useLoad(() => api.get('/library'), []);
  const [busy, setBusy] = useState(false);
  const fileRef = useRef();

  const onPick = async (e) => {
    const file = e.currentTarget.files?.[0];
    e.currentTarget.value = '';
    if (!file) return;
    if (!APK_EXT.test(file.name)) return toast('נא לבחור קובץ APK או חבילת APKX/XAPK', 'error');
    setBusy(true);
    try { await uploadApk(file); toast('הקובץ הועלה'); reload(); }
    catch (err) { toastError(err); } finally { setBusy(false); }
  };

  const remove = async (f) => {
    if (!(await confirm({ title: 'מחיקת קובץ', body: `למחוק את "${f.name}"?`, danger: true, confirmLabel: 'מחיקה' }))) return;
    try { await api.del('/library/' + f.id); toast('נמחק'); reload(); }
    catch (err) { toastError(err); }
  };

  const files = data?.files || [];
  return html`<div class="page">
    <div class="page-head"><div class="page-title"><h1>התקנות</h1>
      <span class="muted small">קובצי APK או חבילות APKX/XAPK (מותקנות ממוזגות) להתקנה מרחוק על המכשירים</span></div>
      <${Button} kind="primary" icon="upload" loading=${busy} onClick=${() => fileRef.current?.click()}>העלאת APK<//>
      <input ref=${fileRef} type="file" accept=".apk,.apkx,.xapk,.apks,.apkm,application/vnd.android.package-archive" hidden onChange=${onPick} />
    </div>

    <${ErrorBox} error=${error} onRetry=${reload} />
    ${loading && !data ? html`<${Spinner} />` : files.length === 0 ? html`
      <${Empty} icon="inbox" title="הספרייה ריקה">העלו קובץ APK כדי להתקין אותו על מכשירים מלשונית הפקודות.<//>` : html`
      <div class="lib-list">
        ${files.map((f) => html`<article key=${f.id} class="lib-file">
          <span class="lib-icon"><${Icon} name="file" size=${20} /></span>
          <div class="lib-id"><b dir="auto">${f.name}</b>
            <small class="muted" dir="ltr">${f.pkg || 'חבילה לא ידועה'} · ${fileSize(f.size)} · ${fullDate(f.created_at)}</small></div>
          <${Button} kind="ghost" small icon="trash" onClick=${() => remove(f)} aria-label="מחיקה" />
        </article>`)}
      </div>`}
  </div>`;
}
