package dev.peanuts.mods;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A reversible-by-deletion, explicit INI-only merge for same-path RomFS conflicts. Sources are never changed;
 * unknown syntax, malformed UTF-8, oversized input, and non-INI formats are refused without writing anything.
 */
public final class ModMerger {
    private ModMerger() {}
    private static final int MAX_FILES = 8;
    private static final int MAX_FILE_BYTES = 256 * 1024;
    private static final int MAX_TOTAL_BYTES = 1024 * 1024;
    private static final int MAX_CANDIDATES = 64;
    private static final String TOTK_TITLE_ID = "0100F2C0115B6000";

    public static final class Candidate {
        public final String virtualPath;
        public final String relativePath;
        public final List<String> sourceFolders;
        public final List<String> sourceNames;
        public final List<String> sourceDigests;
        public final int conflictingKeys;
        public final String mergedText;
        public final String log;
        Candidate(String virtualPath, String relativePath, List<String> sourceFolders, List<String> sourceNames, List<String> sourceDigests,
                  int conflictingKeys, String mergedText, String log) {
            this.virtualPath = virtualPath; this.relativePath = relativePath; this.sourceFolders = sourceFolders; this.sourceNames = sourceNames;
            this.sourceDigests = sourceDigests; this.conflictingKeys = conflictingKeys; this.mergedText = mergedText; this.log = log;
        }
    }

    public static final class Preview {
        public final List<Candidate> supported;
        public final List<String> refused;
        Preview(List<Candidate> supported, List<String> refused) { this.supported = supported; this.refused = refused; }
    }

    private static final class Value {
        final String key;
        final String value;
        final String source;
        Value(String key, String value, String source) { this.key = key; this.value = value; this.source = source; }
    }

    /** Compatibility overload for the TotK-only INI workflow. Candidate generation reads files only. */
    public static Preview preview(List<ModStore.Mod> mods, ModConflicts.Report conflicts) {
        return preview(TOTK_TITLE_ID, mods, conflicts);
    }

    /** Candidate generation reads files only; the restricted config merge is deliberately not offered for other games. */
    public static Preview preview(String titleId, List<ModStore.Mod> mods, ModConflicts.Report conflicts) {
        Map<String, ModStore.Mod> byFolder = new HashMap<>();
        for (ModStore.Mod m : mods) byFolder.put(m.dir.getName(), m);
        List<Candidate> supported = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        int considered = 0;
        for (ModConflicts.Collision collision : conflicts.collisions) {
            if (!"RomFS".equals(collision.category) || !collision.path.toLowerCase(Locale.ROOT).endsWith(".ini")) continue;
            if (!TOTK_TITLE_ID.equalsIgnoreCase(titleId)) {
                if (refused.size() < MAX_CANDIDATES) refused.add(collision.path + "：受限 INI 合并仅支持《王国之泪》");
                continue;
            }
            if (considered++ >= MAX_CANDIDATES) {
                refused.add("已达到 " + MAX_CANDIDATES + " 个候选项上限；其余 INI 冲突仅报告，不读取或合并。");
                break;
            }
            try { supported.add(build(collision, byFolder)); }
            catch (IOException e) { refused.add(collision.path + "：" + e.getMessage()); }
        }
        return new Preview(supported, refused);
    }

    private static Candidate build(ModConflicts.Collision collision, Map<String, ModStore.Mod> byFolder) throws IOException {
        if (collision.mods.size() < 2 || collision.mods.size() > MAX_FILES) throw new IOException("涉及模组数量超出 2–" + MAX_FILES + " 个的安全范围");
        String virtual = collision.path;
        if (!virtual.startsWith("romfs/")) throw new IOException("不是 RomFS 相对路径");
        String rel = virtual.substring("romfs/".length());
        validateRelativePath(rel);
        Map<String, Map<String, Value>> merged = new LinkedHashMap<>();
        List<String> folders = new ArrayList<>(), names = new ArrayList<>(), digests = new ArrayList<>();
        List<String> log = new ArrayList<>();
        log.add("星战花生 INI merge · read-only sources · first profile priority wins per key");
        log.add("Path: " + oneLine(virtual));
        int total = 0, conflicts = 0;
        for (ModConflicts.Participant participant : collision.mods) {
            ModStore.Mod mod = byFolder.get(participant.folder);
            if (mod == null || !mod.enabled) throw new IOException("来源模组已缺失或当前未启用");
            File source = safeSource(mod, rel);
            if (!source.isFile()) throw new IOException("来源文件缺失或不是普通文件：" + oneLine(mod.name));
            byte[] bytes = readBounded(source, MAX_FILE_BYTES);
            if ((total += bytes.length) > MAX_TOTAL_BYTES) throw new IOException("INI 超过 256 KiB/文件或 1 MiB 总大小上限");
            String text = decode(bytes);
            Map<String, Map<String, String>> parsed = parse(text);
            String digest = sha256(bytes);
            folders.add(mod.dir.getName()); names.add(mod.name); digests.add(digest);
            log.add("Source priority " + (participant.order + 1) + ": " + oneLine(mod.name) + " (" + digest + ")");
            for (Map.Entry<String, Map<String, String>> section : parsed.entrySet()) {
                Map<String, Value> target = merged.computeIfAbsent(section.getKey(), k -> new LinkedHashMap<>());
                for (Map.Entry<String, String> entry : section.getValue().entrySet()) {
                    String key = entry.getKey().toLowerCase(Locale.ROOT);
                    Value old = target.get(key);
                    if (old == null) target.put(key, new Value(entry.getKey(), entry.getValue(), mod.name));
                    else {
                        conflicts++;
                        log.add("Conflict [" + section.getKey() + "] " + entry.getKey() + ": keep " + oneLine(old.source) + " value; ignore lower-priority " + oneLine(mod.name));
                    }
                }
            }
        }
        if (folders.size() < 2) throw new IOException("有效来源不足两个");
        StringBuilder out = new StringBuilder("; Generated by the 星战花生 restricted INI merger. Sources remain unchanged.\n");
        for (Map.Entry<String, Map<String, Value>> section : merged.entrySet()) {
            out.append('\n').append('[').append(section.getKey()).append("]\n");
            for (Value v : section.getValue().values()) out.append(v.key).append(" = ").append(v.value).append('\n');
        }
        log.add("Result: " + merged.values().stream().mapToInt(Map::size).sum() + " unique keys; " + conflicts + " duplicate-key conflicts resolved by first priority.");
        return new Candidate(virtual, rel, folders, names, digests, conflicts, out.toString(), String.join("\n", log) + "\n");
    }

    /** Install a generated override. It is enabled and placed first only in the active profile because the user explicitly confirmed this merge. */
    public static synchronized String install(File modsRoot, String titleId, Candidate candidate) throws IOException {
        if (modsRoot == null || candidate == null || !TOTK_TITLE_ID.equalsIgnoreCase(titleId))
            throw new IOException("此合并操作仅支持《王国之泪》 RomFS INI 冲突");
        validateRelativePath(candidate.relativePath);
        List<ModStore.Mod> activeMods = ModProfiles.apply(modsRoot, titleId, ModStore.list(modsRoot, titleId));
        Candidate current = null;
        for (Candidate possible : preview(titleId, activeMods, ModConflicts.scan(activeMods)).supported)
            if (candidate.virtualPath.equals(possible.virtualPath)) { current = possible; break; }
        if (current == null || !candidate.sourceFolders.equals(current.sourceFolders)
                || !candidate.sourceNames.equals(current.sourceNames) || !candidate.sourceDigests.equals(current.sourceDigests)
                || !candidate.mergedText.equals(current.mergedText))
            throw new IOException("确认后来源模组、优先级或 INI 文件已变化；请重新检查冲突并确认新的预览");
        candidate = current;
        File root = ModStore.gameDir(modsRoot, titleId);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("无法创建模组目录");
        String name = ModStore.freeName(root, titleId, "INI Merge - " + new File(candidate.relativePath).getName());
        File dir = new File(root, name);
        if (!dir.mkdirs()) throw new IOException("无法创建合并模组目录");
        try {
            Files.write(new File(dir, ModStore.INSTALLING).toPath(), new byte[0]);
            File out = new File(new File(dir, "romfs"), candidate.relativePath);
            File canonicalRoot = dir.getCanonicalFile();
            File canonicalOut = out.getCanonicalFile();
            if (!canonicalOut.toPath().startsWith(canonicalRoot.toPath())) throw new IOException("合并目标路径越界");
            Files.createDirectories(out.getParentFile().toPath());
            Files.write(out.toPath(), candidate.mergedText.getBytes(StandardCharsets.UTF_8));
            Files.write(new File(dir, "merge.log").toPath(), candidate.log.getBytes(StandardCharsets.UTF_8));
            ModStore.Mod mod = new ModStore.Mod(dir);
            mod.name = name; mod.version = "peanuts-ini-merge-1"; mod.enabled = true;
            mod.kind = ModStore.KIND_FILES; mod.order = 0; mod.addedAt = Math.max(0, System.currentTimeMillis());
            ModStore.save(mod);
            Files.deleteIfExists(new File(dir, ModStore.INSTALLING).toPath());
            ModProfiles.registerInstalled(root, titleId);
            ModProfiles.setEnabled(root, titleId, name, true);
            List<String> order = new ArrayList<>(); order.add(name);
            for (ModStore.Mod old : activeMods) if (!old.dir.getName().equals(name)) order.add(old.dir.getName());
            ModProfiles.setOrder(root, titleId, order);
            return name;
        } catch (IOException | RuntimeException e) {
            ModStore.deleteQuietly(dir);
            try { ModProfiles.forgetMod(root, titleId, name); } catch (IOException ignored) {}
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("无法完成受限 INI 合并：" + e.getMessage(), e);
        }
    }

    private static Map<String, Map<String, String>> parse(String text) throws IOException {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        String current = null;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (i == 0 && line.startsWith("\uFEFF")) line = line.substring(1).trim();
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("#")) continue;
            if (line.startsWith("[") && line.endsWith("]") && line.length() > 2) {
                current = line.substring(1, line.length() - 1).trim();
                if (!safeIdentifier(current)) throw new IOException("section 名包含不受支持的字符");
                String key = current.toLowerCase(Locale.ROOT);
                String original = findIgnoreCase(out, key);
                if (original == null) out.put(current, new LinkedHashMap<>());
                else current = original;
                continue;
            }
            int eq = line.indexOf('=');
            if (current == null || eq <= 0) throw new IOException("包含未知 INI 语法（行 " + (i + 1) + "）");
            String name = line.substring(0, eq).trim(), value = line.substring(eq + 1).trim();
            if (!safeIdentifier(name)) throw new IOException("键名包含不受支持的字符（行 " + (i + 1) + "）");
            if (!safeValue(value)) throw new IOException("值包含不受支持的语法或注释（行 " + (i + 1) + "）");
            String pair = current.toLowerCase(Locale.ROOT) + "\u0000" + name.toLowerCase(Locale.ROOT);
            if (!seen.add(pair)) throw new IOException("同一来源包含重复键，无法确定语义（行 " + (i + 1) + "）");
            out.get(current).put(name, value);
        }
        if (out.isEmpty()) throw new IOException("未找到支持的 INI section");
        return out;
    }

    private static String findIgnoreCase(Map<String, ?> values, String normalized) {
        for (String key : values.keySet()) if (key.equalsIgnoreCase(normalized)) return key;
        return null;
    }

    private static void validateRelativePath(String path) throws IOException {
        if (path == null || path.isEmpty() || path.length() > 2048 || path.startsWith("/") || path.contains("\\")) throw new IOException("路径不安全");
        String[] parts = path.split("/", -1);
        for (String part : parts) if (part.isEmpty() || part.equals(".") || part.equals("..") || hasControl(part)) throw new IOException("路径包含不安全片段");
    }

    private static File safeSource(ModStore.Mod mod, String relative) throws IOException {
        File modDir = mod.dir;
        File romfs = mod.romfs();
        if (Files.isSymbolicLink(modDir.toPath()) || Files.isSymbolicLink(romfs.toPath())) throw new IOException("来源目录包含符号链接");
        File canonicalMod = modDir.getCanonicalFile();
        File canonicalRoot = romfs.getCanonicalFile();
        if (!canonicalRoot.toPath().startsWith(canonicalMod.toPath())) throw new IOException("来源 RomFS 路径越界");
        File cursor = canonicalRoot;
        for (String part : relative.split("/")) {
            cursor = new File(cursor, part);
            if (Files.isSymbolicLink(cursor.toPath())) throw new IOException("来源路径包含符号链接");
            File canonical = cursor.getCanonicalFile();
            if (!canonical.toPath().startsWith(canonicalRoot.toPath())) throw new IOException("来源文件路径越界");
            cursor = canonical;
        }
        return cursor;
    }

    private static byte[] readBounded(File source, int maximum) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        try (InputStream in = Files.newInputStream(source.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (n == 0) continue;
                if (out.size() + n > maximum) throw new IOException("INI 超过 256 KiB/文件大小上限");
                out.write(buffer, 0, n);
            }
        }
        return out.toByteArray();
    }

    private static String decode(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) { throw new IOException("不是严格 UTF-8 文本，未尝试破坏性合并"); }
    }

    private static boolean safeIdentifier(String value) {
        if (value == null || value.isEmpty() || value.length() > 128) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '_' || c == '-' || c == '.' || c == ' ')) return false;
        }
        return true;
    }

    /** Deliberately narrow value grammar: strings/escapes/inline comments and other unknown constructs are refused, not guessed. */
    private static boolean safeValue(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || "_.,{} /:+%()-".indexOf(c) >= 0)) return false;
        }
        return true;
    }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }

    private static String oneLine(String value) {
        if (value == null) return "";
        StringBuilder b = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) b.append(Character.isISOControl(value.charAt(i)) ? ' ' : value.charAt(i));
        return b.toString();
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            StringBuilder b = new StringBuilder();
            for (byte x : md.digest(bytes)) b.append(String.format(Locale.ROOT, "%02x", x & 0xff));
            return b.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
}
