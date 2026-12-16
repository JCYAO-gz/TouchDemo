package cn.readpad.touchdemo.game;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import cn.readpad.touchdemo.core.DebugInject;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 游戏模块：打地鼠（单人 / 双人PK）。
 * 入口菜单用原生按钮（遥控器/触摸均可），对局中点触判定完全由 HID 触点 DOWN 事件驱动。
 */
public class GameActivity extends Activity implements HidInputReader.Callback, GameView.Listener {
    private static final String TAG = "TouchDemo";

    private FrameLayout root;
    private GameView gameView;
    private LinearLayout menuOverlay;
    private LinearLayout resultOverlay;
    private TextView resultText;

    private HidInputReader reader;
    private BroadcastReceiver debugReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private long lastFrameCount;
    private long lastStatsTime;
    private int fps;
    private int lastMode = GameView.MODE_SINGLE;

    private final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            if (reader != null) {
                long now = SystemClock.elapsedRealtime();
                long fc = reader.getFrameCount();
                if (lastStatsTime == 0) {
                    lastStatsTime = now;
                    lastFrameCount = fc;
                } else {
                    long dt = now - lastStatsTime;
                    if (dt >= 500) {
                        fps = (int) ((fc - lastFrameCount) * 1000 / dt);
                        lastFrameCount = fc;
                        lastStatsTime = now;
                    }
                }
                if (gameView != null) {
                    gameView.setFps(fps);
                }
            }
            handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF13202B);

        gameView = new GameView(this);
        gameView.setListener(this);
        root.addView(gameView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        menuOverlay = buildMenuOverlay();
        root.addView(menuOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        resultOverlay = buildResultOverlay();
        resultOverlay.setVisibility(View.GONE);
        root.addView(resultOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);

        reader = new HidrawAutoReader(this);
        DebugInject.setReader(reader);
        debugReceiver = DebugInject.register(this, handler);
        handler.post(statsTick);
    }

    private LinearLayout buildMenuOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xE613202B);

        TextView title = new TextView(this);
        title.setText("打地鼠");
        title.setTextColor(0xFFF2F5F8);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        overlay.addView(title);

        TextView desc = new TextView(this);
        desc.setText("用雷达多点触控拍打冒头的地鼠 · 一局 30 秒");
        desc.setTextColor(0xFF8FA3B5);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, dp(10), 0, dp(28));
        overlay.addView(desc);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);

        Button single = makeBigButton("单人模式");
        single.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                beginGame(GameView.MODE_SINGLE);
            }
        });
        row.addView(single, btnLp());

        Button pk = makeBigButton("双人PK");
        pk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                beginGame(GameView.MODE_PK);
            }
        });
        row.addView(pk, btnLp());
        overlay.addView(row);

        TextView hint = new TextView(this);
        hint.setText("方向键：选择　OK / 点击：开始　返回键：回主页");
        hint.setTextColor(0xFF607282);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(30), 0, 0);
        overlay.addView(hint);

        single.setTag("default_focus");
        overlay.setTag(single);
        return overlay;
    }

    private LinearLayout buildResultOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xF013202B);

        resultText = new TextView(this);
        resultText.setTextColor(0xFFF2F5F8);
        resultText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        resultText.setGravity(Gravity.CENTER);
        resultText.setLineSpacing(0, 1.35f);
        overlay.addView(resultText);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(28), 0, 0);

        Button again = makeBigButton("再来一局");
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                beginGame(lastMode);
            }
        });
        row.addView(again, btnLp());

        Button back = makeBigButton("返回主页");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        row.addView(back, btnLp());
        overlay.addView(row);

        overlay.setTag(again);
        return overlay;
    }

    private Button makeBigButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        b.setTextColor(Color.WHITE);
        b.setBackgroundResource(cn.readpad.touchdemo.R.drawable.btn_bg);
        b.setPadding(dp(34), dp(14), dp(34), dp(14));
        b.setMinWidth(dp(200));
        b.setMinimumWidth(dp(200));
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams btnLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        return lp;
    }

    private void beginGame(int mode) {
        lastMode = mode;
        menuOverlay.setVisibility(View.GONE);
        resultOverlay.setVisibility(View.GONE);
        gameView.setVisibility(View.VISIBLE);
        gameView.start(mode);
    }

    @Override
    public void onGameOver(int[] scores, int[] hits, int[] taps) {
        String text;
        if (lastMode == GameView.MODE_PK) {
            String winner = scores[0] > scores[1] ? "左方获胜！"
                    : (scores[1] > scores[0] ? "右方获胜！" : "平局！");
            text = "时间到 · " + winner + "\n\n"
                    + "左方  " + scores[0] + " 分（命中率 " + rate(hits[0], taps[0]) + "%）　　"
                    + "右方  " + scores[1] + " 分（命中率 " + rate(hits[1], taps[1]) + "%）";
        } else {
            text = "时间到！\n\n得分  " + scores[0] + "\n命中率  " + rate(hits[0], taps[0]) + "%";
        }
        resultText.setText(text);
        resultOverlay.setVisibility(View.VISIBLE);
        View focus = (View) resultOverlay.getTag();
        if (focus != null) {
            focus.requestFocus();
        }
    }

    private int rate(int hit, int tap) {
        if (tap <= 0) {
            return 0;
        }
        return Math.round(hit * 100f / tap);
    }

    @Override
    protected void onStart() {
        super.onStart();
        lastStatsTime = 0;
        lastFrameCount = 0;
        fps = 0;
        if (reader != null) {
            DebugInject.setReader(reader);
            reader.start();
        }
        if (menuOverlay.getVisibility() == View.VISIBLE) {
            View focus = (View) menuOverlay.getTag();
            if (focus != null) {
                focus.requestFocus();
            }
        }
    }

    @Override
    protected void onStop() {
        if (reader != null) {
            reader.stop();
        }
        if (gameView != null) {
            gameView.stop();
        }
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

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                && resultOverlay.getVisibility() == View.VISIBLE) {
            if (event.getRepeatCount() == 0) {
                beginGame(lastMode);
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------- HidInputReader.Callback ----------------

    @Override
    public void onTouchPoint(int sourceId, TouchPoint point) {
        if (gameView != null) {
            gameView.postTouchPoint(point);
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
