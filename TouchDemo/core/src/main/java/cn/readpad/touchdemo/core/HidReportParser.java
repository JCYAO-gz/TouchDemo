package cn.readpad.touchdemo.core;

import android.os.SystemClock;
import android.util.Log;

/**
 * 单来源 HID 报文解析器：LidarTouch 多点触摸、boot/report 鼠标、原始监视与自动识别。
 * 每个实例绑定一个 sourceId，供单设备读取和多 hidraw 节点自动读取复用。
 */
final class HidReportParser {
    private static final String TAG = "TouchDemo";
    private static final int RAW_MAX = 16384;

    private static final int MODE_UNKNOWN = 0;
    private static final int MODE_LIDAR = 1;
    private static final int MODE_MOUSE = 2;
    private static final int MODE_RAW = 3;

    interface Sink {
        void onTouchPoint(int sourceId, TouchPoint point);

        void onMouseEvent(int sourceId, int buttons, int dx, int dy);
    }

    private final int sourceId;
    private final Sink sink;

    private int mode = MODE_UNKNOWN;
    private String modeLabel = "自动识别中";
    private boolean bootMouseInterface;
    private long lastRawLogTime;

    HidReportParser(int sourceId, Sink sink) {
        this.sourceId = sourceId;
        this.sink = sink;
    }

    void configure(DevicePrefs.Mode requested, boolean bootMouse) {
        bootMouseInterface = bootMouse;
        switch (requested) {
            case LIDAR:
                mode = MODE_LIDAR;
                modeLabel = "雷达触摸";
                break;
            case MOUSE:
                mode = MODE_MOUSE;
                modeLabel = "鼠标";
                break;
            case RAW:
                mode = MODE_RAW;
                modeLabel = "原始监视";
                break;
            case AUTO:
            default:
                if (bootMouseInterface) {
                    mode = MODE_MOUSE;
                    modeLabel = "鼠标（自动）";
                } else {
                    mode = MODE_UNKNOWN;
                    modeLabel = "自动识别中";
                }
                break;
        }
    }

    String modeLabel() {
        return modeLabel;
    }

    /** 返回本帧是否计入帧率（雷达 count>0 才计；鼠标/监视每包计）。 */
    int feed(byte[] raw, int len) {
        if (raw == null || len <= 0) {
            return 0;
        }
        if (mode == MODE_UNKNOWN) {
            resolveModeByReport(raw, len);
        }
        switch (mode) {
            case MODE_LIDAR:
                return parseLidarReport(raw, len);
            case MODE_MOUSE:
                return parseMouseReport(raw, len);
            case MODE_RAW:
            default:
                long now = SystemClock.elapsedRealtime();
                if (now - lastRawLogTime >= 1000) {
                    lastRawLogTime = now;
                    Log.d(TAG, "raw report src=" + sourceId + " len=" + len
                            + " hex=" + toHex(raw, Math.min(len, 16)));
                }
                return 1;
        }
    }

    /**
     * 单设备自动识别：雷达触摸报文为 11/12 字节且末字节是触点计数；
     * 鼠标报文通常是 3–8 字节相对位移；其余归入原始监视。
     * 自动全部模式由 HidrawAutoReader 先分类并固定模式，不走这里。
     */
    private void resolveModeByReport(byte[] raw, int len) {
        int first = raw[0] & 0xFF;
        int last = raw[len - 1] & 0xFF;
        if ((len == 12 && first == 0x01) || (len == 11 && last >= 0 && last <= 6)) {
            mode = MODE_LIDAR;
            modeLabel = "雷达触摸（自动）";
        } else if (len >= 3 && len <= 8) {
            mode = MODE_MOUSE;
            modeLabel = "鼠标（自动）";
        } else {
            mode = MODE_RAW;
            modeLabel = "原始监视（自动）";
        }
        Log.i(TAG, "auto detected mode=" + modeLabel + " len=" + len + " src=" + sourceId);
    }

    /**
     * 容错解析雷达触摸：
     * 1) 最后一字节为 count（本帧触点总数，0 表示同帧后续报文）；
     * 2) 若长度形如「Report ID + 5*n + count」且首字节为 0x01，跳过 Report ID；
     * 3) 其余按每 5 字节一个触点解析：b0=state<<6|id, X/Y 小端 16 位。
     */
    private int parseLidarReport(byte[] raw, int len) {
        if (len < 2) {
            Log.w(TAG, "lidar report too short len=" + len + " src=" + sourceId);
            return 0;
        }
        int count = raw[len - 1] & 0xFF;
        int dataEnd = len - 1;
        int start = 0;
        if (((len - 1) % 5 == 1) && (raw[0] & 0xFF) == 0x01) {
            start = 1; // 跳过 Report ID
        }
        int parsed = 0;
        for (int off = start; off + 5 <= dataEnd; off += 5) {
            int b0 = raw[off] & 0xFF;
            if (b0 == 0 && raw[off + 1] == 0 && raw[off + 2] == 0
                    && raw[off + 3] == 0 && raw[off + 4] == 0) {
                continue; // 填充字节
            }
            int state = (b0 >> 6) & 0x01;
            int id = b0 & 0x3F;
            int x = (raw[off + 1] & 0xFF) | ((raw[off + 2] & 0xFF) << 8);
            int y = (raw[off + 3] & 0xFF) | ((raw[off + 4] & 0xFF) << 8);
            if (x > RAW_MAX || y > RAW_MAX) {
                Log.w(TAG, "drop out-of-range point src=" + sourceId
                        + " id=" + id + " x=" + x + " y=" + y);
                continue;
            }
            parsed++;
            sink.onTouchPoint(sourceId, new TouchPoint(sourceId, id, state, x, y));
        }
        Log.d(TAG, "lidar report src=" + sourceId + " len=" + len + " count=" + count
                + " points=" + parsed + " hex=" + toHex(raw, Math.min(len, 16)));
        return count > 0 ? 1 : 0;
    }

    /**
     * 容错解析鼠标：boot 协议为 [buttons, dx, dy(, wheel)]；
     * 其他协议若首字节为 0x01 则视为 Report ID 跳过。
     * dx/dy 为有符号相对位移，原样交给绘制层积分成光标位置。
     */
    private int parseMouseReport(byte[] raw, int len) {
        int off = 0;
        if (!bootMouseInterface && len >= 5 && (raw[0] & 0xFF) == 0x01) {
            off = 1;
        }
        if (len - off < 3) {
            Log.w(TAG, "mouse report too short len=" + len + " src=" + sourceId);
            return 1;
        }
        int buttons = raw[off] & 0xFF;
        int dx = (byte) raw[off + 1];
        int dy = (byte) raw[off + 2];
        sink.onMouseEvent(sourceId, buttons, dx, dy);
        Log.v(TAG, "mouse src=" + sourceId + " buttons=" + buttons
                + " dx=" + dx + " dy=" + dy + " hex=" + toHex(raw, Math.min(len, 16)));
        return 1;
    }

    static String toHex(byte[] data, int len) {
        StringBuilder sb = new StringBuilder(len * 3);
        for (int i = 0; i < len; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            int v = data[i] & 0xFF;
            if (v < 0x10) {
                sb.append('0');
            }
            sb.append(Integer.toHexString(v).toUpperCase());
        }
        return sb.toString();
    }
}
