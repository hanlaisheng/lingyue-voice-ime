package com.slyfz.voiceime;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * 拼音引擎 v2（借鉴 Rime 思路自研，未使用其代码）：
 * 音节切分校验 + 词频加权 DP 多候选整句 + 简拼（声母首字母）+ 纠错 + 模糊音兜底。
 * 词库 gz 约 250KB，候选结果带缓存，不记录用户输入。
 */
public class PinyinEngine {
    private final Map<String, String[]> dict = new HashMap<>();
    private final Map<String, List<String>> initials = new HashMap<>(); // 简拼 -> 词
    private String[] sortedKeys = new String[0];
    private volatile boolean loaded;
    public volatile boolean fuzzy = true; // 模糊音智能兜底：精确候选在前，模糊变体只补尾部，不设开关
    private final Map<String, List<Item>> cache = new LinkedHashMap<String, List<Item>>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<Item>> e) {
            return size() > 128;
        }
    };

    // 标准拼音音节表（无声调），用于切分校验与简拼生成
    private static final Set<String> SYLLABLES = new HashSet<>(Arrays.asList((
        "a ai an ang ao ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu " +
        "ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong chou chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo " +
        "da dai dan dang dao de dei den deng di dian diao die ding diu dong dou du duan dui dun duo " +
        "e ei en eng er fa fan fang fei fen feng fo fou fu ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo " +
        "ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo " +
        "ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun " +
        "ka kai kan kang kao ke kei ken keng kong kou ku kua kuai kuan kuang kui kun kuo " +
        "la lai lan lang lao le lei leng li lia lian liang liao lie lin ling liu long lou lu luan lue lun luo lv " +
        "ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu " +
        "na nai nan nang nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nuan nue nun nuo nv " +
        "o ou pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu " +
        "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun " +
        "ran rang rao re ren reng ri rong rou ru ruan rui run ruo " +
        "sa sai san sang sao se sen seng sha shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang shui shun shuo si song sou su suan sui sun suo " +
        "ta tai tan tang tao te tei teng ti tian tiao tie ting tong tou tu tuan tui tun tuo " +
        "wa wai wan wang wei wen weng wo wu xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun " +
        "ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun " +
        "za zai zan zang zao ze zei zen zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo").split(" ")));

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
                sortedKeys = dict.keySet().toArray(new String[0]);
                Arrays.sort(sortedKeys);
                // 简拼索引：多字词按音节首字母
                for (Map.Entry<String, String[]> e : dict.entrySet()) {
                    List<String> syl = splitSyllables(e.getKey());
                    if (syl == null || syl.size() < 2) continue;
                    StringBuilder ini = new StringBuilder();
                    for (String s : syl) ini.append(s.charAt(0));
                    List<String> lst = initials.computeIfAbsent(ini.toString(), k -> new ArrayList<>());
                    for (String w : e.getValue())
                        if (!lst.contains(w)) lst.add(e.getKey().length() + "\u0001" + w);
                }
            } catch (Exception ignored) {}
            loaded = true;
        }).start();
    }

    public boolean ready() { return loaded; }

    /** 把无空格拼音切成音节（贪心长匹配+回溯），切不全返回 null。 */
    public static List<String> splitSyllables(String py) {
        List<String> out = new ArrayList<>();
        return splitRec(py, 0, out) ? out : null;
    }
    private static boolean splitRec(String py, int i, List<String> out) {
        if (i == py.length()) return true;
        for (int len = Math.min(6, py.length() - i); len >= 1; len--) {
            String s = py.substring(i, i + len);
            if (SYLLABLES.contains(s)) {
                out.add(s);
                if (splitRec(py, i + len, out)) return true;
                out.remove(out.size() - 1);
            }
        }
        return false;
    }
    /** 候选栏显示用：ni'hao 式切分。 */
    public static String displaySplit(String py) {
        List<String> syl = splitSyllables(py);
        if (syl == null) return py;
        return String.join("'", syl);
    }

    public static class Item {
        public final String text; public final int consume;
        Item(String t, int c) { text = t; consume = c; }
    }

    /** 词得分：词越长、词频序越靠前越高；单字扣分。 */
    private static final Set<String> COMMON = new HashSet<>(Arrays.asList(
        ("这个 那个 我们 你们 他们 她们 什么 怎么 可以 没有 现在 已经 真的 喜欢 知道 觉得 谢谢 你好 今天 明天 昨天 " +
         "朋友 老师 学生 学校 吃饭 回家 上班 工作 学习 手机 电脑 中国 北京 郑州 灵月 时间 时候 东西 事情 问题 " +
         "一起 出去 回来 过来 起来 下去 起来 不是 就是 还是 还有 因为 所以 但是 如果 虽然 然后 而且 或者 " +
         "非常 特别 比较 已经 正在 将要 应该 需要 想要 希望 认为 发现 开始 结束 继续 完成 准备 参加 " +
         "早上 晚上 中午 下午 刚才 马上 立刻 经常 有时 一直 从来 可能 一定 大概 也许 当然 其实 " +
         "大家 自己 别人 每个 所有 一些 这些 那些 这里 那里 哪里 这样 那样 怎样 为什么 多少 几个").split(" ")));
    private static double wordScore(String word, int rank) {
        int chars = word.length();
        double s = chars * 3.0 - Math.log1p(rank) * 1.2;
        if (chars == 1) s -= 2.5;
        if (COMMON.contains(word)) s += 2.2;
        return s;
    }

    public List<Item> candidateItems(String py) {
        if (py == null || py.isEmpty() || !loaded) return new ArrayList<>();
        String key = py + (fuzzy ? "|f" : "");
        synchronized (cache) {
            List<Item> hit = cache.get(key);
            if (hit != null) return hit;
        }
        List<Item> out = computeCandidates(py);
        synchronized (cache) { cache.put(key, out); }
        return out;
    }

    private List<Item> computeCandidates(String py) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<Item> out = new ArrayList<>();
        List<String> variants = new ArrayList<>();
        variants.add(py);
        if (fuzzy) variants.addAll(fuzzyVariants(py));

        for (String v : variants) {
            boolean isMain = v.equals(py);
            // 1) 精确词与整句：短串精确优先，长串整句优先
            String[] exact = dict.get(v);
            if (v.length() < 7 && exact != null) for (String w : exact)
                if (seen.add(w)) out.add(new Item(w, py.length()));
            if (v.length() >= 5) {
                for (String sent : segmentKBest(v, isMain ? 5 : 2))
                    if (seen.add(sent)) out.add(new Item(sent, py.length()));
            }
            if (v.length() >= 7 && exact != null) for (String w : exact)
                if (seen.add(w)) out.add(new Item(w, py.length()));
            // 3) 首词候选：多个前缀长度都给，消耗前缀剩余继续拼
            if (v.length() >= 4) {
                for (int len = Math.min(v.length() - 1, 14); len >= 2; len--) {
                    String[] ws = dict.get(v.substring(0, len));
                    if (ws == null) continue;
                    // 前缀本身须能切成完整音节，避免乱切
                    if (splitSyllables(v.substring(0, len)) == null) continue;
                    for (int i = 0; i < Math.min(2, ws.length); i++)
                        if (seen.add(ws[i])) out.add(new Item(ws[i], len));
                    if (out.size() >= 24) break;
                }
            }
            if (out.size() >= 30) break;
        }

        // 4) 简拼：声母首字母（如 nh -> 你好，zg -> 中国）
        if (py.length() >= 2 && out.size() < 30) {
            List<String> jp = initials.get(py);
            if (jp != null) {
                List<String> sorted = new ArrayList<>(jp);
                sorted.sort(Comparator.comparingInt(
                        x -> Integer.parseInt(x.substring(0, x.indexOf(1)))));
                for (String x : sorted) {
                    String w = x.substring(x.indexOf(1) + 1);
                    if (seen.add(w)) out.add(new Item(w, py.length()));
                    if (out.size() >= 12) break;
                }
            }
        }
        // 5) 前缀补全（二分查找，不再全表扫描）
        if (py.length() >= 2 && out.size() < 30) {
            int idx = Arrays.binarySearch(sortedKeys, py);
            if (idx < 0) idx = -idx - 1;
            List<Item> completions = new ArrayList<>();
            for (int i = idx; i < sortedKeys.length && completions.size() < 40; i++) {
                String k = sortedKeys[i];
                if (!k.startsWith(py)) break;
                if (k.length() == py.length()) continue;
                String[] ws = dict.get(k);
                if (ws != null && ws.length > 0)
                    completions.add(new Item(ws[0], py.length()));
            }
            completions.sort(Comparator.comparingInt((Item it) -> -it.text.length()));
            for (Item it : completions) {
                if (seen.add(it.text)) out.add(it);
                if (out.size() >= 30) break;
            }
        }
        // 6) 纠错兜底：无候选或候选太少时试常见错拼
        if (out.size() < 3) {
            for (String v : typoVariants(py)) {
                String[] ws = dict.get(v);
                if (ws != null) for (String w : ws)
                    if (seen.add(w)) out.add(new Item(w, py.length()));
                if (v.length() >= 5)
                    for (String sent : segmentKBest(v, 2))
                        if (seen.add(sent)) out.add(new Item(sent, py.length()));
                if (out.size() >= 12) break;
            }
        }
        return out.size() > 30 ? new ArrayList<>(out.subList(0, 30)) : out;
    }

    /** Beam 整句分词，返回 top-k 不同整句。 */
    List<String> segmentKBest(String py, int k) {
        int n = py.length();
        // beam[pos] = 该位置 top 路径 (score, text)
        @SuppressWarnings("unchecked")
        List<Object[]>[] beam = new List[n + 1];
        for (int i = 0; i <= n; i++) beam[i] = new ArrayList<>();
        beam[0].add(new Object[]{0.0, ""});
        for (int i = 0; i < n; i++) {
            if (beam[i].isEmpty()) continue;
            for (int len = 1; len <= Math.min(18, n - i); len++) {
                String sub = py.substring(i, i + len);
                String[] ws = dict.get(sub);
                if (ws == null) continue;
                if (len > 1 && splitSyllables(sub) == null) continue;
                for (int r = 0; r < Math.min(3, ws.length); r++) {
                    double wsScore = wordScore(ws[r], r) - 3.2; // 每词固定成本，偏好少分词
                    for (Object[] path : beam[i]) {
                        double s = (Double) path[0] + wsScore;
                        beam[i + len].add(new Object[]{s, (String) path[1] + ws[r]});
                    }
                }
            }
            // 剪枝：每个位置只留 top 8
            for (int j = i + 1; j <= n; j++) prune(beam[j], 8);
        }
        prune(beam[n], k * 2);
        List<String> out = new ArrayList<>();
        for (Object[] p : beam[n]) {
            String t = (String) p[1];
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
            if (out.size() >= k) break;
        }
        return out;
    }
    private void prune(List<Object[]> list, int keep) {
        if (list.size() <= keep) {
            list.sort((a, b) -> Double.compare((Double) b[0], (Double) a[0]));
            return;
        }
        list.sort((a, b) -> Double.compare((Double) b[0], (Double) a[0]));
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<Object[]> kept = new ArrayList<>();
        for (Object[] p : list) {
            if (seen.add((String) p[1])) kept.add(p);
            if (kept.size() >= keep) break;
        }
        list.clear(); list.addAll(kept);
    }

    /** 常见错拼纠正：相邻换位、重复字母、漏 h、agn/ang 等。 */
    private List<String> typoVariants(String py) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (int i = 0; i + 1 < py.length(); i++) { // 相邻换位
            if (py.charAt(i) != py.charAt(i + 1))
                out.add(py.substring(0, i) + py.charAt(i + 1) + py.charAt(i) + py.substring(i + 2));
        }
        for (int i = 0; i + 1 < py.length(); i++) // 重复字母去一
            if (py.charAt(i) == py.charAt(i + 1))
                out.add(py.substring(0, i) + py.substring(i + 1));
        String[][] fixes = {{"agn","ang"},{"egn","eng"},{"ign","ing"},{"onh","ong"},
                {"z","zh"},{"c","ch"},{"s","sh"},{"ui","iu"},{"ie","ei"}};
        for (String[] f : fixes) {
            int idx = py.indexOf(f[0]);
            if (idx >= 0) out.add(py.substring(0, idx) + f[1] + py.substring(idx + f[0].length()));
        }
        out.remove(py);
        return new ArrayList<>(out);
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

    public List<String> candidates(String py) {
        List<String> out = new ArrayList<>();
        for (Item it : candidateItems(py)) out.add(it.text);
        return out;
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
        if (out.size() < 8 && lastWord.length() > 0) {
            String tail = lastWord.substring(lastWord.length() - 1);
            String[] tw = ASSOC.get(tail);
            if (tw != null) for (String w : tw) if (!out.contains(w)) out.add(w);
        }
        return out;
    }
}
