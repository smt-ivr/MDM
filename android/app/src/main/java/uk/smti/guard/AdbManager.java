package uk.smti.guard;

import android.content.Context;
import android.os.Build;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;

/** ADB client that connects to this same device (the "computer" is the app itself). */
public class AdbManager extends AbsAdbConnectionManager {

    private static AdbManager instance;

    private final PrivateKey privateKey;
    private final Certificate certificate;

    public static synchronized AdbManager get(Context c) throws Exception {
        if (instance == null) instance = new AdbManager(c.getApplicationContext());
        return instance;
    }

    private AdbManager(Context c) throws Exception {
        setApi(Build.VERSION.SDK_INT);
        File keyFile = new File(c.getFilesDir(), "adb.key");
        File certFile = new File(c.getFilesDir(), "adb.crt");
        if (keyFile.exists() && certFile.exists()) {
            privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(read(keyFile)));
            certificate = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(read(certFile)));
        } else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            privateKey = kp.getPrivate();
            X500Name name = new X500Name("CN=SMT MDM");
            Date from = new Date(System.currentTimeMillis() - 86400_000L);
            Date to = new Date(System.currentTimeMillis() + 3650L * 86400_000L);
            X509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(name, BigInteger.valueOf(System.currentTimeMillis()), from, to, name, kp.getPublic());
            ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(privateKey);
            certificate = new JcaX509CertificateConverter().getCertificate(b.build(signer));
            write(keyFile, privateKey.getEncoded());
            write(certFile, certificate.getEncoded());
        }
    }

    @Override
    protected PrivateKey getPrivateKey() {
        return privateKey;
    }

    @Override
    protected Certificate getCertificate() {
        return certificate;
    }

    @Override
    protected String getDeviceName() {
        return "SMT-MDM";
    }

    /** Runs a shell command and returns its output. */
    public String shell(String cmd) throws Exception {
        io.github.muntashirakon.adb.AdbStream s = openStream("shell:" + cmd);
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[8192];
        java.io.InputStream in = s.openInputStream();
        int n;
        try {
            while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
        } catch (Exception ignored) {
            // the stream closes when the command ends
        }
        try {
            s.close();
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    private static byte[] read(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            return Net.readAll(in);
        }
    }

    private static void write(File f, byte[] b) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(b);
        }
    }
}
