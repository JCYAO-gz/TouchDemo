package cn.readpad.touchdemo.core;

/**
 * 统一 HID 读取入口：单设备限定（UsbHidReader）与自动全部（HidrawAutoReader）
 * 对主界面暴露相同的生命周期、统计与注入接口。
 */
public interface HidInputReader {
    void start();

    void stop();

    boolean isAutoAll();

    long getFrameCount();

    long getReportCount();

    String getLastHex();

    String getModeLabel();

    /** 自动模式的多来源摘要（每行一个来源）；单设备模式返回空串。 */
    String getSourceSummary();

    /** 调试注入：自动模式路由到名为 debug 的合成来源。 */
    void injectRaw(byte[] report);

    /** 调试注入：按来源名与可选模式创建/复用合成来源。 */
    void injectRaw(String source, DevicePrefs.Mode mode, byte[] report);

    interface Callback {
        void onTouchPoint(int sourceId, TouchPoint point);

        /** 鼠标相对位移（HID 计数），buttons bit0 = 左键。 */
        void onMouseEvent(int sourceId, int buttons, int dx, int dy);

        /** 某个来源被移除（拔插/节点消失），绘制层应立即封掉它的线条。 */
        void onSourceRemoved(int sourceId);

        void onStatus(String status);
    }
}
