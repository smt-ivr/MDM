package uk.smti.guard;

import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

/**
 * Detects a kosher internet filter (Netfree, Netspark/Rimon, Gvura ...) that is ACTIVELY
 * intercepting our traffic right now.
 *
 * We judge only by the live TLS certificate chain the server presents: a filter that is
 * actually working replaces the server's certificate with one issued by its own CA, so its
 * name appears in the chain. We deliberately do NOT scan the device's trust store, because
 * many kosher phones ship with a filter vendor's root CA preinstalled even when no filtering
 * is active — scanning it reported a filter that wasn't really there (e.g. "netspark" on a
 * device with no active filter). Every connection updates the verdict, so it can never get
 * stuck on a filter seen on an earlier network.
 */
public final class Filters {

    /** null = not determined yet, "" = last chain was clean (no filter), else the filter name. */
    private static volatile String fromChain;

    private Filters() {
    }

    /** Short name of the filter actively intercepting us, or null. */
    public static String detect() {
        return (fromChain == null || fromChain.isEmpty()) ? null : fromChain;
    }

    /**
     * Called after every HTTPS call with the certificates the server presented. On a filtered
     * network the filter swaps in its own certificate, so its name shows up here; on a clean
     * network it does not, and we clear any earlier verdict.
     */
    public static void noteServerChain(Certificate[] chain) {
        if (chain == null || chain.length == 0) return;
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
        // No filter CA anywhere in the live chain → our traffic is not being intercepted now.
        fromChain = "";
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
