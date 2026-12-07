// Tiny shared helpers + the preact/htm re-exports every module uses.
import { h, render } from 'preact';
import htm from 'htm';

export { h, render };
export { useCallback, useEffect, useMemo, useRef, useState } from 'preact/hooks';
export const html = htm.bind(h);

export const cx = (...parts) => parts.filter(Boolean).join(' ');
export const navigate = (path) => { location.hash = path; };

/** Normalizes a search string for matching Hebrew text (ignores spacing and geresh). */
export const norm = (s) => String(s ?? '').toLowerCase().replace(/["'׳״\s-]/g, '');

/** "עכשיו", "לפני 5 דק׳", "אתמול", "12 בנוב׳" — from an epoch-ms number or an ISO string. */
export function timeAgo(t) {
  if (!t) return '';
  const d = typeof t === 'number' ? new Date(t) : new Date(t);
  const mins = Math.round((Date.now() - d.getTime()) / 60000);
  if (mins < 0) return 'עכשיו';
  if (mins < 1) return 'עכשיו';
  if (mins < 60) return `לפני ${mins} דק׳`;
  const hours = Math.round(mins / 60);
  if (hours < 24) return hours === 1 ? 'לפני שעה' : `לפני ${hours} שעות`;
  const days = Math.round(hours / 24);
  if (days === 1) return 'אתמול';
  if (days < 7) return `לפני ${days} ימים`;
  return d.toLocaleDateString('he-IL', { day: 'numeric', month: 'short', ...(days > 300 ? { year: 'numeric' } : {}) });
}

/** Full date + time, for tooltips and detail rows. */
export function fullDate(t) {
  if (!t) return '—';
  const d = typeof t === 'number' ? new Date(t) : new Date(t);
  return d.toLocaleDateString('he-IL', { day: 'numeric', month: 'short', year: 'numeric' }) +
    ' · ' + d.toLocaleTimeString('he-IL', { hour: '2-digit', minute: '2-digit' });
}

/** "12.3 MB" from a byte count. */
export function fileSize(bytes) {
  if (!bytes && bytes !== 0) return '';
  const u = ['B', 'KB', 'MB', 'GB'];
  let i = 0, n = bytes;
  while (n >= 1024 && i < u.length - 1) { n /= 1024; i++; }
  return `${n.toFixed(n < 10 && i > 0 ? 1 : 0)} ${u[i]}`;
}
