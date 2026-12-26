package dev.zht.einkreader;

import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.TreeMap;

/** 书架主窗口（终端风深色）：分组列表 + 快捷键 + 浮层 */
final class MainFrame extends JFrame implements Overlay.Host {
    private static final String[] SORT_NAMES = {"最近阅读", "标题", "大小", "文件时间"};

    private final TerminalList<Book> list = new TerminalList<>();
    private final Overlay overlay = new Overlay();
    private final HeaderPanel header = new HeaderPanel();
    private final FooterPanel footer = new FooterPanel();
    private final JPanel filterRow = new JPanel(new BorderLayout(6, 0));
    private final JTextField filterField = Ui.field("输入关键词过滤", 20);

    private JPanel rootPanel;
    private boolean scanning;
    private boolean manageMode;
    private boolean groupMode;
    private String curGroup = "";
    private String filter = "";
    private boolean filterVisible;
    private long lastToastTime;
    private String toastText = "";
    private Color toastColor = Theme.FG_DIM;
    private final JLabel syncBadge = new JLabel();
    private Ui.Btn sortBtn;

    MainFrame() {
        super("墨水阅读 · 终端");
        Store.init();
        ShelfStore.init();
        int merged = SyncStore.importFromFile();
        AppIcon.apply(this);
        buildUi();
        render();
        if (merged > 0) toast("已从 progress.json 合并 " + merged + " 本进度", Theme.GREEN);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
    }

    private void shutdown() {
        ShelfStore.init();
        SyncStore.export();
        LanSync.stop();
        dispose();
        System.exit(0);
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setBackground(Theme.BG);
        setMinimumSize(new Dimension(720, 480));
        setSize(1040, 720);
        setLocationRelativeTo(null);

        JLayeredPane layers = new JLayeredPane();
        Ui.bg(layers, "bg");
        layers.setOpaque(true);

        rootPanel = new JPanel(new BorderLayout());
        Ui.bg(rootPanel, "bg");
        rootPanel.add(header, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout());
        Ui.bg(center, "bg");

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        Ui.bg(actions, "panel");
        actions.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER));
        actions.add(Ui.accentBtn("扫描书库", new Runnable() { @Override public void run() { startScan(); } }));
        sortBtn = Ui.btn("排序：" + SORT_NAMES[Store.shelfSort()], new Runnable() {
            @Override public void run() { cycleSort(); }
        });
        actions.add(sortBtn);
        actions.add(Ui.btn("管理", new Runnable() { @Override public void run() { toggleManage(); } }));
        actions.add(Ui.btn("过滤", new Runnable() { @Override public void run() { openFilter(); } }));
        actions.add(Ui.btn("同步", new Runnable() { @Override public void run() { showSyncOverlay(); } }));
        actions.add(Ui.btn("书库目录", new Runnable() { @Override public void run() { promptBooksDir(); } }));
        actions.add(Ui.btn("设置", new Runnable() { @Override public void run() { showSettings(); } }));
        syncBadge.setFont(Theme.ui(13));
        Ui.fg(syncBadge, "green");
        actions.add(Box.createHorizontalStrut(8));
        actions.add(syncBadge);
        center.add(actions, BorderLayout.NORTH);

        Ui.bg(filterRow, "bg");
        filterRow.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        filterField.setFont(Theme.ui(14));
        filterField.addKeyListener(new KeyAdapter() {
            @Override public void keyReleased(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    closeFilter();
                } else if (e.getKeyCode() != KeyEvent.VK_ENTER) {
                    filter = filterField.getText().trim();
                    refreshList();
                }
            }
            @Override public void keyPressed(KeyEvent e) {
                int c = e.getKeyCode();
                if (c == KeyEvent.VK_DOWN || c == KeyEvent.VK_UP || c == KeyEvent.VK_ENTER) {
                    if (c == KeyEvent.VK_ENTER) {
                        int idx = list.selectedIndex();
                        if (idx >= 0) list.activate(idx);
                    } else {
                        list.move(c == KeyEvent.VK_DOWN ? 1 : -1);
                    }
                    e.consume();
                }
            }
        });
        filterRow.add(filterField, BorderLayout.CENTER);
        JPanel filterBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        Ui.bg(filterBtns, "bg");
        filterBtns.add(Ui.btn("清除", new Runnable() { @Override public void run() { closeFilter(); } }));
        filterRow.add(filterBtns, BorderLayout.EAST);
        filterRow.setVisible(false);
        center.add(filterRow, BorderLayout.SOUTH);

        list.setListener(new TerminalList.Listener<Book>() {
            @Override public void onSelect(TerminalList.Row<Book> row, int index) { }
            @Override public void onActivate(TerminalList.Row<Book> row, int index) {
                if (row.data != null) openBook(row.data);
                else if (row.text != null && row.text.startsWith("分组：")) {
                    // 进入分组行的 action 已处理；此处兜底
                }
            }
            @Override public boolean onKey(int keyCode) { return false; }
        });

        JPanel listWrap = Ui.pad(0, 0, 0, 0);
        listWrap.add(Ui.scroll(list), BorderLayout.CENTER);
        listWrap.setPreferredSize(new Dimension(100, 300));
        center.add(listWrap, BorderLayout.CENTER);
        rootPanel.add(center, BorderLayout.CENTER);
        rootPanel.add(footer, BorderLayout.SOUTH);

        layers.add(rootPanel, JLayeredPane.DEFAULT_LAYER);
        layers.add(overlay, JLayeredPane.PALETTE_LAYER);
        overlay.setHost(this);
        setContentPane(layers);

        // 监听尺寸变化：让浮层铺满
        layers.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                layoutLayers();
            }
        });
        SwingUtilities.invokeLater(this::layoutLayers);

        list.setFocusable(true);
        list.requestFocusInWindow();

        // 全局快捷键
        InputMap im = layers.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = layers.getActionMap();
        bind(im, am, KeyEvent.VK_S, "scan", this::startScan);
        bind(im, am, KeyEvent.VK_O, "sort", this::cycleSort);
        bind(im, am, KeyEvent.VK_M, "manage", this::toggleManage);
        bind(im, am, KeyEvent.VK_Y, "sync", this::showSyncOverlay);
        bind(im, am, KeyEvent.VK_C, "settings", this::showSettings);
        bind(im, am, KeyEvent.VK_G, "group", this::promptGroupForSelected);
        bind(im, am, KeyEvent.VK_X, "rename", this::promptRenameForSelected);
        bind(im, am, KeyEvent.VK_D, "delete", this::deleteSelected);
        bind(im, am, KeyEvent.VK_B, "bookdir", this::promptBooksDir);
        bind(im, am, KeyEvent.VK_SLASH, "filter", this::openFilter);
        bind(im, am, KeyEvent.VK_ESCAPE, "esc", this::onEscape);
        bind(im, am, KeyEvent.VK_Q, "quit", this::shutdown);
    }

    private interface Act { void run(); }

    private boolean typing() {
        java.awt.Component fo = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return fo instanceof javax.swing.text.JTextComponent;
    }

    private void bind(InputMap im, ActionMap am, int key, String name, Act a) {
        im.put(KeyStroke.getKeyStroke(key, 0), name);
        am.put(name, new javax.swing.AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (overlay.isActive() && key != KeyEvent.VK_ESCAPE) return;
                if (typing() && key != KeyEvent.VK_ESCAPE) return;
                if (key == KeyEvent.VK_ESCAPE && overlay.isActive()) { overlay.close(); return; }
                a.run();
            }
        });
    }

    private void layoutLayers() {
        JLayeredPane layers = (JLayeredPane) getContentPane();
        int w = layers.getWidth(), h = layers.getHeight();
        if (w <= 0 || h <= 0) return;
        rootPanel.setBounds(0, 0, w, h);
        overlay.setBounds(0, 0, w, h);
        layers.revalidate();
    }

    @Override public void overlayClosed() {
        list.requestFocusInWindow();
    }

    // ---------------- 渲染 ----------------

    private void render() {
        renderHeader();
        refreshList();
        updateFooter();
        header.repaint();
        footer.repaint();
    }

    private void renderHeader() {
        if (sortBtn != null) {
            sortBtn.setText("排序：" + SORT_NAMES[Store.shelfSort()]);
            sortBtn.repaint();
        }
        String right = "单击打开 · 右键书籍可分组 / 重命名 / 移除";
        header.title = "墨水阅读 / 书架";
        header.right = right;
        if (LanSync.isRunning()) {
            syncBadge.setText("● 共享中 " + LanSync.localIp() + ":" + LanSync.activePort());
            syncBadge.setForeground(Theme.GREEN);
        } else {
            syncBadge.setText("○ 未共享");
            syncBadge.setForeground(Theme.FG_DIM);
        }
    }

    private void updateFooter() {
        List<Book> all = ShelfStore.books();
        StringBuilder sb = new StringBuilder();
        sb.append("共 ").append(all.size()).append(" 本");
        if (scanning) sb.append(" · 扫描中…");
        if (manageMode) sb.append(" · 管理：右键书籍可分组 / 重命名 / 移除");
        if (groupMode) sb.append(" · 分组：").append(curGroup);
        if (!filter.isEmpty()) sb.append(" · 过滤：").append(filter);
        sb.append(" · 书库：").append(Store.booksDir().getAbsolutePath());
        footer.left = sb.toString();
        footer.right = "双击打开 · 右键菜单";
        if (!toastText.isEmpty() && System.currentTimeMillis() - lastToastTime < 5000) {
            footer.hint = toastText;
            footer.hintColor = toastColor;
        } else {
            footer.hint = "鼠标：单击选中 · 双击或 Enter 打开 · 右键书籍修改分组 / 改名 / 移除";
            footer.hintColor = Theme.FG_DIM;
        }
    }

    private void refreshList() {
        List<Book> all = ShelfStore.books();
        if (!filter.isEmpty()) {
            String q = filter.toLowerCase(Locale.ROOT);
            List<Book> filtered = new ArrayList<>();
            for (Book b : all) {
                if ((b.title != null && b.title.toLowerCase(Locale.ROOT).contains(q))
                        || (b.name != null && b.name.toLowerCase(Locale.ROOT).contains(q))) filtered.add(b);
            }
            all = filtered;
        }
        sortBooks(all);

        List<TerminalList.Row<Book>> rows = new ArrayList<>();

        // 分组视图：只显示当前分组
        if (groupMode && !curGroup.isEmpty()) {
            List<Book> sub = new ArrayList<>();
            for (Book b : all) {
                if (curGroup.equals(b.group == null ? "" : b.group.trim())) sub.add(b);
            }
            if (!sub.isEmpty()) {
                TerminalList.Row<Book> h = new TerminalList.Row<Book>();
                h.header = true;
                h.text = "分组：" + curGroup + "  ·  " + sub.size() + " 本";
                h.right = "点击返回"
;
                rows.add(h);
                for (Book b : sub) rows.add(bookRow(b));
                list.setRows(rows);
                list.select(1, false);
                return;
            }
            groupMode = false;
            curGroup = "";
        }

        if (all.isEmpty()) {
            TerminalList.Row<Book> r = new TerminalList.Row<Book>();
            r.selectable(false);
            r.dim(true);
            r.text = scanning ? "正在扫描书库目录…" : "书库为空：把 TXT / EPUB 放入 " + Store.booksDir().getAbsolutePath() + "，然后点击工具栏「扫描书库」";
            rows.add(r);
        } else {
            Map<String, List<Book>> groups = groupByUser(all);
            for (Map.Entry<String, List<Book>> e : groups.entrySet()) {
                final String gname = e.getKey();
                List<Book> bs = e.getValue();
                TerminalList.Row<Book> h = new TerminalList.Row<Book>();
                h.header = true;
                h.text = gname + "  ·  " + bs.size() + " 本";
                h.right = "点击进入";
                h.action = new Runnable() {
                    @Override public void run() {
                        groupMode = true;
                        curGroup = gname;
                        render();
                    }
                };
                rows.add(h);
                int limit = (manageMode || !filter.isEmpty()) ? bs.size() : Math.min(2, bs.size());
                for (int i = 0; i < limit; i++) rows.add(bookRow(bs.get(i)));
                int rest = bs.size() - limit;
                if (rest > 0) {
                    TerminalList.Row<Book> more = new TerminalList.Row<Book>();
                    more.text = "… 还有 " + rest + " 本，点击展开全部";
                    more.dim = true;
                    more.action = new Runnable() {
                        @Override public void run() {
                            groupMode = true;
                            curGroup = gname;
                            render();
                        }
                    };
                    rows.add(more);
                }
            }
        }
        list.setRows(rows);
        list.select(list.selectedIndex() >= 0 ? list.selectedIndex() : 0, false);
        list.revalidate();
        list.repaint();
    }

    private TerminalList.Row<Book> bookRow(final Book b) {
        TerminalList.Row<Book> r = new TerminalList.Row<Book>();
        r.data = b;
        File f = new File(b.path);
        String pct = Chrome.pct(b);
        String fmt = b.path.toLowerCase(Locale.ROOT).endsWith(".epub") ? "EPUB" : "TXT";
        String sub = fmt + " · " + Chrome.size(b.size) + " · " + b.path;
        if (!f.isFile()) sub += " · 文件不存在";
        r.text = b.title;
        r.sub = sub;
        r.right = pct;
        r.action = new Runnable() {
            @Override public void run() { openBook(b); }
        };
        r.popup = new java.util.function.Supplier<javax.swing.JPopupMenu>() {
            @Override public javax.swing.JPopupMenu get() {
                javax.swing.JPopupMenu pm = new javax.swing.JPopupMenu();
                pm.add(mi("打开", new Runnable() { @Override public void run() { openBook(b); } }));
                pm.addSeparator();
                pm.add(mi("设置分组…", new Runnable() { @Override public void run() { pickGroupFor(b); } }));
                pm.add(mi("重命名标题…", new Runnable() { @Override public void run() { renameBook(b); } }));
                pm.addSeparator();
                pm.add(mi("从书架移除（不删文件）", new Runnable() { @Override public void run() { confirmRemove(b); } }));
                return pm;
            }
        };
        return r;
    }

    private static javax.swing.JMenuItem mi(String text, final Runnable a) {
        javax.swing.JMenuItem it = new javax.swing.JMenuItem(text);
        it.setFont(Theme.ui(14));
        it.addActionListener(e -> a.run());
        return it;
    }

    private void sortBooks(List<Book> bs) {
        final Collator col = Collator.getInstance(Locale.CHINA);
        final int mode = Store.shelfSort();
        Collections.sort(bs, new Comparator<Book>() {
            @Override public int compare(Book a, Book b) {
                int c;
                switch (mode) {
                    case 1: c = col.compare(safe(a.title), safe(b.title)); break;
                    case 2: c = Long.compare(b.size, a.size); break;
                    case 3: c = Long.compare(b.mtime, a.mtime); break;
                    default: c = Long.compare(b.lastRead, a.lastRead); break;
                }
                if (c != 0) return c;
                c = col.compare(safe(a.title), safe(b.title));
                if (c != 0) return c;
                return safe(a.path).compareTo(safe(b.path));
            }
        });
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private Map<String, List<Book>> groupByUser(List<Book> all) {
        Map<String, List<Book>> out = new LinkedHashMap<>();
        final Collator col = Collator.getInstance(Locale.CHINA);
        Map<String, List<Book>> m = new TreeMap<>(new Comparator<String>() {
            @Override public int compare(String a, String b) {
                int c = col.compare(a, b);
                return c != 0 ? c : a.compareTo(b);
            }
        });
        List<Book> un = new ArrayList<>();
        for (Book b : all) {
            String k = b.group == null ? "" : b.group.trim();
            if (k.isEmpty()) { un.add(b); continue; }
            List<Book> l = m.get(k);
            if (l == null) { l = new ArrayList<>(); m.put(k, l); }
            l.add(b);
        }
        out.putAll(m);
        if (!un.isEmpty()) out.put("（未分组）", un);
        return out;
    }

    // ---------------- 操作 ----------------

    private void openBook(Book b) {
        File f = new File(b.path);
        if (!f.isFile()) {
            toast("文件不存在：" + b.path, Theme.RED);
            return;
        }
        SyncStore.export();
        ReaderFrame rf = new ReaderFrame(b.path, new Runnable() { @Override public void run() { onReaderClosed(); } });
        rf.setVisible(true);
        this.setVisible(false);
    }

    void onReaderClosed() {
        int merged = SyncStore.importFromFile();
        render();
        setVisible(true);
        toFront();
        list.requestFocusInWindow();
    }

    private void startScan() {
        if (scanning) return;
        scanning = true;
        updateFooter();
        footer.repaint();
        final File dir = Store.booksDir();
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Book> found = BookScanner.scan(dir);
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() {
                        ShelfStore.mergeScanned(found);
                        scanning = false;
                        toast("扫描完成：发现 " + found.size() + " 个文件，书架共 " + ShelfStore.count() + " 本", Theme.GREEN);
                        render();
                    }
                });
            }
        }, "scan").start();
    }

    private void cycleSort() {
        Store.setShelfSort((Store.shelfSort() + 1) % SORT_NAMES.length);
        render();
        toast("排序：" + SORT_NAMES[Store.shelfSort()], Theme.ACCENT);
    }

    private void toggleManage() {
        manageMode = !manageMode;
        if (manageMode) { groupMode = false; curGroup = ""; }
        render();
    }

    private void promptGroupForSelected() {
        TerminalList.Row<Book> r = list.selectedRow();
        if (r == null || r.data == null) {
            toast("请先选中一本书", Theme.YELLOW);
            return;
        }
        pickGroupFor(r.data);
    }

    private void pickGroupFor(final Book b) {
        final List<String> groups = ShelfStore.groupNames();
        List<TerminalList.Row<String>> rows = new ArrayList<>();
        TerminalList.Row<String> h = new TerminalList.Row<>();
        h.header = true;
        h.text = "分组：" + b.title + "（当前：" + (b.group == null || b.group.isEmpty() ? "未分组" : b.group) + "）";
        rows.add(h);
        for (final String g : groups) {
            TerminalList.Row<String> gr = new TerminalList.Row<>();
            gr.text = g;
            gr.action = new Runnable() {
                @Override public void run() {
                    ShelfStore.setGroup(b.path, g);
                    overlay.close();
                    render();
                    toast("已分组到「" + g + "」", Theme.GREEN);
                }
            };
            rows.add(gr);
        }
        TerminalList.Row<String> un = new TerminalList.Row<>();
        un.text = "（取消分组）";
        un.action = new Runnable() {
            @Override public void run() {
                ShelfStore.setGroup(b.path, "");
                overlay.close();
                render();
                toast("已取消分组", Theme.GREEN);
            }
        };
        rows.add(un);
        TerminalList.Row<String> nw = new TerminalList.Row<>();
        nw.text = "＋ 新建分组…";
        nw.action = new Runnable() {
            @Override public void run() {
                SettingsPanel.promptText(overlay, "新建分组", "输入分组名（中文拼音序显示）", "", "确定", new java.util.function.Consumer<String>() {
                    @Override public void accept(String name) {
                        if (name == null || name.isEmpty()) { toast("分组名不能为空", Theme.YELLOW); return; }
                        ShelfStore.setGroup(b.path, name);
                        render();
                        toast("已分组到「" + name + "」", Theme.GREEN);
                    }
                });
            }
        };
        rows.add(nw);
        final TerminalList<String> picker = new TerminalList<>();
        picker.setShowIndex(false);
        picker.setSingleClick(true);
        picker.setListener(new TerminalList.Listener<String>() {
            @Override public void onSelect(TerminalList.Row<String> row, int index) { }
            @Override public void onActivate(TerminalList.Row<String> row, int index) { }
            @Override public boolean onKey(int keyCode) { return false; }
        });
        picker.setRows(rows);
        picker.select(1, false);
        picker.setFocusable(true);
        overlay.show("设置分组", "点击选择分组 · Esc 关闭", picker, null);
        SwingUtilities.invokeLater(picker::requestFocusInWindow);
    }

    private void promptRenameForSelected() {
        TerminalList.Row<Book> r = list.selectedRow();
        if (r == null || r.data == null) {
            toast("请先选中一本书", Theme.YELLOW);
            return;
        }
        renameBook(r.data);
    }

    private void renameBook(final Book b) {
        SettingsPanel.promptText(overlay, "重命名标题", "当前标题：" + b.title, b.title, "保存", new java.util.function.Consumer<String>() {
            @Override public void accept(String name) {
                if (name == null || name.isEmpty()) return;
                ShelfStore.rename(b.path, name);
                render();
                toast("已重命名为「" + name + "」", Theme.GREEN);
            }
        });
    }

    private void deleteSelected() {
        TerminalList.Row<Book> r = list.selectedRow();
        if (r == null || r.data == null) {
            toast("请先选中一本书", Theme.YELLOW);
            return;
        }
        confirmRemove(r.data);
    }

    private void confirmRemove(final Book b) {
        SettingsPanel.promptText(overlay, "从书架移除", "确认移除《" + b.title + "》（不会删除文件）", "", "确认移除", new java.util.function.Consumer<String>() {
            @Override public void accept(String v) {
                if (v == null) return;
                ShelfStore.remove(b.path);
                render();
                toast("已从书架移除「" + b.title + "」", Theme.GREEN);
            }
        });
    }

    private void promptBooksDir() {
        SettingsPanel.promptText(overlay, "书库目录", "默认 ~/Books，修改后需重新扫描", Store.booksDir().getAbsolutePath(), "保存", new java.util.function.Consumer<String>() {
            @Override public void accept(String dir) {
                if (dir == null || dir.isEmpty()) return;
                Store.setBooksDir(dir);
                render();
                toast("书库目录已改为 " + dir, Theme.GREEN);
            }
        });
    }

    private void openFilter() {
        filterVisible = true;
        filterRow.setVisible(true);
        filterField.requestFocusInWindow();
    }

    private void closeFilter() {
        filterVisible = false;
        filterField.setText("");
        filter = "";
        filterRow.setVisible(false);
        render();
        list.requestFocusInWindow();
    }

    private void onEscape() {
        if (filterVisible) { closeFilter(); return; }
        if (groupMode) {
            groupMode = false;
            curGroup = "";
            render();
            return;
        }
        if (manageMode) {
            manageMode = false;
            render();
        }
    }

    private void showSettings() {
        SyncStore.export();
        overlay.show("设置", "改动即时保存并生效 · Esc 关闭", SettingsPanel.buildSettings(new SettingsPanel.Callback() {
            @Override public void changed() { render(); }
            @Override public void themeChanged() { render(); }
            @Override public void refreshShelf() { render(); }
        }, overlay), null);
    }

    private void showSyncOverlay() {
        JPanel p = new JPanel(new BorderLayout());
        Ui.bg(p, "bg");
        p.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        JLabel help = new JLabel("<html>局域网同步与安卓端同协议：UDP 45871 发现 + HTTP 45872。<br>"
                + "同一 Wi-Fi 下，一端「开启共享」，另一端「发现设备并同步」即可双向合并进度并互传缺失 TXT/EPUB。<br>"
                + "也支持用 Syncthing / 网盘同步整个书库目录（含 progress.json）。</html>");
        help.setFont(Theme.ui(13));
        Ui.fg(help, "dim");
        p.add(help, BorderLayout.NORTH);
        p.add(SyncControls.create(new SyncControls.Host() {
            @Override public void refreshShelf() { render(); }
            @Override public void showOverlay(String title, String hint, JComponent content, Runnable onClose) {
                overlay.show(title, hint, content, onClose);
            }
        }), BorderLayout.CENTER);
        overlay.show("同步", "局域网同步 / progress.json", p, null);
    }

    private void toast(String text, Color color) {
        toastText = text;
        toastColor = color;
        lastToastTime = System.currentTimeMillis();
        if (footer != null) {
            updateFooter();
            footer.repaint();
        }
    }

    // ---------------- 自绘组件 ----------------

    private final class HeaderPanel extends JComponent {
        String title = "";
        String right = "";

        HeaderPanel() {
            setPreferredSize(new Dimension(100, 36));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Chrome.header(g2, getWidth(), title, right);
            g2.dispose();
        }
    }

    private final class FooterPanel extends JComponent {
        String left = "";
        String right = "";
        String hint = "";
        Color hintColor = Theme.FG_DIM;

        FooterPanel() {
            setPreferredSize(new Dimension(100, 62));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.setColor(Theme.PANEL);
            g2.fillRect(0, 0, w, h);
            g2.setColor(Theme.BORDER);
            g2.drawLine(0, 0, w, 0);
            g2.setFont(Theme.ui(13));
            java.awt.FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Theme.FG_DIM);
            g2.drawString(Chrome.ellipsize(left == null ? "" : left, fm, w - 40), 12, 4 + fm.getAscent());
            if (right != null && !right.isEmpty()) {
                int tw = fm.stringWidth(right);
                g2.setColor(Theme.ACCENT);
                g2.drawString(right, w - tw - 12, 4 + fm.getAscent());
            }
            g2.setColor(hintColor);
            g2.drawString(Chrome.ellipsize(hint == null ? "" : hint, fm, w - 24), 12, 4 + fm.getHeight() + 5 + fm.getAscent());
            g2.dispose();
        }
    }
}
