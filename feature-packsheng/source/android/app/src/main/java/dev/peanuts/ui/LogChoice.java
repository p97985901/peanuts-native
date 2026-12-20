package dev.peanuts.ui;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.peanuts.build.BuildLog;

/**
 * Share log's choice in words ({@link BuildLogUi#shareLog}): whether a place asks between a game run and a build, and for each when it happened and how it
 * ended ("Stopped today at 14:32 after 18 min", "Failed while translating shaders yesterday at 21:05 after 3 min"). The facts come from the files: a run log's
 * name (its start), its last change (its end), its last lines and the game's exit record (ExitWatch's last-exit.txt); a build log's newest run ({@link BuildLog}:
 * its start and end lines, the job's failed step, the last progress line); a job's job.json. No Android class here: LogChoiceJvmTest drives it.
 */
public final class LogChoice {
    /** What a place does: nothing to share, share the run, share the build, or ask which */
    public static final int NONE = 0, RUN = 1, BUILD = 2, ASK = 3;

    /** The on-device job's steps (Job.STEPS) and how a sentence names each */
    static final String[] STEPS = {"identify", "rewrite", "split", "shaders", "pack"};
    static final String[] STEP_WORDS = {"检查游戏文件", "转换游戏代码", "查找着色器", "为本机生成着色器", "完成收尾"};
    /** Prepare's progress words for the same steps (Prepare.STEP_TEXT), as the build log's progress lines carry them */
    static final String[] STEP_TEXT = {"检查游戏文件", "转换游戏代码", "查找着色器", "为本机生成着色器", "完成收尾"};

    /** The same steps' words in English / before 0.1.8 (logs of older builds carry them) */
    static final String[] EN_STEP_TEXT = {"Checking the game files", "Converting the game's code", "Finding the shaders", "Making shaders for this phone", "Finishing up"};
    static final String[] OLD_STEP_TEXT = {"Checking the dump", "Rewriting the game's code", "Finding the shaders", "Translating shaders", "Finishing the pack"};

    private static final Pattern RUN_TIME = Pattern.compile("(\\d{8}-\\d{6})\\.log$");
    private static final Pattern LINE_TIME = Pattern.compile("^(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}) (.*)$");
    private static final Pattern FAILED_AT = Pattern.compile("prepare: the job failed at (\\w+)");
    private static final Pattern PROGRESS = Pattern.compile("^progress (\\w+) -?\\d+ %: (.*) \\(\\d+ s\\)$");

    private LogChoice() {}

    public static int choose(boolean run, boolean build) { return run && build ? ASK : run ? RUN : build ? BUILD : NONE; }

    // ---- Time ----

    /** "今天 14:32", "昨天 21:05", "11月12日 09:10", "2025年12月3日 18:40" (another year) */
    public static String when(long t, long now, TimeZone z) {
        String clock = format("HH:mm", t, z), day = format("yyyyMMdd", t, z);
        if (day.equals(format("yyyyMMdd", now, z))) return "今天 " + clock;
        Calendar y = Calendar.getInstance(z, Locale.ROOT);
        y.setTimeInMillis(now);
        y.add(Calendar.DAY_OF_MONTH, -1);
        if (day.equals(format("yyyyMMdd", y.getTimeInMillis(), z))) return "昨天 " + clock;
        boolean thisYear = format("yyyy", t, z).equals(format("yyyy", now, z));
        return format(thisYear ? "M月d日" : "yyyy年M月d日", t, z) + " " + clock;
    }

    /** How long, in the largest units that matter: "40 秒", "18 分钟", "1 小时", "2 小时 5 分钟" */
    public static String took(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return Math.max(1, s) + " 秒";
        long m = s / 60;
        if (m < 60) return m + " 分钟";
        return m / 60 + " 小时" + (m % 60 == 0 ? "" : " " + m % 60 + " 分钟");
    }

    private static String format(String pattern, long t, TimeZone z) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ENGLISH);
        f.setTimeZone(z);
        return f.format(new Date(t));
    }

    private static long parse(String pattern, String s, TimeZone z) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ROOT);
        f.setTimeZone(z);
        f.setLenient(false);
        try { return f.parse(s).getTime(); } catch (ParseException e) { return -1; }
    }

    // ---- A game run ----

    /** The run's exit record (ExitWatch: last-exit.txt, "key=value" lines, the last of a key wins); an empty map for none */
    public static Map<String, String> record(String text) {
        Map<String, String> m = new HashMap<>();
        if (text == null) return m;
        for (String l : text.split("\n")) {
            int eq = l.indexOf('=');
            if (eq > 0) m.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
        }
        return m;
    }

    /** When a run started, from its log's name (&lt;title ID&gt;-yyyyMMdd-HHmmss.log, selftest-yyyyMMdd-HHmmss.log); -1 when the name has no time */
    public static long runStart(String name, TimeZone z) {
        Matcher m = RUN_TIME.matcher(name == null ? "" : name);
        return m.find() ? parse("yyyyMMdd-HHmmss", m.group(1), z) : -1;
    }

    /**
     * How a run ended, in a word or two; null while it runs. The exit record tells it for the run it names (the newest run of any game): Stop, a crash the app
     * saw, the host's return, or an end the app did not see (Android closed it, or it was swiped away). Any other run is told from the end of its log
     */
    static String runHow(String name, String tail, Map<String, String> rec, boolean alive) {
        String log = tail == null ? "" : tail;
        String st = name != null && name.equals(rec.get("log")) ? rec.get("state") : null;
        if ("running".equals(st) && alive) return null;
        if ("stopped".equals(st)) return "已停止";
        if ("java".equals(st) || "native".equals(st) || crashed(log)) return "已崩溃";
        if ("host_exit".equals(st)) { String rc = rec.get("rc"); return rc == null || rc.equals("0") ? "已结束" : "异常结束"; }
        if (log.contains("FATAL ")) return "异常结束";
        if ("running".equals(st)) return log.contains("graceful exit") ? "已结束" : "已关闭";
        return "已结束";
    }

    /** The lines the host and the launcher write when the game crashes (ExitNotice reads the same) */
    private static boolean crashed(String log) {
        return log.contains("CRASH sig=") || log.contains("[RED] crash:") || log.contains("GPU hang") || log.contains("VK_ERROR_DEVICE_LOST");
    }

    /** A run's line: "已停止于 今天 14:32，耗时 18 分钟", "正在运行，开始于 今天 14:10". modified: the log's last change, the run's end */
    public static String runLine(String name, long modified, String tail, Map<String, String> rec, boolean alive, long now, TimeZone z) {
        long start = runStart(name, z);
        String how = runHow(name, tail, rec, alive);
        if (how == null) return "正在运行，开始于 " + when(start > 0 ? start : modified, now, z);
        return how + "（" + when(modified, now, z) + (start > 0 && modified >= start ? "，耗时 " + took(modified - start) : "") + "）";
    }

    // ---- A build ----

    /** A step of the job (Job.STEPS) as a sentence names it; null for none */
    static String stepWords(String step) {
        for (int i = 0; i < STEPS.length; i++) if (STEPS[i].equals(step)) return STEP_WORDS[i];
        return null;
    }

    /** Where a build was, from its log: the step the job failed at, else the last progress line's step (import, prepare, companion) and words */
    static String where(String failedStep, String step, String detail) {
        String s = stepWords(failedStep);
        if (s != null) return s;
        if (step == null) return null;
        switch (step) {
            case "import": return "导入游戏文件";
            case "companion": return "安装双屏插件";
            case "prepare": break;
            default: return null;
        }
        String d = detail == null ? "" : detail;
        if (d.startsWith("Trying anyway: ")) d = d.substring(15);
        else if (d.startsWith("仍要尝试：")) d = d.substring(5);
        if (d.startsWith("Paused: ")) { int dot = d.indexOf(". "); d = dot < 0 ? "" : d.substring(dot + 2); }
        else if (d.startsWith("已暂停：")) { int dot = d.indexOf("。"); d = dot < 0 ? "" : d.substring(dot + 1); }
        for (int i = 0; i < STEP_TEXT.length; i++) if (d.startsWith(STEP_TEXT[i]) || d.startsWith(EN_STEP_TEXT[i]) || d.startsWith(OLD_STEP_TEXT[i])) return STEP_WORDS[i];
        if (d.startsWith("Checking ") || d.startsWith("正在检查")) return STEP_WORDS[0];
        if (d.startsWith("Finishing graphics setup") || d.startsWith("Completing graphics setup") || d.startsWith("正在完成图形设置")) return "完成图形设置";   // "Completing": logs before 0.1.8
        return "构建游戏";
    }

    /** How a build that did not finish ended, from its end line's failure category (BuildListener's codes) and where it was */
    static String failed(String code, String at) {
        switch (code) {
            case "cancelled": return "已停止";
            case "stalled": return at == null ? "已停止响应" : "在" + at + "时停止响应";
            case "out_of_space": return at == null ? "存储空间不足" : "在" + at + "时存储空间不足";
            case "wrong_version": return "在未测试的游戏版本处停止";
            case "addon_missing": return "因缺少 DLC 而停止";
            case "file_missing": return "因缺少游戏文件而失败";
            case "file_damaged": return "因游戏文件损坏而失败";
            case "invalid_dump": return "因游戏文件不可用而失败";
            default: return at == null ? "构建失败" : "在" + at + "时失败";
        }
    }

    /**
     * The newest build in a build log's text (BuildLog: "yyyy-MM-dd HH:mm:ss.SSS " before every line, each run from its [start] to its [end] line): "已完成..."
     */
    public static String buildLine(String text, boolean runningNow, long now, TimeZone z) {
        if (text == null) return null;
        String[] lines = text.split("\n");
        int from = -1;
        for (int i = lines.length - 1; i >= 0 && from < 0; i--) if (lines[i].contains(BuildLog.START)) from = i;
        long start = -1, last = -1, endAt = -1;
        String end = null, failedStep = null, step = null, detail = null;
        for (int i = Math.max(0, from); i < lines.length; i++) {
            Matcher m = LINE_TIME.matcher(lines[i]);
            if (!m.matches()) continue;
            long t = parse("yyyy-MM-dd HH:mm:ss.SSS", m.group(1), z);
            String body = m.group(2);
            if (t > 0) last = t;
            if (i == from) start = t;
            if (body.startsWith(BuildLog.END)) { end = body.substring(BuildLog.END.length()).trim(); endAt = t; continue; }
            Matcher f = FAILED_AT.matcher(body);
            if (f.find()) failedStep = f.group(1);
            Matcher p = PROGRESS.matcher(body);
            if (p.matches()) { step = p.group(1); detail = p.group(2); }
        }
        if (last < 0) return null;
        if (from < 0) return "已结束（" + when(last, now, z) + "）";
        String how;
        if (end == null) how = runningNow ? null : "应用关闭时停止";
        else if (end.startsWith("ready")) how = "已完成";
        else {
            int a = end.indexOf('('), b = end.indexOf(')');
            String code = a > 0 && b > a ? end.substring(a + 1, b) : "other";
            how = failed(code, where(failedStep, step, detail));
        }
        if (how == null) return "正在构建，开始于 " + when(start > 0 ? start : last, now, z);
        long at = endAt > 0 ? endAt : last;
        return how + "（" + when(at, now, z) + (start > 0 && at >= start ? "，耗时 " + took(at - start) : "") + "）";
    }

    /** A job.json's state (Job: pending, running, paused, failed, done) as a line; updated: its last change, created: its start */
    public static String jobLine(String state, String step, long created, long updated, long now, TimeZone z) {
        String at = stepWords(step);
        long t = updated > 0 ? updated : created;
        String s = state == null ? "" : state;
        if (t <= 0) return s.equals("done") ? "已完成" : s.equals("failed") ? "构建失败" : "尚未开始";
        switch (s) {
            case "done": return "已完成（" + when(t, now, z) + "）";
            case "failed": return (at == null ? "构建失败" : "在" + at + "时失败") + "（" + when(t, now, z) + "）";
            case "paused": return (at == null ? "已暂停" : "在" + at + "时暂停") + "（" + when(t, now, z) + "）";
            case "running": return "正在构建，开始于 " + when(created > 0 ? created : t, now, z);
            default: return "尚未开始";
        }
    }
}
