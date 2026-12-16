package cn.readpad.touchdemo.core;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * HID 输入源配置。
 *
 * 默认作用域为 AUTO：自动识别并同时读取所有可直读的 hidraw 触摸/鼠标。
 * 用户在设备选择页手动指定某个设备后，作用域变为 SINGLE，只响应那一个设备。
 * v1.0 的旧配置（没有 scope 字段）在升级后迁移为 AUTO。
 */
public class DevicePrefs {
    static final int DEFAULT_VID = 0x04D2;
    static final int DEFAULT_PID = 0x0001;
    static final String DEFAULT_NAME = "默认雷达 lidartouch";
    static final String DEFAULT_AUTO_NAME = "自动识别所有 HID";

    /** USB 接口直连（需要授权并 claim 接口）。 */
    static final String TRANSPORT_USB = "usb";
    /** /dev/hidrawN 被动直读（免接管，系统输入保留）。 */
    static final String TRANSPORT_HIDRAW = "hidraw";
    /** 自动识别所有可直读 HID（默认）。 */
    static final String TRANSPORT_AUTO = "auto";

    private static final String PREF = "hid_selection";
    private static final String K_VID = "vid";
    private static final String K_PID = "pid";
    private static final String K_IFACE = "iface";
    private static final String K_ENDPOINT = "endpoint";
    private static final String K_MODE = "mode";
    private static final String K_NAME = "name";
    private static final String K_TRANSPORT = "transport";
    private static final String K_HIDRAW = "hidraw";
    private static final String K_SCOPE = "scope";
    private static final String K_EXCLUDED = "excluded";

    private static final String SCOPE_AUTO = "auto";
    private static final String SCOPE_SINGLE = "single";

    public enum Mode {
        AUTO("自动识别"),
        LIDAR("雷达触摸"),
        MOUSE("鼠标"),
        RAW("原始监视");

        final String label;

        Mode(String label) {
            this.label = label;
        }

        static Mode fromName(String name) {
            if (name != null) {
                try {
                    return Mode.valueOf(name);
                } catch (IllegalArgumentException ignored) {
                }
            }
            return LIDAR;
        }

        /** 调试广播用：接受大小写不敏感的 auto/lidar/mouse/raw，非法返回 null。 */
        public static Mode fromDebugName(String name) {
            if (name == null || name.trim().isEmpty()) {
                return null;
            }
            try {
                return Mode.valueOf(name.trim().toUpperCase(Locale.US));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    static final class Selection {
        final int vendorId;
        final int productId;
        /** UsbInterface.getId()；-1 表示自动选第一个可读 HID 接口。 */
        final int interfaceId;
        /** 中断 IN 端点地址；-1 表示自动选择。 */
        final int endpointAddress;
        final Mode mode;
        final String name;
        /** {@link #TRANSPORT_USB}、{@link #TRANSPORT_HIDRAW} 或 {@link #TRANSPORT_AUTO}。 */
        final String transport;
        /** hidraw 所在 USB 接口组件（如 1-2:1.2），可为空。 */
        final String hidrawComponent;

        Selection(int vendorId, int productId, int interfaceId, int endpointAddress,
                  Mode mode, String name) {
            this(vendorId, productId, interfaceId, endpointAddress, mode, name,
                    TRANSPORT_USB, null);
        }

        Selection(int vendorId, int productId, int interfaceId, int endpointAddress,
                  Mode mode, String name, String transport, String hidrawComponent) {
            this.vendorId = vendorId;
            this.productId = productId;
            this.interfaceId = interfaceId;
            this.endpointAddress = endpointAddress;
            this.mode = mode != null ? mode : Mode.LIDAR;
            this.transport = normalizeTransport(transport);
            this.name = (name == null || name.isEmpty())
                    ? defaultNameFor(vendorId, productId, this.transport)
                    : name;
            this.hidrawComponent = hidrawComponent == null ? "" : hidrawComponent;
        }

        boolean useHidraw() {
            return TRANSPORT_HIDRAW.equals(transport);
        }

        boolean useAutoAll() {
            return TRANSPORT_AUTO.equals(transport);
        }

        String vidPid() {
            return useAutoAll() ? "自动"
                    : String.format(Locale.US, "%04X:%04X", vendorId, productId);
        }
    }

    private DevicePrefs() {
    }

    private static String normalizeTransport(String transport) {
        if (TRANSPORT_AUTO.equals(transport)) {
            return TRANSPORT_AUTO;
        }
        return TRANSPORT_HIDRAW.equals(transport) ? TRANSPORT_HIDRAW : TRANSPORT_USB;
    }

    private static Selection autoSelection() {
        return new Selection(0, 0, -1, -1, Mode.AUTO, DEFAULT_AUTO_NAME,
                TRANSPORT_AUTO, null);
    }

    static Selection load(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String scope = sp.getString(K_SCOPE, null);
        // 无配置或从 v1.0 升级（旧配置没有 scope）：默认自动识别所有 HID
        if (scope == null || SCOPE_AUTO.equals(scope)) {
            return autoSelection();
        }
        int vid = sp.getInt(K_VID, DEFAULT_VID);
        int pid = sp.getInt(K_PID, DEFAULT_PID);
        int iface = sp.getInt(K_IFACE, -1);
        int endpoint = sp.getInt(K_ENDPOINT, -1);
        Mode mode = Mode.fromName(sp.getString(K_MODE, Mode.LIDAR.name()));
        String name = sp.getString(K_NAME, defaultNameFor(vid, pid, TRANSPORT_USB));
        String transport = sp.getString(K_TRANSPORT, TRANSPORT_USB);
        String hidraw = sp.getString(K_HIDRAW, "");
        return new Selection(vid, pid, iface, endpoint, mode, name, transport, hidraw);
    }

    /** 保存手动限定的单设备选择。 */
    static void save(Context context, Selection selection) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(K_SCOPE, SCOPE_SINGLE)
                .putInt(K_VID, selection.vendorId)
                .putInt(K_PID, selection.productId)
                .putInt(K_IFACE, selection.interfaceId)
                .putInt(K_ENDPOINT, selection.endpointAddress)
                .putString(K_MODE, selection.mode.name())
                .putString(K_NAME, selection.name)
                .putString(K_TRANSPORT, selection.transport)
                .putString(K_HIDRAW, selection.hidrawComponent)
                .apply();
    }

    /** 切回自动识别所有 HID（保留排除项）。 */
    static void saveAuto(Context context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(K_SCOPE, SCOPE_AUTO)
                .putString(K_NAME, DEFAULT_AUTO_NAME)
                .apply();
    }

    /** 恢复默认自动模式，同时清空排除项。 */
    static void clear(Context context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply();
    }

    // ---------------- 自动模式排除项 ----------------

    static String exclusionKey(int vid, int pid, String component) {
        return String.format(Locale.US, "%04X:%04X:%s",
                vid, pid, component == null ? "" : component);
    }

    private static Set<String> excludedKeys(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        Set<String> stored = sp.getStringSet(K_EXCLUDED, null);
        Set<String> copy = new HashSet<>();
        if (stored != null) {
            copy.addAll(stored);
        }
        return copy;
    }

    static boolean isExcluded(Context context, int vid, int pid, String component) {
        return excludedKeys(context).contains(exclusionKey(vid, pid, component));
    }

    /** 切换排除状态，返回切换后是否处于排除。 */
    static boolean toggleExcluded(Context context, int vid, int pid, String component) {
        Set<String> set = excludedKeys(context);
        String key = exclusionKey(vid, pid, component);
        boolean nowExcluded;
        if (set.contains(key)) {
            set.remove(key);
            nowExcluded = false;
        } else {
            set.add(key);
            nowExcluded = true;
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(K_EXCLUDED, set)
                .apply();
        return nowExcluded;
    }

    static void clearExcluded(Context context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .remove(K_EXCLUDED)
                .apply();
    }

    static int getExcludedCount(Context context) {
        return excludedKeys(context).size();
    }

    private static String defaultNameFor(int vid, int pid, String transport) {
        if (TRANSPORT_AUTO.equals(transport)) {
            return DEFAULT_AUTO_NAME;
        }
        if (vid == DEFAULT_VID && pid == DEFAULT_PID) {
            return DEFAULT_NAME;
        }
        return String.format(Locale.US, "USB HID %04X:%04X", vid, pid);
    }
}
