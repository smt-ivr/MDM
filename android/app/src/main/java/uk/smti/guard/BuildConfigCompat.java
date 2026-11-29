package uk.smti.guard;

import android.content.Context;
import android.content.pm.PackageInfo;

/** Version of the installed app. */
public final class BuildConfigCompat {

    private BuildConfigCompat() {
    }

    private static PackageInfo info(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (Exception e) {
            return null;
        }
    }

    public static int versionCode(Context c) {
        PackageInfo i = info(c);
        //noinspection deprecation
        return i == null ? 0 : i.versionCode;
    }

    public static String versionName(Context c) {
        PackageInfo i = info(c);
        return i == null ? "" : i.versionName;
    }
}
