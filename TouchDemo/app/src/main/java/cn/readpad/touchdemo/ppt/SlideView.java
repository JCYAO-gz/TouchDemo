package cn.readpad.touchdemo.ppt;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import cn.readpad.touchdemo.core.BackButton;

/**
 * PPT 控制模块的画面层：全部由 Canvas 代码绘制（约 10 页示例幻灯片），
 * 支持 缩略图条 / 结束放映 / 黑屏 / 操作提示 等状态显示。
 * 不接收系统触摸事件，由 PptActivity 的 HID 触点驱动。
 */
public class SlideView extends View {
    public static final int PAGE_COUNT = 10;

    private static final int ACCENT = 0xFF4FC3F7;
    private static final int AMBER = 0xFFFFC107;
    private static final int TEXT = 0xFFF2F5F8;
    private static final int DIM = 0xFF9FB3C4;
    private static final int BG = 0xFF0B141C;

    // ---- 示例幻灯片内容 ----
    private static final String[] AGENDA = {
            "画板 — 多点书写与笔迹展示",
            "游戏 — 打地鼠：单人挑战 / 双人PK",
            "视频控制 — 快进 / 快退 / 暂停 / 播放 / 音量",
            "PPT 控制 — 翻页 / 结束放映 / 黑屏 / 缩略图",
    };
    private static final String[] PRINCIPLE = {
            "激光扫描平面，实时获取触点坐标",
            "支持多点同时触控，多人协作不冲突",
            "无需触摸屏，普通电视即可升级为触控大屏",
            "屏外触控：手指悬于屏幕前方即可操作",
            "标准 USB HID 协议，免驱即插即用",
    };
    private static final String[] ADVANTAGES = {
            "免驱动：系统原生识别，无需安装驱动",
            "高性价比：普通电视 / 投影 + 雷达模组即可",
            "大尺寸：不受屏幕尺寸与材质限制",
            "抗干扰：抗多光源干扰，稳定可靠",
            "易安装：贴边安装，无需改造屏幕",
    };
    private static final String[] SCENE_TITLES = {"教育与培训", "商业展示"};
    private static final String[][] SCENE_ITEMS = {
            {"互动课堂 · 电子白板", "幼教游戏 · 多点协作", "远程教学批注"},
            {"展厅互动 · 数字标牌", "会议演示 · 触控大屏", "门店导览"},
    };
    private static final String[] CHART_YEARS = {"2022", "2023", "2024", "2025", "2026"};
    private static final float[] CHART_VALUES = {18, 26, 35, 48, 62};
    private static final float CHART_MAX = 70f;
    private static final String[][] TIMELINE = {
            {"2021", "首款样机"},
            {"2022", "量产上市"},
            {"2024", "多点触控"},
            {"2026", "屏外触控升级"},
    };
    private static final String[][] TABLE_ROWS = {
            {"触控点数", "10 点"},
            {"坐标精度", "0.5 mm"},
            {"响应延迟", "< 30 ms"},
            {"接口协议", "USB HID"},
            {"安装方式", "贴边 / 挂装"},
    };
    private static final String[] COOPERATION = {
            "标准模组：提供雷达模组 + 参考设计",
            "整机方案：定制化触控大屏整机",
            "技术支持：应用层调试与适配支持",
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint btnTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private volatile int page = 0;
    private volatile boolean ended = false;
    private volatile boolean black = false;
    private volatile boolean thumbsVisible = false;
    private volatile String toast = "";
    private volatile long toastAt;

    public SlideView(Context context) {
        super(context);
        setFocusable(false);
        setClickable(false);
        btnTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    // ---------------- 状态接口 ----------------

    public int getPage() {
        return page;
    }

    public void setPage(int p) {
        page = Math.max(0, Math.min(PAGE_COUNT - 1, p));
        invalidate();
    }

    public boolean isEnded() {
        return ended;
    }

    public void setEnded(boolean v) {
        ended = v;
        invalidate();
    }

    public boolean isBlack() {
        return black;
    }

    public void setBlack(boolean v) {
        black = v;
        invalidate();
    }

    public boolean isThumbsVisible() {
        return thumbsVisible;
    }

    public void setThumbsVisible(boolean v) {
        thumbsVisible = v;
        invalidate();
    }

    public void showToast(String text) {
        toast = text;
        toastAt = SystemClock.elapsedRealtime();
        invalidate();
    }

    public void refresh() {
        invalidate();
    }

    // ---------------- 绘制入口 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        long now = SystemClock.elapsedRealtime();

        if (black) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setColor(0x66FFFFFF);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(h * 0.028f);
            paint.setTypeface(Typeface.DEFAULT);
            canvas.drawText("轻触屏幕 恢复显示 · 左上角返回退出", w / 2f, h * 0.955f, paint);
            // 黑屏时仍保留左上角返回按钮，便于直接退出
            BackButton.draw(canvas, btnPaint, btnTextPaint, w, h);
            return;
        }

        // 背景
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BG);
        canvas.drawRect(0, 0, w, h, paint);

        // 幻灯片区域
        float marginX = w * 0.055f;
        float top = h * 0.085f;
        float slideW = w - 2 * marginX;
        float slideH = h * 0.765f;
        rect.set(marginX, top, marginX + slideW, top + slideH);
        canvas.save();
        canvas.clipRect(rect);
        drawSlide(canvas, marginX, top, slideW, slideH, page);
        canvas.restore();
        // 幻灯片描边
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, h * 0.0018f));
        paint.setColor(0x33FFFFFF);
        canvas.drawRect(rect, paint);

        // HUD：顶部标题与页码
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(h * 0.032f);
        paint.setColor(DIM);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("PPT 控制演示", w * 0.155f, h * 0.052f, paint);
        paint.setColor(ACCENT);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText((page + 1) + " / " + PAGE_COUNT, w - marginX, h * 0.052f, paint);

        // 底部提示
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(h * 0.026f);
        paint.setColor(0xA08FA3B5);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("滑动或点击两侧：翻页 · 顶部：缩略图 · 左上角：返回 · 左下：结束放映 · 右下：黑屏",
                w / 2f, h * 0.945f, paint);

        // 缩略图条
        if (thumbsVisible) {
            drawThumbs(canvas, w, h, slideW, slideH);
        }

        // 结束放映遮罩
        if (ended) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE60B141C);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(h * 0.10f);
            paint.setColor(TEXT);
            canvas.drawText("放映结束", w / 2f, h * 0.46f, paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(h * 0.036f);
            paint.setColor(ACCENT);
            canvas.drawText("轻触屏幕 或 按 OK 重新开始", w / 2f, h * 0.56f, paint);
            paint.setColor(DIM);
            paint.setTextSize(h * 0.028f);
            canvas.drawText("共 " + PAGE_COUNT + " 页", w / 2f, h * 0.62f, paint);
        }

        // 动作提示
        if (toast.length() > 0 && now - toastAt < 1100) {
            float age = (now - toastAt) / 1100f;
            int alpha = (int) (255 * Math.min(1f, (1f - age) * 2f));
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(h * 0.055f);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor((alpha << 24) | 0xFFFFFF);
            canvas.drawText(toast, w / 2f, h * 0.5f, paint);
        }

        // 左上角统一返回按钮（叠在缩略图 / 结束遮罩之上）
        BackButton.draw(canvas, btnPaint, btnTextPaint, w, h);
    }

    private void drawThumbs(Canvas canvas, float w, float h, float slideW, float slideH) {
        float bandH = h * 0.38f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF20B141C);
        canvas.drawRect(0, 0, w, bandH, paint);

        float marginX = w * 0.03f;
        float gap = w * 0.008f;
        int n = PAGE_COUNT;
        float tw = (w - 2 * marginX - gap * (n - 1)) / n;
        float th = tw * slideH / slideW;
        float ty = h * 0.075f;
        for (int i = 0; i < n; i++) {
            float tx = marginX + i * (tw + gap);
            canvas.save();
            canvas.clipRect(tx, ty, tx + tw, ty + th);
            canvas.translate(tx, ty);
            canvas.scale(tw / slideW, th / slideH);
            drawSlide(canvas, 0, 0, slideW, slideH, i);
            canvas.restore();

            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(i == page ? h * 0.006f : Math.max(1f, h * 0.002f));
            paint.setColor(i == page ? AMBER : 0x55FFFFFF);
            canvas.drawRect(tx, ty, tx + tw, ty + th, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(h * 0.026f);
            paint.setColor(i == page ? AMBER : TEXT);
            canvas.drawText(String.valueOf(i + 1), tx + tw / 2f, ty + th + h * 0.035f, paint);
        }
        paint.setTypeface(Typeface.DEFAULT);
        paint.setColor(DIM);
        paint.setTextSize(h * 0.024f);
        canvas.drawText("轻触缩略图跳转 · 其他位置关闭", w / 2f, bandH - h * 0.020f, paint);
        canvas.drawLine(0, bandH, w, bandH, paint);
    }

    // ---------------- 幻灯片内容 ----------------

    private void drawSlide(Canvas canvas, float x, float y, float w, float h, int p) {
        // 背景渐变
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(x, y, x + w, y + h, 0xFF13324C, 0xFF0A1A29, Shader.TileMode.CLAMP));
        canvas.drawRect(x, y, x + w, y + h, paint);
        paint.setShader(null);
        // 顶部装饰条
        paint.setColor(ACCENT);
        canvas.drawRect(x, y, x + w, y + Math.max(2f, h * 0.014f), paint);
        // 左下装饰
        paint.setColor(0x224FC3F7);
        canvas.drawCircle(x + w * 0.94f, y + h * 0.06f, h * 0.22f, paint);
        paint.setColor(0x14FFC107);
        canvas.drawCircle(x + w * 0.06f, y + h * 0.96f, h * 0.20f, paint);

        switch (p) {
            case 0:
                drawTitleSlide(canvas, x, y, w, h);
                break;
            case 1:
                drawBullets(canvas, x, y, w, h, "目录", AGENDA, true);
                break;
            case 2:
                drawBullets(canvas, x, y, w, h, "激光雷达触控原理", PRINCIPLE, false);
                break;
            case 3:
                drawBullets(canvas, x, y, w, h, "产品优势", ADVANTAGES, false);
                break;
            case 4:
                drawTwoCol(canvas, x, y, w, h, "应用场景");
                break;
            case 5:
                drawChart(canvas, x, y, w, h, "市场规模趋势（示意）");
                break;
            case 6:
                drawTimeline(canvas, x, y, w, h, "发展历程");
                break;
            case 7:
                drawTable(canvas, x, y, w, h, "核心参数");
                break;
            case 8:
                drawBullets(canvas, x, y, w, h, "合作模式", COOPERATION, false);
                break;
            default:
                drawEndSlide(canvas, x, y, w, h);
                break;
        }
    }

    private void drawTitleSlide(Canvas canvas, float x, float y, float w, float h) {
        float cx = x + w / 2f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(TEXT);
        paint.setTextSize(h * 0.115f);
        canvas.drawText("触控功能综合演示", cx, y + h * 0.44f, paint);

        paint.setColor(0xFF8FD3F4);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(h * 0.045f);
        canvas.drawText("激光雷达触控 · 屏外交互方案演示", cx, y + h * 0.58f, paint);

        paint.setColor(AMBER);
        canvas.drawRect(cx - w * 0.11f, y + h * 0.655f, cx + w * 0.11f, y + h * 0.655f + Math.max(2f, h * 0.011f), paint);

        paint.setColor(DIM);
        paint.setTextSize(h * 0.032f);
        canvas.drawText("画板 · 游戏 · 视频控制 · PPT 控制", cx, y + h * 0.765f, paint);

        paint.setColor(0x99D0DCE6);
        paint.setTextSize(h * 0.026f);
        canvas.drawText("2026", cx, y + h * 0.89f, paint);
    }

    private void drawEndSlide(Canvas canvas, float x, float y, float w, float h) {
        float cx = x + w / 2f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(TEXT);
        paint.setTextSize(h * 0.13f);
        canvas.drawText("谢谢观看", cx, y + h * 0.45f, paint);

        paint.setColor(AMBER);
        canvas.drawRect(cx - w * 0.09f, y + h * 0.53f, cx + w * 0.09f, y + h * 0.53f + Math.max(2f, h * 0.011f), paint);

        paint.setColor(0xFF8FD3F4);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(h * 0.055f);
        canvas.drawText("Q & A", cx, y + h * 0.655f, paint);

        paint.setColor(DIM);
        paint.setTextSize(h * 0.030f);
        canvas.drawText("激光雷达触控 · 让每一块屏幕都能触控", cx, y + h * 0.83f, paint);
    }

    private void drawSectionTitle(Canvas canvas, float x, float y, float w, float h, String title) {
        float padX = w * 0.075f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setColor(TEXT);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(h * 0.085f);
        float ty = y + h * 0.165f;
        canvas.drawText(title, x + padX, ty, paint);
        paint.setColor(AMBER);
        canvas.drawRect(x + padX, ty + h * 0.035f, x + padX + w * 0.075f,
                ty + h * 0.035f + Math.max(2f, h * 0.011f), paint);
        paint.setColor(0x22FFFFFF);
        canvas.drawRect(x + padX + w * 0.155f, ty + h * 0.006f, x + w - padX, ty + h * 0.008f, paint);
    }

    private void drawBullets(Canvas canvas, float x, float y, float w, float h, String title,
                             String[] items, boolean numbered) {
        drawSectionTitle(canvas, x, y, w, h, title);
        float padX = w * 0.075f;
        float startY = y + h * 0.31f;
        float endY = y + h * 0.89f;
        float step = (endY - startY) / items.length;
        float textSize = Math.min(h * 0.050f, step * 0.48f);

        for (int i = 0; i < items.length; i++) {
            float cy = startY + step * i + step * 0.42f;
            if (numbered) {
                float r = Math.min(step * 0.26f, h * 0.030f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(ACCENT);
                canvas.drawCircle(x + padX + r, cy, r, paint);
                paint.setColor(0xFF0A1A29);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(r * 1.25f);
                drawCentered(canvas, String.valueOf(i + 1), x + padX + r, cy);
                paint.setColor(TEXT);
                paint.setTypeface(Typeface.DEFAULT);
                paint.setTextAlign(Paint.Align.LEFT);
                paint.setTextSize(textSize);
                drawVCentered(canvas, items[i], x + padX + r * 2 + w * 0.022f, cy);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(AMBER);
                float r = Math.min(step * 0.12f, h * 0.012f);
                canvas.drawCircle(x + padX + r * 2, cy, r, paint);
                paint.setColor(TEXT);
                paint.setTypeface(Typeface.DEFAULT);
                paint.setTextAlign(Paint.Align.LEFT);
                paint.setTextSize(textSize);
                drawVCentered(canvas, items[i], x + padX + r * 4 + w * 0.022f, cy);
            }
        }
    }

    private void drawTwoCol(Canvas canvas, float x, float y, float w, float h, String title) {
        drawSectionTitle(canvas, x, y, w, h, title);
        float padX = w * 0.075f;
        float gap = w * 0.04f;
        float cw = (w - 2 * padX - gap) / 2f;
        float cy0 = y + h * 0.30f;
        float ch = h * 0.58f;
        for (int c = 0; c < 2; c++) {
            float cx0 = x + padX + c * (cw + gap);
            rect.set(cx0, cy0, cx0 + cw, cy0 + ch);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x1FFFFFFF);
            canvas.drawRoundRect(rect, h * 0.025f, h * 0.025f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, h * 0.003f));
            paint.setColor(c == 0 ? 0x884FC3F7 : 0x88FFC107);
            canvas.drawRoundRect(rect, h * 0.025f, h * 0.025f, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(h * 0.060f);
            paint.setColor(c == 0 ? ACCENT : AMBER);
            canvas.drawText(SCENE_TITLES[c], cx0 + cw * 0.08f, cy0 + h * 0.15f, paint);

            paint.setColor(0x44FFFFFF);
            canvas.drawRect(cx0 + cw * 0.08f, cy0 + h * 0.195f, cx0 + cw * 0.92f,
                    cy0 + h * 0.195f + Math.max(1f, h * 0.002f), paint);

            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(h * 0.044f);
            paint.setColor(TEXT);
            String[] items = SCENE_ITEMS[c];
            float step = ch * 0.17f;
            for (int i = 0; i < items.length; i++) {
                float cy = cy0 + ch * 0.42f + step * i;
                paint.setColor(AMBER);
                canvas.drawCircle(cx0 + cw * 0.095f, cy, h * 0.008f, paint);
                paint.setColor(TEXT);
                drawVCentered(canvas, items[i], cx0 + cw * 0.13f, cy);
            }
        }
    }

    private void drawChart(Canvas canvas, float x, float y, float w, float h, String title) {
        drawSectionTitle(canvas, x, y, w, h, title);
        float chartL = x + w * 0.11f;
        float chartR = x + w * 0.90f;
        float chartTop = y + h * 0.31f;
        float chartBottom = y + h * 0.80f;
        float chartH = chartBottom - chartTop;

        // 基线
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55FFFFFF);
        canvas.drawRect(chartL, chartBottom, chartR, chartBottom + Math.max(1.5f, h * 0.003f), paint);

        int n = CHART_VALUES.length;
        float slot = (chartR - chartL) / n;
        float barW = slot * 0.46f;
        for (int i = 0; i < n; i++) {
            float bh = chartH * (CHART_VALUES[i] / CHART_MAX);
            float bx = chartL + slot * i + (slot - barW) / 2f;
            float by = chartBottom - bh;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i == n - 1 ? AMBER : ACCENT);
            rect.set(bx, by, bx + barW, chartBottom);
            canvas.drawRoundRect(rect, h * 0.008f, h * 0.008f, paint);

            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(h * 0.040f);
            paint.setColor(i == n - 1 ? AMBER : TEXT);
            canvas.drawText(String.valueOf((int) CHART_VALUES[i]), bx + barW / 2f, by - h * 0.018f, paint);

            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(h * 0.036f);
            paint.setColor(DIM);
            canvas.drawText(CHART_YEARS[i], bx + barW / 2f, chartBottom + h * 0.065f, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(0x99D0DCE6);
        paint.setTextSize(h * 0.028f);
        canvas.drawText("单位：亿元", x + w * 0.11f, y + h * 0.92f, paint);
    }

    private void drawTimeline(Canvas canvas, float x, float y, float w, float h, String title) {
        drawSectionTitle(canvas, x, y, w, h, title);
        float lineY = y + h * 0.58f;
        float lx0 = x + w * 0.13f;
        float lx1 = x + w * 0.87f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x664FC3F7);
        canvas.drawRect(lx0, lineY - Math.max(1.5f, h * 0.004f), lx1, lineY + Math.max(1.5f, h * 0.004f), paint);

        int n = TIMELINE.length;
        for (int i = 0; i < n; i++) {
            float nx = lx0 + (lx1 - lx0) * i / (n - 1);
            boolean last = i == n - 1;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(last ? AMBER : ACCENT);
            canvas.drawCircle(nx, lineY, h * 0.024f, paint);
            paint.setColor(0xFF0A1A29);
            canvas.drawCircle(nx, lineY, h * 0.010f, paint);

            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(h * 0.052f);
            paint.setColor(last ? AMBER : ACCENT);
            canvas.drawText(TIMELINE[i][0], nx, lineY - h * 0.07f, paint);

            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(h * 0.040f);
            paint.setColor(TEXT);
            canvas.drawText(TIMELINE[i][1], nx, lineY + h * 0.10f, paint);
        }
    }

    private void drawTable(Canvas canvas, float x, float y, float w, float h, String title) {
        drawSectionTitle(canvas, x, y, w, h, title);
        float tl = x + w * 0.13f;
        float tr = x + w * 0.87f;
        float tt = y + h * 0.30f;
        float rowH = h * 0.105f;
        float colSplit = tl + (tr - tl) * 0.45f;

        // 表头
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ACCENT);
        canvas.drawRect(tl, tt, tr, tt + rowH, paint);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(h * 0.044f);
        paint.setColor(0xFF0A1A29);
        paint.setTextAlign(Paint.Align.LEFT);
        drawVCentered(canvas, "参数", tl + w * 0.03f, tt + rowH / 2f);
        drawVCentered(canvas, "数值", colSplit + w * 0.03f, tt + rowH / 2f);

        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(h * 0.042f);
        for (int i = 0; i < TABLE_ROWS.length; i++) {
            float ry = tt + rowH * (i + 1);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i % 2 == 0 ? 0x1AFFFFFF : 0x0DFFFFFF);
            canvas.drawRect(tl, ry, tr, ry + rowH, paint);
            paint.setColor(TEXT);
            drawVCentered(canvas, TABLE_ROWS[i][0], tl + w * 0.03f, ry + rowH / 2f);
            paint.setColor(0xFFD6E4F0);
            drawVCentered(canvas, TABLE_ROWS[i][1], colSplit + w * 0.03f, ry + rowH / 2f);
            paint.setColor(0x22FFFFFF);
            canvas.drawRect(tl, ry + rowH - Math.max(1f, h * 0.002f), tr, ry + rowH, paint);
        }
        float bottom = tt + rowH * (TABLE_ROWS.length + 1);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, h * 0.0025f));
        paint.setColor(0x55FFFFFF);
        canvas.drawRect(tl, tt, tr, bottom, paint);
        canvas.drawLine(colSplit, tt, colSplit, bottom, paint);
    }

    /** 以 cy 为垂直中心左对齐绘制一行文字。 */
    private void drawVCentered(Canvas canvas, String text, float left, float cy) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        canvas.drawText(text, left, cy - (fm.ascent + fm.descent) / 2f, paint);
    }

    /** 以 (cx, cy) 为中心绘制文字。 */
    private void drawCentered(Canvas canvas, String text, float cx, float cy) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, paint);
    }
}
