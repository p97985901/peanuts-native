package dev.peanuts.mods;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Read-only collision report for the exact virtual trees wired by ModRuntime/ModBuild. */
public final class ModConflicts {
    private ModConflicts() {}

    private static final int MAX_FILES = 200_000;
    private static final int MAX_DEPTH = 64;

    public static final class Participant {
        public final String folder;
        public final String name;
        public final int order;
        Participant(ModStore.Mod mod) { folder = mod.dir.getName(); name = mod.name; order = mod.order; }
    }

    public static final class Collision {
        public final String category;
        public final String path;
        public final List<Participant> mods;
        /** First matching file wins for overlays/modules. IPS patch sets are applied in order and have no single file winner. */
        public final Participant winner;
        public final boolean sequentialPatches;
        Collision(String category, String path, List<Participant> mods, boolean sequentialPatches) {
            this.category = category; this.path = path; this.mods = mods; this.sequentialPatches = sequentialPatches;
            this.winner = sequentialPatches || mods.isEmpty() ? null : mods.get(0);
        }
    }

    public static final class Report {
        public final List<Collision> collisions;
        public final int filesScanned;
        public final int unreadableDirectories;
        public final int skippedSymlinks;
        public final boolean truncated;
        Report(List<Collision> collisions, int filesScanned, int unreadableDirectories, int skippedSymlinks, boolean truncated) {
            this.collisions = collisions; this.filesScanned = filesScanned; this.unreadableDirectories = unreadableDirectories;
            this.skippedSymlinks = skippedSymlinks; this.truncated = truncated;
        }

        public String summary(int maxRows) {
            StringBuilder b = new StringBuilder();
            if (collisions.isEmpty()) b.append("在已启用模组的文件树中未发现同路径冲突。\n");
            else b.append("发现 ").append(collisions.size()).append(" 个路径冲突（仅扫描已启用模组）。\n");
            b.append("已检查 ").append(filesScanned).append(" 个文件。");
            if (truncated) b.append(" 达到安全扫描上限，结果不完整。");
            if (skippedSymlinks > 0) b.append(" 跳过符号链接 ").append(skippedSymlinks).append(" 个。");
            if (unreadableDirectories > 0) b.append(" 无法读取目录 ").append(unreadableDirectories).append(" 个。");
            int count = Math.min(Math.max(0, maxRows), collisions.size());
            for (int i = 0; i < count; i++) {
                Collision c = collisions.get(i);
                b.append("\n\n").append(i + 1).append(". [").append(c.category).append("] ").append(c.path).append('\n');
                b.append("涉及：");
                for (int j = 0; j < c.mods.size(); j++) {
                    if (j > 0) b.append("、");
                    Participant p = c.mods.get(j);
                    b.append(p.name).append("（").append(p.order + 1).append("）");
                }
                if (c.sequentialPatches) b.append("\n当前顺序：依次应用补丁；无法仅凭路径判断最终字节胜者。");
                else if (c.winner != null) b.append("\n当前胜出：").append(c.winner.name).append("（优先级 ").append(c.winner.order + 1).append("，先匹配优先）。");
            }
            if (collisions.size() > count) b.append("\n\n另有 ").append(collisions.size() - count).append(" 项；完整列表未展开以避免弹窗过长。");
            b.append("\n\n此检查只读、不自动合并或改写任何模组文件。");
            return b.toString();
        }
    }

    private static final class Counter {
        int files, unreadable, symlinks;
        boolean truncated;
    }

    private static final class DirAtDepth {
        final File dir; final String relative; final int depth;
        DirAtDepth(File dir, String relative, int depth) { this.dir = dir; this.relative = relative; this.depth = depth; }
    }

    /** Scan only installed enabled mods. List order is the current profile order, lower order means first-match wins. */
    public static Report scan(List<ModStore.Mod> mods) {
        Map<String, Map<String, List<Participant>>> paths = new TreeMap<>();
        Map<String, String> labels = new LinkedHashMap<>();
        Map<String, Boolean> sequential = new LinkedHashMap<>();
        Counter count = new Counter();
        List<ModStore.Mod> ordered = new ArrayList<>();
        for (ModStore.Mod m : mods) if (m.enabled) ordered.add(m);
        ordered.sort(Comparator.comparingInt((ModStore.Mod m) -> m.order).thenComparing(m -> m.dir.getName(), String.CASE_INSENSITIVE_ORDER));
        for (ModStore.Mod m : ordered) {
            Participant participant = new Participant(m);
            scanRoot(m.romfs(), "RomFS", "romfs", participant, false, paths, labels, sequential, count);
            File aoc = new File(m.dir, "aoc");
            File[] addOns = isSymlink(aoc, count) ? null : aoc.listFiles(File::isDirectory);
            if (addOns != null) {
                java.util.Arrays.sort(addOns, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                for (File addOn : addOns) {
                    if (!addOn.getName().matches("[1-9][0-9]{0,3}")) continue;
                    if (isSymlink(addOn, count)) continue;
                    File root = new File(addOn, "romfs");
                    scanRoot(root, "DLC " + addOn.getName(), "aoc/" + addOn.getName() + "/romfs", participant, false, paths, labels, sequential, count);
                }
            }
            scanRoot(m.sdcard(), "SD card", "sdcard", participant, false, paths, labels, sequential, count);
            scanRoot(m.cheats(), "Cheats", "cheats", participant, false, paths, labels, sequential, count);
            if (m.hasCode()) {
                scanRoot(m.exefs(), "ExeFS", "exefs", participant, false, paths, labels, sequential, count);
                scanRoot(m.exefsPatches(), "ExeFS patches", "exefs_patches", participant, true, paths, labels, sequential, count);
            }
            if (count.truncated) break;
        }
        List<Collision> collisions = new ArrayList<>();
        for (Map.Entry<String, Map<String, List<Participant>>> category : paths.entrySet()) {
            for (Map.Entry<String, List<Participant>> path : category.getValue().entrySet()) {
                if (path.getValue().size() > 1) {
                    boolean patches = Boolean.TRUE.equals(sequential.get(category.getKey()));
                    collisions.add(new Collision(labels.get(category.getKey()), path.getKey(), new ArrayList<>(path.getValue()), patches));
                }
            }
        }
        collisions.sort(Comparator.comparing((Collision c) -> c.category, String.CASE_INSENSITIVE_ORDER).thenComparing(c -> c.path, String.CASE_INSENSITIVE_ORDER));
        return new Report(collisions, count.files, count.unreadable, count.symlinks, count.truncated);
    }

    private static void scanRoot(File root, String category, String prefix, Participant participant, boolean sequentialPatches,
                                 Map<String, Map<String, List<Participant>>> paths, Map<String, String> labels,
                                 Map<String, Boolean> sequential, Counter count) {
        if (root == null || isSymlink(root, count) || !root.isDirectory()) return;
        String categoryKey = prefix;
        labels.put(categoryKey, category);
        sequential.put(categoryKey, sequentialPatches);
        Map<String, List<Participant>> categoryPaths = paths.computeIfAbsent(categoryKey, k -> new LinkedHashMap<>());
        ArrayDeque<DirAtDepth> todo = new ArrayDeque<>();
        todo.push(new DirAtDepth(root, "", 0));
        while (!todo.isEmpty() && !count.truncated) {
            DirAtDepth item = todo.pop();
            if (item.depth > MAX_DEPTH) { count.unreadable++; continue; }
            File[] children = item.dir.listFiles();
            if (children == null) { count.unreadable++; continue; }
            java.util.Arrays.sort(children, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            for (File child : children) {
                try {
                    if (Files.isSymbolicLink(child.toPath())) { count.symlinks++; continue; }
                } catch (RuntimeException e) { count.unreadable++; continue; }
                String rel = item.relative.isEmpty() ? child.getName() : item.relative + "/" + child.getName();
                if (child.isDirectory()) {
                    todo.push(new DirAtDepth(child, rel, item.depth + 1));
                } else if (child.isFile()) {
                    if (count.files >= MAX_FILES) { count.truncated = true; break; }
                    count.files++;
                    String virtual = prefix + "/" + rel;
                    categoryPaths.computeIfAbsent(virtual, k -> new ArrayList<>()).add(participant);
                }
            }
        }
    }

    private static boolean isSymlink(File file, Counter count) {
        try {
            if (Files.isSymbolicLink(file.toPath())) { count.symlinks++; return true; }
            return false;
        } catch (RuntimeException e) {
            count.unreadable++;
            return true;
        }
    }
}
