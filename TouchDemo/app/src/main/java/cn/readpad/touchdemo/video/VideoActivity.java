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
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import cn.readpad.touchdemo.core.DebugInject;
import cn.readpad.touchdemo.core.HidInputReader;
import cn.readpad.touchdemo.core.HidrawAutoReader;
import cn.readpad.touchdemo.core.TouchPoint;

/**
 * 视频控制模块：最简本地播放器（MediaPlayer + SurfaceView），
 * 通过 HID 触点在屏幕各边缘热区控制 快退/快进/暂停/播放/音量±，遥控器可兜底。
 */
public class VideoActivity extends Activity implements HidInputReader.Callback, SurfaceHolder.Callback {
    private static final String TAG = "TouchDemo";
    private static final int RAW_MAX = 16384;
    private static final int SEEK_STEP_MS = 10000;
    private static final long HOLD_DELAY_MS = 400;
    private static final long HOLD_REPEAT_MS = 350;

    private static final int ZONE_NONE = 0;
    private static final int ZONE_REWIND = 1;
    private static final int ZONE_FORWARD = 2;
    private static final int ZONE_PAUSE = 3;
    private static final int ZONE_PLAY = 4;
    private static final int ZONE_VOL_MINUS = 5;
    private static final int ZONE_VOL_PLUS = 6;
    private static final int ZONE_CENTER = 7;

    private static final class Hold {
        int zone;
        long downAt;
        long lastRepeatAt;
    }

    private SurfaceView surfaceView;
    private VideoOverlayView overlay;
    private MediaPlayer player;
    private AudioManager audioManager;
    private boolean surfaceReady;
    private boolean prepared;
    private boolean released = true;
    private int durationMs;

    private HidInputReader reader;
    private BroadcastReceiver debugReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, Hold> holds = new HashMap<>();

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

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        overlay = new VideoOverlayView(this);
        root.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);

        reader = new HidrawAutoReader(this);
        DebugInject.setReader(reader);
        debugReceiver = DebugInject.register(this, handler);
        handler.post(tick);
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
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    // looping=true 时一般不会走到这里
                    m.start();
                    overlay.setState(true);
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
            released = false;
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
        released = true;
    }

    // ---------------- 控制动作 ----------------

    private boolean isPlaying() {
        try {
            return player != null && prepared && player.isPlaying();
        } catch (Exception e) {
            return false;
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
    }

    private void adjustVolume(int delta) {
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (delta > 0) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE, 0);
            overlay.showToast("音量 +");
        } else {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER, 0);
            overlay.showToast("音量 -");
        }
        int now = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        overlay.setVolume(now, max);
        Log.i(TAG, "volume=" + now + "/" + max);
    }

    private void applyZone(int zone, boolean withToast) {
        switch (zone) {
            case ZONE_REWIND:
                seekBy(-SEEK_STEP_MS, withToast);
                break;
            case ZONE_FORWARD:
                seekBy(SEEK_STEP_MS, withToast);
                break;
            case ZONE_PAUSE:
                setPlaying(false, withToast);
                break;
            case ZONE_PLAY:
                setPlaying(true, withToast);
                break;
            case ZONE_VOL_MINUS:
                adjustVolume(-1);
                break;
            case ZONE_VOL_PLUS:
                adjustVolume(1);
                break;
            case ZONE_CENTER:
                if (withToast) {
                    overlay.setZoneHintsVisible(!overlay.isZoneHintsVisible());
                    overlay.setZoneLabels();
                }
                break;
            default:
                break;
        }
    }

    private static boolean repeatable(int zone) {
        return zone == ZONE_REWIND || zone == ZONE_FORWARD
                || zone == ZONE_VOL_MINUS || zone == ZONE_VOL_PLUS;
    }

    private static int zoneOf(float nx, float ny) {
        if (nx < 0.10f) {
            return ZONE_REWIND;
        }
        if (nx > 0.90f) {
            return ZONE_FORWARD;
        }
        if (ny < 0.10f) {
            return nx < 0.5f ? ZONE_VOL_MINUS : ZONE_VOL_PLUS;
        }
        if (ny > 0.90f) {
            return nx < 0.5f ? ZONE_PAUSE : ZONE_PLAY;
        }
        return ZONE_CENTER;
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
                    overlay.setPosition(player.getCurrentPosition(), durationMs);
                } catch (Exception ignored) {
                }
                if (!isPlaying()) {
                    overlay.setState(false);
                }
            }
            // 按住连发
            Iterator<Map.Entry<Long, Hold>> it = holds.entrySet().iterator();
            while (it.hasNext()) {
                Hold hd = it.next().getValue();
                if (!repeatable(hd.zone)) {
                    continue;
                }
                if (now - hd.downAt >= HOLD_DELAY_MS && now - hd.lastRepeatAt >= HOLD_REPEAT_MS) {
                    hd.lastRepeatAt = now;
                    applyZone(hd.zone, false);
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

    // ---------------- HID 触点 → 热区 ----------------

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
        if (p.state == 0) {
            holds.remove(key);
            return;
        }
        Hold hd = holds.get(key);
        if (hd != null) {
            return; // 持续 DOWN 的后续点不重复触发
        }
        float nx = Math.max(0f, Math.min(1f, p.rawX / (float) RAW_MAX));
        float ny = Math.max(0f, Math.min(1f, p.rawY / (float) RAW_MAX));
        int zone = zoneOf(nx, ny);
        long now = SystemClock.elapsedRealtime();
        hd = new Hold();
        hd.zone = zone;
        hd.downAt = now;
        hd.lastRepeatAt = now;
        holds.put(key, hd);
        Log.i(TAG, "zone=" + zone + " nx=" + nx + " ny=" + ny);
        applyZone(zone, true);
    }

    @Override
    public void onMouseEvent(int sourceId, int buttons, int dx, int dy) {
    }

    @Override
    public void onSourceRemoved(int sourceId) {
        holds.clear();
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
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (event.getRepeatCount() == 0) {
                    setPlaying(!isPlaying(), true);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                seekBy(-SEEK_STEP_MS, true);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seekBy(SEEK_STEP_MS, true);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                adjustVolume(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                adjustVolume(-1);
                return true;
            case KeyEvent.KEYCODE_MENU:
                overlay.setZoneHintsVisible(!overlay.isZoneHintsVisible());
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
