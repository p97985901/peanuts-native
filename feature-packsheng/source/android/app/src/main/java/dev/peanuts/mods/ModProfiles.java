package dev.peanuts.mods;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Per-game named mod loadouts. The installed mod files remain in their existing folders; this sidecar stores only enabled/order and option values.
 * Stored beside a game's mods in a hidden TSV file so older versions of ModStore and all existing mod layouts remain readable.
 * Plain Java so migration and switching are covered by the JVM-only test suite.
 */
public final class ModProfiles {
    private ModProfiles() {}

    private static final String FILE_NAME = ".peanuts-mod-profiles.tsv";
    private static final String MAGIC = "PEANUTS_MOD_PROFILES\t1";
    private static final int MAX_PROFILES = 24;
    private static final int MAX_NAME = 48;
    private static final int MAX_OPTION_VALUE = 4096;

    public static final class Entry {
        public boolean enabled;
        public int order;
        Entry(boolean enabled, int order) { this.enabled = enabled; this.order = order; }
    }

    public static final class Profile {
        public final String id;
        public String name;
        public final long created;
        final Map<String, Entry> entries = new LinkedHashMap<>();
        final Map<String, Map<String, String>> options = new LinkedHashMap<>();
        Profile(String id, String name, long created) { this.id = id; this.name = name; this.created = created; }
        /** Number of mods this profile remembers (some may currently be missing from storage). */
        public int modCount() { return entries.size(); }
    }

    public static final class State {
        public final List<Profile> profiles;
        public final String activeId;
        private State(List<Profile> profiles, String activeId) { this.profiles = profiles; this.activeId = activeId; }
        public Profile active() { for (Profile p : profiles) if (p.id.equals(activeId)) return p; return profiles.isEmpty() ? null : profiles.get(0); }
    }

    /** The current profiles, migrating the legacy mod.json enabled/order fields once on a legacy install. */
    public static synchronized State state(File modsRoot, String titleId) throws IOException {
        return load(modsRoot, titleId, ModStore.list(modsRoot, titleId), true);
    }

    /** Current installed mods with the active profile's choices applied in memory. ModStore manifests are left untouched. */
    public static synchronized List<ModStore.Mod> apply(File modsRoot, String titleId, List<ModStore.Mod> input) {
        try {
            State state = load(modsRoot, titleId, input, true);
            Profile active = state.active();
            if (active == null) return input;
            boolean dirty = false;
            int next = active.entries.values().stream().mapToInt(e -> e.order).max().orElse(-1) + 1;
            for (ModStore.Mod m : input) {
                String key = m.dir.getName();
                Entry e = active.entries.get(key);
                if (e == null) {
                    // A mod imported while another profile is active does not silently turn on in this loadout.
                    e = new Entry(false, next++);
                    active.entries.put(key, e);
                    dirty = true;
                }
                m.enabled = e.enabled;
                m.order = e.order;
            }
            input.sort(Comparator.comparingInt((ModStore.Mod m) -> m.order).thenComparing(m -> m.dir.getName(), String.CASE_INSENSITIVE_ORDER));
            for (int i = 0; i < input.size(); i++) input.get(i).order = i;
            if (dirty) save(modsRoot, titleId, state.profiles, state.activeId);
            return input;
        } catch (IOException | RuntimeException e) {
            // A damaged sidecar must never stop a game from launching; retain the legacy manifest behaviour.
            return input;
        }
    }

    /** Called only after a successful install. A new mod joins the active profile using the importer's default enabled state. */
    public static synchronized void registerInstalled(File modsRoot, String titleId) throws IOException {
        List<ModStore.Mod> mods = ModStore.list(modsRoot, titleId);
        State state = load(modsRoot, titleId, mods, true);
        Profile active = state.active();
        if (active == null) return;
        int next = active.entries.values().stream().mapToInt(e -> e.order).max().orElse(-1) + 1;
        boolean dirty = false;
        for (ModStore.Mod m : mods) {
            if (!active.entries.containsKey(m.dir.getName())) {
                active.entries.put(m.dir.getName(), new Entry(m.enabled, next++));
                dirty = true;
            }
        }
        if (dirty) save(modsRoot, titleId, state.profiles, state.activeId);
    }

    public static synchronized String activeId(File modsRoot, String titleId) throws IOException {
        return state(modsRoot, titleId).activeId;
    }

    public static synchronized void setEnabled(File modsRoot, String titleId, String modFolder, boolean enabled) throws IOException {
        List<ModStore.Mod> mods = ModStore.list(modsRoot, titleId);
        State state = load(modsRoot, titleId, mods, true);
        Profile p = state.active();
        if (p == null) return;
        Entry e = p.entries.get(modFolder);
        if (e == null) e = new Entry(false, p.entries.size());
        e.enabled = enabled;
        p.entries.put(modFolder, e);
        save(modsRoot, titleId, state.profiles, state.activeId);
    }

    public static synchronized void setOrder(File modsRoot, String titleId, List<String> folders) throws IOException {
        List<ModStore.Mod> mods = ModStore.list(modsRoot, titleId);
        State state = load(modsRoot, titleId, mods, true);
        Profile p = state.active();
        if (p == null) return;
        int at = 0;
        for (String folder : folders) {
            Entry e = p.entries.get(folder);
            if (e == null) e = new Entry(false, at);
            e.order = at++;
            p.entries.put(folder, e);
        }
        for (ModStore.Mod m : mods) {
            if (!folders.contains(m.dir.getName())) {
                Entry e = p.entries.get(m.dir.getName());
                if (e == null) e = new Entry(false, at);
                e.order = at++;
                p.entries.put(m.dir.getName(), e);
            }
        }
        save(modsRoot, titleId, state.profiles, state.activeId);
    }

    /** Save a supported mod-option value in the currently active profile (values are opaque, bounded strings such as an enum key or boolean). */
    public static synchronized void setOption(File modsRoot, String titleId, String modFolder, String optionKey, String value) throws IOException {
        if (!validFolder(modFolder) || !validOptionName(optionKey) || value == null || value.length() > MAX_OPTION_VALUE)
            throw new IOException("模组选项无效或过长");
        State state = state(modsRoot, titleId);
        Profile p = state.active();
        if (p == null) throw new IOException("没有可用的模组方案");
        p.options.computeIfAbsent(modFolder, k -> new LinkedHashMap<>()).put(optionKey, value);
        save(modsRoot, titleId, state.profiles, state.activeId);
    }

    /** Save a batch of supported mod-option values in one atomic sidecar update for the currently active profile. */
    public static synchronized void setOptions(File modsRoot, String titleId, String modFolder, Map<String, String> values) throws IOException {
        if (!validFolder(modFolder) || values == null || values.isEmpty()) throw new IOException("模组选项无效");
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (!validOptionName(entry.getKey()) || entry.getValue() == null || entry.getValue().length() > MAX_OPTION_VALUE)
                throw new IOException("模组选项无效或过长");
        }
        State state = state(modsRoot, titleId);
        Profile p = state.active();
        if (p == null) throw new IOException("没有可用的模组方案");
        p.options.computeIfAbsent(modFolder, k -> new LinkedHashMap<>()).putAll(values);
        save(modsRoot, titleId, state.profiles, state.activeId);
    }

    /** Read a saved option from the currently active profile. */
    public static synchronized String option(File modsRoot, String titleId, String modFolder, String optionKey, String fallback) {
        try {
            Profile p = state(modsRoot, titleId).active();
            Map<String, String> values = p == null ? null : p.options.get(modFolder);
            String value = values == null ? null : values.get(optionKey);
            return value == null ? fallback : value;
        } catch (IOException e) { return fallback; }
    }

    /** Makes a new loadout by copying only its small state (not the installed mods or their large assets) and activates it. */
    public static synchronized Profile create(File modsRoot, String titleId, String name) throws IOException {
        State state = state(modsRoot, titleId);
        validateName(name, state.profiles);
        if (state.profiles.size() >= MAX_PROFILES) throw new IOException("最多保存 " + MAX_PROFILES + " 个方案");
        Profile source = state.active();
        Profile p = new Profile(UUID.randomUUID().toString(), name.trim(), System.currentTimeMillis());
        if (source != null) {
            for (Map.Entry<String, Entry> e : source.entries.entrySet()) p.entries.put(e.getKey(), new Entry(e.getValue().enabled, e.getValue().order));
            for (Map.Entry<String, Map<String, String>> e : source.options.entrySet()) p.options.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
        }
        List<Profile> profiles = new ArrayList<>(state.profiles);
        profiles.add(p);
        save(modsRoot, titleId, profiles, p.id);
        return p;
    }

    public static synchronized void rename(File modsRoot, String titleId, String id, String name) throws IOException {
        State state = state(modsRoot, titleId);
        validateName(name, state.profiles, id);
        Profile p = find(state.profiles, id);
        if (p == null) throw new IOException("方案不存在");
        p.name = name.trim();
        save(modsRoot, titleId, state.profiles, state.activeId);
    }

    public static synchronized void activate(File modsRoot, String titleId, String id) throws IOException {
        State state = state(modsRoot, titleId);
        if (find(state.profiles, id) == null) throw new IOException("方案不存在");
        save(modsRoot, titleId, state.profiles, id);
    }

    public static synchronized void delete(File modsRoot, String titleId, String id) throws IOException {
        State state = state(modsRoot, titleId);
        if (state.profiles.size() <= 1) throw new IOException("至少保留一个模组方案");
        List<Profile> profiles = new ArrayList<>();
        for (Profile p : state.profiles) if (!p.id.equals(id)) profiles.add(p);
        if (profiles.size() == state.profiles.size()) throw new IOException("方案不存在");
        String active = state.activeId.equals(id) ? profiles.get(0).id : state.activeId;
        save(modsRoot, titleId, profiles, active);
    }

    /** Drop a mod's saved choices from every profile after the user explicitly deletes its installed folder. */
    public static synchronized void forgetMod(File modsRoot, String titleId, String modFolder) throws IOException {
        State state = state(modsRoot, titleId);
        for (Profile p : state.profiles) {
            p.entries.remove(modFolder);
            p.options.remove(modFolder);
        }
        save(modsRoot, titleId, state.profiles, state.activeId);
    }

    /** Exposed to the TotK optimizer so its settings follow the active loadout. */
    public static synchronized String safeProfileKey(File modsRoot, String titleId) {
        try { return activeId(modsRoot, titleId); }
        catch (IOException e) { return "default"; }
    }

    private static State load(File root, String titleId, List<ModStore.Mod> mods, boolean createLegacy) throws IOException {
        if (root == null) throw new IOException("模组目录不可用");
        File file = new File(root, FILE_NAME);
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("模组方案 sidecar 不能是符号链接");
        if (!file.isFile()) {
            if (!createLegacy) return new State(new ArrayList<>(), "");
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException("无法创建模组目录：" + root);
            Profile p = new Profile("default", "默认", System.currentTimeMillis());
            int order = 0;
            for (ModStore.Mod m : mods) p.entries.put(m.dir.getName(), new Entry(m.enabled, order++));
            List<Profile> profiles = new ArrayList<>(); profiles.add(p);
            save(root, titleId, profiles, p.id);
            return new State(profiles, p.id);
        }
        if (file.length() > 4L * 1024 * 1024) throw new IOException("模组方案文件过大，已拒绝读取");
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        if (lines.isEmpty() || !MAGIC.equals(lines.get(0))) throw new IOException("模组方案文件格式无法识别");
        Map<String, Profile> byId = new LinkedHashMap<>();
        String active = "";
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\\t", -1);
            try {
                if (f[0].equals("A") && f.length == 2) active = f[1];
                else if (f[0].equals("P") && f.length == 4) {
                    String id = f[1];
                    if (!validId(id) || byId.size() >= MAX_PROFILES) continue;
                    Profile p = new Profile(id, dec(f[2]), Long.parseLong(f[3]));
                    if (p.name.isEmpty()) p.name = "默认";
                    byId.put(id, p);
                } else if (f[0].equals("M") && f.length == 5) {
                    Profile p = byId.get(f[1]);
                    if (p == null) continue;
                    String folder = dec(f[2]);
                    if (!validFolder(folder)) continue;
                    int order = Math.max(0, Integer.parseInt(f[4]));
                    p.entries.put(folder, new Entry("1".equals(f[3]), order));
                } else if (f[0].equals("O") && f.length == 5) {
                    Profile p = byId.get(f[1]);
                    if (p == null) continue;
                    String folder = dec(f[2]), key = dec(f[3]), value = dec(f[4]);
                    if (!validFolder(folder) || !validOptionName(key) || value.length() > MAX_OPTION_VALUE) continue;
                    p.options.computeIfAbsent(folder, k -> new LinkedHashMap<>()).put(key, value);
                }
            } catch (RuntimeException ignored) { /* bad row: keep the rest of the user's profiles */ }
        }
        if (byId.isEmpty()) throw new IOException("没有可读取的模组方案");
        List<Profile> profiles = new ArrayList<>(byId.values());
        if (!byId.containsKey(active)) active = profiles.get(0).id;
        return new State(profiles, active);
    }

    private static void save(File root, String titleId, List<Profile> profiles, String active) throws IOException {
        if (root == null) throw new IOException("模组目录不可用");
        if (profiles.isEmpty()) throw new IOException("至少保留一个模组方案");
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("无法创建模组目录：" + root);
        File target = new File(root, FILE_NAME);
        if (Files.isSymbolicLink(target.toPath())) throw new IOException("拒绝覆盖符号链接模组方案文件");
        File tmp = new File(root, FILE_NAME + "." + UUID.randomUUID() + ".tmp");
        StringBuilder b = new StringBuilder(MAGIC).append('\n');
        b.append("# title=").append(titleId == null ? "" : titleId.toUpperCase(Locale.ROOT)).append('\n');
        b.append("A\t").append(active).append('\n');
        for (Profile p : profiles) {
            b.append("P\t").append(p.id).append('\t').append(enc(p.name)).append('\t').append(p.created).append('\n');
            for (Map.Entry<String, Entry> e : p.entries.entrySet()) {
                b.append("M\t").append(p.id).append('\t').append(enc(e.getKey())).append('\t')
                        .append(e.getValue().enabled ? '1' : '0').append('\t').append(Math.max(0, e.getValue().order)).append('\n');
            }
            for (Map.Entry<String, Map<String, String>> group : p.options.entrySet()) {
                for (Map.Entry<String, String> option : group.getValue().entrySet()) {
                    b.append("O\t").append(p.id).append('\t').append(enc(group.getKey())).append('\t').append(enc(option.getKey()))
                            .append('\t').append(enc(option.getValue())).append('\n');
                }
            }
        }
        Files.write(tmp.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        try { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException e) { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING); }
        finally { tmp.delete(); }
    }

    private static boolean validFolder(String folder) {
        return folder != null && !folder.isEmpty() && !folder.startsWith(".") && !folder.contains("/") && !folder.contains("\\")
                && !folder.equals(".") && !folder.equals("..");
    }
    private static boolean validOptionName(String value) {
        return value != null && !value.isEmpty() && value.length() <= 128 && value.indexOf('\n') < 0 && value.indexOf('\r') < 0;
    }
    private static void validateName(String name, List<Profile> profiles) throws IOException { validateName(name, profiles, null); }
    private static void validateName(String name, List<Profile> profiles, String except) throws IOException {
        if (name == null || name.trim().isEmpty() || name.trim().length() > MAX_NAME || name.contains("\n") || name.contains("\r"))
            throw new IOException("方案名称需为 1–" + MAX_NAME + " 个字符");
        for (Profile p : profiles) if (!p.id.equals(except) && p.name.equalsIgnoreCase(name.trim())) throw new IOException("已有同名方案");
    }
    private static Profile find(List<Profile> profiles, String id) { for (Profile p : profiles) if (p.id.equals(id)) return p; return null; }
    private static boolean validId(String id) { return id.equals("default") || id.matches("[0-9a-fA-F-]{36}"); }
    private static String enc(String s) { return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8)); }
    private static String dec(String s) { return new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8); }
}
