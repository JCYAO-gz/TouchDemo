package cn.readpad.touchdemo.board;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

import cn.readpad.touchdemo.core.BackButton;
import cn.readpad.touchdemo.core.BackButtonView;
import cn.readpad.touchdemo.core.DevicePrefs;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

public class BoardActivity extends Activity implements HidInputReader.Callback {
    private static final String TAG = "TouchDemo";
    // 调试广播 action 按宿主应用 ID 生成（cn.readpad.touchdemo.* 或 cn.readpad.whiteboard.*）
    private String actionDebugHex;
    private String actionDebugSelftest;
    /** 是否显示左上角返回按钮，由宿主 App 的 board_show_back 资源决定。 */
    private boolean showBack;

    private static final String AUTO_DEVICE_LABEL = "自动识别所有 HID";

    /** 工具栏顺序：画布、颜色、粗细三个下拉列表，加速算法开关，其后清屏。 */
    private static final int TOOL_CANVAS = 0;
    private static final int TOOL_COLOR = 1;
    private static final int TOOL_WIDTH = 2;
    private static final int TOOL_ACCEL = 3;
    private static final int TOOL_CLEAR = 4;
    private static final int TOOL_COUNT = 5;

    private static final String PREF_UI = "board_ui";
    /** 旧版网格开关布尔值，仅用于迁移到画布选择。 */
    private static final String PREF_GRID = "grid_visible";
    private static final String PREF_CANVAS = "canvas_style";
    private static final String PREF_INK = "ink_color";
    private static final String PREF_WIDTH_DP = "stroke_width_dp";
    private static final String PREF_HW_ACCEL = "hw_accel";
    /** 旧版轨迹预测开关/档位，仅用于迁移到新的预测强度设置。 */
    private static final String PREF_PREDICT = "trajectory_predict";
    private static final String PREF_PREDICT_LEVEL = "predict_level";
    private static final String PREF_PREDICT_STRENGTH = "predict_strength";
    private static final String PREF_PREDICT_MARK = "predict_color_mark";

    /** 轨迹预测强度档位：关闭 / 弱 60ms / 中 100ms / 强 200ms（0 表示不预测）。 */
    private static final String[] PREDICT_STRENGTH_LABELS = {"关闭", "弱", "中", "强"};
    private static final int[] PREDICT_STRENGTH_MS = {0, 60, 100, 200};

    /** 加速配置页的选项行：硬件加速、预测强度、预测轨迹标识、返回。 */
    private static final int CONFIG_ROW_HW = 0;
    private static final int CONFIG_ROW_STRENGTH = 1;
    private static final int CONFIG_ROW_MARK = 2;
    private static final int CONFIG_ROW_BACK = 3;

    /** 颜色下拉：名称与色值一一对应。 */
    private static final String[] COLOR_LABELS = {"白", "黑", "红", "蓝"};
    private static final int[] COLOR_VALUES = {
            0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFF1E88E5
    };

    /** 粗细下拉：实际笔宽（dp）与下拉项圆点直径（dp）。 */
    private static final String[] WIDTH_LABELS = {"细", "中", "粗"};
    private static final int[] WIDTH_DP = {2, 3, 6};
    private static final int[] WIDTH_DOT_DP = {6, 10, 16};

    private DrawView drawView;
    /** 左上角统一的“返回”按钮（与其它页面同位置同样式）。 */
    private BackButtonView backButton;
    private final BackButton backTouch = new BackButton();
    private TextView hud;
    private TextView titleView;
    private LinearLayout toolbar;
    private final Button[] toolButtons = new Button[TOOL_COUNT];
    /** 根布局正在消费一次鼠标手势（按在画布上，子 View 未接手）。 */
    private boolean mouseGesture;
    private CanvasStyle canvasStyle = CanvasStyle.GRID;
    private int inkColor = 0xFFFFFFFF;
    private int strokeWidthDp = 3;
    /** 加速设置：硬件加速（默认开）、预测强度档位（0 关闭 / 1 弱 / 2 中 / 3 强）、预测轨迹标识（默认开）。 */
    private boolean hwAccelEnabled = true;
    private int predictStrength = 0;
    private boolean predictColorMark = true;
    private HidInputReader reader;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** 当前展开的下拉列表对应 TOOL_*，-1 表示未展开。 */
    private int dropdownTool = -1;
    private PopupWindow dropdown;
    private final ArrayList<View> dropdownRows = new ArrayList<>();
    private int dropdownHighlight;

    /** 加速配置页：覆盖全屏的遮罩 + 居中面板；configRowChips 为面板内可选项分组。 */
    private FrameLayout rootLayout;
    private View configOverlay;
    private final ArrayList<ArrayList<Button>> configRowChips = new ArrayList<>();
    private Button configBackButton;
    private int configRowIndex;
    private int configColIndex;

    private long lastFrameCount;
    private long lastStatsTime;
    private int fps;
    private boolean hudVisible = true;

    private int selfTestTick;
    private int selfTestTotal;
    private int selfTestIntervalMs;
    private long selfTestStart;
    private String selfTestSourceA = "selftest";
    private String selfTestSourceB = "selftest-2";

    /** 工具栏是否处于选中状态；默认不选中，画板模式下 OK 直接清屏。 */
    private boolean toolbarSelected = false;
    /** 当前高亮的工具项，对应 TOOL_*。 */
    private int toolIndex = TOOL_CLEAR;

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
                updateHud();
            }
            handler.postDelayed(this, 250);
        }
    };

    private final Runnable selfTestRunnable = new Runnable() {
        @Override
        public void run() {
            if (reader == null) {
                return;
            }
            if (selfTestTick >= selfTestTotal) {
                float t = (SystemClock.elapsedRealtime() - selfTestStart) / 1000f;
                int[] p1 = demoPoint1(t);
                int[] p2 = demoPoint2(t);
                reader.injectRaw(selfTestSourceA, DevicePrefs.Mode.LIDAR,
                        buildSingleReport(0, 1, p1[0], p1[1], 0));
                reader.injectRaw(selfTestSourceB, DevicePrefs.Mode.LIDAR,
                        buildSingleReport(0, 2, p2[0], p2[1], 0));
                Log.i(TAG, "self-test finished");
                return;
            }
            float t = (SystemClock.elapsedRealtime() - selfTestStart) / 1000f;
            int[] p1 = demoPoint1(t);
            int[] p2 = demoPoint2(t);
            // 两个独立合成来源同时画，验证多来源触点互不串线
            reader.injectRaw(selfTestSourceA, DevicePrefs.Mode.LIDAR,
                    buildSingleReport(1, 1, p1[0], p1[1], 1));
            reader.injectRaw(selfTestSourceB, DevicePrefs.Mode.LIDAR,
                    buildSingleReport(1, 2, p2[0], p2[1], 1));
            selfTestTick++;
            handler.postDelayed(this, selfTestIntervalMs);
        }
    };

    private static int[] demoPoint1(float t) {
        int x = (int) (8192 + 5000 * Math.sin(t * 2.0));
        int y = (int) (8192 + 4000 * Math.sin(t * 3.1));
        return new int[]{clampRaw(x), clampRaw(y)};
    }

    private static int[] demoPoint2(float t) {
        int x = (int) (8192 - 5000 * Math.sin(t * 2.0));
        int y = (int) (8192 - 4000 * Math.sin(t * 3.1));
        return new int[]{clampRaw(x), clampRaw(y)};
    }

    private static int clampRaw(int v) {
        return Math.max(0, Math.min(16384, v));
    }

    /** 11 字节单触点雷达报文：[state<<6|id, X lo, X hi, Y lo, Y hi, 填充…, count]。 */
    private static byte[] buildSingleReport(int state, int id, int x, int y, int count) {
        byte[] r = new byte[11];
        r[0] = (byte) (((state & 1) << 6) | (id & 0x3F));
        r[1] = (byte) (x & 0xFF);
        r[2] = (byte) ((x >> 8) & 0xFF);
        r[3] = (byte) (y & 0xFF);
        r[4] = (byte) ((y >> 8) & 0xFF);
        r[10] = (byte) count;
        return r;
    }

    private final BroadcastReceiver debugReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (actionDebugHex.equals(action)) {
                byte[] data = parseHex(intent.getStringExtra("hex"));
                String source = intent.getStringExtra("source");
                String modeName = intent.getStringExtra("mode");
                DevicePrefs.Mode mode = null;
                if (modeName != null && !modeName.trim().isEmpty()) {
                    mode = DevicePrefs.Mode.fromDebugName(modeName);
                    if (mode == null) {
                        Log.w(TAG, "DEBUG_HEX bad mode " + modeName);
                        return;
                    }
                }
                if (data != null && data.length >= 3) {
                    Log.i(TAG, "DEBUG_HEX inject len=" + data.length
                            + " source=" + source + " mode=" + mode);
                    if (reader != null) {
                        reader.injectRaw(source, mode, data);
                    }
                } else {
                    Log.w(TAG, "DEBUG_HEX bad hex");
                }
            } else if (actionDebugSelftest.equals(action)) {
                int seconds = Math.max(1, Math.min(intent.getIntExtra("seconds", 6), 120));
                int rate = Math.max(1, Math.min(intent.getIntExtra("fps", 50), 200));
                String sourceA = intent.getStringExtra("source");
                if (sourceA == null || sourceA.trim().isEmpty()) {
                    sourceA = "selftest";
                }
                String sourceB = intent.getStringExtra("source2");
                if (sourceB == null || sourceB.trim().isEmpty()) {
                    sourceB = sourceA + "-2";
                }
                startSelfTest(seconds, rate, sourceA, sourceB);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        actionDebugHex = getPackageName() + ".DEBUG_HEX";
        actionDebugSelftest = getPackageName() + ".DEBUG_SELFTEST";
        showBack = getResources().getBoolean(R.bool.board_show_back);
        loadUiPrefs();

        int pad = dp(16);
        // 根布局旁听鼠标 hover/拖动坐标，仅用于同步画板十字光标位置，
        // 事件照常分发，画线与按钮点击逻辑不变
        FrameLayout root = new FrameLayout(this) {
            @Override
            public boolean dispatchGenericMotionEvent(MotionEvent ev) {
                trackSystemPointer(ev);
                return super.dispatchGenericMotionEvent(ev);
            }

            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                trackSystemPointer(ev);
                boolean handled = super.dispatchTouchEvent(ev);
                if (handled) {
                    mouseGesture = false;
                    return true;
                }
                // 鼠标按在画布上时没有子 View 消费 DOWN，系统会丢掉后续 MOVE，
                // 这里自己消费整个手势，让按住拖动期间仍能拿到系统箭头坐标。
                if (!isMousePointer(ev)) {
                    mouseGesture = false;
                    return false;
                }
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    mouseGesture = true;
                }
                if (mouseGesture) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        mouseGesture = false;
                    }
                    return true;
                }
                return false;
            }
        };
        root.setBackgroundColor(Color.BLACK);
        rootLayout = root;

        drawView = new DrawView(this);
        drawView.setId(View.generateViewId());
        root.addView(drawView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // 屏幕底部单行状态：设备 + 实时帧率
        hud = new TextView(this);
        hud.setTextColor(0xFFE0E0E0);
        hud.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hud.setBackgroundColor(0x88000000);
        hud.setPadding(dp(12), dp(4), dp(12), dp(4));
        hud.setSingleLine(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        lp.setMargins(dp(16), 0, dp(16), dp(12));
        root.addView(hud, lp);

        // 顶部居中只显示标题，颜色随画布明暗自适应
        titleView = new TextView(this);
        titleView.setText(R.string.board_title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleView.setLetterSpacing(0.04f);
        titleView.setClickable(false);
        titleView.setFocusable(false);
        updateTitleColor();
        TextView title = titleView;
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.setMargins(dp(16), dp(18), dp(16), dp(16));
        root.addView(title, tp);

        // 左上角统一返回按钮（独立画板无上级页面时由 board_show_back 关闭）
        if (showBack) {
            backButton = new BackButtonView(this, new Runnable() {
                @Override
                public void run() {
                    exitBoard();
                }
            });
            root.addView(backButton, BackButton.layoutParams(this));
        }

        // 右上角工具：画布/颜色/粗细三个下拉列表 + 清屏，遥控器与鼠标（含电视原生指针）均可操作
        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setFocusable(false);

        toolButtons[TOOL_CANVAS] = makeToolButton("");
        toolButtons[TOOL_CANVAS].setOnClickListener(v -> onToolClicked(TOOL_CANVAS));
        toolbar.addView(toolButtons[TOOL_CANVAS], toolLp());

        toolButtons[TOOL_COLOR] = makeToolButton("");
        toolButtons[TOOL_COLOR].setOnClickListener(v -> onToolClicked(TOOL_COLOR));
        toolbar.addView(toolButtons[TOOL_COLOR], toolLp());

        toolButtons[TOOL_WIDTH] = makeToolButton("");
        toolButtons[TOOL_WIDTH].setOnClickListener(v -> onToolClicked(TOOL_WIDTH));
        toolbar.addView(toolButtons[TOOL_WIDTH], toolLp());

        toolButtons[TOOL_ACCEL] = makeToolButton("");
        toolButtons[TOOL_ACCEL].setOnClickListener(v -> onToolClicked(TOOL_ACCEL));
        toolbar.addView(toolButtons[TOOL_ACCEL], toolLp());

        toolButtons[TOOL_CLEAR] = makeToolButton("清屏");
        toolButtons[TOOL_CLEAR].setOnClickListener(v -> onToolClicked(TOOL_CLEAR));
        LinearLayout.LayoutParams clearLp = toolLp();
        clearLp.rightMargin = 0;
        toolbar.addView(toolButtons[TOOL_CLEAR], clearLp);

        updateToolButtonLabels();

        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        bp.setMargins(dp(16), dp(20), dp(24), dp(16));
        root.addView(toolbar, bp);

        setContentView(root);

        drawView.setCanvasStyle(canvasStyle);
        drawView.setInkColor(inkColor);
        drawView.setStrokeWidthPx(Math.max(2, dp(strokeWidthDp)));
        drawView.setHwAccelEnabled(hwAccelEnabled);
        applyPredictSettings();
        updateToolbarTheme();
        updateToolbarVisual();

        registerDebugReceiver();
        handler.post(statsTick);
        updateHud();
    }

    private Button makeToolButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Color.WHITE);
        b.setBackgroundResource(R.drawable.entry_bg_normal);
        b.setPadding(dp(18), dp(8), dp(18), dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        // 高亮由 Activity 自行管理，避免电视焦点搜索抢键；点击仍由鼠标/触摸正常触发
        b.setFocusable(false);
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams toolLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        return lp;
    }

    private void onToolClicked(int tool) {
        toolbarSelected = true;
        toolIndex = tool;
        updateToolbarVisual();
        activateTool(tool);
    }

    private void activateTool(int tool) {
        if (configOverlay != null) {
            // 配置页打开时由配置页接管交互，不响应工具栏
            return;
        }
        if (dropdown != null) {
            // 触摸模态开启时，列表外点击不会再触发按钮；如果 Activity 仍收到点击就只关闭下拉
            dismissDropdown();
            return;
        }
        if (tool == TOOL_CLEAR) {
            if (drawView != null) {
                drawView.clearBoard();
            }
        } else if (tool == TOOL_ACCEL) {
            showConfigPage();
        } else {
            showDropdown(tool);
        }
    }

    /** 退出画板，返回上一层（主页）。 */
    private void exitBoard() {
        dismissDropdown();
        hideConfigPage();
        finish();
    }

    // ---- 画布 / 颜色 / 粗细 的下拉列表 ----

    private void showDropdown(int tool) {
        // 重新打开另一个下拉时直接关掉旧的；旧窗口已 dismiss 过期，不能触发全局重置
        if (dropdown != null) {
            dropdown.dismiss();
            dropdown = null;
        }
        dropdownTool = tool;
        dropdownRows.clear();

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0242428);
        bg.setStroke(dp(1), 0x66FFFFFF);
        bg.setCornerRadius(dp(8));
        list.setBackground(bg);
        list.setPadding(dp(4), dp(4), dp(4), dp(4));

        if (tool == TOOL_CANVAS) {
            CanvasStyle[] styles = CanvasStyle.values();
            dropdownHighlight = selectedCanvasIndex();
            for (int i = 0; i < styles.length; i++) {
                final int idx = i;
                LinearLayout row = makeDropdownRow(styles[i].label, null);
                row.setOnClickListener(v -> selectCanvas(idx));
                list.addView(row);
                dropdownRows.add(row);
            }
        } else if (tool == TOOL_COLOR) {
            dropdownHighlight = selectedColorIndex();
            for (int i = 0; i < COLOR_LABELS.length; i++) {
                final int idx = i;
                LinearLayout row = makeDropdownRow(COLOR_LABELS[i], colorDot(COLOR_VALUES[i]));
                row.setOnClickListener(v -> selectColor(idx));
                list.addView(row);
                dropdownRows.add(row);
            }
        } else if (tool == TOOL_WIDTH) {
            dropdownHighlight = selectedWidthIndex();
            for (int i = 0; i < WIDTH_LABELS.length; i++) {
                final int idx = i;
                LinearLayout row = makeDropdownRow(WIDTH_LABELS[i], widthDot(i));
                row.setOnClickListener(v -> selectWidth(idx));
                list.addView(row);
                dropdownRows.add(row);
            }
        }
        // 下拉窗口宽度跟随内容，并按工具设置最小宽度，避免文案被截断
        if (tool == TOOL_COLOR) {
            list.setMinimumWidth(dp(190));
        } else {
            list.setMinimumWidth(dp(150));
        }
        if (dropdownRows.isEmpty()) {
            dropdownTool = -1;
            return;
        }

        final PopupWindow pw = new PopupWindow(list,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, false);
        pw.setBackgroundDrawable(null);
        // 非 focusable：遥控器方向键继续由 Activity 处理
        pw.setContentView(list);
        // 触摸模态：列表外点击只关闭下拉，不再传给画布/按钮；电视原生指针也收不到触点，
        // 避免点下拉项时被当成画笔在画布上画线
        pw.setTouchable(true);
        pw.setFocusable(false);
        pw.showAsDropDown(toolButtons[tool], 0, dp(6));
        if (Build.VERSION.SDK_INT >= 29) {
            ViewTreeObserver vt = list.getViewTreeObserver();
            vt.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    list.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                    pw.setTouchModal(true);
                }
            });
        } else {
            pw.setTouchModal(true);
        }
        pw.setOnDismissListener(() -> {
            // 只处理当前窗口的关闭事件，避免旧窗口异步回调覆盖新窗口状态
            if (dropdown == pw) {
                onDropdownDismissed();
            }
        });
        dropdown = pw;
        updateDropdownHighlight();
        updateToolbarVisual();
        Log.i(TAG, "dropdown open tool=" + tool);
    }

    /** 下拉列表的一行：可选的颜色块/圆点 + 文字；整行可点击，背景由 Activity 高亮。 */
    private LinearLayout makeDropdownRow(String label, View accessory) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(20), dp(10));
        row.setBackgroundResource(R.drawable.entry_bg_normal);
        fillDropdownRow(row, label, accessory);
        row.setClickable(true);
        return row;
    }

    /** 重建下拉行内容（圆点 + 文案），用于档位切换后原地刷新该行。 */
    private void fillDropdownRow(LinearLayout row, String label, View accessory) {
        row.removeAllViews();
        if (accessory != null) {
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(20), dp(20));
            ap.rightMargin = dp(10);
            row.addView(accessory, ap);
        }
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(Color.WHITE);
        row.addView(text);
    }

    private void updateDropdownHighlight() {
        for (int i = 0; i < dropdownRows.size(); i++) {
            View row = dropdownRows.get(i);
            row.setBackgroundResource(i == dropdownHighlight
                    ? R.drawable.entry_bg_selected
                    : R.drawable.entry_bg_normal);
        }
    }

    private View colorDot(int color) {
        View dot = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        shape.setStroke(dp(1), 0x88FFFFFF);
        dot.setBackground(shape);
        return dot;
    }

    private View widthDot(int index) {
        int size = dp(WIDTH_DOT_DP[index]);
        FrameLayout wrap = new FrameLayout(this);
        View dot = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(Color.WHITE);
        dot.setBackground(shape);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.CENTER);
        wrap.addView(dot, lp);
        return wrap;
    }

    // ---- 加速配置页：硬件加速 / 轨迹预测强度 / 预测轨迹标识 / 返回 ----

    private void showConfigPage() {
        if (configOverlay != null || rootLayout == null) {
            return;
        }
        if (dropdown != null) {
            dismissDropdown();
        }

        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x99000000);
        overlay.setClickable(true);
        // 点面板外区域关闭配置页，同时吞掉触摸避免落到画布/工具栏上
        overlay.setOnClickListener(v -> hideConfigPage());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0242428);
        bg.setStroke(dp(1), 0x66FFFFFF);
        bg.setCornerRadius(dp(12));
        panel.setBackground(bg);
        panel.setPadding(dp(28), dp(24), dp(28), dp(24));
        // 吃掉面板空白处的点击，避免误触遮罩关闭
        panel.setClickable(true);
        panel.setFocusable(false);

        TextView title = new TextView(this);
        title.setText("加速配置");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(16));
        panel.addView(title);

        configRowChips.clear();

        // 硬件加速：关 / 开
        LinearLayout hwRow = makeConfigRow("硬件加速");
        ArrayList<Button> hwChips = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final boolean on = i == 1;
            Button chip = makeConfigChip(on ? "开" : "关");
            chip.setOnClickListener(v -> setHwAccelFromConfig(on));
            hwChips.add(chip);
            hwRow.addView(chip, configChipLp());
        }
        panel.addView(hwRow);
        configRowChips.add(hwChips);

        View divider = new View(this);
        divider.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(14);
        dlp.bottomMargin = dp(10);
        panel.addView(divider, dlp);

        TextView section = new TextView(this);
        section.setText("轨迹预测");
        section.setTextColor(0xFF9FB0C0);
        section.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        section.setPadding(0, dp(4), 0, dp(4));
        panel.addView(section);

        // 预测强度：关闭 / 弱 / 中 / 强
        LinearLayout strengthRow = makeConfigRow("预测强度");
        ArrayList<Button> strengthChips = new ArrayList<>();
        for (int i = 0; i < PREDICT_STRENGTH_LABELS.length; i++) {
            final int idx = i;
            Button chip = makeConfigChip(PREDICT_STRENGTH_LABELS[i]);
            chip.setOnClickListener(v -> setPredictStrengthFromConfig(idx));
            strengthChips.add(chip);
            strengthRow.addView(chip, configChipLp());
        }
        panel.addView(strengthRow);
        configRowChips.add(strengthChips);

        // 预测轨迹标识：关 / 开
        LinearLayout markRow = makeConfigRow("预测轨迹标识");
        ArrayList<Button> markChips = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            final boolean on = i == 1;
            Button chip = makeConfigChip(on ? "开" : "关");
            chip.setOnClickListener(v -> setPredictColorMarkFromConfig(on));
            markChips.add(chip);
            markRow.addView(chip, configChipLp());
        }
        panel.addView(markRow);
        configRowChips.add(markChips);

        TextView hint = new TextView(this);
        hint.setText("开：预测部分用黄色标识；关：跟随画板当前墨色");
        hint.setTextColor(0xFF9FB0C0);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setPadding(dp(150) + dp(10), dp(4), 0, dp(4));
        panel.addView(hint);

        View divider2 = new View(this);
        divider2.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams dlp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp2.topMargin = dp(18);
        dlp2.bottomMargin = dp(16);
        panel.addView(divider2, dlp2);

        configBackButton = makeConfigChip("返回");
        configBackButton.setOnClickListener(v -> hideConfigPage());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        panel.addView(configBackButton, blp);
        ArrayList<Button> backRow = new ArrayList<>();
        backRow.add(configBackButton);
        configRowChips.add(backRow);

        // 面板固定宽度；内部有 MATCH_PARENT 的分隔线，用 WRAP_CONTENT 会被撑满全屏
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                dp(680),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        overlay.addView(panel, plp);

        configRowIndex = CONFIG_ROW_HW;
        configColIndex = hwAccelEnabled ? 1 : 0;
        configOverlay = overlay;
        rootLayout.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        updateConfigVisuals();
        Log.i(TAG, "config page open");
    }

    private void hideConfigPage() {
        if (configOverlay == null) {
            return;
        }
        if (rootLayout != null) {
            rootLayout.removeView(configOverlay);
        }
        configOverlay = null;
        configRowChips.clear();
        configBackButton = null;
        saveUiPrefs();
        updateToolButtonLabels();
        updateToolbarVisual();
        Log.i(TAG, "config page close");
    }

    private LinearLayout makeConfigRow(String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        row.addView(t, new LinearLayout.LayoutParams(
                dp(150), LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private Button makeConfigChip(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Color.WHITE);
        b.setPadding(dp(18), dp(8), dp(18), dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        // 遥控器高亮由配置页统一管理，避免电视焦点搜索抢键
        b.setFocusable(false);
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams configChipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        return lp;
    }

    /** 刷新配置页各选项：蓝底为当前生效值，白框为遥控器当前高亮项。 */
    private void updateConfigVisuals() {
        int[] selected = {
                hwAccelEnabled ? 1 : 0,
                predictStrength,
                predictColorMark ? 1 : 0,
                0
        };
        for (int r = 0; r < configRowChips.size(); r++) {
            ArrayList<Button> chips = configRowChips.get(r);
            for (int c = 0; c < chips.size(); c++) {
                boolean isSelected = r != CONFIG_ROW_BACK && c == selected[r];
                boolean highlighted = r == configRowIndex && c == configColIndex;
                applyConfigChipBg(chips.get(c), isSelected, highlighted);
            }
        }
    }

    private void applyConfigChipBg(Button chip, boolean selected, boolean highlighted) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        if (selected) {
            bg.setColor(0xFF1E88E5);
        } else if (highlighted) {
            bg.setColor(0x55FFFFFF);
        } else {
            bg.setColor(0x33FFFFFF);
        }
        if (highlighted) {
            bg.setStroke(dp(2), Color.WHITE);
        }
        chip.setBackground(bg);
        chip.setTextColor(selected || highlighted ? Color.WHITE : 0xFFE0E0E0);
    }

    private void moveConfigHighlight(int keyCode) {
        if (configRowChips.isEmpty()) {
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            configRowIndex = Math.max(0, configRowIndex - 1);
            configColIndex = Math.min(configColIndex, configRowChips.get(configRowIndex).size() - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            configRowIndex = Math.min(configRowChips.size() - 1, configRowIndex + 1);
            configColIndex = Math.min(configColIndex, configRowChips.get(configRowIndex).size() - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            configColIndex = Math.max(0, configColIndex - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            configColIndex = Math.min(configRowChips.get(configRowIndex).size() - 1,
                    configColIndex + 1);
        }
        updateConfigVisuals();
    }

    /** 遥控器 OK：应用当前高亮的选项；高亮“返回”时关闭配置页。 */
    private void activateConfigHighlight() {
        if (configRowIndex == CONFIG_ROW_BACK) {
            hideConfigPage();
            return;
        }
        if (configRowIndex == CONFIG_ROW_HW) {
            setHwAccelFromConfig(configColIndex == 1);
        } else if (configRowIndex == CONFIG_ROW_STRENGTH) {
            setPredictStrengthFromConfig(configColIndex);
        } else if (configRowIndex == CONFIG_ROW_MARK) {
            setPredictColorMarkFromConfig(configColIndex == 1);
        }
        updateConfigVisuals();
    }

    private void setHwAccelFromConfig(boolean enabled) {
        if (hwAccelEnabled != enabled) {
            hwAccelEnabled = enabled;
            if (drawView != null) {
                drawView.setHwAccelEnabled(hwAccelEnabled);
            }
            saveUiPrefs();
            updateToolButtonLabels();
        }
        updateConfigVisuals();
    }

    private void setPredictStrengthFromConfig(int strength) {
        strength = Math.max(0, Math.min(PREDICT_STRENGTH_LABELS.length - 1, strength));
        if (predictStrength != strength) {
            predictStrength = strength;
            applyPredictSettings();
            saveUiPrefs();
            updateToolButtonLabels();
            Log.i(TAG, "predict strength " + PREDICT_STRENGTH_LABELS[predictStrength]
                    + (predictStrength > 0 ? " " + PREDICT_STRENGTH_MS[predictStrength] + "ms" : ""));
        }
        updateConfigVisuals();
    }

    private void setPredictColorMarkFromConfig(boolean mark) {
        if (predictColorMark != mark) {
            predictColorMark = mark;
            applyPredictSettings();
            saveUiPrefs();
            Log.i(TAG, "predict color mark " + (predictColorMark ? "on" : "off"));
        }
        updateConfigVisuals();
    }

    /** 把界面上的加速设置同步给画板：强度 0 关闭预测，其余档位开启并下发外推时长。 */
    private void applyPredictSettings() {
        if (drawView == null) {
            return;
        }
        boolean enabled = predictStrength > 0;
        drawView.setPredictEnabled(enabled);
        if (enabled) {
            drawView.setPredictHorizonMs(PREDICT_STRENGTH_MS[predictStrength]);
        }
        drawView.setPredictColorMark(predictColorMark);
    }

    private String accelSummary() {
        boolean predictEnabled = predictStrength > 0;
        if (hwAccelEnabled && predictEnabled) {
            return "硬件+预测";
        }
        if (hwAccelEnabled) {
            return "硬件加速";
        }
        if (predictEnabled) {
            return "轨迹预测";
        }
        return "关闭";
    }

    private void selectCanvas(int index) {
        canvasStyle = CanvasStyle.values()[index];
        if (drawView != null) {
            // 切换画布视为换一张纸：清空全部笔画
            drawView.setCanvasStyle(canvasStyle);
        }
        saveUiPrefs();
        dismissDropdown();
        updateToolButtonLabels();
        updateToolbarTheme();
        Log.i(TAG, "canvas selected " + canvasStyle.key);
    }

    private void selectColor(int index) {
        inkColor = COLOR_VALUES[index];
        if (drawView != null) {
            drawView.setInkColor(inkColor);
        }
        saveUiPrefs();
        dismissDropdown();
        updateToolButtonLabels();
        Log.i(TAG, "ink color selected #" + Integer.toHexString(inkColor));
    }

    private void selectWidth(int index) {
        strokeWidthDp = WIDTH_DP[index];
        if (drawView != null) {
            drawView.setStrokeWidthPx(Math.max(2, dp(strokeWidthDp)));
        }
        saveUiPrefs();
        dismissDropdown();
        updateToolButtonLabels();
        Log.i(TAG, "stroke width selected " + strokeWidthDp + "dp");
    }

    private void dismissDropdown() {
        PopupWindow p = dropdown;
        dropdown = null;
        dropdownTool = -1;
        dropdownRows.clear();
        if (p != null) {
            // 先清空状态再 dismiss，onDismiss 回调不会再触发全局重置
            p.setOnDismissListener(null);
            p.dismiss();
        }
        updateToolbarVisual();
    }

    private void onDropdownDismissed() {
        // 窗口外部点击/系统收起时才走到这里（dismissDropdown 会先解绑监听）
        dropdown = null;
        dropdownTool = -1;
        dropdownRows.clear();
        updateToolbarVisual();
    }

    private int selectedCanvasIndex() {
        CanvasStyle[] styles = CanvasStyle.values();
        for (int i = 0; i < styles.length; i++) {
            if (styles[i] == canvasStyle) {
                return i;
            }
        }
        return 0;
    }

    private int selectedColorIndex() {
        for (int i = 0; i < COLOR_VALUES.length; i++) {
            if (COLOR_VALUES[i] == inkColor) {
                return i;
            }
        }
        return 0;
    }

    private int selectedWidthIndex() {
        for (int i = 0; i < WIDTH_DP.length; i++) {
            if (WIDTH_DP[i] == strokeWidthDp) {
                return i;
            }
        }
        return 1;
    }

    private void updateToolButtonLabels() {
        if (toolButtons[TOOL_CANVAS] != null) {
            toolButtons[TOOL_CANVAS].setText("画布: " + canvasStyle.label + " ▾");
        }
        if (toolButtons[TOOL_COLOR] != null) {
            toolButtons[TOOL_COLOR].setText("颜色: " + colorLabel() + " ▾");
        }
        if (toolButtons[TOOL_WIDTH] != null) {
            toolButtons[TOOL_WIDTH].setText("粗细: " + WIDTH_LABELS[selectedWidthIndex()] + " ▾");
        }
        if (toolButtons[TOOL_ACCEL] != null) {
            toolButtons[TOOL_ACCEL].setText("加速: " + accelSummary());
        }
    }

    private String colorLabel() {
        return COLOR_LABELS[selectedColorIndex()];
    }

    private void loadUiPrefs() {
        SharedPreferences sp = getSharedPreferences(PREF_UI, MODE_PRIVATE);
        canvasStyle = CanvasStyle.fromKey(sp.getString(PREF_CANVAS, null));
        // 旧版只有网格开关：关 → 黑板，开 → 网格
        if (!sp.contains(PREF_CANVAS) && sp.contains(PREF_GRID)) {
            canvasStyle = sp.getBoolean(PREF_GRID, true)
                    ? CanvasStyle.GRID : CanvasStyle.BLACKBOARD;
        }
        inkColor = sp.getInt(PREF_INK, 0xFFFFFFFF);
        strokeWidthDp = sp.getInt(PREF_WIDTH_DP, 3);
        hwAccelEnabled = sp.getBoolean(PREF_HW_ACCEL, true);
        // 预测强度：优先读新键；旧版只有开关 + 三档强度，按旧值迁移（开 → 档位+1，关 → 0）
        if (sp.contains(PREF_PREDICT_STRENGTH)) {
            predictStrength = Math.max(0, Math.min(PREDICT_STRENGTH_LABELS.length - 1,
                    sp.getInt(PREF_PREDICT_STRENGTH, 0)));
        } else if (sp.getBoolean(PREF_PREDICT, false)) {
            int oldLevel = Math.max(0, Math.min(2, sp.getInt(PREF_PREDICT_LEVEL, 0)));
            predictStrength = oldLevel + 1;
        } else {
            predictStrength = 0;
        }
        predictColorMark = sp.getBoolean(PREF_PREDICT_MARK, true);
    }

    private void saveUiPrefs() {
        getSharedPreferences(PREF_UI, MODE_PRIVATE).edit()
                .putString(PREF_CANVAS, canvasStyle.key)
                .putInt(PREF_INK, inkColor)
                .putInt(PREF_WIDTH_DP, strokeWidthDp)
                .putBoolean(PREF_HW_ACCEL, hwAccelEnabled)
                .putInt(PREF_PREDICT_STRENGTH, predictStrength)
                .putBoolean(PREF_PREDICT_MARK, predictColorMark)
                // 兼容旧版读取：同步写回旧的开关/档位键
                .putBoolean(PREF_PREDICT, predictStrength > 0)
                .putInt(PREF_PREDICT_LEVEL, Math.max(0, predictStrength - 1))
                .apply();
    }

    private void updateToolbarVisual() {
        for (int i = 0; i < toolButtons.length; i++) {
            Button b = toolButtons[i];
            if (b == null) {
                continue;
            }
            int bg = toolbarSelected && toolIndex == i
                    ? R.drawable.entry_bg_selected : R.drawable.entry_bg_normal;
            b.setBackgroundResource(bg);
        }
        updateToolbarColors();
        updateHud();
    }

    /** 白板上工具/标题用深色，黑板上用浅色，避免看不清。 */
    private void updateToolbarTheme() {
        updateTitleColor();
        updateToolbarColors();
    }

    private boolean lightCanvas() {
        return canvasStyle.backgroundColor() == 0xFFFFFFFF;
    }

    private void updateTitleColor() {
        if (titleView == null) {
            return;
        }
        if (lightCanvas()) {
            titleView.setTextColor(0xB3000000);
            titleView.setShadowLayer(0, 0, 0, 0);
        } else {
            titleView.setTextColor(0xCCFFFFFF);
            titleView.setShadowLayer(dp(4), 0, dp(1), 0x99000000);
        }
    }

    private void updateToolbarColors() {
        if (backButton != null) {
            backButton.setDarkInk(lightCanvas());
        }
        int textColor = lightCanvas() ? 0xFF222222 : Color.WHITE;
        int normalBg = lightCanvas() ? 0x22000000 : 0x33FFFFFF;
        for (int i = 0; i < toolButtons.length; i++) {
            Button b = toolButtons[i];
            if (b == null) {
                continue;
            }
            b.setTextColor(toolbarSelected && toolIndex == i ? Color.WHITE : textColor);
            if (lightCanvas() && !(toolbarSelected && toolIndex == i)) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(normalBg);
                bg.setCornerRadius(dp(8));
                b.setBackground(bg);
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 不再提供设备选择：始终自动读取所有可直读 HID
        if (!(reader instanceof HidrawAutoReader)) {
            if (reader != null) {
                reader.stop();
            }
            reader = new HidrawAutoReader(this);
            lastStatsTime = 0;
            lastFrameCount = 0;
            fps = 0;
        }
        reader.start();
        updateHud();
    }

    @Override
    protected void onStop() {
        if (dropdown != null) {
            dropdown.dismiss();
            dropdown = null;
        }
        hideConfigPage();
        if (reader != null) {
            reader.stop();
        }
        backTouch.reset();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (dropdown != null) {
            dropdown.dismiss();
            dropdown = null;
        }
        hideConfigPage();
        if (reader != null) {
            reader.stop();
            reader = null;
        }
        try {
            unregisterReceiver(debugReceiver);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        updateToolbarVisual();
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
        Log.d(TAG, "keyDown " + KeyEvent.keyCodeToString(keyCode)
                + " toolbarSelected=" + toolbarSelected + " tool=" + toolIndex
                + " dropdown=" + dropdownTool + " config=" + (configOverlay != null));
        // 配置页打开时独占按键：方向键移动高亮、OK 应用/返回、BACK 关闭
        if (configOverlay != null) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                    || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    || keyCode == KeyEvent.KEYCODE_DPAD_UP
                    || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getRepeatCount() == 0) {
                    moveConfigHighlight(keyCode);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.getRepeatCount() == 0) {
                    activateConfigHighlight();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                hideConfigPage();
                return true;
            }
            return true;
        }
        // 所有方向键都在 Activity 内消费，避免电视焦点搜索抢键：
        // 画板模式 ↑/→ 进入工具栏（默认“清屏”），↓/← 回到画板，OK 直接清屏
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            // 下拉列表展开时，上下移动高亮，返回键/左键收起
            if (dropdownTool >= 0) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    dropdownHighlight = Math.max(0, dropdownHighlight - 1);
                    updateDropdownHighlight();
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    dropdownHighlight = Math.min(dropdownRows.size() - 1,
                            dropdownHighlight + 1);
                    updateDropdownHighlight();
                } else {
                    dismissDropdown();
                }
                return true;
            }
            if (!toolbarSelected) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    toolbarSelected = true;
                    updateToolbarVisual();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                toolbarSelected = false;
                updateToolbarVisual();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (toolIndex == 0) {
                    toolbarSelected = false;
                } else {
                    toolIndex--;
                }
                updateToolbarVisual();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (toolIndex < TOOL_COUNT - 1) {
                    toolIndex++;
                }
                updateToolbarVisual();
                return true;
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (event.getRepeatCount() > 0) {
                return true;
            }
            if (dropdownTool >= 0) {
                selectDropdownItem(dropdownHighlight);
            } else if (toolbarSelected) {
                activateTool(toolIndex);
            } else if (drawView != null) {
                drawView.clearBoard();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            hudVisible = !hudVisible;
            hud.setVisibility(hudVisible ? View.VISIBLE : View.INVISIBLE);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (dropdownTool >= 0) {
                dismissDropdown();
                return true;
            }
            exitBoard();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 遥控器 OK：按当前下拉列表激活高亮项。 */
    private void selectDropdownItem(int index) {
        if (index < 0 || index >= dropdownRows.size()) {
            dismissDropdown();
            return;
        }
        if (dropdownTool == TOOL_CANVAS) {
            selectCanvas(index);
        } else if (dropdownTool == TOOL_COLOR) {
            selectColor(index);
        } else if (dropdownTool == TOOL_WIDTH) {
            selectWidth(index);
        } else {
            dismissDropdown();
        }
    }

    @Override
    public void onBackPressed() {
        if (configOverlay != null) {
            hideConfigPage();
            return;
        }
        exitBoard();
    }

    /** 只读取鼠标类指针的绝对坐标同步给画板光标；不消费事件，不影响原有交互。 */
    private void trackSystemPointer(MotionEvent ev) {
        if (drawView == null || ev == null) {
            return;
        }
        if (!isMousePointer(ev)) {
            return;
        }
        drawView.updateSystemPointer(ev.getX(), ev.getY());
    }

    private static boolean isMousePointer(MotionEvent ev) {
        if ((ev.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0) {
            return false;
        }
        return ev.getSource() == InputDevice.SOURCE_MOUSE
                || ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE;
    }

    @Override
    public void onTouchPoint(int sourceId, TouchPoint point) {
        if (drawView == null) {
            return;
        }
        if (configOverlay != null) {
            // 配置页打开时屏蔽原始触点，避免在配置页背后的画布上画出笔迹
            return;
        }
        if (showBack) {
            // 左上角返回按钮优先响应，落在按钮上的按压不画到画布上
            int r = backTouch.onTouchPoint(point, drawView.getWidth(), drawView.getHeight());
            if (r == BackButton.PRESSED) {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        exitBoard();
                    }
                });
                return;
            }
            if (r == BackButton.HOLDING) {
                return;
            }
        }
        drawView.addPoint(point);
    }

    @Override
    public void onMouseEvent(int sourceId, int buttons, int dx, int dy) {
        if (drawView != null) {
            drawView.queueMouseEvent(sourceId, buttons, dx, dy);
        }
    }

    @Override
    public void onSourceRemoved(int sourceId) {
        if (drawView != null) {
            drawView.sourceRemoved(sourceId);
        }
    }

    @Override
    public void onStatus(final String status) {
        // 状态不再显示在画布上；读取器自身已写入日志
    }

    private void updateHud() {
        if (hud == null) {
            return;
        }
        String text = String.format(Locale.US, "设备: %s    帧率: %d fps", AUTO_DEVICE_LABEL, fps);
        if (!text.contentEquals(hud.getText())) {
            hud.setText(text);
        }
    }

    private void startSelfTest(int seconds, int rate, String sourceA, String sourceB) {
        selfTestSourceA = sourceA;
        selfTestSourceB = sourceB;
        selfTestIntervalMs = Math.max(5, 1000 / rate);
        selfTestTotal = seconds * 1000 / selfTestIntervalMs;
        selfTestTick = 0;
        selfTestStart = SystemClock.elapsedRealtime();
        handler.removeCallbacks(selfTestRunnable);
        handler.post(selfTestRunnable);
        Log.i(TAG, "self-test start seconds=" + seconds + " rate=" + rate);
    }

    private void registerDebugReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(actionDebugHex);
        filter.addAction(actionDebugSelftest);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(debugReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(debugReceiver, filter);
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static byte[] parseHex(String hex) {
        if (hex == null) {
            return null;
        }
        StringBuilder clean = new StringBuilder(hex.length());
        for (int i = 0; i < hex.length(); i++) {
            char c = hex.charAt(i);
            if (Character.digit(c, 16) >= 0) {
                clean.append(c);
            }
        }
        if (clean.length() == 0 || clean.length() % 2 != 0) {
            return null;
        }
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
