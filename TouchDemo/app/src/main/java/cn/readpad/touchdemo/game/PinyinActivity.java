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
 * 拼音闯关：列表页 → 闯关（10 个字）→ 通关结算。
 * 页面全部由 PinyinGameView 自绘（支持 HID 雷达点触 + 系统触摸），
 * 复用 GameAudio 的音效（开始 / 答对 / 答错 / 通关）。
 * 背景音乐在开始闯关时起播、回到列表或通关时停止；中途退到后台暂停、回来恢复。
 */
public class PinyinActivity extends Activity
        implements HidInputReader.Callback, PinyinGameView.Listener, PinyinGameView.Navigator {

    private PinyinGameView view;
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

        view = new PinyinGameView(this);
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

    // ---------------- PinyinGameView.Listener ----------------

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
        // 列表页的左上角返回 = 退出到游戏列表；其余页面 = 回到拼音列表
        if (view != null && view.getPage() == PinyinGameView.PAGE_LIST) {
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
        // 从后台回来：对局中恢复背景音乐；结算页保持安静
        if (view != null && view.getPage() == PinyinGameView.PAGE_GAME && bgmOn) {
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
            int page = view.getPage();
            if (page == PinyinGameView.PAGE_LIST) {
                finish();
            } else {
                showList();
            }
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
