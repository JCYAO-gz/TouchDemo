package cn.readpad.touchdemo.game;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.graphics.Color;
import android.graphics.Typeface;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import cn.readpad.touchdemo.core.BackButton;
import cn.readpad.touchdemo.core.BackButtonView;
import cn.readpad.touchdemo.core.DebugInject;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 游戏模块：游戏列表 → 打地鼠设置（难度/模式）→ 对局 → 结算。
 * 菜单页用原生按钮（遥控器/触摸均可），对局中点触判定完全由 HID 触点 DOWN 事件驱动。
 */
public class GameActivity extends Activity implements HidInputReader.Callback, GameView.Listener {
    private static final String TAG = "TouchDemo";

    private static final int PAGE_LIST = 0;
    private static final int PAGE_SETUP = 1;
    private static final int PAGE_GAME = 2;
    private static final int PAGE_RESULT = 3;

    private FrameLayout root;
    private GameView gameView;
    private LinearLayout listOverlay;
    private LinearLayout setupOverlay;
    private LinearLayout resultOverlay;
    /** 左上角统一的“返回”按钮（四个页面共用，叠在最上层）。 */
    private BackButtonView backButton;
    private final BackButton backTouch = new BackButton();
    private TextView resultText;
    private View listCard;
    private Button setupStartBtn;
    private Button resultAgainBtn;
    private final Button[] diffButtons = new Button[3];
    private final Button[] modeButtons = new Button[2];

    private int currentPage = PAGE_LIST;
    private int selectedMode = GameView.MODE_SINGLE;
    private int selectedDiff = GameView.DIFF_NORMAL;
    private int lastMode = GameView.MODE_SINGLE;
    private int lastDiff = GameView.DIFF_NORMAL;

    private HidInputReader reader;
    private BroadcastReceiver debugReceiver;
    private GameAudio audio;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private long lastFrameCount;
    private long lastStatsTime;
    private int fps;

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

        listOverlay = buildListOverlay();
        root.addView(listOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setupOverlay = buildSetupOverlay();
        setupOverlay.setVisibility(View.GONE);
        root.addView(setupOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        resultOverlay = buildResultOverlay();
        resultOverlay.setVisibility(View.GONE);
        root.addView(resultOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 左上角统一返回按钮：列表/设置/对局/结算页都显示
        backButton = new BackButtonView(this, new Runnable() {
            @Override
            public void run() {
                handleBack();
            }
        });
        root.addView(backButton, BackButton.layoutParams(this));

        setContentView(root);

        reader = new HidrawAutoReader(this);
        DebugInject.setReader(reader);
        debugReceiver = DebugInject.register(this, handler);
        audio = new GameAudio(this);
        handler.post(statsTick);
        showPage(PAGE_LIST);
    }

    // ---------------- 游戏列表页 ----------------

    private LinearLayout buildListOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xFF13202B);

        TextView title = new TextView(this);
        title.setText("游戏");
        title.setTextColor(0xFFF2F5F8);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        overlay.addView(title);

        TextView desc = new TextView(this);
        desc.setText("选择要体验的互动游戏");
        desc.setTextColor(0xFF8FA3B5);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, dp(10), 0, dp(30));
        overlay.addView(desc);

        // 2×2 网格：第一行 拼音、数学；第二行 打地鼠、更多
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER);

        View pinyinCard = makeGameCard(cn.readpad.touchdemo.R.drawable.ic_game_pinyin,
                "拼音闯关", "看字拼拼音 · 一年级", true);
        pinyinCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new android.content.Intent(GameActivity.this, PinyinActivity.class));
            }
        });
        row1.addView(pinyinCard, gridCardLp());

        View mathCard = makeGameCard(cn.readpad.touchdemo.R.drawable.ic_game_math,
                "数学天平", "拖数字平衡天平 · 20以内加减", true);
        mathCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new android.content.Intent(GameActivity.this, MathActivity.class));
            }
        });
        row1.addView(mathCard, gridCardLp());
        grid.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        row2.setPadding(0, dp(14), 0, 0);

        View moleCard = makeGameCard(cn.readpad.touchdemo.R.drawable.ic_game_mole,
                "打地鼠", "点触反应 · 单人 / 双人PK", true);
        moleCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(PAGE_SETUP);
            }
        });
        row2.addView(moleCard, gridCardLp());

        View moreCard = makeGameCard(0, "更多游戏", "敬请期待", false);
        row2.addView(moreCard, gridCardLp());
        grid.addView(row2);
        overlay.addView(grid);

        TextView hint = new TextView(this);
        hint.setText("方向键：选择　OK / 点击：进入　左上角 / 返回键：回主页");
        hint.setTextColor(0xFF607282);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(30), 0, 0);
        overlay.addView(hint);

        listCard = pinyinCard;
        return overlay;
    }

    private View makeGameCard(int iconRes, String titleText, String descText, boolean enabled) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(26), dp(24), dp(26), dp(24));
        card.setBackgroundResource(cn.readpad.touchdemo.R.drawable.btn_bg);
        if (enabled) {
            card.setFocusable(true);
            card.setClickable(true);
            card.setDefaultFocusHighlightEnabled(true);
        } else {
            GradientDrawable dim = new GradientDrawable();
            dim.setColor(0x12FFFFFF);
            dim.setCornerRadius(dp(10));
            card.setBackground(dim);
            card.setFocusable(false);
            card.setClickable(false);
        }

        if (iconRes != 0) {
            ImageView icon = new ImageView(this);
            icon.setImageResource(iconRes);
            card.addView(icon, new LinearLayout.LayoutParams(dp(92), dp(92)));
        } else {
            TextView more = new TextView(this);
            more.setText("＋");
            more.setTextColor(0xFF4E6175);
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
            more.setGravity(Gravity.CENTER);
            card.addView(more, new LinearLayout.LayoutParams(dp(92), dp(92)));
        }

        TextView tv = new TextView(this);
        tv.setText(titleText);
        tv.setTextColor(enabled ? 0xFFF2F5F8 : 0xFF5E7286);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(12), 0, dp(4));
        card.addView(tv);

        TextView sub = new TextView(this);
        sub.setText(descText);
        sub.setTextColor(enabled ? 0xFF8FA3B5 : 0xFF4E6175);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sub.setGravity(Gravity.CENTER);
        card.addView(sub);
        return card;
    }

    // ---------------- 打地鼠设置页 ----------------

    private LinearLayout buildSetupOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xFF13202B);

        TextView title = new TextView(this);
        title.setText("打地鼠");
        title.setTextColor(0xFFF2F5F8);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        overlay.addView(title);

        TextView desc = new TextView(this);
        desc.setText("用雷达多点触控拍打冒头的地鼠 · 一局 30 秒");
        desc.setTextColor(0xFF8FA3B5);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, dp(10), 0, dp(30));
        overlay.addView(desc);

        // 难度选择
        LinearLayout diffRow = new LinearLayout(this);
        diffRow.setOrientation(LinearLayout.HORIZONTAL);
        diffRow.setGravity(Gravity.CENTER);
        diffRow.addView(makeLabel("难度"));
        String[] diffNames = {"简单", "普通", "困难"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button b = makeToggleButton(diffNames[i]);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedDiff = idx;
                    updateSelection();
                }
            });
            diffButtons[i] = b;
            diffRow.addView(b, toggleLp());
        }
        overlay.addView(diffRow);

        // 模式选择
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER);
        modeRow.setPadding(0, dp(18), 0, 0);
        modeRow.addView(makeLabel("模式"));
        String[] modeNames = {"单人模式", "双人PK"};
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            Button b = makeToggleButton(modeNames[i]);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedMode = idx == 0 ? GameView.MODE_SINGLE : GameView.MODE_PK;
                    updateSelection();
                }
            });
            modeButtons[i] = b;
            modeRow.addView(b, toggleLp());
        }
        overlay.addView(modeRow);

        // 开始游戏
        LinearLayout startRow = new LinearLayout(this);
        startRow.setOrientation(LinearLayout.HORIZONTAL);
        startRow.setGravity(Gravity.CENTER);
        startRow.setPadding(0, dp(34), 0, 0);
        setupStartBtn = makeBigButton("开始游戏");
        setupStartBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                beginGame(selectedMode, selectedDiff);
            }
        });
        startRow.addView(setupStartBtn, btnLp());
        overlay.addView(startRow);

        TextView hint = new TextView(this);
        hint.setText("方向键：选择　OK / 点击：确认　左上角 / 返回键：返回游戏列表");
        hint.setTextColor(0xFF607282);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(30), 0, 0);
        overlay.addView(hint);

        updateSelection();
        return overlay;
    }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFFA9BCCB);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, 0, dp(18), 0);
        tv.setMinWidth(dp(70));
        return tv;
    }

    private Button makeToggleButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTextColor(Color.WHITE);
        b.setBackgroundResource(cn.readpad.touchdemo.R.drawable.btn_bg);
        b.setPadding(dp(26), dp(12), dp(26), dp(12));
        b.setMinWidth(dp(140));
        b.setMinimumWidth(dp(140));
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setClickable(true);
        return b;
    }

    private void updateSelection() {
        for (int i = 0; i < diffButtons.length; i++) {
            if (diffButtons[i] != null) {
                diffButtons[i].setSelected(i == selectedDiff);
            }
        }
        for (int i = 0; i < modeButtons.length; i++) {
            if (modeButtons[i] != null) {
                modeButtons[i].setSelected(i == 0
                        ? selectedMode == GameView.MODE_SINGLE
                        : selectedMode == GameView.MODE_PK);
            }
        }
    }

    // ---------------- 结算页 ----------------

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

        resultAgainBtn = makeBigButton("再来一局");
        resultAgainBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                beginGame(lastMode, lastDiff);
            }
        });
        row.addView(resultAgainBtn, btnLp());

        Button back = makeBigButton("返回菜单");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(PAGE_SETUP);
            }
        });
        row.addView(back, btnLp());
        overlay.addView(row);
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

    private LinearLayout.LayoutParams toggleLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        lp.rightMargin = dp(8);
        return lp;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dp(310), dp(230));
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        return lp;
    }

    /** 2×2 网格的卡片尺寸（1280×720dp 屏：2 列 × 450×250dp 可完整放下）。 */
    private LinearLayout.LayoutParams gridCardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dp(450), dp(250));
        lp.leftMargin = dp(12);
        lp.rightMargin = dp(12);
        return lp;
    }

    // ---------------- 页面切换 ----------------

    private void showPage(int page) {
        currentPage = page;
        listOverlay.setVisibility(page == PAGE_LIST ? View.VISIBLE : View.GONE);
        setupOverlay.setVisibility(page == PAGE_SETUP ? View.VISIBLE : View.GONE);
        resultOverlay.setVisibility(page == PAGE_RESULT ? View.VISIBLE : View.GONE);
        if (page == PAGE_GAME) {
            gameView.setVisibility(View.VISIBLE);
        }
        View focus = null;
        if (page == PAGE_LIST) {
            focus = listCard;
        } else if (page == PAGE_SETUP) {
            focus = setupStartBtn;
        } else if (page == PAGE_RESULT) {
            focus = resultAgainBtn;
        }
        if (focus != null) {
            final View f = focus;
            f.post(new Runnable() {
                @Override
                public void run() {
                    f.requestFocus();
                }
            });
        }
        updateSelection();
    }

    private void beginGame(int mode, int difficulty) {
        selectedMode = mode;
        selectedDiff = difficulty;
        lastMode = mode;
        lastDiff = difficulty;
        updateSelection();
        showPage(PAGE_GAME);
        hideOverlaysForGame();
        gameView.start(mode, difficulty);
        if (audio != null) {
            audio.playStart();
            audio.startBgm();
        }
    }

    private void hideOverlaysForGame() {
        listOverlay.setVisibility(View.GONE);
        setupOverlay.setVisibility(View.GONE);
        resultOverlay.setVisibility(View.GONE);
    }

    @Override
    public void onGameOver(int[] scores, int[] hits, int[] taps) {
        if (audio != null) {
            audio.stopBgm();
            audio.playOver();
        }
        String diff = diffName(lastDiff);
        String text;
        if (lastMode == GameView.MODE_PK) {
            String winner = scores[0] > scores[1] ? "左方获胜！"
                    : (scores[1] > scores[0] ? "右方获胜！" : "平局！");
            text = "时间到 · " + winner + "\n\n"
                    + "左方  " + scores[0] + " 分（命中率 " + rate(hits[0], taps[0]) + "%）　　"
                    + "右方  " + scores[1] + " 分（命中率 " + rate(hits[1], taps[1]) + "%）\n"
                    + "难度 " + diff + " · 双人PK";
        } else {
            text = "时间到！\n\n得分  " + scores[0] + "\n命中率  " + rate(hits[0], taps[0]) + "%\n"
                    + "难度 " + diff + " · 单人模式";
        }
        resultText.setText(text);
        showPage(PAGE_RESULT);
    }

    private static String diffName(int diff) {
        switch (diff) {
            case GameView.DIFF_EASY:
                return "简单";
            case GameView.DIFF_HARD:
                return "困难";
            default:
                return "普通";
        }
    }

    private int rate(int hit, int tap) {
        if (tap <= 0) {
            return 0;
        }
        return Math.round(hit * 100f / tap);
    }

    @Override
    public void onHit(boolean pk, int player) {
        if (audio != null) {
            audio.playHit();
        }
    }

    @Override
    public void onMiss(boolean pk, int player) {
        if (audio != null) {
            audio.playMiss();
        }
    }

    // ---------------- 生命周期 ----------------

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
        View focus = null;
        if (currentPage == PAGE_LIST) {
            focus = listCard;
        } else if (currentPage == PAGE_SETUP) {
            focus = setupStartBtn;
        } else if (currentPage == PAGE_RESULT) {
            focus = resultAgainBtn;
        }
        if (focus != null) {
            focus.requestFocus();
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
        if (audio != null) {
            audio.pause();
        }
        backTouch.reset();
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
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    /** 统一返回逻辑（左上角返回按钮与返回键共用）。 */
    private void handleBack() {
        if (currentPage == PAGE_RESULT) {
            showPage(PAGE_SETUP);
        } else if (currentPage == PAGE_SETUP || currentPage == PAGE_GAME) {
            gameView.stop();
            if (audio != null) {
                audio.stopBgm();
            }
            showPage(PAGE_LIST);
        } else {
            finish();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            handleBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------- HidInputReader.Callback ----------------

    @Override
    public void onTouchPoint(int sourceId, TouchPoint point) {
        if (root == null) {
            return;
        }
        int back = backTouch.onTouchPoint(point, root.getWidth(), root.getHeight());
        if (back == BackButton.PRESSED) {
            handler.post(new Runnable() {
                @Override
                public void run() {
                    handleBack();
                }
            });
            return;
        }
        if (back == BackButton.HOLDING) {
            return;
        }
        if (gameView != null && currentPage == PAGE_GAME) {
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
