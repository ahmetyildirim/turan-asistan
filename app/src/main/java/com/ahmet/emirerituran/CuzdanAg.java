package com.ahmet.emirerituran;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * v1.7.0 cüzdan ağ katmanı — YALNIZ Tor SOCKS5. Tek giriş noktası: {@link #post}. Doğrudan (clearnet) soket açan başka
 * cüzdan kodu yoktur (release.sh/denetim taraması bunu doğrular). Ad çözümleme Tor'a bırakılır (SOCKS5 ATYP=alan adı):
 * telefonda DNS sorgusu yapılmaz. Yanıt boyutu sınırlı; yalnız 127.0.0.1 SOCKS'a bağlanılır.
 */
final class CuzdanAg {
    private CuzdanAg() {}
    static final int MAX_RESP = 4 * 1024 * 1024, TIMEOUT_MS = 60000;

    static final class Hata extends IOException { Hata(String m) { super(m); } }

    /** socksPort: uygulamanın gömülü Tor SOCKS portu. user: SOCKS kimliği (Tor devre yalıtımı; coin başına ayrı). */
    static String post(int socksPort, String url, String contentType, byte[] body, String user) throws IOException {
        URI u; try { u = new URI(url); } catch (Exception e) { throw new Hata("RPC adresi geçersiz."); }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT), host = u.getHost();
        if (host == null || !host.matches("[A-Za-z0-9.-]{1,253}") || !(scheme.equals("http") || scheme.equals("https"))) throw new Hata("RPC adresi geçersiz.");
        boolean onion = host.endsWith(".onion");
        if (scheme.equals("http") && !onion && !isLocalTest(host)) throw new Hata("Clearnet RPC yalnız https ile (onion adresleri http olabilir).");
        int port = u.getPort() > 0 ? u.getPort() : scheme.equals("https") ? 443 : 80;
        String path = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() != null ? "?" + u.getRawQuery() : "");
        if (socksPort <= 0) throw new Hata("Tor hazır değil.");
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress("127.0.0.1", socksPort), 15000); s.setSoTimeout(TIMEOUT_MS);
            DataInputStream in = new DataInputStream(s.getInputStream()); OutputStream o = s.getOutputStream();
            socks5(in, o, host, port, user);
            Socket io = s;
            if (scheme.equals("https")) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, host, port, true);
                SSLParameters p = ssl.getSSLParameters(); p.setEndpointIdentificationAlgorithm("HTTPS");
                try { p.setServerNames(java.util.Collections.singletonList(new SNIHostName(host))); } catch (Exception ignored) {}
                ssl.setSSLParameters(p); ssl.startHandshake(); io = ssl;
            }
            OutputStream w = io.getOutputStream();
            String hdr = "POST " + path + " HTTP/1.1\r\nHost: " + host + (u.getPort() > 0 ? ":" + port : "") + "\r\nUser-Agent: -\r\nContent-Type: " + contentType
                    + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\nAccept: application/json\r\n\r\n";
            w.write(hdr.getBytes(StandardCharsets.US_ASCII)); w.write(body); w.flush();
            return readResponse(io.getInputStream());
        } finally { try { s.close(); } catch (Exception ignored) {} }
    }
    /** Yalnız birim/regtest testleri için: Tor'un kendisi yerel adrese gitmez; gerçek uygulamada RPC ayarı bu adları reddeder. */
    /** Ayar doğrulaması (bağlanmadan): null = geçerli. post() ile aynı kurallar. */
    static String urlError(String url) {
        URI u; try { u = new URI(url); } catch (Exception e) { return "RPC adresi geçersiz."; }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT), host = u.getHost();
        if (host == null || !host.matches("[A-Za-z0-9.-]{1,253}") || !(scheme.equals("http") || scheme.equals("https")) || u.getUserInfo() != null) return "RPC adresi geçersiz.";
        if (scheme.equals("http") && !host.endsWith(".onion") && !isLocalTest(host)) return "Clearnet RPC yalnız https ile (onion adresleri http olabilir).";
        return null;
    }
    static boolean isLocalTest(String host) { return host.equals("127.0.0.1") || host.equals("localhost"); }

    static void socks5(DataInputStream in, OutputStream o, String host, int port, String user) throws IOException {
        byte[] u = (user == null || user.isEmpty() ? "gz-cuzdan" : user).getBytes(StandardCharsets.US_ASCII);
        if (u.length > 255) throw new Hata("SOCKS kimliği");
        o.write(new byte[]{5, 1, 2}); o.flush();
        byte[] r = new byte[2]; in.readFully(r);
        if (r[0] != 5 || r[1] != 2) throw new Hata("SOCKS yöntemi (Tor bekleniyordu)");
        byte[] a = new byte[3 + u.length + 1]; a[0] = 1; a[1] = (byte) u.length; System.arraycopy(u, 0, a, 2, u.length); a[2 + u.length] = 1; a[3 + u.length] = 'x';
        o.write(a); o.flush(); in.readFully(r); if (r[1] != 0) throw new Hata("SOCKS kimlik");
        byte[] h = host.getBytes(StandardCharsets.US_ASCII); if (h.length > 255) throw new Hata("ad uzun");
        byte[] req = new byte[7 + h.length]; req[0] = 5; req[1] = 1; req[2] = 0; req[3] = 3; req[4] = (byte) h.length;  // ATYP 3: ad Tor'da çözülür
        System.arraycopy(h, 0, req, 5, h.length); req[5 + h.length] = (byte) (port >> 8); req[6 + h.length] = (byte) port;
        o.write(req); o.flush();
        byte[] rep = new byte[4]; in.readFully(rep);
        if (rep[1] != 0) throw new Hata("Tor üzerinden ulaşılamadı (SOCKS " + (rep[1] & 255) + ")");
        int skip = rep[3] == 1 ? 6 : rep[3] == 4 ? 18 : rep[3] == 3 ? (in.readUnsignedByte() + 2) : -1;
        if (skip < 0) throw new Hata("SOCKS yanıtı");
        in.readFully(new byte[skip]);
    }
    static String readResponse(InputStream is) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
        while ((n = is.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > MAX_RESP) throw new Hata("RPC yanıtı çok büyük."); }
        byte[] all = b.toByteArray(); int i = indexOf(all, "\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        if (i < 0) throw new Hata("HTTP yanıtı bozuk.");
        String head = new String(all, 0, i, StandardCharsets.ISO_8859_1); String[] lines = head.split("\r\n");
        if (!lines[0].matches("HTTP/1\\.[01] \\d{3}.*")) throw new Hata("HTTP yanıtı bozuk.");
        int code = Integer.parseInt(lines[0].substring(9, 12));
        if (code != 200) throw new Hata("RPC HTTP " + code);
        byte[] body = java.util.Arrays.copyOfRange(all, i + 4, all.length);
        for (String l : lines) if (l.toLowerCase(Locale.ROOT).startsWith("transfer-encoding:") && l.toLowerCase(Locale.ROOT).contains("chunked")) body = dechunk(body);
        return new String(body, StandardCharsets.UTF_8);
    }
    static byte[] dechunk(byte[] b) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); int p = 0;
        while (p < b.length) {
            int e = indexOf(java.util.Arrays.copyOfRange(b, p, b.length), "\r\n".getBytes(StandardCharsets.US_ASCII)); if (e < 0) throw new Hata("chunk");
            String sz = new String(b, p, e, StandardCharsets.US_ASCII).split(";")[0].trim(); if (!sz.matches("[0-9a-fA-F]{1,7}")) throw new Hata("chunk");
            int n = Integer.parseInt(sz, 16); p += e + 2; if (n == 0) break; if (p + n > b.length) throw new Hata("chunk");
            o.write(b, p, n); p += n + 2;
        }
        return o.toByteArray();
    }
    static int indexOf(byte[] a, byte[] k) { outer: for (int i = 0; i + k.length <= a.length; i++) { for (int j = 0; j < k.length; j++) if (a[i + j] != k[j]) continue outer; return i; } return -1; }
}
