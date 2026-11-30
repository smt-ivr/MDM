package uk.smti.guard;

/** Just enough DNS and IPv4/UDP to answer DNS questions inside the firewall tunnel. */
public final class Dns {

    private Dns() {
    }

    /** The name asked in the first question, lower case, or null. */
    public static String questionName(byte[] m) {
        if (m.length < 12 || ((m[4] & 0xff) << 8 | (m[5] & 0xff)) < 1) return null;
        StringBuilder sb = new StringBuilder();
        int i = 12;
        while (i < m.length) {
            int l = m[i] & 0xff;
            if (l == 0) break;
            if ((l & 0xc0) != 0 || i + 1 + l > m.length) return null;
            if (sb.length() > 0) sb.append('.');
            for (int j = 0; j < l; j++) sb.append((char) (m[i + 1 + j] & 0xff));
            i += 1 + l;
        }
        return sb.length() == 0 ? null : sb.toString().toLowerCase();
    }

    /** End of the first question (after QTYPE and QCLASS). */
    private static int questionEnd(byte[] m) {
        int i = 12;
        while (i < m.length && (m[i] & 0xff) != 0) i += 1 + (m[i] & 0xff);
        return Math.min(m.length, i + 5);
    }

    /** "No such domain" answer to a question. */
    public static byte[] nxdomain(byte[] q) {
        int end = questionEnd(q);
        byte[] r = new byte[end];
        System.arraycopy(q, 0, r, 0, end);
        r[2] = (byte) (0x80 | (q[2] & 0x01)); // QR, keep RD
        r[3] = (byte) 0x83; // RA, NXDOMAIN
        r[4] = 0;
        r[5] = 1; // one question
        for (int i = 6; i < 12; i++) r[i] = 0; // no answers
        return r;
    }

    /** Sets the TTL of every record to 0, so the system does not cache the answer for other apps. */
    public static void zeroTtl(byte[] m) {
        try {
            int qd = (m[4] & 0xff) << 8 | (m[5] & 0xff);
            int rr = ((m[6] & 0xff) << 8 | (m[7] & 0xff)) + ((m[8] & 0xff) << 8 | (m[9] & 0xff)) + ((m[10] & 0xff) << 8 | (m[11] & 0xff));
            int i = 12;
            for (int q = 0; q < qd; q++) i = skipName(m, i) + 4;
            for (int r = 0; r < rr && i + 10 <= m.length; r++) {
                i = skipName(m, i);
                int type = (m[i] & 0xff) << 8 | (m[i + 1] & 0xff);
                if (type != 41) { // OPT keeps its fields
                    m[i + 4] = 0;
                    m[i + 5] = 0;
                    m[i + 6] = 0;
                    m[i + 7] = 0;
                }
                int rdlen = (m[i + 8] & 0xff) << 8 | (m[i + 9] & 0xff);
                i += 10 + rdlen;
            }
        } catch (Exception ignored) {
            // leave a strange answer as it is
        }
    }

    private static int skipName(byte[] m, int i) {
        while (i < m.length) {
            int l = m[i] & 0xff;
            if (l == 0) return i + 1;
            if ((l & 0xc0) == 0xc0) return i + 2;
            i += 1 + l;
        }
        return i;
    }

    /** An IPv4 UDP packet (UDP checksum left 0, which IPv4 allows). */
    public static byte[] udpPacket(byte[] src, byte[] dst, int srcPort, int dstPort, byte[] data) {
        int total = 20 + 8 + data.length;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[2] = (byte) (total >> 8);
        p[3] = (byte) total;
        p[6] = 0x40; // don't fragment
        p[8] = 64; // TTL
        p[9] = 17; // UDP
        System.arraycopy(src, 0, p, 12, 4);
        System.arraycopy(dst, 0, p, 16, 4);
        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += ((p[i] & 0xff) << 8) | (p[i + 1] & 0xff);
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        sum = ~sum & 0xffff;
        p[10] = (byte) (sum >> 8);
        p[11] = (byte) sum;
        p[20] = (byte) (srcPort >> 8);
        p[21] = (byte) srcPort;
        p[22] = (byte) (dstPort >> 8);
        p[23] = (byte) dstPort;
        int ulen = 8 + data.length;
        p[24] = (byte) (ulen >> 8);
        p[25] = (byte) ulen;
        System.arraycopy(data, 0, p, 28, data.length);
        return p;
    }
}
