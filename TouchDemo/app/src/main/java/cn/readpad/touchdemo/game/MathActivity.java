package cn.readpad.touchdemo.game;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import cn.readpad.touchdemo.core.DebugInject;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 数学天平：列表页 → 闯关（10 道题，数字拖到右边天平盘）→ 通关结算。
 * 复用 GameAudio 的音效与背景音乐（开始闯关起播，回列表/通关停止）。
 */
public class MathActivity extends Activity
        implements HidInputReader.Callback, MathGameView.Listener, MathGameView.Navigator {

    private MathGameView view;
    private HidInputReader reader;
    private BroadcastReceiver debugReceiver;
    private GameAudio audio;
    private boolean bgmOn;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        view = new MathGameView(this);
        view.setListener(this);
        setContentView(view);

        reader = new HidrawAutoReader(this);
        DebugInject.setReader(reader);
        debugReceiver = DebugInject.register(this, handler);
        audio = new GameAudio(this);
        showList();
    }

    private void showList() {
        view.showList();
        bgmOn = false;
        if (audio != null) {
            audio.stopBgm();
        }
    }

    private void startBgm() {
        bgmOn = true;
        if (audio != null) {
            audio.startBgm();
        }
    }

    private void stopBgm() {
        bgmOn = false;
        if (audio != null) {
            audio.stopBgm();
        }
    }

    // ---------------- MathGameView.Listener ----------------

    @Override
    public void onGameStart() {
        if (audio != null) {
            audio.playStart();
        }
        startBgm();
    }

    @Override
    public void onHit() {
        if (audio != null) {
            audio.playHit();
        }
    }

    @Override
    public void onMiss() {
        if (audio != null) {
            audio.playMiss();
        }
    }

    @Override
    public void onAllClear(int score) {
        stopBgm();
        if (audio != null) {
            audio.playOver();
        }
    }

    @Override
    public void onBack() {
        // 列表页的左上角返回 = 退出到游戏列表；其余页面 = 回到数学列表
        if (view != null && view.getPage() == MathGameView.PAGE_LIST) {
            finish();
        } else {
            showList();
        }
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onStart() {
        super.onStart();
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
        if (view != null) {
            view.stop();
        }
        if (audio != null) {
            audio.pause();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (audio != null) {
            audio.release();
            audio = null;
        }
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
        if (audio != null) {
            audio.resume();
        }
        if (view != null && view.getPage() == MathGameView.PAGE_GAME && bgmOn) {
            startBgm();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (view.getPage() == MathGameView.PAGE_LIST) {
                finish();
            } else {
                showList();
            }
            return true;
        }
        if (view != null && view.handleKeyDown(keyCode, event)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------- HidInputReader.Callback ----------------

    @Override
    public void onTouchPoint(int sourceId, TouchPoint point) {
        if (view != null) {
            view.postTouchPoint(point);
        }
    }

    @Override
    public void onMouseEvent(int sourceId, int buttons, int dx, int dy) {
    }

    @Override
    public void onSourceRemoved(int sourceId) {
    }

    @Override
    public void onStatus(String status) {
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
