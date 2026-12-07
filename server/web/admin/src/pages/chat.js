// Two-way support chat. Left: conversations. Right: the selected device's thread.
import { api } from '../api.js';
import { html, navigate, norm, timeAgo, useEffect, useMemo, useRef, useState } from '../lib.js';
import { Avatar, Button, Empty, Icon, Search, Spinner, toastError } from '../ui.js';

export function ChatPage({ me, id, onUnread }) {
  const [convos, setConvos] = useState(null);
  const [q, setQ] = useState('');

  const loadConvos = async () => {
    try {
      const r = await api.get('/chat');
      setConvos(r.conversations || []);
      onUnread?.((r.conversations || []).reduce((n, c) => n + (c.unread || 0), 0));
    } catch (err) { if (convos == null) setConvos([]); }
  };
  useEffect(() => { loadConvos(); const t = setInterval(loadConvos, 10000); return () => clearInterval(t); }, []);

  const shown = useMemo(() => {
    const nq = norm(q);
    return (convos || []).filter((c) => !nq || norm(c.device_name).includes(nq) || norm(c.account_name).includes(nq));
  }, [convos, q]);

  return html`<div class=${'chat-layout' + (id ? ' has-thread' : '')}>
    <div class="chat-list">
      <div class="chat-list-head"><${Search} value=${q} onInput=${setQ} placeholder="חיפוש שיחה…" /></div>
      ${convos == null ? html`<${Spinner} />` : shown.length === 0 ? html`<${Empty} icon="chat" title="אין שיחות" />` : html`
        <div class="convos">
          ${shown.map((c) => html`<button key=${c.device_id} class=${'convo' + (c.device_id === id ? ' active' : '')}
              onClick=${() => navigate('/chat/' + c.device_id)}>
            <${Avatar} name=${c.device_name || '?'} size=${42} />
            <div class="convo-body">
              <div class="convo-top"><b>${c.device_name || 'מכשיר'}</b><span class="muted small">${timeAgo(c.last_at)}</span></div>
              <div class="convo-bottom">
                <span class="convo-last">${c.last_sender === 'admin' ? 'את/ה: ' : ''}${c.last_text || ''}</span>
                ${c.unread ? html`<span class="unread-dot">${c.unread}</span>` : null}
              </div>
              ${me.is_super && c.account_name ? html`<span class="muted small">${c.account_name}</span>` : null}
            </div>
          </button>`)}
        </div>`}
    </div>

    <div class="chat-thread-pane">
      ${id ? html`<${Thread} key=${id} id=${id} onSent=${loadConvos} />`
           : html`<div class="chat-empty"><${Empty} icon="chat" title="בחרו שיחה">הצ׳אט מאפשר לענות ישירות למשתמש המכשיר.<//></div>`}
    </div>
  </div>`;
}

function Thread({ id, onSent }) {
  const [data, setData] = useState(null);
  const [text, setText] = useState('');
  const [sending, setSending] = useState(false);
  const scroller = useRef();
  const lastId = useRef(0);

  const load = async () => {
    try {
      const r = await api.get('/chat/' + id);
      setData(r);
      const msgs = r.messages || [];
      lastId.current = msgs.length ? msgs[msgs.length - 1].id : 0;
    } catch (err) { toastError(err); }
  };
  useEffect(() => { setData(null); load(); const t = setInterval(load, 4000); return () => clearInterval(t); }, [id]);

  useEffect(() => {
    const el = scroller.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [data?.messages?.length]);

  const send = async (e) => {
    e?.preventDefault();
    const t = text.trim(); if (!t) return;
    setSending(true);
    try {
      await api.post('/chat/' + id, { text: t });
      setText('');
      await load(); onSent?.();
    } catch (err) { toastError(err); }
    setSending(false);
  };

  if (!data) return html`<div class="chat-thread"><${Spinner} /></div>`;
  const msgs = data.messages || [];

  return html`<div class="chat-thread">
    <header class="thread-head">
      <button class="icon-btn only-mobile" onClick=${() => navigate('/chat')}><${Icon} name="chevron" size=${20} /></button>
      <${Avatar} name=${data.device_name || '?'} size=${38} />
      <div><b>${data.device_name || 'מכשיר'}</b><small class="muted">תמיכה</small></div>
      <span class="grow" />
      <${Button} kind="ghost" small icon="shield" onClick=${() => navigate('/device/' + id)}>פרטי מכשיר<//>
    </header>

    <div class="thread-body" ref=${scroller}>
      ${msgs.length === 0 ? html`<${Empty} icon="chat" title="אין הודעות עדיין" />` : msgs.map((m) => html`
        <div key=${m.id} class=${'bubble ' + (m.sender === 'admin' ? 'me' : 'them')}>
          <div class="bubble-text" dir="auto">${m.text}</div>
          <div class="bubble-time">${timeAgo(m.created_at)}</div>
        </div>`)}
    </div>

    <form class="thread-input" onSubmit=${send}>
      <input class="input" placeholder="הקלידו תשובה…" value=${text} onInput=${(e) => setText(e.currentTarget.value)} />
      <${Button} kind="primary" icon="send" loading=${sending} onClick=${send} aria-label="שליחה" />
    </form>
  </div>`;
}
