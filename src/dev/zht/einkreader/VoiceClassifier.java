package dev.zht.einkreader;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * 说话人音色分类：MiniRBT-H256 多任务模型（ONNX int8，resources/tts/model_int8.onnx）。
 * 与安卓端同一份模型与输入模板：【“目标引文”】 整段上下文 + " 目标引文：引文"。
 */
final class VoiceClassifier {
    static final String[] LABELS = {"幼儿女性", "幼儿男性", "青年男性", "青年女性", "老年男性", "老年女性", "非角色", "未知"};
    private static final int MAX_LEN = 256;

    static final class Result {
        String label;
        float conf;
        String quoteClass;   // dialogue / non_dialogue / uncertain
    }

    private final BertTokenizer tok;
    private final OrtEnvironment env;
    private final OrtSession session;
    private static VoiceClassifier inst;

    private VoiceClassifier() throws Exception {
        try (InputStream vin = VoiceClassifier.class.getResourceAsStream("/tts/vocab.txt")) {
            if (vin == null) throw new Exception("缺少 /tts/vocab.txt");
            tok = new BertTokenizer(vin);
        }
        env = OrtEnvironment.getEnvironment();
        try (InputStream min = VoiceClassifier.class.getResourceAsStream("/tts/model_int8.onnx")) {
            if (min == null) throw new Exception("缺少 /tts/model_int8.onnx");
            byte[] buf = readAll(min);
            session = env.createSession(buf, new OrtSession.SessionOptions());
        }
    }

    static synchronized VoiceClassifier get() {
        if (inst == null) {
            try {
                inst = new VoiceClassifier();
            } catch (Throwable e) {
                inst = null;
            }
        }
        return inst;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(12 * 1024 * 1024);
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        in.close();
        return bos.toByteArray();
    }

    /** 判断段落里目标引文属于哪类音色；para 为原始段落（含引号），quote 为引号内文本 */
    Result classify(String para, String quote) {
        if (session == null || tok == null) return null;
        String marked = buildMarked(para, quote);
        String input = (marked + " 目标引文：" + quote).replaceAll("\\s+", " ").trim();
        try {
            BertTokenizer.Enc e = tok.encode(input, MAX_LEN);
            long[] shape = {1, e.len};
            OnnxTensor tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(e.ids), shape);
            OnnxTensor tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(e.mask), shape);
            Map<String, OnnxTensor> feed = new HashMap<>();
            feed.put("input_ids", tIds);
            feed.put("attention_mask", tMask);
            try (OrtSession.Result r = session.run(feed)) {
                float[] logits8 = readFloats(r.get(0));
                float[] logitsQc = readFloats(r.get(3));
                int bi = argmax(logits8);
                int qi = argmax(logitsQc);
                Result out = new Result();
                out.label = LABELS[Math.max(0, Math.min(LABELS.length - 1, bi))];
                out.conf = softmaxAt(logits8, bi);
                out.quoteClass = qi == 0 ? "dialogue" : (qi == 1 ? "non_dialogue" : "uncertain");
                return out;
            } finally {
                tIds.close();
                tMask.close();
            }
        } catch (Throwable ex) {
            return null;
        }
    }

    private static String buildMarked(String para, String quote) {
        if (para == null) para = "";
        int i = para.indexOf("“" + quote + "”");
        if (i >= 0) return para.substring(0, i) + "【“" + quote + "”】" + para.substring(i + quote.length() + 2);
        i = para.indexOf(quote);
        if (i >= 0) return para.substring(0, i) + "【" + quote + "】" + para.substring(i + quote.length());
        return para;
    }

    private static float[] readFloats(ai.onnxruntime.OnnxValue v) {
        try {
            Object o = v.getValue();
            if (o instanceof float[][][]) return ((float[][][]) o)[0][0];
            if (o instanceof float[][]) return ((float[][]) o)[0];
            if (o instanceof float[]) return (float[]) o;
        } catch (Throwable ignored) {
        }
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
