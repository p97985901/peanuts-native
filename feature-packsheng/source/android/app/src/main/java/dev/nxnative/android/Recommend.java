package dev.nxnative.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 针对各游戏与手机硬件的推荐设置规则（纯 Java：RecommendJvmTest 在 JVM 上运行测试）。
 */
final class Recommend {
    private Recommend() {}

    static final String RES_PRESET = "res_preset", DRIVER = "driver", UPSCALER = "upscaler", HOLD60 = "hold60", FPS_CAP = "fps_cap", DRS = "drs",
            VEGETATION = "vegetation", SKIP_LAYERS = "skip_layers", PSO_ASYNC = "pso_async", OPTION = "option.";
    static final List<String> SETTINGS = Collections.unmodifiableList(Arrays.asList(RES_PRESET, DRIVER, UPSCALER, HOLD60, FPS_CAP, DRS, VEGETATION, SKIP_LAYERS, PSO_ASYNC));

    static final String[] UPSCALERS = {"nearest", "bilinear", "fsr1", "native", "sgsr1"};
    static final String[] DLSS_MODES = {"gsr2", "fsr1", "bilinear", "fsr3"};
    static final String[] DRS_VALUES = {"off", "80", "70", "60", "50", "40", "30"};
    static final String[] CAPS = {"own", "60", "30", "20", "15"};
    static final String[] PACE = {"60", "45", "40", "30", "20"};

    static final String SYSTEM = ":system";

    static final List<String> FACT_KEYS = Collections.unmodifiableList(Arrays.asList("gpu.vendor", "gpu.device", "driver.id", "driver.version", "vk.api"));
    static final List<String> FACT_PREFIXES = Collections.unmodifiableList(Arrays.asList("feature.", "ext.", "limit."));

    static boolean factAllowed(String k) {
        if (FACT_KEYS.contains(k)) return true;
        for (String p : FACT_PREFIXES) if (k.startsWith(p) && k.length() > p.length()) return true;
        return false;
    }

    static final class Row {
        final String match;
        final Map<String, String> set;
        Row(String match, Map<String, String> set) { this.match = match; this.set = set; }
        boolean driverRow() { return set.containsKey(DRIVER); }
        @Override public String toString() { return match + "|" + set; }
    }

    static List<Row> parse(String col) {
        List<Row> out = new ArrayList<>();
        if (col == null) return out;
        for (String r : col.split(";")) {
            int bar = r.indexOf('|');
            if (bar <= 0) continue;
            String match = r.substring(0, bar).trim();
            Map<String, String> set = new LinkedHashMap<>();
            for (String kv : r.substring(bar + 1).trim().split("\\s+")) {
                int eq = kv.indexOf('=');
                if (eq > 0 && eq < kv.length() - 1) set.put(kv.substring(0, eq), kv.substring(eq + 1));
            }
            if (!set.isEmpty() && (match.equals("any") || conditions(match) != null)) out.add(new Row(match, Collections.unmodifiableMap(set)));
        }
        return Collections.unmodifiableList(out);
    }

    private static final Pattern COND = Pattern.compile("([A-Za-z0-9_.]+)(?:&(0[xX][0-9a-fA-F]+|[0-9]+))?(!=|>=|<=|=|>|<)([0-9A-Za-z_.]+)");

    static List<String[]> conditions(String match) {
        List<String[]> out = new ArrayList<>();
        for (String c : match.split(",")) {
            Matcher m = COND.matcher(c.trim());
            if (!m.matches() || !factAllowed(m.group(1))) return null;
            out.add(new String[] {m.group(1), m.group(2) == null ? "" : m.group(2), m.group(3), m.group(4)});
        }
        return out.isEmpty() ? null : out;
    }

    static boolean known(Map<String, String> f) { return f != null && f.containsKey("gpu.vendor"); }

    static boolean matches(String match, Map<String, String> f) {
        if ("any".equals(match)) return true;
        List<String[]> cs = conditions(match);
        if (cs == null || !known(f)) return false;
        for (String[] c : cs) {
            String have = f.getOrDefault(c[0], "0");
            if (!c[1].isEmpty()) have = String.valueOf(num(have) & num(c[1]));
            int k = Readiness.compare(have, c[3]);
            boolean ok;
            switch (c[2]) {
                case "=": ok = k == 0; break;
                case "!=": ok = k != 0; break;
                case ">=": ok = k >= 0; break;
                case "<=": ok = k <= 0; break;
                case ">": ok = k > 0; break;
                default: ok = k < 0; break;
            }
            if (!ok) return false;
        }
        return true;
    }

    private static long num(String s) {
        s = s.trim();
        try { return s.startsWith("0x") || s.startsWith("0X") ? Long.parseLong(s.substring(2), 16) : Long.parseLong(s); } catch (NumberFormatException e) { return 0; }
    }

    static Map<String, String> values(List<Row> rows, Map<String, String> facts) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Row r : rows) if (!r.driverRow() && matches(r.match, facts)) out.putAll(r.set);
        return out;
    }

    static String driver(List<Row> rows, Map<String, String> systemFacts) {
        String out = null;
        for (Row r : rows) if (r.driverRow() && matches(r.match, systemFacts)) out = r.set.get(DRIVER);
        return out;
    }

    static String resolveDriver(String want, Map<String, String> systemFacts, Map<String, Map<String, String>> installed, String prefer) {
        if (want == null) return null;
        if (want.equals("system")) return SYSTEM;
        if (known(systemFacts) && want.equals(systemFacts.get("driver.id"))) return SYSTEM;
        if (prefer != null && installed.containsKey(prefer) && want.equals(idOf(installed.get(prefer)))) return prefer;
        for (Map.Entry<String, Map<String, String>> e : installed.entrySet()) if (want.equals(idOf(e.getValue()))) return e.getKey();
        return null;
    }

    private static String idOf(Map<String, String> f) { return known(f) ? f.get("driver.id") : null; }

    static String keep(String vulkan) {
        Map<String, String> f = Readiness.facts(vulkan);
        if (!known(f)) return "";
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, String> e : f.entrySet()) if (factAllowed(e.getKey())) s.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        return s.toString();
    }

    static String glFacts(String vendor, String version) {
        String v = vendor == null ? "" : vendor.trim().toLowerCase(java.util.Locale.ROOT), ver = version == null ? "" : version;
        long id = v.contains("qualcomm") ? 0x5143 : v.equals("arm") || v.startsWith("arm ") ? 0x13B5 : v.contains("imagination") ? 0x1010 : v.contains("samsung") ? 0x144D : 0;
        if (id == 0) return "";
        StringBuilder s = new StringBuilder("gpu.vendor=0x").append(Long.toHexString(id)).append('\n');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("V@0*(\\d+)\\.(\\d+)").matcher(ver);
        if (ver.contains("Mesa")) { if (id == 0x5143) s.append("driver.id=13\n"); }
        else if (id == 0x5143 && m.find()) {
            long minor = Long.parseLong(m.group(1)), patch = Long.parseLong(m.group(2));
            if (minor < 1024 && patch < 4096) s.append("driver.id=8\ndriver.version=0x").append(Long.toHexString(0x80000000L | minor << 12 | patch)).append('\n');
        } else if (id == 0x13B5) s.append("driver.id=9\n");
        return s.toString();
    }

    static String probedChoice(String line, String own, String ownChoice) {
        if (java.util.Objects.equals(line, own)) return ownChoice;
        if (line != null && line.startsWith("DM_VK_DRIVER=")) {
            String v = line.substring("DM_VK_DRIVER=".length()).trim();
            if (v.isEmpty() || v.equalsIgnoreCase("system")) return SYSTEM;
        }
        return null;
    }

    static int index(String[] values, String v) { return v == null ? -1 : Arrays.asList(values).indexOf(v); }

    static boolean bool(String v, boolean dflt) { return "on".equals(v) ? true : "off".equals(v) ? false : dflt; }
    static String onOff(boolean on) { return on ? "on" : "off"; }

    static Integer cap(String v, boolean limited) {
        if (limited) { int i = index(PACE, v); return i < 0 ? null : i == 0 ? 0 : Integer.parseInt(v); }
        int i = index(CAPS, v);
        return i < 0 ? null : i == 0 ? 0 : Integer.parseInt(v);
    }
    static String capName(int stored, boolean limited) {
        if (limited) return stored == -2 ? "own" : stored <= 0 ? "60" : String.valueOf(stored);
        return stored == 0 ? "own" : stored < 0 ? "unset" : String.valueOf(stored);
    }

    static List<String> prefKeys(String setting, boolean dlss) {
        switch (setting) {
            case RES_PRESET: return Arrays.asList("res_preset", "window", "scene_res");
            case DRIVER: return Collections.singletonList("gpu_driver");
            case UPSCALER: return Collections.singletonList(dlss ? "dlss_mode" : "ndsr_choice2");
            case HOLD60: return Collections.singletonList("hold60");
            case FPS_CAP: return Collections.singletonList("fps_cap");
            case DRS: return Collections.singletonList("drs2");
            case VEGETATION: return Collections.singletonList("full_vegetation");
            case SKIP_LAYERS: return Collections.singletonList("vk_skip_layers");
            case PSO_ASYNC: return Collections.singletonList("vk_pso_async");
            default: return setting.startsWith(OPTION) ? Collections.singletonList("opt_" + setting.substring(OPTION.length())) : Collections.emptyList();
        }
    }

    /** 游戏设置中的项名称 */
    static String label(String setting) {
        switch (setting) {
            case RES_PRESET: return "分辨率";
            case DRIVER: return "GPU 驱动";
            case UPSCALER: return "超分缩放";
            case HOLD60: return "锁定 60 帧";
            case FPS_CAP: return "帧率上限";
            case DRS: return "动态分辨率";
            case VEGETATION: return "完整植被";
            case SKIP_LAYERS: return "隐藏图层跳过";
            case PSO_ASYNC: return "后台管线编译";
            default: return setting;
        }
    }

    static final class State {
        final String setting, label, value, recommended;
        final boolean own;
        State(String setting, String label, String value, boolean own, String recommended) {
            this.setting = setting; this.label = label; this.value = value; this.own = own; this.recommended = recommended;
        }
        String source() { return Recommend.source(own, recommended); }
        boolean changed() { return Recommend.changed(own, value, recommended); }
    }

    static String logLine(List<State> states) {
        StringBuilder s = new StringBuilder("[nxlaunch] settings:");
        for (int i = 0; i < states.size(); i++) { State st = states.get(i); s.append(i == 0 ? " " : ", ").append(entry(st.label, st.value, st.source())); }
        return s.toString();
    }

    static String line(List<State> states, java.util.function.BiFunction<String, String, String> name) {
        StringBuilder s = new StringBuilder();
        for (State st : states) if (st.recommended != null) s.append(s.length() == 0 ? "" : " · ").append(name.apply(st.setting, st.recommended));
        return s.length() == 0 ? null : s.toString();
    }

    static int changedCount(List<State> states) { int n = 0; for (State st : states) if (st.changed()) n++; return n; }

    static String changedLine(int n) { return n <= 0 ? null : "你已更改其中 " + n + " 项。"; }

    static String tag(State st) { return st == null || st.recommended == null ? null : st.changed() ? "已更改" : "推荐"; }

    static String source(boolean own, String recommended) { return own ? "yours" : recommended != null ? "recommended" : "default"; }

    static <T> T effective(T own, T recommended, T dflt) { return own != null ? own : recommended != null ? recommended : dflt; }

    static boolean changed(boolean own, String current, String recommended) { return own && recommended != null && !recommended.equals(current); }

    static String entry(String label, String value, String source) { return label + " " + value + " (" + source + ")"; }
}
