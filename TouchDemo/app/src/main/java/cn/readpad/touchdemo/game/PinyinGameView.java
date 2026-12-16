package cn.readpad.touchdemo.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 拼音闯关（声母 + 韵母拼装）：
 * 上方显示一个汉字，下面给出声母块和带声调的韵母块，小朋友依次点一个声母和一个韵母，
 * 再点“确定”。答对得分并进入下一关；答错给提示可重试，不扣命。
 * 支持两种输入：
 *  - HID 雷达多点触控：postTouchPoint()，坐标 0~16384 映射到视图像素；
 *  - 系统触摸/鼠标点击：onTouchEvent()。
 */
public class PinyinGameView extends View {
    private static final int RAW_MAX = 16384;
    private static final long STROKE_TIMEOUT_MS = 500;
    private static final long HIT_FX_MS = 850;
    private static final long MISS_FX_MS = 650;
    private static final long WRONG_TIP_MS = 2600;
    private static final long TAP_GUARD_MS = 160;

    public static final int PAGE_LIST = 0;
    public static final int PAGE_GAME = 1;
    public static final int PAGE_DONE = 2;

    private static final int COL_BG = 0xFF13202B;
    private static final int COL_CARD = 0xFF1B2C3B;
    private static final int COL_BORDER = 0xFF35546B;
    private static final int COL_TEXT = 0xFFF2F5F8;
    private static final int COL_DIM = 0xFF8FA3B5;
    private static final int COL_GOLD = 0xFFFFC107;
    private static final int COL_GREEN = 0xFF43D17A;
    private static final int COL_RED = 0xFFFF7043;
    private static final int COL_BLUE = 0xFF4FC3F7;

    public interface Listener {
        void onGameStart();

        void onHit();

        void onMiss();

        void onAllClear(int score);
    }

    /** 由 Activity 实现：游戏中点“返回”按钮时回到列表页。 */
    public interface Navigator {
        void onBackToList();
    }

    private static final class Word {
        final String hanzi;
        final String initial;
        final String finalMarked;
        final String finalPlain;

        Word(String hanzi, String initial, String finalMarked, String finalPlain) {
            this.hanzi = hanzi;
            this.initial = initial;
            this.finalMarked = finalMarked;
            this.finalPlain = finalPlain;
        }
    }

    /** 10 个一年级常用字：爸 妈 花 鱼 猫 书 水 火 鸟 手。 */
    private static final Word[] WORDS = {
            new Word("爸", "b", "à", "a"),
            new Word("妈", "m", "ā", "a"),
            new Word("花", "h", "uā", "ua"),
            new Word("鱼", "y", "ú", "u"),
            new Word("猫", "m", "āo", "ao"),
            new Word("书", "sh", "ū", "u"),
            new Word("水", "sh", "uǐ", "ui"),
            new Word("火", "h", "uǒ", "uo"),
            new Word("鸟", "n", "iǎo", "iao"),
            new Word("手", "sh", "ǒu", "ou"),
    };

    /** 每关声母的两个干扰项（按字的声母挑选易混选项）。 */
    private static final String[][] DISTRACT_INITIALS = {
            {"b", "p", "d"},
            {"m", "n", "f"},
            {"h", "f", "g"},
            {"y", "w", "i"},
            {"m", "n", "w"},
            {"sh", "s", "zh"},
            {"sh", "s", "ch"},
            {"h", "g", "k"},
            {"n", "l", "m"},
            {"sh", "s", "zh"},
    };

    private static final String[] ALL_INITIALS = {"b", "p", "m", "f", "d", "t", "n", "l", "g", "k",
            "h", "j", "q", "x", "zh", "ch", "sh", "r", "z", "c", "s", "y", "w"};

    /** 同一韵母的四个声调变体，干扰项从中取。 */
    private static final Map<String, String[]> TONE_VARIANTS = new HashMap<>();

    static {
        TONE_VARIANTS.put("a", new String[]{"ā", "á", "ǎ", "à"});
        TONE_VARIANTS.put("o", new String[]{"ō", "ó", "ǒ", "ò"});
        TONE_VARIANTS.put("e", new String[]{"ē", "é", "ě", "è"});
        TONE_VARIANTS.put("i", new String[]{"ī", "í", "ǐ", "ì"});
        TONE_VARIANTS.put("u", new String[]{"ū", "ú", "ǔ", "ù"});
        TONE_VARIANTS.put("ao", new String[]{"āo", "áo", "ǎo", "ào"});
        TONE_VARIANTS.put("ou", new String[]{"ōu", "óu", "ǒu", "òu"});
        TONE_VARIANTS.put("ui", new String[]{"uī", "uí", "uǐ", "uì"});
        TONE_VARIANTS.put("iu", new String[]{"iū", "iú", "iǔ", "iù"});
        TONE_VARIANTS.put("ie", new String[]{"iē", "ié", "iě", "iè"});
        TONE_VARIANTS.put("uo", new String[]{"uō", "uó", "uǒ", "uò"});
        TONE_VARIANTS.put("ua", new String[]{"uā", "uá", "uǎ", "uà"});
        TONE_VARIANTS.put("ai", new String[]{"āi", "ái", "ǎi", "ài"});
        TONE_VARIANTS.put("ei", new String[]{"ēi", "éi", "ěi", "èi"});
        TONE_VARIANTS.put("iao", new String[]{"iāo", "iáo", "iǎo", "iào"});
    }

    private static final class Option {
        String text;
        float x;
        float y;
        float w;
        float h;
    }

    private static final class StarsFx {
        float cx;
        float cy;
        long start;
        int seed;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path starPath = new Path();
    private final Path arcPath = new Path();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();

    private final ArrayList<Option> initialOptions = new ArrayList<>();
    private final ArrayList<Option> finalOptions = new ArrayList<>();
    private final ArrayList<StarsFx> fxList = new ArrayList<>();
    private final Map<Long, Long> freshTouchKeys = new HashMap<>();
    private final Map<Long, Long> activeTouches = new HashMap<>();

    private Listener listener;
    private boolean gameCompleted = false;
    private int page = PAGE_LIST;
    private int level = 0;
    private int score = 0;
    private int combo = 0;
    private int bestCombo = 0;
    private int correctCount = 0;
    private int wrongCount = 0;

    private int selectedInitial = -1;
    private int selectedFinal = -1;
    /** 0 作答中；1 答对展示中（等待进下一关）；2 答错提示中。 */
    private int feedback = 0;
    private String feedbackText = "";
    private long feedbackAt;
    private long nextLevelAt;
    private boolean guessUsed = false;
    private boolean skipNext = false;

    private boolean running;
    private long lastTapAt = -10000;
    private int viewW;
    private int viewH;

    // 各区域矩形（onSizeChanged 时计算）
    private final RectF backRect = new RectF();
    private final RectF skipRect = new RectF();
    private final RectF confirmRect = new RectF();
    private final RectF startRect = new RectF();
    private final RectF againRect = new RectF();
    private final RectF listRect = new RectF();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (running && page == PAGE_GAME && feedback == 1
                    && SystemClock.elapsedRealtime() >= nextLevelAt) {
                advanceLevel();
            }
            invalidate();
            handler.postDelayed(tick, 16);
        }
    };

    public PinyinGameView(Context context) {
        super(context);
        setBackgroundColor(COL_BG);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public int getPage() {
        return page;
    }

    public int getScore() {
        return score;
    }

    /** 离开游戏页：停止自动推进和动画。 */
    public void stop() {
        running = false;
        activeTouches.clear();
        freshTouchKeys.clear();
        handler.removeCallbacks(tick);
    }

    /** 进入列表页（“开始闯关”页）。 */
    public void showList() {
        running = false;
        gameCompleted = false;
        page = PAGE_LIST;
        fxList.clear();
        activeTouches.clear();
        freshTouchKeys.clear();
        handler.removeCallbacks(tick);
        invalidate();
    }

    /** 开始新的一局：第 1 关、分数清零。 */
    public void startGame() {
        level = 0;
        score = 0;
        combo = 0;
        bestCombo = 0;
        correctCount = 0;
        wrongCount = 0;
        fxList.clear();
        activeTouches.clear();
        freshTouchKeys.clear();
        lastTapAt = -10000;
        running = true;
        gameCompleted = false;
        page = PAGE_GAME;
        loadLevel();
        handler.removeCallbacks(tick);
        handler.post(tick);
        if (listener != null) {
            listener.onGameStart();
        }
    }

    private void advanceLevel() {
        skipNext = false;
        level++;
        if (level >= WORDS.length) {
            level = WORDS.length - 1;
            finishAll();
            return;
        }
        loadLevel();
    }

    private void loadLevel() {
        Word w = WORDS[level];
        selectedInitial = -1;
        selectedFinal = -1;
        feedback = 0;
        feedbackText = "";
        guessUsed = false;
        skipNext = false;

        // 声母：正确项 + 2 个干扰项，打乱
        ArrayList<String> initList = new ArrayList<>();
        initList.add(w.initial);
        for (String s : DISTRACT_INITIALS[level]) {
            if (initList.size() >= 3) {
                break;
            }
            if (!initList.contains(s) && ALLOWS_INITIAL(s)) {
                initList.add(s);
            }
        }
        while (initList.size() < 3) {
            String s = ALL_INITIALS[random.nextInt(ALL_INITIALS.length)];
            if (!initList.contains(s)) {
                initList.add(s);
            }
        }
        Collections.shuffle(initList, random);
        initialOptions.clear();
        for (String s : initList) {
            Option o = new Option();
            o.text = s;
            initialOptions.add(o);
        }

        // 韵母：正确项（带调）+ 同韵母其他声调干扰项，打乱
        String[] variants = TONE_VARIANTS.get(w.finalPlain);
        if (variants == null) {
            variants = new String[]{w.finalMarked};
        }
        ArrayList<String> finList = new ArrayList<>();
        finList.add(w.finalMarked);
        ArrayList<String> others = new ArrayList<>();
        for (String s : variants) {
            if (!s.equals(w.finalMarked)) {
                others.add(s);
            }
        }
        Collections.shuffle(others, random);
        for (String s : others) {
            if (finList.size() >= 4) {
                break;
            }
            finList.add(s);
        }
        Collections.shuffle(finList, random);
        finalOptions.clear();
        for (String s : finList) {
            Option o = new Option();
            o.text = s;
            finalOptions.add(o);
        }

        layoutOptions();
        invalidate();
    }

    /** 过滤掉不适合当干扰项的声母（如与正确项相同）。 */
    private static boolean ALLOWS_INITIAL(String s) {
        return s != null && s.length() > 0;
    }

    private void finishAll() {
        running = false;
        gameCompleted = true;
        page = PAGE_DONE;
        handler.removeCallbacks(tick);
        invalidate();
        if (listener != null) {
            listener.onAllClear(score);
        }
    }

    /** 游戏是否已有成绩可以展示（用于应用退到后台再回来时恢复页面与音效）。 */
    public boolean isGameLive() {
        return running || gameCompleted;
    }

    private void onSubmit() {
        if (feedback == 1) {
            return;
        }
        if (selectedInitial < 0 || selectedFinal < 0) {
            feedback = 2;
            feedbackText = "先选声母，再选韵母哦";
            feedbackAt = SystemClock.elapsedRealtime();
            invalidate();
            return;
        }
        Word w = WORDS[level];
        String init = initialOptions.get(selectedInitial).text;
        String fin = finalOptions.get(selectedFinal).text;
        boolean ok = init.equals(w.initial) && fin.equals(w.finalMarked);
        long now = SystemClock.elapsedRealtime();
        if (ok) {
            int gain = 10;
            if (!guessUsed) {
                gain += 5;
            }
            gain += Math.min(combo, 5);
            score += gain;
            combo++;
            if (combo > bestCombo) {
                bestCombo = combo;
            }
            correctCount++;
            feedback = 1;
            feedbackText = "太棒了！ " + w.initial + w.finalMarked + "  +" + gain;
            feedbackAt = now;
            nextLevelAt = now + HIT_FX_MS;
            addStars();
            if (listener != null) {
                listener.onHit();
            }
        } else {
            wrongCount++;
            combo = 0;
            guessUsed = true;
            feedback = 2;
            boolean initWrong = !init.equals(w.initial);
            boolean finWrong = !fin.equals(w.finalMarked);
            if (initWrong && finWrong) {
                feedbackText = "再试试：声母和韵母都再看看";
            } else if (initWrong) {
                feedbackText = "声母不对哦，再选一次";
            } else {
                feedbackText = "声调不对哦，再选一次";
            }
            feedbackAt = now;
            if (listener != null) {
                listener.onMiss();
            }
        }
        invalidate();
    }

    private void skipLevel() {
        if (feedback == 1) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        skipNext = true;
        feedback = 1;
        feedbackText = "跳过这一关";
        feedbackAt = now;
        nextLevelAt = now + 350;
        invalidate();
    }

    private void addStars() {
        StarsFx fx = new StarsFx();
        fx.cx = viewW * 0.5f;
        fx.cy = viewH * 0.33f;
        fx.start = SystemClock.elapsedRealtime();
        fx.seed = random.nextInt(1000);
        fxList.add(fx);
    }

    // ---------------- 布局 ----------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewW = w;
        viewH = h;
        layoutOptions();
    }

    private void layoutOptions() {
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        backRect.set(viewW * 0.030f, viewH * 0.030f,
                viewW * 0.030f + viewW * 0.105f, viewH * 0.030f + viewH * 0.078f);
        confirmRect.set(viewW * 0.5f - viewW * 0.16f, viewH * 0.820f,
                viewW * 0.5f + viewW * 0.16f, viewH * 0.820f + viewH * 0.105f);
        skipRect.set(viewW * 0.84f - viewW * 0.085f, viewH * 0.820f,
                viewW * 0.84f + viewW * 0.085f, viewH * 0.820f + viewH * 0.105f);
        startRect.set(viewW * 0.5f - viewW * 0.16f, viewH * 0.700f,
                viewW * 0.5f + viewW * 0.16f, viewH * 0.700f + viewH * 0.115f);
        againRect.set(viewW * 0.5f - viewW * 0.23f, viewH * 0.660f,
                viewW * 0.5f - viewW * 0.02f, viewH * 0.660f + viewH * 0.115f);
        listRect.set(viewW * 0.5f + viewW * 0.02f, viewH * 0.660f,
                viewW * 0.5f + viewW * 0.23f, viewH * 0.660f + viewH * 0.115f);

        layoutRow(initialOptions, viewH * 0.595f, viewH * 0.125f, 3);
        layoutRow(finalOptions, viewH * 0.730f, viewH * 0.105f, 4);
    }

    private void layoutRow(ArrayList<Option> opts, float cy, float h, int maxCount) {
        int n = opts.size();
        if (n == 0) {
            return;
        }
        float gap = viewW * 0.024f;
        float maxW = viewW * 0.16f;
        float w = Math.min(maxW, (viewW * 0.84f - gap * (n - 1)) / n);
        float totalW = w * n + gap * (n - 1);
        float left = (viewW - totalW) / 2f;
        for (int i = 0; i < n; i++) {
            Option o = opts.get(i);
            o.w = w;
            o.h = h;
            o.x = left + i * (w + gap);
            o.y = cy - h / 2f;
        }
    }

    private int hitOption(ArrayList<Option> opts, float x, float y) {
        for (int i = 0; i < opts.size(); i++) {
            Option o = opts.get(i);
            // 点触容错：四周放宽
            if (x >= o.x - 16 && x <= o.x + o.w + 16 && y >= o.y - 14 && y <= o.y + o.h + 14) {
                return i;
            }
        }
        return -1;
    }

    // ---------------- 输入：HID 雷达 + 系统触摸 ----------------

    /** HID 读线程调用：转主线程处理。 */
    public void postTouchPoint(final TouchPoint p) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                handleHidTouch(p);
            }
        });
    }

    private void handleHidTouch(TouchPoint p) {
        long now = SystemClock.elapsedRealtime();
        long key = p.strokeKey();
        if (p.state == 0) {
            activeTouches.remove(key);
            return;
        }
        activeTouches.put(key, now);
        Long lastSeen = freshTouchKeys.put(key, now);
        if (lastSeen != null && now - lastSeen <= STROKE_TIMEOUT_MS) {
            return; // 同一次按压的持续 DOWN，不重复计点
        }
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        float x = p.rawX * (float) viewW / RAW_MAX;
        float y = p.rawY * (float) viewH / RAW_MAX;
        if (now - lastTapAt < TAP_GUARD_MS) {
            return; // 去抖：避免一次点按被连续识别两次
        }
        lastTapAt = now;
        handleTap(x, y);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int idx = (action == MotionEvent.ACTION_DOWN) ? 0 : event.getActionIndex();
            handleTap(event.getX(idx), event.getY(idx));
        }
        return true;
    }

    private void handleTap(float x, float y) {
        if (page == PAGE_LIST) {
            if (startRect.contains(x, y)) {
                startGame();
            }
            return;
        }
        if (page == PAGE_DONE) {
            if (againRect.contains(x, y)) {
                startGame();
            } else if (listRect.contains(x, y)) {
                if (listener instanceof Navigator) {
                    ((Navigator) listener).onBackToList();
                } else {
                    showList();
                }
            }
            return;
        }
        if (page != PAGE_GAME || feedback == 1) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (backRect.contains(x, y)) {
            if (listener instanceof Navigator) {
                ((Navigator) listener).onBackToList();
            } else {
                showList();
            }
            return;
        }
        if (feedback == 2 && now - feedbackAt > WRONG_TIP_MS) {
            feedback = 0; // 提示超时自动恢复作答
        }
        if (skipRect.contains(x, y)) {
            skipLevel();
            return;
        }
        if (confirmRect.contains(x, y)) {
            onSubmit();
            return;
        }
        int ii = hitOption(initialOptions, x, y);
        if (ii >= 0) {
            if (feedback == 2) {
                feedback = 0; // 重新选择时收起答错提示
            }
            selectedInitial = ii;
            invalidate();
            return;
        }
        int fi = hitOption(finalOptions, x, y);
        if (fi >= 0) {
            if (feedback == 2) {
                feedback = 0;
            }
            selectedFinal = fi;
            invalidate();
        }
    }

    // ---------------- 渲染 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (page == PAGE_LIST) {
            drawListPage(canvas);
            return;
        }
        if (page == PAGE_DONE) {
            drawDonePage(canvas);
            return;
        }
        if (feedback == 2 && now - feedbackAt > WRONG_TIP_MS) {
            feedback = 0;
        }
        if (feedback == 1 && running && now >= nextLevelAt) {
            advanceLevel();
        }
        // 清理过期特效
        for (int i = fxList.size() - 1; i >= 0; i--) {
            if (now - fxList.get(i).start > HIT_FX_MS) {
                fxList.remove(i);
            }
        }
        drawGamePage(canvas, now);
    }

    private void drawListPage(Canvas canvas) {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.038f);
        canvas.drawText("拼音闯关", viewW * 0.5f, viewH * 0.22f, textPaint);

        textPaint.setTextSize(viewW * 0.017f);
        textPaint.setColor(COL_DIM);
        canvas.drawText("看汉字，拼声母和韵母，拼对就得分！", viewW * 0.5f, viewH * 0.31f, textPaint);

        // 示意卡片：b + à / m + ā
        float cardW = viewW * 0.10f;
        float cardH = viewH * 0.16f;
        float cy = viewH * 0.47f;
        String[] demo = {"b", "à", "m", "ā"};
        int[] cols = {COL_BLUE, COL_GOLD, COL_BLUE, COL_GOLD};
        for (int i = 0; i < demo.length; i++) {
            float cx = viewW * 0.5f + (i - 1.5f) * (cardW + viewW * 0.022f);
            rect.set(cx - cardW / 2, cy - cardH / 2, cx + cardW / 2, cy + cardH / 2);
            fillRound(canvas, rect, 18, COL_CARD);
            strokeRound(canvas, rect, 18, 3, COL_BORDER);
            textPaint.setColor(cols[i]);
            textPaint.setTextSize(viewW * 0.034f);
            canvas.drawText(demo[i], cx, cy + viewW * 0.012f, textPaint);
        }

        fillRound(canvas, startRect, 18, 0xFF1E88E5);
        strokeRound(canvas, startRect, 18, 3, COL_BLUE);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.024f);
        canvas.drawText("开始闯关", startRect.centerX(), startRect.centerY() + viewW * 0.008f, textPaint);

        textPaint.setColor(0xFF607282);
        textPaint.setTextSize(viewW * 0.013f);
        canvas.drawText("共 " + WORDS.length + " 关 · 答错可重试 · 返回键：返回游戏列表",
                viewW * 0.5f, viewH * 0.92f, textPaint);
    }

    private void drawGamePage(Canvas canvas, long now) {
        Word w = WORDS[level];

        // 顶部信息：第 N 关 + 进度点 + 分数
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.015f);
        canvas.drawText("第", viewW * 0.165f, viewH * 0.068f, textPaint);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.026f);
        canvas.drawText(String.valueOf(level + 1), viewW * 0.190f, viewH * 0.071f, textPaint);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.015f);
        canvas.drawText("/ " + WORDS.length + " 关", viewW * 0.218f, viewH * 0.068f, textPaint);

        // 进度点
        float dotR = viewH * 0.0075f;
        float dotGap = dotR * 3.0f;
        float dotsStart = viewW * 0.315f;
        for (int i = 0; i < WORDS.length; i++) {
            if (i < level) {
                paint.setColor(COL_GREEN);
            } else if (i == level) {
                paint.setColor(COL_GOLD);
            } else {
                paint.setColor(0xFF33495C);
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(dotsStart + i * dotGap, viewH * 0.062f, i == level ? dotR * 1.25f : dotR, paint);
        }

        // 分数（右上）
        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.015f);
        canvas.drawText("分数", viewW * 0.955f - viewW * 0.075f, viewH * 0.068f, textPaint);
        textPaint.setColor(COL_GOLD);
        textPaint.setTextSize(viewW * 0.030f);
        canvas.drawText(String.valueOf(score), viewW * 0.955f, viewH * 0.072f, textPaint);

        // 返回按钮
        fillRound(canvas, backRect, 12, 0x33FFFFFF);
        strokeRound(canvas, backRect, 12, 2, 0x55FFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.016f);
        canvas.drawText("返回", backRect.centerX(), backRect.centerY() + viewW * 0.006f, textPaint);

        // 汉字大字
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.125f);
        canvas.drawText(w.hanzi, viewW * 0.5f, viewH * 0.335f, textPaint);

        // 组合作答预览：h + uā
        String initSel = selectedInitial >= 0 ? initialOptions.get(selectedInitial).text : "？";
        String finSel = selectedFinal >= 0 ? finalOptions.get(selectedFinal).text : "？";
        float previewY = viewH * 0.435f;
        textPaint.setTextSize(viewW * 0.030f);
        textPaint.setColor(selectedInitial >= 0 ? COL_BLUE : 0xFF46607A);
        canvas.drawText(initSel, viewW * 0.5f - viewW * 0.095f, previewY, textPaint);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.024f);
        canvas.drawText("+", viewW * 0.5f - viewW * 0.03f, previewY, textPaint);
        textPaint.setTextSize(viewW * 0.030f);
        textPaint.setColor(selectedFinal >= 0 ? COL_GOLD : 0xFF46607A);
        canvas.drawText(finSel, viewW * 0.5f + viewW * 0.04f, previewY, textPaint);

        // 行标签
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.014f);
        canvas.drawText("声母", initialOptions.get(0).x, initialOptions.get(0).y - viewH * 0.018f, textPaint);
        canvas.drawText("韵母（带声调）", finalOptions.get(0).x, finalOptions.get(0).y - viewH * 0.018f, textPaint);

        drawOptions(canvas, initialOptions, true);
        drawOptions(canvas, finalOptions, false);

        // 确定按钮
        boolean ready = selectedInitial >= 0 && selectedFinal >= 0 && feedback == 0;
        int confirmFill = feedback == 1 ? 0xFF2E7D32 : (ready ? 0xFF1E88E5 : 0xFF233749);
        fillRound(canvas, confirmRect, 18, confirmFill);
        strokeRound(canvas, confirmRect, 18, 3,
                feedback == 1 ? COL_GREEN : (ready ? COL_BLUE : 0xFF3A5670));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(feedback == 1 || ready ? COL_TEXT : 0xFF6E8499);
        textPaint.setTextSize(viewW * 0.024f);
        canvas.drawText(feedback == 1 ? "答对啦！" : "确 定",
                confirmRect.centerX(), confirmRect.centerY() + viewW * 0.008f, textPaint);

        // 跳过按钮
        fillRound(canvas, skipRect, 18, 0x22FFFFFF);
        strokeRound(canvas, skipRect, 18, 2, 0x44FFFFFF);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.018f);
        canvas.drawText("跳过", skipRect.centerX(), skipRect.centerY() + viewW * 0.006f, textPaint);

        // 反馈文字 + 特效
        if (feedback == 1) {
            float t = Math.min(1f, (now - feedbackAt) / 260f);
            textPaint.setTextSize(viewW * 0.024f * (0.6f + 0.4f * t));
            textPaint.setColor(COL_GREEN);
            canvas.drawText(feedbackText, viewW * 0.5f, viewH * 0.490f, textPaint);
            if (!fxList.isEmpty()) {
                drawHitFx(canvas, now);
            }
        } else if (feedback == 2) {
            float t = Math.min(1f, (now - feedbackAt) / 220f);
            textPaint.setTextSize(viewW * 0.022f * (0.6f + 0.4f * t));
            textPaint.setColor(COL_RED);
            canvas.drawText(feedbackText, viewW * 0.5f, viewH * 0.490f, textPaint);
            drawMissFx(canvas, now);
        }
    }

    private void drawOptions(Canvas canvas, ArrayList<Option> opts, boolean isInitial) {
        for (int i = 0; i < opts.size(); i++) {
            Option o = opts.get(i);
            boolean sel = (isInitial ? selectedInitial : selectedFinal) == i;
            rect.set(o.x, o.y, o.x + o.w, o.y + o.h);
            int fill = sel ? (isInitial ? 0xFF1E5A8C : 0xFF7A5A10) : COL_CARD;
            int border = sel ? (isInitial ? COL_BLUE : COL_GOLD) : COL_BORDER;
            if (feedback == 2 && sel) {
                fill = 0xFF7A2E1A;
                border = COL_RED;
            }
            fillRound(canvas, rect, 18, fill);
            strokeRound(canvas, rect, 18, 3.5f, border);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(sel ? COL_TEXT : (isInitial ? 0xFFBFE6FF : 0xFFFFE08A));
            textPaint.setTextSize(viewW * 0.038f);
            canvas.drawText(o.text, o.x + o.w / 2, o.y + o.h * 0.66f, textPaint);
            if (sel) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(isInitial ? COL_BLUE : COL_GOLD);
                canvas.drawCircle(o.x + viewW * 0.015f, o.y + viewW * 0.015f, viewW * 0.010f, paint);
                textPaint.setTextSize(viewW * 0.012f);
                textPaint.setColor(0xFF10202B);
                canvas.drawText("✓", o.x + viewW * 0.015f, o.y + viewW * 0.0195f, textPaint);
            }
        }
    }

    private void drawHitFx(Canvas canvas, long now) {
        for (int k = 0; k < fxList.size(); k++) {
            StarsFx fx = fxList.get(k);
            float t = (now - fx.start) / (float) HIT_FX_MS;
            if (t < 0 || t > 1) {
                continue;
            }
            // 星星爆发
            for (int i = 0; i < 8; i++) {
                double ang = Math.toRadians(i * 45 + (fx.seed % 30) + 40 * t);
                float dist = viewW * (0.02f + 0.20f * (float) Math.sqrt(t));
                float sx = fx.cx + (float) Math.cos(ang) * dist;
                float sy = fx.cy + (float) Math.sin(ang) * dist * 0.65f;
                float sr = viewW * (0.024f - 0.010f * t);
                int alpha = (int) (255 * (1 - t * 0.75f));
                paint.setColor(((i % 2 == 0 ? COL_GOLD : 0xFFFFF176) & 0x00FFFFFF) | (alpha << 24));
                drawStar(canvas, sx, sy, sr, sr * 0.45f, (fx.seed + i * 37) % 360 + 120 * t);
            }
            // 中央笑脸气泡
            float pop = t < 0.2f ? (t / 0.2f) : 1f;
            float r = viewW * 0.040f * pop;
            float cx = fx.cx;
            float cy = fx.cy - viewH * 0.03f * t;
            int faceAlpha = (int) (255 * Math.min(1f, (1 - t) * 2.2f));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(COL_GREEN, faceAlpha));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(viewW * 0.004f);
            paint.setColor(withAlpha(0xFFFFFFFF, faceAlpha));
            canvas.drawCircle(cx, cy, r, paint);
            // 眼睛
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(0xFF143A24, faceAlpha));
            canvas.drawCircle(cx - r * 0.36f, cy - r * 0.18f, r * 0.11f, paint);
            canvas.drawCircle(cx + r * 0.36f, cy - r * 0.18f, r * 0.11f, paint);
            // 笑嘴
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(r * 0.14f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(withAlpha(0xFF143A24, faceAlpha));
            arcPath.reset();
            arcPath.addArc(cx - r * 0.42f, cy - r * 0.28f, cx + r * 0.42f, cy + r * 0.44f, 20, 140);
            canvas.drawPath(arcPath, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }
    }

    private void drawMissFx(Canvas canvas, long now) {
        float t = (now - feedbackAt) / (float) MISS_FX_MS;
        if (t < 0 || t > 1) {
            return;
        }
        float pop = t < 0.2f ? (t / 0.2f) : 1f;
        float r = viewW * 0.036f * pop;
        float cx = viewW * 0.5f + viewW * 0.30f;
        float cy = viewH * 0.28f;
        int alpha = (int) (255 * Math.min(1f, (1 - t) * 2f + 0.15f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(COL_RED, alpha));
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(viewW * 0.004f);
        paint.setColor(withAlpha(0xFFFFFFFF, alpha));
        canvas.drawCircle(cx, cy, r, paint);
        // 眼睛
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xFF4A1A0A, alpha));
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.14f, r * 0.11f, paint);
        canvas.drawCircle(cx + r * 0.34f, cy - r * 0.14f, r * 0.11f, paint);
        // 八字眉
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.12f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(withAlpha(0xFF4A1A0A, alpha));
        arcPath.reset();
        arcPath.moveTo(cx - r * 0.52f, cy - r * 0.42f);
        arcPath.lineTo(cx - r * 0.18f, cy - r * 0.28f);
        canvas.drawPath(arcPath, paint);
        arcPath.reset();
        arcPath.moveTo(cx + r * 0.52f, cy - r * 0.42f);
        arcPath.lineTo(cx + r * 0.18f, cy - r * 0.28f);
        canvas.drawPath(arcPath, paint);
        // 向下弯的嘴
        arcPath.reset();
        arcPath.addArc(cx - r * 0.40f, cy + r * 0.10f, cx + r * 0.40f, cy + r * 0.66f, 200, 140);
        canvas.drawPath(arcPath, paint);
        // 眼泪
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xFF81D4FA, alpha));
        canvas.drawCircle(cx - r * 0.38f, cy + r * 0.10f + r * 0.25f * t, r * 0.10f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawDonePage(Canvas canvas) {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_GOLD);
        textPaint.setTextSize(viewW * 0.042f);
        canvas.drawText("全部通关！", viewW * 0.5f, viewH * 0.20f, textPaint);

        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.032f);
        canvas.drawText("得分  " + score, viewW * 0.5f, viewH * 0.33f, textPaint);

        int total = correctCount + wrongCount;
        int rate = total > 0 ? Math.round(correctCount * 100f / total) : 0;
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.019f);
        canvas.drawText("一次答对 " + correctCount + " 题　答错 " + wrongCount + " 次　正确率 " + rate
                + "%　最高连对 " + bestCombo, viewW * 0.5f, viewH * 0.43f, textPaint);

        String stars = score >= 150 ? "★★★" : (score >= 90 ? "★★☆" : "★☆☆");
        textPaint.setColor(COL_GOLD);
        textPaint.setTextSize(viewW * 0.034f);
        canvas.drawText(stars, viewW * 0.5f, viewH * 0.535f, textPaint);

        for (int i = 0; i < 2; i++) {
            RectF r = i == 0 ? againRect : listRect;
            fillRound(canvas, r, 18, i == 0 ? 0xFF1E88E5 : 0x33FFFFFF);
            strokeRound(canvas, r, 18, 3, i == 0 ? COL_BLUE : 0x55FFFFFF);
            textPaint.setColor(COL_TEXT);
            textPaint.setTextSize(viewW * 0.022f);
            canvas.drawText(i == 0 ? "再玩一次" : "返回列表", r.centerX(), r.centerY() + viewW * 0.007f, textPaint);
        }
    }

    // ---------------- 绘制工具 ----------------

    private void fillRound(Canvas canvas, RectF r, float radius, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawRoundRect(r, radius, radius, paint);
    }

    private void strokeRound(Canvas canvas, RectF r, float radius, float width, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        canvas.drawRoundRect(r, radius, radius, paint);
    }

    private void drawStar(Canvas canvas, float cx, float cy, float outer, float inner, float rotDeg) {
        starPath.reset();
        double base = Math.toRadians(rotDeg - 90);
        for (int i = 0; i < 10; i++) {
            float rad = (i % 2 == 0) ? outer : inner;
            double ang = base + i * Math.PI / 5.0;
            float px = cx + (float) (Math.cos(ang) * rad);
            float py = cy + (float) (Math.sin(ang) * rad);
            if (i == 0) {
                starPath.moveTo(px, py);
            } else {
                starPath.lineTo(px, py);
            }
        }
        starPath.close();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(starPath, paint);
    }

    private static int withAlpha(int color, int alpha) {
        if (alpha < 0) {
            alpha = 0;
        }
        if (alpha > 255) {
            alpha = 255;
        }
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
