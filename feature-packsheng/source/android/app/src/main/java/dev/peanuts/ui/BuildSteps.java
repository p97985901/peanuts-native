package dev.peanuts.ui;

import android.content.Context;

import dev.peanuts.build.BuildHistory;
import dev.peanuts.build.BuildListener;
import dev.peanuts.build.BuildPipeline;
import dev.peanuts.build.BuildQueue;
import dev.peanuts.build.BuildRequest;
import dev.peanuts.build.BuildTime;
import dev.peanuts.build.ModBuildPipeline;

import java.util.Map;

/**
 * A build as the Builds page and a game's Build area show it while it runs: its steps in words, the one it is in and how far, its percent and the time left
 * (BuildTime, from the builds this device ran before), and why a stopped build stopped, in words. The numbers come from BuildPipeline (a game's own build) or
 * ModBuildPipeline (a build with mods, which has no steps of its own here).
 */
final class BuildSteps {
    private BuildSteps() {}

    /** 构建阶段按执行顺序排列的名称（对应 BuildHistory 常量） */
    static final String[] NAMES = {"导入游戏文件", "转换游戏代码", "查找着色器", "为本机编译着色器", "收尾打包",
            "安装双屏伴侣"};

    /** What runs now */
    static final class Now {
        String titleId = "", name = "";
        int id, percent, stage = -1, stagePercent = -1;
        long left = -1;
        long[] times = new long[BuildHistory.STEPS];
        String detail = "";
        boolean mods, importing, companion;
        BuildTime.Estimate estimate;
    }

    /** The build that runs now (a game's own, else one with mods), null when none runs */
    static Now now(Context c) {
        int id = BuildPipeline.running();
        if (id != 0) {
            Map<String, Object> s = BuildPipeline.snapshot();
            Now n = new Now();
            n.id = id;
            if (s != null) {
                n.titleId = String.valueOf(s.get("title_id"));
                n.name = String.valueOf(s.get("name"));
                Object p = s.get("percent");
                n.percent = p instanceof Integer ? (Integer) p : 0;
                n.detail = String.valueOf(s.get("detail"));
            }
            BuildQueue.Item it = BuildPipeline.queue(c).get(id);
            BuildRequest r = it == null ? null : it.request;
            if (it != null && n.name.isEmpty()) n.name = it.name();
            n.importing = r != null && r.needsImport();
            n.companion = r != null && r.companionPackage != null;
            n.estimate = estimate(c, n.titleId, r == null || !r.needsImport() ? 0 : BuildPipeline.importBytes(r), n.companion);
            n.stage = BuildPipeline.stage();
            n.times = BuildPipeline.stageTimes();
            double f = BuildPipeline.stageFraction();
            if (n.stage >= 0 && f < 0 && n.estimate.ms[n.stage] > 0) f = Math.min(0.95, Math.max(0, n.times[n.stage]) / (double) n.estimate.ms[n.stage]);   // a step without a count: by its time
            n.stagePercent = f < 0 ? -1 : (int) Math.round(f * 100);
            long planned = BuildPipeline.leftMs();   // as the bar plans it (BuildPercent), else from the history's estimate
            n.left = planned >= 0 ? planned : n.stage < 0 ? n.estimate.total : BuildTime.left(n.estimate, n.stage, Math.max(0, f));
            return n;
        }
        if (ModBuildPipeline.running() != 0) {
            Now n = new Now();
            n.id = ModBuildPipeline.running();
            n.mods = true;
            n.titleId = ModBuildPipeline.runningTitle();
            n.name = ModBuildPipeline.runningName();
            n.percent = ModBuildPipeline.percent();
            n.detail = ModBuildPipeline.detail();
            return n;
        }
        return null;
    }

    /** How long a build of this game takes here: the import's bytes (0: none), its profile's shader count, the companion after it */
    static BuildTime.Estimate estimate(Context c, String titleId, long importBytes, boolean companion) {
        BuildTime.Plan p = new BuildTime.Plan();
        p.importBytes = importBytes;
        p.shaders = Upstream.shaderTotal(titleId);
        p.companion = companion;
        BuildHistory h = BuildPipeline.history(c);
        return BuildTime.of(h == null ? null : h.list(), p);
    }

    /** 单步耗时：“3 分钟”、“不足 1 分钟”；未计时时返回空字符串 */
    static String took(long ms) {
        if (ms < 0) return "";
        if (ms < 60_000) return "不足 1 分钟";
        return Math.round(ms / 60_000.0) + " 分钟";
    }

    /** 是否执行此步骤（导入仅在需要导入的游戏文件时运行，伴侣仅在构建后安装时运行） */
    static boolean runs(Now n, int step) {
        if (step == BuildHistory.IMPORT) return n.importing || n.stage == BuildHistory.IMPORT;
        if (step == BuildHistory.COMPANION) return n.companion || n.stage == BuildHistory.COMPANION;
        return true;
    }

    /** 构建中止原因的完整说明（优先保留信息首行的具体详情） */
    static String cause(String code, String message) {
        String first = message == null ? "" : message.split("\n")[0].trim();
        if (code == null) code = "";
        switch (code) {
            case BuildListener.CANCELLED: return first.startsWith("Paused") || first.startsWith("已暂停") ? first : "已由你手动停止，此前已完成的内容已保留。";
            case BuildListener.OUT_OF_SPACE: return first.isEmpty() ? "设备剩余空间不足，此前已完成的内容已保留。" : first;
            case BuildListener.ADDON_MISSING: return first.isEmpty() ? "着色器构建需要尚未导入的 DLC 内容。" : first;
            case BuildListener.FILE_MISSING: return first.isEmpty() ? "游戏文件已不在原有位置。" : first;
            case BuildListener.WRONG_VERSION: return first.isEmpty() ? "此游戏版本尚未经过测试。" : first;
            default: return first.isEmpty() ? "构建已中止。" : first;
        }
    }

    /** 列表中展示的中止原因简述 */
    static String shortCause(String code) {
        if (code == null) code = "";
        switch (code) {
            case BuildListener.CANCELLED: return "已手动停止";
            case BuildListener.OUT_OF_SPACE: return "已中止：存储空间不足";
            case BuildListener.ADDON_MISSING: return "已中止：着色器需要 DLC";
            case BuildListener.FILE_MISSING: return "已中止：找不到游戏文件";
            case BuildListener.FILE_DAMAGED: return "已中止：游戏文件已损坏";
            case BuildListener.WRONG_VERSION: return "已中止：未经测试的游戏版本";
            case BuildListener.INVALID_DUMP: return "已中止：无法使用当前游戏文件";
            case BuildListener.STALLED: return "已中止：构建长时间无进度";
            default: return "已中止";
        }
    }
}
