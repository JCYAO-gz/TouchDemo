package cn.readpad.touchdemo.core;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.widget.FrameLayout;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 全应用统一的左上角“返回”按钮：
 * 位置 (3.0%W, 3.0%H)，尺寸 10.5%W × 7.8%H，半透明白底 + 描边 + “返回”。
 * 自绘页面用 {@link #draw} 绘制、{@link #hit} 做系统触摸命中判断；
 * 原生页面的 Activity 用 {@link #onTouchPoint} 做 HID 原始触点命中判断。
 */
public final class BackButton {
    public static final float LEFT = 0.030f;
    public static final float TOP = 0.030f;
    public static final float WIDTH = 0.105f;
    public static final float HEIGHT = 0.078f;

    private static final float RAW_MAX = 16384f;
    private static final long STROKE_TIMEOUT_MS = 500;

    /** HID 触点不落在返回按钮上，可继续传给下层页面。 */
    public static final int NONE = 0;
    /** 这次按下落在返回按钮上（触发返回）。 */
    public static final int PRESSED = 1;
    /** 同一次按压的后续 DOWN / UP，吞掉即可。 */
    public static final int HOLDING = 2;

    private final Map<Long, Long> freshKeys = new HashMap<>();
    private final Set<Long> captured = new HashSet<>();

    /** 在全屏尺寸为 w×h 的画布上，按统一位置/样式绘制“返回”按钮。 */
    public static void draw(Canvas canvas, Paint paint, Paint textPaint, float w, float h) {
        draw(canvas, paint, textPaint, w, h, false);
    }

    /** darkInk=true 用于浅色画布（如白板），改用深色文字与深色半透明底。 */
    public static void draw(Canvas canvas, Paint paint, Paint textPaint, float w, float h,
                            boolean darkInk) {
        float l = w * LEFT;
        float t = h * TOP;
        drawRect(canvas, paint, textPaint, l, t, l + w * WIDTH, t + h * HEIGHT,
                w * 0.016f, darkInk);
    }

    /** 在指定矩形内绘制按钮（原生视图 BackButtonView 使用）。 */
    public static void drawRect(Canvas canvas, Paint paint, Paint textPaint,
                                float l, float t, float r, float b,
                                float textSize, boolean darkInk) {
        float radius = 12f;
        paint.setPathEffect(null);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(darkInk ? 0x22000000 : 0x33FFFFFF);
        canvas.drawRoundRect(l, t, r, b, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(darkInk ? 0x44000000 : 0x55FFFFFF);
        canvas.drawRoundRect(l, t, r, b, radius, radius, paint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(darkInk ? 0xDD000000 : 0xFFF2F5F8);
        textPaint.setTextSize(textSize);
        canvas.drawText("返回", (l + r) / 2f, (t + b) / 2f + textSize * 0.375f, textPaint);
    }

    /** 像素坐标是否落在返回按钮上。 */
    public static boolean hit(float x, float y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return false;
        }
        return x >= w * LEFT && x <= w * (LEFT + WIDTH)
                && y >= h * TOP && y <= h * (TOP + HEIGHT);
    }

    /** 归一化坐标（0~1）是否落在返回按钮上（HID 按比例映射的场景）。 */
    public static boolean hitNorm(float nx, float ny) {
        return nx >= LEFT && nx <= LEFT + WIDTH && ny >= TOP && ny <= TOP + HEIGHT;
    }

    /** 原生页面在左上角放置返回按钮用的布局参数（与自绘按钮位置/尺寸一致）。 */
    public static FrameLayout.LayoutParams layoutParams(Context context) {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.round(sw * WIDTH), Math.round(sh * HEIGHT), Gravity.TOP | Gravity.START);
        lp.leftMargin = Math.round(sw * LEFT);
        lp.topMargin = Math.round(sh * TOP);
        return lp;
    }

    /**
     * 处理一个 HID 原始触点（坐标 0~16384 映射到 w×h）：
     * 新的按下落在返回按钮上返回 PRESSED，同一次按压的后续点返回 HOLDING，其余返回 NONE。
     * 需在单一线程（主线程）调用。
     */
    public int onTouchPoint(TouchPoint p, int w, int h) {
        long now = SystemClock.elapsedRealtime();
        long key = p.strokeKey();
        if (p.state == 0) {
            freshKeys.remove(key);
            return captured.remove(key) ? HOLDING : NONE;
        }
        if (captured.contains(key)) {
            freshKeys.put(key, now);
            return HOLDING;
        }
        Long last = freshKeys.put(key, now);
        if (last != null && now - last <= STROKE_TIMEOUT_MS) {
            return NONE;
        }
        if (w <= 0 || h <= 0) {
            return NONE;
        }
        float x = p.rawX * (float) w / RAW_MAX;
        float y = p.rawY * (float) h / RAW_MAX;
        if (hit(x, y, w, h)) {
            captured.add(key);
            return PRESSED;
        }
        return NONE;
    }

    public void reset() {
        freshKeys.clear();
        captured.clear();
    }
}
