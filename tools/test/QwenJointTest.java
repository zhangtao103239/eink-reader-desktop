package dev.zht.einkreader;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.io.FileInputStream;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** JVM 侧验证：QwenTokenizer 分词与联合 ONNX 输出（与 Python 结果对比） */
public class QwenJointTest {
    public static void main(String[] args) throws Exception {
        String modelPath = args.length > 0 ? args[0] : "C:/Users/wuna/tmp/voice-classifier-opt/out/qwen_joint_v4_int8.onnx";
        File vocab = new File("src/resources/tts/qwen/vocab.json");
        File merges = new File("src/resources/tts/qwen/merges.txt");
        QwenTokenizer tok = new QwenTokenizer(vocab, merges);
        String para = "方媛说道：“稍后你听我命令……”";
        String quote = "稍后你听我命令……";
        String vIn = buildVoiceInput(para, quote);
        String sIn = buildStyleInput(true, "方媛说道：", quote, "");
        List<Integer> ids = tok.encode(vIn, 512);
        System.out.println("voice input: " + vIn);
        System.out.println("ids len=" + ids.size() + " first20=" + ids.subList(0, Math.min(20, ids.size())));
        List<Integer> sids = tok.encode(sIn, 512);
        System.out.println("style ids len=" + sids.size() + " first20=" + sids.subList(0, Math.min(20, sids.size())));
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        OrtSession sess = env.createSession(modelPath, new OrtSession.SessionOptions());
        for (String[] pair : new String[][]{{"voice", vIn}, {"style", sIn}}) {
            List<Integer> e = tok.encode(pair[1], 512);
            long[] a = new long[e.size()], m = new long[e.size()];
            for (int i = 0; i < e.size(); i++) { a[i] = e.get(i); m[i] = 1; }
            try (OnnxTensor ti = OnnxTensor.createTensor(env, LongBuffer.wrap(a), new long[]{1, e.size()});
                 OnnxTensor tm = OnnxTensor.createTensor(env, LongBuffer.wrap(m), new long[]{1, e.size()})) {
                Map<String, OnnxTensor> feed = new HashMap<>();
                feed.put("input_ids", ti); feed.put("attention_mask", tm);
                try (OrtSession.Result r = sess.run(feed)) {
                    String[] names = {"qc", "voice", "gender", "age", "emotion", "intensity", "pace"};
                    int[] sizes = {3, 3, 3, 5, 7, 3, 3};
                    StringBuilder sb = new StringBuilder(pair[0] + ":");
                    for (int k = 0; k < 7; k++) {
                        float[] f = ((float[][]) r.get(k).getValue())[0];
                        int best = 0;
                        for (int j = 1; j < sizes[k]; j++) if (f[j] > f[best]) best = j;
                        sb.append(' ').append(names[k]).append('=').append(best);
                    }
                    System.out.println(sb);
                }
            }
        }
        sess.close();
    }

    static String buildVoiceInput(String para, String quote) {
        String key = "\u201c" + quote + "\u201d";
        int i = para.indexOf(key);
        String marked;
        if (i >= 0) {
            marked = para.substring(0, i) + "\u3010" + key + "\u3011" + para.substring(i + key.length());
        } else {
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
}
