package dev.peanuts.mods;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Bounded reader for TKMM/TkSharp's TKCL v0x20 package format. A TKCL starts with binary metadata, followed by a ZIP stream;
 * it is not a ZIP file at byte zero. This class only exposes validated package metadata and extracts the selected payload through
 * {@link ModImporter}'s shared path and decompression-limit checks.
 */
public final class TkclReader {
    private TkclReader() {}

    private static final int MAGIC = 0x504D4B54;
    private static final int VERSION = 0x20;
    private static final int CHANGELOG_MAGIC = 0x4C434B54;
    private static final int MAX_METADATA_BYTES = 16 * 1024 * 1024;
    private static final int MAX_STRING_BYTES = 1024 * 1024;
    private static final int MAX_NAME_BYTES = 4 * 1024;
    private static final int MAX_ITEMS = 100_000;
    private static final int MAX_GROUPS = 128;
    private static final int MAX_OPTIONS = 2_048;
    private static final int MAX_OPTIONS_PER_GROUP = 256;
    private static final int MAX_DEPENDENCIES = 4_096;
    private static final long MAX_PACKAGE_BYTES = 16L * 1024 * 1024 * 1024;
    private static final String ULID_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    public static final class PackageInfo {
        public final String id;
        public final String name;
        public final String description;
        public final String version;
        public final String author;
        public final int gameVersion;
        public final long zipOffset;
        public final List<OptionGroup> optionGroups;
        public final List<String> dependencies;

        private PackageInfo(String id, String name, String description, String version, String author, int gameVersion,
                            long zipOffset, List<OptionGroup> optionGroups, List<String> dependencies) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.version = version;
            this.author = author;
            this.gameVersion = gameVersion;
            this.zipOffset = zipOffset;
            this.optionGroups = Collections.unmodifiableList(new ArrayList<>(optionGroups));
            this.dependencies = Collections.unmodifiableList(new ArrayList<>(dependencies));
        }

        public boolean hasOptions() {
            for (OptionGroup group : optionGroups) if (!group.options.isEmpty()) return true;
            return false;
        }

        /** The metadata's default selection; optional groups may deliberately start empty. */
        public Set<String> defaultSelection() {
            Set<String> selected = new HashSet<>();
            for (OptionGroup group : optionGroups) for (Option option : group.options)
                if (option.defaultSelected) selected.add(option.id);
            return selected;
        }
    }

    public static final class OptionGroup {
        public final String name;
        public final String description;
        /** TkSharp values: Multi=0, MultiRequired=1, Single=2, SingleRequired=3. */
        public final int type;
        public final List<Option> options;
        public final List<String> dependencies;

        private OptionGroup(String name, String description, int type, List<Option> options, List<String> dependencies) {
            this.name = name;
            this.description = description;
            this.type = type;
            this.options = Collections.unmodifiableList(new ArrayList<>(options));
            this.dependencies = Collections.unmodifiableList(new ArrayList<>(dependencies));
        }

        public boolean isMulti() { return type == 0 || type == 1; }
        public boolean isRequired() { return type == 1 || type == 3; }
    }

    public static final class Option {
        public final String id;
        public final String name;
        public final String description;
        public final boolean defaultSelected;

        private Option(String id, String name, String description, boolean defaultSelected) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.defaultSelected = defaultSelected;
        }
    }

    /** Quick signature probe used when a document provider omits or changes the filename extension. */
    public static boolean hasMagic(File file) {
        if (file == null || !file.isFile() || file.length() < 4) return false;
        try (InputStream in = new FileInputStream(file)) {
            return readLittleEndianInt(in) == MAGIC;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static PackageInfo read(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("TKCL 文件不存在或不可读取");
        long size = file.length();
        if (size < 12 || size > MAX_PACKAGE_BYTES) throw new IOException("TKCL 文件大小超出安全范围");
        try (InputStream in = new FileInputStream(file)) {
            Cursor c = new Cursor(in, size);
            int magic = c.readInt();
            if (magic != MAGIC) throw new IOException("无效的 TKCL 文件头");
            int version = c.readInt();
            if (version != VERSION) throw new IOException(String.format(Locale.ROOT, "不支持此 TKCL 版本：0x%08X（当前支持 0x%08X）", version, VERSION));

            String id = toUlid(c.readBytes(16));
            String name = required(c.readString(MAX_NAME_BYTES, "模组名称"), "模组名称");
            if (name.getBytes(StandardCharsets.UTF_8).length > 240) throw new IOException("TKCL 模组名称超过安全文件名长度限制");
            String description = nullableText(c.readString(MAX_STRING_BYTES, "模组说明"));
            readThumbnail(c);
            int gameVersion = readChangelog(c);
            String modVersion = nullableText(c.readString(MAX_NAME_BYTES, "模组版本"));
            String author = nullableText(c.readString(MAX_NAME_BYTES, "作者"));

            int contributorCount = c.readCount("贡献者数量", MAX_ITEMS);
            for (int i = 0; i < contributorCount; i++) {
                c.readString(MAX_NAME_BYTES, "贡献者名称");
                c.readString(MAX_STRING_BYTES, "贡献说明");
            }

            int groupCount = c.readCount("选项组数量", MAX_GROUPS);
            List<OptionGroup> groups = new ArrayList<>(groupCount);
            Set<String> allOptionIds = new HashSet<>();
            int optionTotal = 0;
            List<String> groupDependencies = new ArrayList<>();
            for (int gi = 0; gi < groupCount; gi++) {
                String groupName = required(c.readString(MAX_NAME_BYTES, "选项组名称"), "选项组名称");
                String groupDescription = nullableText(c.readString(MAX_STRING_BYTES, "选项组说明"));
                readThumbnail(c);
                int type = c.readInt();
                if (type < 0 || type > 3) throw new IOException("TKCL 包含未知的选项组类型");
                c.readString(MAX_NAME_BYTES, "选项组图标");
                c.readInt(); // priority

                int optionCount = c.readCount("选项数量", MAX_OPTIONS_PER_GROUP);
                if (optionCount == 0 && (type == 1 || type == 3)) throw new IOException("TKCL 必选选项组没有任何选项");
                optionTotal += optionCount;
                if (optionTotal > MAX_OPTIONS) throw new IOException("TKCL 选项总数超过安全限制");
                List<String> optionIds = new ArrayList<>(optionCount);
                List<String> optionNames = new ArrayList<>(optionCount);
                List<String> optionDescriptions = new ArrayList<>(optionCount);
                for (int oi = 0; oi < optionCount; oi++) {
                    String optionId = toUlid(c.readBytes(16));
                    if (optionId.equalsIgnoreCase(id) || !allOptionIds.add(optionId))
                        throw new IOException("TKCL 包含重复或冲突的选项 ID");
                    optionIds.add(optionId);
                    optionNames.add(required(c.readString(MAX_NAME_BYTES, "选项名称"), "选项名称"));
                    optionDescriptions.add(nullableText(c.readString(MAX_STRING_BYTES, "选项说明")));
                    readThumbnail(c);
                    readChangelog(c);
                    c.readInt(); // priority
                }

                int defaultCount = c.readCount("默认选项数量", optionCount);
                Set<Integer> defaults = new HashSet<>();
                for (int oi = 0; oi < defaultCount; oi++) {
                    int index = c.readInt();
                    if (index < 0 || index >= optionCount || !defaults.add(index))
                        throw new IOException("TKCL 默认选项索引无效或重复");
                }
                if ((type == 2 || type == 3) && defaults.size() > 1)
                    throw new IOException("TKCL 单选组包含多个默认选项");

                int dependencyCount = c.readCount("选项组依赖数量", MAX_DEPENDENCIES);
                List<String> dependencies = new ArrayList<>(dependencyCount);
                for (int di = 0; di < dependencyCount; di++) dependencies.add(readDependency(c));
                groupDependencies.addAll(dependencies);

                List<Option> options = new ArrayList<>(optionCount);
                for (int oi = 0; oi < optionCount; oi++)
                    options.add(new Option(optionIds.get(oi), optionNames.get(oi), optionDescriptions.get(oi), defaults.contains(oi)));
                groups.add(new OptionGroup(groupName, groupDescription, type, options, dependencies));
            }

            int dependencyCount = c.readCount("模组依赖数量", MAX_DEPENDENCIES);
            List<String> dependencies = new ArrayList<>(dependencyCount + groupDependencies.size());
            for (int di = 0; di < dependencyCount; di++) dependencies.add(readDependency(c));
            dependencies.addAll(groupDependencies);

            long zipOffset = c.position();
            if (zipOffset > MAX_METADATA_BYTES || zipOffset + 4 > size) throw new IOException("TKCL 元数据不完整或超过安全限制");
            try (RandomAccessFile check = new RandomAccessFile(file, "r")) {
                check.seek(zipOffset);
                if (readLittleEndianInt(check) != 0x04034b50) throw new IOException("TKCL 元数据后没有有效的 ZIP 资源区");
            }
            return new PackageInfo(id, name, description, modVersion, author, gameVersion, zipOffset, groups, dependencies);
        } catch (EOFException e) {
            throw new IOException("TKCL 元数据意外结束或已损坏", e);
        }
    }

    /** Extract only the package's base files and explicitly selected option folders. */
    public static void extract(File file, PackageInfo pack, Set<String> selectedOptionIds, File staging,
                               ModImporter.Progress progress) throws IOException {
        if (file == null || pack == null || !file.isFile()) throw new IOException("TKCL 文件或元数据无效");
        Set<String> known = new HashSet<>();
        Set<String> selected = new HashSet<>();
        for (OptionGroup group : pack.optionGroups) {
            int chosen = 0;
            for (Option option : group.options) {
                known.add(option.id);
                boolean yes = containsIgnoreCase(selectedOptionIds, option.id);
                if (yes) { selected.add(option.id); chosen++; }
            }
            if (!group.isMulti() && chosen > 1) throw new IOException("单选选项组不能同时选择多个选项：" + group.name);
            if (group.isRequired() && chosen == 0) throw new IOException("必须为选项组选择至少一个选项：" + group.name);
        }
        if (selectedOptionIds != null) for (String id : selectedOptionIds) if (id == null || !containsIgnoreCase(known, id))
            throw new IOException("选择了 TKCL 中不存在的选项");

        try (FileInputStream in = new FileInputStream(file)) {
            in.getChannel().position(pack.zipOffset);
            // The compressed ZIP length is not an honest uncompressed progress denominator; report the current path without a misleading percentage.
            ModImporter.extractZip(in, staging, 0, progress, ModImporter.MAX_ARCHIVE_ENTRIES,
                    ModImporter.MAX_ARCHIVE_ENTRY_BYTES, ModImporter.MAX_ARCHIVE_TOTAL_BYTES,
                    (name, directory) -> mapPayloadPath(name, directory, pack.id, selected, known));
        }
    }

    private static String mapPayloadPath(String name, boolean directory, String packageId, Set<String> selected,
                                         Set<String> knownOptions) throws IOException {
        String path = name;
        String first = firstComponent(path);
        if (first.equalsIgnoreCase(packageId)) path = afterFirstComponent(path);
        if (path == null || path.isEmpty()) return null;
        first = firstComponent(path);
        if (containsIgnoreCase(knownOptions, first)) {
            if (!containsIgnoreCase(selected, first)) return null;
            path = afterFirstComponent(path);
        } else if (looksLikeUlid(first)) {
            throw new IOException("TKCL 资源区包含元数据中未声明的选项目录");
        }
        if (path == null || path.isEmpty()) {
            if (directory) return null;
            throw new IOException("TKCL 文件路径不完整");
        }
        return path;
    }

    private static String firstComponent(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    private static boolean looksLikeUlid(String value) {
        if (value.length() != 26) return false;
        for (int i = 0; i < value.length(); i++)
            if (ULID_ALPHABET.indexOf(Character.toUpperCase(value.charAt(i))) < 0) return false;
        return true;
    }

    private static String afterFirstComponent(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? "" : path.substring(slash + 1);
    }

    private static boolean containsIgnoreCase(Set<String> values, String wanted) {
        if (values == null) return false;
        for (String value : values) if (value != null && value.equalsIgnoreCase(wanted)) return true;
        return false;
    }

    private static int readChangelog(Cursor c) throws IOException {
        if (c.readInt() != CHANGELOG_MAGIC) throw new IOException("TKCL 模组变更记录标记无效");
        int builderVersion = c.readInt();
        int gameVersion = c.readInt();
        if (builderVersion < 0 || gameVersion < 0) throw new IOException("TKCL 游戏或构建版本号无效");

        int fileCount = c.readCount("变更文件数量", MAX_ITEMS);
        for (int i = 0; i < fileCount; i++) {
            validateMetadataPath(required(c.readString(MAX_NAME_BYTES, "变更文件路径"), "变更文件路径"));
            int type = c.readInt();
            if (type < 0 || type > 2) throw new IOException("TKCL 变更文件类型无效");
            int attributes = c.readInt();
            if ((attributes & ~7) != 0) throw new IOException("TKCL 文件属性包含未知标记");
            int dictionaryId = c.readInt();
            if (dictionaryId < -1) throw new IOException("TKCL 压缩字典编号无效");
            int versions = c.readUnsignedByte();
            for (int vi = 0; vi < versions; vi++) c.readInt(); // -1 means no product-file version in TkSharp metadata
            readFileList(c, "归档文件列表", true);
        }
        readFileList(c, "MALS 文件列表", true);

        int patches = c.readCount("补丁数量", MAX_ITEMS);
        for (int i = 0; i < patches; i++) {
            c.readString(MAX_NAME_BYTES, "补丁模块 ID");
            int entries = c.readCount("补丁条目数量", MAX_ITEMS);
            for (int ei = 0; ei < entries; ei++) { c.readInt(); c.readInt(); }
        }

        int cheats = c.readCount("金手指数量", MAX_ITEMS);
        for (int i = 0; i < cheats; i++) {
            c.readString(MAX_NAME_BYTES, "金手指名称");
            int keys = c.readCount("金手指段落数量", MAX_ITEMS);
            for (int ki = 0; ki < keys; ki++) {
                c.readString(MAX_NAME_BYTES, "金手指段落名称");
                int lines = c.readCount("金手指代码行数", MAX_ITEMS);
                for (int li = 0; li < lines; li++) {
                    int words = c.readCount("金手指代码字数", 4_096);
                    for (int wi = 0; wi < words; wi++) c.readInt();
                }
            }
        }
        readFileList(c, "子 SDK 文件列表", true);
        readFileList(c, "可执行文件列表", true);
        readFileList(c, "保留文件列表", true);
        readFileList(c, "保留文件列表", true);
        return gameVersion;
    }

    private static void readFileList(Cursor c, String label, boolean validatePaths) throws IOException {
        int count = c.readCount(label, MAX_ITEMS);
        for (int i = 0; i < count; i++) {
            String path = required(c.readString(MAX_NAME_BYTES, label), label);
            if (validatePaths) validateMetadataPath(path);
        }
    }

    private static void readThumbnail(Cursor c) throws IOException {
        if (c.readBoolean()) c.readString(MAX_NAME_BYTES, "缩略图路径");
    }

    private static String readDependency(Cursor c) throws IOException {
        String name = nullableText(c.readString(MAX_NAME_BYTES, "依赖模组名称"));
        c.readBytes(16); // ULID
        return name == null || name.isBlank() ? "未命名依赖" : name;
    }

    private static String required(String value, String field) throws IOException {
        if (value == null || value.trim().isEmpty()) throw new IOException("TKCL 缺少" + field);
        return value;
    }

    private static String nullableText(String value) { return value == null ? "" : value; }

    private static void validateMetadataPath(String path) throws IOException {
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/") || (normalized.length() >= 2 && Character.isLetter(normalized.charAt(0)) && normalized.charAt(1) == ':'))
            throw new IOException("TKCL 元数据包含绝对路径");
        for (String part : normalized.split("/", -1)) if (part.equals("..")) throw new IOException("TKCL 元数据包含不安全路径");
    }

    private static String toUlid(byte[] bytes) {
        java.math.BigInteger value = new java.math.BigInteger(1, bytes);
        char[] out = new char[26];
        java.math.BigInteger radix = java.math.BigInteger.valueOf(32);
        for (int i = out.length - 1; i >= 0; i--) {
            java.math.BigInteger[] qr = value.divideAndRemainder(radix);
            out[i] = ULID_ALPHABET.charAt(qr[1].intValue());
            value = qr[0];
        }
        if (value.signum() != 0) throw new IllegalArgumentException("ULID is wider than 128 bits");
        return new String(out);
    }

    private static int readLittleEndianInt(InputStream in) throws IOException {
        int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new EOFException("truncated signature");
        return b0 | b1 << 8 | b2 << 16 | b3 << 24;
    }

    private static int readLittleEndianInt(RandomAccessFile in) throws IOException {
        int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new EOFException("truncated signature");
        return b0 | b1 << 8 | b2 << 16 | b3 << 24;
    }

    private static final class Cursor {
        private final InputStream in;
        private final long fileSize;
        private long position;

        Cursor(InputStream in, long fileSize) { this.in = in; this.fileSize = fileSize; }
        long position() { return position; }

        int readUnsignedByte() throws IOException {
            ensure(1);
            int value = in.read();
            if (value < 0) throw new EOFException("TKCL 元数据提前结束");
            position++;
            return value;
        }

        int readInt() throws IOException {
            int b0 = readUnsignedByte(), b1 = readUnsignedByte(), b2 = readUnsignedByte(), b3 = readUnsignedByte();
            return b0 | b1 << 8 | b2 << 16 | b3 << 24;
        }

        boolean readBoolean() throws IOException {
            int value = readUnsignedByte();
            if (value != 0 && value != 1) throw new IOException("TKCL 布尔字段无效");
            return value != 0;
        }

        int readCount(String label, int max) throws IOException {
            int value = readInt();
            if (value < 0 || value > max) throw new IOException("TKCL " + label + "超出安全范围");
            return value;
        }

        byte[] readBytes(int length) throws IOException {
            if (length < 0) throw new IOException("TKCL 字段长度无效");
            ensure(length);
            byte[] bytes = new byte[length];
            int at = 0;
            while (at < length) {
                int n = in.read(bytes, at, length - at);
                if (n < 0) throw new EOFException("TKCL 元数据提前结束");
                if (n == 0) continue;
                at += n;
                position += n;
            }
            return bytes;
        }

        String readString(int maxBytes, String label) throws IOException {
            int length = readInt();
            if (length == -1) return null;
            if (length < 0 || length > maxBytes || length > MAX_STRING_BYTES)
                throw new IOException("TKCL " + label + "长度超出安全范围");
            byte[] bytes = readBytes(length);
            try {
                return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            } catch (CharacterCodingException e) {
                throw new IOException("TKCL " + label + "不是有效的 UTF-8 文本", e);
            }
        }

        private void ensure(long bytes) throws IOException {
            if (bytes < 0 || position > MAX_METADATA_BYTES - bytes || position > fileSize - bytes)
                throw new IOException("TKCL 元数据长度超过文件或安全边界");
        }
    }
}
