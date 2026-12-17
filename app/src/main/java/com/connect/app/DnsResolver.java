package com.connect.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.*;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Отказоустойчивый A-resolver для доменных SOCKS5-запросов. Последовательно пробует:
 * настроенный DNS по UDP, публичные DNS по UDP, системный resolver Android и DoH по HTTPS.
 * Это важно на мобильных сетях, где прямой UDP/53 может блокироваться или перенаправляться.
 */
public class DnsResolver {
    private static final int DNS_PORT = 53;
    private static final int MAX_ATTEMPTS = 2;
    private static final int DOH_TIMEOUT_MS = 3500;
    private static final int MAX_HTTP_BYTES = 32768;
    private static final Random RND = new Random();
    private static final Pattern JSON_STATUS = Pattern.compile("\\\"Status\\\"\\s*:\\s*(\\d+)");
    private static final Pattern JSON_A = Pattern.compile("\\\"type\\\"\\s*:\\s*1[^}]*?\\\"data\\\"\\s*:\\s*\\\"([0-9.]+)\\\"");

    /** @param server настроенный IP DNS-сервера (или "system"); при ошибке пробуются все варианты. */
    public static InetAddress resolve(String host, String server, int timeoutMs) throws IOException {
        if (host == null || host.length() == 0) throw new IOException("пустое имя");
        if (host.length() > 253) throw new IOException("имя слишком длинное");
        if (isIpLiteral(host)) return InetAddress.getByName(host);
        String asciiHost;
        try { asciiHost = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES); }
        catch (IllegalArgumentException e) { throw new IOException("некорректное имя: " + host); }

        StringBuilder errors = new StringBuilder();
        String[] udpServers = new String[]{server, "1.1.1.1", "8.8.8.8"};
        for (int i = 0; i < udpServers.length; i++) {
            String dns = udpServers[i];
            if (dns == null || dns.length() == 0 || "system".equalsIgnoreCase(dns)) continue;
            boolean duplicate = false;
            for (int j = 0; j < i; j++) if (dns.equals(udpServers[j])) duplicate = true;
            if (duplicate) continue;
            try { return resolveUdp(asciiHost, dns, timeoutMs); }
            catch (IOException e) { record(errors, "udp/" + dns, e); }
        }

        try {
            InetAddress a = InetAddress.getByName(asciiHost);
            if (a != null) return a;
            record(errors, "android-system", new IOException("пустой результат"));
        } catch (Exception e) { record(errors, "android-system", e); }

        String encoded = URLEncoder.encode(asciiHost, "UTF-8");
        String[] dohUrls = new String[]{
            "https://cloudflare-dns.com/dns-query?name=" + encoded + "&type=A",
            "https://dns.google/resolve?name=" + encoded + "&type=A"
        };
        for (int i = 0; i < dohUrls.length; i++) {
            try { return resolveDoh(dohUrls[i]); }
            catch (IOException e) { record(errors, i == 0 ? "DoH/Cloudflare" : "DoH/Google", e); }
        }
        throw new IOException("все методы DNS отказали для " + host + ": " + errors.toString());
    }

    private static void record(StringBuilder errors, String method, Exception e) {
        if (errors.length() > 0) errors.append("; ");
        String message = e.getMessage();
        errors.append(method).append('=').append(message == null ? e.getClass().getSimpleName() : message);
    }

    private static InetAddress resolveUdp(String host, String server, int timeoutMs) throws IOException {
        byte[] query = buildQuery(host);
        InetAddress dst;
        try { dst = InetAddress.getByName(server); }
        catch (Exception e) { throw new IOException("некорректный DNS IP " + server); }
        DatagramSocket s = new DatagramSocket();
        try {
            s.setSoTimeout(Math.max(500, timeoutMs));
            s.connect(new InetSocketAddress(dst, DNS_PORT));
            s.send(new DatagramPacket(query, query.length, dst, DNS_PORT));
            int qid = id(query);
            byte[] buf = new byte[4096];
            for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                DatagramPacket resp = new DatagramPacket(buf, buf.length);
                s.receive(resp);
                int len = resp.getLength();
                if (len < 12 || id(buf) != qid || (buf[2] & 0x80) == 0) continue;
                if ((buf[2] & 0x02) != 0) throw new IOException("DNS-ответ обрезан (TC)");
                int rcode = buf[3] & 0x0F;
                if (rcode == 3) throw new IOException("NXDOMAIN");
                if (rcode != 0) throw new IOException("rcode=" + rcode);
                InetAddress a = parseFirstA(buf, len);
                if (a != null) return a;
                throw new IOException("нет A-записи");
            }
            throw new IOException("нет валидного ответа");
        } finally { s.close(); }
    }

    private static InetAddress resolveDoh(String urlText) throws IOException {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            URL url = new URL(urlText);
            c = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(DOH_TIMEOUT_MS);
            c.setReadTimeout(DOH_TIMEOUT_MS);
            c.setRequestMethod("GET");
            c.setRequestProperty("Accept", "application/dns-json");
            c.setRequestProperty("User-Agent", "Connect-Android-DNS/1");
            c.setInstanceFollowRedirects(false);
            int status = c.getResponseCode();
            if (status != 200) throw new IOException("HTTP " + status);
            in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (out.size() + n > MAX_HTTP_BYTES) throw new IOException("слишком большой DoH-ответ");
                out.write(buf, 0, n);
            }
            String json = new String(out.toByteArray(), "UTF-8");
            Matcher sm = JSON_STATUS.matcher(json);
            if (!sm.find()) throw new IOException("некорректный DoH JSON");
            int rcode = Integer.parseInt(sm.group(1));
            if (rcode != 0) throw new IOException("DNS status=" + rcode);
            Matcher m = JSON_A.matcher(json);
            while (m.find()) {
                InetAddress a = parseIpv4(m.group(1));
                if (a != null) return a;
            }
            throw new IOException("DoH-ответ без A-записи");
        } catch (IOException e) { throw e; }
        catch (Exception e) { throw new IOException(e.getClass().getSimpleName() + ": " + e.getMessage()); }
        finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
            if (c != null) c.disconnect();
        }
    }

    private static InetAddress parseIpv4(String text) {
        String[] p = text.split("\\.");
        if (p.length != 4) return null;
        byte[] b = new byte[4];
        try {
            for (int i = 0; i < 4; i++) {
                int n = Integer.parseInt(p[i]);
                if (n < 0 || n > 255) return null;
                b[i] = (byte) n;
            }
            return InetAddress.getByAddress(b);
        } catch (Exception e) { return null; }
    }

    private static int id(byte[] b) { return ((b[0] & 0xFF) << 8) | (b[1] & 0xFF); }

    private static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) return true;
        if (host.length() == 0 || host.charAt(0) < '0' || host.charAt(0) > '9') return false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c != '.' && (c < '0' || c > '9')) return false;
        }
        return true;
    }

    private static byte[] buildQuery(String host) throws IOException {
        String[] parts = host.split("\\.");
        int len = 12 + 1 + 4;
        for (String p : parts) {
            if (p.length() == 0 || p.length() > 63) throw new IOException("некорректное имя: " + host);
            len += 1 + p.length();
        }
        byte[] b = new byte[len];
        int qid = RND.nextInt(0x10000);
        b[0] = (byte) (qid >> 8); b[1] = (byte) qid;
        b[2] = 0x01; b[3] = 0x00;
        b[5] = 1;
        int p = 12;
        for (String part : parts) {
            b[p++] = (byte) part.length();
            for (int i = 0; i < part.length(); i++) b[p++] = (byte) part.charAt(i);
        }
        b[p++] = 0;
        b[p++] = 0; b[p++] = 1;
        b[p++] = 0; b[p++] = 1;
        return b;
    }

    private static InetAddress parseFirstA(byte[] b, int len) throws IOException {
        int qd = ((b[4] & 0xFF) << 8) | (b[5] & 0xFF);
        int an = ((b[6] & 0xFF) << 8) | (b[7] & 0xFF);
        int p = 12;
        for (int i = 0; i < qd; i++) {
            p = skipName(b, len, p);
            if (p < 0 || p + 4 > len) return null;
            p += 4;
        }
        for (int i = 0; i < an; i++) {
            p = skipName(b, len, p);
            if (p < 0 || p + 10 > len) return null;
            int type = ((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF);
            int rdlen = ((b[p + 8] & 0xFF) << 8) | (b[p + 9] & 0xFF);
            p += 10;
            if (p + rdlen > len) return null;
            if (type == 1 && rdlen == 4) {
                return InetAddress.getByAddress(new byte[]{b[p], b[p + 1], b[p + 2], b[p + 3]});
            }
            p += rdlen;
        }
        return null;
    }

    private static int skipName(byte[] b, int len, int p) {
        for (int hops = 0; hops <= 128; hops++) {
            if (p >= len) return -1;
            int n = b[p] & 0xFF;
            if (n == 0) return p + 1;
            if ((n & 0xC0) == 0xC0) return p + 2;
            p += 1 + n;
        }
        return -1;
    }
}
