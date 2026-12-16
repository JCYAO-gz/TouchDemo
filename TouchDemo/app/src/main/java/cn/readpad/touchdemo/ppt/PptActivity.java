package cn.readpad.touchdemo.ppt;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.HashMap;
import java.util.Map;

import cn.readpad.touchdemo.core.BackButton;
import cn.readpad.touchdemo.core.DebugInject;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

/**
 * PPT 控制模块：内置示例幻灯片（SlideView 代码绘制），
 * HID 触点手势：滑动翻页 / 点击左右两侧翻页 / 顶部呼出缩略图 / 左下结束放映 / 右下黑屏。
 * 遥控器方向键与 OK 可兜底操作，返回键退出。
 */
public class PptActivity extends Activity implements HidInputReader.Callback {
    private static final String TAG = "TouchDemo";
    private static final float RAW_MAX = 16384f;
    private static final float SWIPE_THRESHOLD = 0.10f;

    /** 单根触点的轨迹：{startNx, startNy, lastNx, lastNy} */
    private static final class Trail {
        float startNx;
        float startNy;
        float lastNx;
        float lastNy;
    }

    private SlideView slideView;
    private HidInputReader reader;
    private BroadcastReceiver debugReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, Trail> trails = new HashMap<>();

    private final Runnable refreshTick = new Runnable() {
        @Override
        public void run() {
            if (slideView != null) {
                slideView.refresh();
            }
            handler.postDelayed(this, 80);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        slideView = new SlideView(this);
        root.addView(slideView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        reader = new HidrawAutoReader(this);
        DebugInject.setReader(reader);
        debugReceiver = DebugInject.register(this, handler);
        handler.post(refreshTick);
    }

    @Override
    protected void onStart() {
        super.onStart();
        trails.clear();
        if (reader != null) {
            DebugInject.setReader(reader);
            reader.start();
        }
    }

    @Override
    protected void onStop() {
        if (reader != null) {
            reader.stop();
        }
        trails.clear();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try {
            if (debugReceiver != null) {
                unregisterReceiver(debugReceiver);
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    // ---------------- 翻页与状态 ----------------

    private void nextPage() {
        if (slideView.isEnded()) {
            restart();
            return;
        }
        int p = slideView.getPage();
        if (p < SlideView.PAGE_COUNT - 1) {
            slideView.setPage(p + 1);
            slideView.showToast("下一页");
        } else {
            slideView.setEnded(true);
            slideView.showToast("放映结束");
        }
    }

    private void prevPage() {
        if (slideView.isEnded()) {
            slideView.setEnded(false);
            slideView.showToast("继续放映");
            return;
        }
        int p = slideView.getPage();
        if (p > 0) {
            slideView.setPage(p - 1);
            slideView.showToast("上一页");
        } else {
            slideView.showToast("已是第一页");
        }
    }

    private void restart() {
        slideView.setEnded(false);
        slideView.setBlack(false);
        slideView.setThumbsVisible(false);
        slideView.setPage(0);
        slideView.showToast("重新开始");
    }

    private void handleTap(float nx, float ny) {
        // 左上角统一返回按钮：任何状态（含黑屏 / 缩略图 / 结束放映）下都优先响应
        if (BackButton.hitNorm(nx, ny)) {
            Log.i(TAG, "ppt back button");
            finish();
            return;
        }
        if (slideView.isBlack()) {
            slideView.setBlack(false);
            slideView.showToast("恢复显示");
            return;
        }
        if (slideView.isThumbsVisible()) {
            if (ny >= 0.05f && ny <= 0.40f) {
                int idx = (int) (nx * SlideView.PAGE_COUNT);
                idx = Math.max(0, Math.min(SlideView.PAGE_COUNT - 1, idx));
                slideView.setEnded(false);
                slideView.setPage(idx);
                slideView.setThumbsVisible(false);
                slideView.showToast("第 " + (idx + 1) + " 页");
            } else {
                slideView.setThumbsVisible(false);
            }
            return;
        }
        if (slideView.isEnded()) {
            restart();
            return;
        }
        if (ny > 0.88f && nx < 0.5f) {
            slideView.setEnded(true);
            slideView.showToast("放映结束");
            return;
        }
        if (ny > 0.88f) {
            slideView.setBlack(true);
            return;
        }
        if (ny < 0.10f) {
            slideView.setThumbsVisible(true);
            slideView.showToast("缩略图");
            return;
        }
        if (nx < 0.5f) {
            prevPage();
        } else {
            nextPage();
        }
    }

    private void handleSwipe(float dx) {
        if (slideView.isBlack()) {
            slideView.setBlack(false);
            return;
        }
        if (slideView.isThumbsVisible()) {
            slideView.setThumbsVisible(false);
        }
        if (dx < 0) {
            nextPage();
        } else {
            prevPage();
        }
    }

    // ---------------- HID 触点手势 ----------------

    @Override
    public void onTouchPoint(final int sourceId, final TouchPoint point) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                handlePoint(point);
            }
        });
    }

    private void handlePoint(TouchPoint p) {
        long key = p.strokeKey();
        float nx = Math.max(0f, Math.min(1f, p.rawX / RAW_MAX));
        float ny = Math.max(0f, Math.min(1f, p.rawY / RAW_MAX));
        if (p.state == 1) {
            Trail t = trails.get(key);
            if (t == null) {
                t = new Trail();
                t.startNx = nx;
                t.startNy = ny;
                trails.put(key, t);
            }
            t.lastNx = nx;
            t.lastNy = ny;
            return;
        }
        // 抬起：判定 滑动 / 点击
        Trail t = trails.remove(key);
        if (t == null) {
            return;
        }
        float dx = t.lastNx - t.startNx;
        float dy = t.lastNy - t.startNy;
        // 从左上角返回按钮上开始的按压一律按点击处理，不识别为翻页滑动
        boolean onBack = BackButton.hitNorm(t.startNx, t.startNy);
        boolean isSwipe = !onBack && Math.abs(dx) >= SWIPE_THRESHOLD && Math.abs(dx) > Math.abs(dy) * 1.2f;
        if (isSwipe) {
            Log.i(TAG, "ppt swipe dx=" + dx);
            handleSwipe(dx);
        } else {
            Log.i(TAG, "ppt tap nx=" + t.startNx + " ny=" + t.startNy);
            handleTap(t.startNx, t.startNy);
        }
    }

    @Override
    public void onMouseEvent(int sourceId, int buttons, int dx, int dy) {
    }

    @Override
    public void onSourceRemoved(int sourceId) {
        trails.clear();
    }

    @Override
    public void onStatus(String status) {
    }

    // ---------------- 遥控器兜底 ----------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                finish();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (event.getRepeatCount() == 0) {
                    nextPage();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (event.getRepeatCount() == 0) {
                    prevPage();
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (slideView.isThumbsVisible()) {
                    slideView.setThumbsVisible(false);
                } else {
                    slideView.setThumbsVisible(true);
                }
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    private void hideSystemUi() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
}
