package uk.smti.guard;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** HTTP calls to the server. */
public final class Net {

    private Net() {
    }

    public static final class HttpError extends Exception {
        public final int code;

        HttpError(int code, String msg) {
            super("HTTP " + code + ": " + msg);
            this.code = code;
        }
    }

    public static JSONObject post(Context c, String path, JSONObject body) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(Prefs.SERVER + path).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(30000);
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        con.setRequestProperty("content-type", "application/json");
        auth(c, con);
        byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = con.getOutputStream()) {
            os.write(out);
        }
        int code = con.getResponseCode();
        noteFilter(con);
        InputStream is = code >= 400 ? con.getErrorStream() : con.getInputStream();
        String text = is == null ? "" : new String(readAll(is), StandardCharsets.UTF_8);
        con.disconnect();
        if (code >= 400) throw new HttpError(code, text.length() > 200 ? text.substring(0, 200) : text);
        return new JSONObject(text);
    }

    public static JSONObject get(Context c, String path) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(Prefs.SERVER + path).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(30000);
        con.setRequestMethod("GET");
        auth(c, con);
        int code = con.getResponseCode();
        noteFilter(con);
        InputStream is = code >= 400 ? con.getErrorStream() : con.getInputStream();
        String text = is == null ? "" : new String(readAll(is), StandardCharsets.UTF_8);
        con.disconnect();
        if (code >= 400) throw new HttpError(code, text.length() > 200 ? text.substring(0, 200) : text);
        return new JSONObject(text);
    }

    /** Learn which kosher filter (if any) is intercepting us, from the certificate it presented. */
    private static void noteFilter(HttpURLConnection con) {
        try {
            if (con instanceof javax.net.ssl.HttpsURLConnection) {
                Filters.noteServerChain(((javax.net.ssl.HttpsURLConnection) con).getServerCertificates());
            }
        } catch (Exception ignored) {
        }
    }

    private static void auth(Context c, HttpURLConnection con) {
        String token = Prefs.get(c, "token");
        if (token != null) {
            con.setRequestProperty("authorization", "Bearer " + token);
            con.setRequestProperty("x-device-id", Prefs.deviceId(c));
        }
    }

    /** Downloads a file from the server and checks its SHA-256. */
    public static File download(Context c, String path, String sha256, File dest) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(Prefs.SERVER.replace("/mdm", "") + path).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(60000);
        auth(c, con);
        int code = con.getResponseCode();
        if (code != 200) throw new HttpError(code, "download");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream is = con.getInputStream(); FileOutputStream fo = new FileOutputStream(dest)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) > 0) {
                md.update(buf, 0, n);
                fo.write(buf, 0, n);
            }
        } finally {
            con.disconnect();
        }
        String got = hex(md.digest());
        if (sha256 != null && !sha256.equalsIgnoreCase(got)) {
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            throw new Exception("הקובץ שהורד פגום");
        }
        return dest;
    }

    public static byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static String sha256(String s) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }
}
