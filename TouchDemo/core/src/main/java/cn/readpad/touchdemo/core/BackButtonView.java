package cn.readpad.touchdemo.core;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/**
 * 原生页面上的左上角“返回”按钮视图：
 * 与自绘页面的返回按钮同位置、同尺寸、同样式，响应系统触摸/鼠标点击。
 * 不获取遥控器焦点，避免打乱各页面原有的方向键焦点顺序（返回键仍可返回）。
 */
public class BackButtonView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean darkInk;

    public BackButtonView(Context context, final Runnable onClick) {
        super(context);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        setClickable(true);
        setFocusable(false);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClick != null) {
                    onClick.run();
                }
            }
        });
    }

    /** 浅色背景（白板）时改用深色文字与深色半透明底。 */
    public void setDarkInk(boolean darkInk) {
        if (this.darkInk != darkInk) {
            this.darkInk = darkInk;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float textSize = w / BackButton.WIDTH * 0.016f;
        BackButton.drawRect(canvas, paint, textPaint, 0, 0, w, h, textSize, darkInk);
    }
}
