// "Change my password" — opened from the sidebar user button.
import { api } from '../api.js';
import { html, useState } from '../lib.js';
import { Field, FormModal, Input, toast } from '../ui.js';

export function MyPasswordModal({ me, onClose }) {
  return html`<${FormModal}
    title="שינוי הסיסמה שלי"
    initial=${{ password: '' }}
    submitLabel="שמירה"
    onClose=${onClose}
    onSaved=${() => toast('הסיסמה עודכנה')}
    save=${(v) => api.post('/me/password', { password: v.password })}>
    ${({ values, set }) => html`
      <p class="muted small">${me.name} · ${me.email || ''}</p>
      <${Field} label="סיסמה חדשה" hint="לפחות 4 תווים">
        <${Input} type="password" dir="ltr" autocomplete="new-password"
          value=${values.password} onInput=${set('password')} /><//>`}
  <//>`;
}
