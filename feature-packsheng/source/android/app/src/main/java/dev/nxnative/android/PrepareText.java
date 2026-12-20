package dev.nxnative.android;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 准备/构建流程的玩家向说明文案（纯 Java：PrepareTextJvmTest 在 JVM 上运行测试）。
 * 主文本保持简明易懂，路径、退出码及 [RED] 错误行均保留在详情与构建日志中。
 */
public final class PrepareText {
    private PrepareText() {}

    static final String FIX_RETRY = "retry", FIX_ANYWAY = "anyway", FIX_NONE = "none", FIX_UPDATE = "update";

    /** vk_android_build.py check_translator 的固定拒绝文本（不可改动） */
    static final String XLATE_MISMATCH = "translator does not match the lock file: ";

    static final String XLATE_MISMATCH_TEXT = "当前应用版本的着色器编译器与其他组件不匹配，重试无法解决此问题。请安装最新版本应用，或分享构建日志以反馈问题。";

    /** What a failure the app cannot name asks of the player: the card keeps the tool's own words for Details and the build log */
    static final String RETRY_SHARE = "请点击“重试”。若仍失败，请分享构建日志以反馈问题。";

    static final String ID_PROFILE_KEY = "build-profile-key", ID_TOOL_BUG = "build-tool-bug", ID_READ = "build-read-error", ID_EXCEPTION = "build-tool-error",
            ID_XLATE = "build-xlate-mismatch", ID_DAMAGED = "build-file-damaged", ID_MEMORY = "build-memory", ID_SPACE = "build-storage-full",
            ID_SHADERS_FAILED = "build-shaders-failed", ID_SHADERS_ABSENT = "build-shaders-absent", ID_KILLED = "build-killed", ID_STOPPED = "build-tool-stopped",
            ID_APP = "build-app-error", ID_KILLED_AGAIN = "build-killed-repeatedly";

    static final Pattern PROFILE_KEY = Pattern.compile("KeyError: '[^']*game\\.tsv has no key (\\w+)'");
    static final Pattern BUG_EXCEPTION = Pattern.compile("^(KeyError|TypeError|AttributeError|AssertionError|NameError|UnboundLocalError|ZeroDivisionError"
            + "|NotImplementedError|RecursionError|SyntaxError|LookupError)\\b");
    static final Pattern READ_EXCEPTION = Pattern.compile("^(OSError|IOError|EOFError|FileNotFoundError|PermissionError|IsADirectoryError|UnicodeDecodeError|BlockingIOError)\\b");
    private static final Pattern REPO_COPY = Pattern.compile("/data/(?:data|user/\\d+)/[\\w.]+/files/pack/[0-9a-f]+/repo/");

    /** 详情开头的技术行：id、步骤、退出码与工具原因（缩短应用内部的仓库副本路径） */
    static String tech(String id, String step, int code, String red) {
        return id + ": " + step + ", code " + code + (red.isEmpty() ? "" : ", " + REPO_COPY.matcher(red).replaceAll(""));
    }

    private static Failure coded(String id, String step, int code, String red, Failure f) {
        Failure c = new Failure(f.text, tech(id, step, code, red) + "\n" + f.detail, f.fix, f.cause, f.lacks, f.of);
        c.id = id;
        return c;
    }

    static final class Failure {
        final String text, detail, fix;
        final String cause;
        final long lacks, of;
        /** The error's stable id (ID_*, "build-..."; job.json's error_id, the first word of Details), or "" for a failure that has none yet */
        String id = "";

        Failure(String text, String detail, String fix, String cause, long lacks, long of) {
            this.text = text; this.detail = detail == null ? "" : detail; this.fix = fix; this.cause = cause; this.lacks = lacks; this.of = of;
        }

        Failure(String text, String detail, String fix) { this(text, detail, fix, "", 0, 0); }
    }

    static final String CAUSE_ADDON = "addon_not_imported";
    public static final String CAUSE_DAMAGED = "game_file_damaged";
    /** shader_split.py 检测到文件损坏时输出的 [RED] 固定文本（不可改动） */
    static final String DAMAGED = ": the game file is damaged: ";

    static final String ANYWAY_WARNING = "跳过此项检查继续构建可能导致游戏无法启动、崩溃、或出现部分贴图和画面缺失。此构建组合尚未经过验证。你的游戏本体与存档不会被修改。";

    static String lower(String s) { return s.isEmpty() ? s : s.substring(0, 1).toLowerCase(Locale.ROOT) + s.substring(1); }

    static String capital(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1); }

    /** 解析底层工具非零退出的错误原因并返回玩家友好的失败信息 */
    static Failure toolStopped(String step, int code, String lastRed, String log) {
        String red = lastRed == null ? "" : lastRed.replaceFirst("^\\[RED\\]\\s*", "").trim();
        String detail = step + "结束，退出码：" + code + "。" + (red.isEmpty() ? "" : "\n最后错误：" + red) + (log == null ? "" : "\n日志：" + log);
        String what = step + "已中止。";
        if (red.startsWith(XLATE_MISMATCH))
            return coded(ID_XLATE, step, code, red, new Failure(what + XLATE_MISMATCH_TEXT, detail, FIX_UPDATE));
        if (red.contains(DAMAGED))
            return coded(ID_DAMAGED, step, code, red, new Failure(what + "游戏文件已损坏：" + shown(red.substring(0, red.indexOf(DAMAGED))) + "。请重新拷贝或提取游戏文件后再次导入。",
                    detail, FIX_NONE, CAUSE_DAMAGED, 0, 0));
        if (red.contains("MemoryError") || red.contains("out of memory") || code == 137)
            return coded(ID_MEMORY, step, code, red, new Failure(what + "设备内存不足。请关闭其他后台应用后点击“重试”。", detail, FIX_RETRY));
        if (red.contains("No space left") || red.contains("ENOSPC"))
            return coded(ID_SPACE, step, code, red, new Failure(what + "设备存储空间已满。请清理部分空间后点击“重试”。", detail, FIX_RETRY));
        if (red.contains("did not build: no library written"))
            return coded(ID_SHADERS_FAILED, step, code, red, new Failure(what + "部分着色器编译失败。点击“仍要构建”可跳过这些着色器继续完成，但部分特效可能无法显示。", detail, FIX_ANYWAY));
        if (red.contains("are not in the package"))
            return coded(ID_SHADERS_ABSENT, step, code, red, new Failure(what + "游戏文件中缺少当前游戏版本所需的着色器。如果你已重新提取游戏文件，请点击“重试”。", detail, FIX_RETRY));
        if (red.contains("Killed") || code == -9)
            return coded(ID_KILLED, step, code, red, new Failure(what + "系统强制结束了此进程。请关闭其他后台应用后点击“重试”。", detail, FIX_RETRY));
        Matcher key = PROFILE_KEY.matcher(red);
        if (key.find())
            return coded(ID_PROFILE_KEY, step, code, red, new Failure(step + "已中止：当前应用版本对该游戏的配置缺少 \"" + key.group(1) + "\" 项，重试仍会在此停止。请前往“设置 › 更新”检查是否有新版本，或分享构建日志反馈。", detail, FIX_UPDATE));
        Matcher bug = BUG_EXCEPTION.matcher(red);
        if (bug.find())
            return coded(ID_TOOL_BUG, step, code, red, new Failure(step + "因应用工具内部错误（" + bug.group(1) + "）而中止，重试仍会在此停止。请前往“设置 › 更新”检查是否有新版本，或分享构建日志反馈。", detail, FIX_UPDATE));
        Matcher io = READ_EXCEPTION.matcher(red);
        if (io.find())
            return coded(ID_READ, step, code, red, new Failure(step + "已中止：无法读写文件（" + io.group(1) + "）。" + RETRY_SHARE, detail, FIX_RETRY));
        if (StopReason.EXCEPTION.matcher(red).matches() || red.contains("Traceback") || red.contains(".py:"))
            return coded(ID_EXCEPTION, step, code, red, new Failure(step + "因意外异常而中止。" + RETRY_SHARE, detail, FIX_RETRY));
        return coded(ID_STOPPED, step, code, red, new Failure(what + RETRY_SHARE, detail, FIX_RETRY));
    }

    static final class StopReason {
        static final Pattern EXCEPTION = Pattern.compile("^(?:[A-Za-z_][A-Za-z0-9_]*\\.)*[A-Za-z_][A-Za-z0-9_]*(?:Error|Exception|Exit|Interrupt)(?::\\s.*)?$");
        private boolean inTrace;
        volatile String reason;

        boolean line(String line) {
            if (line.startsWith("[RED] ")) { reason = line; inTrace = false; return true; }
            if (line.startsWith("Traceback (most recent call last):")) inTrace = true;
            else if (inTrace && EXCEPTION.matcher(line).matches()) { reason = line; inTrace = false; }
            return false;
        }
    }

    static Failure crashed(String step, String exception) {
        Failure f = new Failure(step + "因应用内部错误而中止。" + RETRY_SHARE, ID_APP + ": " + step + ", " + exception, FIX_RETRY);
        f.id = ID_APP;
        return f;
    }

    static Failure killed(String step, int times) {
        Failure f = new Failure("在" + step + "期间系统已连续结束构建 " + times + " 次。请关闭其他应用后点击“重试”。",
                ID_KILLED_AGAIN + ": " + step + ", 系统连续中止 " + times + " 次\n"
                + "如系统因内存不足结束后台任务，请关闭其他应用后再重试。若仍持续中止，请分享构建日志反馈。", FIX_RETRY);
        f.id = ID_KILLED_AGAIN;
        return f;
    }

    static Failure shadersDiffer(String name, String version, String detail) {
        return new Failure("游戏文件中的着色器与本应用登记的" + forGame(name, version) + "信息不一致，文件可能不完整或已被修改。请重新提取游戏文件后点击“重试”，或点击“仍要构建”。", detail, FIX_ANYWAY);
    }

    private static String count(long n) { return String.format(Locale.getDefault(), "%,d", n); }

    private static String forGame(String name, String version) { return name + (version == null || version.isEmpty() ? "" : "（" + version + "）"); }

    static String shown(String romfsPath) { return romfsPath.replaceFirst("^/+", "").replace("/", " › "); }

    static Failure addonNotImported(String name, long absent, long total, String file, boolean nup, String detail) {
        return new Failure(name + " 共登记的 " + count(total) + " 个着色器中有 " + count(absent) + " 个缺失，且均来自你的游戏文件中不存在的目录，例如 " + shown(file)
                + "。可能的原因是未一并导入游戏 DLC：如果你有此游戏的 DLC，" + (nup ? "请在“设置 › 游戏库”中添加 DLC 文件夹，然后在游戏页面点击“重新导入”"
                : "请将游戏与 DLC 一并重新提取后点击“重试”") + "。点击“仍要构建”可在缺少这些着色器的情况下继续构建，对应材质可能无法显示。",
                detail, FIX_ANYWAY, CAUSE_ADDON, absent, total);
    }

    static Failure shadersDiffer(String name, String version, long missing, long total, String example, String detail) {
        return new Failure(forGame(name, version) + " 登记的 " + count(total) + " 个着色器中有 " + count(missing) + " 个未在你的游戏文件中找到"
                + (example.startsWith("/") ? "（例如来自 " + shown(example) + "）" : "") + "。游戏文件可能不完整或已被修改。请重新提取游戏文件后点击“重试”，或点击“仍要构建”。",
                detail, FIX_ANYWAY);
    }

    static Failure shadersDifferUnread(String name, String version, String detail) {
        return new Failure(shadersDiffer(name, version, detail).text + " 如果你拥有该游戏的 DLC，可能是游戏文件中尚未包含对应 DLC。", detail, FIX_ANYWAY);
    }

    static Failure noShadersRead(String name, String detail) {
        return new Failure("未在 " + name + " 的游戏文件中找到任何着色器，若继续游戏将无法绘制画面，构建已取消。请重新提取游戏文件后点击“重试”。若仍失败，请分享构建日志以反馈问题。", detail, FIX_RETRY);
    }

    static Failure notIncluded(String sentence) { return new Failure(sentence, "", FIX_NONE); }

    static String failedText(String step, String error, boolean structured) {
        if (structured && !error.isEmpty()) return error;
        return "构建在" + step + "阶段中止。请点击“重试”，详情中记录了具体原因。";
    }

    public static String failureSummary(String step, String error, String detail) {
        String summary = error.split("\n", 2)[0].trim();
        return summary.isEmpty() ? step + "已中止。" + RETRY_SHARE : summary;
    }

    static String failedDetail(String error, String detail, boolean structured) { return structured ? detail : error; }

    static String progressLine(long percent, boolean during, long done, long total, String eta, long kept) {
        StringBuilder s = new StringBuilder(String.format(Locale.getDefault(), "%d%%", percent));
        if (total > 0) {
            if (during) s.append(String.format(Locale.getDefault(), "，剩余 %,d 个着色器", Math.max(0, total - done)));
            else if (done > 0) s.append(String.format(Locale.getDefault(), "，已完成 %,d / %,d 个着色器", done, total));
            else s.append(String.format(Locale.getDefault(), "，待处理 %,d 个着色器", total));
        } else if (kept > 0) {
            s.append("，着色器已是最新");
        }
        if (during && eta != null && !eta.isEmpty()) s.append("，").append(eta);
        if (kept > 0 && total > 0) s.append(String.format(Locale.getDefault(), "（已复用 %,d 个）", kept));
        return s.toString();
    }

    static String withNote(String step, String note, String count) {
        return step + (note == null || note.isEmpty() ? "" : "：" + note) + (count == null || count.isEmpty() ? "" : "，" + count);
    }

    static String quietText(long seconds) {
        if (seconds < 60) return "";
        long m = seconds / 60;
        return m < 60 ? "，仍在后台处理中（" + m + " 分钟未更新进度）"
                : String.format(Locale.getDefault(), "，仍在后台处理中（%d 小时 %02d 分钟未更新进度）", m / 60, m % 60);
    }

    static String keepText(long done, long total) {
        return "正在保留此前已编译的着色器" + (total > 0 ? String.format(Locale.getDefault(), "：%,d / %,d", Math.min(done, total), total) : "");
    }

    static String countText(boolean files, long done, long total, String part) {
        String c = total > 0 ? String.format(Locale.getDefault(), files ? "%,d / %,d 个文件" : "%,d / %,d", done, total) : "";
        String p = part != null && part.matches("\\d+%") ? "大文件进度 " + part : "";
        return c.isEmpty() ? p : p.isEmpty() ? c : c + "，" + p;
    }

    static String stepCountText(String step, boolean files, long done, long total, String part) {
        String count = files ? (total > 0 ? String.format(Locale.getDefault(), "：%,d / %,d 个文件", done, total) : "")
                : total > 1 ? String.format(Locale.getDefault(), "：%,d / %,d", done, total) : total == 1 || done == 0 ? "" : String.format(Locale.getDefault(), "：%,d", done);
        return step + count + (part != null && part.matches("\\d+%") ? (count.isEmpty() ? "：" : "，") + "大文件进度 " + part : "");
    }

    static String needsPreparing(boolean packThere, boolean unfinished, boolean jobStopped) {
        if (jobStopped) return "上次构建未完成。点击“继续准备”可从中断处继续。";
        if (unfinished) return "该游戏的构建未完成。点击“准备”即可完成构建（耗时数分钟，已有着色器会保留）。";
        if (packThere) return "无法读取该游戏的构建包。点击“准备”可重新构建。";
        return "尚未构建。点击“准备”以根据你的游戏文件进行构建。";
    }

    /** vk_android_build.py open_packs 固定输出格式（不可改动） */
    private static final Pattern MISSING = Pattern.compile("^\\[RED\\] (\\d+) of the (\\d+) shaders to build are not in the package .*library is written without them");

    static long[] missingShaders(String line) {
        Matcher m = MISSING.matcher(line);
        return m.find() ? new long[] {Long.parseLong(m.group(1)), Long.parseLong(m.group(2))} : null;
    }

    static String missingShadersText(long n, long of, String supported) {
        return String.format(Locale.US, "共 %,d 个着色器中缺少 %,d 个（当前游戏版本未包含），部分特效可能无法绘制。完整着色器位于 %s 中。", of, n, supported);
    }
}
