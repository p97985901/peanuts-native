package dev.peanuts.mods;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Small native author tools for installed mod projects: edit display metadata and package recognized folders into a portable ZIP. */
public final class ModAuthor {
    private ModAuthor() {}
    private static final int MAX_FILES = 200_000;
    private static final int MAX_DEPTH = 64;
    private static final long MAX_BYTES = 16L * 1024 * 1024 * 1024;
    private static final String[] ROOTS = {"romfs", "exefs", "exefs_patches", "cheats", "aoc", "sdcard"};

    public interface Progress { void onProgress(long filesDone, long filesTotal, long bytesDone, long bytesTotal); }

    private static final class FileTask {
        final File file; final String entry; final long expectedBytes;
        FileTask(File file, String entry, long expectedBytes) { this.file = file; this.entry = entry; this.expectedBytes = expectedBytes; }
    }

    private static final class Counts {
        long files, bytes;
    }

    public static void updateMetadata(ModStore.Mod mod, String name, String version) throws IOException {
        if (mod == null || mod.dir == null || !mod.dir.isDirectory() || Files.isSymbolicLink(mod.dir.toPath())) throw new IOException("模组目录不存在或为符号链接");
        if (Files.isSymbolicLink(new File(mod.dir, "mod.json").toPath()) || Files.isSymbolicLink(new File(mod.dir, "mod.json.tmp").toPath()))
            throw new IOException("拒绝通过符号链接更新模组元数据");
        String safeName = name == null ? "" : name.trim();
        String safeVersion = version == null ? "" : version.trim();
        if (safeName.isEmpty() || safeName.length() > 80 || hasControl(safeName)) throw new IOException("模组项目名称需为 1–80 个无换行字符");
        if (safeVersion.length() > 80 || hasControl(safeVersion)) throw new IOException("版本字段最多 80 个无控制字符");
        mod.name = safeName;
        mod.version = safeVersion;
        ModStore.save(mod);
    }

    /** Export only recognized game content trees plus portable author metadata; no mod.json/profile state or other app-private files are copied. */
    public static File exportProject(ModStore.Mod mod, File outputDir, String titleId, Progress progress) throws IOException {
        if (mod == null || outputDir == null || !mod.dir.isDirectory()) throw new IOException("模组或导出目录不存在");
        if (titleId == null || !titleId.matches("(?i)[0-9a-f]{16}")) throw new IOException("Title ID 无效");
        if (Files.isSymbolicLink(mod.dir.toPath())) throw new IOException("拒绝打包符号链接模组目录");
        if (Files.isSymbolicLink(outputDir.toPath())) throw new IOException("导出目录不能是符号链接");
        File sourceRoot = mod.dir.getCanonicalFile();
        File outRoot = outputDir.getCanonicalFile();
        if (outRoot.toPath().startsWith(sourceRoot.toPath())) throw new IOException("导出目录不能位于模组源文件夹内");
        if (!outputDir.isDirectory() && !outputDir.mkdirs()) throw new IOException("无法创建作者导出目录");
        outRoot = outputDir.getCanonicalFile();
        if (!outRoot.isDirectory() || outRoot.toPath().startsWith(sourceRoot.toPath())) throw new IOException("作者导出目录无效或位于模组源文件夹内");

        List<FileTask> tasks = new ArrayList<>();
        Counts counts = new Counts();
        for (String root : ROOTS) {
            File content = new File(sourceRoot, root);
            if (!content.exists()) continue;
            if (Files.isSymbolicLink(content.toPath())) throw new IOException("拒绝打包符号链接：" + root);
            if (!content.isDirectory()) continue;
            collect(content, root, 0, sourceRoot, tasks, counts);
        }
        if (tasks.isEmpty()) throw new IOException("模组没有可打包的 RomFS/ExeFS/补丁/金手指/DLC/SD 文件");
        if (counts.files > MAX_FILES || counts.bytes > MAX_BYTES) throw new IOException("项目超过 200,000 个文件或 16 GiB 安全打包上限");
        tasks.sort(Comparator.comparing(t -> t.entry, String.CASE_INSENSITIVE_ORDER));

        String safe = ModStore.sanitizeName(mod.name);
        if (safe.length() > 80) safe = safe.substring(0, 80);
        File target;
        do { target = new File(outRoot, safe + "-" + UUID.randomUUID() + ".zip"); } while (target.exists());
        File tmp = Files.createTempFile(outRoot.toPath(), ".peanuts-mod-project-", ".tmp").toFile();
        long filesDone = 0, bytesDone = 0;
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            zip.setLevel(Deflater.BEST_SPEED);
            String metadata = projectMetadata(mod, titleId, counts);
            ZipEntry meta = new ZipEntry("mod-project.json"); meta.setTime(0L);
            zip.putNextEntry(meta); zip.write(metadata.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
            byte[] buffer = new byte[256 * 1024];
            for (FileTask task : tasks) {
                if (Files.isSymbolicLink(task.file.toPath())) throw new IOException("拒绝打包符号链接：" + task.entry);
                File canonical = task.file.getCanonicalFile();
                if (!canonical.toPath().startsWith(sourceRoot.toPath())) throw new IOException("项目文件路径越界：" + task.entry);
                ZipEntry entry = new ZipEntry(task.entry);
                entry.setTime(Math.max(0L, task.file.lastModified()));
                zip.putNextEntry(entry);
                long taskBytes = 0;
                try (BufferedInputStream in = new BufferedInputStream(Files.newInputStream(task.file.toPath(), LinkOption.NOFOLLOW_LINKS))) {
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        zip.write(buffer, 0, n);
                        taskBytes += n; bytesDone += n;
                        if (bytesDone > MAX_BYTES) throw new IOException("打包内容超过 16 GiB 上限");
                    }
                }
                if (taskBytes != task.expectedBytes) throw new IOException("项目文件在打包期间发生变化：" + task.entry);
                zip.closeEntry();
                filesDone++;
                if (progress != null) progress.onProgress(filesDone, tasks.size(), bytesDone, counts.bytes);
            }
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("项目打包失败：" + e.getMessage(), e);
        }
        try { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException e) { Files.move(tmp.toPath(), target.toPath()); }
        finally { tmp.delete(); }
        return target;
    }

    private static void collect(File directory, String prefix, int depth, File sourceRoot, List<FileTask> out, Counts counts) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("项目目录超过安全深度");
        if (Files.isSymbolicLink(directory.toPath())) throw new IOException("拒绝打包符号链接目录：" + prefix);
        File canonicalDirectory = directory.getCanonicalFile();
        if (!canonicalDirectory.toPath().startsWith(sourceRoot.toPath())) throw new IOException("项目目录路径越界：" + prefix);
        File[] children = directory.listFiles();
        if (children == null) throw new IOException("无法读取项目目录：" + prefix);
        Arrays.sort(children, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File child : children) {
            validatePart(child.getName());
            if (Files.isSymbolicLink(child.toPath())) throw new IOException("拒绝打包符号链接：" + prefix + "/" + child.getName());
            String entry = prefix + "/" + child.getName();
            if (child.isDirectory()) collect(child, entry, depth + 1, sourceRoot, out, counts);
            else if (child.isFile()) {
                File canonical = child.getCanonicalFile();
                if (!canonical.toPath().startsWith(sourceRoot.toPath())) throw new IOException("项目文件路径越界：" + entry);
                if (++counts.files > MAX_FILES) throw new IOException("项目超过 200,000 个文件上限");
                long size = child.length();
                counts.bytes += size;
                if (counts.bytes > MAX_BYTES) throw new IOException("项目超过 16 GiB 上限");
                out.add(new FileTask(child, entry, size));
            } else throw new IOException("项目含无法打包的特殊文件：" + entry);
        }
    }

    private static String projectMetadata(ModStore.Mod mod, String titleId, Counts counts) {
        return "{\n" + "  \"format\": \"peanuts-mod-project-v1\",\n"
                + "  \"titleId\": \"" + json(titleId.toUpperCase(Locale.ROOT)) + "\",\n"
                + "  \"name\": \"" + json(mod.name) + "\",\n"
                + "  \"version\": \"" + json(mod.version == null ? "" : mod.version) + "\",\n"
                + "  \"files\": " + counts.files + ",\n" + "  \"uncompressedBytes\": " + counts.bytes + "\n}\n";
    }

    private static void validatePart(String name) throws IOException {
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")
                || name.indexOf(':') >= 0 || hasControl(name)) throw new IOException("项目含不安全的文件名");
    }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }

    private static String json(String value) {
        if (value == null) return "";
        StringBuilder b = new StringBuilder();
        final String hex = "0123456789abcdef";
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\b') b.append("\\b");
            else if (c == '\f') b.append("\\f");
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '\t') b.append("\\t");
            else if (c < 0x20) b.append("\\u00").append(hex.charAt((c >> 4) & 0x0f)).append(hex.charAt(c & 0x0f));
            else b.append(c);
        }
        return b.toString();
    }
}
