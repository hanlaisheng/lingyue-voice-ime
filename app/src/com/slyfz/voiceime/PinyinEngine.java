package com.slyfz.voiceime;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** 拼音引擎：整句连打分词 + 联想 + 可选模糊音。词库 gz 约 250KB。 */
public class PinyinEngine {
    private final Map<String, String[]> dict = new HashMap<>();
    private volatile boolean loaded;
    public volatile boolean fuzzy;

    public void loadAsync(Context ctx) {
        if (loaded) return;
        new Thread(() -> {
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        new GZIPInputStream(ctx.getAssets().open("pinyin.txt.gz")),
                        StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) {
                    int t = line.indexOf('\t');
                    if (t > 0) dict.put(line.substring(0, t),
                            line.substring(t + 1).split(" "));
                }
                r.close();
            } catch (Exception ignored) {}
            loaded = true;
        }).start();
    }

    public boolean ready() { return loaded; }

    /** 候选项：text 上字内容，consume 消耗的拼音长度（整句=全部，首词=前缀）。 */
    public static class Item {
        public final String text; public final int consume;
        Item(String t, int c) { text = t; consume = c; }
    }

    public List<Item> candidateItems(String py) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<Item> out = new ArrayList<>();
        if (py == null || py.isEmpty() || !loaded) return out;
        List<String> variants = new ArrayList<>();
        variants.add(py);
        if (fuzzy) variants.addAll(fuzzyVariants(py));
        for (String v : variants) {
            // 整句分词（连打长串时排第一）
            if (v.length() >= 5) {
                String sent = segment(v);
                if (sent != null && seen.add(sent)) out.add(new Item(sent, py.length()));
            }
            String[] exact = dict.get(v);
            if (exact != null) for (String w : exact)
                if (seen.add(w)) out.add(new Item(w, py.length()));
            // 首词候选：消耗前缀，剩余拼音继续拼
            if (v.length() >= 4) {
                for (int len = Math.min(v.length() - 2, 12); len >= 2; len--) {
                    String[] ws = dict.get(v.substring(0, len));
                    if (ws != null) {
                        for (int i = 0; i < Math.min(3, ws.length); i++)
                            if (seen.add(ws[i])) out.add(new Item(ws[i], len));
                        break;
                    }
                }
            }
            if (out.size() >= 30) break;
        }
        // 前缀联想补尾
        if (py.length() >= 2 && out.size() < 30) {
            for (Map.Entry<String, String[]> e : dict.entrySet()) {
                String k = e.getKey();
                if (k.length() > py.length() && k.startsWith(py)) {
                    for (int i = 0; i < Math.min(2, e.getValue().length); i++)
                        if (seen.add(e.getValue()[i]))
                            out.add(new Item(e.getValue()[i], py.length()));
                    if (out.size() >= 30) break;
                }
            }
        }
        return out.size() > 30 ? out.subList(0, 30) : out;
    }

    public List<String> candidates(String py) {
        List<String> out = new ArrayList<>();
        for (Item it : candidateItems(py)) out.add(it.text);
        return out;
    }

    /** DP 整句分词：覆盖全部拼音，偏好长词、少分词；拼不全返回 null。 */
    String segment(String py) {
        int n = py.length();
        double[] best = new double[n + 1];
        int[] from = new int[n + 1];
        String[] word = new String[n + 1];
        for (int i = 1; i <= n; i++) best[i] = -1e18;
        for (int i = 0; i < n; i++) {
            if (best[i] < -1e17) continue;
            for (int len = 1; len <= Math.min(16, n - i); len++) {
                String[] ws = dict.get(py.substring(i, i + len));
                if (ws == null) continue;
                // 长词加分，单字扣分，词频序靠前微加分
                double score = best[i] + len * 2.0 - 4.0 - (len == 1 ? 3.0 : 0);
                if (score > best[i + len]) {
                    best[i + len] = score; from[i + len] = i; word[i + len] = ws[0];
                }
            }
        }
        if (best[n] < -1e17) return null;
        StringBuilder sb = new StringBuilder();
        List<String> parts = new ArrayList<>();
        for (int i = n; i > 0; i = from[i]) parts.add(0, word[i]);
        for (String p : parts) sb.append(p);
        return sb.toString();
    }

    private List<String> fuzzyVariants(String py) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String[][] pairs = {{"zh","z"},{"ch","c"},{"sh","s"},{"z","zh"},{"c","ch"},{"s","sh"},
                {"n","l"},{"l","n"},{"r","l"},{"in","ing"},{"ing","in"},{"en","eng"},{"eng","en"},
                {"an","ang"},{"ang","an"}};
        for (String[] p : pairs) {
            int idx = py.indexOf(p[0]);
            if (idx >= 0) out.add(py.substring(0, idx) + p[1] + py.substring(idx + p[0].length()));
        }
        out.remove(py);
        return new ArrayList<>(out);
    }

    // 选词后联想下一词（常用搭配，精简内置）
    private static final Map<String, String[]> ASSOC = new HashMap<>();
    static {
        String[][] a = {
            {"我","们 想 是 要 去 在 有 觉得 知道 可以"},
            {"你","好 们 是 要 去 在 知道 觉得"},
            {"他","们 是 说 要 去 在"},
            {"她","们 是 说 要"},
            {"我们","一起 去 是 要 可以"},
            {"今天","天气 晚上 明天 上午 下午"},
            {"明天","见 早上 晚上 上午"},
            {"谢谢","你 您 大家"},
            {"请","问 你 您 稍等"},
            {"可以","吗 的 了 帮我"},
            {"没有","了 关系 问题"},
            {"什么","时候 意思 东西 事"},
            {"怎么","样 办 说 回事"},
            {"现在","就 在 是 去"},
            {"已经","好了 到了 知道"},
            {"真的","吗 是 好"},
            {"喜欢","你 吃 这个"},
            {"想","要 去 吃 说 你"},
            {"去","哪里 吃饭 上班 学校"},
            {"吃","饭 了 吗 什么"},
            {"好","的 吗 了 吧 好"},
            {"是","的 吗 不是 这样"},
            {"不","是 要 知道 好 用"},
            {"很","好 多 快 喜欢"},
            {"太","好了 多 贵 忙"},
            {"这","个 是 样 里"},
            {"那","个 是 里 么"},
            {"有","没有 什么 事 空"},
            {"在","哪里 家 吗 这"},
            {"到","了 家 哪里"},
            {"回","家 来 去 复"},
            {"看","看 到 一下 电影"},
            {"说","的 话 明白 一下"},
            {"知道","了 吗 的"},
            {"觉得","怎么样 可以 不错"},
            {"帮","我 忙 一下"},
            {"等","一下 我 会"},
            {"马上","到 来 就"},
            {"一起","去 吃饭 玩"},
            {"朋友","们 你好"},
            {"老师","好 您"},
            {"妈妈","我回来了"},
            {"生日","快乐"},
            {"新年","快乐 好"},
            {"早上","好"},
            {"晚上","好 见"},
            {"晚安","好梦"},
            {"对不起","我错了"},
            {"没关系","的"},
            {"恭喜","发财 你"},
            {"加油","努力"},
            {"工作","顺利 忙"},
            {"学习","进步 努力"},
            {"身体","健康"},
            {"万事","如意"},
            {"心想","事成"},
        };
        for (String[] e : a) ASSOC.put(e[0], e[1].split(" "));
    }

    public List<String> associations(String lastWord) {
        List<String> out = new ArrayList<>();
        if (lastWord == null) return out;
        String[] ws = ASSOC.get(lastWord);
        if (ws != null) for (String w : ws) out.add(w);
        // 尾字联想：以最后一字开头的常用词
        if (out.size() < 8 && lastWord.length() > 0) {
            String tail = lastWord.substring(lastWord.length() - 1);
            String[] tw = ASSOC.get(tail);
            if (tw != null) for (String w : tw) if (!out.contains(w)) out.add(w);
        }
        return out;
    }
}
