package cn.readpad.touchdemo.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 打地鼠舞台：纯 HID 触点驱动的点触演示。
 * 单人：全屏 3×3 洞；双人PK：左右各半屏 3×3 洞，各算各的分。
 * 每个触点在 DOWN 瞬间判定一次命中，支持多指同时拍打不同目标。
 */
public class GameView extends View {
    private static final String TAG = "TouchDemo";
    private static final int RAW_MAX = 16384;
    public static final int MODE_SINGLE = 1;
    public static final int MODE_PK = 2;
    public static final int DIFF_EASY = 0;
    public static final int DIFF_NORMAL = 1;
    public static final int DIFF_HARD = 2;
    public static final long GAME_DURATION_MS = 30000;
    private static final long STROKE_TIMEOUT_MS = 500;

    private static final int COL_BG = 0xFF13202B;
    private static final int COL_HOLE_OUT = 0xFF0A1218;
    private static final int COL_HOLE_RIM = 0xFF3B5A70;
    private static final int COL_HOLE_IN = 0xFF1A2E3E;
    private static final int COL_MOLE = 0xFFC97B3C;
    private static final int COL_MOLE_FACE = 0xFFE8B27A;
    private static final int COL_TEXT = 0xFFF2F5F8;
    private static final int COL_DIM = 0xFF8FA3B5;

    public interface Listener {
        void onGameOver(int[] scores, int[] hits, int[] taps);

        /** 命中一只地鼠（用于播放得分音效）。 */
        void onHit(boolean pk, int player);

        /** 点空（用于播放失误音效）。 */
        void onMiss(boolean pk, int player);
    }

    private static final class Hole {
        float cx;
        float cy;
        float r;
        int player;
    }

    private static final class Mole {
        int hole;
        int player;
        long bornAt;
        long until;
    }

    private static final class Ring {
        float x;
        float y;
        float r;
        long start;
        long dur;
        int color;
        boolean fill;
    }

    /** 得分/失误表情特效：命中 = 笑脸 + 星星迸发 + “+1”，失误 = 沮丧哭脸。 */
    private static final int FX_HIT = 0;
    private static final int FX_MISS = 1;

    private static final class Fx {
        int type;
        float x;
        float y;
        float r;
        long start;
        long dur;
        int seed;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fxTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF fxRect = new RectF();
    private final Path starPath = new Path();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();

    private final ArrayList<Hole> holes = new ArrayList<>();
    private final ArrayList<Mole> moles = new ArrayList<>();
    private final ArrayList<Ring> rings = new ArrayList<>();
    private final ArrayList<Fx> fxList = new ArrayList<>();
    /** 当前处于按下状态的触点：key → 最近一次收到的时间。 */
    private final Map<Long, Long> activeTouches = new HashMap<>();

    private int mode = 0;
    private int players = 1;
    private int difficulty = DIFF_NORMAL;
    /** 当前难度的出鼠节奏参数（由 applyDifficulty 按 单人/PK 计算）。 */
    private long spawnBase;
    private int spawnRand;
    private int maxMoles;
    private long moleLife;
    private int[] scores = new int[2];
    private int[] hits = new int[2];
    private int[] taps = new int[2];
    private int[] combo = new int[2];
    private int[] bestCombo = new int[2];
    private long startAt;
    private long nextSpawnAt;
    private long nextSpawnPlayerToggle;

    private int viewW;
    private int viewH;
    private volatile int fps;
    private volatile int activeTouchCount;
    private boolean running;
    private Listener listener;

    public GameView(Context context) {
        super(context);
        setBackgroundColor(COL_BG);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setFps(int fps) {
        this.fps = fps;
    }

    public boolean isRunning() {
        return running;
    }

    public int getMode() {
        return mode;
    }

    public int[] getScores() {
        return scores.clone();
    }

    public int[] getHits() {
        return hits.clone();
    }

    public int[] getTaps() {
        return taps.clone();
    }

    public int[] getBestCombo() {
        return bestCombo.clone();
    }

    public int getDifficulty() {
        return difficulty;
    }

    public void start(int newMode, int newDifficulty) {
        mode = newMode;
        difficulty = newDifficulty;
        players = mode == MODE_PK ? 2 : 1;
        scores = new int[2];
        hits = new int[2];
        taps = new int[2];
        combo = new int[2];
        bestCombo = new int[2];
        moles.clear();
        rings.clear();
        fxList.clear();
        activeTouches.clear();
        freshTouchKeys.clear();
        activeTouchCount = 0;
        applyDifficulty();
        buildHoles();
        startAt = SystemClock.elapsedRealtime();
        nextSpawnAt = startAt + 700;
        nextSpawnPlayerToggle = 0;
        running = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
        Log.i(TAG, "game start mode=" + mode + " difficulty=" + difficulty);
    }

    /** 难度决定出鼠间隔与地鼠停留时间：普通难度约 1 秒出一只，简单/困难依次更慢/更快。 */
    private void applyDifficulty() {
        boolean single = players == 1;
        switch (difficulty) {
            case DIFF_EASY:
                spawnBase = single ? 1450 : 1250;
                spawnRand = single ? 350 : 300;
                maxMoles = single ? 2 : 1;
                moleLife = single ? 2600 : 2300;
                break;
            case DIFF_HARD:
                spawnBase = single ? 650 : 560;
                spawnRand = single ? 150 : 120;
                maxMoles = single ? 3 : 2;
                moleLife = single ? 1300 : 1200;
                break;
            case DIFF_NORMAL:
            default:
                spawnBase = single ? 850 : 850;
                spawnRand = single ? 150 : 150;
                maxMoles = single ? 3 : 2;
                moleLife = single ? 1700 : 1600;
                break;
        }
    }

    private static String diffName(int diff) {
        switch (diff) {
            case DIFF_EASY:
                return "简单";
            case DIFF_HARD:
                return "困难";
            default:
                return "普通";
        }
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(tick);
    }

    /** HID 读线程调用：转主线程处理。 */
    public void postTouchPoint(final TouchPoint p) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                handleTouch(p);
            }
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewW = w;
        viewH = h;
        buildHoles();
    }

    private void buildHoles() {
        holes.clear();
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        float[] rows = {0.31f, 0.52f, 0.73f};
        if (players <= 1) {
            float[] cols = {0.25f, 0.5f, 0.75f};
            float r = Math.min(viewW, viewH) * 0.085f;
            addGrid(cols, rows, r, 0);
        } else {
            float r = Math.min(viewW, viewH) * 0.062f;
            addGrid(new float[]{0.10f, 0.25f, 0.40f}, rows, r, 0);
            addGrid(new float[]{0.60f, 0.75f, 0.90f}, rows, r, 1);
        }
    }

    private void addGrid(float[] cols, float[] rows, float r, int player) {
        for (float fc : cols) {
            for (float fr : rows) {
                Hole hole = new Hole();
                hole.cx = viewW * fc;
                hole.cy = viewH * fr;
                hole.r = r;
                hole.player = player;
                holes.add(hole);
            }
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - startAt >= GAME_DURATION_MS) {
                finish();
                return;
            }
            spawnLogic(now);
            // 过期地鼠
            Iterator<Mole> it = moles.iterator();
            while (it.hasNext()) {
                Mole m = it.next();
                if (now >= m.until) {
                    it.remove();
                    combo[m.player] = 0;
                }
            }
            // 过期触点（未收到 UP 的兜底）
            Iterator<Map.Entry<Long, Long>> tit = activeTouches.entrySet().iterator();
            while (tit.hasNext()) {
                if (now - tit.next().getValue() > STROKE_TIMEOUT_MS) {
                    tit.remove();
                }
            }
            activeTouchCount = activeTouches.size();
            // 过期动画环
            Iterator<Ring> rit = rings.iterator();
            while (rit.hasNext()) {
                Ring rg = rit.next();
                if (now - rg.start > rg.dur) {
                    rit.remove();
                }
            }
            // 过期得分/失误表情特效
            Iterator<Fx> fit = fxList.iterator();
            while (fit.hasNext()) {
                Fx fx = fit.next();
                if (now - fx.start > fx.dur) {
                    fit.remove();
                }
            }
            invalidate();
            handler.postDelayed(this, 16);
        }
    };

    private void finish() {
        running = false;
        handler.removeCallbacks(tick);
        invalidate();
        Log.i(TAG, "game over scores=" + scores[0] + "/" + scores[1]);
        if (listener != null) {
            listener.onGameOver(scores.clone(), hits.clone(), taps.clone());
        }
    }

    private void spawnLogic(long now) {
        if (now < nextSpawnAt) {
            return;
        }
        boolean single = players == 1;
        nextSpawnAt = now + spawnBase + random.nextInt(spawnRand);
        if (single) {
            if (countMoles(0) < maxMoles) {
                spawnMole(0, moleLife);
            }
        } else {
            int p = (int) (nextSpawnPlayerToggle & 1);
            nextSpawnPlayerToggle++;
            if (countMoles(p) >= maxMoles) {
                p = 1 - p;
            }
            if (countMoles(p) < maxMoles) {
                spawnMole(p, moleLife);
            }
        }
    }

    private int countMoles(int player) {
        int n = 0;
        for (Mole m : moles) {
            if (m.player == player) {
                n++;
            }
        }
        return n;
    }

    private boolean holeOccupied(int holeIndex) {
        for (Mole m : moles) {
            if (m.hole == holeIndex) {
                return true;
            }
        }
        return false;
    }

    private void spawnMole(int player, long lifeMs) {
        ArrayList<Integer> free = new ArrayList<>();
        for (int i = 0; i < holes.size(); i++) {
            Hole h = holes.get(i);
            if (h.player == player && !holeOccupied(i)) {
                free.add(i);
            }
        }
        if (free.isEmpty()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        Mole m = new Mole();
        m.hole = free.get(random.nextInt(free.size()));
        m.player = player;
        m.bornAt = now;
        m.until = now + lifeMs;
        moles.add(m);
    }

    private void handleTouch(TouchPoint p) {
        if (!running || viewW <= 0 || viewH <= 0) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long key = p.strokeKey();
        if (p.state == 0) {
            activeTouches.remove(key);
            activeTouchCount = activeTouches.size();
            return;
        }
        activeTouches.put(key, now);
        activeTouchCount = activeTouches.size();
        if (now - startAt < 300) {
            return; // 开局保护，避免误触
        }
        float x = p.rawX * (float) viewW / RAW_MAX;
        float y = p.rawY * (float) viewH / RAW_MAX;
        if (viewH > 0 && y < viewH * 0.09f) {
            return; // 顶部 HUD 区域不参与点触
        }
        // 新的 DOWN 才算一次点按（持续 DOWN 的后续点是同一次按压的移动）
        boolean freshDown = isFreshDown(key, now);
        if (!freshDown) {
            return;
        }
        int player = 0;
        if (players == 2) {
            if (x > viewW * 0.55f) {
                player = 1;
            } else if (x < viewW * 0.45f) {
                player = 0;
            } else {
                return; // 中间分隔区
            }
        }
        taps[player]++;
        int hitIndex = -1;
        for (int i = 0; i < moles.size(); i++) {
            Mole m = moles.get(i);
            if (m.player != player) {
                continue;
            }
            Hole h = holes.get(m.hole);
            float dx = x - h.cx;
            float dy = y - h.cy;
            float rr = h.r * 1.05f;
            if (dx * dx + dy * dy <= rr * rr) {
                hitIndex = i;
                break;
            }
        }
        if (hitIndex >= 0) {
            Mole m = moles.remove(hitIndex);
            Hole h = holes.get(m.hole);
            scores[player]++;
            hits[player]++;
            combo[player]++;
            if (combo[player] > bestCombo[player]) {
                bestCombo[player] = combo[player];
            }
            addRing(h.cx, h.cy, h.r * 1.2f, 320, 0xFFFFD54F, false);
            addRing(x, y, h.r * 0.35f, 260, 0xFFFF5252, false);
            addFx(FX_HIT, h.cx, h.cy, h.r, 820);
            if (listener != null) {
                listener.onHit(players == 2, player);
            }
            spawnMole(player, moleLife * 3 / 4);
        } else {
            combo[player] = 0;
            addRing(x, y, viewH * 0.045f, 260, 0xCCFFFFFF, false);
            addFx(FX_MISS, x, y, viewH * 0.045f, 650);
            if (listener != null) {
                listener.onMiss(players == 2, player);
            }
        }
    }

    private void addFx(int type, float x, float y, float r, long dur) {
        Fx fx = new Fx();
        fx.type = type;
        fx.x = x;
        fx.y = y;
        fx.r = Math.max(r, 24f);
        fx.start = SystemClock.elapsedRealtime();
        fx.dur = dur;
        fx.seed = random.nextInt(1000);
        fxList.add(fx);
    }

    /** 同一个 strokeKey 首次 DOWN 返回 true；持续收到的 state=1 不重复计为点触。 */
    private boolean isFreshDown(long key, long now) {
        Long lastSeen = freshTouchKeys.put(key, now);
        if (lastSeen == null) {
            return true;
        }
        if (now - lastSeen > STROKE_TIMEOUT_MS) {
            return true;
        }
        return false;
    }

    private final Map<Long, Long> freshTouchKeys = new HashMap<>();

    private void addRing(float x, float y, float r, long dur, int color, boolean fill) {
        Ring rg = new Ring();
        rg.x = x;
        rg.y = y;
        rg.r = r;
        rg.start = SystemClock.elapsedRealtime();
        rg.dur = dur;
        rg.color = color;
        rg.fill = fill;
        rings.add(rg);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        float density = getResources().getDisplayMetrics().density;

        // 双人模式中线
        if (players == 2) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, 2f * density));
            paint.setColor(0xFF2C4254);
            canvas.drawLine(viewW * 0.5f, viewH * 0.15f, viewW * 0.5f, viewH * 0.88f, paint);
        }

        // 洞
        for (Hole h : holes) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COL_HOLE_OUT);
            canvas.drawCircle(h.cx, h.cy, h.r * 1.08f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, h.r * 0.14f));
            paint.setColor(COL_HOLE_RIM);
            canvas.drawCircle(h.cx, h.cy, h.r * 0.98f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COL_HOLE_IN);
            canvas.drawCircle(h.cx, h.cy, h.r * 0.88f, paint);
        }

        // 地鼠
        for (Mole m : moles) {
            Hole h = holes.get(m.hole);
            float age = now - m.bornAt;
            float scale = Math.min(1f, age / 120f);
            float remain = m.until - now;
            if (remain < 250) {
                scale *= Math.max(0.35f, remain / 250f);
            }
            drawMole(canvas, h.cx, h.cy, h.r * 0.8f * scale, density);
        }

        // 动画环
        for (Ring rg : rings) {
            float t = (now - rg.start) / (float) rg.dur;
            if (t < 0 || t > 1) {
                continue;
            }
            float radius = rg.r * (0.7f + 0.6f * t);
            int alpha = (int) (255 * (1 - t));
            paint.setStyle(rg.fill ? Paint.Style.FILL : Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, 4f * density));
            paint.setColor((rg.color & 0x00FFFFFF) | (alpha << 24));
            canvas.drawCircle(rg.x, rg.y, radius, paint);
        }

        // 得分/失误表情特效
        for (Fx fx : fxList) {
            float t = (now - fx.start) / (float) fx.dur;
            if (t < 0 || t > 1) {
                continue;
            }
            if (fx.type == FX_HIT) {
                drawHitFx(canvas, fx, t, density);
            } else {
                drawMissFx(canvas, fx, t, density);
            }
        }

        // HUD
        textPaint.setFakeBoldText(false);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(COL_TEXT);
        textPaint.setTextSize(Math.max(20f, 24f * density));
        long remainSec = Math.max(0, (GAME_DURATION_MS - (now - startAt) + 999) / 1000);
        if (players == 2) {
            textPaint.setColor(0xFF4FC3F7);
            // 让开左上角统一的返回按钮
            canvas.drawText("左方  " + scores[0], viewW * 0.155f, viewH * 0.075f, textPaint);
            textPaint.setColor(0xFFFF8A65);
            textPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("右方  " + scores[1], viewW * 0.97f, viewH * 0.075f, textPaint);
        } else {
            canvas.drawText("得分  " + scores[0], viewW * 0.155f, viewH * 0.075f, textPaint);
        }
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(remainSec <= 5 ? 0xFFFF5252 : COL_TEXT);
        textPaint.setTextSize(Math.max(22f, 26f * density));
        canvas.drawText(remainSec + " s", viewW * 0.5f, viewH * 0.075f, textPaint);

        textPaint.setTextSize(Math.max(12f, 13f * density));
        textPaint.setColor(COL_DIM);
        textPaint.setFakeBoldText(false);
        String stats;
        if (players == 2) {
            stats = "难度 " + diffName(difficulty) + "    命中率 左 " + rate(0) + "%  右 " + rate(1)
                    + "%    最高连击 左 " + bestCombo[0]
                    + "  右 " + bestCombo[1] + "    触点 " + activeTouchCount + "    " + fps + " fps";
        } else {
            stats = "难度 " + diffName(difficulty) + "    最高连击 " + bestCombo[0] + "    命中率 "
                    + rate(0) + "%    活跃触点 " + activeTouchCount + "    HID " + fps + " fps";
        }
        canvas.drawText(stats, viewW * 0.5f, viewH * 0.105f, textPaint);

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(0xFF607282);
        textPaint.setTextSize(Math.max(11f, 12f * density));
        canvas.drawText("多点同时拍打 · 左上角：返回菜单", viewW * 0.5f, viewH - 14 * density, textPaint);
    }

    private int rate(int player) {
        if (taps[player] <= 0) {
            return 0;
        }
        return Math.round(hits[player] * 100f / taps[player]);
    }

    // ---------------- 得分 / 失误 表情特效 ----------------

    /** 命中：绿色笑脸弹出 + 星星迸发 + “+1”上浮。 */
    private void drawHitFx(Canvas canvas, Fx fx, float t, float density) {
        // 弹出曲线：前 18% 快速放大并略微过冲，之后缓慢回落
        float pop;
        if (t < 0.18f) {
            float k = t / 0.18f;
            pop = 0.3f + 1.0f * (1f - (1f - k) * (1f - k));
        } else {
            float k = (t - 0.18f) / 0.82f;
            pop = 1.3f - 0.3f * k;
        }
        float alpha = t < 0.65f ? 1f : Math.max(0f, 1f - (t - 0.65f) / 0.35f);
        float cx = fx.x;
        float cy = fx.y - fx.r * 0.15f * t;

        // 底部光晕
        fxPaint.setStyle(Paint.Style.FILL);
        fxPaint.setColor(withAlpha(0xFFFFEB3B, 0.28f * alpha));
        canvas.drawCircle(cx, cy, fx.r * 1.15f * pop, fxPaint);

        // 星星迸发（6 颗，向外飞散并旋转）
        for (int i = 0; i < 6; i++) {
            float base = (fx.seed * 37 + i * 60) % 360;
            double ang = Math.toRadians(base + 40 * t);
            float dist = fx.r * (0.55f + 0.75f * (float) Math.sqrt(t));
            float sx = cx + (float) Math.cos(ang) * dist;
            float sy = cy + (float) Math.sin(ang) * dist * 0.85f;
            float sr = fx.r * (0.24f - 0.10f * t);
            float rot = (base + 120 * t);
            fxPaint.setColor(withAlpha(i % 2 == 0 ? 0xFFFFD54F : 0xFFFFF176, alpha));
            drawStar(canvas, sx, sy, sr, sr * 0.45f, rot, fxPaint);
        }

        // 笑脸圆盘
        float sr = fx.r * 0.58f * pop;
        fxPaint.setColor(withAlpha(0xFF43D17A, alpha));
        canvas.drawCircle(cx, cy, sr, fxPaint);
        fxPaint.setStyle(Paint.Style.STROKE);
        fxPaint.setStrokeCap(Paint.Cap.ROUND);
        fxPaint.setStrokeWidth(Math.max(2f, sr * 0.11f));
        fxPaint.setColor(withAlpha(0xFFFFFFFF, alpha));
        canvas.drawCircle(cx, cy, sr * 0.94f, fxPaint);
        // 眼睛（笑眼：向上弯的弧）
        float ex = sr * 0.32f;
        float ey = cy - sr * 0.18f;
        float er = sr * 0.16f;
        fxPaint.setStyle(Paint.Style.STROKE);
        fxPaint.setStrokeWidth(Math.max(2f, sr * 0.12f));
        fxRect.set(cx - ex - er, ey - er, cx - ex + er, ey + er);
        canvas.drawArc(fxRect, 200, 140, false, fxPaint);
        fxRect.set(cx + ex - er, ey - er, cx + ex + er, ey + er);
        canvas.drawArc(fxRect, 200, 140, false, fxPaint);
        // 大笑嘴（下弯的大弧）
        fxRect.set(cx - sr * 0.42f, cy - sr * 0.1f, cx + sr * 0.42f, cy + sr * 0.58f);
        canvas.drawArc(fxRect, 15, 150, false, fxPaint);

        // “+1” 上浮
        fxTextPaint.setColor(withAlpha(0xFFFFF176, alpha));
        fxTextPaint.setTextAlign(Paint.Align.CENTER);
        fxTextPaint.setFakeBoldText(true);
        fxTextPaint.setTextSize(Math.max(18f, fx.r * 0.72f));
        canvas.drawText("+1", cx, cy - fx.r * (0.85f + 0.55f * t), fxTextPaint);
    }

    /** 失误：橙红色沮丧哭脸弹出并淡出。 */
    private void drawMissFx(Canvas canvas, Fx fx, float t, float density) {
        float pop;
        if (t < 0.2f) {
            float k = t / 0.2f;
            pop = 0.35f + 0.85f * (1f - (1f - k) * (1f - k));
        } else {
            pop = 1.2f - 0.2f * ((t - 0.2f) / 0.8f);
        }
        float alpha = t < 0.6f ? 1f : Math.max(0f, 1f - (t - 0.6f) / 0.4f);
        float cx = fx.x;
        float cy = fx.y + fx.r * 0.25f * t;
        float sr = fx.r * 0.72f * pop;

        // 圆脸
        fxPaint.setStyle(Paint.Style.FILL);
        fxPaint.setColor(withAlpha(0xFFFF7043, alpha));
        canvas.drawCircle(cx, cy, sr, fxPaint);
        fxPaint.setStyle(Paint.Style.STROKE);
        fxPaint.setStrokeCap(Paint.Cap.ROUND);
        fxPaint.setStrokeWidth(Math.max(2f, sr * 0.1f));
        fxPaint.setColor(withAlpha(0xFFFFFFFF, alpha));
        canvas.drawCircle(cx, cy, sr * 0.94f, fxPaint);

        // 难过的眼睛（向下弯的弧）+ 八字眉
        float ex = sr * 0.3f;
        float ey = cy - sr * 0.15f;
        float er = sr * 0.15f;
        fxPaint.setStrokeWidth(Math.max(2f, sr * 0.11f));
        fxRect.set(cx - ex - er, ey - er, cx - ex + er, ey + er);
        canvas.drawArc(fxRect, 20, 140, false, fxPaint);
        fxRect.set(cx + ex - er, ey - er, cx + ex + er, ey + er);
        canvas.drawArc(fxRect, 20, 140, false, fxPaint);
        // 八字眉
        fxPaint.setStrokeWidth(Math.max(1.5f, sr * 0.08f));
        canvas.drawLine(cx - sr * 0.48f, cy - sr * 0.52f, cx - sr * 0.14f, cy - sr * 0.36f, fxPaint);
        canvas.drawLine(cx + sr * 0.48f, cy - sr * 0.52f, cx + sr * 0.14f, cy - sr * 0.36f, fxPaint);
        // 向下弯的嘴
        fxPaint.setStrokeWidth(Math.max(2f, sr * 0.11f));
        fxRect.set(cx - sr * 0.36f, cy + sr * 0.2f, cx + sr * 0.36f, cy + sr * 0.62f);
        canvas.drawArc(fxRect, 200, 140, false, fxPaint);
        // 泪滴
        fxPaint.setStyle(Paint.Style.FILL);
        fxPaint.setColor(withAlpha(0xFF81D4FA, alpha));
        float tx = cx + sr * 0.42f;
        float ty = cy + sr * (0.05f + 0.35f * t);
        canvas.drawCircle(tx, ty, sr * 0.11f, fxPaint);
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(255 * alpha)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private void drawStar(Canvas canvas, float cx, float cy, float outer, float inner, float rotDeg,
                          Paint p) {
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
        p.setStyle(Paint.Style.FILL);
        canvas.drawPath(starPath, p);
    }

    private void drawMole(Canvas canvas, float cx, float cy, float r, float density) {
        if (r <= 1f) {
            return;
        }
        paint.setStyle(Paint.Style.FILL);
        // 耳朵
        paint.setColor(COL_MOLE);
        canvas.drawCircle(cx - r * 0.62f, cy - r * 0.62f, r * 0.28f, paint);
        canvas.drawCircle(cx + r * 0.62f, cy - r * 0.62f, r * 0.28f, paint);
        // 身体
        canvas.drawCircle(cx, cy, r * 0.9f, paint);
        // 脸部
        paint.setColor(COL_MOLE_FACE);
        canvas.drawCircle(cx, cy + r * 0.12f, r * 0.62f, paint);
        // 眼睛
        paint.setColor(0xFF2B1B0E);
        canvas.drawCircle(cx - r * 0.24f, cy - r * 0.06f, Math.max(1.5f, r * 0.11f), paint);
        canvas.drawCircle(cx + r * 0.24f, cy - r * 0.06f, Math.max(1.5f, r * 0.11f), paint);
        // 鼻子
        paint.setColor(0xFFE57373);
        canvas.drawCircle(cx, cy + r * 0.2f, Math.max(1.5f, r * 0.13f), paint);
        // 胡须
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, r * 0.05f));
        paint.setColor(0xAA2B1B0E);
        canvas.drawLine(cx - r * 0.5f, cy + r * 0.16f, cx - r * 0.22f, cy + r * 0.22f, paint);
        canvas.drawLine(cx + r * 0.5f, cy + r * 0.16f, cx + r * 0.22f, cy + r * 0.22f, paint);
    }
}
