package cn.readpad.touchdemo.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 枚举 /sys/class/hidraw 下的 HID 原始节点。
 *
 * hidraw 直读无需 claimInterface，不会夺走电视系统的触摸/鼠标输入；
 * 同时能发现 UsbManager 未向应用暴露的外接鼠标（例如接在独立 USB 控制器上的输入设备）。
 */
final class HidrawScanner {
    private static final String HIDRAW_CLASS = "/sys/class/hidraw";
    private static final String HIDRAW_DEV = "/dev";

    static final class Entry {
        /** 可打开的节点路径，如 /dev/hidraw1。 */
        final String nodePath;
        final String name;
        final int vendorId;
        final int productId;
        /** USB 接口号（如 1-2:1.2 中的 2）。 */
        final int interfaceNumber;
        /** sysfs 接口组件名，如 1-2:1.2。 */
        final String interfaceComponent;

        Entry(String nodePath, String name, int vendorId, int productId,
              int interfaceNumber, String interfaceComponent) {
            this.nodePath = nodePath;
            this.name = name;
            this.vendorId = vendorId;
            this.productId = productId;
            this.interfaceNumber = interfaceNumber;
            this.interfaceComponent = interfaceComponent;
        }

        String vidPid() {
            return String.format("%04X:%04X", vendorId, productId);
        }

        String nodeName() {
            return new File(nodePath).getName();
        }

        /** 同一接口的稳定标识，hidraw 节点号变化后仍可去重/记忆排除。 */
        String identityKey() {
            return DevicePrefs.exclusionKey(vendorId, productId, interfaceComponent);
        }
    }

    private HidrawScanner() {
    }

    /** 扫描全部 hidraw 节点，按接口名排序后返回。 */
    static List<Entry> scan() {
        List<Entry> out = new ArrayList<>();
        File dir = new File(HIDRAW_CLASS);
        String[] names = dir.list();
        if (names == null) {
            return out;
        }
        for (String n : names) {
            if (!n.startsWith("hidraw")) {
                continue;
            }
            File sys = new File(dir, n);
            File devLink = new File(sys, "device");
            String resolved;
            try {
                resolved = devLink.getCanonicalPath();
            } catch (Exception e) {
                continue;
            }
            Map<String, String> props = readUevent(new File(devLink, "uevent"));
            int vid = 0;
            int pid = 0;
            String id = props.get("HID_ID");
            if (id != null) {
                String[] parts = id.split(":");
                if (parts.length >= 3) {
                    vid = parseHex(parts[1]);
                    pid = parseHex(parts[2]);
                }
            }
            String comp = findInterfaceComponent(resolved);
            if (comp == null) {
                continue;
            }
            String name = props.get("HID_NAME");
            if (name == null || name.isEmpty()) {
                name = "HID " + n;
            }
            String nodePath = HIDRAW_DEV + "/" + n;
            if (new File(nodePath).exists()) {
                out.add(new Entry(nodePath, name, vid, pid, parseInterfaceNumber(comp), comp));
            }
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int c = a.interfaceComponent.compareTo(b.interfaceComponent);
                return c != 0 ? c : a.nodePath.compareTo(b.nodePath);
            }
        });
        return out;
    }

    /** 按 VID/PID + 接口号查找；接口号 < 0 时返回第一个匹配项。 */
    static Entry findForVidPidIface(int vid, int pid, int iface) {
        for (Entry e : scan()) {
            if (e.vendorId != vid || e.productId != pid) {
                continue;
            }
            if (iface < 0 || e.interfaceNumber == iface) {
                return e;
            }
        }
        return null;
    }

    /** 按 sysfs 接口组件名（如 1-2:1.2）精确查找。 */
    static Entry findByComponent(String component, int vid, int pid) {
        if (component == null || component.isEmpty()) {
            return null;
        }
        for (Entry e : scan()) {
            if (component.equals(e.interfaceComponent)
                    && (vid == 0 || e.vendorId == vid)
                    && (pid == 0 || e.productId == pid)) {
                return e;
            }
        }
        return null;
    }

    private static Map<String, String> readUevent(File file) {
        Map<String, String> map = new HashMap<>();
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    map.put(line.substring(0, eq), line.substring(eq + 1));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
        }
        return map;
    }

    /** 从规范路径中找出形如 1-2:1.2 的 USB 接口节点名。 */
    private static String findInterfaceComponent(String path) {
        String[] segs = path.split(File.separator);
        String found = null;
        for (String s : segs) {
            if (s.matches("\\d+-[\\d.]+:\\d+\\.\\d+")) {
                found = s;
            }
        }
        return found;
    }

    private static int parseInterfaceNumber(String component) {
        try {
            int dot = component.lastIndexOf('.');
            if (dot >= 0) {
                return Integer.parseInt(component.substring(dot + 1));
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    private static int parseHex(String s) {
        try {
            return Integer.parseInt(s, 16);
        } catch (Exception e) {
            return 0;
        }
    }
}
