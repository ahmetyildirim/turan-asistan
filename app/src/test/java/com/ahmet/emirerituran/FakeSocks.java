package com.ahmet.emirerituran;

import java.io.DataInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test: Tor SOCKS5 yerine geçen yerel vekil. ATYP=3 (alan adı) şart; IP ile istek gelirse kaydeder (DNS sızıntısı belirtisi). */
final class FakeSocks implements AutoCloseable {
    final ServerSocket ss; final List<String> hosts = new CopyOnWriteArrayList<>(); final List<String> users = new CopyOnWriteArrayList<>(); volatile int ipRequests = 0; boolean relay443;
    FakeSocks() throws Exception {
        ss = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> { while (!ss.isClosed()) { try { Socket c = ss.accept(); new Thread(() -> handle(c)).start(); } catch (Exception e) { break; } } }); t.setDaemon(true); t.start();
    }
    int port() { return ss.getLocalPort(); }
    void handle(Socket c) {
        try (Socket cc = c) {
            DataInputStream in = new DataInputStream(c.getInputStream()); OutputStream o = c.getOutputStream();
            int v = in.read(), n = in.read(); byte[] m = new byte[n]; in.readFully(m); boolean up = false; for (byte b : m) if (b == 2) up = true;
            if (up) { o.write(new byte[]{5, 2}); in.read(); int ul = in.read(); byte[] u = new byte[ul]; in.readFully(u); int pl = in.read(); in.readFully(new byte[pl]); users.add(new String(u)); o.write(new byte[]{1, 0}); }
            else { o.write(new byte[]{5, 0}); users.add(""); }
            in.read(); in.read(); in.read(); int atyp = in.read(); String host;
            if (atyp == 3) { int hl = in.read(); byte[] h = new byte[hl]; in.readFully(h); host = new String(h); } else { ipRequests++; byte[] ip = new byte[atyp == 1 ? 4 : 16]; in.readFully(ip); host = InetAddress.getByAddress(ip).getHostAddress(); }
            int port = (in.read() << 8) | in.read(); hosts.add(host + ":" + port);
            boolean local = host.equals("127.0.0.1") || host.equals("localhost");
            // v1.8.1: salt-okunur ana ağ IT için Tor yerine geçen aktarıcı — yalnız ad ile, yalnız 443 (kutuda Tor yok)
            if (!local && !(relay443 && atyp == 3 && port == 443)) { o.write(new byte[]{5, 4, 0, 1, 0, 0, 0, 0, 0, 0}); return; }
            try (Socket upS = local ? new Socket("127.0.0.1", port) : new Socket(host, 443)) {
                o.write(new byte[]{5, 0, 0, 1, 127, 0, 0, 1, 0, 0}); o.flush();
                Thread a = pipe(c.getInputStream(), upS.getOutputStream()); pipe(upS.getInputStream(), o).join(); a.interrupt();
            }
        } catch (Exception ignored) {}
    }
    static Thread pipe(InputStream i, OutputStream o) { Thread t = new Thread(() -> { byte[] b = new byte[8192]; int n; try { while ((n = i.read(b)) > 0) { o.write(b, 0, n); o.flush(); } } catch (Exception ignored) {} }); t.setDaemon(true); t.start(); return t; }
    @Override public void close() throws Exception { ss.close(); }
}
