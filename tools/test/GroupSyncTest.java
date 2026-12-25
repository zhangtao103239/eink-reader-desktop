package dev.zht.einkreader;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 分组同步（groupAt）逻辑验证，headless 可跑 */
public class GroupSyncTest {
    public static void main(String[] a) throws Exception {
        String tmp = "/tmp/dtest/home_group";
        System.setProperty("user.home", tmp);
        new File(tmp + "/Books").mkdirs();
        Store.init();
        ShelfStore.init();
        File b1 = new File(tmp + "/Books/分组测试书.txt");
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(b1), "UTF-8")) {
            w.write("正文内容。".repeat(100));
        }
        ShelfStore.mergeScanned(BookScanner.scan(new File(tmp + "/Books")));
        String path = b1.getAbsolutePath();

        // 1) 本地设分组 -> groupAt 写入
        ShelfStore.setGroup(path, "玄幻");
        Book b = ShelfStore.find(path);
        long t1 = b.groupAt;
        if (t1 <= 0 || !"玄幻".equals(b.group)) throw new RuntimeException("setGroup 未写 groupAt");

        // 2) 远端更旧的分组改动 -> 不应覆盖本地
        Map<String, Object> remote = bookMap(path, b.title, b.size, "武侠", t1 - 5000, 0, 0);
        ShelfStore.merge(list(remote));
        b = ShelfStore.find(path);
        if (!"玄幻".equals(b.group)) throw new RuntimeException("旧远端分组不应覆盖本地: " + b.group);

        // 3) 远端更新的分组改动 -> 应覆盖本地
        long t2 = System.currentTimeMillis() + 2000;
        remote = bookMap(path, b.title, b.size, "武侠", t2, 0, 0);
        ShelfStore.merge(list(remote));
        b = ShelfStore.find(path);
        if (!"武侠".equals(b.group) || b.groupAt != t2) throw new RuntimeException("新远端分组未生效: " + b.group);

        // 4) 远端更晚清空分组（group="" 且 groupAt 更大）-> 应清空本地分组
        long t3 = t2 + 1000;
        remote = bookMap(path, b.title, b.size, "", t3, 0, 0);
        ShelfStore.merge(list(remote));
        b = ShelfStore.find(path);
        if (!"".equals(b.group) || b.groupAt != t3) throw new RuntimeException("远端清空分组未生效: " + b.group);

        // 5) 旧版对端（无 groupAt=0）远端非空分组 -> 兼容合并（本地 groupAt 未被远端阅读时间超过则不覆盖）
        ShelfStore.setGroup(path, "玄幻");   // 本地 groupAt=now
        long localGroupAt = ShelfStore.find(path).groupAt;
        remote = bookMap(path, b.title, b.size, "科幻", 0, 0, localGroupAt - 1000);
        ShelfStore.merge(list(remote));
        b = ShelfStore.find(path);
        if (!"玄幻".equals(b.group)) throw new RuntimeException("旧版远端不应覆盖本地新分组: " + b.group);
        // 旧版对端阅读时间晚于本地分组改动 -> 采用远端分组
        remote = bookMap(path, b.title, b.size, "科幻", 0, 0, localGroupAt + 1000);
        ShelfStore.merge(list(remote));
        b = ShelfStore.find(path);
        if (!"科幻".equals(b.group)) throw new RuntimeException("旧版远端阅读更新后分组未生效: " + b.group);

        // 6) 导出 progress.json 带 groupAt 字段
        SyncStore.export();
        String pj = new String(java.nio.file.Files.readAllBytes(SyncStore.file().toPath()), "UTF-8");
        if (!pj.contains("\"groupAt\":")) throw new RuntimeException("progress.json 缺少 groupAt");
        if (!pj.contains("\"group\":\"科幻\"")) throw new RuntimeException("progress.json group 字段不对");
        System.out.println("GROUP SYNC TESTS PASSED");
    }

    private static Map<String, Object> bookMap(String path, String title, long size,
                                               String group, long groupAt, int offset, long lastRead) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("path", path);
        o.put("title", title);
        o.put("name", new File(path).getName());
        o.put("size", size);
        o.put("mtime", 0L);
        o.put("offset", offset);
        o.put("chars", 0);
        o.put("lastRead", lastRead);
        o.put("group", group);
        o.put("groupAt", groupAt);
        o.put("bookmarks", new java.util.ArrayList<>());
        return o;
    }

    private static List<Object> list(Object o) {
        java.util.List<Object> l = new java.util.ArrayList<>();
        l.add(o);
        return l;
    }
}
