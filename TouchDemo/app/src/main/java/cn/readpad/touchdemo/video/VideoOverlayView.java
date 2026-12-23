package cn.readpad.touchdemo.video;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import java.util.Locale;

/**
 * 视频控制层：叠加在 SurfaceView 之上，绘制进度条、播放状态、音量条与动作提示。
 * 不接收任何系统触摸事件：下方按钮条由 HID 触点/遥控器驱动；
 * 进度条拖动由 Activity 用 HID 触点调用 {@link #hitProgress} / {@link #seekMsAt} 完成。
 */
public class VideoOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private volatile int positionMs;
    private volatile int durationMs;
    private volatile boolean playing;
    private volatile String stateText = "播放中";
    private volatile String toast = "";
    private volatile long toastAt;
    private volatile int volume = -1;
    private volatile int volumeMax = 15;
    private volatile long volumeAt;
    private volatile String errorText;
    private volatile boolean dragging;

    public VideoOverlayView(Context context) {
        super(context);
        setFocusable(false);
        setClickable(false);
    }

    public void setPosition(int posMs, int durMs) {
        positionMs = posMs;
        durationMs = durMs;
    }

    public void setState(boolean isPlaying) {
        playing = isPlaying;
        stateText = isPlaying ? "播放中" : "已暂停";
        invalidate();
    }

    public void setVolume(int v, int max) {
        volume = v;
        volumeMax = Math.max(1, max);
        volumeAt = SystemClock.elapsedRealtime();
        invalidate();
    }

    public void showToast(String text) {
        toast = text;
        toastAt = SystemClock.elapsedRealtime();
        invalidate();
    }

    public void setError(String text) {
        errorText = text;
        invalidate();
    }

    /** 由 Activity 定时调用刷新界面（进度条/提示淡出）。 */
    public void requestLayoutInvalidate() {
        invalidate();
    }

    /** 拖动进度条中：显示滑块，并让进度条跟随手指位置（位置由 setPosition 更新）。 */
    public void setDragging(boolean v) {
        if (dragging == v) {
            return;
        }
        dragging = v;
        invalidate();
    }

    /** 进度条（含上下触摸容差区）命中判断，坐标为 View 局部坐标。 */
    public boolean hitProgress(float x, float y) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0 || durationMs <= 0) {
            return false;
        }
        float d = getResources().getDisplayMetrics().density;
        float margin = w * 0.04f;
        float barY = h - 46 * d;
        float barH = 8 * d;
        float pad = 22 * d;
        return x >= margin - pad && x <= w - margin + pad
                && y >= barY - pad && y <= barY + barH + pad;
    }

    /** 局部横坐标 x 对应的目标播放位置（毫秒），超出进度条范围时夹到两端。 */
    public int seekMsAt(float x) {
        float w = getWidth();
        if (w <= 0 || durationMs <= 0) {
            return 0;
        }
        float margin = w * 0.04f;
        float ratio = (x - margin) / Math.max(1f, w - 2 * margin);
        ratio = Math.max(0f, Math.min(1f, ratio));
        return Math.round(ratio * durationMs);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        long now = SystemClock.elapsedRealtime();

        if (errorText != null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE6000000);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setColor(0xFFF2F5F8);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(26 * d);
            paint.setFakeBoldText(true);
            canvas.drawText(errorText, w / 2f, h / 2f - 10 * d, paint);
            paint.setFakeBoldText(false);
            paint.setTextSize(14 * d);
            paint.setColor(0xFF8FA3B5);
            canvas.drawText("左上角「返回」或按返回键退出", w / 2f, h / 2f + 26 * d, paint);
            return;
        }

        // 进度条
        float margin = w * 0.04f;
        float barY = h - 46 * d;
        float barH = 8 * d;
        rect.set(margin, barY, w - margin, barY + barH);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x88000000);
        canvas.drawRoundRect(rect, barH / 2f, barH / 2f, paint);
        float ratio = durationMs > 0 ? Math.min(1f, Math.max(0f, positionMs / (float) durationMs)) : 0f;
        rect.set(margin, barY, margin + (w - 2 * margin) * ratio, barY + barH);
        paint.setColor(0xFF4FC3F7);
        canvas.drawRoundRect(rect, barH / 2f, barH / 2f, paint);
        if (dragging) {
            // 拖动滑块
            float tx = margin + (w - 2 * margin) * ratio;
            float ty = barY + barH / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(tx, ty, barH * 1.6f, paint);
            paint.setColor(0xFF4FC3F7);
            canvas.drawCircle(tx, ty, barH * 0.9f, paint);
        }

        paint.setColor(0xCCFFFFFF);
        paint.setTextSize(14 * d);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("左上角「返回」/ 返回键：退出", margin, h - 16 * d, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(formatTime(positionMs) + " / " + formatTime(durationMs)
                + (playing ? "  ▶ " : "  ❚❚ ") + stateText, w - margin, h - 16 * d, paint);

        // 顶部：音量条
        if (volume >= 0 && now - volumeAt < 1600) {
            float vw = w * 0.26f;
            float vh = 8 * d;
            float vx = (w - vw) / 2f;
            float vy = 46 * d;
            rect.set(vx, vy, vx + vw, vy + vh);
            paint.setColor(0x88000000);
            canvas.drawRoundRect(rect, vh / 2f, vh / 2f, paint);
            rect.set(vx, vy, vx + vw * Math.min(1f, volume / (float) volumeMax), vy + vh);
            paint.setColor(0xFFFFC107);
            canvas.drawRoundRect(rect, vh / 2f, vh / 2f, paint);
            paint.setColor(0xCCFFFFFF);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(13 * d);
            canvas.drawText("音量 " + volume + " / " + volumeMax, w / 2f, vy + 26 * d, paint);
        }

        // 中部：动作提示
        if (toast.length() > 0 && now - toastAt < 1000) {
            float age = (now - toastAt) / 1000f;
            int alpha = (int) (255 * Math.min(1f, (1f - age) * 2f));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(26 * d);
            paint.setFakeBoldText(true);
            paint.setColor((alpha << 24) | 0xFFFFFF);
            canvas.drawText(toast, w / 2f, h * 0.5f, paint);
            paint.setFakeBoldText(false);
        }
    }

    static String formatTime(int ms) {
        if (ms < 0) {
            ms = 0;
        }
        int total = ms / 1000;
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }
}
