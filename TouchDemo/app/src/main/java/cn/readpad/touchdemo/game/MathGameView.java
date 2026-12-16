package cn.readpad.touchdemo.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 数学天平：天平左边显示算式（如 4 + 3），右边是问号槽（? 或 ? + ?）。
 * 下方给出一排数字卡片，把卡片拖到右边天平盘里的问号槽中：
 *  - 单槽：拖一个数，等于左边算式的结果即答对；
 *  - 双槽（? + ?）：拖两个数，两数之和等于左边结果即答对（多种组合都算对）。
 * 答对得分并进入下一题；答错提示可重试，不扣命。
 * 支持 HID 雷达多点触控拖动（可两指同时拖两个数）和系统触摸拖动，也支持方向键 + OK 选择。
 */
public class MathGameView extends View {
    private static final int RAW_MAX = 16384;
    private static final long STROKE_TIMEOUT_MS = 500;
    private static final long HIT_FX_MS = 900;
    private static final long MISS_FX_MS = 650;
    private static final long WRONG_LOCK_MS = 950;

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

    /** 由 Activity 实现：点“返回”按钮或返回键时回到列表页。 */
    public interface Navigator {
        void onBackToList();
    }

    private static final class Question {
        final String expr;
        final int result;
        final boolean twoSlots;
        final int[] options;

        Question(String expr, int result, boolean twoSlots, int[] options) {
            this.expr = expr;
            this.result = result;
            this.twoSlots = twoSlots;
            this.options = options;
        }
    }

    /** 10 道 20 以内加减法：单槽 6 题、双槽 4 题。 */
    private static final Question[] QUESTIONS = {
            new Question("4 + 3", 7, false, new int[]{7, 5, 8, 6}),
            new Question("5 + 2", 7, false, new int[]{8, 6, 7, 9}),
            new Question("2 + 6", 8, true, new int[]{3, 5, 4, 2, 7}),
            new Question("6 + 4", 10, false, new int[]{10, 9, 11, 8}),
            new Question("8 - 3", 5, false, new int[]{4, 6, 5, 3}),
            new Question("3 + 4", 7, true, new int[]{2, 5, 1, 6, 8}),
            new Question("9 - 4", 5, false, new int[]{6, 5, 3, 7}),
            new Question("10 - 3", 7, true, new int[]{3, 4, 5, 2, 9}),
            new Question("5 + 5", 10, false, new int[]{9, 8, 10, 11}),
            new Question("7 - 2", 5, true, new int[]{1, 4, 2, 3, 6}),
    };

    private static final class Option {
        int value;
        float rowCx;
        float rowCy;
        int inSlot = -1;
        boolean dragging;
        float dragCx;
        float dragCy;
    }

    private static final class Drag {
        Option opt;
        float offX;
        float offY;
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
    private final Path path = new Path();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();

    private final ArrayList<Option> options = new ArrayList<>();
    private final Option[] slotOpts = new Option[2];
    private final RectF[] slotRects = {new RectF(), new RectF()};
    private final ArrayList<StarsFx> fxList = new ArrayList<>();
    private final Map<Long, Drag> hidDrags = new HashMap<>();
    private final Map<Long, Long> freshTouchKeys = new HashMap<>();
    private final Map<Integer, Drag> touchDrags = new HashMap<>();

    private Listener listener;
    private int page = PAGE_LIST;
    private int level = 0;
    private int slotCount = 1;
    private int score = 0;
    private int combo = 0;
    private int bestCombo = 0;
    private int correctCount = 0;
    private int wrongCount = 0;
    private int focusIndex = 0;
    private int doneFocus = 0;

    /** 0 作答中；1 答对展示中；2 答错提示中。 */
    private int feedback = 0;
    private String feedbackText = "";
    private long feedbackAt;
    private long nextLevelAt;
    private long wrongUntil;
    private boolean guessUsed = false;

    private boolean running;
    private int viewW;
    private int viewH;

    // 布局缓存
    private float pivotX;
    private float pivotY;
    private float beamL;
    private float panTopY;
    private float panH;
    private float rightCx;
    private float panCy;
    private final RectF leftPan = new RectF();
    private final RectF rightPan = new RectF();
    private float rowCardW;
    private float rowCardH;
    private final RectF backRect = new RectF();
    private final RectF startRect = new RectF();
    private final RectF againRect = new RectF();
    private final RectF listRect = new RectF();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (running && page == PAGE_GAME) {
                long now = SystemClock.elapsedRealtime();
                if (feedback == 1 && now >= nextLevelAt) {
                    advanceLevel();
                } else if (feedback == 2 && now >= wrongUntil) {
                    clearSlots();
                }
            }
            invalidate();
            if (running && (page == PAGE_GAME || page == PAGE_DONE)) {
                handler.postDelayed(tick, 16);
            }
        }
    };

    public MathGameView(Context context) {
        super(context);
        setBackgroundColor(COL_BG);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        setFocusable(true);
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

    public void stop() {
        running = false;
        cancelAllDrags();
        handler.removeCallbacks(tick);
    }

    public void showList() {
        running = false;
        page = PAGE_LIST;
        cancelAllDrags();
        fxList.clear();
        hidDrags.clear();
        freshTouchKeys.clear();
        handler.removeCallbacks(tick);
        invalidate();
    }

    public void startGame() {
        level = 0;
        score = 0;
        combo = 0;
        bestCombo = 0;
        correctCount = 0;
        wrongCount = 0;
        doneFocus = 0;
        fxList.clear();
        hidDrags.clear();
        freshTouchKeys.clear();
        touchDrags.clear();
        running = true;
        page = PAGE_GAME;
        loadQuestion();
        handler.removeCallbacks(tick);
        handler.post(tick);
        if (listener != null) {
            listener.onGameStart();
        }
    }

    private void advanceLevel() {
        level++;
        if (level >= QUESTIONS.length) {
            level = QUESTIONS.length - 1;
            finishAll();
            return;
        }
        loadQuestion();
    }

    private void finishAll() {
        running = false;
        page = PAGE_DONE;
        handler.removeCallbacks(tick);
        invalidate();
        if (listener != null) {
            listener.onAllClear(score);
        }
    }

    private void loadQuestion() {
        Question q = QUESTIONS[level];
        slotCount = q.twoSlots ? 2 : 1;
        slotOpts[0] = null;
        slotOpts[1] = null;
        feedback = 0;
        feedbackText = "";
        guessUsed = false;
        focusIndex = 0;

        ArrayList<Integer> vals = new ArrayList<>();
        for (int v : q.options) {
            vals.add(v);
        }
        Collections.shuffle(vals, random);
        options.clear();
        for (int v : vals) {
            Option o = new Option();
            o.value = v;
            options.add(o);
        }
        layoutOptions();
        invalidate();
    }

    private void clearSlots() {
        for (int i = 0; i < slotCount; i++) {
            if (slotOpts[i] != null) {
                slotOpts[i].inSlot = -1;
                slotOpts[i] = null;
            }
        }
        feedback = 0;
        feedbackText = "";
        invalidate();
    }

    private boolean allSlotsFilled() {
        for (int i = 0; i < slotCount; i++) {
            if (slotOpts[i] == null) {
                return false;
            }
        }
        return true;
    }

    private void checkAnswer() {
        if (feedback != 0 || !allSlotsFilled()) {
            return;
        }
        Question q = QUESTIONS[level];
        boolean ok;
        if (q.twoSlots) {
            ok = slotOpts[0].value + slotOpts[1].value == q.result;
        } else {
            ok = slotOpts[0].value == q.result;
        }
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
            feedbackText = "答对啦！ +" + gain;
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
            feedbackText = q.twoSlots ? "两个数合起来要和左边一样重哦" : "再想想哦";
            feedbackAt = now;
            wrongUntil = now + WRONG_LOCK_MS;
            if (listener != null) {
                listener.onMiss();
            }
        }
        invalidate();
    }

    private void addStars() {
        StarsFx fx = new StarsFx();
        fx.cx = rightCx;
        fx.cy = panCy;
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
        pivotX = viewW * 0.5f;
        pivotY = viewH * 0.27f;
        beamL = viewW * 0.32f;
        panTopY = viewH * 0.36f;
        panH = viewH * 0.17f;
        panCy = panTopY + panH / 2f;
        leftPan.set(pivotX - beamL - viewW * 0.14f, panTopY,
                pivotX - beamL + viewW * 0.14f, panTopY + panH);
        rightPan.set(pivotX + beamL - viewW * 0.15f, panTopY,
                pivotX + beamL + viewW * 0.15f, panTopY + panH);
        rightCx = rightPan.centerX();

        backRect.set(viewW * 0.030f, viewH * 0.030f,
                viewW * 0.030f + viewW * 0.105f, viewH * 0.030f + viewH * 0.078f);
        startRect.set(viewW * 0.5f - viewW * 0.16f, viewH * 0.700f,
                viewW * 0.5f + viewW * 0.16f, viewH * 0.700f + viewH * 0.115f);
        againRect.set(viewW * 0.5f - viewW * 0.23f, viewH * 0.660f,
                viewW * 0.5f - viewW * 0.02f, viewH * 0.660f + viewH * 0.115f);
        listRect.set(viewW * 0.5f + viewW * 0.02f, viewH * 0.660f,
                viewW * 0.5f + viewW * 0.23f, viewH * 0.660f + viewH * 0.115f);

        layoutSlots();
        layoutRow();
    }

    private void layoutSlots() {
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        if (slotCount == 1) {
            float w = viewW * 0.115f;
            float h = viewH * 0.15f;
            slotRects[0].set(rightCx - w / 2f, panCy - h / 2f, rightCx + w / 2f, panCy + h / 2f);
            slotRects[1].setEmpty();
        } else {
            float w = viewW * 0.09f;
            float h = viewH * 0.13f;
            float off = viewW * 0.065f;
            slotRects[0].set(rightCx - off - w / 2f, panCy - h / 2f, rightCx - off + w / 2f, panCy + h / 2f);
            slotRects[1].set(rightCx + off - w / 2f, panCy - h / 2f, rightCx + off + w / 2f, panCy + h / 2f);
        }
    }

    private void layoutRow() {
        int n = options.size();
        if (n == 0 || viewW <= 0) {
            return;
        }
        float gap;
        if (n >= 5) {
            rowCardW = viewW * 0.10f;
            rowCardH = viewH * 0.15f;
            gap = viewW * 0.025f;
        } else {
            rowCardW = viewW * 0.115f;
            rowCardH = viewH * 0.15f;
            gap = viewW * 0.03f;
        }
        float total = n * rowCardW + (n - 1) * gap;
        float left = (viewW - total) / 2f;
        float cy = viewH * 0.80f;
        for (int i = 0; i < n; i++) {
            Option o = options.get(i);
            o.rowCx = left + rowCardW / 2f + i * (rowCardW + gap);
            o.rowCy = cy;
        }
    }

    // ---------------- 拖动逻辑 ----------------

    private Option findOptionAt(float x, float y) {
        for (int i = 0; i < slotCount; i++) {
            if (slotOpts[i] != null && slotRects[i].contains(x, y)) {
                return slotOpts[i];
            }
        }
        for (int i = options.size() - 1; i >= 0; i--) {
            Option o = options.get(i);
            if (o.inSlot >= 0 || o.dragging) {
                continue;
            }
            if (Math.abs(x - o.rowCx) <= rowCardW / 2f + 8
                    && Math.abs(y - o.rowCy) <= rowCardH / 2f + 8) {
                return o;
            }
        }
        return null;
    }

    private void beginDrag(Map<?, Drag> map, Object key, Option opt, float x, float y) {
        float cx;
        float cy;
        if (opt.inSlot >= 0) {
            RectF r = slotRects[opt.inSlot];
            cx = r.centerX();
            cy = r.centerY();
            slotOpts[opt.inSlot] = null;
            opt.inSlot = -1;
        } else {
            cx = opt.rowCx;
            cy = opt.rowCy;
        }
        opt.dragging = true;
        opt.dragCx = cx;
        opt.dragCy = cy;
        Drag d = new Drag();
        d.opt = opt;
        d.offX = cx - x;
        d.offY = cy - y;
        ((Map) map).put(key, d);
        invalidate();
    }

    private void moveDrag(Drag d, float x, float y) {
        d.opt.dragCx = Math.max(0, Math.min(viewW, x + d.offX));
        d.opt.dragCy = Math.max(0, Math.min(viewH, y + d.offY));
        invalidate();
    }

    private void endDrag(Drag d, float x, float y) {
        Option opt = d.opt;
        opt.dragging = false;
        int target = -1;
        float px = opt.dragCx;
        float py = opt.dragCy;
        for (int i = 0; i < slotCount; i++) {
            RectF r = rect;
            r.set(slotRects[i]);
            r.inset(-24, -24);
            if (r.contains(px, py) || slotRects[i].contains(x, y)) {
                if (slotOpts[i] == null) {
                    target = i;
                    break;
                }
            }
        }
        if (target >= 0) {
            slotOpts[target] = opt;
            opt.inSlot = target;
            if (allSlotsFilled()) {
                checkAnswer();
            }
        } else {
            opt.inSlot = -1;
        }
        invalidate();
    }

    private void cancelAllDrags() {
        for (Option o : options) {
            o.dragging = false;
        }
        hidDrags.clear();
        touchDrags.clear();
    }

    // ---------------- 输入：HID 雷达 + 系统触摸 ----------------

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
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        float x = p.rawX * (float) viewW / RAW_MAX;
        float y = p.rawY * (float) viewH / RAW_MAX;
        if (p.state == 0) {
            freshTouchKeys.remove(key);
            Drag d = hidDrags.remove(key);
            if (d != null) {
                endDrag(d, x, y);
            }
            return;
        }
        if (page == PAGE_LIST || page == PAGE_DONE) {
            Long lastSeen = freshTouchKeys.put(key, now);
            if (lastSeen != null && now - lastSeen <= STROKE_TIMEOUT_MS) {
                return;
            }
            handlePageTap(x, y);
            return;
        }
        if (page != PAGE_GAME) {
            return;
        }
        Drag d = hidDrags.get(key);
        if (d != null) {
            moveDrag(d, x, y);
            return;
        }
        Long lastSeen = freshTouchKeys.put(key, now);
        if (lastSeen != null && now - lastSeen <= STROKE_TIMEOUT_MS) {
            return;
        }
        if (backRect.contains(x, y)) {
            if (listener instanceof Navigator) {
                ((Navigator) listener).onBackToList();
            } else {
                showList();
            }
            return;
        }
        if (feedback != 0) {
            return;
        }
        Option hit = findOptionAt(x, y);
        if (hit != null) {
            beginDrag(hidDrags, key, hit, x, y);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            float x = event.getX();
            float y = event.getY();
            if (page == PAGE_LIST || page == PAGE_DONE) {
                handlePageTap(x, y);
            } else if (page == PAGE_GAME) {
                if (backRect.contains(x, y)) {
                    if (listener instanceof Navigator) {
                        ((Navigator) listener).onBackToList();
                    } else {
                        showList();
                    }
                } else if (feedback == 0) {
                    Option hit = findOptionAt(x, y);
                    if (hit != null) {
                        beginDrag(touchDrags, event.getPointerId(0), hit, x, y);
                    }
                }
            }
        } else if (action == MotionEvent.ACTION_POINTER_DOWN && page == PAGE_GAME && feedback == 0) {
            int idx = event.getActionIndex();
            Drag existing = touchDrags.get(event.getPointerId(idx));
            if (existing == null) {
                float x = event.getX(idx);
                float y = event.getY(idx);
                Option hit = findOptionAt(x, y);
                if (hit != null) {
                    beginDrag(touchDrags, event.getPointerId(idx), hit, x, y);
                }
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < event.getPointerCount(); i++) {
                Drag d = touchDrags.get(event.getPointerId(i));
                if (d != null) {
                    moveDrag(d, event.getX(i), event.getY(i));
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            int idx = event.getActionIndex();
            Drag d = touchDrags.remove(event.getPointerId(idx));
            if (d != null) {
                endDrag(d, event.getX(idx), event.getY(idx));
            }
        } else if (action == MotionEvent.ACTION_CANCEL) {
            cancelAllDrags();
            for (Option o : options) {
                if (o.inSlot < 0 && o.dragging) {
                    o.dragging = false;
                }
            }
            invalidate();
        }
        return true;
    }

    private void handlePageTap(float x, float y) {
        if (page == PAGE_LIST) {
            if (startRect.contains(x, y)) {
                startGame();
            } else if (backRect.contains(x, y)) {
                if (listener instanceof Navigator) {
                    ((Navigator) listener).onBackToList();
                }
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
        }
    }

    // ---------------- 方向键 / OK 键 ----------------

    public boolean handleKeyDown(int keyCode, KeyEvent event) {
        if (page == PAGE_LIST) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_SPACE) {
                startGame();
                return true;
            }
            return false;
        }
        if (page == PAGE_DONE) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                doneFocus = 1 - doneFocus;
                invalidate();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_SPACE) {
                if (doneFocus == 0) {
                    startGame();
                } else if (listener instanceof Navigator) {
                    ((Navigator) listener).onBackToList();
                } else {
                    showList();
                }
                return true;
            }
            return false;
        }
        if (page != PAGE_GAME) {
            return false;
        }
        if (feedback != 0) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            moveFocus(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            moveFocus(1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_SPACE) {
            placeFocused();
            return true;
        }
        return false;
    }

    private void moveFocus(int dir) {
        int n = options.size();
        if (n == 0) {
            return;
        }
        int idx = Math.max(0, Math.min(n - 1, focusIndex));
        for (int step = 0; step < n; step++) {
            idx = (idx + dir + n) % n;
            Option o = options.get(idx);
            if (o.inSlot < 0 && !o.dragging) {
                focusIndex = idx;
                invalidate();
                return;
            }
        }
    }

    private void placeFocused() {
        int n = options.size();
        if (n == 0) {
            return;
        }
        if (focusIndex < 0 || focusIndex >= n) {
            focusIndex = 0;
        }
        Option opt = options.get(focusIndex);
        if (opt.inSlot >= 0) {
            slotOpts[opt.inSlot] = null;
            opt.inSlot = -1;
            invalidate();
            return;
        }
        int target = -1;
        for (int i = 0; i < slotCount; i++) {
            if (slotOpts[i] == null) {
                target = i;
                break;
            }
        }
        if (target < 0) {
            return;
        }
        slotOpts[target] = opt;
        opt.inSlot = target;
        if (allSlotsFilled()) {
            checkAnswer();
        }
        invalidate();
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
        if (feedback == 1 && running && now >= nextLevelAt) {
            advanceLevel();
        } else if (feedback == 2 && now >= wrongUntil) {
            clearSlots();
        }
        for (int i = fxList.size() - 1; i >= 0; i--) {
            if (now - fxList.get(i).start > HIT_FX_MS) {
                fxList.remove(i);
            }
        }
        drawGamePage(canvas, now);
    }

    private void drawTopBar(Canvas canvas, int total) {
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.015f);
        canvas.drawText("第", viewW * 0.165f, viewH * 0.068f, textPaint);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.026f);
        canvas.drawText(String.valueOf(level + 1), viewW * 0.190f, viewH * 0.071f, textPaint);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.015f);
        canvas.drawText("/ " + total + " 关", viewW * 0.218f, viewH * 0.068f, textPaint);

        float dotR = viewH * 0.0075f;
        float dotGap = dotR * 3.0f;
        float dotsStart = viewW * 0.315f;
        for (int i = 0; i < total; i++) {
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

        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.015f);
        canvas.drawText("分数", viewW * 0.955f - viewW * 0.075f, viewH * 0.068f, textPaint);
        textPaint.setColor(COL_GOLD);
        textPaint.setTextSize(viewW * 0.030f);
        canvas.drawText(String.valueOf(score), viewW * 0.955f, viewH * 0.072f, textPaint);

        fillRound(canvas, backRect, 12, 0x33FFFFFF);
        strokeRound(canvas, backRect, 12, 2, 0x55FFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.016f);
        canvas.drawText("返回", backRect.centerX(), backRect.centerY() + viewW * 0.006f, textPaint);
    }

    private void drawListPage(Canvas canvas) {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.038f);
        canvas.drawText("数学天平", viewW * 0.5f, viewH * 0.20f, textPaint);

        textPaint.setTextSize(viewW * 0.017f);
        textPaint.setColor(COL_DIM);
        canvas.drawText("把数字拖到右边天平盘里，让两边一样重！", viewW * 0.5f, viewH * 0.29f, textPaint);

        // 玩法示意动画：左边 1+2，从下方选项把 3 拖进右边问号槽，出现笑脸
        drawListDemo(canvas, SystemClock.elapsedRealtime());

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_DIM);
        textPaint.setTextSize(viewW * 0.017f);
        canvas.drawText("有时右边是  ? + ?  ，要拖两个数字哦", viewW * 0.5f, viewH * 0.645f, textPaint);

        fillRound(canvas, startRect, 18, 0xFF1E88E5);
        strokeRound(canvas, startRect, 18, 3, COL_BLUE);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.024f);
        canvas.drawText("开始闯关", startRect.centerX(), startRect.centerY() + viewW * 0.008f, textPaint);

        textPaint.setColor(0xFF607282);
        textPaint.setTextSize(viewW * 0.013f);
        canvas.drawText("共 " + QUESTIONS.length + " 关 · 答错可重试 · 返回键：返回游戏列表",
                viewW * 0.5f, viewH * 0.92f, textPaint);

        // 示意动画循环播放
        postInvalidateOnAnimation();
    }

    /**
     * 开始页玩法示意动画（约 4.6 秒一轮循环）：
     * 小天平左边显示 1 + 2，右边是问号槽；用手指从下方选项里把 3 拖进右边问号槽，出现笑脸。
     */
    private void drawListDemo(Canvas canvas, long now) {
        final long cycle = 4600;
        final long dragStart = 700;
        final long dragEnd = 2300;
        long t = now % cycle;

        float cx = viewW * 0.5f;
        float pivotY = viewH * 0.345f;
        float beamL = viewW * 0.13f;
        float panTop = viewH * 0.405f;
        float panH = viewH * 0.085f;
        float panCy = panTop + panH / 2f;
        float panW = viewW * 0.15f;
        RectF lPan = new RectF(cx - beamL - panW / 2f, panTop, cx - beamL + panW / 2f, panTop + panH);
        RectF rPan = new RectF(cx + beamL - panW / 2f, panTop, cx + beamL + panW / 2f, panTop + panH);

        // 底座、立柱、横梁、吊绳、支点
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF3B5568);
        canvas.drawRect(cx - viewW * 0.006f, pivotY, cx + viewW * 0.006f, viewH * 0.50f, paint);
        path.reset();
        path.moveTo(cx - viewW * 0.08f, viewH * 0.50f);
        path.lineTo(cx + viewW * 0.08f, viewH * 0.50f);
        path.lineTo(cx + viewW * 0.105f, viewH * 0.525f);
        path.lineTo(cx - viewW * 0.105f, viewH * 0.525f);
        path.close();
        canvas.drawPath(path, paint);
        rect.set(cx - beamL, pivotY - viewH * 0.007f, cx + beamL, pivotY + viewH * 0.007f);
        fillRound(canvas, rect, viewH * 0.007f, 0xFF9FB4C6);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xFF7E96AA);
        canvas.drawLine(cx - beamL, pivotY, lPan.left + panW * 0.12f, panTop, paint);
        canvas.drawLine(cx - beamL, pivotY, lPan.right - panW * 0.12f, panTop, paint);
        canvas.drawLine(cx + beamL, pivotY, rPan.left + panW * 0.12f, panTop, paint);
        canvas.drawLine(cx + beamL, pivotY, rPan.right - panW * 0.12f, panTop, paint);
        fillRound(canvas, lPan, 14, COL_CARD);
        strokeRound(canvas, lPan, 14, 3, COL_BORDER);
        fillRound(canvas, rPan, 14, COL_CARD);
        strokeRound(canvas, rPan, 14, 3, COL_BORDER);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COL_GOLD);
        canvas.drawCircle(cx, pivotY, viewW * 0.010f, paint);
        paint.setColor(COL_BG);
        canvas.drawCircle(cx, pivotY, viewW * 0.004f, paint);

        // 左盘：1 + 2
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.026f);
        canvas.drawText("1 + 2", lPan.centerX(), panCy + viewW * 0.009f, textPaint);

        // 选项行：2、3、5
        int[] opts = {2, 3, 5};
        float cardW = viewW * 0.075f;
        float cardH = viewH * 0.075f;
        float gap = viewW * 0.035f;
        float rowCy = viewH * 0.565f;
        float[] ox = new float[3];
        for (int i = 0; i < 3; i++) {
            ox[i] = cx + (i - 1) * (cardW + gap);
        }

        float dragT = -1;
        if (t >= dragStart && t <= dragEnd) {
            dragT = (t - dragStart) / (float) (dragEnd - dragStart);
        }
        boolean placed = t > dragEnd;
        float rcx = rPan.centerX();

        // 右盘：问号槽，放入后变成数字 3
        float slotW = viewW * 0.075f;
        float slotH = viewH * 0.07f;
        if (placed) {
            float pop = Math.min(1f, (t - dragEnd) / 160f);
            float bw = slotW * (0.85f + 0.15f * pop);
            float bh = slotH * (0.85f + 0.15f * pop);
            rect.set(rcx - bw / 2f, panCy - bh / 2f, rcx + bw / 2f, panCy + bh / 2f);
            fillRound(canvas, rect, 14, 0xFF1E5A8C);
            strokeRound(canvas, rect, 14, 4, COL_BLUE);
            textPaint.setColor(COL_TEXT);
            textPaint.setTextSize(bh * 0.55f);
            canvas.drawText("3", rcx, panCy + bh * 0.55f * 0.36f, textPaint);
        } else {
            rect.set(rcx - slotW / 2f, panCy - slotH / 2f, rcx + slotW / 2f, panCy + slotH / 2f);
            fillRound(canvas, rect, 14, 0x22344B60);
            strokeDashedRound(canvas, rect, 14, 3, withAlpha(COL_BLUE, 220));
            textPaint.setColor(COL_BLUE);
            textPaint.setTextSize(slotH * 0.56f);
            canvas.drawText("?", rcx, panCy + slotH * 0.56f * 0.36f, textPaint);
        }

        // 选项块（3 在拖动/放入期间隐藏）
        for (int i = 0; i < 3; i++) {
            if (i == 1 && (dragT >= 0 || placed)) {
                continue;
            }
            rect.set(ox[i] - cardW / 2f, rowCy - cardH / 2f, ox[i] + cardW / 2f, rowCy + cardH / 2f);
            fillRound(canvas, rect, 16, 0xFF172836);
            strokeDashedRound(canvas, rect, 16, 3, withAlpha(COL_BLUE, 210));
            textPaint.setColor(COL_TEXT);
            textPaint.setTextSize(cardH * 0.55f);
            canvas.drawText(String.valueOf(opts[i]), ox[i], rowCy + cardH * 0.55f * 0.36f, textPaint);
        }

        // 拖动中的实体块 + 手指图标
        if (dragT >= 0) {
            float sx = ox[1];
            float sy = rowCy;
            float tx = rcx;
            float ty = panCy;
            float c1x = sx;
            float c1y = sy - viewH * 0.09f;
            float c2x = tx;
            float c2y = ty + viewH * 0.09f;
            float u = 1 - dragT;
            float gx = u * u * u * sx + 3 * u * u * dragT * c1x + 3 * u * dragT * dragT * c2x
                    + dragT * dragT * dragT * tx;
            float gy = u * u * u * sy + 3 * u * u * dragT * c1y + 3 * u * dragT * dragT * c2y
                    + dragT * dragT * dragT * ty;
            float s = 1f + 0.1f * Math.min(1f, dragT * 4);
            float gw = cardW * s;
            float gh = cardH * s;
            rect.set(gx - gw / 2f, gy - gh / 2f, gx + gw / 2f, gy + gh / 2f);
            fillRound(canvas, rect, 16, 0xFF1E5A8C);
            strokeRound(canvas, rect, 16, 4, COL_BLUE);
            textPaint.setColor(COL_TEXT);
            textPaint.setTextSize(gh * 0.55f);
            canvas.drawText("3", gx, gy + gh * 0.55f * 0.36f, textPaint);
            drawFinger(canvas, gx + gw * 0.10f, gy + gh * 0.42f, viewW * 0.032f, 0xFFFFFFFF);
        }

        // 放入后的笑脸
        if (placed) {
            float pop = Math.min(1f, (t - dragEnd) / 220f);
            float r = viewW * 0.022f * pop;
            float fx = rcx + viewW * 0.085f;
            float fy = panTop - viewH * 0.045f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COL_GREEN);
            canvas.drawCircle(fx, fy, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(fx, fy, r, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF143A24);
            canvas.drawCircle(fx - r * 0.36f, fy - r * 0.18f, r * 0.11f, paint);
            canvas.drawCircle(fx + r * 0.36f, fy - r * 0.18f, r * 0.11f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(r * 0.14f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFF143A24);
            path.reset();
            path.addArc(fx - r * 0.42f, fy - r * 0.28f, fx + r * 0.42f, fy + r * 0.44f, 20, 140);
            canvas.drawPath(path, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }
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
            boolean focused = doneFocus == i;
            fillRound(canvas, r, 18, i == 0 ? 0xFF1E88E5 : 0x33FFFFFF);
            strokeRound(canvas, r, 18, focused ? 5 : 3, i == 0 ? COL_BLUE : 0x88FFFFFF);
            textPaint.setColor(COL_TEXT);
            textPaint.setTextSize(viewW * 0.022f);
            canvas.drawText(i == 0 ? "再玩一次" : "返回列表", r.centerX(), r.centerY() + viewW * 0.007f, textPaint);
        }
    }

    private void drawGamePage(Canvas canvas, long now) {
        Question q = QUESTIONS[level];
        drawTopBar(canvas, QUESTIONS.length);

        // 天平摆动角度：答对/答错时晃一下
        float tilt = 0;
        if (feedback != 0) {
            float t = (now - feedbackAt) / 1000f;
            tilt = (float) (Math.sin(t * 14) * 7 * Math.exp(-t * 2.2));
        }
        canvas.save();
        canvas.rotate(tilt, pivotX, pivotY);
        drawBalance(canvas);
        // 左边算式
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(viewW * 0.05f);
        canvas.drawText(q.expr, leftPan.centerX(), panCy + viewW * 0.018f, textPaint);

        // 右边问号槽
        if (q.twoSlots) {
            textPaint.setColor(COL_DIM);
            textPaint.setTextSize(viewW * 0.034f);
            canvas.drawText("+", rightCx, panCy + viewW * 0.012f, textPaint);
        }
        for (int i = 0; i < slotCount; i++) {
            RectF sr = slotRects[i];
            Option filled = slotOpts[i];
            if (filled != null) {
                drawFilledBlock(canvas, sr.centerX(), sr.centerY(), sr.width(), sr.height(), filled.value);
            } else {
                int slotCol = feedback == 2 ? COL_RED : COL_BLUE;
                fillRound(canvas, sr, 16, 0x22344B60);
                if (feedback == 0) {
                    strokeDashedRound(canvas, sr, 16, 4, withAlpha(slotCol, 230));
                } else {
                    strokeRound(canvas, sr, 16, 4, slotCol);
                }
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setColor(slotCol);
                textPaint.setTextSize(sr.height() * 0.56f);
                canvas.drawText("?", sr.centerX(), sr.centerY() + sr.height() * 0.20f, textPaint);
            }
        }
        canvas.restore();

        // 被手指拖着的卡片（放大 + 投影，不随天平倾斜）
        for (Option o : options) {
            if (o.dragging) {
                float s = 1.12f;
                float dw = rowCardW * s;
                float dh = rowCardH * s;
                rect.set(o.dragCx - dw / 2f + 4, o.dragCy - dh / 2f + 8,
                        o.dragCx + dw / 2f + 4, o.dragCy + dh / 2f + 8);
                fillRound(canvas, rect, 20, 0x55000000);
                drawFilledBlock(canvas, o.dragCx, o.dragCy, dw, dh, o.value);
            }
        }

        // 下方选项块：虚线边框的“可拖拽块”样式
        for (int i = 0; i < options.size(); i++) {
            Option o = options.get(i);
            if (o.dragging || o.inSlot >= 0) {
                continue;
            }
            drawDragBlock(canvas, o.rowCx, o.rowCy, rowCardW, rowCardH, o.value);
            if (i == focusIndex && feedback == 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(4);
                paint.setColor(0xCCFFFFFF);
                rect.set(o.rowCx - rowCardW / 2f - 5, o.rowCy - rowCardH / 2f - 5,
                        o.rowCx + rowCardW / 2f + 5, o.rowCy + rowCardH / 2f + 5);
                canvas.drawRoundRect(rect, 20, 20, paint);
            }
        }

        // 反馈文字 + 特效
        if (feedback == 1) {
            float t = Math.min(1f, (now - feedbackAt) / 260f);
            textPaint.setTextSize(viewW * 0.022f * (0.6f + 0.4f * t));
            textPaint.setColor(COL_GREEN);
            canvas.drawText(feedbackText, viewW * 0.5f, viewH * 0.707f, textPaint);
            if (!fxList.isEmpty()) {
                drawHitFx(canvas, now);
            }
        } else if (feedback == 2) {
            float t = Math.min(1f, (now - feedbackAt) / 220f);
            textPaint.setTextSize(viewW * 0.022f * (0.6f + 0.4f * t));
            textPaint.setColor(COL_RED);
            canvas.drawText(feedbackText, viewW * 0.5f, viewH * 0.707f, textPaint);
            drawMissFx(canvas, now);
        }
    }

    private void drawBalance(Canvas canvas) {
        // 底座 + 立柱
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF3B5568);
        canvas.drawRect(pivotX - viewW * 0.008f, pivotY, pivotX + viewW * 0.008f, viewH * 0.63f, paint);
        path.reset();
        path.moveTo(viewW * 0.40f, viewH * 0.63f);
        path.lineTo(viewW * 0.60f, viewH * 0.63f);
        path.lineTo(viewW * 0.64f, viewH * 0.675f);
        path.lineTo(viewW * 0.36f, viewH * 0.675f);
        path.close();
        canvas.drawPath(path, paint);

        // 横梁
        rect.set(pivotX - beamL, pivotY - viewH * 0.011f, pivotX + beamL, pivotY + viewH * 0.011f);
        fillRound(canvas, rect, viewH * 0.011f, 0xFF9FB4C6);

        // 吊绳
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setColor(0xFF7E96AA);
        drawLine(canvas, pivotX - beamL, pivotY, leftPan.left + viewW * 0.035f, panTopY);
        drawLine(canvas, pivotX - beamL, pivotY, leftPan.right - viewW * 0.035f, panTopY);
        drawLine(canvas, pivotX + beamL, pivotY, rightPan.left + viewW * 0.035f, panTopY);
        drawLine(canvas, pivotX + beamL, pivotY, rightPan.right - viewW * 0.035f, panTopY);

        // 天平盘
        drawPan(canvas, leftPan);
        drawPan(canvas, rightPan);

        // 支点
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COL_GOLD);
        canvas.drawCircle(pivotX, pivotY, viewW * 0.018f, paint);
        paint.setColor(0xFF13202B);
        canvas.drawCircle(pivotX, pivotY, viewW * 0.007f, paint);
    }

    private void drawPan(Canvas canvas, RectF pan) {
        fillRound(canvas, pan, 22, COL_CARD);
        strokeRound(canvas, pan, 22, 3, COL_BORDER);
        // 盘底加厚
        rect.set(pan.left + pan.width() * 0.12f, pan.bottom - pan.height() * 0.09f,
                pan.right - pan.width() * 0.12f, pan.bottom);
        fillRound(canvas, rect, 8, 0xFF2B4459);
    }

    private void drawLine(Canvas canvas, float x1, float y1, float x2, float y2) {
        canvas.drawLine(x1, y1, x2, y2, paint);
    }

    /** 已放进槽里/正在被拖的实体数字块：蓝色实底 + 实线边。 */
    private void drawFilledBlock(Canvas canvas, float cx, float cy, float w, float h, int value) {
        rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        fillRound(canvas, rect, 18, 0xFF1E5A8C);
        strokeRound(canvas, rect, 18, 4, COL_BLUE);
        float ts = Math.min(h * 0.55f, viewW * 0.045f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(ts);
        canvas.drawText(String.valueOf(value), cx, cy + ts * 0.36f, textPaint);
    }

    /** 待拖动选项块：虚线边框 + 深色底，和实心按钮区分开。 */
    private void drawDragBlock(Canvas canvas, float cx, float cy, float w, float h, int value) {
        rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        fillRound(canvas, rect, 20, 0xFF172836);
        strokeDashedRound(canvas, rect, 20, 4, withAlpha(COL_BLUE, 210));
        float ts = Math.min(h * 0.55f, viewW * 0.045f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(ts);
        canvas.drawText(String.valueOf(value), cx, cy + ts * 0.36f, textPaint);
    }

    /** 简笔手势图标：食指朝上，指尖在 (fx, fy)。 */
    private void drawFinger(Canvas canvas, float fx, float fy, float h, int color) {
        float sw = h * 0.62f;
        rect.set(fx - sw / 2f, fy, fx + sw / 2f, fy + h * 0.42f);
        fillRound(canvas, rect, sw * 0.32f, color);
        rect.set(fx - h * 0.075f, fy - h * 0.20f, fx + h * 0.075f, fy + h * 0.26f);
        fillRound(canvas, rect, h * 0.075f, color);
        rect.set(fx + sw * 0.22f, fy + h * 0.10f, fx + sw * 0.22f + h * 0.20f, fy + h * 0.32f);
        fillRound(canvas, rect, h * 0.09f, color);
    }

    private void strokeDashedRound(Canvas canvas, RectF r, float radius, float width, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        paint.setPathEffect(new DashPathEffect(new float[]{width * 2.4f, width * 1.8f}, 0));
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setPathEffect(null);
    }

    private void drawHitFx(Canvas canvas, long now) {
        for (int k = 0; k < fxList.size(); k++) {
            StarsFx fx = fxList.get(k);
            float t = (now - fx.start) / (float) HIT_FX_MS;
            if (t < 0 || t > 1) {
                continue;
            }
            for (int i = 0; i < 8; i++) {
                double ang = Math.toRadians(i * 45 + (fx.seed % 30) + 40 * t);
                float dist = viewW * (0.02f + 0.22f * (float) Math.sqrt(t));
                float sx = fx.cx + (float) Math.cos(ang) * dist;
                float sy = fx.cy + (float) Math.sin(ang) * dist * 0.65f;
                float sr = viewW * (0.024f - 0.010f * t);
                int alpha = (int) (255 * (1 - t * 0.75f));
                paint.setColor(((i % 2 == 0 ? COL_GOLD : 0xFFFFF176) & 0x00FFFFFF) | (alpha << 24));
                drawStar(canvas, sx, sy, sr, sr * 0.45f, (fx.seed + i * 37) % 360 + 120 * t);
            }
            float pop = t < 0.2f ? (t / 0.2f) : 1f;
            float r = viewW * 0.042f * pop;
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
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(0xFF143A24, faceAlpha));
            canvas.drawCircle(cx - r * 0.36f, cy - r * 0.18f, r * 0.11f, paint);
            canvas.drawCircle(cx + r * 0.36f, cy - r * 0.18f, r * 0.11f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(r * 0.14f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(withAlpha(0xFF143A24, faceAlpha));
            path.reset();
            path.addArc(cx - r * 0.42f, cy - r * 0.28f, cx + r * 0.42f, cy + r * 0.44f, 20, 140);
            canvas.drawPath(path, paint);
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
        float cx = rightCx + viewW * 0.20f;
        float cy = panCy - viewH * 0.14f;
        int alpha = (int) (255 * Math.min(1f, (1 - t) * 2f + 0.15f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(COL_RED, alpha));
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(viewW * 0.004f);
        paint.setColor(withAlpha(0xFFFFFFFF, alpha));
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xFF4A1A0A, alpha));
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.14f, r * 0.11f, paint);
        canvas.drawCircle(cx + r * 0.34f, cy - r * 0.14f, r * 0.11f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.12f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(withAlpha(0xFF4A1A0A, alpha));
        path.reset();
        path.moveTo(cx - r * 0.52f, cy - r * 0.42f);
        path.lineTo(cx - r * 0.18f, cy - r * 0.28f);
        canvas.drawPath(path, paint);
        path.reset();
        path.moveTo(cx + r * 0.52f, cy - r * 0.42f);
        path.lineTo(cx + r * 0.18f, cy - r * 0.28f);
        canvas.drawPath(path, paint);
        path.reset();
        path.addArc(cx - r * 0.40f, cy + r * 0.10f, cx + r * 0.40f, cy + r * 0.66f, 200, 140);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xFF81D4FA, alpha));
        canvas.drawCircle(cx - r * 0.38f, cy + r * 0.10f + r * 0.25f * t, r * 0.10f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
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
        path.reset();
        double base = Math.toRadians(rotDeg - 90);
        for (int i = 0; i < 10; i++) {
            float rad = (i % 2 == 0) ? outer : inner;
            double ang = base + i * Math.PI / 5.0;
            float px = cx + (float) (Math.cos(ang) * rad);
            float py = cy + (float) (Math.sin(ang) * rad);
            if (i == 0) {
                path.moveTo(px, py);
            } else {
                path.lineTo(px, py);
            }
        }
        path.close();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(path, paint);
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
