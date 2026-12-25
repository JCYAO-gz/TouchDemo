package cn.readpad.touchdemo.board;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 全屏画板。后台渲染线程把新轨迹增量画到离屏 Bitmap，再整帧贴到 Surface，
 * 避免长时间运行后每帧重绘全部历史轨迹。
 */
public class DrawView extends SurfaceView implements SurfaceHolder.Callback {
    private static final String TAG = "TouchDemo";
    private static final int RAW_MAX = 16384;
    private static final long PEN_TIMEOUT_MS = 500;
    private static final long MOUSE_CURSOR_IDLE_MS = 2000;
    private static final float MOUSE_SCALE = 1.0f;
    /** 按住期间系统坐标超过该时长未更新，视为系统不再投递移动，退回 HID 积分。 */
    private static final long SYSTEM_POINTER_FRESH_MS = 250;
    /** 轨迹预测：外推时长三档（毫秒）、尾迹保留时长（毫秒）、最小速度（px/ms）与最大外推速度（px/ms）。 */
    private static final float PREDICT_HORIZON_WEAK_MS = 60f;
    private static final long PREDICT_SHOW_MS = 150;
    private static final float PREDICT_MIN_SPEED = 0.03f;
    /** 最大外推距离 = 外推时长 × 该速度上限，避免极快速度时预测射线过长。 */
    private static final float PREDICT_MAX_SPEED = 2f;
    /** 预测轨迹标识开启时用黄色绘制，与真实雷达点（画板墨色）区分开。 */
    private static final int PREDICT_COLOR = 0xFFFFD400;

    /** 画板背景网格：9×9 虚线格（每格中心标注序号 0–80）；网格29×29 在左边标行号、下边标列号（均从 0 开始）。 */
    private static final int GRID_COLOR = 0x33FFFFFF;
    private static final int GRID_LABEL_COLOR = 0x4DFFFFFF;

    /** 若实测轨迹镜像/翻转，改这两个开关即可。 */
    private static final boolean FLIP_X = false;
    private static final boolean FLIP_Y = false;

    private static final Object CLEAR = new Object();

    private static final class MouseCmd {
        final int sourceId;
        final int buttons;
        final int dx;
        final int dy;

        MouseCmd(int sourceId, int buttons, int dx, int dy) {
            this.sourceId = sourceId;
            this.buttons = buttons;
            this.dx = dx;
            this.dy = dy;
        }
    }

    private static final class SourceGone {
        final int sourceId;

        SourceGone(int sourceId) {
            this.sourceId = sourceId;
        }
    }

    /** 每个鼠标来源一套独立虚拟光标与按键状态。只由渲染线程访问。 */
    private static final class MouseState {
        float x;
        float y;
        float lastX;
        float lastY;
        boolean init;
        boolean visible;
        boolean down;
        long lastTime;
        int color;

        void initAt(int viewW, int viewH, int sourceId) {
            // 多个鼠标来源的初始位置错开，避免光标完全重叠
            int idx = Math.abs(sourceId);
            x = viewW * (0.25f + 0.09f * (idx % 5));
            y = viewH * (0.25f + 0.09f * ((idx / 5) % 5));
            lastX = x;
            lastY = y;
            init = true;
        }
    }

    private final SurfaceHolder holder;
    private final Object lock = new Object();
    private final ArrayDeque<Object> pending = new ArrayDeque<>();
    private final Map<Long, Stroke> active = new HashMap<>();
    private final Map<Integer, MouseState> mice = new HashMap<>();

    private final Paint strokePaint = new Paint();
    private final Paint dotPaint = new Paint();
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 当前画布样式：决定底色与背景装饰，只影响 Surface 合成，不影响离屏轨迹。 */
    private volatile CanvasStyle canvasStyle = CanvasStyle.GRID;
    /** 画布样式切换时请求重绘一帧（即使没有新笔画）。 */
    private volatile boolean forceRepaint;
    /** 渲染线程实际使用的笔宽。 */
    private volatile int strokeWidthPx;
    private volatile int requestedStrokeWidthPx;
    /** 当前墨色；画布切换后仍需重新应用笔宽，统一走 inkColor。 */
    private volatile int inkColor = 0xFFFFFFFF;
    /** 加速算法开关：硬件加速（GPU 画布贴屏）与轨迹预测（Surface 叠加预测尾迹）。 */
    private volatile boolean hwAccelEnabled = true;
    /** 轨迹预测外推时长（毫秒）：弱 60 / 中 100 / 强 200，由界面档位设置。 */
    private volatile float predictHorizonMs = PREDICT_HORIZON_WEAK_MS;
    /** 切换硬件加速时：Surface 销毁后重新显示 View，让 Surface 按新的画布模式重建。 */
    private volatile boolean recreateSurfaceOnDestroy;
    private volatile boolean predictEnabled;
    /** 预测轨迹标识：开=用黄色特殊颜色区分，关=跟随画板当前墨色。 */
    private volatile boolean predictColorMark = true;
    /** 请求重刷一帧 Surface（不清空离屏笔画），例如关闭预测后清除残留尾迹。 */
    private volatile boolean surfaceRefresh;
    /** 上一帧是否在 Surface 上画了预测尾迹，只由渲染线程访问；用于尾迹过期后清掉残余画面。 */
    private boolean predictionOnScreen;
    /** 系统箭头位置（View 坐标），只由 UI 线程写、渲染线程读；用于让十字光标跟随系统指针。 */
    private volatile float systemPointerX;
    private volatile float systemPointerY;
    private volatile boolean systemPointerKnown;
    /** 最近一次收到系统箭头坐标的时间（elapsedRealtime），用于判断按住期间坐标是否仍在更新。 */
    private volatile long systemPointerTime;
    /** 系统箭头移动过、需要刷新一帧光标（鼠标悬停时可能没有 HID 报文）。 */
    private volatile boolean pointerChanged;

    private volatile int viewW;
    private volatile int viewH;
    private Bitmap backBuffer;
    private Canvas backCanvas;

    private volatile boolean running;
    private Thread renderThread;

    private volatile int activeTouchCount;
    private volatile int activeMouseCount;
    private volatile long strokesCreated;

    public DrawView(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);

        float density = context.getResources().getDisplayMetrics().density;
        strokeWidthPx = Math.max(2, Math.round(3 * density));
        requestedStrokeWidthPx = strokeWidthPx;

        strokePaint.setAntiAlias(true);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeWidth(strokeWidthPx);

        dotPaint.setAntiAlias(true);
        dotPaint.setStyle(Paint.Style.FILL);

        cursorPaint.setStyle(Paint.Style.STROKE);
        cursorPaint.setStrokeWidth(Math.max(2f, strokeWidthPx / 5f));
        cursorPaint.setColor(0xFFFFFFFF);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(Math.max(1f, density * 0.9f));
        gridPaint.setColor(GRID_COLOR);
        gridPaint.setPathEffect(new DashPathEffect(new float[]{
                Math.max(6f, 6f * density), Math.max(4f, 4.5f * density)}, 0));

        gridLabelPaint.setStyle(Paint.Style.FILL);
        gridLabelPaint.setColor(GRID_LABEL_COLOR);
        gridLabelPaint.setTextSize(Math.max(10f, 11f * density));
        gridLabelPaint.setTextAlign(Paint.Align.CENTER);

        setFocusable(true);
    }

    /**
     * 主线程调用：切换画布样式。画布切换视为换一张纸，随即清空全部笔画，
     * 避免浅色墨画到浅色画布上互相干扰。
     */
    public void setCanvasStyle(CanvasStyle style) {
        if (style == null || canvasStyle == style) {
            return;
        }
        canvasStyle = style;
        clearBoard();
        Log.i(TAG, "canvas style " + style.key);
    }

    /** 主线程调用：设置墨色，由渲染线程在下一批处理前应用。 */
    public void setInkColor(int color) {
        if (inkColor == color) {
            return;
        }
        inkColor = color;
        synchronized (lock) {
            lock.notifyAll();
        }
        Log.i(TAG, "ink color #" + Integer.toHexString(color));
    }

    /** 主线程调用：开关硬件加速（API 26+ 用硬件画布贴屏，关闭后退回软件画布）。 */
    public void setHwAccelEnabled(boolean enabled) {
        if (hwAccelEnabled == enabled) {
            return;
        }
        hwAccelEnabled = enabled;
        Log.i(TAG, "hw accel " + (enabled ? "on" : "off"));
        // 同一个 Surface 只能以硬件画布或软件画布之一连接，运行时直接混用会报
        // BufferQueue already connected 导致锁画布失败；所以切换开关后重建 Surface
        if (running) {
            post(new Runnable() {
                @Override
                public void run() {
                    if (running) {
                        recreateSurfaceOnDestroy = true;
                        setVisibility(INVISIBLE);
                    }
                }
            });
        }
    }

    /** 主线程调用：开关轨迹预测（在 Surface 上叠加沿速度外推的预测尾迹，不写入离屏笔画）。 */
    public void setPredictEnabled(boolean enabled) {
        if (predictEnabled == enabled) {
            return;
        }
        predictEnabled = enabled;
        // 关闭时立即重刷一帧，清掉 Surface 上残留的预测尾迹
        surfaceRefresh = true;
        synchronized (lock) {
            lock.notifyAll();
        }
        Log.i(TAG, "trajectory predict " + (enabled ? "on" : "off"));
    }

    /** 主线程调用：设置轨迹预测外推时长（毫秒），弱 60 / 中 100 / 强 200 三档。 */
    public void setPredictHorizonMs(float ms) {
        ms = Math.max(20f, Math.min(400f, ms));
        if (predictHorizonMs == ms) {
            return;
        }
        predictHorizonMs = ms;
        // 立即重刷一帧，让新的外推长度马上生效
        surfaceRefresh = true;
        synchronized (lock) {
            lock.notifyAll();
        }
        Log.i(TAG, "trajectory horizon " + Math.round(ms) + "ms");
    }

    /** 主线程调用：设置预测轨迹是否用特殊颜色（黄色）标识；关闭时预测轨迹跟随画板墨色。 */
    public void setPredictColorMark(boolean mark) {
        if (predictColorMark == mark) {
            return;
        }
        predictColorMark = mark;
        surfaceRefresh = true;
        synchronized (lock) {
            lock.notifyAll();
        }
        Log.i(TAG, "trajectory color mark " + (mark ? "on" : "off"));
    }

    /** USB 读线程调用：提交一个触点。 */
    public void addPoint(TouchPoint point) {
        synchronized (lock) {
            pending.add(point);
            lock.notifyAll();
        }
    }

    /** USB 读线程调用：提交一次鼠标相对位移 / 按键状态。 */
    public void queueMouseEvent(int sourceId, int buttons, int dx, int dy) {
        synchronized (lock) {
            pending.add(new MouseCmd(sourceId, buttons, dx, dy));
            lock.notifyAll();
        }
    }

    /**
     * 主线程调用：系统箭头在窗口内的绝对坐标（View 坐标）。
     * 悬停时用它锚定虚拟光标（含系统加速，位置最准）；按下后系统不再更新，
     * 按住期间改用 HID 相对位移积分继续画线。尚未收到系统坐标时全程用 HID 积分。
     */
    public void updateSystemPointer(float x, float y) {
        systemPointerX = x;
        systemPointerY = y;
        systemPointerKnown = true;
        systemPointerTime = SystemClock.elapsedRealtime();
        pointerChanged = true;
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    /** 某个 HID 来源被拔掉/节点消失：立即封掉它正在进行中的线条与光标。 */
    public void sourceRemoved(int sourceId) {
        synchronized (lock) {
            pending.add(new SourceGone(sourceId));
            lock.notifyAll();
        }
    }

    /** 主线程调用：清屏（按命令顺序处理，清屏前已入队的点也会被清掉）。 */
    public void clearBoard() {
        synchronized (lock) {
            pending.add(CLEAR);
            lock.notifyAll();
        }
        Log.i(TAG, "clear board requested");
    }

    /** 主线程调用：调整笔宽（像素），由渲染线程在下一批处理前应用。 */
    public void setStrokeWidthPx(int px) {
        requestedStrokeWidthPx = Math.max(2, px);
        synchronized (lock) {
            lock.notifyAll();
        }
        Log.i(TAG, "stroke width requested " + requestedStrokeWidthPx + "px");
    }

    public int getActiveTouchCount() {
        return activeTouchCount + activeMouseCount;
    }

    public long getStrokeCount() {
        return strokesCreated;
    }

    @Override
    public void surfaceCreated(SurfaceHolder h) {
        Log.i(TAG, "surface created");
        forceRepaint = true;
        startRenderThread();
    }

    @Override
    public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
        synchronized (lock) {
            viewW = width;
            viewH = height;
            // 没有输入时也要先画一帧背景网格
            forceRepaint = true;
            lock.notifyAll();
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        Log.i(TAG, "surface destroyed");
        stopRenderThread();
        if (recreateSurfaceOnDestroy) {
            recreateSurfaceOnDestroy = false;
            post(new Runnable() {
                @Override
                public void run() {
                    // 重建 Surface：新的 surfaceCreated 会按当前加速开关建立画布连接
                    if (getWindowToken() != null) {
                        setVisibility(VISIBLE);
                    }
                }
            });
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        // 页面销毁时才释放离屏位图；开关硬件加速引起的 Surface 短暂重建会保留已有笔迹
        stopRenderThread();
        synchronized (lock) {
            if (backBuffer != null) {
                backBuffer.recycle();
                backBuffer = null;
                backCanvas = null;
            }
        }
    }

    private void startRenderThread() {
        if (running) {
            return;
        }
        running = true;
        renderThread = new Thread(this::renderLoop, "DrawRender");
        renderThread.start();
    }

    private void stopRenderThread() {
        running = false;
        synchronized (lock) {
            lock.notifyAll();
        }
        Thread t = renderThread;
        renderThread = null;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException ignored) {
            }
        }
        synchronized (lock) {
            pending.clear();
            active.clear();
            mice.clear();
            activeTouchCount = 0;
            activeMouseCount = 0;
            // 离屏笔迹层跨 Surface 重建保留，仅在页面销毁（分离窗口）时释放
        }
    }

    private void renderLoop() {
        try {
            // 渲染跟手优先：提高绘制线程调度优先级（失败则保持默认）
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        } catch (Throwable ignored) {
        }
        final ArrayList<Object> batch = new ArrayList<>();
        long statStart = SystemClock.elapsedRealtime();
        int statFrames = 0;
        long statDrawMs = 0;
        while (running) {
            boolean haveWork = false;
            boolean dirty = false;
            synchronized (lock) {
                if (pending.isEmpty() || backBuffer == null) {
                    try {
                        lock.wait(100);
                    } catch (InterruptedException ignored) {
                    }
                }
                if (!running) {
                    break;
                }
                ensureBufferLocked();
                if (backBuffer != null && !pending.isEmpty()) {
                    batch.clear();
                    while (!pending.isEmpty()) {
                        batch.add(pending.poll());
                    }
                    haveWork = true;
                }
            }
            if (backBuffer == null) {
                continue;
            }
            int wantedWidth = requestedStrokeWidthPx;
            if (wantedWidth > 0 && wantedWidth != strokeWidthPx) {
                strokeWidthPx = wantedWidth;
                strokePaint.setStrokeWidth(strokeWidthPx);
                cursorPaint.setStrokeWidth(Math.max(2f, strokeWidthPx / 5f));
                dirty = true;
            }
            if (strokePaint.getColor() != inkColor) {
                strokePaint.setColor(inkColor);
            }
            if (haveWork) {
                for (Object item : batch) {
                    if (item == CLEAR) {
                        // 清空笔迹层（底色与网格在贴屏时按当前画布样式绘制）
                        resetBackBuffer();
                        active.clear();
                        mice.clear();
                        activeTouchCount = 0;
                        activeMouseCount = 0;
                        dirty = true;
                    } else if (item instanceof TouchPoint) {
                        if (handlePoint((TouchPoint) item)) {
                            dirty = true;
                        }
                    } else if (item instanceof MouseCmd) {
                        if (handleMouse((MouseCmd) item)) {
                            dirty = true;
                        }
                    } else if (item instanceof SourceGone) {
                        if (handleSourceGone((SourceGone) item)) {
                            dirty = true;
                        }
                    }
                }
                batch.clear();
                haveWork = false;
            }
            if (forceRepaint) {
                forceRepaint = false;
                // Surface 重建 / 尺寸变化：重刷一帧到 Surface，离屏笔迹层保留
                dirty = true;
            }
            if (pointerChanged) {
                // 系统箭头移动：即使没有新的 HID 报文也要重画一帧让十字光标跟上
                pointerChanged = false;
                dirty = true;
            }
            cleanupTimedOutStrokes();
            long now = SystemClock.elapsedRealtime();
            for (MouseState st : mice.values()) {
                if (st.visible && now - st.lastTime > MOUSE_CURSOR_IDLE_MS) {
                    // 只隐藏光标，保留光标位置，避免按键未松时再次移动导致跳回屏幕中心
                    st.visible = false;
                    dirty = true;
                }
            }
            if (surfaceRefresh) {
                surfaceRefresh = false;
                dirty = true;
            }
            if (predictEnabled) {
                // 有正在书写且仍有速度的轨迹、且尾迹尚未过期时需要刷帧
                for (Stroke s : active.values()) {
                    if ((s.vx != 0f || s.vy != 0f) && now - s.lastSeen <= PREDICT_SHOW_MS) {
                        dirty = true;
                        break;
                    }
                }
            } else if (predictionOnScreen) {
                // 预测已关闭或全部尾迹过期：重刷一帧清掉 Surface 上残留的预测尾迹
                dirty = true;
            }
            if (dirty) {
                long drawStart = SystemClock.elapsedRealtime();
                postToSurface();
                statDrawMs += SystemClock.elapsedRealtime() - drawStart;
                statFrames++;
            }
            long statNow = SystemClock.elapsedRealtime();
            if (statNow - statStart >= 3000) {
                if (statFrames > 0) {
                    Log.i(TAG, "render frames=" + statFrames + " in " + (statNow - statStart)
                            + "ms avgDraw=" + (statDrawMs / statFrames) + "ms");
                }
                statStart = statNow;
                statFrames = 0;
                statDrawMs = 0;
            }
        }
        Log.i(TAG, "render loop exit");
    }

    /** 只在渲染线程调用。 */
    private void ensureBufferLocked() {
        int w = viewW;
        int h = viewH;
        if (w <= 0 || h <= 0) {
            return;
        }
        if (backBuffer != null && backBuffer.getWidth() == w && backBuffer.getHeight() == h) {
            return;
        }
        if (backBuffer != null) {
            backBuffer.recycle();
        }
        backBuffer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        backCanvas = new Canvas(backBuffer);
        resetBackBuffer();
        active.clear();
        mice.clear();
        activeTouchCount = 0;
        activeMouseCount = 0;
        Log.i(TAG, "back buffer created " + w + "x" + h);
    }

    /**
     * 只在渲染线程调用：把离屏层清空为“透明底笔迹层”。
     * 画布底色与网格在 postToSurface 时铺到 Surface（软件/硬件画布一致），
     * 这样清屏/切画布样式不会出现底色缺失，也不会把底色/网格写死在离屏层里。
     */
    private void resetBackBuffer() {
        if (backCanvas == null) {
            return;
        }
        backCanvas.drawColor(0, PorterDuff.Mode.CLEAR);
    }

    /** 只在渲染线程调用：按当前画布样式铺底色与网格到目标画布。 */
    private void drawCanvasBackground(Canvas canvas) {
        CanvasStyle style = canvasStyle;
        canvas.drawColor(style.backgroundColor());
        if (style.hasGrid()) {
            drawGrid(canvas, style);
        }
    }

    /** 只在渲染线程调用。返回是否需要刷屏。 */
    private boolean handlePoint(TouchPoint p) {
        if (viewW <= 0 || viewH <= 0) {
            return false;
        }
        float x = p.rawX * (float) viewW / RAW_MAX;
        float y = p.rawY * (float) viewH / RAW_MAX;
        if (FLIP_X) {
            x = viewW - x;
        }
        if (FLIP_Y) {
            y = viewH - y;
        }
        long now = SystemClock.elapsedRealtime();
        long key = p.strokeKey();

        if (p.state == 1) {
            Stroke s = active.get(key);
            if (s == null) {
                s = new Stroke(key, p.sourceId, p.id, inkColor);
                s.lastX = x;
                s.lastY = y;
                s.lastSeen = now;
                active.put(key, s);
                activeTouchCount = active.size();
                strokesCreated++;

                dotPaint.setColor(inkColor);
                backCanvas.drawCircle(x, y, strokeWidthPx / 2f, dotPaint);
                return true;
            }
            // 同色才用增量直线；换色后先补一个圆点并同步画笔颜色，再继续画线
            if (s.color != inkColor) {
                s.color = inkColor;
                dotPaint.setColor(inkColor);
                backCanvas.drawCircle(s.lastX, s.lastY, strokeWidthPx / 2f, dotPaint);
                strokePaint.setColor(inkColor);
            }
            if (x != s.lastX || y != s.lastY) {
                backCanvas.drawLine(s.lastX, s.lastY, x, y, strokePaint);
            }
            s.updateMotion(x, y, now);
            s.lastX = x;
            s.lastY = y;
            s.lastSeen = now;
            return true;
        }

        // state == 0：抬起，画完最后一段后封笔
        Stroke s = active.remove(key);
        if (s != null) {
            if (s.color != inkColor) {
                s.color = inkColor;
                strokePaint.setColor(inkColor);
            }
            if (x != s.lastX || y != s.lastY) {
                backCanvas.drawLine(s.lastX, s.lastY, x, y, strokePaint);
            }
            activeTouchCount = active.size();
            return true;
        }
        return false;
    }

    /** 只在渲染线程调用：把鼠标相对位移积分成虚拟光标，左键拖动画线。返回是否需要刷屏。 */
    private boolean handleMouse(MouseCmd cmd) {
        if (viewW <= 0 || viewH <= 0) {
            return false;
        }
        MouseState st = mice.get(cmd.sourceId);
        if (st == null) {
            st = new MouseState();
            mice.put(cmd.sourceId, st);
        }
        // 光标跟随当前墨色，桌面指针不会被原生输入系统冻结
        st.color = inkColor;
        if (!st.init) {
            st.initAt(viewW, viewH, cmd.sourceId);
        }
        boolean left = (cmd.buttons & 0x01) != 0;
        boolean prevDown = st.down;
        float prevX = st.x;
        float prevY = st.y;
        boolean sysFresh = systemPointerKnown && st.down
                && SystemClock.elapsedRealtime() - systemPointerTime < SYSTEM_POINTER_FRESH_MS;
        if (systemPointerKnown && (!st.down || sysFresh)) {
            // 悬停、按下瞬间以及按住期间只要系统箭头坐标仍在实时更新，就直接用它：
            // 系统坐标已含指针加速，笔尖与系统箭头始终重合。
            // 系统不再投递移动事件时，退回 HID 相对位移积分兜底，保证能继续画线。
            st.x = Math.max(0, Math.min(viewW - 1, systemPointerX));
            st.y = Math.max(0, Math.min(viewH - 1, systemPointerY));
        } else {
            st.x = Math.max(0, Math.min(viewW - 1, st.x + cmd.dx * MOUSE_SCALE));
            st.y = Math.max(0, Math.min(viewH - 1, st.y + cmd.dy * MOUSE_SCALE));
        }

        if (left) {
            strokePaint.setColor(st.color);
            if (!st.down) {
                st.down = true;
                st.lastX = st.x;
                st.lastY = st.y;
                dotPaint.setColor(st.color);
                backCanvas.drawCircle(st.x, st.y, strokeWidthPx / 2f, dotPaint);
                strokesCreated++;
            } else if (st.x != st.lastX || st.y != st.lastY) {
                backCanvas.drawLine(st.lastX, st.lastY, st.x, st.y, strokePaint);
            }
        } else {
            st.down = false;
        }
        st.lastX = st.x;
        st.lastY = st.y;
        st.visible = true;
        st.lastTime = SystemClock.elapsedRealtime();
        recountActiveMice();
        // 仅当按键状态或位置实际变化时才刷屏，避免重复坐标报文触发无效整帧重绘
        return left != prevDown || st.x != prevX || st.y != prevY;
    }

    /** 只在渲染线程调用：某个来源消失，立即封掉它的线条与光标。 */
    private boolean handleSourceGone(SourceGone gone) {
        boolean changed = false;
        Iterator<Map.Entry<Long, Stroke>> it = active.entrySet().iterator();
        while (it.hasNext()) {
            Stroke s = it.next().getValue();
            if (s.sourceId == gone.sourceId) {
                it.remove();
                Log.d(TAG, "source gone封笔 src=" + s.sourceId + " id=" + s.rawId);
                changed = true;
            }
        }
        if (mice.remove(gone.sourceId) != null) {
            changed = true;
        }
        if (changed) {
            activeTouchCount = active.size();
            recountActiveMice();
        }
        return changed;
    }

    /** 只在渲染线程调用：统计按下的鼠标来源数。 */
    private void recountActiveMice() {
        int down = 0;
        for (MouseState st : mice.values()) {
            if (st.down) {
                down++;
            }
        }
        activeMouseCount = down;
    }

    /** 只由渲染线程访问 active。 */
    private void cleanupTimedOutStrokes() {
        if (active.isEmpty()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        Iterator<Map.Entry<Long, Stroke>> it = active.entrySet().iterator();
        while (it.hasNext()) {
            Stroke s = it.next().getValue();
            if (now - s.lastSeen > PEN_TIMEOUT_MS) {
                it.remove();
                Log.d(TAG, "stroke timeout封笔 src=" + s.sourceId + " id=" + s.rawId);
            }
        }
        activeTouchCount = active.size();
    }

    /** 只在渲染线程调用：把虚线网格画在 Surface 上，位于轨迹层之下。 */
    private void drawGrid(Canvas canvas, CanvasStyle style) {
        int w = viewW;
        int h = viewH;
        if (w <= 0 || h <= 0) {
            return;
        }
        int cells = style.gridCells();
        if (style.gridCellNumbers()) {
            // 9×9 网格：10 条线围成 9×9 格，每个格子中心标注序号 0–80，行优先
            for (int i = 0; i <= cells; i++) {
                float x = w * i / (float) cells;
                float y = h * i / (float) cells;
                canvas.drawLine(x, 0, x, h, gridPaint);
                canvas.drawLine(0, y, w, y, gridPaint);
            }
            float cellW = w / (float) cells;
            float cellH = h / (float) cells;
            float baseY = cellH / 2f - (gridLabelPaint.descent() + gridLabelPaint.ascent()) / 2f;
            for (int row = 0; row < cells; row++) {
                for (int col = 0; col < cells; col++) {
                    int index = row * cells + col;
                    float cx = cellW * (col + 0.5f);
                    float cy = cellH * row + baseY;
                    canvas.drawText(Integer.toString(index), cx, cy, gridLabelPaint);
                }
            }
            return;
        }
        // 网格29×29：从左/上边线到右/下边线总共 29 条线（含首尾贴边线），线距 = 宽/28、高/28；
        // 不显示格子中间数字，左边每行标行号、下边每列标列号（均从 0 开始，与线一一对应）
        int lines = cells;
        int spans = lines - 1;
        float gapX = w / (float) spans;
        float gapY = h / (float) spans;
        for (int i = 0; i < lines; i++) {
            float x = gapX * i;
            float y = gapY * i;
            canvas.drawLine(x, 0, x, h, gridPaint);
            canvas.drawLine(0, y, w, y, gridPaint);
        }
        float ascent = -gridLabelPaint.ascent();
        float descent = gridLabelPaint.descent();
        float textHalf = (ascent + descent) / 2f;
        gridLabelPaint.setTextAlign(Paint.Align.LEFT);
        for (int row = 0; row < lines; row++) {
            // 行号：垂直线居中于对应横线，首尾钳制在屏幕内，避免 0/28 被裁掉一半
            float cy = Math.max(textHalf, Math.min(h - textHalf, gapY * row));
            float baseY = cy - (descent + gridLabelPaint.ascent()) / 2f;
            canvas.drawText(Integer.toString(row), 2f, baseY, gridLabelPaint);
        }
        gridLabelPaint.setTextAlign(Paint.Align.CENTER);
        float colBaseY = h - 2f - descent;
        for (int col = 0; col < lines; col++) {
            float cx = Math.max(textHalf, Math.min(w - textHalf, gapX * col));
            canvas.drawText(Integer.toString(col), cx, colBaseY, gridLabelPaint);
        }
    }

    /** 取一帧 Surface 画布：硬件加速开启且 API 26+ 时用硬件画布，失败回退软件画布。 */
    private Canvas lockSurfaceCanvas() {
        if (hwAccelEnabled && android.os.Build.VERSION.SDK_INT >= 26) {
            try {
                Canvas hw = holder.lockHardwareCanvas();
                if (hw != null) {
                    return hw;
                }
            } catch (Throwable ignored) {
                // 某些设备/窗口不支持硬件画布时回退
            }
        }
        return holder.lockCanvas();
    }

    /**
     * 只在渲染线程调用：在 Surface 上（离屏层之上）画轨迹预测尾迹。
     * 依据每条活动笔画平滑后的速度，从最后已知点沿速度方向外推 predictHorizonMs，
     * 用与真实书写相同的笔宽/圆头画笔实色绘制（按「预测轨迹标识」开关决定用黄色或画板墨色），
     * 像笔尖继续正常书写一段；真实雷达点仍用画板墨色。只画在 Surface 上、不写入离屏笔画，
     * 下一批真实报文到达时自然被真实轨迹取代；仅在尾迹即将过期时短暂淡出。返回本帧是否画了预测尾迹。
     */
    private boolean drawPredictions(Canvas canvas) {
        if (!predictEnabled || active.isEmpty()) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        boolean drawn = false;
        for (Stroke s : active.values()) {
            long ageMs = now - s.lastSeen;
            if (ageMs > PREDICT_SHOW_MS) {
                continue;
            }
            float speed = (float) Math.hypot(s.vx, s.vy);
            if (speed < PREDICT_MIN_SPEED) {
                continue;
            }
            float horizon = predictHorizonMs;
            float dx = s.vx * horizon;
            float dy = s.vy * horizon;
            float dist = (float) Math.hypot(dx, dy);
            float maxPx = horizon * PREDICT_MAX_SPEED;
            if (dist > maxPx) {
                float k = maxPx / dist;
                dx *= k;
                dy *= k;
            }
            // 新报文持续到来期间保持与真实笔迹一致的不透明实色；
            // 只在尾迹接近过期（最后 25% 时间）时淡出，避免停笔时预测段突兀消失
            float freshness = 1f - ageMs / (float) PREDICT_SHOW_MS;
            float fade = Math.min(1f, freshness / 0.25f);
            if (fade <= 0.02f) {
                continue;
            }
            // 预测轨迹标识开时用黄色，关时跟随该笔画的画板墨色
            int rgb = (predictColorMark ? PREDICT_COLOR : s.color) & 0x00FFFFFF;
            int color = rgb | (Math.round(fade * 255f) << 24);
            float nx = clampX(s.lastX + dx);
            float ny = clampY(s.lastY + dy);
            strokePaint.setColor(color);
            // 与真实笔画同一支圆头画笔（同笔宽），画成一整条实心笔迹而非渐淡射线
            canvas.drawLine(s.lastX, s.lastY, nx, ny, strokePaint);
            drawn = true;
        }
        return drawn;
    }

    private float clampX(float x) {
        return Math.max(0f, Math.min(viewW - 1f, x));
    }

    private float clampY(float y) {
        return Math.max(0f, Math.min(viewH - 1f, y));
    }

    private void postToSurface() {
        Canvas canvas = null;
        try {
            // 优先硬件画布（API 26+）：整帧位图贴屏走 GPU，比软件 lockCanvas 快一个量级
            canvas = lockSurfaceCanvas();
            if (canvas != null && backBuffer != null) {
                // 先铺不透明底色与网格，再贴透明底笔迹层：软件/硬件画布都要先铺底再贴图
                drawCanvasBackground(canvas);
                canvas.drawBitmap(backBuffer, 0, 0, null);
                // 预测尾迹只画在 Surface 上，不写入离屏位图
                predictionOnScreen = drawPredictions(canvas);
                // 预测尾迹会改写 strokePaint 颜色，下一帧按当前墨色恢复
                if (strokePaint.getColor() != inkColor) {
                    strokePaint.setColor(inkColor);
                }
                // 光标只画在 Surface 上，不写入离屏 Bitmap，避免留下拖影；
                // 悬停与按住期间只要系统箭头坐标仍在更新就跟随它；退回 HID 积分时显示在笔尖
                float r = Math.max(6f, strokeWidthPx * 0.9f);
                long now = SystemClock.elapsedRealtime();
                for (MouseState st : mice.values()) {
                    if (!st.visible) {
                        continue;
                    }
                    boolean followSystem = systemPointerKnown
                            && (!st.down || now - systemPointerTime < SYSTEM_POINTER_FRESH_MS);
                    float cx = followSystem ? systemPointerX : st.x;
                    float cy = followSystem ? systemPointerY : st.y;
                    cursorPaint.setColor(st.color);
                    canvas.drawCircle(cx, cy, r, cursorPaint);
                    canvas.drawLine(cx - r * 1.6f, cy, cx + r * 1.6f, cy, cursorPaint);
                    canvas.drawLine(cx, cy - r * 1.6f, cx, cy + r * 1.6f, cursorPaint);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "lockCanvas failed: " + e);
        } finally {
            if (canvas != null) {
                try {
                    holder.unlockCanvasAndPost(canvas);
                } catch (Exception ignored) {
                }
            }
        }
    }
}
