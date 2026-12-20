package dev.nxnative.android;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 兼容性检查逻辑（纯 Java：ReadinessJvmTest 在 JVM 上运行测试）。
 */
final class Readiness {
    enum Status { PASS, WARNING, FAIL, INFO }

    static final class Req {
        final boolean required;
        final String fact, min, title, why;

        Req(boolean required, String fact, String min, String what) {
            this.required = required;
            this.fact = fact;
            this.min = min;
            int c = what.indexOf(": ");
            int cn = what.indexOf("：");
            if (c > 0 && (cn < 0 || c < cn)) {
                this.title = what.substring(0, c);
                this.why = what.substring(c + 2);
            } else if (cn > 0) {
                this.title = what.substring(0, cn);
                this.why = what.substring(cn + 1);
            } else {
                this.title = what;
                this.why = "";
            }
        }
    }

    static final class Check {
        final String title, message, fix, fact;
        final Status status;

        Check(String title, Status status, String message, String fix) { this(title, status, message, fix, null); }

        Check(String title, Status status, String message, String fix, String fact) {
            this.fact = fact;
            this.title = title;
            this.status = status;
            this.message = message;
            this.fix = fix;
        }

        @Override public String toString() { return "[" + status + "] " + title + ": " + message; }
    }

    /** 宿主运行所有游戏的基础环境要求 */
    static final List<Req> HOST = Collections.unmodifiableList(List.of(
            new Req(true, "android.sdk", "33", "Android 13 或更高版本：游戏运行需要此版本（应用本体支持 Android 12）"),
            new Req(true, "vk.instance", "1.3", "Vulkan 1.3 加载器：图形回放基于 Vulkan 1.3 编写"),
            new Req(true, "vk.api", "1.3", "Vulkan 1.3 GPU 驱动：图形回放基于 Vulkan 1.3 编写"),
            new Req(true, "queue.graphicsCompute", "1", "图形与计算队列：所有渲染指令都需提交至此队列"),
            new Req(true, "feature.timelineSemaphore", "1", "时间线信号量（Timeline Semaphores）：游戏同步栅栏基于此特性"),
            new Req(true, "feature.dynamicRendering", "1", "动态渲染（Dynamic Rendering）：所有渲染通道都通过它记录"),
            new Req(true, "ext.VK_KHR_swapchain", "1", "交换链（Swapchain）：缺少它将无法把画面输出到屏幕"),
            new Req(true, "ext.VK_KHR_map_memory2", "1", "Memory Map 2 扩展：固定地址内存映射需要它"),
            new Req(true, "ext.VK_EXT_map_memory_placed", "1", "固定地址内存映射（Placed Memory Maps）：需将显存映射到游戏指定地址，缺少时画面将无法绘制"),
            new Req(true, "feature.memoryMapPlaced", "1", "固定地址内存映射（Placed Memory Maps）：需将显存映射到游戏指定地址，缺少时画面将无法绘制"),
            new Req(true, "feature.descriptorBindingSampledImageUpdateAfterBind", "1", "纹理表（UpdateAfterBind）：游戏纹理池依赖该特性"),
            new Req(true, "feature.descriptorBindingPartiallyBound", "1", "纹理表（PartiallyBound）：游戏纹理池依赖该特性"),
            new Req(true, "feature.runtimeDescriptorArray", "1", "纹理表（RuntimeDescriptorArray）：游戏纹理池依赖该特性")));

    static List<Req> parseReqs(String table) {
        List<Req> out = new ArrayList<>();
        if (table == null) return out;
        for (String row : table.split(";")) {
            String[] c = row.split("\\|", -1);
            if (c.length < 4 || !(c[0].equals("required") || c[0].equals("degraded")) || c[1].isEmpty() || c[2].isEmpty()) continue;
            out.add(new Req(c[0].equals("required"), c[1].trim(), c[2].trim(), c[3].trim().isEmpty() ? c[1].trim() : c[3].trim()));
        }
        return out;
    }

    static Map<String, String> facts(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String l : text.split("\n")) {
            int eq = l.indexOf('=');
            if (eq > 0) out.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
        }
        return out;
    }

    static int compare(String a, String b) {
        String[] x = a.trim().split("\\."), y = b.trim().split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            double p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static double num(String s) {
        try {
            return s.startsWith("0x") || s.startsWith("0X") ? Long.parseLong(s.substring(2), 16) : Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static Map<String, String> merge(String vulkan, double ramGib, int sdk) {
        Map<String, String> f = facts(vulkan);
        if (vulkan == null && !f.containsKey("unchecked")) f.put("unchecked", "当前构建的宿主无法上报 GPU 特性");
        f.put("ram_gib", String.format(Locale.ROOT, "%.1f", ramGib));
        f.put("android.sdk", String.valueOf(sdk));
        return f;
    }

    static List<Check> evaluate(Map<String, String> facts, List<Req> game) {
        List<Check> out = new ArrayList<>();
        String err = facts.get("error"), unchecked = facts.get("unchecked");
        List<Req> all = new ArrayList<>(HOST);
        all.addAll(game);
        List<String> failed = new ArrayList<>(), seen = new ArrayList<>();
        for (Req r : all) {
            String have = facts.get(r.fact);
            boolean vulkan = !r.fact.equals("ram_gib") && !r.fact.startsWith("android.");
            if (have == null && vulkan && (err != null || unchecked != null)) {
                if (!seen.contains("error")) {
                    seen.add("error");
                    out.add(err != null ? new Check("GPU 特性", Status.FAIL, "无法使用当前 GPU 驱动（" + err + "）：游戏需要 Vulkan 1.3。", "driver")
                            : new Check("GPU 特性", Status.WARNING, "未检测到结果（" + unchecked + "）：尚无法确认此 GPU 是否满足游戏需求。", null));
                }
                continue;
            }
            if (!r.required && failed.contains(r.fact) || failed.contains("title " + r.title)) continue;
            String key = r.fact + " " + r.min + " " + r.title;
            if (seen.contains(key)) continue;
            seen.add(key);
            if ("1".equals(facts.get("memory.fdAlias")) && compare("1", r.min) >= 0 &&
                    (r.fact.equals("ext.VK_EXT_map_memory_placed") || r.fact.equals("feature.memoryMapPlaced") || r.fact.equals("ext.VK_KHR_map_memory2"))) {
                out.add(new Check(r.title, Status.PASS, "已通过实测的导出内存别名方式（memory.fdAlias=1）实现访客地址内存映射。", null));
                continue;
            }
            if (r.fact.equals("feature.memoryMapPlaced") && "0".equals(facts.get("memory.placedUsable"))) {
                out.add(new Check(r.title, Status.FAIL, "驱动声称支持固定地址内存映射，但实机重映射测试失败：" + facts.get("memory.placedProbe"), "driver", r.fact));
                failed.add(r.fact); failed.add("title " + r.title);
                continue;
            }
            boolean ok = have != null && compare(have, r.min) >= 0;
            String shown = have == null ? "未上报" : "当前为 " + have;
            if (ok) out.add(new Check(r.title, Status.PASS, "已支持（" + label(r.fact) + " " + have + "，需要 " + r.min + "）。", null));
            else {
                if (r.required) { failed.add(r.fact); failed.add("title " + r.title); }
                String why = r.why.isEmpty() ? "" : (r.why.substring(0, 1).toUpperCase(Locale.ROOT) + r.why.substring(1))
                        + (r.why.endsWith(".") || r.why.endsWith("。") ? " " : "。");
                String msg = (r.required ? "设备不支持此项；该游戏必须依赖此功能。" : "缺失此项：游戏可运行，但部分画面或特效可能降级。")
                        + why
                        + "（" + label(r.fact) + " " + shown + "，需要 " + r.min + "）";
                out.add(new Check(r.title, r.required ? Status.FAIL : Status.WARNING, msg, r.fact.equals("ram_gib") ? "memory" : "driver", r.fact));
            }
        }
        return out;
    }

    static Check status(String status) {
        if (status == null || status.isEmpty() || status.equals("playable")) return null;
        if (status.equals("bring-up"))
            return new Check("Android 适配状态", Status.WARNING, "该游戏仍在 Android 早期适配阶段：任何设备上都可能出现崩溃或画面异常。", null);
        return new Check("Android 适配状态", Status.INFO, status, null);
    }

    static String[] gameEnv(List<String> env, java.util.Set<String> skip) {
        List<String> out = new ArrayList<>();
        for (String kv : env) {
            int eq = kv.indexOf('=');
            if (eq > 0 && !skip.contains(kv.substring(0, eq).trim())) out.add(kv);
        }
        return out.toArray(new String[0]);
    }

    static List<String> unknownSwitches(List<String> lines, java.util.Set<String> known) {
        List<String> out = new ArrayList<>();
        for (String kv : lines) {
            int eq = kv.indexOf('=');
            String k = eq > 0 ? kv.substring(0, eq).trim() : "";
            if (k.startsWith("DM_") && !known.contains(k) && !out.contains(k)) out.add(k);
        }
        return out;
    }

    static String closest(String name, java.util.Set<String> known) {
        String best = null;
        int bd = 3;
        for (String k : known) {
            if (Math.abs(k.length() - name.length()) >= bd) continue;
            int d = edits(name, k);
            if (d < bd || d == bd && best != null && k.compareTo(best) < 0) { bd = d; best = k; }
        }
        return bd <= 2 ? best : null;
    }

    private static int edits(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    /** 无效开关的 [RED] 日志行（PlayerWords.forTesters 和 test_smooth_experience.py 依赖其固定英文前缀） */
    static String unknownLine(String name, String from, java.util.Set<String> known) {
        String near = closest(name, known);
        return "[RED] " + name + " (" + from + ") is not a switch of this build: nothing reads it" + (near != null ? "; did you mean " + near + "?" : "") + " (docs/env_switches.tsv lists the switches)";
    }

    static String[] driverEnv(List<String> env) {
        List<String> out = new ArrayList<>();
        for (String kv : env) if (kv.startsWith("DM_VK_DRIVER=") || kv.startsWith("DM_VK_HOOKDIR=")) out.add(kv);
        return out.toArray(new String[0]);
    }

    private static String label(String fact) {
        if (fact.equals("ram_gib")) return "内存(GiB):";
        if (fact.equals("android.sdk")) return "Android SDK";
        return fact + ":";
    }

    static boolean failed(List<Check> l, String fact) { for (Check c : l) if (fact.equals(c.fact)) return true; return false; }

    static boolean any(List<Check> l, Status s) { for (Check c : l) if (c.status == s) return true; return false; }

    static List<Check> of(List<Check> l, Status s) {
        List<Check> out = new ArrayList<>();
        for (Check c : l) if (c.status == s) out.add(c);
        return out;
    }

    static final long VENDOR_QUALCOMM = 0x5143;

    static boolean customDriversFit(Map<String, String> f) {
        String v = f == null ? null : f.get("gpu.vendor");
        if (v == null || v.isEmpty()) return true;
        try { return Long.decode(v.trim()) == VENDOR_QUALCOMM; } catch (NumberFormatException e) { return true; }
    }

    static String driverWord(Map<String, String> f) {
        if (f == null) return null;
        long v;
        try { v = Long.decode(f.getOrDefault("driver.version", "").trim()); } catch (NumberFormatException e) { return null; }
        switch (f.getOrDefault("driver.id", "").trim()) {
            case "8": return "Qualcomm " + ((v >> 12) & 0x3ff) + "." + (v & 0xfff);
            case "13": return "Turnip " + ((v >> 22) & 0x3ff) + "." + ((v >> 12) & 0x3ff) + "." + (v & 0xfff);
            default: return null;
        }
    }

    static String gpuName(String renderer) {
        if (renderer == null) return null;
        String s = renderer.replace("(TM)", "").replace("(R)", "").replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? null : s;
    }

    static String gpu(Map<String, String> f) {
        if (!f.containsKey("gpu.name")) return "GPU not reported" + (f.containsKey("error") ? " (" + f.get("error") + ")" : f.containsKey("unchecked") ? " (" + f.get("unchecked") + ")" : "");
        StringBuilder s = new StringBuilder(f.get("gpu.name"));
        s.append(", Vulkan ").append(f.getOrDefault("vk.api", "?"));
        s.append("; driver ").append(f.getOrDefault("driver.name", "?"));
        String info = f.getOrDefault("driver.info", "");
        if (!info.isEmpty()) s.append(" (").append(info).append(')');
        s.append(", driver ID ").append(f.getOrDefault("driver.id", "?")).append(", version ").append(f.getOrDefault("driver.version", "?"));
        String custom = f.getOrDefault("driver.custom", "");
        s.append(custom.isEmpty() ? ", the system's driver" : ", custom driver " + custom);
        return s.toString();
    }

    static String summary(String titleId, Map<String, String> f, List<Check> l) {
        StringBuilder s = new StringBuilder("[readiness] ").append(titleId).append(": ");
        s.append(any(l, Status.FAIL) ? "FAIL" : any(l, Status.WARNING) ? "WARN" : "PASS");
        s.append("; ").append(gpu(f)).append("; RAM ").append(f.get("ram_gib")).append(" GiB, Android SDK ").append(f.get("android.sdk"));
        for (Status st : new Status[] {Status.FAIL, Status.WARNING}) {
            List<Check> m = of(l, st);
            if (m.isEmpty()) continue;
            s.append("; ").append(st == Status.FAIL ? "missing (required): " : "missing (degraded): ");
            for (int i = 0; i < m.size(); i++) s.append(i == 0 ? "" : ", ").append(m.get(i).title);
        }
        return s.toString();
    }

    static String report(String header, Map<String, String> f, List<Check> l) {
        StringBuilder s = new StringBuilder(header).append('\n');
        s.append("GPU: ").append(gpu(f)).append('\n');
        s.append("RAM: ").append(f.get("ram_gib")).append(" GiB; Android SDK ").append(f.get("android.sdk")).append('\n');
        for (Check c : l) s.append(c).append('\n');
        s.append("-- facts --\n");
        for (Map.Entry<String, String> e : f.entrySet()) s.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        return s.toString();
    }
}
