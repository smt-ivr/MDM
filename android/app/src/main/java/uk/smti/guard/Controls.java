package uk.smti.guard;

import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/** Convenience actions from the panel: sound, screen, radios, links, time zone. */
public final class Controls {

    private static TextToSpeech tts;

    private Controls() {
    }

    private static DevicePolicyManager dpm(Context c) {
        return c.getSystemService(DevicePolicyManager.class);
    }

    private static ComponentName admin(Context c) {
        return AdminReceiver.component(c);
    }

    public static String volume(Context c, int level, boolean mute) {
        try {
            dpm(c).setMasterVolumeMuted(admin(c), mute || level <= 0);
        } catch (Exception ignored) {
        }
        if (mute || level <= 0) return "הושתק";
        AudioManager am = c.getSystemService(AudioManager.class);
        level = Math.max(0, Math.min(100, level));
        for (int s : new int[]{AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM}) {
            try {
                am.setStreamVolume(s, Math.round(am.getStreamMaxVolume(s) * level / 100f), 0);
            } catch (Exception ignored) {
            }
        }
        return "עוצמה " + level + "%";
    }

    private static MediaPlayer ringer;
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Runnable autoStop = Controls::stopRing;

    /** Loud alarm sound, to find the device. Stops by itself, from the panel, or with the button on the screen. */
    public static String ring(Context c, int seconds) {
        stopRing(); // a second ring replaces the first, never plays on top of it
        try {
            dpm(c).setMasterVolumeMuted(admin(c), false);
        } catch (Exception ignored) {
        }
        AudioManager am = c.getSystemService(AudioManager.class);
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            mp.setDataSource(c, uri);
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            synchronized (Controls.class) {
                ringer = mp;
            }
            mainHandler.removeCallbacks(autoStop);
            mainHandler.postDelayed(autoStop, Math.max(3, Math.min(60, seconds)) * 1000L);
            c.startActivity(new Intent(c, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return "מצלצל " + Math.max(3, Math.min(60, seconds)) + " שניות";
        } catch (Exception e) {
            return "אין צליל: " + e.getMessage();
        }
    }

    public static synchronized String stopRing() {
        mainHandler.removeCallbacks(autoStop);
        RingActivity.closeAll();
        if (ringer == null) return "לא צלצל";
        try {
            ringer.stop();
        } catch (Exception ignored) {
        }
        try {
            ringer.release();
        } catch (Exception ignored) {
        }
        ringer = null;
        return "הצלצול הופסק";
    }

    public static String say(Context c, String text) {
        if (text == null || text.trim().isEmpty()) return "אין טקסט";
        new Handler(Looper.getMainLooper()).post(() -> {
            if (tts == null) {
                tts = new TextToSpeech(c.getApplicationContext(), status -> {
                    if (status == TextToSpeech.SUCCESS) speak(text);
                });
            } else {
                speak(text);
            }
        });
        return "מקריא";
    }

    private static void speak(String text) {
        Locale he = new Locale("he", "IL");
        if (tts.isLanguageAvailable(he) >= TextToSpeech.LANG_AVAILABLE) tts.setLanguage(he);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "smt");
    }

    public static String openUrl(Context c, String url) throws Exception {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) throw new Exception("קישור לא תקין");
        c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return "נפתח";
    }

    @SuppressWarnings("deprecation")
    public static String wifi(Context c, boolean on) throws Exception {
        WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
        if (!wm.setWifiEnabled(on)) throw new Exception("המכשיר סירב");
        return on ? "Wi‑Fi הודלק" : "Wi‑Fi כובה";
    }

    @SuppressWarnings({"deprecation", "MissingPermission"})
    public static String bluetooth(Context c, boolean on) throws Exception {
        BluetoothManager bm = c.getSystemService(BluetoothManager.class);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null) throw new Exception("אין בלוטות'");
        boolean ok = on ? a.enable() : a.disable();
        if (!ok && a.isEnabled() != on) throw new Exception("המכשיר סירב");
        return on ? "בלוטות' הודלק" : "בלוטות' כובה";
    }

    public static String brightness(Context c, int level) throws Exception {
        if (Build.VERSION.SDK_INT < 28) throw new Exception("נדרש אנדרואיד 9+");
        level = Math.max(1, Math.min(100, level));
        dpm(c).setSystemSetting(admin(c), Settings.System.SCREEN_BRIGHTNESS_MODE, "0");
        dpm(c).setSystemSetting(admin(c), Settings.System.SCREEN_BRIGHTNESS, String.valueOf(Math.round(level * 255 / 100f)));
        return "בהירות " + level + "%";
    }

    public static String screenTimeout(Context c, int seconds) throws Exception {
        if (Build.VERSION.SDK_INT < 28) throw new Exception("נדרש אנדרואיד 9+");
        seconds = Math.max(10, Math.min(24 * 3600, seconds));
        dpm(c).setSystemSetting(admin(c), Settings.System.SCREEN_OFF_TIMEOUT, String.valueOf(seconds * 1000));
        return "המסך ייכבה אחרי " + seconds + " שניות";
    }

    public static String timezone(Context c, String tz) throws Exception {
        if (Build.VERSION.SDK_INT < 28) throw new Exception("נדרש אנדרואיד 9+");
        if (Build.VERSION.SDK_INT >= 30) dpm(c).setAutoTimeZoneEnabled(admin(c), false);
        if (!dpm(c).setTimeZone(admin(c), tz)) throw new Exception("אזור זמן לא התקבל");
        return "אזור זמן: " + tz;
    }
}
