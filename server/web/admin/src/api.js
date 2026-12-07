// The only module that knows about HTTP. Everything else calls api.get/post/del.
// The panel lives at <site>/admin/ and the API at <site>/api/admin (same origin).
// Auth is a session cookie set by /api/admin/auth/*, so every request sends credentials.
const SITE_ROOT = location.origin + location.pathname.replace(/admin\/[^]*$/, '').replace(/[^/]*$/, '');
const BASE = SITE_ROOT.replace(/\/$/, '') + '/api/admin';

const listeners = new Set();
export const onUnauthorized = (fn) => (listeners.add(fn), () => listeners.delete(fn));

export class ApiError extends Error {
  constructor(status, message, fields) {
    super(message || 'שגיאה');
    this.status = status;
    this.fields = fields || {};
  }
}

async function request(method, path, body) {
  const opt = { method, credentials: 'same-origin', headers: {} };
  if (body !== undefined) {
    opt.headers['content-type'] = 'application/json';
    opt.body = JSON.stringify(body);
  }
  let res;
  try {
    res = await fetch(BASE + path, opt);
  } catch {
    throw new ApiError(0, 'אין חיבור לשרת. בדקו את החיבור לאינטרנט');
  }
  if (res.status === 204) return null;
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.error) {
    const err = new ApiError(res.status, data.error || `שגיאה ${res.status}`);
    if (res.status === 401 && path.indexOf('/auth/') < 0) listeners.forEach((fn) => fn(err));
    throw err;
  }
  return data;
}

export const api = {
  get: (p) => request('GET', p),
  post: (p, b = {}) => request('POST', p, b),
  del: (p) => request('DELETE', p),
};

/** Absolute URL of a server path outside the admin API (e.g. an APK download). */
export const siteUrl = (path) => SITE_ROOT.replace(/\/$/, '') + path;
