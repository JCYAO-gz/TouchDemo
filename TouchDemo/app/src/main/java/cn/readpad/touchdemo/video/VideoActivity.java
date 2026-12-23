package cn.readpad.touchdemo.video;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.readpad.touchdemo.core.BackButton;
import cn.readpad.touchdemo.core.BackButtonView;
import cn.readpad.touchdemo.core.DebugInject;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 视频控制模块：最简本地播放器（MediaPlayer + SurfaceView），
 * 上方视频区域 + 下方一行操作按钮（快退 / 播放暂停 / 快进 / 音量- / 音量+）。
 * 按钮既可用遥控器焦点操作，也可用雷达 HID 触点直接点按（按住可连发）；
 * 视频区底部进度条支持 HID 触点按住拖动定位（松开后 seek）。
 */
public class VideoActivity extends Activity implements HidInputReader.Callback, SurfaceHolder.Callback {
    private static final String TAG = "TouchDemo";
    private static final int RAW_MAX = 16384;
    private static final int SEEK_STEP_MS = 10000;
    private static final long HOLD_DELAY_MS = 400;
    private static final long HOLD_REPEAT_MS = 350;

    private static final int ACT_REWIND = 1;
    private static final int ACT_PLAY_PAUSE = 2;
    private static final int ACT_FORWARD = 3;
    private static final int ACT_VOL_MINUS = 4;
    private static final int ACT_VOL_PLUS = 5;

    private static final class Ctrl {
        View view;
        TextView label;
        int action;
        boolean held;
        long downAt;
        long lastRepeatAt;
    }

    private LinearLayout root;
    private SurfaceView surfaceView;
    private VideoOverlayView overlay;
    private BackButtonView backButton;
    private final BackButton backTouch = new BackButton();
    private MediaPlayer player;
    private AudioManager audioManager;
    private boolean surfaceReady;
    private boolean prepared;
    private int durationMs;

    private final List<Ctrl> ctrls = new ArrayList<>();
    private final Ctrl[] ctrlByAction = new Ctrl[6];

    private HidInputReader reader;
    private BroadcastReceiver debugReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, Ctrl> activeHolds = new HashMap<>();
    /** 正在拖动进度条的触点 key。 */
    private final Set<Long> seekKeys = new HashSet<>();
    private boolean seeking;
    private int seekTargetMs;

    private long lastFrameCount;
    private long lastStatsTime;
    private long lastHideAt;
    private int fps;

    // ---------------- 生命周期 ----------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        FrameLayout videoArea = new FrameLayout(this);
        videoArea.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        videoArea.addView(surfaceView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        overlay = new VideoOverlayView(this);
        videoArea.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 左上角统一返回按钮（叠在视频与遮罩之上）
        backButton = new BackButtonView(this, new Runnable() {
            @Override
            public void run() {
                finish();
            }
        });
        videoArea.addView(backButton, BackButton.layoutParams(this));

        root.addView(videoArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildControlBar(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        Ctrl play = ctrlByAction[ACT_PLAY_PAUSE];
        if (play != null) {
            play.view.requestFocus();
        }

        reader = new HidrawAutoReader(this);
        DebugInject.setReader(reader);
        debugReceiver = DebugInject.register(this, handler);
        handler.post(tick);
    }

    private LinearLayout buildControlBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setBackgroundColor(0xFF121B24);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));

        addCtrl(bar, "◀◀ 快退 10s", ACT_REWIND);
        addCtrl(bar, "▶ 播放", ACT_PLAY_PAUSE);
        addCtrl(bar, "快进 10s ▶▶", ACT_FORWARD);
        addCtrl(bar, "音量 -", ACT_VOL_MINUS);
        addCtrl(bar, "音量 +", ACT_VOL_PLUS);
        return bar;
    }

    /** 普通尺寸的操作按钮：可获焦（遥控器 OK 触发），不响应系统触摸点击（避免与雷达合成触摸重复触发）。 */
    private Ctrl addCtrl(LinearLayout bar, String text, int action) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(cn.readpad.touchdemo.R.drawable.btn_bg);
        tv.setPadding(dp(20), dp(9), dp(20), dp(9));
        tv.setFocusable(true);
        tv.setClickable(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(7);
        lp.rightMargin = dp(7);
        bar.addView(tv, lp);
        Ctrl c = new Ctrl();
        c.view = tv;
        c.label = tv;
        c.action = action;
        ctrls.add(c);
        ctrlByAction[action] = c;
        return c;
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
    }

    @Override
    protected void onStop() {
        if (reader != null) {
            reader.stop();
        }
        clearHolds();
        backTouch.reset();
        releasePlayer();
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

    // ---------------- Surface 与播放器 ----------------

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        openPlayer();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        releasePlayer();
    }

    /** 优先使用内置 res/raw/demo.mp4；没有则扫描外置存储常见目录里的第一个 mp4。 */
    private Object resolveVideoSource() {
        int resId = getResources().getIdentifier("demo", "raw", getPackageName());
        if (resId != 0) {
            Log.i(TAG, "video source: raw/demo");
            return resId;
        }
        List<String> dirs = new ArrayList<>();
        File ext = getExternalFilesDir(null);
        if (ext != null) {
            dirs.add(ext.getAbsolutePath());
        }
        dirs.add("/sdcard/A_JCYAO");
        dirs.add("/sdcard/Download");
        dirs.add("/sdcard/Movies");
        dirs.add("/sdcard");
        for (String dir : dirs) {
            File[] files = new File(dir).listFiles();
            if (files == null) {
                continue;
            }
            List<File> mp4s = new ArrayList<>();
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase().endsWith(".mp4")) {
                    mp4s.add(f);
                }
            }
            Collections.sort(mp4s);
            if (!mp4s.isEmpty()) {
                // 优先 demo.mp4
                for (File f : mp4s) {
                    if (f.getName().equalsIgnoreCase("demo.mp4")) {
                        Log.i(TAG, "video source: " + f.getAbsolutePath());
                        return f.getAbsolutePath();
                    }
                }
                Log.i(TAG, "video source: " + mp4s.get(0).getAbsolutePath());
                return mp4s.get(0).getAbsolutePath();
            }
        }
        return null;
    }

    private void openPlayer() {
        if (!surfaceReady || player != null) {
            return;
        }
        Object source = resolveVideoSource();
        if (source == null) {
            overlay.setError("未找到视频文件");
            Log.w(TAG, "no video file found");
            return;
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            if (source instanceof Integer) {
                AssetFileDescriptor afd = getResources().openRawResourceFd((Integer) source);
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                afd.close();
            } else {
                mp.setDataSource((String) source);
            }
            mp.setSurface(surfaceView.getHolder().getSurface());
            mp.setLooping(true);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer m) {
                    prepared = true;
                    durationMs = m.getDuration();
                    Log.i(TAG, "video prepared duration=" + durationMs);
                    m.start();
                    overlay.setState(true);
                    overlay.setPosition(0, durationMs);
                    overlay.setVolume(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
                            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    updatePlayLabel();
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    // looping=true 时一般不会走到这里
                    m.start();
                    overlay.setState(true);
                    updatePlayLabel();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer m, int what, int extra) {
                    Log.w(TAG, "media error what=" + what + " extra=" + extra);
                    overlay.setError("视频无法播放（what=" + what + "）");
                    return true;
                }
            });
            mp.prepareAsync();
            player = mp;
        } catch (Exception e) {
            Log.w(TAG, "player open failed", e);
            overlay.setError("视频无法播放：" + e.getMessage());
        }
    }

    private void releasePlayer() {
        prepared = false;
        durationMs = 0;
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        updatePlayLabel();
    }

    // ---------------- 控制动作 ----------------

    private boolean isPlaying() {
        try {
            return player != null && prepared && player.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    private void updatePlayLabel() {
        Ctrl c = ctrlByAction[ACT_PLAY_PAUSE];
        if (c == null) {
            return;
        }
        String want = isPlaying() ? "❚❚ 暂停" : "▶ 播放";
        if (!want.contentEquals(c.label.getText())) {
            c.label.setText(want);
        }
    }

    private void seekBy(int deltaMs, boolean withToast) {
        if (player == null || !prepared) {
            return;
        }
        try {
            int pos = player.getCurrentPosition();
            int dur = player.getDuration();
            int target = Math.max(0, Math.min(dur, pos + deltaMs));
            player.seekTo(target);
            String label = (deltaMs >= 0 ? "快进 +" : "快退 -") + (Math.abs(deltaMs) / 1000) + "s";
            if (withToast) {
                overlay.showToast(label);
            }
            overlay.setPosition(target, dur);
        } catch (Exception e) {
            Log.w(TAG, "seek failed", e);
        }
    }

    private void setPlaying(boolean play, boolean withToast) {
        if (player == null || !prepared) {
            updatePlayLabel();
            return;
        }
        try {
            if (play) {
                if (!player.isPlaying()) {
                    player.start();
                }
                overlay.setState(true);
                if (withToast) {
                    overlay.showToast("播放");
                }
            } else {
                if (player.isPlaying()) {
                    player.pause();
                }
                overlay.setState(false);
                if (withToast) {
                    overlay.showToast("暂停");
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "setPlaying failed", e);
        }
        updatePlayLabel();
    }

    private void adjustVolume(int delta, boolean withToast) {
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (delta > 0) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE, 0);
            if (withToast) {
                overlay.showToast("音量 +");
            }
        } else {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER, 0);
            if (withToast) {
                overlay.showToast("音量 -");
            }
        }
        int now = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        overlay.setVolume(now, max);
        Log.i(TAG, "volume=" + now + "/" + max);
    }

    private void performAction(int action, boolean withToast) {
        switch (action) {
            case ACT_REWIND:
                seekBy(-SEEK_STEP_MS, withToast);
                break;
            case ACT_FORWARD:
                seekBy(SEEK_STEP_MS, withToast);
                break;
            case ACT_PLAY_PAUSE:
                setPlaying(!isPlaying(), true);
                break;
            case ACT_VOL_MINUS:
                adjustVolume(-1, withToast);
                break;
            case ACT_VOL_PLUS:
                adjustVolume(1, withToast);
                break;
            default:
                break;
        }
    }

    private static boolean repeatable(int action) {
        return action == ACT_REWIND || action == ACT_FORWARD
                || action == ACT_VOL_MINUS || action == ACT_VOL_PLUS;
    }

    private void clearHolds() {
        for (Ctrl c : activeHolds.values()) {
            c.held = false;
            c.view.setPressed(false);
        }
        activeHolds.clear();
        seekKeys.clear();
        if (seeking) {
            seeking = false;
            overlay.setDragging(false);
        }
    }

    /** 定时刷新进度、处理按住连发。 */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            if (now - lastHideAt >= 1000) {
                lastHideAt = now;
                hideSystemUi();
            }
            if (player != null && prepared) {
                try {
                    if (!seeking) {
                        overlay.setPosition(player.getCurrentPosition(), durationMs);
                    }
                } catch (Exception ignored) {
                }
                if (!isPlaying()) {
                    overlay.setState(false);
                }
            }
            updatePlayLabel();
            // 按住连发
            for (Ctrl c : new ArrayList<>(activeHolds.values())) {
                if (!c.held || !repeatable(c.action)) {
                    continue;
                }
                if (now - c.downAt >= HOLD_DELAY_MS && now - c.lastRepeatAt >= HOLD_REPEAT_MS) {
                    c.lastRepeatAt = now;
                    performAction(c.action, false);
                }
            }
            // fps 统计
            if (reader != null) {
                long fc = reader.getFrameCount();
                if (lastStatsTime == 0) {
                    lastStatsTime = now;
                    lastFrameCount = fc;
                } else if (now - lastStatsTime >= 500) {
                    fps = (int) ((fc - lastFrameCount) * 1000 / (now - lastStatsTime));
                    lastFrameCount = fc;
                    lastStatsTime = now;
                }
            }
            overlay.requestLayoutInvalidate();
            handler.postDelayed(this, 50);
        }
    };

    // ---------------- HID 触点 → 按钮 ----------------

    @Override
    public void onTouchPoint(final int sourceId, final TouchPoint point) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                handlePoint(point);
            }
        });
    }

    private Ctrl hitTest(float x, float y) {
        int[] rootLoc = new int[2];
        root.getLocationInWindow(rootLoc);
        int[] loc = new int[2];
        for (Ctrl c : ctrls) {
            c.view.getLocationInWindow(loc);
            float left = loc[0] - rootLoc[0];
            float top = loc[1] - rootLoc[1];
            float right = left + c.view.getWidth();
            float bottom = top + c.view.getHeight();
            if (x >= left && x <= right && y >= top && y <= bottom) {
                return c;
            }
        }
        return null;
    }

    private void handlePoint(TouchPoint p) {
        int back = backTouch.onTouchPoint(p, root.getWidth(), root.getHeight());
        if (back == BackButton.PRESSED) {
            finish();
            return;
        }
        if (back == BackButton.HOLDING) {
            return;
        }
        long key = p.strokeKey();
        if (p.state == 0) {
            if (seekKeys.remove(key)) {
                if (seekKeys.isEmpty() && seeking) {
                    seeking = false;
                    overlay.setDragging(false);
                    performSeek(seekTargetMs);
                }
                return;
            }
            Ctrl c = activeHolds.remove(key);
            if (c != null) {
                c.held = false;
                c.view.setPressed(false);
            }
            return;
        }
        float nx = Math.max(0f, Math.min(1f, p.rawX / (float) RAW_MAX));
        float ny = Math.max(0f, Math.min(1f, p.rawY / (float) RAW_MAX));
        int w = root.getWidth();
        int h = root.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        // 进度条拖动中：持续跟随手指更新预览时间
        if (seekKeys.contains(key)) {
            updateSeekDrag(nx * w, ny * h);
            return;
        }
        if (activeHolds.containsKey(key)) {
            return; // 持续 DOWN 的后续点不重复触发
        }
        if (hitProgress(nx * w, ny * h)) {
            seekKeys.add(key);
            seeking = true;
            overlay.setDragging(true);
            updateSeekDrag(nx * w, ny * h);
            Log.i(TAG, "seek drag start nx=" + nx + " ny=" + ny);
            return;
        }
        Ctrl hit = hitTest(nx * w, ny * h);
        if (hit == null) {
            Log.i(TAG, "touch outside buttons nx=" + nx + " ny=" + ny);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        hit.held = true;
        hit.downAt = now;
        hit.lastRepeatAt = now;
        hit.view.setPressed(true);
        hit.view.requestFocus();
        activeHolds.put(key, hit);
        Log.i(TAG, "btn action=" + hit.action + " nx=" + nx + " ny=" + ny);
        performAction(hit.action, true);
    }

    /** 把 root 坐标换算成 overlay 局部坐标后，做进度条命中判断。 */
    private boolean hitProgress(float x, float y) {
        if (player == null || !prepared || durationMs <= 0) {
            return false;
        }
        int[] rootLoc = new int[2];
        int[] ovLoc = new int[2];
        root.getLocationInWindow(rootLoc);
        overlay.getLocationInWindow(ovLoc);
        return overlay.hitProgress(x - (ovLoc[0] - rootLoc[0]), y - (ovLoc[1] - rootLoc[1]));
    }

    private void updateSeekDrag(float x, float y) {
        int[] rootLoc = new int[2];
        int[] ovLoc = new int[2];
        root.getLocationInWindow(rootLoc);
        overlay.getLocationInWindow(ovLoc);
        seekTargetMs = overlay.seekMsAt(x - (ovLoc[0] - rootLoc[0]));
        overlay.setPosition(seekTargetMs, durationMs);
    }

    private void performSeek(int targetMs) {
        if (player == null || !prepared) {
            return;
        }
        try {
            int dur = durationMs > 0 ? durationMs : player.getDuration();
            int target = Math.max(0, Math.min(dur, targetMs));
            player.seekTo(target);
            overlay.setPosition(target, dur);
            Log.i(TAG, "seek to " + target + "ms / " + dur);
        } catch (Exception e) {
            Log.w(TAG, "seek failed", e);
        }
    }

    @Override
    public void onMouseEvent(int sourceId, int buttons, int dx, int dy) {
    }

    @Override
    public void onSourceRemoved(int sourceId) {
        clearHolds();
    }

    @Override
    public void onStatus(String status) {
    }

    // ---------------- 遥控器 / 按键 ----------------

    private Ctrl ctrlOf(View v) {
        if (v == null) {
            return null;
        }
        for (Ctrl c : ctrls) {
            if (c.view == v) {
                return c;
            }
        }
        return null;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                finish();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER: {
                if (event.getRepeatCount() == 0) {
                    Ctrl c = ctrlOf(getCurrentFocus());
                    if (c != null) {
                        performAction(c.action, true);
                    } else {
                        performAction(ACT_PLAY_PAUSE, true);
                    }
                }
                return true;
            }
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (event.getRepeatCount() == 0) {
                    performAction(ACT_PLAY_PAUSE, true);
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                performAction(ACT_REWIND, true);
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                performAction(ACT_FORWARD, true);
                return true;
            case KeyEvent.KEYCODE_VOLUME_UP:
                performAction(ACT_VOL_PLUS, true);
                return true;
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                performAction(ACT_VOL_MINUS, true);
                return true;
            case KeyEvent.KEYCODE_MENU:
                return true;
            default:
                // 方向键交给系统做焦点切换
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
