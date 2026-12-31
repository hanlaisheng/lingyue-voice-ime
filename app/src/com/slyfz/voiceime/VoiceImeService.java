package com.slyfz.voiceime;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 灵月语音输入法 0.5.0：蓝色二次元主题，语音优先 + 拼音/英文/符号/表情/剪贴板。 */
public class VoiceImeService extends InputMethodService {
    enum Mode { VOICE, PINYIN, EN, SYMBOL, EMOJI, CLIP, NUM }
    private Mode mode = Mode.VOICE;
    private Mode prevTextMode = Mode.PINYIN; // 符号/表情/剪贴板返回目标
    private final Runnable[] delRepeat = new Runnable[1];
    private boolean candExpanded;
    private TextView status;
    private Button mic, enterBtn, previewToggle;
    private LinearLayout content, candBar, tabBar, opsBar;
    private final Recorder recorder = new Recorder();
    private final PinyinEngine pinyin = new PinyinEngine();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean busy;
    private EditorInfo editorInfo;
    private boolean dark, caps, previewMode;
    private String composing = "";
    private String pendingVoice = null;
    private String lastPicked = null;
    private ClipboardManager clipboard;

    // 主题色
    private int cBg1, cBg2, cKey, cKeyText, cAccent, cAccent2, cMuted, cTabOn;

    public static int sourceFromPrefs(android.content.Context ctx) {
        int s = ctx.getSharedPreferences("cfg", MODE_PRIVATE)
                .getInt("source", MediaRecorder.AudioSource.MIC);
        return s == MediaRecorder.AudioSource.VOICE_RECOGNITION
                ? s : MediaRecorder.AudioSource.MIC;
    }
    public static String sourceName(int s) {
        return s == MediaRecorder.AudioSource.VOICE_RECOGNITION ? "备用" : "主用 MIC";
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
    private boolean landscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }
    private void theme() {
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            cBg1 = Color.parseColor("#0B1A2E"); cBg2 = Color.parseColor("#123152");
            cKey = Color.parseColor("#1D3A5C"); cKeyText = Color.parseColor("#EAF4FF");
            cAccent = Color.parseColor("#2E7FE8"); cAccent2 = Color.parseColor("#4FB3F7");
            cMuted = Color.parseColor("#8FB8DC"); cTabOn = Color.parseColor("#2E7FE8");
        } else {
            cBg1 = Color.parseColor("#CDE7FF"); cBg2 = Color.parseColor("#F2F9FF");
            cKey = Color.parseColor("#FFFFFF"); cKeyText = Color.parseColor("#173A5E");
            cAccent = Color.parseColor("#1E7FE8"); cAccent2 = Color.parseColor("#4FB3F7");
            cMuted = Color.parseColor("#4A7CA8"); cTabOn = Color.parseColor("#1E7FE8");
        }
    }
    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radiusDp));
        return g;
    }
    private GradientDrawable gradient(int c1, int c2, int radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    @Override public void onCreate() {
        super.onCreate();
        new Transcriber(this).cleanupDuplicates();
        SwitchNotifier.post(this);
        pinyin.loadAsync(this);
        clipboard = getSystemService(ClipboardManager.class);
        cleanupData();
        previewMode = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("preview", false);
    }
    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
        theme();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(gradient(cBg1, cBg2, 0));
        root.setPadding(dp(8), dp(6), dp(8), dp(8));

        // 状态行：头像 + 状态文字
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView avatar = new ImageView(this);
        int avId = getResources().getIdentifier("avatar_small", "drawable", getPackageName());
        if (avId != 0) avatar.setImageResource(avId);
        head.addView(avatar, new LinearLayout.LayoutParams(dp(30), dp(30)));
        status = new TextView(this);
        status.setText("灵月语音 · 按住话筒说话");
        status.setTextSize(13.5f);
        status.setTextColor(cMuted);
        status.setPadding(dp(8), 0, 0, 0);
        status.setSingleLine(true);
        head.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(head);

        // 模式标签栏
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        String[][] tabs = {{"🎤语音","VOICE"},{"拼","PINYIN"},{"EN","EN"},
                {"符号","SYMBOL"},{"😊","EMOJI"},{"剪贴","CLIP"}};
        for (String[] t : tabs) {
            Mode m = Mode.valueOf(t[1]);
            Button b = new Button(this);
            b.setText(t[0]); b.setTextSize(13); b.setAllCaps(false);
            b.setPadding(0, 0, 0, 0);
            b.setTag(m);
            b.setOnClickListener(v -> setMode(m));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(32), 1);
            p.setMargins(dp(2), dp(4), dp(2), dp(2));
            tabBar.addView(b, p);
        }
        root.addView(tabBar);

        // 候选/预览栏
        candBar = new LinearLayout(this);
        candBar.setOrientation(LinearLayout.HORIZONTAL);
        candBar.setVisibility(View.GONE);
        root.addView(candBar, new LinearLayout.LayoutParams(-1, dp(42)));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content);

        // 底栏
        LinearLayout ops = new LinearLayout(this);
        opsBar = ops;
        ops.setOrientation(LinearLayout.HORIZONTAL);
        Button switchBtn = opBtn("🌐", v -> {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.showInputMethodPicker();
        });
        switchBtn.setOnLongClickListener(v -> { switchToNextInputMethod(false); return true; });
        ops.addView(switchBtn, weight(1));
        Button space = opBtn("空格", v -> spaceKey());
        ops.addView(space, weight(3));
        ops.addView(makeDeleteBtn(), weight(1.4f));
        enterBtn = opBtn("回车", v -> enter());
        enterBtn.setBackground(gradient(cAccent, cAccent2, 12));
        enterBtn.setTextColor(Color.WHITE);
        ops.addView(enterBtn, weight(1.6f));
        root.addView(ops);

        recorder.setListener((rms, peak) -> ui.post(() -> {
            int bars = (int) Math.min(12, rms * 300);
            StringBuilder sb = new StringBuilder("录音中 ");
            for (int i = 0; i < bars; i++) sb.append("▮");
            sb.append(String.format(java.util.Locale.US, " 峰值%.3f", peak / 32768.0));
            status.setText(sb.toString());
        }));

        setMode(isPassword() ? Mode.EN : mode);
        adaptToEditor();
        return root;
    }

    private LinearLayout.LayoutParams weight(float w) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(landscape() ? 40 : 48), w);
        p.setMargins(dp(2), dp(3), dp(2), 0);
        return p;
    }

    private void setMode(Mode m) {
        if (isPassword() && m == Mode.VOICE) m = Mode.EN;
        if (mode == Mode.PINYIN || mode == Mode.EN || mode == Mode.VOICE)
            prevTextMode = mode;
        mode = m;
        if (content == null) return;
        for (int i = 0; i < tabBar.getChildCount(); i++) {
            Button b = (Button) tabBar.getChildAt(i);
            boolean on = b.getTag() == m;
            b.setBackground(on ? gradient(cAccent, cAccent2, 18) : round(cKey, 18));
            b.setTextColor(on ? Color.WHITE : cKeyText);
        }
        content.removeAllViews();
        mic = null;
        if (opsBar != null) opsBar.setVisibility(View.GONE);
        switch (m) {
            case VOICE: buildVoice(); break;
            case PINYIN: buildPinyin(); break;
            case EN: buildEn(); break;
            case SYMBOL: buildGrid(SYMBOLS, 8); break;
            case EMOJI: buildGrid(EMOJIS, 8); break;
            case CLIP: buildClip(); break;
            case NUM: buildGrid(NUMS, 5); break;
        }
        if (m == Mode.SYMBOL || m == Mode.EMOJI || m == Mode.CLIP || m == Mode.NUM) {
            LinearLayout back = new LinearLayout(this);
            Button bk = keyBtn("← 返回" + (prevTextMode == Mode.VOICE ? "语音"
                    : prevTextMode == Mode.EN ? "英文" : "拼音"));
            bk.setOnClickListener(v -> setMode(prevTextMode));
            back.addView(bk, weight(2));
            Button del2 = makeDeleteBtn();
            back.addView(del2, weight(1));
            Button ent = keyBtn(enterLabel());
            ent.setBackground(gradient(cAccent, cAccent2, 12));
            ent.setTextColor(Color.WHITE);
            ent.setOnClickListener(v -> enter());
            back.addView(ent, weight(1.4f));
            content.addView(back);
        }
        if (m == Mode.PINYIN && !composing.isEmpty()) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null && pendingVoice == null) ic.setComposingText(composing, 1);
        }
        updateCandBar();
        adaptToEditor();
    }

    // ---------- 面板 ----------
    private void buildVoice() {
        mic = new Button(this);
        mic.setText("🎤 按住说话");
        mic.setTextSize(22);
        mic.setTextColor(Color.WHITE);
        mic.setBackground(gradient(cAccent, cAccent2, 20));
        mic.setElevation(dp(4));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, dp(landscape() ? 58 : 92));
        mp.setMargins(dp(2), dp(4), dp(2), dp(4));
        content.addView(mic, mp);
        mic.setOnTouchListener((v, e) -> {
            if (busy) return true;
            if (e.getAction() == MotionEvent.ACTION_DOWN) startRec();
            else if (e.getAction() == MotionEvent.ACTION_UP
                    || e.getAction() == MotionEvent.ACTION_CANCEL) stopRec();
            return true;
        });
        LinearLayout row = new LinearLayout(this);
        previewToggle = keyBtn(previewMode ? "预览编辑：开" : "预览编辑：关");
        previewToggle.setTextSize(13);
        previewToggle.setOnClickListener(v -> {
            previewMode = !previewMode;
            getSharedPreferences("cfg", MODE_PRIVATE).edit()
                    .putBoolean("preview", previewMode).apply();
            previewToggle.setText(previewMode ? "预览编辑：开" : "预览编辑：关");
            status.setText(previewMode ? "转写后先预览，可改再上字" : "转写后直接上字");
        });
        row.addView(previewToggle, weight(2));
        for (String p : new String[]{"，","。","？","！","、"}) {
            Button b = keyBtn(p);
            b.setOnClickListener(v -> commitOrPending(p));
            row.addView(b, weight(1));
        }
        content.addView(row);
        LinearLayout quick = new LinearLayout(this);
        Button toPy = keyBtn("拼 拼音键盘");
        toPy.setOnClickListener(v -> setMode(Mode.PINYIN));
        quick.addView(toPy, weight(2));
        Button toEn = keyBtn("EN 英文");
        toEn.setOnClickListener(v -> setMode(Mode.EN));
        quick.addView(toEn, weight(1.4f));
        quick.addView(makeDeleteBtn(), weight(1));
        Button vent = keyBtn(enterLabel());
        vent.setBackground(gradient(cAccent, cAccent2, 12));
        vent.setTextColor(Color.WHITE);
        vent.setOnClickListener(v -> enter());
        quick.addView(vent, weight(1.4f));
        content.addView(quick);
        content.addView(charRow("1234567890"));
    }

    /** 标准布局：QWERTY 三行（第二行缩进，第三行左⇧右⌫）+ 底行 符/123/，/空格🎤/中英/回车。 */
    private void buildPinyin() {
        if (candExpanded && !composing.isEmpty()) { buildCandExpanded(); return; }
        candExpanded = false;
        buildQwerty(true);
    }
    /** 展开候选（参考主流输入法）：左拼音分段，中候选网格滚动，右返回/删除/重输。 */
    private void buildCandExpanded() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        // 左：拼音分段
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        String clean = composing.replace("'", "");
        java.util.List<String> syl = PinyinEngine.splitSyllables(clean);
        if (syl == null) { syl = new ArrayList<>(); syl.add(clean); }
        for (String seg : syl) {
            TextView t = new TextView(this);
            t.setText(seg); t.setTextSize(14); t.setTextColor(cMuted);
            t.setGravity(Gravity.CENTER);
            t.setBackground(round(cKey, 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), 0, 1);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            left.addView(t, lp);
        }
        panel.addView(left);
        // 中：候选网格
        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        List<PinyinEngine.Item> cands = pinyin.candidateItems(clean);
        for (int i = 0; i < cands.size(); i += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 3, cands.size()); j++) {
                PinyinEngine.Item cand = cands.get(j);
                Button b = keyBtn(cand.text);
                b.setTextSize(18);
                if (j == 0) {
                    b.setBackground(gradient(cAccent, cAccent2, 12));
                    b.setTextColor(Color.WHITE);
                }
                b.setOnClickListener(v -> { candExpanded = false; pickCandidate(cand); setMode(Mode.PINYIN); });
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(48), 1);
                bp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(b, bp);
            }
            grid.addView(row);
        }
        sv.addView(grid);
        panel.addView(sv, new LinearLayout.LayoutParams(0, -1, 1));
        // 右：返回/删除/重输
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        Button back = keyBtn("返回");
        back.setOnClickListener(v -> { candExpanded = false; setMode(Mode.PINYIN); });
        right.addView(back, new LinearLayout.LayoutParams(dp(64), 0, 1));
        Button del = makeDeleteBtn();
        right.addView(del, new LinearLayout.LayoutParams(dp(64), 0, 1));
        Button redo = keyBtn("重输");
        redo.setOnClickListener(v -> {
            composing = ""; candExpanded = false;
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.finishComposingText();
            setMode(Mode.PINYIN);
        });
        right.addView(redo, new LinearLayout.LayoutParams(dp(64), 0, 1));
        panel.addView(right);
        content.addView(panel, new LinearLayout.LayoutParams(-1, dp(landscape() ? 150 : 220)));
        status.setText("全部候选 · " + PinyinEngine.displaySplit(clean));
    }
    private void buildEn() { buildQwerty(false); }
    private void buildQwerty(boolean zh) {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            if (r == 1) row.addView(spacer(), weight(0.5f));
            if (r == 2) {
                if (zh) {
                    Button fenci = keyBtn("分词");
                    fenci.setTextSize(14);
                    fenci.setOnClickListener(v -> {
                        if (!composing.isEmpty() && !composing.endsWith("'")) {
                            composing += "'";
                            InputConnection ic = getCurrentInputConnection();
                            if (ic != null) ic.setComposingText(composing, 1);
                            updateCandBar();
                        }
                    });
                    row.addView(fenci, weight(1.4f));
                } else {
                    Button shift = keyBtn(caps ? "⇪" : "⇧");
                    shift.setOnClickListener(v -> { caps = !caps; setMode(mode); });
                    row.addView(shift, weight(1.4f));
                }
            }
            for (int i = 0; i < rows[r].length(); i++) {
                String c = rows[r].substring(i, i + 1);
                Button b = keyBtn(caps ? c.toUpperCase() : c);
                b.setTextSize(19);
                b.setOnClickListener(v -> {
                    if (zh) typePinyin(c);
                    else commitOrPending(caps ? c.toUpperCase() : c);
                });
                row.addView(b, weight(1));
            }
            if (r == 1) row.addView(spacer(), weight(0.5f));
            if (r == 2) {
                row.addView(makeDeleteBtn(), weight(1.4f));
            }
            content.addView(row);
        }
        // 底行
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        Button sym = keyBtn("符");
        sym.setOnClickListener(v -> setMode(Mode.SYMBOL));
        bottom.addView(sym, weight(1));
        Button num = keyBtn("123");
        num.setOnClickListener(v -> setMode(Mode.NUM));
        bottom.addView(num, weight(1.2f));
        Button comma = keyBtn(zh ? "，" : ",");
        comma.setOnClickListener(v -> commitOrPending(zh ? "，" : ","));
        comma.setOnLongClickListener(v -> { commitOrPending(zh ? "。" : "."); return true; });
        bottom.addView(comma, weight(1));
        Button space = keyBtn("空格 🎤");
        space.setOnClickListener(v -> spaceKey());
        space.setOnLongClickListener(v -> { setMode(Mode.VOICE); return true; });
        bottom.addView(space, weight(3));
        Button period = keyBtn(zh ? "。" : ".");
        period.setOnClickListener(v -> commitOrPending(zh ? "。" : "."));
        bottom.addView(period, weight(1));
        Button lang = keyBtn(zh ? "中/英" : "英/中");
        lang.setOnClickListener(v -> setMode(zh ? Mode.EN : Mode.PINYIN));
        bottom.addView(lang, weight(1.4f));
        Button enter = keyBtn(enterLabel());
        enter.setBackground(gradient(cAccent, cAccent2, 12));
        enter.setTextColor(Color.WHITE);
        enter.setOnClickListener(v -> enter());
        bottom.addView(enter, weight(1.6f));
        content.addView(bottom);
        if (zh) status.setText(pinyin.ready()
                ? "拼音整句连打，空格选词，长按空格语音" : "词库加载中…");
        else status.setText("英文输入，长按空格语音");
    }

    private static final String[] NUMS = {
        "1","2","3","4","5","6","7","8","9","0",
        "@","#","¥","%","&","*","-","+","=","/",
        "(",")","[","]","{","}","<",">","_","|"};
    private static final String[] SYMBOLS = {
        "，","。","？","！","、","：","；","…",
        "“","”","‘","’","（","）","【","】",
        "《","》","·","—","～","@","#","¥",
        "%","&","*","+","-","=","/","\\",
        "_","|","<",">","$","€","£","°",
        "★","☆","♥","♡","♪","✓","✗","→"};
    private static final String[] EMOJIS = {
        "😀","😁","😂","🤣","😊","😍","😘","😎",
        "🤔","😅","😭","😡","🥺","😴","🤗","🙏",
        "👍","👎","👏","💪","❤️","💙","🔥","✨",
        "🎉","🎁","🌙","⭐","🌸","🐳","🍜","☕",
        "😴","🤩","😋","🫡","👌","✌️","🙌","💯"};

    private void buildGrid(String[] items, int cols) {
        int rows = (items.length + cols - 1) / cols;
        int totalH = landscape() ? 132 : 196;
        int rowH = Math.max(36, totalH / rows);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < items.length; i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + cols, items.length); j++) {
                String s = items[j];
                Button b = keyBtn(s);
                b.setTextSize(17);
                b.setOnClickListener(v -> commitOrPending(s));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(rowH), 1);
                bp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(b, bp);
            }
            box.addView(row);
        }
        content.addView(box);
    }

    private void buildClip() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        List<String> clips = loadClips();
        if (clips.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("剪贴板为空，复制文字后点这里上字");
            t.setTextColor(cMuted); t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(20), 0, dp(20));
            box.addView(t);
        }
        for (String c : clips) {
            Button b = keyBtn(c.length() > 40 ? c.substring(0, 40) + "…" : c);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setPadding(dp(12), 0, dp(12), 0);
            b.setTextSize(14);
            b.setOnClickListener(v -> commitOrPending(c));
            
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(44));
            p.setMargins(dp(2), dp(2), dp(2), dp(2));
            box.addView(b, p);
        }
        sv.addView(box);
        content.addView(sv, new LinearLayout.LayoutParams(-1, dp(landscape() ? 132 : 196)));
        status.setText("当前剪贴板（不记录历史）");
    }

    private View spacer() { return new View(this); }
    private LinearLayout charRow(String chars) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < chars.length(); i++) {
            String c = chars.substring(i, i + 1);
            Button b = keyBtn(c);
            b.setOnClickListener(v -> commitOrPending(c));
            row.addView(b, weight(1));
        }
        return row;
    }
    private Button keyBtn(String t) {
        Button b = new Button(this);
        b.setText(t); b.setTextSize(16); b.setAllCaps(false);
        b.setTextColor(cKeyText);
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_pressed}, round(cAccent2, 12));
        sd.addState(new int[]{}, round(cKey, 12));
        b.setBackground(sd);
        b.setElevation(dp(1));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0); b.setMinimumWidth(0);
        return b;
    }
    private Button opBtn(String t, View.OnClickListener l) {
        Button b = keyBtn(t);
        b.setOnClickListener(l);
        return b;
    }

    // ---------- 候选/预览栏 ----------
    private void updateCandBar() {
        if (candBar == null) return;
        candBar.removeAllViews();
        if (pendingVoice != null) {
            candBar.setVisibility(View.VISIBLE);
            TextView t = new TextView(this);
            t.setText(pendingVoice);
            t.setTextSize(16); t.setTextColor(cKeyText);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(10), 0, dp(6), 0);
            t.setBackground(round(cKey, 12));
            candBar.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
            Button ok = keyBtn("上字");
            ok.setBackground(gradient(cAccent, cAccent2, 12));
            ok.setTextColor(Color.WHITE);
            ok.setOnClickListener(v -> { commit(pendingVoice); pendingVoice = null; updateCandBar(); });
            candBar.addView(ok, new LinearLayout.LayoutParams(dp(64), -1));
            Button cancel = keyBtn("取消");
            cancel.setOnClickListener(v -> { pendingVoice = null; updateCandBar(); });
            candBar.addView(cancel, new LinearLayout.LayoutParams(dp(64), -1));
            return;
        }
        if (mode == Mode.PINYIN) {
            pinyin.fuzzy = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("fuzzy", false);
            candBar.setVisibility(View.VISIBLE);
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button fz = keyBtn(pinyin.fuzzy ? "模糊音·开" : "模糊音·关");
            fz.setTextSize(13); fz.setPadding(dp(8), 0, dp(8), 0);
            fz.setOnClickListener(v -> {
                getSharedPreferences("cfg", MODE_PRIVATE).edit()
                        .putBoolean("fuzzy", !pinyin.fuzzy).apply();
                updateCandBar();
            });
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, -1);
            fp.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(fz, fp);
            if (!composing.isEmpty()) {
                TextView py = new TextView(this);
                py.setText(PinyinEngine.displaySplit(composing));
                py.setTextSize(15); py.setTextColor(cAccent);
                py.setGravity(Gravity.CENTER_VERTICAL);
                py.setPadding(dp(8), 0, dp(8), 0);
                row.addView(py);
                boolean firstCand = true;
                for (PinyinEngine.Item cand : pinyin.candidateItems(composing.replace("'", ""))) {
                    Button b = keyBtn(cand.text);
                    if (firstCand) {
                        b.setBackground(gradient(cAccent, cAccent2, 12));
                        b.setTextColor(Color.WHITE);
                        firstCand = false;
                    }
                    b.setTextSize(17);
                    b.setPadding(dp(12), 0, dp(12), 0);
                    b.setOnClickListener(v -> pickCandidate(cand));
                    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -1);
                    bp.setMargins(dp(2), dp(2), dp(2), dp(2));
                    row.addView(b, bp);
                }
            } else {
                for (String cand : pinyin.associations(lastPicked)) {
                    Button b = keyBtn(cand);
                    b.setTextSize(17);
                    b.setPadding(dp(12), 0, dp(12), 0);
                    b.setOnClickListener(v -> { lastPicked = cand; commitOrPending(cand); updateCandBar(); });
                    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -1);
                    bp.setMargins(dp(2), dp(2), dp(2), dp(2));
                    row.addView(b, bp);
                }
            }
            hsv.addView(row);
            candBar.addView(hsv, new LinearLayout.LayoutParams(0, -1, 1));
            if (!composing.isEmpty()) {
                Button expand = keyBtn("▼");
                expand.setTextSize(15);
                expand.setOnClickListener(v -> { candExpanded = true; setMode(Mode.PINYIN); });
                LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(dp(48), -1);
                ep.setMargins(dp(2), dp(2), dp(2), dp(2));
                candBar.addView(expand, ep);
            }
            return;
        }
        candBar.setVisibility(View.GONE);
    }

    private void typePinyin(String c) {
        composing += c;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && pendingVoice == null) ic.setComposingText(composing, 1);
        updateCandBar();
    }
    private void pickCandidate(PinyinEngine.Item cand) {
        String rest = cand.consume >= composing.length() ? ""
                : composing.substring(cand.consume);
        composing = rest;
        lastPicked = cand.text;
        InputConnection ic = getCurrentInputConnection();
        if (rest.isEmpty()) {
            commitOrPending(cand.text);
        } else if (ic != null && pendingVoice == null) {
            ic.commitText(cand.text, 1);
            ic.setComposingText(rest, 1);
        }
        updateCandBar();
    }
    private void spaceKey() {
        if (mode == Mode.PINYIN && !composing.isEmpty()) {
            List<PinyinEngine.Item> cands = pinyin.candidateItems(composing.replace("'", ""));
            if (!cands.isEmpty()) { pickCandidate(cands.get(0)); return; }
            composing = "";
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.finishComposingText();
            updateCandBar();
            return;
        }
        commitOrPending(" ");
    }

    // ---------- 剪贴板（不记录：只读当前一条，历史不落盘） ----------
    private List<String> loadClips() {
        List<String> out = new ArrayList<>();
        try {
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                ClipData cd = clipboard.getPrimaryClip();
                if (cd != null && cd.getItemCount() > 0) {
                    CharSequence cs = cd.getItemAt(0).coerceToText(this);
                    if (cs != null && cs.length() > 0) out.add(cs.toString());
                }
            }
        } catch (Exception ignored) {}
        return out;
    }
    /** 不记录数据：清旧版剪贴板历史/诊断日志/缓存，录音文件用后即删。 */
    private void cleanupData() {
        try {
            getSharedPreferences("cfg", MODE_PRIVATE).edit().remove("clips").apply();
            File ext = getExternalFilesDir(null);
            if (ext != null) {
                new File(ext, "last-rec.wav").delete();
                new File(ext, "diag.log").delete();
            }
            File cache = getCacheDir();
            if (cache != null && cache.listFiles() != null)
                for (File f : cache.listFiles()) f.delete();
            new File(getFilesDir(), "rec.wav").delete();
            new File(getFilesDir(), "diag.wav").delete();
            new File(getFilesDir(), "sample.wav").delete();
        } catch (Exception ignored) {}
    }

    // ---------- 输入 ----------
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        editorInfo = info;
        if (isPassword() && mode == Mode.VOICE) setMode(Mode.EN);
        adaptToEditor();
    }
    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        editorInfo = info;
        composing = "";
    }

    private boolean isPassword() {
        if (editorInfo == null) return false;
        int t = editorInfo.inputType;
        int variation = t & InputType.TYPE_MASK_VARIATION;
        int cls = t & InputType.TYPE_MASK_CLASS;
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || (cls == InputType.TYPE_CLASS_NUMBER
                    && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }
    private boolean isNumeric() {
        if (editorInfo == null) return false;
        int cls = editorInfo.inputType & InputType.TYPE_MASK_CLASS;
        return cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE
                || cls == InputType.TYPE_CLASS_DATETIME;
    }
    private boolean isMultiline() {
        if (editorInfo == null) return false;
        return (editorInfo.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                || (editorInfo.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
    }
    private int editorAction() {
        if (editorInfo == null) return EditorInfo.IME_ACTION_NONE;
        if ((editorInfo.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0)
            return EditorInfo.IME_ACTION_NONE;
        return editorInfo.imeOptions & EditorInfo.IME_MASK_ACTION;
    }
    private String enterLabel() {
        if (editorInfo != null && editorInfo.actionLabel != null
                && editorInfo.actionLabel.length() > 0)
            return editorInfo.actionLabel.toString();
        switch (editorAction()) {
            case EditorInfo.IME_ACTION_SEARCH: return "🔍搜索";
            case EditorInfo.IME_ACTION_SEND: return "发送";
            case EditorInfo.IME_ACTION_DONE: return "完成";
            case EditorInfo.IME_ACTION_NEXT: return "下一项";
            case EditorInfo.IME_ACTION_PREVIOUS: return "上一项";
            case EditorInfo.IME_ACTION_GO: return "前往";
            default: return "回车";
        }
    }
    private void adaptToEditor() {
        if (enterBtn != null) enterBtn.setText(enterLabel());
        if (status == null) return;
        if (isPassword()) status.setText("密码框：请打字输入");
        else if (mode == Mode.VOICE)
            status.setText(isNumeric() ? "数字框：可语音说数字" : "灵月语音 · 按住话筒说话");
    }

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }
    private void commitOrPending(String s) {
        if (pendingVoice != null) { pendingVoice += s; updateCandBar(); }
        else commit(s);
    }
    private void delete() {
        if (pendingVoice != null && !pendingVoice.isEmpty()) {
            pendingVoice = pendingVoice.substring(0, pendingVoice.length() - 1);
            if (pendingVoice.isEmpty()) pendingVoice = null;
            updateCandBar();
            return;
        }
        if (mode == Mode.PINYIN && !composing.isEmpty()) {
            composing = composing.substring(0, composing.length() - 1);
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) {
                if (composing.isEmpty()) ic.finishComposingText();
                else ic.setComposingText(composing, 1);
            }
            updateCandBar();
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.deleteSurroundingText(1, 0);
    }
    /** 删除键：点按删一字，长按加速连删（久按删词），左滑删词。学 FlorisBoard/HeliBoard。 */
    private Button makeDeleteBtn() {
        Button del = keyBtn("⌫");
        del.setTextSize(18);
        final float[] downX = new float[1];
        final long[] downT = new long[1];
        final boolean[] swiped = new boolean[1];
        del.setOnTouchListener((v, e) -> {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX[0] = e.getX(); downT[0] = System.currentTimeMillis();
                    swiped[0] = false;
                    delete();
                    delRepeat[0] = new Runnable() {
                        int count = 0;
                        @Override public void run() {
                            count++;
                            if (count > 18) deleteWord(); else delete();
                            ui.postDelayed(this, count > 8 ? 45 : 70);
                        }
                    };
                    ui.postDelayed(delRepeat[0], 380);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!swiped[0] && downX[0] - e.getX() > dp(36)) {
                        swiped[0] = true;
                        if (delRepeat[0] != null) ui.removeCallbacks(delRepeat[0]);
                        deleteWord();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (delRepeat[0] != null) ui.removeCallbacks(delRepeat[0]);
                    return true;
            }
            return false;
        });
        return del;
    }
    /** 删一个词：拼音组合中先清组合，否则删光标前连续汉字/字母串（上限 12）。 */
    private void deleteWord() {
        if (mode == Mode.PINYIN && !composing.isEmpty()) {
            composing = "";
            InputConnection ic0 = getCurrentInputConnection();
            if (ic0 != null) ic0.finishComposingText();
            updateCandBar();
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(24, 0);
        if (before == null || before.length() == 0) { delete(); return; }
        int n = 0;
        for (int i = before.length() - 1; i >= 0 && n < 12; i--) {
            char c = before.charAt(i);
            if (Character.isLetterOrDigit(c) || c > 0x2E7F) n++;
            else break;
        }
        ic.deleteSurroundingText(Math.max(1, n), 0);
    }
    private void enter() {
        if (pendingVoice != null) { commit(pendingVoice); pendingVoice = null; updateCandBar(); return; }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        int action = editorAction();
        if (!isMultiline() && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            if (ic.performEditorAction(action)) return;
        }
        boolean sent = ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
        sent &= ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        if (!sent) ic.commitText("\n", 1);
    }

    // ---------- 语音 ----------
    private void startRec() {
        if (isPassword()) return;
        recorder.audioSource = sourceFromPrefs(this);
        MicService.start(this);
        if (recorder.start()) {
            if (mic != null) {
                mic.setBackground(gradient(Color.parseColor("#E83A5C"),
                        Color.parseColor("#F76A8A"), 20));
                mic.setText("● 录音中，松开上字");
            }
            status.setText("录音中…（" + sourceName(recorder.audioSource) + "）");
        } else {
            MicService.stop(this);
            status.setText("录音启动失败：" + recorder.lastError);
        }
    }
    private void stopRec() {
        busy = true;
        if (mic != null) {
            mic.setBackground(gradient(cAccent, cAccent2, 20));
            mic.setText("🎤 按住说话");
        }
        status.setText("转写中…");
        new Thread(() -> {
            try {
                File wav = new File(getFilesDir(), "rec.wav");
                recorder.stopAndWriteWav(wav);
                MicService.stop(this);
                String text = new Transcriber(this).transcribe(wav).trim();
                wav.delete();
                ui.post(() -> {
                    if (text.isEmpty()) {
                        status.setText(recorder.lastPeak < 200
                                ? "没录到声音（峰值" + recorder.lastPeak + "），检查麦克风/权限"
                                : "没听清（峰值" + recorder.lastPeak + "），靠近一点再试");
                    } else if (previewMode) {
                        pendingVoice = (pendingVoice == null ? "" : pendingVoice) + text;
                        updateCandBar();
                        status.setText("预览中：可打字修改，点上字确认");
                    } else {
                        commit(text);
                        status.setText("已上字 ✓");
                    }
                    busy = false;
                });
            } catch (Exception ex) {
                MicService.stop(this);
                ui.post(() -> { status.setText("转写失败：" + ex.getMessage()); busy = false; });
            }
        }).start();
    }
}
