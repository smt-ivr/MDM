// A library of APK files the manager uploads once and installs to devices remotely.
import { api, siteUrl } from '../api.js';
import { html, fullDate, fileSize, useRef, useState } from '../lib.js';
import { Button, Empty, ErrorBox, Icon, Spinner, confirm, toast, toastError, useLoad } from '../ui.js';

// Plain APK, or a split bundle (base + config splits) packed as a zip.
const APK_EXT = /\.(apk|apkx|xapk|apks|apkm)$/i;

/** Raw upload via XHR so we can report upload progress (fetch cannot). */
function uploadApk(file, onProgress) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', siteUrl('/api/admin/library'));
    xhr.withCredentials = true;
    xhr.setRequestHeader('content-type', 'application/vnd.android.package-archive');
    xhr.setRequestHeader('x-name', encodeURIComponent(file.name.replace(APK_EXT, '')));
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) onProgress(Math.round((e.loaded / e.total) * 100));
    };
    xhr.upload.onload = () => onProgress(100); // bytes sent; server is now processing
    xhr.onload = () => {
      let data = {};
      try { data = JSON.parse(xhr.responseText); } catch (_) {}
      if (xhr.status < 200 || xhr.status >= 300 || data.error) reject(new Error(data.error || 'ההעלאה נכשלה'));
      else resolve(data);
    };
    xhr.onerror = () => reject(new Error('ההעלאה נכשלה — בעיית רשת'));
    xhr.send(file);
  });
}

export function LibraryPage() {
  const { data, error, loading, reload } = useLoad(() => api.get('/library'), []);
  const [busy, setBusy] = useState(false);
  const [pct, setPct] = useState(0);
  const fileRef = useRef();

  const onPick = async (e) => {
    const file = e.currentTarget.files?.[0];
    e.currentTarget.value = '';
    if (!file) return;
    if (!APK_EXT.test(file.name)) return toast('נא לבחור קובץ APK או חבילת APKX/XAPK', 'error');
    setBusy(true);
    setPct(0);
    try { await uploadApk(file, setPct); toast('הקובץ הועלה'); reload(); }
    catch (err) { toastError(err); } finally { setBusy(false); setPct(0); }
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
      <${Button} kind="primary" icon="upload" loading=${busy} onClick=${() => fileRef.current?.click()}>
        ${busy ? (pct >= 100 ? 'מעבד…' : `מעלה… ${pct}%`) : 'העלאת APK'}<//>
      <input ref=${fileRef} type="file" accept=".apk,.apkx,.xapk,.apks,.apkm,application/vnd.android.package-archive" hidden onChange=${onPick} />
    </div>
    ${busy ? html`<div class="upload-bar" role="progressbar" aria-valuenow=${pct} aria-valuemin="0" aria-valuemax="100">
      <div class="upload-bar-fill ${pct >= 100 ? 'indeterminate' : ''}" style=${pct >= 100 ? '' : `width:${pct}%`}></div>
    </div>` : null}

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
