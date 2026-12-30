package dev.zht.einkreader;

import javax.swing.AbstractAction;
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
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 阅读窗口：自绘阅读页 + 目录/书签/搜索浮层 + 设置 + 快捷键 */
final class ReaderFrame extends JFrame implements PageView.Listener, Overlay.Host {
    private static final int TAB_TOC = 0, TAB_BOOKMARK = 1, TAB_SEARCH = 2;

    private final String path;
    private final Runnable onExit;

    private String text;
    private List<ChapterSplitter.Chapter> chapters = new ArrayList<>();
    private int curChapter = 0;
    private int curPage = 0;
    private Paginator.PageLayout curLayout;
    private int pendingOffset = 0;
    private String bookTitle = "";

    private JLayeredPane layers;
    private PageView pageView;
    private JLabel loading;
    private Overlay overlay;
    private JPanel toolbar;
    private boolean toolbarVisible;
    private boolean loadingShown = true;
    private int panelTab = TAB_TOC;
    private String searchQuery = "";

    // 听书
    private TtsPlayer tts;
    private Ui.Btn ttsToolbarBtn;
    private boolean ttsAutoNext = false;   // 本次听书是否自动续下一章
    private int ttsChapter = -1;           // 当前提交给 TTS 的章号（章末进度不会污染这个值）

    // 页面模型标注（上角标）
    private boolean annotVisible;
    private final Map<Integer, List<ModelAnnotation>> annotCache = new HashMap<>();
    private int annotLoadingChapter = -1;
    private Ui.Btn annotToolbarBtn;

    private final TtsPlayer.Listener ttsListener = new TtsPlayer.Listener() {
        @Override public void onState(int state) {
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() { updateTtsUi(state); }
            });
        }
        @Override public void onProgress(int globalOffset) {
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() { syncPageToOffset(globalOffset); }
            });
        }
        @Override public void onDone() {
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() {
                    if (!ttsAutoNext || !Store.ttsAutoNext()) { updateTtsUi(TtsPlayer.S_IDLE); return; }
                    // 章末进度偏移等于下一章 start，syncPageToOffset 可能已把 curChapter 推到下一章；
                    // 用提交 TTS 时的 ttsChapter 续下一章，否则会跳章/误判末尾而停止。
                    int cur = ttsChapter >= 0 ? ttsChapter : curChapter;
                    int next = cur + 1;
                    if (next < chapters.size()) {
                        ttsChapter = next;
                        openChapter(next, 0);
                        startTts(true);
                    } else {
                        ttsAutoNext = false;
                        ttsChapter = -1;
                        updateTtsUi(TtsPlayer.S_IDLE);
                        flashStatus("全书读完了");
                    }
                }
            });
        }
        @Override public void onError(String msg) {
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() {
                    ttsAutoNext = false;
                    ttsChapter = -1;
                    updateTtsUi(TtsPlayer.S_IDLE);
                    flashStatus("听书失败：" + msg);
                }
            });
        }
    };

    ReaderFrame(String path, Runnable onExit) {
        super("墨水阅读");
        this.path = path;
        this.onExit = onExit;
        Store.init();
        ShelfStore.init();
        annotVisible = Store.annotVisible();
        Book b = ShelfStore.find(path);
        this.bookTitle = b == null ? new File(path).getName() : b.title;
        setTitle(bookTitle + " — 墨水阅读");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setBackground(Theme.BG);
        setMinimumSize(new Dimension(640, 480));
        setSize(1040, 760);
        setLocationRelativeTo(null);
        AppIcon.apply(this);
        buildUi();
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { exitReader(); }
        });
        load();
        updateAnnotUi();
    }

    private void buildUi() {
        layers = new JLayeredPane();
        Ui.bg(layers, "bg");
        layers.setOpaque(true);

        pageView = new PageView();
        pageView.setListener(this);
        layers.add(pageView, JLayeredPane.DEFAULT_LAYER);

        // 底部工具栏（默认隐藏）
        toolbar = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 4));
        Ui.bg(toolbar, "panel");
        toolbar.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER));
        toolbar.add(Ui.accentBtn("目录", new Runnable() { @Override public void run() { showPanel(TAB_TOC); } }));
        toolbar.add(Ui.btn("加书签", new Runnable() { @Override public void run() { toggleBookmarkHere(); } }));
        toolbar.add(Ui.btn("上一章", new Runnable() { @Override public void run() { openChapter(curChapter - 1, 0); } }));
        toolbar.add(Ui.btn("下一章", new Runnable() { @Override public void run() { openChapter(curChapter + 1, 0); } }));
        toolbar.add(Ui.btn("搜索", new Runnable() { @Override public void run() { showPanel(TAB_SEARCH); } }));
        toolbar.add(Ui.btn("设置", new Runnable() { @Override public void run() { showSettings(); } }));
        ttsToolbarBtn = Ui.btn("听书 L", new Runnable() { @Override public void run() { onTtsButton(); } });
        toolbar.add(ttsToolbarBtn);
        annotToolbarBtn = Ui.btn("标注 A", new Runnable() { @Override public void run() { toggleAnnotations(); } });
        toolbar.add(annotToolbarBtn);
        toolbar.add(Ui.btn("回书架", new Runnable() { @Override public void run() { exitReader(); } }));
        toolbar.setVisible(false);
        toolbar.setSize(100, 44);
        layers.add(toolbar, JLayeredPane.PALETTE_LAYER);

        // 加载提示
        loading = new JLabel("正在加载…", JLabel.CENTER);
        loading.setFont(Theme.ui(18));
        Ui.fg(loading, "fg");
        loading.setOpaque(true);
        Ui.bg(loading, "bg");
        layers.add(loading, JLayeredPane.MODAL_LAYER);

        overlay = new Overlay();
        overlay.setHost(this);
        layers.add(overlay, JLayeredPane.POPUP_LAYER);

        setContentPane(layers);
        layers.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                layoutChildren();
            }
        });
        SwingUtilities.invokeLater(this::layoutChildren);
        layers.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (!overlay.isActive()) pageView.requestFocusInWindow();
            }
        });

        // 全局快捷键（终端风）
        InputMap im = layers.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        javax.swing.ActionMap am = layers.getActionMap();
        bindKey(im, am, KeyEvent.VK_Q, "quit", () -> exitReader());
        bindKey(im, am, KeyEvent.VK_T, "toc", new Runnable() { @Override public void run() { showToolbar(true); showPanel(TAB_TOC); } });
        bindKey(im, am, KeyEvent.VK_B, "bookmark", new Runnable() { @Override public void run() { toggleBookmarkHere(); } });
        bindKey(im, am, KeyEvent.VK_C, "settings", new Runnable() { @Override public void run() { showSettings(); } });
        bindKey(im, am, KeyEvent.VK_SLASH, "search", new Runnable() { @Override public void run() { showPanel(TAB_SEARCH); } });
        bindKey(im, am, KeyEvent.VK_PAGE_DOWN, "pagedown", new Runnable() { @Override public void run() { onNext(); } });
        bindKey(im, am, KeyEvent.VK_PAGE_UP, "pageup", new Runnable() { @Override public void run() { onPrev(); } });
        bindKey(im, am, KeyEvent.VK_SPACE, "space", new Runnable() { @Override public void run() { onNext(); } });
        bindKey(im, am, KeyEvent.VK_RIGHT, "right", new Runnable() { @Override public void run() { onNext(); } });
        bindKey(im, am, KeyEvent.VK_LEFT, "left", new Runnable() { @Override public void run() { onPrev(); } });
        bindKey(im, am, KeyEvent.VK_DOWN, "down", new Runnable() { @Override public void run() { onNext(); } });
        bindKey(im, am, KeyEvent.VK_UP, "up", new Runnable() { @Override public void run() { onPrev(); } });
        bindKey(im, am, KeyEvent.VK_J, "j", new Runnable() { @Override public void run() { onNext(); } });
        bindKey(im, am, KeyEvent.VK_K, "k", new Runnable() { @Override public void run() { onPrev(); } });
        bindKey(im, am, KeyEvent.VK_EQUALS, "plus", new Runnable() { @Override public void run() { adjustFont(2); } });
        bindKey(im, am, KeyEvent.VK_PLUS, "plus2", new Runnable() { @Override public void run() { adjustFont(2); } });
        bindKey(im, am, KeyEvent.VK_ADD, "plus3", new Runnable() { @Override public void run() { adjustFont(2); } });
        bindKey(im, am, KeyEvent.VK_MINUS, "minus", new Runnable() { @Override public void run() { adjustFont(-2); } });
        bindKey(im, am, KeyEvent.VK_SUBTRACT, "minus2", new Runnable() { @Override public void run() { adjustFont(-2); } });
        bindKey(im, am, KeyEvent.VK_ESCAPE, "esc", new Runnable() { @Override public void run() { onEscape(); } });
        // 工具栏常用操作按键（间隔式，避免一大片排在一起）
        bindKey(im, am, KeyEvent.VK_M, "menu", new Runnable() { @Override public void run() { onMenu(); } });
        bindKey(im, am, KeyEvent.VK_L, "tts", new Runnable() { @Override public void run() { onTtsButton(); } });
        bindKey(im, am, KeyEvent.VK_A, "annot", new Runnable() { @Override public void run() { toggleAnnotations(); } });
    }

    private boolean typing() {
        java.awt.Component fo = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return fo instanceof javax.swing.text.JTextComponent;
    }

    private void bindKey(InputMap im, javax.swing.ActionMap am, int key, String name, Runnable a) {
        im.put(KeyStroke.getKeyStroke(key, 0), name);
        am.put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (overlay.isActive() && key != KeyEvent.VK_ESCAPE) return;
                if (typing() && key != KeyEvent.VK_ESCAPE) return;
                if (key == KeyEvent.VK_ESCAPE && overlay.isActive()) { overlay.close(); return; }
                a.run();
            }
        });
    }

    private void layoutChildren() {
        int w = layers.getWidth(), h = layers.getHeight();
        pageView.setBounds(0, 0, w, h);
        loading.setBounds(0, 0, w, h);
        overlay.setBounds(0, 0, w, h);
        int th = toolbarVisible ? Math.max(40, toolbar.getPreferredSize().height) : 0;
        toolbar.setBounds(0, h - th, w, th);
        layers.revalidate();
    }

    @Override public void overlayClosed() {
        pageView.requestFocusInWindow();
    }

    // ---------------- 加载 ----------------

    private void load() {
        File f = new File(path);
        if (!f.isFile()) {
            showError("文件不存在：" + path);
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final String t;
                    final List<ChapterSplitter.Chapter> chs;
                    if (path.toLowerCase(Locale.ROOT).endsWith(".epub")) {
                        EpubLoader.Content c = EpubLoader.load(f);
                        t = c.text;
                        chs = c.chapters;
                    } else {
                        t = TextLoader.load(f);
                        chs = ChapterSplitter.split(t);
                    }
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override public void run() { onLoaded(t, chs); }
                    });
                } catch (final Throwable e) {
                    final String m = (e.getMessage() == null || e.getMessage().isEmpty())
                            ? e.getClass().getSimpleName() : e.getMessage();
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override public void run() { showError("加载失败：" + m); }
                    });
                }
            }
        }, "load").start();
    }

    private void showError(String msg) {
        loading.setText("<html><center>" + escapeHtml(msg) + "<br><br>点击此处返回书架</center></html>");
        loading.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        if (loading.getMouseListeners().length == 0) {
            loading.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) { exitReader(); }
            });
        }
        loading.setVisible(true);
    }

    private void onLoaded(String t, List<ChapterSplitter.Chapter> chs) {
        if (isDisplayable() == false && isVisible() == false) {
            // 窗口可能已被关闭；仍旧保存状态
        }
        text = t;
        chapters = chs;
        if (text == null) text = "";
        if (chapters.isEmpty()) chapters.add(new ChapterSplitter.Chapter("正文", 0, text.length()));
        annotCache.clear();
        annotLoadingChapter = -1;
        updateAnnotUi();
        loadingShown = false;
        loading.setVisible(false);
        Book b = ShelfStore.find(path);
        int offset = b == null ? 0 : Math.max(0, Math.min(b.offset, text.length()));
        pendingOffset = offset;
        applyStyle();
        if (pageView.getWidth() > 0 && pageView.getHeight() > 0) relayout(offset);
        ShelfStore.updateProgress(path, offset, text.length(), System.currentTimeMillis());
        ensureTts();
        updateTtsUi(TtsPlayer.S_IDLE);
        pageView.requestFocusInWindow();
    }

    // ---------------- 排版 ----------------

    private Font readerFont() {
        Font base = Fonts.readerFont(Store.fontKey(), Font.PLAIN, 1);
        int weight = Math.max(0, Math.min(100, Store.weight()));
        int style = weight >= 50 ? Font.BOLD : Font.PLAIN;
        return Fonts.readerFont(Store.fontKey(), style, Store.fontSize());
    }

    private void applyStyle() {
        pageView.setStyle(readerFont(), Store.marginLeft(), Store.marginRight(), Store.marginTop(), Store.marginBottom());
        Theme.refreshTree(getContentPane());
        repaint();
    }

    private int contentHeight(int h) {
        return Math.max(20, h - Store.marginBottom() - pageView.footerHeight() - Math.max(0, Store.marginTop()));
    }

    private void relayout(int offset) {
        if (text == null || chapters.isEmpty()) return;
        int w = pageView.getWidth(), h = pageView.getHeight();
        if (w <= 0 || h <= 0) { pendingOffset = offset; return; }
        applyStyle();
        int contentW = Math.max(60, w - Store.marginLeft() - Store.marginRight());
        int contentH = contentHeight(h);
        int ci = chapterIndexFor(offset);
        ChapterSplitter.Chapter ch = chapters.get(ci);
        String raw = text.substring(ch.start, ch.end);
        Paginator.PageLayout pl = Paginator.build(raw, readerFont(), contentW, contentH,
                Store.indent(), Store.lineSpacing(), annotationExtraHeight());
        curChapter = ci;
        curLayout = pl;
        int local = Math.max(0, Math.min(offset - ch.start, ch.end - ch.start));
        curPage = Paginator.pageForOffset(pl, local);
        updatePage();
        syncAnnotations();
        saveProgress();
    }

    private void openChapter(int idx, int desiredPage) {
        if (text == null || chapters.isEmpty()) return;
        if (idx < 0 || idx >= chapters.size()) {
            return;
        }
        int w = pageView.getWidth(), h = pageView.getHeight();
        if (w <= 0 || h <= 0) return;
        int contentW = Math.max(60, w - Store.marginLeft() - Store.marginRight());
        int contentH = contentHeight(h);
        ChapterSplitter.Chapter ch = chapters.get(idx);
        String raw = text.substring(ch.start, ch.end);
        Paginator.PageLayout pl = Paginator.build(raw, readerFont(), contentW, contentH,
                Store.indent(), Store.lineSpacing(), annotationExtraHeight());
        curChapter = idx;
        curLayout = pl;
        curPage = desiredPage < 0 ? pl.pageCount - 1 : Math.min(Math.max(0, desiredPage), pl.pageCount - 1);
        updatePage();
        syncAnnotations();
        saveProgress();
    }

    private int chapterIndexFor(int offset) {
        int lo = 0, hi = chapters.size() - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (chapters.get(mid).start <= offset) {
                ans = mid;
                lo = mid + 1;
            } else hi = mid - 1;
        }
        return ans;
    }

    private int currentGlobalOffset() {
        if (curLayout == null || chapters.isEmpty() || text == null) return pendingOffset;
        int chStart = chapters.get(curChapter).start;
        int local = Paginator.startOffsetOfPage(curLayout, curPage);
        int g = chStart + local;
        return Math.max(0, Math.min(g, text.length()));
    }

    private void updatePage() {
        if (curLayout == null || chapters.isEmpty() || text == null) return;
        int g = currentGlobalOffset();
        int pct = text.isEmpty() ? 0 : (int) ((long) g * 100 / text.length());
        if (pct > 100) pct = 100;
        String right = (curPage + 1) + "/" + curLayout.pageCount + "  " + pct + "%";
        if (annotVisible && annotLoadingChapter == curChapter) right = "标注中… " + right;
        pageView.setContent(curLayout, curPage, curChapter, chapters.get(curChapter).title, right);
        setTitle(bookTitle + " · " + chapters.get(curChapter).title + " — 墨水阅读");
    }

    private void saveProgress() {
        if (text == null || curLayout == null) return;
        ShelfStore.updateProgress(path, currentGlobalOffset(), text.length(), System.currentTimeMillis());
    }

    // ---------------- 翻页 ----------------

    @Override public void onNext() {
        if (overlay.isActive()) return;
        if (tts != null && tts.isRunning() && !tts.isPaused()) { flashStatus("听书中，请先停止听书再翻页"); return; }
        if (curLayout == null) return;
        if (curPage + 1 < curLayout.pageCount) {
            curPage++;
            updatePage();
            saveProgress();
        } else if (curChapter + 1 < chapters.size()) {
            openChapter(curChapter + 1, 0);
        }
    }

    @Override public void onPrev() {
        if (overlay.isActive()) return;
        if (tts != null && tts.isRunning() && !tts.isPaused()) { flashStatus("听书中，请先停止听书再翻页"); return; }
        if (curLayout == null) return;
        if (curPage > 0) {
            curPage--;
            updatePage();
            saveProgress();
        } else if (curChapter > 0) {
            openChapter(curChapter - 1, -1);
        }
    }

    @Override public void onMenu() {
        if (overlay.isActive()) { overlay.close(); return; }
        showToolbar(!toolbarVisible);
    }

    private void showToolbar(boolean show) {
        toolbarVisible = show;
        toolbar.setVisible(show);
        layoutChildren();
    }

    @Override public void onScroll(int dir) {
        if (dir > 0) onNext(); else onPrev();
    }

    @Override public void onResize() {
        if (text == null) return;
        int g = curLayout == null ? pendingOffset : currentGlobalOffset();
        relayout(g);
    }

    private void adjustFont(int delta) {
        Store.setFontSize(Store.fontSize() + delta);
        if (text != null) relayout(currentGlobalOffset());
    }

    // ---------------- 浮层：目录 / 书签 / 搜索 ----------------

    private void showPanel(int tab) {
        if (text == null) return;
        panelTab = tab;
        toolbarVisible = false;
        toolbar.setVisible(false);
        layoutChildren();
        overlay.show(tabTitle(tab), tabHint(tab), buildPanel(tab), null);
    }

    private static String tabTitle(int tab) {
        return tab == TAB_TOC ? "目录" : (tab == TAB_BOOKMARK ? "书签" : "全文搜索");
    }

    private static String tabHint(int tab) {
        return tab == TAB_TOC ? "点击章节跳转 · Esc 关闭"
                : (tab == TAB_BOOKMARK ? "点击书签跳转 · 右键书签可删除"
                : "输入关键词后点击搜索 · 点击结果跳转");
    }

    private JComponent buildPanel(int tab) {
        JPanel box = new JPanel(new BorderLayout());
        Ui.bg(box, "bg");

        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        Ui.bg(tabs, "panel");
        tabs.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER));
        tabs.add(tabButton("目录", TAB_TOC));
        tabs.add(tabButton("书签 " + ShelfStore.bookmarks(path).size(), TAB_BOOKMARK));
        tabs.add(tabButton("搜索", TAB_SEARCH));
        box.add(tabs, BorderLayout.NORTH);

        if (tab == TAB_TOC) box.add(buildToc(), BorderLayout.CENTER);
        else if (tab == TAB_BOOKMARK) box.add(buildBookmarks(), BorderLayout.CENTER);
        else box.add(buildSearch(), BorderLayout.CENTER);
        return box;
    }

    private JComponent tabButton(String label, final int tab) {
        Ui.Btn b = Ui.btn(label, new Runnable() {
            @Override public void run() {
                if (tab != panelTab) {
                    // 保留当前浮层打开状态直接重建内容
                    panelTab = tab;
                    overlay.show(tabTitle(tab), tabHint(tab), buildPanel(tab), null);
                }
            }
        });
        b.setAccent(tab == panelTab);
        b.setSelected(tab == panelTab);
        return b;
    }

    @SuppressWarnings("rawtypes")
    private TerminalList newPanelList() {
        TerminalList l = new TerminalList();
        l.setShowIndex(false);
        l.setSingleClick(true);
        return l;
    }

    private JComponent buildToc() {
        final TerminalList l = newPanelList();
        List<TerminalList.Row> rows = new ArrayList<>();
        for (int i = 0; i < chapters.size(); i++) {
            TerminalList.Row<String> r = new TerminalList.Row<>();
            final int idx = i;
            r.text = (i + 1) + ". " + chapters.get(i).title;
            r.right = (i == curChapter ? "● 当前" : "");
            r.rightColor = Theme.GREEN;
            r.color = i == curChapter ? Theme.ACCENT : Theme.FG;
            r.action = new Runnable() {
                @Override public void run() {
                    overlay.close();
                    openChapter(idx, 0);
                }
            };
            rows.add(r);
        }
        l.setListener(new TerminalList.Listener<String>() {
            @Override public void onSelect(TerminalList.Row<String> row, int index) { }
            @Override public void onActivate(TerminalList.Row<String> row, int index) { }
            @Override public boolean onKey(int keyCode) {
                if (keyCode == KeyEvent.VK_TAB) {
                    showPanel((panelTab + 1) % 3);
                    return true;
                }
                return false;
            }
        });
        l.setRows(rows);
        int sel = Math.max(0, Math.min(curChapter, rows.size() - 1));
        l.setSelectedSilently(sel);
        l.ensureIndexVisible(sel);
        SwingUtilities.invokeLater(l::requestFocusInWindow);
        return l;
    }

    private JComponent buildBookmarks() {
        final List<Integer> marks = ShelfStore.bookmarks(path);
        final TerminalList l = newPanelList();
        List<TerminalList.Row> rows = new ArrayList<>();
        if (marks.isEmpty()) {
            TerminalList.Row r = new TerminalList.Row<>();
            r.text = "暂无书签：阅读页底部工具栏点击「加书签」添加";
            r.dim = true;
            r.selectable = false;
            rows.add(r);
        }
        for (int i = 0; i < marks.size(); i++) {
            final int off = marks.get(i);
            int ci = chapterIndexFor(off);
            TerminalList.Row r = new TerminalList.Row<>();
            r.data = off;
            r.text = (i + 1) + ". " + chapters.get(ci).title;
            String snippet = chapterSnippet(ci, off - chapters.get(ci).start);
            r.sub = snippet;
            r.right = chapters.get(ci).title;
            r.action = new Runnable() {
                @Override public void run() {
                    overlay.close();
                    jumpToOffset(off);
                }
            };
            r.popup = new java.util.function.Supplier<javax.swing.JPopupMenu>() {
                @Override public javax.swing.JPopupMenu get() {
                    javax.swing.JPopupMenu pm = new javax.swing.JPopupMenu();
                    javax.swing.JMenuItem del = new javax.swing.JMenuItem("删除这个书签");
                    del.setFont(Theme.ui(14));
                    del.addActionListener(e -> {
                        ShelfStore.removeBookmark(path, off);
                        overlay.show("书签", tabHint(TAB_BOOKMARK), buildPanel(TAB_BOOKMARK), null);
                    });
                    pm.add(del);
                    return pm;
                }
            };
            rows.add(r);
        }
        l.setListener(new TerminalList.Listener<Integer>() {
            @Override public void onSelect(TerminalList.Row row, int index) { }
            @Override public void onActivate(TerminalList.Row row, int index) { }
            @Override public boolean onKey(int keyCode) {
                if (keyCode == KeyEvent.VK_D) {
                    TerminalList.Row sel = l.selectedRow();
                    if (sel != null && sel.data != null) {
                        ShelfStore.removeBookmark(path, ((Number) sel.data).intValue());
                        overlay.show("书签", tabHint(TAB_BOOKMARK), buildPanel(TAB_BOOKMARK), null);
                    }
                    return true;
                }
                if (keyCode == KeyEvent.VK_TAB) {
                    showPanel((panelTab + 1) % 3);
                    return true;
                }
                return false;
            }
        });
        l.setRows(rows);
        if (!marks.isEmpty()) l.setSelectedSilently(0);
        SwingUtilities.invokeLater(l::requestFocusInWindow);
        return l;
    }

    private String chapterSnippet(int chapterIdx, int localOffset) {
        if (text == null || chapterIdx < 0 || chapterIdx >= chapters.size()) return "";
        ChapterSplitter.Chapter ch = chapters.get(chapterIdx);
        int start = ch.start + Math.max(0, Math.min(localOffset, ch.end - ch.start));
        if (start >= ch.end) start = Math.max(ch.start, ch.end - 1);
        int from = Math.max(ch.start, start);
        int to = Math.min(ch.end, from + 52);
        String s = text.substring(from, to).replace('\n', ' ').trim();
        if (from + 52 < ch.end) s = s + "…";
        return s;
    }

    private JComponent buildSearch() {
        JPanel p = new JPanel(new BorderLayout());
        Ui.bg(p, "bg");
        JPanel top = new JPanel(new BorderLayout(6, 0));
        Ui.bg(top, "bg");
        top.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));
        final JTextField q = Ui.field("输入关键词", 24);
        final Ui.Btn go = Ui.accentBtn("搜索", new Runnable() { @Override public void run() { } });
        top.add(q, BorderLayout.CENTER);
        JPanel goWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        Ui.bg(goWrap, "bg");
        goWrap.add(go);
        top.add(goWrap, BorderLayout.EAST);
        final TerminalList<Integer> l = new TerminalList<>();
        l.setShowIndex(false);
        l.setSingleClick(true);
        l.setListener(new TerminalList.Listener<Integer>() {
            @Override public void onSelect(TerminalList.Row row, int index) { }
            @Override public void onActivate(TerminalList.Row row, int index) {
                if (row.data != null) {
                    overlay.close();
                    jumpToOffset(((Number) row.data).intValue());
                }
            }
            @Override public boolean onKey(int keyCode) {
                if (keyCode == KeyEvent.VK_TAB) {
                    showPanel((panelTab + 1) % 3);
                    return true;
                }
                return false;
            }
        });
        // 初次渲染：提示
        List<TerminalList.Row<Integer>> init = new ArrayList<>();
        TerminalList.Row<Integer> hint = new TerminalList.Row<>();
        hint.text = "输入关键词后点击「搜索」（忽略大小写，最多 300 条）";
        hint.dim = true;
        hint.selectable = false;
        init.add(hint);
        l.setRows(init);

        Runnable doSearch = new Runnable() {
            @Override public void run() {
                String keyword = q.getText().trim();
                if (keyword.isEmpty()) return;
                runSearch(keyword, l);
            }
        };
        go.addActionListener(e -> doSearch.run());
        q.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    doSearch.run();
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_DOWN) {
                    l.requestFocusInWindow();
                    l.move(1);
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    overlay.close();
                }
            }
        });
        q.addActionListener(e -> doSearch.run());
        JPanel topWrap = new JPanel(new BorderLayout());
        Ui.bg(topWrap, "bg");
        topWrap.add(top, BorderLayout.NORTH);
        p.add(topWrap, BorderLayout.NORTH);
        p.add(Ui.scroll(l), BorderLayout.CENTER);
        SwingUtilities.invokeLater(() -> {
            q.requestFocusInWindow();
            if (searchQuery != null && !searchQuery.isEmpty()) {
                q.setText(searchQuery);
                runSearch(searchQuery, l);
            }
        });
        return p;
    }

    private void runSearch(String keyword, final TerminalList<Integer> l) {
        searchQuery = keyword;
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerQ = keyword.toLowerCase(Locale.ROOT);
        List<TerminalList.Row<Integer>> rows = new ArrayList<>();
        int from = 0, count = 0;
        while (count < 300) {
            int idx = lowerText.indexOf(lowerQ, from);
            if (idx < 0) break;
            TerminalList.Row r = new TerminalList.Row<>();
            r.data = idx;
            int ci = chapterIndexFor(idx);
            r.text = (++count) + ". " + contextOf(idx, keyword.length());
            r.sub = chapters.get(ci).title;
            r.action = new Runnable() {
                @Override public void run() {
                    overlay.close();
                    jumpToOffset(idx);
                }
            };
            rows.add(r);
            from = idx + Math.max(1, keyword.length());
        }
        if (rows.isEmpty()) {
            TerminalList.Row r = new TerminalList.Row<>();
            r.text = "没有找到「" + keyword + "」";
            r.dim = true;
            r.selectable = false;
            rows.add(r);
        } else if (count >= 300) {
            TerminalList.Row r = new TerminalList.Row<>();
            r.text = "结果较多，仅显示前 300 条（可尝试更长的关键词）";
            r.dim = true;
            r.selectable = false;
            rows.add(r);
        }
        l.setRows(rows);
        l.setSelectedSilently(0);
        l.requestFocusInWindow();
    }

    private String contextOf(int idx, int qlen) {
        int from = Math.max(0, idx - 16);
        int to = Math.min(text.length(), idx + qlen + 16);
        String s = text.substring(from, to).replace('\n', ' ').trim();
        if (from > 0) s = "…" + s;
        if (to < text.length()) s = s + "…";
        return s;
    }

    private void jumpToOffset(int offset) {
        if (text == null || chapters.isEmpty()) return;
        int off = Math.max(0, Math.min(offset, Math.max(0, text.length() - 1)));
        relayout(off);
    }

    private void toggleBookmarkHere() {
        if (text == null || curLayout == null) return;
        int off = currentGlobalOffset();
        boolean added = ShelfStore.addBookmark(path, off);
        flashStatus(added ? "已加书签 " + off : "当前位置已有书签");
    }

    private void flashStatus(String msg) {
        setTitle(msg + " — " + bookTitle);
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                updatePage();
            }
        });
    }

    // ---------------- 页面模型标注 ----------------

    /** 标注可见时为每行额外预留的高度（容纳上角标） */
    private int annotationExtraHeight() {
        if (!annotVisible) return 0;
        return Math.max(8, Math.round(readerFont().getSize2D() * 0.55f));
    }

    private void toggleAnnotations() {
        annotVisible = !annotVisible;
        Store.setAnnotVisible(annotVisible);
        updateAnnotUi();
        if (text != null && curLayout != null) {
            relayout(currentGlobalOffset());
        }
        flashStatus(annotVisible ? "已开启模型标注（A 切换）" : "已关闭模型标注");
    }

    private void updateAnnotUi() {
        if (annotToolbarBtn == null) return;
        String label = annotVisible ? "隐藏标注" : "标注 A";
        if (!label.equals(annotToolbarBtn.getText())) {
            annotToolbarBtn.setText(label);
            annotToolbarBtn.revalidate();
            if (toolbarVisible) layoutChildren();
        }
        annotToolbarBtn.setAccent(annotVisible);
    }

    /** 把当前章的模型标注同步到 PageView；未缓存时后台分析 */
    private void syncAnnotations() {
        if (pageView == null) return;
        if (!annotVisible) {
            pageView.setAnnotations(null, false);
            return;
        }
        List<ModelAnnotation> cached = annotCache.get(curChapter);
        if (cached != null) {
            pageView.setAnnotations(cached, true);
            if (annotLoadingChapter == curChapter) annotLoadingChapter = -1;
        } else {
            pageView.setAnnotations(null, true);
            ensureAnnotations(curChapter);
        }
    }

    private void ensureAnnotations(final int ci) {
        if (!annotVisible || text == null || ci < 0 || ci >= chapters.size()) return;
        if (annotCache.containsKey(ci) || annotLoadingChapter == ci) return;
        annotLoadingChapter = ci;
        final int start = chapters.get(ci).start, end = chapters.get(ci).end;
        final String raw = text.substring(start, end);
        updatePage();
        new Thread(new Runnable() {
            @Override public void run() {
                final List<ModelAnnotation> list;
                try {
                    list = TtsPlayer.annotateChapter(raw);
                } catch (Throwable e) {
                    return;
                }
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() {
                        if (text == null || ci >= chapters.size()) return;
                        ChapterSplitter.Chapter now = chapters.get(ci);
                        if (now.start != start || now.end != end) return;
                        annotCache.put(ci, list);
                        if (annotLoadingChapter == ci) annotLoadingChapter = -1;
                        if (curChapter == ci && annotVisible) {
                            pageView.setAnnotations(list, true);
                            pageView.repaint();
                        }
                        updatePage();
                    }
                });
            }
        }, "annot").start();
    }

    // ---------------- 听书 ----------------

    private void ensureTts() {
        if (tts == null) tts = new TtsPlayer(ttsListener);
    }

    private void updateTtsUi(int state) {
        if (ttsToolbarBtn == null) return;
        boolean running = state != TtsPlayer.S_IDLE;
        String label = running ? "停止听书" : "听书 L";
        if (!label.equals(ttsToolbarBtn.getText())) {
            ttsToolbarBtn.setText(label);
            ttsToolbarBtn.revalidate();
            if (toolbarVisible) layoutChildren();
        }
        ttsToolbarBtn.setAccent(running);
    }

    /** 听书按钮：未播放→从当前页开始；播放/暂停中→停止 */
    private void onTtsButton() {
        ensureTts();
        if (tts.isRunning()) {
            stopTts();
        } else {
            startTts(false);
        }
    }

    private void stopTts() {
        ttsAutoNext = false;
        ttsChapter = -1;
        if (tts != null) tts.stop();
        updateTtsUi(TtsPlayer.S_IDLE);
        flashStatus("听书已停止");
    }

    private void startTts(boolean fromAuto) {
        if (text == null || curLayout == null || chapters.isEmpty()) return;
        boolean missingKey = Store.ttsKey() == null || Store.ttsKey().trim().isEmpty();
        if (!fromAuto && missingKey) {
            flashStatus("请先在设置里填写听书 API Key");
            showSettings();
            return;
        }
        ChapterSplitter.Chapter ch = chapters.get(curChapter);
        int pStart = ch.start + Math.max(0, Paginator.startOffsetOfPage(curLayout, curPage));
        pStart = Math.max(ch.start, Math.min(pStart, ch.end));
        String rest = text.substring(pStart, ch.end);
        if (rest.trim().isEmpty()) {
            flashStatus("本章没有可朗读的文字");
            return;
        }
        ttsChapter = curChapter;
        ttsAutoNext = true;
        tts.start(rest, pStart, Store.ttsKey());
        updateTtsUi(TtsPlayer.S_WORKING);
        flashStatus("开始听书");
    }

    /** 跟随朗读进度翻页（不保存进度，避免把阅读进度写成 TTS 位置之后其实没读到的页） */
    private void syncPageToOffset(int g) {
        if (text == null || curLayout == null || chapters.isEmpty()) return;
        g = Math.max(0, Math.min(g, Math.max(0, text.length() - 1)));
        if (ttsChapter >= 0 && ttsChapter < chapters.size()) {
            int chEnd = chapters.get(ttsChapter).end;
            if (g >= chEnd) g = Math.max(chapters.get(ttsChapter).start, chEnd - 1);
        }
        int ci = chapterIndexFor(g);
        if (ci != curChapter) {
            openChapter(ci, 0);
        }
        if (curLayout == null) return;
        int local = g - chapters.get(curChapter).start;
        int pg = Paginator.pageForOffset(curLayout, local);
        if (pg != curPage) {
            curPage = pg;
            updatePage();
        }
    }

    private void showSettings() {
        toolbarVisible = false;
        toolbar.setVisible(false);
        layoutChildren();
        overlay.show("阅读设置", "改动即时生效并保存 · Esc 关闭", SettingsPanel.buildSettings(new SettingsPanel.Callback() {
            @Override public void changed() {
                annotVisible = Store.annotVisible();
                updateAnnotUi();
                if (text != null && curLayout != null) relayout(currentGlobalOffset());
                else applyStyle();
            }
            @Override public void themeChanged() {
                applyStyle();
                if (text != null && curLayout != null) relayout(currentGlobalOffset());
            }
            @Override public void refreshShelf() { }
        }, overlay), null);
    }

    private void onEscape() {
        if (overlay.isActive()) { overlay.close(); return; }
        if (toolbarVisible) {
            toolbarVisible = false;
            toolbar.setVisible(false);
            layoutChildren();
            return;
        }
        exitReader();
    }

    // ---------------- 退出 ----------------

    private void exitReader() {
        if (tts != null) tts.stop();
        saveProgress();
        SyncStore.export();
        dispose();
        if (onExit != null) onExit.run();
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }
}
