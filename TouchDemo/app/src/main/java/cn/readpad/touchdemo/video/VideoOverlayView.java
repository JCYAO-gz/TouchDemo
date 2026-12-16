package cn.readpad.touchdemo.video;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import java.util.Locale;

/**
 * 视频控制层：叠加在 SurfaceView 之上，绘制热区提示、进度条、播放状态、音量条与动作提示。
 * 不接收任何系统触摸事件（由 Activity 的 HID 触点驱动）。
 */
public class VideoOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private volatile boolean zoneHintsVisible = true;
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

    public void setZoneHintsVisible(boolean visible) {
        zoneHintsVisible = visible;
        invalidate();
    }

    public boolean isZoneHintsVisible() {
        return zoneHintsVisible;
    }

    /** 由 Activity 定时调用刷新界面。 */
    public void setZoneLabels() {
        invalidate();
    }

    /** 由 Activity 定时调用刷新界面（进度条/提示淡出）。 */
    public void requestLayoutInvalidate() {
        invalidate();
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
            canvas.drawText("按 返回键 退出", w / 2f, h / 2f + 26 * d, paint);
            return;
        }

        // 热区提示
        if (zoneHintsVisible) {
            float bandX = w * 0.10f;
            float bandY = h * 0.10f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x22FFFFFF);
            canvas.drawRect(0, 0, bandX, h, paint);            // 左：快退
            canvas.drawRect(w - bandX, 0, w, h, paint);       // 右：快进
            canvas.drawRect(bandX, 0, w * 0.5f, bandY, paint);       // 顶左：音量-
            canvas.drawRect(w * 0.5f, 0, w - bandX, bandY, paint);   // 顶右：音量+
            canvas.drawRect(bandX, h - bandY, w * 0.5f, h, paint);   // 底左：暂停
            canvas.drawRect(w * 0.5f, h - bandY, w - bandX, h, paint);// 底右：播放

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, d));
            paint.setColor(0x44FFFFFF);
            canvas.drawRect(0, 0, bandX, h, paint);
            canvas.drawRect(w - bandX, 0, w, h, paint);
            canvas.drawRect(bandX, 0, w * 0.5f, bandY, paint);
            canvas.drawRect(w * 0.5f, 0, w - bandX, bandY, paint);
            canvas.drawRect(bandX, h - bandY, w * 0.5f, h, paint);
            canvas.drawRect(w * 0.5f, h - bandY, w - bandX, h, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xCCFFFFFF);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(15 * d);
            canvas.drawText("快退 -10s", bandX / 2f, h * 0.5f, paint);
            canvas.drawText("快进 +10s", w - bandX / 2f, h * 0.5f, paint);
            paint.setTextSize(13 * d);
            canvas.drawText("音量 -", (bandX + w * 0.5f) / 2f, bandY / 2f + 5 * d, paint);
            canvas.drawText("音量 +", (w * 0.5f + w - bandX) / 2f, bandY / 2f + 5 * d, paint);
            float bottomLabelY = h - bandY + bandY * 0.28f;
            canvas.drawText("暂停", (bandX + w * 0.5f) / 2f, bottomLabelY, paint);
            canvas.drawText("播放", (w * 0.5f + w - bandX) / 2f, bottomLabelY, paint);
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

        paint.setColor(0xCCFFFFFF);
        paint.setTextSize(14 * d);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("返回键：退出", margin, h - 16 * d, paint);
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

        // 顶部：动作提示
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
