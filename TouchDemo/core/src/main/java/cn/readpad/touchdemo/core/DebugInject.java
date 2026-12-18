package cn.readpad.touchdemo.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * 调试广播：无雷达硬件时通过 adb 注入原始 HID 报文或合成触点，验证各模块。
 * 广播 action 按调用方应用 ID 生成（&lt;packageName&gt;.DEBUG_HEX / .DEBUG_SELFTEST）：
 *   am broadcast -a cn.readpad.touchdemo.DEBUG_HEX --es hex "01..." [--es source s1] [--es mode lidar]
 *   am broadcast -a cn.readpad.touchdemo.DEBUG_SELFTEST --ei seconds 6 [--ei fps 50]
 */
public final class DebugInject {
    private static final String TAG = "TouchDemo";

    private static volatile HidInputReader reader;

    private DebugInject() {
    }

    public static String debugHexAction(Context context) {
        return context.getPackageName() + ".DEBUG_HEX";
    }

    public static String debugSelftestAction(Context context) {
        return context.getPackageName() + ".DEBUG_SELFTEST";
    }

    public static void setReader(HidInputReader r) {
        reader = r;
    }

    /** 由 Activity 在 onCreate 注册、onDestroy 注销。 */
    public static BroadcastReceiver register(Context context, final Handler handler) {
        // 只认注册时所属 Activity 的 reader：返回栈中已停止的旧页面仍会收到广播，
        // 但它们的 reader 已不是当前 reader，直接忽略，避免一次广播被重复注入。
        final HidInputReader myReader = reader;
        final String actionHex = debugHexAction(context);
        final String actionSelftest = debugSelftestAction(context);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                String action = intent.getAction();
                HidInputReader r = reader;
                if (r == null || r != myReader) {
                    return;
                }
                if (actionHex.equals(action)) {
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
                        Log.i(TAG, "DEBUG_HEX inject len=" + data.length + " source=" + source);
                        r.injectRaw(source, mode, data);
                    } else {
                        Log.w(TAG, "DEBUG_HEX bad hex");
                    }
                } else if (actionSelftest.equals(action)) {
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
                    if (handler != null) {
                        handler.removeCallbacksAndMessages(SELFTEST_TOKEN);
                        handler.postAtTime(new SelfTest(r, seconds, rate, sourceA, sourceB),
                                SELFTEST_TOKEN, SystemClock.uptimeMillis());
                    }
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(actionHex);
        filter.addAction(actionSelftest);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        return receiver;
    }

    private static final Object SELFTEST_TOKEN = new Object();

    private static final class SelfTest implements Runnable {
        final HidInputReader r;
        final int total;
        final int intervalMs;
        final long start;
        final String sourceA;
        final String sourceB;
        int tick;

        SelfTest(HidInputReader r, int seconds, int rate, String sourceA, String sourceB) {
            this.r = r;
            this.intervalMs = Math.max(5, 1000 / rate);
            this.total = seconds * 1000 / intervalMs;
            this.start = SystemClock.elapsedRealtime();
            this.sourceA = sourceA;
            this.sourceB = sourceB;
        }

        @Override
        public void run() {
            float t = (SystemClock.elapsedRealtime() - start) / 1000f;
            int[] p1 = point1(t);
            int[] p2 = point2(t);
            boolean end = tick >= total;
            r.injectRaw(sourceA, DevicePrefs.Mode.LIDAR,
                    buildSingleReport(end ? 0 : 1, 1, p1[0], p1[1], end ? 0 : 1));
            r.injectRaw(sourceB, DevicePrefs.Mode.LIDAR,
                    buildSingleReport(end ? 0 : 1, 2, p2[0], p2[1], end ? 0 : 1));
            if (end) {
                Log.i(TAG, "self-test finished");
                return;
            }
            tick++;
            new Handler(Looper.getMainLooper()).postAtTime(this, SELFTEST_TOKEN,
                    SystemClock.uptimeMillis() + intervalMs);
        }
    }

    private static int[] point1(float t) {
        return new int[]{clampRaw((int) (8192 + 5000 * Math.sin(t * 2.0))),
                clampRaw((int) (8192 + 4000 * Math.sin(t * 3.1)))};
    }

    private static int[] point2(float t) {
        return new int[]{clampRaw((int) (8192 - 5000 * Math.sin(t * 2.0))),
                clampRaw((int) (8192 - 4000 * Math.sin(t * 3.1)))};
    }

    private static int clampRaw(int v) {
        return Math.max(0, Math.min(16384, v));
    }

    /** 11 字节单触点雷达报文：[state<<6|id, X lo, X hi, Y lo, Y hi, 填充…, count]。 */
    public static byte[] buildSingleReport(int state, int id, int x, int y, int count) {
        byte[] r = new byte[11];
        r[0] = (byte) (((state & 1) << 6) | (id & 0x3F));
        r[1] = (byte) (x & 0xFF);
        r[2] = (byte) ((x >> 8) & 0xFF);
        r[3] = (byte) (y & 0xFF);
        r[4] = (byte) ((y >> 8) & 0xFF);
        r[10] = (byte) count;
        return r;
    }

    public static byte[] parseHex(String hex) {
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
