package uk.smti.guard;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;

/** Sends small PNG icons of the apps, so the panel can show them. */
public final class Icons {

    private static final int SIZE = 72;

    private Icons() {
    }

    public static void upload(Context c, JSONArray pkgs) {
        PackageManager pm = c.getPackageManager();
        JSONObject icons = new JSONObject();
        for (int i = 0; i < pkgs.length(); i++) {
            String pkg = pkgs.optString(i);
            try {
                Drawable d = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES).loadIcon(pm);
                icons.put(pkg, png(d));
            } catch (Throwable ignored) {
            }
            // Send in small batches.
            if (icons.length() >= 20) {
                send(c, icons);
                icons = new JSONObject();
            }
        }
        if (icons.length() > 0) send(c, icons);
    }

    private static void send(Context c, JSONObject icons) {
        try {
            Net.post(c, "/api/device/icons", new JSONObject().put("icons", icons));
        } catch (Exception ignored) {
        }
    }

    private static String png(Drawable d) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        d.setBounds(0, 0, SIZE, SIZE);
        d.draw(cv);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        b.recycle();
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }
}
