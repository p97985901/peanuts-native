package dev.peanuts.mods;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A deliberately bounded native port of the TotK/UltraCam optimizer's INI path. It writes only reviewed keys in Main.ini,
 * preserves unrelated INI content, stores values in the active mod profile, keeps a one-step rollback, and never modifies game binaries.
 */
public final class TotkOptimizer {
    private TotkOptimizer() {}

    public static final String TITLE_ID = "0100F2C0115B6000";
    public static final int GAME_BANANA_ID = 7617;
    private static final String OPTION_NAMESPACE = "PeanutsNative-TOTK-Optimizer";
    private static final String CONFIG_RELATIVE = "UltraCam/TOTK/Config";
    private static final String OUTPUT = "Main.ini";
    private static final String ROLLBACK_DIR = ".peanuts-optimizer-rollback";
    private static final String LOG = "optimizer-log.txt";
    private static final int MAX_INI_BYTES = 1024 * 1024;

    public enum Kind { BOOLEAN, INTEGER, DECIMAL, ENUM }

    public static final class Option {
        public final String id, label, description, section, key;
        public final Kind kind;
        public final String defaultValue;
        public final double min, max, step;
        public final List<String> choices;
        Option(String id, String label, String description, String section, String key, Kind kind, String defaultValue,
               double min, double max, double step, String... choices) {
            this.id = id; this.label = label; this.description = description; this.section = section; this.key = key;
            this.kind = kind; this.defaultValue = defaultValue; this.min = min; this.max = max; this.step = step;
            this.choices = Arrays.asList(choices);
        }
        public boolean isBoolean() { return kind == Kind.BOOLEAN; }
        public boolean isChoice() { return kind == Kind.ENUM; }
    }

    private static final List<Option> OPTIONS = List.of(
            new Option("maxfps", "游戏帧率上限", "UltraCam FPS 配置；请按设备性能选择。", "FPS", "MaxFPS", Kind.DECIMAL, "60", 20, 240, 5),
            new Option("menufps", "菜单帧率上限", "主菜单帧率上限。", "FPS", "MenuFPS", Kind.DECIMAL, "30", 30, 120, 5),
            new Option("dynamicfps", "动态帧率", "启用 UltraCam 动态帧率模式。", "FPS", "DynamicFPS", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("legacy120", "允许旧版 120+ FPS 模式", "仅在 UltraCam/游戏版本支持时启用。", "FPS", "AllowLegacyPast120FPS", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("forcelock", "强制帧率锁定", "使用 UltraCam 的帧率锁定选项。", "FPS", "AlwaysForceFrameLock", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("capdeltatime", "按帧率限制 DeltaTime", "保持游戏时间步长与所选帧率一致。", "FPS", "CapDeltaTimeToFPS", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("fov", "视野角度（FOV）", "UltraCam Features/Fov，单位由游戏配置解释。", "Features", "Fov", Kind.DECIMAL, "50", 20, 120, 5),
            new Option("fxaa", "FXAA", "抗锯齿配置。", "Graphics", "FXAA", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("fsr", "FSR", "UltraCam/游戏版本支持时启用 FSR。", "Graphics", "FSR", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("dynamicresolution", "动态分辨率", "UltraCam 动态分辨率配置。", "Graphics", "DynamicResolution", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("aspectratio", "画面比例", "使用 UltraCam 的画面比例算法；超宽比例可能裁切画面。", "Resolution", "AspectRatio", Kind.ENUM, "{16.00, 9.00}", 0, 0, 0,
                    "{16.00, 9.00}", "{16.00, 10.00}", "{21.00, 9.00}", "{21.50, 9.00}", "{32.00, 9.00}", "{4.00, 3.00}", "{1.00, 1.00}", "{9.00, 16.00}"),
            new Option("dockedresolution", "底座模式渲染分辨率", "高分辨率可能需要更多显存；先确认设备与模拟器设置。", "Resolution", "Docked", Kind.ENUM, "{1920.00, 1080.00}", 0, 0, 0,
                    "{1280.00, 720.00}", "{1600.00, 900.00}", "{1920.00, 1080.00}", "{2560.00, 1440.00}", "{3840.00, 2160.00}", "{5120.00, 2880.00}", "{6144.00, 3456.00}", "{7680.00, 4320.00}", "{10240.00, 4320.00}"),
            new Option("handheldresolution", "掌机模式渲染分辨率", "高分辨率可能需要更多显存；先确认设备与模拟器设置。", "Resolution", "Handheld", Kind.ENUM, "{1280.00, 720.00}", 0, 0, 0,
                    "{1280.00, 720.00}", "{1600.00, 900.00}", "{1920.00, 1080.00}", "{2560.00, 1440.00}", "{3840.00, 2160.00}", "{5120.00, 2880.00}", "{6144.00, 3456.00}", "{7680.00, 4320.00}", "{10240.00, 4320.00}"),
            new Option("forcedocked", "强制底座模式", "启用 UltraCam 的 ForceDocked 配置。", "Resolution", "ForceDocked", Kind.BOOLEAN, "false", 0, 1, 1),
            new Option("shadows", "阴影贴图分辨率", "更高值需要更多显存与带宽。", "Resolution", "Shadows", Kind.ENUM, "1024", 0, 0, 0, "512", "1024", "2048", "4096", "8192"),
            new Option("lensflare", "镜头光晕", "UltraCam/游戏版本支持时控制镜头光晕。", "Shaders", "Lensflare", Kind.BOOLEAN, "true", 0, 1, 1),
            new Option("depthoffield", "景深", "UltraCam/游戏版本支持时控制景深效果。", "Shaders", "DepthOfField", Kind.BOOLEAN, "true", 0, 1, 1)
    );

    /** Reviewed subset matching keys/types in TKMM's TotK optimizer Options.json; options outside this allowlist are intentionally not emitted. */
    public static List<Option> options() { return OPTIONS; }

    public static Map<String, String> profileValues(File modsRoot, String titleId) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Option o : OPTIONS) values.put(o.id, safeValue(o, ModProfiles.option(modsRoot, titleId, OPTION_NAMESPACE, o.id, o.defaultValue)));
        return values;
    }

    public static String safeValue(Option option, String value) { return valid(option, value) ? value : option.defaultValue; }

    /** Save the active profile's values and patch only our allowlisted Main.ini keys, keeping an atomic one-step rollback snapshot. */
    public static synchronized void apply(File modsRoot, String titleId, File sdcardRoot, Map<String, String> values) throws IOException {
        if (!TITLE_ID.equalsIgnoreCase(titleId)) throw new IOException("TotK 优化器只适用于《王国之泪》");
        Map<String, String> safe = new LinkedHashMap<>();
        for (Option option : OPTIONS) {
            String value = values == null ? null : values.get(option.id);
            if (value == null) value = ModProfiles.option(modsRoot, titleId, OPTION_NAMESPACE, option.id, option.defaultValue);
            if (!valid(option, value)) throw new IOException("选项值超出支持范围：" + option.label);
            safe.put(option.id, value);
        }
        if (modsRoot == null || sdcardRoot == null) throw new IOException("游戏 SD 卡目录不可用");
        File configDir = secureConfigDir(sdcardRoot);
        if (!configDir.isDirectory() && !configDir.mkdirs()) throw new IOException("无法创建 UltraCam 配置目录");
        File target = new File(configDir, OUTPUT);
        if (Files.isSymbolicLink(target.toPath())) throw new IOException("拒绝覆盖指向其他位置的符号链接");
        if (target.exists() && !target.isFile()) throw new IOException("Main.ini 不是普通文件，已拒绝改写");
        byte[] original = target.isFile() ? readBounded(target, MAX_INI_BYTES) : null;
        String existing = original == null ? "" : decodeUtf8(original);
        String updated = patchIni(existing, toIniValues(safe));
        File rollback = new File(configDir, ROLLBACK_DIR);
        if (Files.isSymbolicLink(rollback.toPath())) throw new IOException("拒绝写入指向其他位置的回退目录");
        if (!rollback.isDirectory() && !rollback.mkdirs()) throw new IOException("无法建立回退目录");
        if (!rollback.getCanonicalFile().toPath().startsWith(configDir.getCanonicalFile().toPath())) throw new IOException("回退目录路径越界");
        File previous = new File(rollback, OUTPUT);
        File absent = new File(rollback, "was-absent");
        if (Files.isSymbolicLink(previous.toPath()) || Files.isSymbolicLink(absent.toPath())) throw new IOException("拒绝写入符号链接回退文件");
        if (original != null) {
            writeAtomicBytes(previous, original);
            Files.deleteIfExists(absent.toPath());
        } else {
            Files.deleteIfExists(previous.toPath());
            writeAtomicBytes(absent, new byte[]{'1'});
        }
        writeAtomic(target, updated);
        try {
            ModProfiles.setOptions(modsRoot, titleId, OPTION_NAMESPACE, safe);
        } catch (IOException | RuntimeException e) {
            try {
                if (original == null) Files.deleteIfExists(target.toPath());
                else writeAtomicBytes(target, original);
            } catch (IOException restore) { e.addSuppressed(restore); }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("无法保存优化器方案选项：" + e.getMessage(), e);
        }
        appendLog(configDir, "APPLY", safe);
    }

    public static synchronized boolean canRollback(File sdcardRoot) {
        try {
            File dir = secureConfigDir(sdcardRoot);
            File rollback = new File(dir, ROLLBACK_DIR);
            File previous = new File(rollback, OUTPUT), absent = new File(rollback, "was-absent");
            return !Files.isSymbolicLink(rollback.toPath()) && !Files.isSymbolicLink(previous.toPath()) && !Files.isSymbolicLink(absent.toPath())
                    && (previous.isFile() || absent.isFile());
        } catch (IOException e) { return false; }
    }

    /** Restore the exact last pre-apply Main.ini, or remove the generated file if it did not exist before the last apply. */
    public static synchronized void rollback(File sdcardRoot) throws IOException {
        File configDir = secureConfigDir(sdcardRoot);
        File rollback = new File(configDir, ROLLBACK_DIR);
        if (Files.isSymbolicLink(rollback.toPath())) throw new IOException("拒绝读取指向其他位置的回退目录");
        if (!rollback.isDirectory() || !rollback.getCanonicalFile().toPath().startsWith(configDir.getCanonicalFile().toPath())) throw new IOException("回退目录不可用或路径越界");
        File previous = new File(rollback, OUTPUT);
        File absent = new File(rollback, "was-absent");
        File target = new File(configDir, OUTPUT);
        if (Files.isSymbolicLink(previous.toPath()) || Files.isSymbolicLink(absent.toPath())) throw new IOException("拒绝读取符号链接回退文件");
        if (Files.isSymbolicLink(target.toPath())) throw new IOException("拒绝覆盖指向其他位置的符号链接");
        if (target.exists() && !target.isFile()) throw new IOException("Main.ini 不是普通文件，已拒绝回退");
        if (previous.isFile()) writeAtomicBytes(target, readBounded(previous, MAX_INI_BYTES));
        else if (absent.isFile()) Files.deleteIfExists(target.toPath());
        else throw new IOException("没有可用的优化器回退点");
        Files.deleteIfExists(previous.toPath());
        Files.deleteIfExists(absent.toPath());
        appendLog(configDir, "ROLLBACK", null);
    }

    /** A platform-neutral INI patcher: preserves unrelated lines/keys, replaces all duplicate allowlisted assignments, and adds missing keys. */
    public static String patchIni(String input, Map<String, Map<String, String>> updates) throws IOException {
        String source = input == null ? "" : input;
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        String normalized = source.replace("\r\n", "\n").replace('\r', '\n');
        List<String> lines = new ArrayList<>(Arrays.asList(normalized.split("\n", -1)));
        Map<String, Map<String, String>> pending = new LinkedHashMap<>();
        Map<String, Map<String, String>> keyNames = new LinkedHashMap<>();
        Map<String, String> sectionNames = new LinkedHashMap<>();
        Map<String, java.util.Set<String>> written = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> section : updates.entrySet()) {
            Map<String, String> copy = new LinkedHashMap<>(), names = new LinkedHashMap<>();
            for (Map.Entry<String, String> value : section.getValue().entrySet()) {
                String key = value.getKey().toLowerCase(Locale.ROOT);
                copy.put(key, value.getValue());
                names.put(key, value.getKey());
            }
            String normalizedSection = section.getKey().toLowerCase(Locale.ROOT);
            pending.put(normalizedSection, copy);
            keyNames.put(normalizedSection, names);
            sectionNames.put(normalizedSection, section.getKey());
            written.put(normalizedSection, new java.util.HashSet<>());
        }
        List<String> output = new ArrayList<>();
        String current = null;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length() > 2) {
                appendMissing(output, current, pending, keyNames, written);
                current = trimmed.substring(1, trimmed.length() - 1).trim().toLowerCase(Locale.ROOT);
                output.add(line);
                continue;
            }
            Map<String, String> values = current == null ? null : pending.get(current);
            int eq = line.indexOf('=');
            if (values != null && eq > 0) {
                String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String value = values.get(key);
                if (value != null) {
                    output.add(replaceValue(line, eq, value));
                    written.get(current).add(key);
                    continue;
                }
            }
            output.add(line);
        }
        appendMissing(output, current, pending, keyNames, written);
        for (Map.Entry<String, Map<String, String>> section : pending.entrySet()) {
            java.util.Set<String> done = written.get(section.getKey());
            boolean hasMissing = false;
            for (String key : section.getValue().keySet()) if (!done.contains(key)) hasMissing = true;
            if (!hasMissing) continue;
            if (!output.isEmpty() && !output.get(output.size() - 1).isEmpty()) output.add("");
            output.add("[" + sectionNames.get(section.getKey()) + "]");
            for (Map.Entry<String, String> value : section.getValue().entrySet()) if (!done.contains(value.getKey()))
                output.add(keyNames.get(section.getKey()).get(value.getKey()) + " = " + value.getValue());
            done.addAll(section.getValue().keySet());
        }
        String result = String.join("\n", output);
        return result.endsWith("\n") ? result.replace("\n", newline) : (result + "\n").replace("\n", newline);
    }

    private static void appendMissing(List<String> output, String section, Map<String, Map<String, String>> pending,
                                     Map<String, Map<String, String>> keyNames, Map<String, java.util.Set<String>> written) {
        if (section == null || !pending.containsKey(section)) return;
        Map<String, String> values = pending.get(section);
        java.util.Set<String> done = written.get(section);
        boolean hasMissing = false;
        for (String key : values.keySet()) if (!done.contains(key)) hasMissing = true;
        if (!hasMissing) return;
        for (Map.Entry<String, String> value : values.entrySet()) if (!done.contains(value.getKey())) {
            output.add(keyNames.get(section).get(value.getKey()) + " = " + value.getValue());
            done.add(value.getKey());
        }
    }

    private static String replaceValue(String line, int eq, String value) {
        String after = line.substring(eq + 1);
        int hash = after.indexOf('#'), semicolon = after.indexOf(';');
        int comment = hash < 0 ? semicolon : semicolon < 0 ? hash : Math.min(hash, semicolon);
        String suffix = comment >= 0 ? " " + after.substring(comment).trim() : "";
        String left = line.substring(0, eq);
        int indent = 0;
        while (indent < left.length() && Character.isWhitespace(left.charAt(indent))) indent++;
        return left.substring(0, indent) + left.substring(indent).trim() + " = " + value + suffix;
    }

    private static Map<String, Map<String, String>> toIniValues(Map<String, String> values) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (Option option : OPTIONS) {
            String raw = values.get(option.id);
            String value;
            if (option.kind == Kind.BOOLEAN) value = Boolean.parseBoolean(raw) ? "On" : "Off";
            else value = raw;
            out.computeIfAbsent(option.section, k -> new LinkedHashMap<>()).put(option.key, value);
        }
        return out;
    }

    private static boolean valid(Option option, String value) {
        if (value == null || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) return false;
        switch (option.kind) {
            case BOOLEAN: return "true".equals(value) || "false".equals(value);
            case INTEGER:
                try { int n = Integer.parseInt(value); return n >= option.min && n <= option.max; }
                catch (NumberFormatException e) { return false; }
            case DECIMAL:
                try {
                    double n = Double.parseDouble(value);
                    if (!Double.isFinite(n) || n < option.min || n > option.max) return false;
                    if (option.step > 0 && Math.abs((n - option.min) / option.step - Math.rint((n - option.min) / option.step)) > 0.0001) return false;
                    return true;
                } catch (NumberFormatException e) { return false; }
            case ENUM: return option.choices.contains(value);
            default: return false;
        }
    }

    private static File secureConfigDir(File sdcardRoot) throws IOException {
        if (sdcardRoot == null) throw new IOException("游戏 SD 卡目录不可用");
        if (Files.isSymbolicLink(sdcardRoot.toPath())) throw new IOException("游戏 SD 卡根目录不能是符号链接");
        File sd = sdcardRoot.getCanonicalFile();
        File cursor = sd;
        for (String part : CONFIG_RELATIVE.split("/")) {
            cursor = new File(cursor, part);
            if (Files.isSymbolicLink(cursor.toPath())) throw new IOException("拒绝沿符号链接访问 UltraCam 配置目录");
            File canonical = cursor.getCanonicalFile();
            if (!canonical.toPath().startsWith(sd.toPath())) throw new IOException("配置路径超出游戏 SD 卡目录");
            cursor = canonical;
        }
        return cursor;
    }

    private static byte[] readBounded(File file, int maxBytes) throws IOException {
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("拒绝读取符号链接：" + file.getName());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[32 * 1024];
        try (InputStream in = Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (n == 0) continue;
                if (out.size() + n > maxBytes) throw new IOException(file.getName() + " 超过安全大小上限");
                out.write(buffer, 0, n);
            }
        }
        return out.toByteArray();
    }

    private static String decodeUtf8(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) { throw new IOException("Main.ini 不是严格 UTF-8 文本，已拒绝覆盖", e); }
    }

    private static void writeAtomic(File target, String content) throws IOException {
        writeAtomicBytes(target, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeAtomicBytes(File target, byte[] content) throws IOException {
        File parent = target.getParentFile();
        if (parent == null || !parent.isDirectory()) throw new IOException("无法创建原子写入目录");
        File tmp = Files.createTempFile(parent.toPath(), target.getName() + ".", ".tmp").toFile();
        try {
            Files.write(tmp.toPath(), content);
            try { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp.toPath()); }
    }

    private static void appendLog(File configDir, String action, Map<String, String> values) {
        try {
            File log = new File(configDir, LOG);
            if (Files.isSymbolicLink(log.toPath())) return;
            if (log.length() > 512 * 1024) {
                File old = new File(configDir, LOG + ".1");
                Files.move(log.toPath(), old.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            StringBuilder b = new StringBuilder(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()))
                    .append("\t").append(action).append('\n');
            if (values != null) for (Map.Entry<String, String> e : values.entrySet()) b.append("  ").append(e.getKey()).append("=").append(e.getValue()).append('\n');
            Files.write(log.toPath(), b.toString().getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) { /* a failure to append an optional log must not invalidate a successful atomic config write */ }
    }
}
