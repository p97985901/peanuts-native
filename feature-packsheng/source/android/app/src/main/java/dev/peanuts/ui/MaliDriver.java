package dev.peanuts.ui;

import java.util.Map;

/**
 * Placed memory maps on an Arm GPU (Mali, Immortalis; GitHub issues #20 and #262). Arm's own driver has neither VK_KHR_map_memory2 nor
 * VK_EXT_map_memory_placed, so on these phones System is no way out of a missing placed map: only a PanVK build that has them is, and not every
 * PanVK build does (on Arm's kbase kernel driver a build needs its own way to place memory). The start-up notice (GameActivity.readinessDecide) and
 * the GPU driver page take their words from here. No Android classes, so it runs on the JVM.
 */
public final class MaliDriver {
    private MaliDriver() {}

    /** Arm's PCI vendor ID, as VkPhysicalDeviceProperties.vendorID reports it (gpu.vendor); PanVK reports it too */
    static final long VENDOR_ARM = 0x13b5;

    /** Whether the readiness facts are an Arm GPU's: its vendor ID, else its name */
    public static boolean arm(Map<String, String> f) {
        if (f == null) return false;
        String v = f.get("gpu.vendor");
        if (v != null && !v.trim().isEmpty()) {
            try { return Long.decode(v.trim()) == VENDOR_ARM; } catch (NumberFormatException e) { /* the name decides */ }
        }
        return DriverMatch.MALI.equals(DriverMatch.family(f.get("gpu.name")));
    }

    /**
     * The start-up notice's words after "Missing: ..." when placed memory maps are missing on an Arm GPU. driver: the picked driver's name, null for
     * System; f: the check's facts, whose driver.custom names the custom driver that really ran (empty: it did not load, and Android's driver ran).
     * Never "Pick System": the phone's own driver lacks them as well.
     */
    public static String advice(String driver, Map<String, String> f) {
        String where = "设置 › GPU 驱动 › 添加驱动";
        if (driver == null)
            return "。\n\n手机自带的 Mali 驱动不支持固定地址内存映射（placed memory maps），因此游戏虽在运行但画面将完全黑屏。"
                    + "请安装支持该特性的 PanVK 驱动（前往" + where + "）并在那里或本游戏的“游戏设置”中选用它。";
        boolean loaded = f != null && f.containsKey("gpu.name") && !f.getOrDefault("driver.custom", "").isEmpty();
        if (!loaded && f != null && f.containsKey("gpu.name"))
            return "。\n\n所选 GPU 驱动（" + driver + "）未能加载，因此实际运行的是手机自带的 Mali 驱动，而它不支持固定地址内存映射，"
                    + "导致游戏运行中画面黑屏。请改试其他 PanVK 构建版本（前往" + where + "），在那里或本游戏的“游戏设置”中切换。";
        return "。\n\n使用此 GPU 驱动（" + driver + "）时无法绘制画面，游戏运行时会保持黑屏。"
                + "手机自带的 Mali 驱动同样不支持固定地址内存映射。请改选支持该特性的 PanVK 构建版本（前往" + where + "），"
                + "在那里或本游戏的“游戏设置”中进行设置。";
    }

    /** The GPU driver page's hint under Add a driver on a Mali or Immortalis phone */
    static String hint() {
        return "游戏需要支持固定地址内存映射的 PanVK 构建版本，但并非所有版本都具备该支持。请查阅对应你 GPU 型号的发布说明。";
    }
}
