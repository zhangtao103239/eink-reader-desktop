package dev.zht.einkreader;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class BookTransferTest {
    public static void main(String[] a) throws Exception {
        String tmp = "/tmp/dtest/home4";
        new File(tmp + "/Books").mkdirs();
        System.setProperty("user.home", tmp);
        Store.init();
        ShelfStore.init();
        String addr = LanSync.start();
        int port = LanSync.activePort();
        System.out.println("started " + addr);
        // 模拟安卓端 POST /book 推送一本书
        byte[] content = "第一章 远程传送\n这是从手机上同步过来的书。\n".repeat(30).getBytes(StandardCharsets.UTF_8);
        String path = tmp + "/Books/手机传书.txt";
        String url = "http://127.0.0.1:" + port + "/book?path=" + URLEncoder.encode(path, "UTF-8")
                + "&name=" + URLEncoder.encode("手机传书.txt", "UTF-8")
                + "&title=" + URLEncoder.encode("手机传书", "UTF-8")
                + "&offset=120&chars=" + (content.length - 0) + "&lastRead=" + System.currentTimeMillis();
        // 注意：chars 应为字符数，这里仅测试协议
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true);
        c.setFixedLengthStreamingMode(content.length);
        try (OutputStream o = c.getOutputStream()) { o.write(content); }
        String resp = new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        System.out.println("POST /book -> " + resp);
        c.disconnect();
        if (!new File(path).isFile()) throw new RuntimeException("文件未落盘");
        Book b = ShelfStore.find(path);
        System.out.println("shelf book=" + (b == null ? "null" : b.title + " size=" + b.size + " offset=" + b.offset + " chars=" + b.chars));
        if (b == null || !"手机传书".equals(b.title)) throw new RuntimeException("书架未更新");
        // GET /book 拉回
        HttpURLConnection c2 = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/book?path=" + URLEncoder.encode(path, "UTF-8")).openConnection();
        byte[] got = c2.getInputStream().readAllBytes();
        c2.disconnect();
        System.out.println("GET /book bytes=" + got.length + " same=" + java.util.Arrays.equals(got, content));
        if (!java.util.Arrays.equals(got, content)) throw new RuntimeException("下载内容不一致");
        // GET /book 不存在的文件 -> 404
        HttpURLConnection c3 = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/book?path=/etc/passwd").openConnection();
        System.out.println("GET /etc/passwd -> HTTP " + c3.getResponseCode());
        c3.disconnect();
        if (c3.getResponseCode() != 404) throw new RuntimeException("应拒绝非书籍文件");
        // POST /progress 合并
        String body = "{\"books\":[{\"path\":\"" + path.replace("\\", "\\\\") + "\",\"title\":\"手机传书\",\"name\":\"手机传书.txt\",\"size\":" + content.length
                + ",\"mtime\":0,\"offset\":999,\"chars\":1890,\"lastRead\":" + (System.currentTimeMillis() + 9999) + ",\"group\":\"\",\"bookmarks\":[5]}]}";
        HttpURLConnection c4 = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/progress").openConnection();
        c4.setRequestMethod("POST"); c4.setDoOutput(true); c4.setFixedLengthStreamingMode(body.getBytes(StandardCharsets.UTF_8).length);
        try (OutputStream o = c4.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        System.out.println("POST /progress -> " + new String(c4.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        c4.disconnect();
        Book b2 = ShelfStore.find(path);
        System.out.println("after progress merge: offset=" + b2.offset + " chars=" + b2.chars + " bookmarks=" + b2.bookmarks);
        if (b2.offset != 999 || b2.chars != 1890 || !b2.bookmarks.contains(5)) throw new RuntimeException("进度合并失败");
        // 客户端发现功能（本机作为共享端，应能发现自身但被过滤掉 -> 空）
        // 注：discover 会过滤本机 IP，故期望 0 台
        LanSync.stop();
        System.out.println("BOOK TRANSFER TESTS PASSED");
    }
}
