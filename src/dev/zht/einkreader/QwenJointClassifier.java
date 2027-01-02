package dev.zht.einkreader;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.io.InputStream;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Qwen3-0.6B 联合 backbone（音色 + 表演 7 头）ONNX 分类器（int8）。
 * 模型默认路径：~/.config/eink-reader/models/qwen_joint_opt_int8.onnx
 *   （找不到时回退 qwen_joint_int8.onnx / qwen_style_int8.onnx，仅前三个头）。
 * 输入模板（与训练一致）：
 *   音色：【“目标引文”】 整段上下文 + " 目标引文：引文"
 *   表演：[类型] 对话/旁白\n[前文] ...\n[当前] ...\n[后文] ...
 * 输出 7 个头：
 *   logits_qc(3) logits_voice(3) logits_gender(3) logits_age(5)
 *   logits_emotion(7) logits_intensity(3) logits_pace(3)
 */
final class QwenJointClassifier {
    private static final int MAX_LEN = 512;
    private static final int VOICE_SUODA = 2;
    static final String[] EMOTIONS = {"平静", "开心", "愤怒", "恐惧", "悲伤", "冷漠", "紧张"};
    static final String[] INTENSITIES = {"弱", "中", "强"};
    static final String[] PACES = {"慢", "中", "快"};

    static final class Result {
        String label;
        float conf;
        String quoteClass;
        float qcConf;
        String gender;
        float genderConf;
        String age;
        float ageConf;
        String emotion;
        float emotionConf;
        String intensity;
        float intensityConf;
        String pace;
        float paceConf;
    }

    private final QwenTokenizer tok;
    private final OrtEnvironment env;
    private final OrtSession session;
    private final boolean hasVoiceHeads;
    private static QwenJointClassifier inst;
    private static boolean tried;

    private QwenJointClassifier(QwenTokenizer tok, OrtEnvironment env, OrtSession session, boolean hasVoiceHeads) {
        this.tok = tok; this.env = env; this.session = session; this.hasVoiceHeads = hasVoiceHeads;
    }

    static File modelFile() {
        String p = System.getProperty("einkreader.qwenJointModel", "");
        if (p != null && !p.trim().isEmpty()) return new File(p.trim());
        String[] names = {"qwen_joint_opt_int8.onnx", "qwen_joint_int8.onnx", "qwen_style_int8.onnx"};
        for (String n : names) {
            File f = new File(new File(Store.configDir(), "models"), n);
            if (f.isFile() && f.length() > 16L * 1024 * 1024) return f;
        }
        return new File(new File(Store.configDir(), "models"), "qwen_joint_opt_int8.onnx");
    }

    /** 模型不存在/加载失败返回 null，调用方回退 MiniRBT。 */
    static synchronized QwenJointClassifier tryLoad() {
        if (tried) return inst;
        tried = true;
        try {
            File model = modelFile();
            if (!model.isFile() || model.length() < 1024 * 1024) return null;
            QwenTokenizer tok;
            try (InputStream vin = QwenJointClassifier.class.getResourceAsStream("/tts/qwen/vocab.json");
                 InputStream min = QwenJointClassifier.class.getResourceAsStream("/tts/qwen/merges.txt")) {
                if (vin == null || min == null) return null;
                tok = new QwenTokenizer(vin, min);
            }
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            OrtSession session = env.createSession(model.getAbsolutePath(), new OrtSession.SessionOptions());
            int outN = session.getOutputNames().size();
            boolean voice = outN >= 7;
            // 若只有 3 个输出（旧 qwen_style），包装成「仅表演」：voiceHeads=false
            inst = new QwenJointClassifier(tok, env, session, voice);
            return inst;
        } catch (Throwable e) {
            return null;
        }
    }

    static boolean available() { return tryLoad() != null; }

    static String buildVoiceInput(String para, String quote) {
        if (para == null) para = "";
        String key = "\u201c" + quote + "\u201d";
        int i = para.indexOf(key);
        String marked;
        if (i >= 0) marked = para.substring(0, i) + "\u3010" + key + "\u3011" + para.substring(i + key.length());
        else {
            int j = para.indexOf(quote);
            marked = j >= 0 ? para.substring(0, j) + "\u3010" + quote + "\u3011" + para.substring(j + quote.length()) : para;
        }
        String s = marked + " \u76ee\u6807\u5f15\u6587\uff1a" + quote;
        return s.replaceAll("[ \\t\\n\\u000b\\f\\r]+", " ").trim();
    }

    static String buildStyleInput(boolean dialogue, String before, String current, String after) {
        StringBuilder sb = new StringBuilder();
        sb.append("[\u7c7b\u578b] ").append(dialogue ? "\u5bf9\u8bdd" : "\u65c1\u767d");
        if (before != null && !before.trim().isEmpty()) sb.append("\n[\u524d\u6587] ").append(before.trim());
        sb.append("\n[\u5f53\u524d] ").append(current == null ? "" : current.trim());
        if (after != null && !after.trim().isEmpty()) sb.append("\n[\u540e\u6587] ").append(after.trim());
        return sb.toString();
    }

    /** 一次 forward 同时算音色 + 表演（需要 7 头模型）；旧模型只返回表演。 */
    Result classifyBoth(String voiceInput, boolean dialogue, String before, String current, String after) {
        String styleText = buildStyleInput(dialogue, before, current, after);
        Result r = run(styleText);
        if (r != null && hasVoiceHeads && voiceInput != null && !voiceInput.isEmpty()) {
            Result vr = run(voiceInput);
            if (vr != null) {
                r.label = vr.label; r.conf = vr.conf;
                r.quoteClass = vr.quoteClass; r.qcConf = vr.qcConf;
                r.gender = vr.gender; r.genderConf = vr.genderConf;
                r.age = vr.age; r.ageConf = vr.ageConf;
            }
        }
        return r;
    }

    private Result run(String text) {
        List<Integer> ids = tok.encode(text, MAX_LEN);
        if (ids.isEmpty()) return null;
        long[] arr = new long[ids.size()];
        long[] mask = new long[ids.size()];
        for (int i = 0; i < ids.size(); i++) { arr[i] = ids.get(i); mask[i] = 1; }
        long[] shape = {1, ids.size()};
        OnnxTensor tIds = null, tMask = null;
        try {
            tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(arr), shape);
            tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(mask), shape);
            Map<String, OnnxTensor> feed = new HashMap<>();
            feed.put("input_ids", tIds);
            feed.put("attention_mask", tMask);
            try (OrtSession.Result res = session.run(feed)) {
                Result out = new Result();
                int n = res.size();
                if (hasVoiceHeads && n >= 7) {
                    float[] lqc = readFloats(res.get(0));
                    float[] lvoice = readFloats(res.get(1));
                    float[] lgender = readFloats(res.get(2));
                    float[] lage = readFloats(res.get(3));
                    float[] lemo = readFloats(res.get(4));
                    float[] lint = readFloats(res.get(5));
                    float[] lpace = readFloats(res.get(6));
                    fillVoice(out, lqc, lvoice, lgender, lage);
                    fillStyle(out, lemo, lint, lpace);
                } else if (n >= 3) {
                    fillStyle(out, readFloats(res.get(0)), readFloats(res.get(1)), readFloats(res.get(2)));
                } else return null;
                return out;
            } finally {
                if (tIds != null) try { tIds.close(); } catch (Throwable ignored) {}
                if (tMask != null) try { tMask.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable e) {
            return null;
        }
    }

    private static void fillVoice(Result out, float[] lqc, float[] lvoice, float[] lgender, float[] lage) {
        int qi = argmax(lqc), vi = argmax(lvoice), gi = argmax(lgender), ai = argmax(lage);
        out.label = vi == VOICE_SUODA ? "\u82cf\u6253" : "\u51b0\u7cd6";
        out.conf = softmaxAt(lvoice, vi);
        out.quoteClass = qi == 0 ? "dialogue" : (qi == 1 ? "non_dialogue" : "uncertain");
        out.qcConf = softmaxAt(lqc, qi);
        out.gender = gi == 0 ? "male" : (gi == 1 ? "female" : "unknown");
        out.genderConf = softmaxAt(lgender, gi);
        out.age = ai == 0 ? "child" : ai == 1 ? "youth" : ai == 2 ? "middle" : ai == 3 ? "old" : "unknown";
        out.ageConf = softmaxAt(lage, ai);
    }

    private static void fillStyle(Result out, float[] lemo, float[] lint, float[] lpace) {
        int ei = argmax(lemo), ii = argmax(lint), pi = argmax(lpace);
        out.emotion = labelAt(EMOTIONS, ei, "\u5e73\u9759");
        out.emotionConf = softmaxAt(lemo, ei);
        out.intensity = labelAt(INTENSITIES, ii, "\u4e2d");
        out.intensityConf = softmaxAt(lint, ii);
        out.pace = labelAt(PACES, pi, "\u4e2d");
        out.paceConf = softmaxAt(lpace, pi);
    }

    /** 批量（按 4 条一批）：音色与表演各自批量，返回结果列表（失败项为 null） */
    List<Result> runBatch(List<String> texts) {
        List<Result> out = new ArrayList<>();
        if (texts == null || texts.isEmpty()) return out;
        List<List<Integer>> encs = new ArrayList<>();
        int maxLen = 0;
        for (String t : texts) {
            List<Integer> ids = tok.encode(t, MAX_LEN);
            if (ids.isEmpty()) ids = java.util.Collections.singletonList(0);
            encs.add(ids);
            if (ids.size() > maxLen) maxLen = ids.size();
        }
        int n = encs.size();
        long[] flat = new long[n * maxLen];
        long[] maskFlat = new long[n * maxLen];
        for (int b = 0; b < n; b++) {
            List<Integer> ids = encs.get(b);
            for (int k = 0; k < ids.size(); k++) { flat[b * maxLen + k] = ids.get(k); maskFlat[b * maxLen + k] = 1; }
        }
        long[] shape = {n, maxLen};
        OnnxTensor tIds = null, tMask = null;
        try {
            tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(flat), shape);
            tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(maskFlat), shape);
            Map<String, OnnxTensor> feed = new HashMap<>();
            feed.put("input_ids", tIds);
            feed.put("attention_mask", tMask);
            try (OrtSession.Result res = session.run(feed)) {
                int outN = res.size();
                float[][] lqc = outN >= 7 ? read2D(res.get(0)) : null;
                float[][] lvoice = outN >= 7 ? read2D(res.get(1)) : null;
                float[][] lgender = outN >= 7 ? read2D(res.get(2)) : null;
                float[][] lage = outN >= 7 ? read2D(res.get(3)) : null;
                float[][] lemo = outN >= 7 ? read2D(res.get(4)) : read2D(res.get(0));
                float[][] lint = outN >= 7 ? read2D(res.get(5)) : read2D(res.get(1));
                float[][] lpace = outN >= 7 ? read2D(res.get(6)) : read2D(res.get(2));
                for (int b = 0; b < n; b++) {
                    Result o = new Result();
                    if (hasVoiceHeads && outN >= 7) fillVoice(o, lqc[b], lvoice[b], lgender[b], lage[b]);
                    fillStyle(o, lemo[b], lint[b], lpace[b]);
                    out.add(o);
                }
            }
            return out;
        } catch (Throwable e) {
            return out;
        } finally {
            if (tIds != null) try { tIds.close(); } catch (Throwable ignored) {}
            if (tMask != null) try { tMask.close(); } catch (Throwable ignored) {}
        }
    }

    private static float[][] read2D(ai.onnxruntime.OnnxValue v) {
        try {
            Object o = v.getValue();
            if (o instanceof float[][]) return (float[][]) o;
        } catch (Throwable ignored) {}
        return new float[0][];
    }

    private static String labelAt(String[] labels, int idx, String fallback) {
        return idx >= 0 && idx < labels.length ? labels[idx] : fallback;
    }

    private static float[] readFloats(ai.onnxruntime.OnnxValue v) {
        try {
            Object o = v.getValue();
            if (o instanceof float[][][]) return ((float[][][]) o)[0][0];
            if (o instanceof float[][]) return ((float[][]) o)[0];
            if (o instanceof float[]) return (float[]) o;
        } catch (Throwable ignored) {}
        return new float[]{0f};
    }

    private static int argmax(float[] a) {
        int b = 0;
        for (int i = 1; i < a.length; i++) if (a[i] > a[b]) b = i;
        return b;
    }

    private static float softmaxAt(float[] a, int idx) {
        float mx = a[0];
        for (float v : a) if (v > mx) mx = v;
        double sum = 0, val = 0;
        for (int i = 0; i < a.length; i++) {
            double e = Math.exp(a[i] - mx);
            sum += e;
            if (i == idx) val = e;
        }
        return (float) (val / sum);
    }
}
