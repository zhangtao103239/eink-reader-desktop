package dev.zht.einkreader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 桌面端局域网同步：与安卓端 LanSync 完全同协议（UDP 45871 发现 + HTTP 45872）。
 *  端点：GET /ping、GET/POST /progress、POST /sync、GET/POST /book。 */
final class LanSync {
    static final int DISCOVERY_PORT = 45871;
    static final int HTTP_PORT = 45872;
    private static final String MAGIC = "EINKREADER_DISCOVER/1";

    static final class Device {
        final String ip;
        final String name;
        final int port;
        final int books;

        Device(String ip, String name, int port, int books) {
            this.ip = ip;
            this.name = name;
            this.port = port;
            this.books = books;
        }

        @Override public String toString() {
            return name + "（" + ip + ":" + port + "，" + books + " 本）";
        }
    }

    static final class SyncResult {
        final boolean ok;
        final String message;

        SyncResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private static volatile boolean running;
    private static volatile int httpPort = HTTP_PORT;
    private static ServerSocket serverSocket;
    private static DatagramSocket discoverySocket;

    private LanSync() {}

    static boolean isRunning() { return running; }
    static int activePort() { return httpPort; }

    static String deviceName() {
        String h = System.getenv("HOSTNAME");
        if (h == null || h.isEmpty()) h = System.getProperty("user.name", "Desktop");
        try {
            InetAddress a = InetAddress.getLocalHost();
            String hn = a.getHostName();
            if (hn != null && !hn.isEmpty() && !hn.equalsIgnoreCase("localhost")) h = hn;
        } catch (Throwable ignored) {}
        return h;
    }

    static String localIp() {
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                String n = ni.getName() == null ? "" : ni.getName().toLowerCase();
                if (n.startsWith("lo") || n.startsWith("docker") || n.startsWith("br-")
                        || n.startsWith("veth") || n.startsWith("tun") || n.startsWith("utun")
                        || n.startsWith("virbr")) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!a.isLoopbackAddress() && a.getAddress().length == 4) return a.getHostAddress();
                }
            }
        } catch (Throwable ignored) {}
        return "0.0.0.0";
    }

    // ---------------- 服务端 ----------------

    static synchronized String start() {
        if (running) return localIp() + ":" + httpPort;
        try {
            ServerSocket ss = null;
            int port = HTTP_PORT;
            for (int i = 0; i < 10; i++) {
                try {
                    ss = new ServerSocket();
                    ss.setReuseAddress(true);
                    ss.bind(new InetSocketAddress(port));
                    break;
                } catch (Throwable t) {
                    ss = null;
                    port++;
                }
            }
            if (ss == null) return null;
            serverSocket = ss;
            httpPort = port;
            running = true;
            final int usePort = port;
            final ServerSocket ssFinal = ss;
            Thread st = new Thread(() -> acceptLoop(ssFinal, usePort), "LanSync-HTTP");
            st.setDaemon(true);
            st.start();
            Thread dt = new Thread(LanSync::discoveryLoop, "LanSync-UDP");
            dt.setDaemon(true);
            dt.start();
            return localIp() + ":" + port;
        } catch (Throwable t) {
            stop();
            return null;
        }
    }

    static synchronized void stop() {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
        try { if (discoverySocket != null) discoverySocket.close(); } catch (Throwable ignored) {}
        serverSocket = null;
        discoverySocket = null;
    }

    private static void discoveryLoop() {
        DatagramSocket ds = null;
        try {
            ds = new DatagramSocket(null);
            ds.setReuseAddress(true);
            ds.bind(new InetSocketAddress(DISCOVERY_PORT));
            ds.setSoTimeout(1000);
            discoverySocket = ds;
            byte[] buf = new byte[1024];
            while (running) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    ds.receive(p);
                } catch (SocketTimeoutException te) {
                    continue;
                } catch (Throwable t) {
                    if (!running) break;
                    continue;
                }
                String req = new String(p.getData(), p.getOffset(), p.getLength(), StandardCharsets.UTF_8).trim();
                if (!MAGIC.equals(req)) continue;
                try {
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("app", "einkreader");
                    o.put("name", deviceName());
                    o.put("port", httpPort);
                    o.put("books", ShelfStore.count());
                    byte[] out = Json.stringify(o).getBytes(StandardCharsets.UTF_8);
                    ds.send(new DatagramPacket(out, out.length, p.getAddress(), p.getPort()));
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (ds != null) ds.close(); } catch (Throwable ignored) {}
        }
    }

    private static void acceptLoop(ServerSocket ss, int port) {
        while (running && ss != null && !ss.isClosed()) {
            final Socket client;
            try {
                client = ss.accept();
            } catch (Throwable t) {
                if (!running) break;
                continue;
            }
            Thread t = new Thread(() -> handleClient(client, port), "LanSync-Conn");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void handleClient(Socket s, int port) {
        try {
            s.setSoTimeout(20000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            ByteArrayOutputStream headBuf = new ByteArrayOutputStream();
            int r;
            while ((r = in.read()) >= 0) {
                headBuf.write(r);
                int n = headBuf.size();
                if (n >= 4) {
                    byte[] hb = headBuf.toByteArray();
                    if (hb[n - 4] == '\r' && hb[n - 3] == '\n' && hb[n - 2] == '\r' && hb[n - 1] == '\n') break;
                }
                if (headBuf.size() > 16384) break;
            }
            String head = new String(headBuf.toByteArray(), StandardCharsets.ISO_8859_1);
            String[] lines = head.split("\r\n");
            if (lines.length == 0) return;
            String[] first = lines[0].split(" ");
            if (first.length < 2) return;
            String method = first[0];
            String rawPath = first[1];
            Map<String, String> headers = new LinkedHashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0) headers.put(lines[i].substring(0, c).trim().toLowerCase(), lines[i].substring(c + 1).trim());
            }
            String path = rawPath;
            Map<String, String> query = new LinkedHashMap<>();
            int q = rawPath.indexOf('?');
            if (q >= 0) {
                path = rawPath.substring(0, q);
                for (String kv : rawPath.substring(q + 1).split("&")) {
                    int e = kv.indexOf('=');
                    if (e > 0) query.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
                    else if (!kv.isEmpty()) query.put(kv.startsWith("=") ? "" : URLDecoder.decode(kv, "UTF-8"), e == 0 ? URLDecoder.decode(kv.substring(1), "UTF-8") : "");
                }
            }
            int contentLen = 0;
            try { contentLen = Integer.parseInt(headers.getOrDefault("content-length", "0")); } catch (Throwable ignored) {}
            if (contentLen > 200 * 1024 * 1024) contentLen = 0;
            byte[] body = new byte[Math.max(0, contentLen)];
            int off = 0;
            while (off < contentLen) {
                int k = in.read(body, off, contentLen - off);
                if (k < 0) break;
                off += k;
            }
            if ("/ping".equals(path)) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("app", "einkreader");
                o.put("name", deviceName());
                o.put("port", port);
                o.put("books", ShelfStore.count());
                sendJson(out, 200, Json.stringify(o));
            } else if ("/progress".equals(path) && "GET".equals(method)) {
                sendJson(out, 200, Json.stringify(SyncStore.progressObject()));
            } else if ("/progress".equals(path) && "POST".equals(method)) {
                Map<String, Object> req = Json.obj(Json.parse(new String(body, StandardCharsets.UTF_8)));
                int merged = req == null ? 0 : ShelfStore.merge(Json.arr(req.get("books")));
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("merged", merged);
                sendJson(out, 200, Json.stringify(o));
            } else if ("/sync".equals(path) && "POST".equals(method)) {
                String resp = handleSync(new String(body, StandardCharsets.UTF_8), port);
                sendJson(out, 200, resp);
            } else if ("/book".equals(path) && "GET".equals(method)) {
                String p = query.get("path");
                File f = p == null ? null : new File(p);
                if (f == null || !f.isFile() || !BookScanner.isBookName(f.getName())
                        || f.length() > 256L * 1024 * 1024) {
                    sendJson(out, 404, "{\"error\":\"not found\"}");
                } else {
                    sendFile(out, f);
                }
            } else if ("/book".equals(path) && "POST".equals(method)) {
                String p = query.get("path");
                String name = query.get("name");
                String title = query.get("title");
                int offset = parseInt(query.get("offset"), 0);
                int chars = parseInt(query.get("chars"), 0);
                long lastRead = parseLong(query.get("lastRead"), 0);
                File saved = saveReceived(p, name, body);
                if (saved == null) {
                    sendJson(out, 500, "{\"error\":\"save failed\"}");
                } else {
                    ShelfStore.upsertBook(saved.getAbsolutePath(), title, saved.getName(),
                            saved.length(), saved.lastModified(), offset, chars, lastRead);
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("saved", saved.getAbsolutePath());
                    o.put("size", saved.length());
                    sendJson(out, 200, Json.stringify(o));
                }
            } else {
                sendJson(out, 404, "{\"error\":\"unknown\"}");
            }
        } catch (Throwable ignored) {
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static int parseInt(String s, int def) {
        try { return s == null ? def : Integer.parseInt(s); } catch (Throwable t) { return def; }
    }

    private static long parseLong(String s, long def) {
        try { return s == null ? def : Long.parseLong(s); } catch (Throwable t) { return def; }
    }

    /** 与安卓 handleSync 同语义：合并进度，计算双方缺的书 */
    private static String handleSync(String body, int port) throws Exception {
        Map<String, Object> req = Json.obj(Json.parse(body));
        int merged = 0;
        if (req != null) {
            List<Object> books = Json.arr(req.get("progress"));
            if (books != null) merged = ShelfStore.merge(books);
        }
        Map<String, Object> haveMap = new LinkedHashMap<>();
        Map<String, Boolean> haveTitle = new LinkedHashMap<>();
        List<Object> have = req == null ? null : Json.arr(req.get("have"));
        if (have != null) {
            for (Object hObj : have) {
                Map<String, Object> h = Json.obj(hObj);
                if (h == null) continue;
                String path = Json.str(h, "path", "");
                String title = Json.str(h, "title", "");
                long size = Json.l(h, "size", 0);
                haveMap.put(path, new Object[]{title, size});
                haveTitle.put(title + "|" + size, true);
            }
        }
        List<Object> want = new ArrayList<>();
        List<Object> offer = new ArrayList<>();
        Map<String, Boolean> localTitle = new LinkedHashMap<>();
        for (Book b : ShelfStore.books()) {
            File f = new File(b.path);
            if (!f.isFile()) continue;
            localTitle.put(b.title + "|" + b.size, true);
            boolean peerHas = haveMap.containsKey(b.path) || haveTitle.containsKey(b.title + "|" + b.size);
            if (!peerHas) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("path", b.path);
                o.put("title", b.title);
                o.put("name", b.name);
                o.put("size", b.size);
                o.put("offset", b.offset);
                o.put("chars", b.chars);
                o.put("lastRead", b.lastRead);
                offer.add(o);
            }
        }
        if (have != null) {
            for (Object hObj : have) {
                Map<String, Object> h = Json.obj(hObj);
                if (h == null) continue;
                String path = Json.str(h, "path", "");
                String title = Json.str(h, "title", "");
                long size = Json.l(h, "size", 0);
                if (new File(path).isFile()) continue;
                if (localTitle.containsKey(title + "|" + size)) continue;
                Map<String, Object> w = new LinkedHashMap<>();
                w.put("path", path);
                w.put("title", title);
                w.put("size", size);
                want.add(w);
            }
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("name", deviceName());
        resp.put("port", port);
        resp.put("merged", merged);
        resp.put("progress", ShelfStore.exportBooks());
        resp.put("offer", offer);
        resp.put("want", want);
        return Json.stringify(resp);
    }

    private static File saveReceived(String path, String name, byte[] data) {
        try {
            File target = null;
            if (path != null && path.startsWith("/")
                    && !path.startsWith("/storage/") && !path.startsWith("/sdcard/")) {
                File t = new File(path);
                File parent = t.getParentFile();
                if (parent != null && (parent.isDirectory() || parent.mkdirs())) target = t;
            }
            if (target == null || target.getParentFile() == null || !target.getParentFile().isDirectory()) {
                File dir = new File(Store.booksDir(), "接收");
                if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return null;
                String n = (name == null || name.isEmpty()) ? "book.txt" : name.replaceAll("[\\\\/:*?\"<>|]", "_");
                target = new File(dir, n);
            }
            File tmp = new File(target.getPath() + ".part");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
                fos.getFD().sync();
            }
            if (!tmp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                if (!tmp.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return null;
                }
            }
            return target;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void sendJson(OutputStream out, int code, String json) throws Exception {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : "Error") + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(b);
        out.flush();
    }

    private static void sendFile(OutputStream out, File f) throws Exception {
        long len = f.length();
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: application/octet-stream\r\n"
                + "Content-Length: " + len + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
        out.flush();
    }

    // ---------------- 客户端：发现 + 同步 ----------------

    /** 后台线程调用：UDP 广播发现同一局域网里已开启共享的设备 */
    static List<Device> discover(int timeoutMs) {
        Map<String, Device> found = new LinkedHashMap<>();
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setBroadcast(true);
            sock.setSoTimeout(300);
            byte[] data = MAGIC.getBytes(StandardCharsets.UTF_8);
            List<InetAddress> targets = new ArrayList<>();
            try { targets.add(InetAddress.getByName("255.255.255.255")); } catch (Throwable ignored) {}
            try {
                Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
                while (nis != null && nis.hasMoreElements()) {
                    NetworkInterface ni = nis.nextElement();
                    if (ni.isLoopback() || !ni.isUp()) continue;
                    for (java.net.InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        InetAddress b = ia.getBroadcast();
                        if (b != null && !targets.contains(b)) targets.add(b);
                    }
                }
            } catch (Throwable ignored) {}
            for (InetAddress t : targets) {
                try {
                    sock.send(new DatagramPacket(data, data.length, t, DISCOVERY_PORT));
                } catch (Throwable ignored) {}
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[1024];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(p);
                } catch (SocketTimeoutException te) {
                    continue;
                } catch (Throwable t) {
                    break;
                }
                try {
                    String s = new String(p.getData(), p.getOffset(), p.getLength(), StandardCharsets.UTF_8);
                    Map<String, Object> o = Json.obj(Json.parse(s));
                    String ip = p.getAddress().getHostAddress();
                    if (ip.equals(localIp())) continue;
                    String name = Json.str(o, "name", "Desktop");
                    int port = Json.i(o, "port", HTTP_PORT);
                    int books = Json.i(o, "books", 0);
                    found.put(ip + ":" + port, new Device(ip, name, port, books));
                    deadline = Math.min(deadline, System.currentTimeMillis() + 600);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (sock != null) sock.close(); } catch (Throwable ignored) {}
        }
        return new ArrayList<>(found.values());
    }

    /** 后台线程调用：与指定设备双向同步（进度合并 + 缺失书籍互传） */
    static SyncResult syncWith(Device dev) {
        try {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("name", deviceName());
            req.put("port", httpPort);
            req.put("progress", ShelfStore.exportBooks());
            List<Object> have = new ArrayList<>();
            for (Book b : ShelfStore.books()) {
                File f = new File(b.path);
                if (!f.isFile()) continue;
                Map<String, Object> h = new LinkedHashMap<>();
                h.put("path", b.path);
                h.put("title", b.title);
                h.put("size", b.size);
                have.add(h);
            }
            req.put("have", have);

            String respStr = httpPost("http://" + dev.ip + ":" + dev.port + "/sync",
                    Json.stringify(req).getBytes(StandardCharsets.UTF_8));
            if (respStr == null) return new SyncResult(false, "连接失败：请确认同一 Wi-Fi / 对方已开启共享");
            Map<String, Object> resp = Json.obj(Json.parse(respStr));
            int merged = 0;
            if (resp != null) {
                List<Object> peerProgress = Json.arr(resp.get("progress"));
                if (peerProgress != null) merged = ShelfStore.merge(peerProgress);

                int pulled = 0;
                List<Object> offer = Json.arr(resp.get("offer"));
                if (offer != null) {
                    for (Object oObj : offer) {
                        Map<String, Object> o = Json.obj(oObj);
                        if (o == null) continue;
                        String path = Json.str(o, "path", "");
                        String title = Json.str(o, "title", "");
                        String name = Json.str(o, "name", "");
                        long size = Json.l(o, "size", 0);
                        int offset = Json.i(o, "offset", 0);
                        int chars = Json.i(o, "chars", 0);
                        long lastRead = Json.l(o, "lastRead", 0);
                        File dst = new File(path);
                        if (dst.isFile() && dst.length() == size) continue;
                        byte[] data = httpGetBytes("http://" + dev.ip + ":" + dev.port
                                + "/book?path=" + URLEncoder.encode(path, "UTF-8"));
                        if (data == null) continue;
                        File saved = saveReceived(path, name, data);
                        if (saved != null) {
                            ShelfStore.upsertBook(saved.getAbsolutePath(), title, saved.getName(),
                                    saved.length(), saved.lastModified(), offset, chars, lastRead);
                            pulled++;
                        }
                    }
                }

                int pushed = 0;
                List<Object> want = Json.arr(resp.get("want"));
                if (want != null) {
                    for (Object oObj : want) {
                        Map<String, Object> o = Json.obj(oObj);
                        if (o == null) continue;
                        String path = Json.str(o, "path", "");
                        String title = Json.str(o, "title", "");
                        long size = Json.l(o, "size", 0);
                        Book b = ShelfStore.find(path);
                        if (b == null) {
                            for (Book x : ShelfStore.books()) {
                                if (x.title.equals(title) && x.size == size) { b = x; break; }
                            }
                        }
                        if (b == null) continue;
                        File f = new File(b.path);
                        if (!f.isFile()) continue;
                        byte[] data = readFileBytes(f);
                        if (data == null) continue;
                        String url = "http://" + dev.ip + ":" + dev.port + "/book?path="
                                + URLEncoder.encode(b.path, "UTF-8")
                                + "&name=" + URLEncoder.encode(b.name == null ? f.getName() : b.name, "UTF-8")
                                + "&title=" + URLEncoder.encode(b.title == null ? "" : b.title, "UTF-8")
                                + "&offset=" + b.offset + "&chars=" + b.chars + "&lastRead=" + b.lastRead;
                        if (httpPost(url, data) != null) pushed++;
                    }
                }
                String msg = "同步完成：进度合并 " + merged + " 项，拉取书籍 " + pulled + " 本，推送书籍 " + pushed + " 本";
                SyncStore.export();
                return new SyncResult(true, msg);
            }
            return new SyncResult(false, "同步失败：响应为空");
        } catch (Throwable t) {
            String m = t.getMessage();
            return new SyncResult(false, "同步失败：" + t.getClass().getSimpleName() + (m == null ? "" : "：" + m));
        }
    }

    private static byte[] readFileBytes(File f) {
        try {
            long len = f.length();
            if (len > 256L * 1024 * 1024) return null;
            byte[] data = new byte[(int) len];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0, r;
                while (off < data.length && (r = in.read(data, off, data.length - off)) > 0) off += r;
                if (off < data.length) {
                    byte[] d2 = new byte[off];
                    System.arraycopy(data, 0, d2, 0, off);
                    return d2;
                }
                return data;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static String httpPost(String url, byte[] body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(120000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/octet-stream");
        conn.setFixedLengthStreamingMode(body.length);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(body);
            out.flush();
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = in == null ? null : new String(readAll(in), StandardCharsets.UTF_8);
        conn.disconnect();
        if (code != 200) throw new IOException("HTTP " + code + (text == null ? "" : " " + text));
        return text;
    }

    private static byte[] httpGetBytes(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(120000);
        conn.setRequestMethod("GET");
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            return null;
        }
        try (InputStream in = conn.getInputStream()) {
            return readAll(in);
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        return bos.toByteArray();
    }
}
