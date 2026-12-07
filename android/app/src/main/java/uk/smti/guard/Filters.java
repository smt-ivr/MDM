package uk.smti.guard;

import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Enumeration;

/**
 * Detects a kosher internet filter (Netfree, Netspark/Rimon, Gvura ...).
 * Two ways, so it works whether or not the filter's CA is installed on the device:
 *   1. the live server certificate chain (the filter that is actually intercepting us now), and
 *   2. the device trust store (a CA the user installed).
 */
public final class Filters {

    private static String cached;
    private static long cachedAt;
    /** Filter seen on the live TLS chain of a server connection; survives until the app restarts. */
    private static volatile String fromChain;

    private Filters() {
    }

    /** Short name of the filter in use, or null. Prefers what we saw on the wire; cached for a minute. */
    public static String detect() {
        if (fromChain != null) return fromChain;
        if (cached != null && System.currentTimeMillis() - cachedAt < 60000) return cached.isEmpty() ? null : cached;
        String found = scan();
        cached = found == null ? "" : found;
        cachedAt = System.currentTimeMillis();
        return found;
    }

    /**
     * Called after an HTTPS call with the certificates the server presented. On a filtered network the
     * filter swaps in its own certificate, so its name shows up here even when nothing is installed.
     */
    public static void noteServerChain(Certificate[] chain) {
        if (chain == null) return;
        for (Certificate c : chain) {
            if (!(c instanceof X509Certificate)) continue;
            X509Certificate x = (X509Certificate) c;
            String dn = (x.getSubjectX500Principal().getName() + " " + x.getIssuerX500Principal().getName()).toLowerCase();
            String f = match(dn);
            if (f != null) {
                fromChain = f;
                return;
            }
        }
    }

    private static String scan() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidCAStore");
            ks.load(null, null);
            for (Enumeration<String> e = ks.aliases(); e.hasMoreElements(); ) {
                Certificate c = ks.getCertificate(e.nextElement());
                if (!(c instanceof X509Certificate)) continue;
                String dn = (((X509Certificate) c).getSubjectX500Principal().getName()
                        + " " + ((X509Certificate) c).getIssuerX500Principal().getName()).toLowerCase();
                String f = match(dn);
                if (f != null) return f;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Maps a certificate's subject/issuer text to a filter name, or null. */
    private static String match(String dn) {
        if (dn.contains("netfree")) return "נטפרי";
        if (dn.contains("netspark") || dn.contains("rimon")) return "נטספארק";
        if (dn.contains("gvura") || dn.contains("גבורה")) return "גבורה";
        if (dn.contains("etrog")) return "אתרוג";
        if (dn.contains("ksafe") || dn.contains("kosher")) return "סינון";
        return null;
    }
}
