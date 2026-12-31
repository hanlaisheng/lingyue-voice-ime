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

/** 精简拼音引擎：内置 4 万常用词词库（gz 约 250KB），精确+前缀匹配。 */
public class PinyinEngine {
    private final Map<String, String[]> dict = new HashMap<>();
    private volatile boolean loaded;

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

    /** 候选：精确匹配优先，其次前缀匹配（长词优先），去重上限 30。 */
    public List<String> candidates(String py) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (py == null || py.isEmpty()) return new ArrayList<>(out);
        String[] exact = dict.get(py);
        if (exact != null) for (String w : exact) out.add(w);
        if (py.length() >= 2 && out.size() < 30) {
            List<String[]> prefix = new ArrayList<>();
            for (Map.Entry<String, String[]> e : dict.entrySet()) {
                String k = e.getKey();
                if (k.length() > py.length() && k.startsWith(py)) prefix.add(e.getValue());
            }
            // 前缀候选取每个键的前 2 个，避免被单个音节淹没
            for (String[] ws : prefix) {
                for (int i = 0; i < Math.min(2, ws.length) && out.size() < 30; i++)
                    out.add(ws[i]);
                if (out.size() >= 30) break;
            }
        }
        List<String> list = new ArrayList<>(out);
        return list.size() > 30 ? list.subList(0, 30) : list;
    }
}
