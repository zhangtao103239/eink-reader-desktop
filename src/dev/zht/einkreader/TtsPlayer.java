package dev.zht.einkreader;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * 桌面端听书播放器：MiMo TTS（mimo-v2.5-tts）流式朗读，全部使用预置音色，无第三方依赖。
 * <p>
 * 音色映射（与安卓端 v2.10.1 一致，不走 voicedesign、不带 user 指令）：
 * <ul>
 *   <li>旁白 → 白桦（男声）</li>
 *   <li>女性角色（含幼儿女性）→ 冰糖</li>
 *   <li>其余 / 未知 → 苏打</li>
 * </ul>
 * 文本先按引号“…”拆成「旁白 / 对话」单元，超长单元再按句末切到 ≤100 字；
 * 对话的说话人类别用上下文关键词（她/姑娘/小姐… → 冰糖）做启发式判断。
 */
final class TtsPlayer {
    interface Listener {
        void onState(int state);
        /** 朗读到的全书字符偏移 */
        void onProgress(int globalOffset);
        /** 本章剩余文本读完 */
        void onDone();
        void onError(String msg);
    }

    static final int S_IDLE = 0, S_WORKING = 1, S_PLAYING = 2, S_PAUSED = 3;

    private static final String ENDPOINT = "https://api.xiaomimimo.com/v1/chat/completions";
    private static final String MODEL = "mimo-v2.5-tts";
    private static final int SR = 24000;
    private static final int MAX_SEG = 100;

    static final String NARRATOR_VOICE = "白桦";
    static final String CHILD_FEMALE_VOICE = "冰糖";
    static final String FEMALE_VOICE = "冰糖";   // 女声统一用冰糖，茉莉已雪藏
    static final String MALE_VOICE = "苏打";

    /** 朗读单元：旁白 或 引号内对话 */
    static final class Unit {
        String text;
        int start;          // 相对提交文本的起始偏移
        boolean dialogue;
        String label;       // 分类结果（冰糖/苏打）；null = 未识别
        boolean narratorRead; // 分类为"非角色"→ 不换音色，合回旁白
        String voice;
        boolean heading;    // 章节标题行：独立成一个朗读单元
        String styleTag;    // 表演标签（如 "(愤怒 语速偏快)"），拼在 TTS 正文前
        int gapAfterMs;     // 本单元播完后的静音间隔（标题 450 / 段落 320 / 章末 300）
        // 模型原始结果与决策分支（供页面标注展示，不影响朗读）
        String qcClass;     // dialogue / non_dialogue / uncertain
        float qcConf;
        String gender;      // male / female / unknown
        float genderConf;
        String age;         // child / youth / middle / old / unknown
        float voiceConf;    // 音色头置信度
        String decision;    // voice / narrator / uncertain / gender_fallback / lowconf / none / cache / keyword_female / keyword_male
    }

    private final Listener listener;

    private volatile int session = 0;
    private volatile boolean cancelled = true;
    private volatile boolean paused = false;
    private volatile int state = S_IDLE;
    private volatile List<Unit> units = new ArrayList<>();

    private final ArrayList<LinkedBlockingQueue<byte[]>> queues = new ArrayList<>();
    private final ArrayList<boolean[]> doneFlags = new ArrayList<>();
    private final List<Thread> fetchers = Collections.synchronizedList(new ArrayList<Thread>());
    private final List<HttpURLConnection> conns = Collections.synchronizedList(new ArrayList<HttpURLConnection>());

    private volatile String apiKey = "";
    private volatile int baseOffset = 0;
    private volatile SourceDataLine line;
    private Thread playThread;

    TtsPlayer(Listener l) {
        this.listener = l;
    }

    int state() { return state; }
    boolean isRunning() { return state != S_IDLE; }
    boolean isPaused() { return state == S_PAUSED; }

    // ---------------- 对外操作 ----------------

    void start(final String text, final int base, final String key) {
        stopInternal();
        final int gen = ++session;
        apiKey = key == null ? "" : key.trim();
        baseOffset = base;
        cancelled = false;
        paused = false;
        state = S_WORKING;
        fireState(S_WORKING);

        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    List<Unit> list = splitUnits(text, 0, text.length(), null, new HashMap<String, String>(), Store.ttsStyleTags());
                    if (!alive(gen)) return;
                    synchronized (TtsPlayer.this) {
                        units = list;
                        queues.clear();
                        doneFlags.clear();
                        for (int i = 0; i < list.size(); i++) {
                            queues.add(new LinkedBlockingQueue<byte[]>());
                            doneFlags.add(new boolean[]{false});
                        }
                    }
                    if (list.isEmpty()) {
                        fail(gen, new IllegalStateException("本章没有可朗读的文字"));
                        return;
                    }
                    startPrefetch(gen);
                    Thread pt = new Thread(new Runnable() {
                        @Override public void run() { playLoop(gen); }
                    }, "tts-play");
                    playThread = pt;
                    pt.start();
                } catch (Throwable e) {
                    fail(gen, e);
                }
            }
        }, "tts-prepare");
        t.start();
    }

    void pause() {
        if (state != S_PLAYING && state != S_WORKING) return;
        paused = true;
        SourceDataLine l = line;
        if (l != null) {
            try { l.stop(); } catch (Throwable ignored) {}
        }
        state = S_PAUSED;
        fireState(S_PAUSED);
    }

    void resume() {
        if (state != S_PAUSED) return;
        paused = false;
        SourceDataLine l = line;
        if (l != null) {
            try { l.start(); } catch (Throwable ignored) {}
        }
        state = S_PLAYING;
        fireState(S_PLAYING);
    }

    void stop() {
        stopInternal();
        fireState(S_IDLE);
    }

    private void stopInternal() {
        session++;
        cancelled = true;
        paused = false;
        closeConns();
        killFetchers();
        closeLine();
        state = S_IDLE;
    }

    // ---------------- 线程/资源 ----------------

    private boolean alive(int gen) { return gen == session && !cancelled; }

    private void killFetchers() {
        synchronized (fetchers) {
            for (Thread t : fetchers) {
                try { t.interrupt(); } catch (Throwable ignored) {}
            }
            fetchers.clear();
        }
    }

    private void closeConns() {
        synchronized (conns) {
            for (HttpURLConnection c : conns) {
                try { c.disconnect(); } catch (Throwable ignored) {}
            }
            conns.clear();
        }
    }

    private void closeLine() {
        SourceDataLine l = line;
        line = null;
        if (l != null) {
            try { l.stop(); l.flush(); l.close(); } catch (Throwable ignored) {}
        }
    }

    private void fireState(final int st) {
        try { BgmPlayer.onTtsState(st); } catch (Throwable ignored) {}
        if (listener != null) listener.onState(st);
    }

    private void fireProgress(final int g) {
        if (listener != null) listener.onProgress(g);
    }

    private void fireDone() {
        if (listener != null) listener.onDone();
    }

    private void fail(int gen, Throwable e) {
        if (!alive(gen)) return;
        cancelled = true;
        state = S_IDLE;
        closeLine();
        if (listener != null) {
            String m = e == null ? "未知错误" : (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            listener.onError(m);
            listener.onState(S_IDLE);
        }
    }

    // ---------------- 切分与音色 ----------------

    /** 音色置信度低于此值时改用性别辅助头兜底 */
    private static final float CONF_FALLBACK = 0.70f;
    /** 性别头判为 female 且置信度不低于此值时，兜底用冰糖 */
    private static final float GENDER_FALLBACK = 0.60f;
    /** qc 头判定为 non_dialogue 且置信度不低于此值时，合回旁白 */
    private static final float QC_NON_DIALOGUE_THRESHOLD = 0.50f;

    /** 低置信时的上下文女性线索（仅兜底，不参与高置信判断） */
    private static final Pattern FEMALE_CUE = Pattern.compile(
            "(她|姑娘|少女|女子|妇人|小姐|夫人|师姐|师妹|侍女|女王|公主|婆婆|嬷嬷|大娘|大婶|老婆婆|老妇|老妪|丫头|女孩|女童|女修|仙子)");
    /** 低置信时的上下文男性线索（仅兜底，不参与高置信判断） */
    private static final Pattern MALE_CUE = Pattern.compile(
            "(少年|男子|汉子|公子|师兄|师弟|长老|老者|老头|大叔|先生|王爷|将军|皇帝|陛下|青年|男童|男修)");
    /** 从旁白里提取说话人：XX说道 / XX笑道 / XX问道 / XX冷冷道 ... */
    private static final Pattern SPEAKER_PAT = Pattern.compile(
            "([\\u4e00-\\u9fa5]{1,4})(?:[^，。！？\\n“”]{0,8})(?:说道|笑道|问道|喝道|叫道|答道|低声道|沉声道|冷冷道|冷声道|开口道|回答道|回答说|说|问|喊)");
    private static final java.util.Set<String> SPEAKER_STOP = new java.util.HashSet<>(java.util.Arrays.asList(
            "心", "暗", "想", "只", "又", "便", "他", "她", "它", "我", "你", "您", "众人", "大家", "有人",
            "那人", "对方", "自己", "我们", "他们", "她们", "少年", "少女", "女子", "男子", "众人", "所有人"));

    /** 切分朗读单元：按行处理（章节标题行独立成单元，不和正文合并；每行内按引号拆旁白/对话，
     *  引号内 <3 字不拆，超长按句末切到 ≤100 字；相邻旁白/非角色合并）；分类用内嵌 ONNX 模型。 */
    static List<Unit> splitUnits(String text, int from, int to) {
        return splitUnits(text, from, to, null, null, false);
    }

    /** 对整章做模型标注（与朗读同一套切分/分类逻辑），返回按出现顺序排列的标注列表 */
    static List<ModelAnnotation> annotateChapter(String text) {
        List<ModelAnnotation> annots = new ArrayList<>();
        if (text == null || text.isEmpty()) return annots;
        splitUnits(text, 0, text.length(), annots);
        return annots;
    }

    private static List<Unit> splitUnits(String text, int from, int to, List<ModelAnnotation> annots) {
        return splitUnits(text, from, to, annots, null, false);
    }

    private static List<Unit> splitUnits(String text, int from, int to, List<ModelAnnotation> annots,
                                         Map<String, String> voiceCache) {
        return splitUnits(text, from, to, annots, voiceCache, false);
    }

    private static List<Unit> splitUnits(String text, int from, int to, List<ModelAnnotation> annots,
                                         Map<String, String> voiceCache, boolean styleTags) {
        List<Unit> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        VoiceClassifier vc = VoiceClassifier.get();
        int n = Math.min(text.length(), to), pos = from;
        while (pos <= n) {
            int nl = text.indexOf('\n', pos);
            int le = (nl < 0 || nl > n) ? n : nl;
            if (le > pos) {
                String line = text.substring(pos, le);
                if (!line.trim().isEmpty()) {
                    if (ChapterSplitter.isHeading(line)) {
                        Unit h = makeUnit(text, pos, le, false);
                        if (h != null) { h.heading = true; out.add(h); }
                    } else {
                        out.addAll(splitLine(text, pos, le, vc, annots, voiceCache, styleTags));
                    }
                }
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
        // 单元间隔：标题后 450ms；换行（段落）后 320ms；章末 300ms
        for (int i = 0; i < out.size(); i++) {
            Unit u = out.get(i);
            if (u.heading) { u.gapAfterMs = 450; continue; }
            if (i == out.size() - 1) { u.gapAfterMs = 300; continue; }
            int uEnd = u.start + u.text.length();
            int nextStart = out.get(i + 1).start;
            if (nextStart > uEnd) {
                String between = text.substring(Math.min(uEnd, text.length()), Math.min(nextStart, text.length()));
                if (between.indexOf('\n') >= 0) u.gapAfterMs = 320;
            }
        }
        for (Unit u : out) {
            if (!u.dialogue) {
                u.voice = NARRATOR_VOICE;
            } else {
                u.voice = voiceForLabel(u.label);
            }
        }
        return out;
    }

    /** 单行内切分：引号拆旁白/对话 → 超长句末切 → ONNX 分类 → 行内合并相邻旁白 */
    private static List<Unit> splitLine(String text, int from, int to, VoiceClassifier vc,
                                        List<ModelAnnotation> annots, Map<String, String> voiceCache,
                                        boolean styleTags) {
        List<Unit> raw = new ArrayList<>();
        splitByQuote(text, from, to, raw);
        List<Unit> split = new ArrayList<>();
        for (Unit u : raw) {
            if (u.text.length() > MAX_SEG) {
                for (int[] sp : splitSpans(u.text, MAX_SEG)) {
                    String segText = u.text.substring(sp[0], sp[1]);
                    if (!hasSpeakable(segText)) continue;   // 跳过纯标点/省略号段
                    Unit nu = new Unit();
                    nu.text = segText;
                    nu.start = u.start + sp[0];
                    nu.dialogue = u.dialogue;
                    split.add(nu);
                }
            } else if (hasSpeakable(u.text)) {
                split.add(u);
            }
        }
        QwenJointClassifier qj = QwenJointClassifier.tryLoad();
        for (int ui = 0; ui < split.size(); ui++) {
            Unit u = split.get(ui);
            StyleClassifier.Result sr = null;
            QwenJointClassifier.Result jr = null;
            if (qj != null) {
                // 联合模型：一次 forward 出音色 + 表演
                jr = qj.classifyBoth(
                        QwenJointClassifier.buildVoiceInput(voiceContext(text, u), u.text),
                        u.dialogue, styleBefore(text, u), u.text, styleAfter(text, u));
                if (jr != null) {
                    sr = new StyleClassifier.Result();
                    sr.emotion = jr.emotion; sr.emotionConf = jr.emotionConf;
                    sr.intensity = jr.intensity; sr.intensityConf = jr.intensityConf;
                    sr.pace = jr.pace; sr.paceConf = jr.paceConf;
                }
            } else if (annots != null || styleTags) {
                StyleClassifier sc = StyleClassifier.get();
                if (sc != null) {
                    // 宽上下文（与宽上下文训练数据一致：前文/后文各约 255 字）
                    sr = sc.classify(u.dialogue,
                            styleBefore(text, u),
                            u.text,
                            styleAfter(text, u));
                }
            }
            if (styleTags && sr != null) u.styleTag = renderStyleTag(sr);
            if (!u.dialogue) {
                if (annots != null && sr != null) {
                    int end = u.start + u.text.length();
                    annots.add(new ModelAnnotation(u.start, end, end, styleTag(sr), ModelAnnotation.KIND_STYLE));
                }
                continue;
            }
            String para = paragraphAround(text, u);
            String cueCtx = cueContext(text, u);
            VoiceClassifier.Result r;
            if (jr != null) {
                r = new VoiceClassifier.Result();
                r.quoteClass = jr.quoteClass; r.qcConf = jr.qcConf;
                r.gender = jr.gender; r.genderConf = jr.genderConf;
                r.age = jr.age; r.ageConf = jr.ageConf;
                r.label = jr.label;
                r.conf = jr.conf;
            } else {
                r = vc == null ? null : vc.classify(voiceContext(text, u), u.text);
            }
            String speaker = speakerKey(para, u.text);
            String cached = (speaker != null && voiceCache != null) ? voiceCache.get(speaker) : null;
            if (r == null) {
                u.label = null;                 // 未识别 → 苏打
                u.decision = "none";
                if (cached != null) {
                    u.label = cached; u.decision = "cache";
                } else if (femaleCue(cueCtx, u.text)) {
                    u.label = "冰糖"; u.decision = "keyword_female";
                } else if (maleCue(cueCtx, u.text)) {
                    u.decision = "keyword_male";
                }
            } else {
                u.qcClass = r.quoteClass; u.qcConf = r.qcConf;
                u.gender = r.gender; u.genderConf = r.genderConf;
                u.age = r.age; u.voiceConf = r.conf;
                if ("non_dialogue".equals(r.quoteClass) && r.qcConf >= QC_NON_DIALOGUE_THRESHOLD) {
                    u.narratorRead = true;          // 非角色 → 合回旁白
                    u.decision = "narrator";
                } else if ("uncertain".equals(r.quoteClass)) {
                    u.label = null;                 // uncertain → 苏打
                    u.decision = "uncertain";
                } else if (r.conf >= CONF_FALLBACK) {
                    u.label = r.label;
                    u.decision = "voice";
                } else if ("female".equals(r.gender) && r.genderConf >= GENDER_FALLBACK) {
                    u.label = "冰糖";               // 音色头低置信，用性别头兜底
                    u.decision = "gender_fallback";
                } else if (cached != null) {
                    u.label = cached;               // 同角色复用缓存音色，避免每句跳变
                    u.decision = "cache";
                } else if (femaleCue(cueCtx, u.text)) {
                    u.label = "冰糖";               // 低置信时用上下文女性线索兜底
                    u.decision = "keyword_female";
                } else if (maleCue(cueCtx, u.text)) {
                    u.label = null;                 // 低置信时用上下文男性线索兜底
                    u.decision = "keyword_male";
                } else {
                    u.label = null;                 // 低置信 → 苏打
                    u.decision = "lowconf";
                }
            }
            // 只缓存高置信 / 性别兜底结果，低置信与关键词不污染缓存
            if (speaker != null && voiceCache != null && u.label != null
                    && ("voice".equals(u.decision) || "gender_fallback".equals(u.decision))) {
                voiceCache.put(speaker, u.label);
            }
            if (annots != null) annots.add(toAnnotation(text, u, r, sr));
        }
        List<Unit> out = new ArrayList<>();
        Unit acc = null;
        for (Unit u : split) {
            boolean narr = !u.dialogue || u.narratorRead;
            if (narr) {
                if (acc == null) {
                    acc = new Unit();
                    acc.start = u.start;
                    acc.text = u.text;
                    acc.dialogue = false;
                    acc.styleTag = u.styleTag;
                } else if (u.start + u.text.length() - acc.start > MAX_SEG
                        || (styleTags && !sameStyleTag(acc.styleTag, u.styleTag))) {
                    out.add(acc);
                    acc = new Unit();
                    acc.start = u.start;
                    acc.text = u.text;
                    acc.dialogue = false;
                    acc.styleTag = u.styleTag;
                } else {
                    acc.text = text.substring(acc.start, Math.min(u.start + u.text.length(), text.length()));
                }
            } else {
                if (acc != null) { out.add(acc); acc = null; }
                out.add(u);
            }
        }
        if (acc != null) out.add(acc);
        return out;
    }

    /** 把对话单元的模型结果转成页面标注；anchor 优先落在闭引号之后 */
    private static ModelAnnotation toAnnotation(String text, Unit u, VoiceClassifier.Result r,
                                               StyleClassifier.Result sr) {
        int end = u.start + u.text.length();
        int anchor = end;
        if (anchor < text.length() && text.charAt(anchor) == '\u201d') anchor++;
        String decision = u.decision == null ? "none" : u.decision;
        String tag;
        int kind;
        if (r == null || "none".equals(decision)) {
            tag = "未识别";
            kind = ModelAnnotation.KIND_UNCERTAIN;
        } else if ("narrator".equals(decision)) {
            tag = "旁白" + confStr(r.qcConf);
            kind = ModelAnnotation.KIND_NARRATOR;
        } else if ("uncertain".equals(decision)) {
            tag = "不确定" + confStr(r.qcConf);
            kind = ModelAnnotation.KIND_UNCERTAIN;
        } else {
            String label = u.label == null ? "苏打" : u.label;
            String g = genderChar(r.gender);
            String a = ageChar(r.age);
            String c = confStr(r.conf);
            if ("gender_fallback".equals(decision)) tag = label + c + "* " + g + "·" + a;
            else if ("lowconf".equals(decision)) tag = label + c + "低 " + g + "·" + a;
            else tag = label + c + " " + g + "·" + a;
            kind = "冰糖".equals(label) ? ModelAnnotation.KIND_FEMALE : ModelAnnotation.KIND_MALE;
        }
        if (sr != null) tag = tag + " | " + styleTag(sr);
        return new ModelAnnotation(u.start, end, anchor, tag, kind);
    }

    /** 新表演模型结果：情感+置信度 / 强弱 / 快慢 */
    private static String styleTag(StyleClassifier.Result sr) {
        return sr.emotion + confStr(sr.emotionConf) + " " + sr.intensity + " " + sr.pace;
    }

    /** 表演模型用的前后上下文（宽上下文训练：单侧约 255 字，换行归一成空格） */
    private static final int STYLE_CTX_CHARS = 255;

    private static String styleBefore(String text, Unit u) {
        if (text == null || u == null) return "";
        int start = Math.max(0, Math.min(u.start, text.length()));
        int a = Math.max(0, start - STYLE_CTX_CHARS);
        return normalizeCtx(text.substring(a, start));
    }

    private static String styleAfter(String text, Unit u) {
        if (text == null || u == null) return "";
        int end = Math.min(text.length(), u.start + u.text.length());
        int b = Math.min(text.length(), end + STYLE_CTX_CHARS);
        return normalizeCtx(text.substring(end, b));
    }

    private static String normalizeCtx(String s) {
        if (s == null) return "";
        return s.replace('\r', ' ').replace('\n', ' ').replace('\u3000', ' ').trim();
    }

    /** 取当前小段前后相邻小段作为旧版表演模型上下文（MiniRBT 短上下文，保留兼容） */
    private static String neighborContext(List<Unit> units, int idx, int dir) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = idx + dir; i >= 0 && i < units.size() && count < 2; i += dir) {
            String t = units.get(i).text;
            if (t == null || t.isEmpty()) continue;
            if (dir < 0) {
                if (sb.length() > 0) sb.insert(0, ' ');
                sb.insert(0, t);
            } else {
                if (sb.length() > 0) sb.append(' ');
                sb.append(t);
            }
            count++;
        }
        return sb.toString();
    }

    private static String confStr(float v) {
        return String.format(java.util.Locale.ROOT, "%.2f", v);
    }

    private static String genderChar(String g) {
        if ("male".equals(g)) return "男";
        if ("female".equals(g)) return "女";
        return "未";
    }

    private static String ageChar(String a) {
        if ("child".equals(a)) return "幼";
        if ("youth".equals(a)) return "青";
        if ("middle".equals(a)) return "中";
        if ("old".equals(a)) return "老";
        return "未";
    }

    /** 从当前段落里尽量抽出说话人名字（引号前后 60 字内找 XX说道/XX笑道/XX问道...） */
    private static String speakerKey(String para, String quote) {
        if (para == null || para.isEmpty()) return null;
        String key = "“" + quote + "”";
        int qi = para.indexOf(key);
        int qlen = key.length();
        if (qi < 0) {
            qi = para.indexOf(quote);
            qlen = quote.length();
        }
        if (qi < 0) return null;
        String pre = para.substring(Math.max(0, qi - 60), qi);
        String post = para.substring(Math.min(para.length(), qi + qlen),
                Math.min(para.length(), qi + qlen + 60));
        String name = lastSpeaker(pre);
        if (name == null) name = firstSpeaker(post);
        return name;
    }

    private static String lastSpeaker(String s) {
        if (s == null || s.isEmpty()) return null;
        Matcher m = SPEAKER_PAT.matcher(s);
        String last = null;
        while (m.find()) {
            String n = cleanSpeaker(m.group(1));
            if (n != null) last = n;
        }
        return last;
    }

    private static String firstSpeaker(String s) {
        if (s == null || s.isEmpty()) return null;
        Matcher m = SPEAKER_PAT.matcher(s);
        while (m.find()) {
            String n = cleanSpeaker(m.group(1));
            if (n != null) return n;
        }
        return null;
    }

    private static String cleanSpeaker(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() < 2 || s.length() > 4) return null;
        if (SPEAKER_STOP.contains(s)) return null;
        if (s.contains("说") || s.contains("道") || s.contains("问") || s.contains("喊") || s.contains("笑")) return null;
        return s;
    }

    private static boolean femaleCue(String para, String quote) {
        String s = ((para == null ? "" : para) + " " + (quote == null ? "" : quote));
        return FEMALE_CUE.matcher(s).find();
    }

    private static boolean maleCue(String para, String quote) {
        String s = ((para == null ? "" : para) + " " + (quote == null ? "" : quote));
        return MALE_CUE.matcher(s).find();
    }

    /** 类别 → 预置音色（新模型直接输出 冰糖/苏打，同时兼容旧标签；女声统一用冰糖） */
    static String voiceForLabel(String label) {
        if (label == null) return MALE_VOICE;
        switch (label) {
            case "冰糖":
            case "茉莉":
            case "女性":
            case "幼儿女性":
            case "青年女性":
            case "老年女性": return FEMALE_VOICE;
            default: return MALE_VOICE;
        }
    }

    /** 该段所在整段文字（按换行取段落），供分类模型输入 */
    private static String paragraphAround(String text, Unit u) {
        int a = Math.max(0, Math.min(u.start, text.length()));
        int b = Math.min(text.length(), u.start + u.text.length());
        while (a > 0 && text.charAt(a - 1) != '\n') a--;
        while (b < text.length() && text.charAt(b) != '\n') b++;
        return text.substring(a, b);
    }

    /** 音色模型用的宽上下文：围绕当前引文取约 460 字，并对齐到行边界（与宽上下文训练一致） */
    private static String voiceContext(String text, Unit u) {
        int len = text.length();
        int a = Math.max(0, Math.min(u.start, len) - 230);
        int b = Math.min(len, u.start + u.text.length() + 230);
        while (a > 0 && text.charAt(a - 1) != '\n') a--;
        while (b < len && text.charAt(b) != '\n') b++;
        return text.substring(a, b);
    }

    /** 低置信关键词兜底用的更宽上下文：当前段 + 上一段（引号单独成段时也能看到上一段的描述） */
    private static String cueContext(String text, Unit u) {
        int a = Math.max(0, Math.min(u.start, text.length()));
        int b = Math.min(text.length(), u.start + u.text.length());
        while (a > 0 && text.charAt(a - 1) != '\n') a--;
        while (b < text.length() && text.charAt(b) != '\n') b++;
        int prevA = a;
        if (prevA > 0) {
            prevA--; // 跳过换行
            while (prevA > 0 && text.charAt(prevA - 1) != '\n') prevA--;
        }
        return text.substring(prevA, b);
    }

    /** 按引号拆：引号外→旁白，引号内→对话（去引号）；引号内 <3 字不拆 */
    static void splitByQuote(String text, int from, int to, List<Unit> out) {
        int i = from, narrStart = from;
        while (i < to) {
            if (text.charAt(i) == '\u201c') {
                int close = text.indexOf('\u201d', i + 1);
                if (close < 0 || close >= to) { i++; continue; }
                int qa = i + 1, qb = close;
                while (qb > qa && Character.isWhitespace(text.charAt(qa))) qa++;
                while (qb > qa && Character.isWhitespace(text.charAt(qb - 1))) qb--;
                if (qb - qa < 3) {
                    i = close + 1;
                    continue;
                }
                if (i > narrStart) addUnit(out, text, narrStart, i, false);
                addUnit(out, text, qa, qb, true);
                i = close + 1;
                narrStart = i;
            } else {
                i++;
            }
        }
        if (to > narrStart) addUnit(out, text, narrStart, to, false);
    }

    private static void addUnit(List<Unit> out, String text, int a, int b, boolean dialogue) {
        Unit u = makeUnit(text, a, b, dialogue);
        if (u != null) out.add(u);
    }

    private static Unit makeUnit(String text, int a, int b, boolean dialogue) {
        while (a < b && Character.isWhitespace(text.charAt(a))) a++;
        while (b > a && Character.isWhitespace(text.charAt(b - 1))) b--;
        if (b <= a) return null;
        String s = text.substring(a, b);
        if (!hasSpeakable(s)) return null;   // 纯标点/省略号/符号段不朗读
        Unit u = new Unit();
        u.text = s;
        u.start = a;
        u.dialogue = dialogue;
        return u;
    }

    /** 按句末标点/长度切段，每段尽量在句末结束且不超过 maxLen */
    static List<int[]> splitSpans(String text, int maxLen) {
        List<int[]> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        int n = text.length(), start = 0;
        while (start < n) {
            while (start < n && Character.isWhitespace(text.charAt(start))) start++;
            if (start >= n) break;
            int end = Math.min(n, start + maxLen);
            if (end < n) {
                int cut = -1;
                for (int i = end - 1; i >= start + 12; i--) {
                    char ch = text.charAt(i);
                    if ("。！？!?…；;\"".indexOf(ch) >= 0) { cut = i + 1; break; }
                }
                if (cut > start) end = cut;
            }
            int e2 = end;
            while (e2 > start && Character.isWhitespace(text.charAt(e2 - 1))) e2--;
            if (e2 > start) out.add(new int[]{start, e2});
            start = end;
        }
        // 合并相邻短段
        if (out.isEmpty()) return out;
        List<int[]> merged = new ArrayList<>();
        int[] cur = out.get(0);
        for (int i = 1; i < out.size(); i++) {
            int[] nx = out.get(i);
            if (nx[1] - cur[0] <= maxLen) cur = new int[]{cur[0], nx[1]};
            else { merged.add(cur); cur = nx; }
        }
        merged.add(cur);
        return merged;
    }

    // ---------------- 取音频 ----------------

    private void startPrefetch(final int gen) {
        Thread pool = new Thread(new Runnable() {
            @Override public void run() {
                int next = 0;
                while (alive(gen) && next < units.size()) {
                    int active = 0;
                    synchronized (fetchers) {
                        for (int i = fetchers.size() - 1; i >= 0; i--) {
                            Thread th = fetchers.get(i);
                            if (!th.isAlive()) fetchers.remove(i);
                            else active++;
                        }
                    }
                    if (active >= 2) { sleepQuiet(30); continue; }
                    startFetch(next++, gen);
                }
            }
        }, "tts-prefetch");
        pool.setDaemon(true);
        pool.start();
    }

    private void startFetch(final int seg, final int gen) {
        if (seg < 0 || seg >= units.size()) return;
        final LinkedBlockingQueue<byte[]> q = queues.get(seg);
        final boolean[] done = doneFlags.get(seg);
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (!alive(gen)) return;
                    try {
                        fetchOnce(seg, gen, q);
                    } catch (Throwable first) {
                        if (!alive(gen)) return;
                        q.clear();
                        sleepQuiet(800);
                        if (!alive(gen)) return;
                        fetchOnce(seg, gen, q);
                    }
                } catch (Throwable e) {
                    if (alive(gen)) fail(gen, e);
                } finally {
                    done[0] = true;
                }
            }
        }, "tts-fetch-" + seg);
        fetchers.add(t);
        t.start();
    }

    /** 文本是否含有可朗读的字符（中英文/数字）；纯标点、省略号、破折号等返回 false */
    static boolean hasSpeakable(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) return true;
        }
        return false;
    }

    private static boolean sameStyleTag(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** 表演模型结果 -> MiMo 行内标签（低阈值保留多样性） */
    private static String renderStyleTag(StyleClassifier.Result sr) {
        if (sr == null) return "";
        java.util.List<String> tags = new ArrayList<>();
        if (sr.emotionConf >= 0.25f && sr.emotion != null && !sr.emotion.isEmpty()) tags.add(sr.emotion);
        if (sr.paceConf >= 0.40f) {
            if ("慢".equals(sr.pace)) tags.add("语速缓慢");
            else if ("快".equals(sr.pace)) tags.add("语速偏快");
        }
        if (sr.intensityConf >= 0.50f) {
            if ("强".equals(sr.intensity)) tags.add("提高音量");
            else if ("弱".equals(sr.intensity)) tags.add("轻声");
        }
        if (tags.isEmpty()) return "";
        return "(" + String.join(" ", tags) + ")";
    }

    /** 朗读时把表演标签拼在正文前（旁白去双引号后再拼） */
    static String speakTextWithStyle(Unit u) {
        String t = speakText(u);
        if (u == null || u.styleTag == null || u.styleTag.isEmpty()) return t;
        return u.styleTag + t;
    }

    /** 旁白朗读时去掉双引号（TTS 对引号会插入奇怪间隔）；对话单元保留原样 */
    static String speakText(Unit u) {
        if (u == null) return "";
        if (u.dialogue) return u.text;
        String s = u.text.replace("\u201c", "").replace("\u201d", "");
        return s.trim().isEmpty() ? u.text : s;
    }

    private void fetchOnce(int seg, int gen, LinkedBlockingQueue<byte[]> q) throws Exception {
        Unit u = units.get(seg);
        fetchStream(speakTextWithStyle(u), u.voice, q, gen);
    }

    private void fetchStream(String text, String voice, LinkedBlockingQueue<byte[]> q, int gen) throws Exception {
        String payload = "{\"model\":\"" + MODEL + "\",\"messages\":[{\"role\":\"assistant\",\"content\":"
                + jsonStr(text) + "}],\"audio\":{\"format\":\"pcm16\",\"voice\":" + jsonStr(voice == null ? NARRATOR_VOICE : voice)
                + "},\"stream\":true}";

        HttpURLConnection conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        conns.add(conn);
        try {
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(120000);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setDoOutput(true);
            byte[] data = payload.getBytes(StandardCharsets.UTF_8);
            OutputStream os = conn.getOutputStream();
            os.write(data);
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            if (code != 200) {
                InputStream es = conn.getErrorStream();
                String msg = "";
                if (es != null) {
                    BufferedReader er = new BufferedReader(new InputStreamReader(es, StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String ln;
                    while ((ln = er.readLine()) != null) sb.append(ln);
                    er.close();
                    msg = sb.toString();
                }
                throw new IllegalStateException("HTTP " + code + (msg.isEmpty() ? "" : ": " + msg.substring(0, Math.min(200, msg.length()))));
            }

            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            boolean gotAudio = false;
            try {
                String ln;
                while ((ln = br.readLine()) != null && alive(gen)) {
                    if (ln.isEmpty()) continue;
                    String s = ln.startsWith("data:") ? ln.substring(5).trim() : ln.trim();
                    if (s.isEmpty() || "[DONE]".equals(s)) continue;
                    int lb = s.indexOf('{');
                    if (lb < 0) continue;
                    try {
                        java.util.Map<String, Object> o = Json.obj(Json.parse(s.substring(lb)));
                        if (o == null) continue;
                        if (o.containsKey("error")) throw new IllegalStateException(String.valueOf(o.get("error")));
                        List<Object> ch = Json.arr(o.get("choices"));
                        if (ch == null || ch.isEmpty()) continue;
                        java.util.Map<String, Object> delta = Json.obj(Json.obj(ch.get(0)).get("delta"));
                        if (delta == null) continue;
                        java.util.Map<String, Object> ad = Json.obj(delta.get("audio"));
                        if (ad == null) continue;
                        String b64 = Json.str(ad, "data", "");
                        if (b64.isEmpty()) continue;
                        byte[] pcm = Base64.getDecoder().decode(b64);
                        if (pcm.length > 0) { q.add(pcm); gotAudio = true; }
                    } catch (RuntimeException ignored) {
                        // 单条事件解析失败忽略（分片里可能有不完整 JSON）
                    }
                }
            } catch (java.io.IOException io) {
                // 读到一半连接被重置：已拿到音频就当作本段结束；没拿到则抛给外层重试
                if (alive(gen) && !gotAudio) throw io;
            }
            try { br.close(); } catch (Throwable ignored) {}
        } finally {
            conns.remove(conn);
            try { conn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static String jsonStr(String s) {
        if (s == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    // ---------------- 播放 ----------------

    private void playLoop(final int gen) {
        try {
            AudioFormat fmt = new AudioFormat(SR, 16, 1, true, false);
            SourceDataLine l;
            try {
                l = AudioSystem.getSourceDataLine(fmt);
                l.open(fmt, SR * 2 / 2);
                l.start();
            } catch (Throwable e) {
                throw new IllegalStateException("无法打开音频输出：" + e.getMessage());
            }
            line = l;

            long totalFrames = 0;
            int lastProgress = -1;
            boolean spoken = false;

            for (int seg = 0; seg < units.size() && alive(gen); seg++) {
                LinkedBlockingQueue<byte[]> q = queues.get(seg);
                boolean[] done = doneFlags.get(seg);
                Unit u = units.get(seg);
                long unitStartFrame = totalFrames;
                long unitFrames = 0;
                while (alive(gen)) {
                    if (paused) { sleepQuiet(40); continue; }
                    byte[] chunk = q.poll(60, TimeUnit.MILLISECONDS);
                    lastProgress = reportProgress(l, u, unitStartFrame, unitFrames, lastProgress, gen);
                    if (chunk == null) {
                        if (done[0]) break;
                        continue;
                    }
                    if (!spoken) {
                        spoken = true;
                        if (state == S_WORKING) {
                            state = S_PLAYING;
                            fireState(S_PLAYING);
                        }
                    }
                    int off = 0;
                    while (off < chunk.length && alive(gen)) {
                        while (paused && alive(gen)) sleepQuiet(30);
                        if (!alive(gen)) break;
                        int n = Math.min(4096, chunk.length - off);
                        l.write(chunk, off, n);
                        off += n;
                        unitFrames += n / 2;
                    }
                    lastProgress = reportProgress(l, u, unitStartFrame, unitFrames, lastProgress, gen);
                }
                totalFrames += unitFrames;
                int endOff = baseOffset + u.start + u.text.length();
                if (endOff > lastProgress) { fireProgress(endOff); lastProgress = endOff; }
                // 单元间的静音停顿：标题后 450ms / 换段落后 320ms / 章末 300ms
                int gapMs = u.gapAfterMs;
                if (gapMs > 0 && alive(gen)) {
                    int gapBytes = gapMs * SR * 2 / 1000;
                    byte[] silence = new byte[Math.min(gapBytes, 8192)];
                    int left = gapBytes;
                    while (left > 0 && alive(gen)) {
                        int chunkLen = Math.min(left, silence.length);
                        while (paused && alive(gen)) sleepQuiet(30);
                        if (!alive(gen)) break;
                        l.write(silence, 0, chunkLen);
                        left -= chunkLen;
                    }
                    totalFrames += gapBytes / 2;
                }
            }

            if (alive(gen)) {
                try { l.drain(); } catch (Throwable ignored) {}
            }
            closeLine();
            if (alive(gen)) {
                state = S_IDLE;
                fireProgress(baseOffset + (units.isEmpty() ? 0 : lastUnitEnd()));
                fireState(S_IDLE);
                fireDone();
            }
        } catch (Throwable e) {
            if (alive(gen)) fail(gen, e);
            else closeLine();
        }
    }

    private int lastUnitEnd() {
        List<Unit> u = units;
        if (u == null || u.isEmpty()) return 0;
        Unit last = u.get(u.size() - 1);
        return last.start + last.text.length();
    }

    /** 按 SourceDataLine 播放头在单元内的比例回报进度（读完才到末尾） */
    private int reportProgress(SourceDataLine l, Unit u, long unitStartFrame, long framesWritten, int last, int gen) {
        if (!alive(gen) || l == null || framesWritten <= 0) return last;
        long head = l.getLongFramePosition();
        if (head <= unitStartFrame) return last;
        float frac = Math.min(1f, (head - unitStartFrame) / (float) framesWritten);
        int g = baseOffset + u.start + (int) (frac * u.text.length());
        if (g > last) { fireProgress(g); return g; }
        return last;
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
