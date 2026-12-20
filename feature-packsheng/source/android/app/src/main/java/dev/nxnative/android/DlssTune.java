package dev.nxnative.android;

import java.util.Arrays;
import java.util.List;

/**
 * 含 game.tsv dlss_standin 行的游戏所使用的“超分缩放”策略（纯 Java）。
 * 请注意：MODE_NAMES 中“ (”前的算法前缀（GSR 2 / FSR 1 / Bilinear / FSR 3.1）被 GameSettings.shortName 与 test_android_recommend.py 引用。
 */
final class DlssTune {
    private DlssTune() {}

    static final String[] CLARITY_NAMES = {"最稳定", "稳定", "均衡", "清晰", "最清晰"};
    static final String[] CLARITY_NOTES = {"", "", "", "", "（战斗场景中可能会有闪烁）"};
    static final int CLARITY_DEFAULT = 2;
    static final int[] SHARPS = {0, 5, 10, 15, 20, 25, 30};
    static final int SHARP_DEFAULT = 3;   // 15

    static String clarityName(int i) { return CLARITY_NAMES[i] + CLARITY_NOTES[i]; }
    static String[] clarityNames() { String[] n = new String[CLARITY_NAMES.length]; for (int i = 0; i < n.length; i++) n[i] = clarityName(i); return n; }
    static String sharpName(int i) { return SHARPS[i] == 0 ? "关闭" : String.valueOf(SHARPS[i]); }
    static String[] sharpNames() { String[] n = new String[SHARPS.length]; for (int i = 0; i < n.length; i++) n[i] = sharpName(i); return n; }
    static int clamp(int v, int n, int dflt) { return v >= 0 && v < n ? v : dflt; }

    /** 超分缩放各模式（保留“ (”前算法代号供程序匹配与精简显示） */
    static final String[] MODE_NAMES = {"GSR 2 (画面平滑)", "FSR 1 (锐利快速)", "Bilinear (最快最柔和)", "FSR 3.1 (锐利稳定)"};
    static final int[] MODE_DLSS = {3, 2, 1, 4};
    static final int MODE_DEFAULT = 0, MODE_GSR2 = 0, MODE_FSR1 = 1, MODE_FSR3 = 3;
    /** 当前模式需展示哪些滑动条 */
    static boolean showsClarity(int mode) { return clamp(mode, MODE_NAMES.length, MODE_DEFAULT) == MODE_GSR2; }
    static boolean showsSharp(int mode) { int m = clamp(mode, MODE_NAMES.length, MODE_DEFAULT); return m == MODE_GSR2 || m == MODE_FSR1 || m == MODE_FSR3; }
    static String sharpTitle(int mode) { int m = clamp(mode, MODE_NAMES.length, MODE_DEFAULT); return m == MODE_FSR1 ? "FSR 锐度" : m == MODE_FSR3 ? "锐度" : "时域锐度"; }

    /** 显示端缩放方式 */
    static final int PRESENT_FSR = 0, PRESENT_BILINEAR = 1, PRESENT_NEAREST = 2, PRESENT_SGSR = 3;
    static final int UPSCALER_COUNT = 5, UPSCALER_DEFAULT = 4;
    static int presentOf(int ndsrChoice) {
        switch (clamp(ndsrChoice, UPSCALER_COUNT, UPSCALER_DEFAULT)) {
            case 0: return PRESENT_NEAREST;
            case 1: case 3: return PRESENT_BILINEAR;
            case 2: return PRESENT_FSR;
            default: return PRESENT_SGSR;
        }
    }

    static List<String> lines(int mode, int clarity, int sharpIndex, int ndsrChoice, float screenSharp) {
        int m = clamp(mode, MODE_NAMES.length, MODE_DEFAULT), p = presentOf(ndsrChoice);
        List<String> l = new java.util.ArrayList<>();
        l.add("DM_VK_DLSS=" + MODE_DLSS[m]);
        l.addAll(lines(clarity, sharpIndex));
        l.add("DM_VK_FSR=" + (p == PRESENT_FSR ? 1 : 0));
        l.add("DM_VK_FSR_SHARP=" + screenSharp);
        l.add("DM_VK_PRESENT_NEAREST=" + (p == PRESENT_NEAREST ? 1 : 0));
        l.add("DM_VK_PRESENT_SGSR=" + (p == PRESENT_SGSR ? 1 : 0));
        return l;
    }

    static List<String> lines(int clarity, int sharpIndex) {
        int sh = SHARPS[clamp(sharpIndex, SHARPS.length, SHARP_DEFAULT)];
        return Arrays.asList("DM_VK_GSR2_CLARITY=" + clamp(clarity, CLARITY_NAMES.length, CLARITY_DEFAULT), "DM_VK_DLSS_SHARP=" + sh,
                             "DM_VK_FSR3_SHARP=" + String.format(java.util.Locale.ROOT, "%.2f", sh / 30f));
    }
}
