package uk.smti.guard;

import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Enumeration;

/** Detects a kosher internet filter (Netfree, Netspark/Rimon, Gvura ...) by its CA in the trust store. */
public final class Filters {

    private static String cached;
    private static long cachedAt;

    private Filters() {
    }

    /** Short name of the filter in use, or null. Cached for a minute. */
    public static String detect() {
        if (cached != null && System.currentTimeMillis() - cachedAt < 60000) return cached.isEmpty() ? null : cached;
        String found = scan();
        cached = found == null ? "" : found;
        cachedAt = System.currentTimeMillis();
        return found;
    }

    private static String scan() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidCAStore");
            ks.load(null, null);
            for (Enumeration<String> e = ks.aliases(); e.hasMoreElements(); ) {
                java.security.cert.Certificate c = ks.getCertificate(e.nextElement());
                if (!(c instanceof X509Certificate)) continue;
                String dn = ((X509Certificate) c).getSubjectX500Principal().getName().toLowerCase()
                        + " " + ((X509Certificate) c).getIssuerX500Principal().getName().toLowerCase();
                if (dn.contains("netfree")) return "נטפרי";
                if (dn.contains("netspark") || dn.contains("rimon")) return "נטספארק";
                if (dn.contains("gvura") || dn.contains("גבורה")) return "גבורה";
                if (dn.contains("etrog")) return "אתרוג";
                if (dn.contains("ksafe") || dn.contains("kosher")) return "סינון";
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
