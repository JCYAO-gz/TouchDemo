package cn.readpad.touchdemo.core;

import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 自动识别并同时读取所有可直读的 HID 节点。
 *
 * 每秒扫描 /sys/class/hidraw，为每个节点建立独立的 PFD + 读线程；只做被动直读，
 * 不 claim 任何 USB 接口，因此电视原生触摸/鼠标/键盘输入都保持可用。
 *
 * 分类规则：设备名称优先，已知 VID/PID 兜底；名称无法识别时只按强特征识别雷达触摸，
 * 其余一律“仅监视”，避免把键盘/遥控报文误解析成鼠标轨迹。
 */
public class HidrawAutoReader implements HidInputReader {
    private static final String TAG = "TouchDemo";

    private static final int SCAN_INTERVAL_MS = 1000;
    private static final int OPEN_BACKOFF_MS = 3000;
    private static final int READ_BUFFER_SIZE = 256;
    private static final int POLL_TIMEOUT_MS = 200;
    private static final int DEBUG_SOURCE_BASE = 1000;

    private static final int KIND_UNKNOWN = 0;
    private static final int KIND_LIDAR = 1;
    private static final int KIND_MOUSE = 2;
    private static final int KIND_MONITOR = 3;

    private final HidInputReader.Callback callback;
    private final Map<String, NodeSource> nodes = new ConcurrentHashMap<>();
    private final Map<String, SyntheticSource> synthetic = new ConcurrentHashMap<>();
    private final Map<String, Long> openBackoff = new ConcurrentHashMap<>();

    private final AtomicLong frameCount = new AtomicLong();
    private final AtomicLong reportCount = new AtomicLong();
    private final AtomicInteger nextSourceId = new AtomicInteger(2);
    private final AtomicInteger nextDebugSourceId = new AtomicInteger(DEBUG_SOURCE_BASE);

    private volatile String lastHex = "";
    private volatile boolean scannedOnce;
    private volatile boolean running;
    private Thread supervisorThread;

    /** 一个已打开的 hidraw 节点及其读线程。 */
    private static final class NodeSource {
        final HidrawScanner.Entry entry;
        final int sourceId;
        final String identityKey;
        final ParcelFileDescriptor pfd;
        Thread thread;
        final AtomicLong reports = new AtomicLong();
        volatile boolean alive = true;
        volatile int kind;

        NodeSource(HidrawScanner.Entry entry, int sourceId, String identityKey,
                   ParcelFileDescriptor pfd, int kind, Thread thread) {
            this.entry = entry;
            this.sourceId = sourceId;
            this.identityKey = identityKey;
            this.pfd = pfd;
            this.kind = kind;
            this.thread = thread;
        }
    }

    /** 调试广播注入的合成来源。 */
    private static final class SyntheticSource {
        final String name;
        final int sourceId;
        final HidReportParser parser;
        final AtomicLong reports = new AtomicLong();

        SyntheticSource(String name, int sourceId, HidReportParser parser) {
            this.name = name;
            this.sourceId = sourceId;
            this.parser = parser;
        }
    }

    public HidrawAutoReader(HidInputReader.Callback callback) {
        this.callback = callback;
    }

    @Override
    public boolean isAutoAll() {
        return true;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        scannedOnce = false;
        Log.i(TAG, "auto reader start");
        supervisorThread = new Thread(this::supervise, "HidrawAutoScan");
        supervisorThread.start();
    }

    @Override
    public synchronized void stop() {
        running = false;
        Thread sup = supervisorThread;
        supervisorThread = null;
        if (sup != null && sup != Thread.currentThread()) {
            sup.interrupt();
            try {
                sup.join(1500);
            } catch (InterruptedException ignored) {
            }
        }
        List<NodeSource> open = new ArrayList<>(nodes.values());
        nodes.clear();
        for (NodeSource src : open) {
            closeNode(src, false);
        }
        openBackoff.clear();
        synthetic.clear();
        lastHex = "";
        Log.i(TAG, "auto reader stopped");
    }

    @Override
    public long getFrameCount() {
        return frameCount.get();
    }

    @Override
    public long getReportCount() {
        return reportCount.get();
    }

    @Override
    public String getLastHex() {
        return lastHex;
    }

    @Override
    public String getModeLabel() {
        int touch = 0;
        int mice = 0;
        int monitor = 0;
        for (NodeSource src : nodes.values()) {
            switch (src.kind) {
                case KIND_LIDAR:
                    touch++;
                    break;
                case KIND_MOUSE:
                    mice++;
                    break;
                default:
                    monitor++;
                    break;
            }
        }
        for (SyntheticSource src : synthetic.values()) {
            String label = src.parser.modeLabel();
            if (label.contains("雷达")) {
                touch++;
            } else if (label.contains("鼠标")) {
                mice++;
            } else if (label.contains("原始")) {
                monitor++;
            }
        }
        if (!scannedOnce) {
            return "自动全部：扫描中…";
        }
        if (touch + mice + monitor == 0) {
            return "自动全部：未发现可读 HID";
        }
        return "自动全部：触摸×" + touch + " 鼠标×" + mice + " 仅监视×" + monitor;
    }

    @Override
    public String getSourceSummary() {
        List<NodeSource> list = new ArrayList<>(nodes.values());
        Collections.sort(list, new Comparator<NodeSource>() {
            @Override
            public int compare(NodeSource a, NodeSource b) {
                return a.entry.interfaceComponent.compareTo(b.entry.interfaceComponent);
            }
        });
        StringBuilder sb = new StringBuilder();
        for (NodeSource src : list) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(src.entry.nodeName()).append(" [").append(kindLabel(src.kind))
                    .append("] ").append(src.entry.vidPid())
                    .append(" #").append(src.entry.interfaceNumber)
                    .append(" ").append(src.reports.get()).append("包");
        }
        for (SyntheticSource src : synthetic.values()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append("[调试]").append(src.name).append(" [")
                    .append(src.parser.modeLabel()).append("] ")
                    .append(src.reports.get()).append("包");
        }
        return sb.toString();
    }

    @Override
    public void injectRaw(byte[] report) {
        injectRaw("debug", null, report);
    }

    /**
     * 调试注入：同名 source 复用同一个合成来源；mode 为空时按报文自动识别。
     * 不带 source 的旧命令仍落到“debug”来源，与 v1.0 README 命令兼容。
     */
    @Override
    public void injectRaw(String source, DevicePrefs.Mode mode, byte[] report) {
        if (report == null || report.length < 3) {
            return;
        }
        String name = (source == null || source.trim().isEmpty()) ? "debug" : source.trim();
        SyntheticSource src = synthetic.get(name);
        if (src == null) {
            int id = nextDebugSourceId.getAndIncrement();
            HidReportParser parser = new HidReportParser(id, new HidReportParser.Sink() {
                @Override
                public void onTouchPoint(int sourceId, TouchPoint point) {
                    callback.onTouchPoint(sourceId, point);
                }

                @Override
                public void onMouseEvent(int sourceId, int buttons, int dx, int dy) {
                    callback.onMouseEvent(sourceId, buttons, dx, dy);
                }
            });
            parser.configure(mode != null ? mode : DevicePrefs.Mode.AUTO, false);
            src = new SyntheticSource(name, id, parser);
            synthetic.put(name, src);
            Log.i(TAG, "synthetic source " + name + " id=" + id
                    + " mode=" + parser.modeLabel());
        }
        reportCount.incrementAndGet();
        src.reports.incrementAndGet();
        String hex = HidReportParser.toHex(report, Math.min(report.length, 16));
        lastHex = "[" + name + "] " + hex;
        frameCount.addAndGet(src.parser.feed(report, report.length));
    }

    // ---------------- 监督线程：扫描 + 热插拔 ----------------

    private void supervise() {
        while (running) {
            try {
                scanOnce();
            } catch (Exception e) {
                Log.w(TAG, "auto scan failed", e);
            }
            try {
                Thread.sleep(SCAN_INTERVAL_MS);
            } catch (InterruptedException e) {
                break;
            }
        }
        Log.i(TAG, "auto scan exit");
    }

    private void scanOnce() {
        List<HidrawScanner.Entry> entries = HidrawScanner.scan();
        Set<String> present = new HashSet<>();
        for (HidrawScanner.Entry e : entries) {
            present.add(e.identityKey());
        }

        long now = SystemClock.elapsedRealtime();

        // 先清理消失或线程已死的节点
        for (NodeSource src : new ArrayList<>(nodes.values())) {
            boolean gone = !present.contains(src.identityKey);
            if (gone) {
                nodes.remove(src.identityKey);
                closeNode(src, true);
                Log.i(TAG, "auto remove " + src.entry.nodeName() + " (unplugged)");
            } else if (!src.alive) {
                nodes.remove(src.identityKey);
                closeNode(src, true);
                openBackoff.put(src.entry.identityKey(), now + OPEN_BACKOFF_MS);
            }
        }

        // 再接入新节点（或节点号变化后重新打开）
        for (HidrawScanner.Entry e : entries) {
            String key = e.identityKey();
            NodeSource existing = nodes.get(key);
            if (existing != null) {
                if (existing.entry.nodePath.equals(e.nodePath) && existing.alive) {
                    continue;
                }
                nodes.remove(key);
                closeNode(existing, true);
            }
            Long until = openBackoff.get(key);
            if (until != null) {
                if (now < until) {
                    continue;
                }
                openBackoff.remove(key);
            }
            if (!running) {
                return;
            }
            openNode(e);
        }

        scannedOnce = true;
        updateScanStatus(entries.size());
    }

    private void updateScanStatus(int presentCount) {
        if (nodes.isEmpty()) {
            if (presentCount == 0) {
                postStatus("自动识别：未发现 /dev/hidraw 节点（检查权限或 SELinux）");
            } else {
                postStatus("自动识别：未发现可自动读取的 HID（全部被排除或无法解析）");
            }
        }
    }

    private void openNode(HidrawScanner.Entry entry) {
        ParcelFileDescriptor pfd;
        try {
            pfd = ParcelFileDescriptor.open(new File(entry.nodePath),
                    ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (Exception e) {
            openBackoff.put(entry.identityKey(),
                    SystemClock.elapsedRealtime() + OPEN_BACKOFF_MS);
            Log.w(TAG, "open " + entry.nodePath + " failed: " + e);
            postStatus("打开 " + entry.nodeName() + " 失败，稍后重试");
            return;
        }

        int kind = classifyByName(entry);
        int sourceId = nextSourceId.getAndIncrement();
        NodeSource src = new NodeSource(entry, sourceId, entry.identityKey(), pfd, kind, null);
        nodes.put(entry.identityKey(), src);
        src.thread = new Thread(() -> nodeLoop(src), "Hidraw-" + entry.nodeName());
        src.thread.start();
    }

    // ---------------- 单节点读循环 ----------------

    private void nodeLoop(NodeSource src) {
        HidrawScanner.Entry entry = src.entry;
        HidReportParser parser = createParser(src.sourceId);
        if (src.kind == KIND_LIDAR) {
            parser.configure(DevicePrefs.Mode.LIDAR, false);
        } else if (src.kind == KIND_MOUSE) {
            parser.configure(DevicePrefs.Mode.MOUSE, false);
        }
        Log.i(TAG, "auto open " + entry.nodeName() + " name=" + entry.name
                + " " + entry.vidPid() + " iface#" + entry.interfaceNumber
                + " kind=" + kindLabel(src.kind) + " source=" + src.sourceId);
        postStatus("自动接入 " + entry.nodeName() + " · " + kindLabel(src.kind));

        byte[] buffer = new byte[READ_BUFFER_SIZE];
        StructPollfd sp = new StructPollfd();
        sp.fd = src.pfd.getFileDescriptor();
        sp.events = (short) OsConstants.POLLIN;
        int errors = 0;
        long lastMonitorLog = 0;
        // 单节点读循环：适度提高线程优先级，减少调度抖动带来的输入延迟
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        } catch (Throwable ignored) {
        }

        while (running && src.alive) {
            sp.revents = 0;
            int polled;
            try {
                polled = Os.poll(new StructPollfd[]{sp}, POLL_TIMEOUT_MS);
            } catch (Exception e) {
                polled = -1;
            }
            if (polled < 0) {
                if (!running || !src.alive) {
                    break;
                }
                if (++errors > 5) {
                    break;
                }
                continue;
            }
            if (polled == 0) {
                continue;
            }
            int revents = sp.revents;
            if ((revents & (OsConstants.POLLIN | OsConstants.POLLERR | OsConstants.POLLHUP)) == 0) {
                continue;
            }
            int len;
            try {
                len = Os.read(src.pfd.getFileDescriptor(), buffer, 0, buffer.length);
            } catch (Exception e) {
                len = -1;
            }
            if (len > 0) {
                errors = 0;
                src.reports.incrementAndGet();
                reportCount.incrementAndGet();
                // 热路径优化：不再每包生成十六进制字符串（toHex 会分配对象），仅调试/异常时按需格式化
                if (src.kind == KIND_UNKNOWN) {
                    String hex = HidReportParser.toHex(buffer, Math.min(len, 16));
                    src.kind = classifyByFrame(buffer, len);
                    if (src.kind == KIND_LIDAR) {
                        parser.configure(DevicePrefs.Mode.LIDAR, false);
                    } else if (src.kind == KIND_MOUSE) {
                        parser.configure(DevicePrefs.Mode.MOUSE, false);
                    }
                    Log.i(TAG, "classify by frame " + entry.nodeName()
                            + " len=" + len + " kind=" + kindLabel(src.kind)
                            + " hex=" + hex);
                }

                if (src.kind == KIND_LIDAR || src.kind == KIND_MOUSE) {
                    lastHex = entry.nodeName() + " " + HidReportParser.toHex(buffer, Math.min(len, 16));
                    frameCount.addAndGet(parser.feed(buffer, len));
                } else {
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastMonitorLog >= 1000) {
                        lastMonitorLog = now;
                        Log.d(TAG, "monitor " + entry.nodeName() + " len=" + len
                                + " hex=" + HidReportParser.toHex(buffer, Math.min(len, 16)));
                    }
                }
            } else if (len < 0) {
                if (!running || !src.alive) {
                    break;
                }
                if (errors++ == 0) {
                    Log.w(TAG, "read error " + entry.nodeName());
                }
                if (errors > 5) {
                    break;
                }
            } else {
                break; // EOF
            }
        }
        src.alive = false;
        Log.i(TAG, "auto node exit " + entry.nodeName() + " source=" + src.sourceId);
    }

    private HidReportParser createParser(int sourceId) {
        return new HidReportParser(sourceId, new HidReportParser.Sink() {
            @Override
            public void onTouchPoint(int sid, TouchPoint point) {
                callback.onTouchPoint(sid, point);
            }

            @Override
            public void onMouseEvent(int sid, int buttons, int dx, int dy) {
                callback.onMouseEvent(sid, buttons, dx, dy);
            }
        });
    }

    /** 关闭节点：先关 PFD 让 poll 立即返回，再 join 读线程。 */
    private void closeNode(NodeSource src, boolean notifyGone) {
        src.alive = false;
        try {
            src.pfd.close();
        } catch (Exception ignored) {
        }
        Thread t = src.thread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException ignored) {
            }
        }
        if (notifyGone) {
            Log.i(TAG, "notify source removed src=" + src.sourceId);
            callback.onSourceRemoved(src.sourceId);
        }
    }

    // ---------------- 分类 ----------------

    private static int classifyByName(HidrawScanner.Entry e) {
        // 本机已知设备优先：04D2:0001 的多个接口都叫 lidartouch，
        // 只按名称无法区分，必须按接口号判定（#2 触摸，#5 板载鼠标）。
        if (e.vendorId == 0x04D2 && e.productId == 0x0001) {
            return e.interfaceNumber == 2 ? KIND_LIDAR : KIND_MOUSE;
        }
        if (e.vendorId == 0x1C4F && e.productId == 0x0034) {
            return KIND_MOUSE;
        }
        String name = e.name == null ? "" : e.name.toLowerCase(Locale.US);
        if (containsAny(name, "keyboard", "kbd", "consumer", "remote", "system control",
                "gamepad", "joystick", "keypad", "touchpad buttons")) {
            return KIND_MONITOR;
        }
        if (containsAny(name, "mouse", "pointer", "trackball", "touchpad")) {
            return KIND_MOUSE;
        }
        if (containsAny(name, "touch", "digitizer", "lidar", "stylus", "tablet", " pen")) {
            return KIND_LIDAR;
        }
        return KIND_UNKNOWN;
    }

    /**
     * 名称无法识别的节点：只认雷达触摸的强特征，绝不按 3–8 字节猜鼠标，
     * 避免把键盘/遥控/消费控制报文画成线条。
     */
    private static int classifyByFrame(byte[] raw, int len) {
        if (len >= 2) {
            int first = raw[0] & 0xFF;
            int last = raw[len - 1] & 0xFF;
            if ((len == 12 && first == 0x01) || (len == 11 && last <= 6)) {
                return KIND_LIDAR;
            }
        }
        return KIND_MONITOR;
    }

    private static boolean containsAny(String name, String... keys) {
        for (String k : keys) {
            if (name.contains(k)) {
                return true;
            }
        }
        return false;
    }

    private static String kindLabel(int kind) {
        switch (kind) {
            case KIND_LIDAR:
                return "触摸";
            case KIND_MOUSE:
                return "鼠标";
            case KIND_MONITOR:
                return "仅监视";
            default:
                return "识别中";
        }
    }

    private void postStatus(String status) {
        Log.i(TAG, "status: " + status);
        if (callback != null) {
            callback.onStatus(status);
        }
    }
}
