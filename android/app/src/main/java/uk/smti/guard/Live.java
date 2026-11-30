package uk.smti.guard;

import android.content.Context;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * A WebSocket that stays open to the server. The server sends "sync" when something changes in the panel,
 * so changes reach the device in about a second instead of waiting for the next poll.
 */
public final class Live {

    public interface Listener {
        void onSync();

        /** A JSON message from the panel (live screen control). */
        default void onMessage(org.json.JSONObject m) {
        }
    }

    private final Context ctx;
    private final Listener listener;
    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();
    private WebSocket ws;
    private volatile boolean open;
    private volatile boolean stopped;
    private long backoff = 5000;
    private final android.os.Handler handler;
    /** Tells the server every 45 s that the device is awake (answered by Cloudflare without waking the server). */
    private final Runnable ping = new Runnable() {
        @Override
        public void run() {
            WebSocket w = ws;
            if (w != null && open) w.send("ping");
            handler.removeCallbacks(this);
            if (!stopped) handler.postDelayed(this, 45_000);
        }
    };

    public Live(Context c, android.os.Handler handler, Listener l) {
        this.ctx = c.getApplicationContext();
        this.handler = handler;
        this.listener = l;
    }

    public boolean isOpen() {
        return open;
    }

    public synchronized void connect() {
        if (stopped || ws != null) return;
        String token = Prefs.get(ctx, "token");
        if (token == null) return;
        Request req = new Request.Builder()
                .url(Prefs.SERVER.replace("https://", "wss://") + "/api/device/ws")
                .header("authorization", "Bearer " + token)
                .header("x-device-id", Prefs.deviceId(ctx))
                .build();
        ws = client.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket w, Response r) {
                open = true;
                backoff = 5000;
                handler.removeCallbacks(ping);
                handler.postDelayed(ping, 45_000);
            }

            @Override
            public void onMessage(WebSocket w, String text) {
                if ("sync".equals(text)) {
                    listener.onSync();
                } else if (text.startsWith("{")) {
                    try {
                        listener.onMessage(new org.json.JSONObject(text));
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onClosed(WebSocket w, int code, String reason) {
                lost(w);
            }

            @Override
            public void onFailure(WebSocket w, Throwable t, Response r) {
                lost(w);
            }
        });
    }

    private synchronized void lost(WebSocket w) {
        if (ws != w) return;
        ws = null;
        open = false;
        if (stopped) return;
        handler.postDelayed(this::connect, backoff);
        backoff = Math.min(backoff * 2, 120_000);
    }

    /** Sends binary data (a screen frame) to the server. */
    public boolean sendBytes(byte[] b) {
        WebSocket w = ws;
        if (w == null || !open) return false;
        // Do not pile up frames on a slow connection.
        if (w.queueSize() > 400_000) return false;
        return w.send(okio.ByteString.of(b));
    }

    /** Called after a successful sync: reconnect right away if the socket is down. */
    public synchronized void ensure() {
        if (!stopped && ws == null) connect();
    }

    public synchronized void stop() {
        stopped = true;
        if (ws != null) ws.close(1000, "stop");
        ws = null;
        open = false;
    }
}
