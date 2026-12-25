package dev.zht.einkreader;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class CoreTest {
    public static void main(String[] a) throws Exception {
        // 用临时 HOME 避免污染真实配置
        String tmp = "/tmp/dtest/home";
        new File(tmp).deleteOnExit();
        System.setProperty("user.home", tmp);
        new File(tmp + "/Books").mkdirs();
        Store.init();
        ShelfStore.init();

        // 1) 写两本测试书
        File b1 = new File(tmp + "/Books/测试小说.txt");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(b1), StandardCharsets.UTF_8)) {
            w.write("第一章 开端\n" + "天地玄黄，宇宙洪荒。\n".repeat(200) + "第二章 继续\n" + "日月盈昃，辰宿列张。\n".repeat(200));
        }
        File b2 = new File(tmp + "/Books/第二本.txt");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(b2), StandardCharsets.UTF_8)) {
            w.write("正文内容".repeat(500));
        }
        java.util.List<Book> found = BookScanner.scan(new File(tmp + "/Books"));
        System.out.println("scan found=" + found.size());
        ShelfStore.mergeScanned(found);
        System.out.println("shelf count=" + ShelfStore.count());

        // 2) 章节切分 + 分页
        String txt = TextLoader.load(b1);
        java.util.List<ChapterSplitter.Chapter> chs = ChapterSplitter.split(txt);
        System.out.println("chapters=" + chs.size() + " first=" + chs.get(0).title);
        java.awt.Font font = new java.awt.Font("WenQuanYi Micro Hei Mono", java.awt.Font.PLAIN, 22);
        Paginator.PageLayout pl = Paginator.build(txt.substring(chs.get(0).start, chs.get(0).end), font, 700, 500, true, 1.5f);
        System.out.println("pages=" + pl.pageCount + " lines=" + pl.lines.size() + " lineH=" + pl.lineHeight);
        int off = 500;
        int pg = Paginator.pageForOffset(pl, off);
        int sOff = Paginator.startOffsetOfPage(pl, pg);
        System.out.println("offset " + off + " -> page " + pg + " startOffset " + sOff + " (<= " + off + ")");
        if (sOff > off) throw new RuntimeException("分页映射错误");

        // 3) 进度 + 分组 + 书签 + 导出
        ShelfStore.updateProgress(b1.getAbsolutePath(), 1234, txt.length(), System.currentTimeMillis());
        ShelfStore.setGroup(b1.getAbsolutePath(), "玄幻");
        ShelfStore.addBookmark(b1.getAbsolutePath(), 777);
        int exp = SyncStore.export();
        System.out.println("export=" + exp);
        String pj = new String(java.nio.file.Files.readAllBytes(SyncStore.file().toPath()), StandardCharsets.UTF_8);
        System.out.println("progress.json:\n" + pj.substring(0, Math.min(700, pj.length())));
        if (!pj.contains("\"schema\":1") || !pj.contains("\"offset\":1234") || !pj.contains("\"group\":\"玄幻\"") || !pj.contains("\"bookmarks\":[777]"))
            throw new RuntimeException("progress.json 字段不对");
        if (!pj.contains("\"chars\":" + txt.length())) throw new RuntimeException("chars 不对");

        // 4) 合并远端进度（lastRead 更新胜出 + 书签并集）
        String remote = "{\"schema\":1,\"books\":[{\"path\":\"/other/device/测试小说.txt\",\"title\":\"测试小说\",\"name\":\"测试小说.txt\",\"size\":" + b1.length()
                + ",\"mtime\":0,\"offset\":2000,\"chars\":" + txt.length() + ",\"lastRead\":" + (System.currentTimeMillis() + 5000)
                + ",\"group\":\"\",\"bookmarks\":[888]}]}";
        Object root = Json.parse(remote);
        int merged = ShelfStore.merge(Json.arr(Json.obj(root).get("books")));
        Book b1now = ShelfStore.find(b1.getAbsolutePath());
        System.out.println("merged=" + merged + " offset=" + b1now.offset + " bookmarks=" + b1now.bookmarks);
        if (b1now.offset != 2000 || !b1now.bookmarks.contains(777) || !b1now.bookmarks.contains(888))
            throw new RuntimeException("合并结果不对");

        // 5) LanSync 服务端 HTTP 测试（本机回环，不涉及 UI）
        String addr = LanSync.start();
        System.out.println("lan started: " + addr);
        if (addr == null) throw new RuntimeException("启动共享失败");
        int port = LanSync.activePort();
        String ping = http("GET", "http://127.0.0.1:" + port + "/ping", null);
        System.out.println("ping -> " + ping);
        String prog = http("GET", "http://127.0.0.1:" + port + "/progress", null);
        System.out.println("GET /progress len=" + prog.length());
        if (!prog.contains("\"books\"")) throw new RuntimeException("progress 响应不对");
        String syncResp = http("POST", "http://127.0.0.1:" + port + "/sync",
                ("{\"name\":\"android\",\"progress\":{\"books\":[]},\"have\":[]}").getBytes(StandardCharsets.UTF_8));
        System.out.println("POST /sync -> " + syncResp.substring(0, Math.min(300, syncResp.length())));
        if (!syncResp.contains("\"offer\"") || !syncResp.contains("\"want\"")) throw new RuntimeException("sync 响应不对");
        LanSync.stop();
        System.out.println("ALL CORE TESTS PASSED");
    }

    static String http(String method, String url, byte[] body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        if (body != null) { c.setDoOutput(true); c.setFixedLengthStreamingMode(body.length); c.getOutputStream().write(body); }
        try (InputStream in = c.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
