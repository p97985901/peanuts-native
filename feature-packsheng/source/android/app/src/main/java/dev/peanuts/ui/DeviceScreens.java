package dev.peanuts.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings › Screens' picture of this device (ScreensCard) as data: the kind of device (the picture's shape and Screens' icon), its screens and a TV in a
 * picture twice as wide as it is high, what each one shows while a game with a companion plays as the settings are now, and the group of Screens each one
 * leads to. Plain Java, no Android: DeviceScreensJvmTest runs it.
 */
public final class DeviceScreens {
    private DeviceScreens() {}

    /** Screens' groups (SettingsSections), where a screen of the picture leads */
    public static final String SECOND = "副屏", COMPANION = "副屏伴侣", TV = "电视与显示器", DISPLAY = "显示设置";

    /** The kind of device: its name, Screens' icon on it, and the word the page uses for it ("手机") */
    public enum Kind {
        TWO_SCREENS("双屏设备", "companion", "双屏设备"),
        FOLDABLE("折叠屏设备", "foldable", "折叠屏"),
        HANDHELD("掌机设备", "handheld", "掌机"),
        TABLET("平板设备", "tablet", "平板"),
        PHONE("手机", "phone", "手机");
        public final String label, icon, noun;
        Kind(String label, String icon, String noun) { this.label = label; this.icon = icon; this.noun = noun; }
    }

    /**
     * secondScreen: a second screen of the device's own (Companion.hasSecondDisplay); hinge: Android lists a hinge angle sensor; builtInPad: a gamepad that is
     * part of the device, not plugged in or paired; smallestDp and largestDp: the screen's sides. A hinge alone is no foldable: Android's emulator lists one
     * for every phone, and a foldable closed or a flip open is used as a phone. Open like a book its screen is nearly square
     */
    public static Kind kind(boolean secondScreen, boolean hinge, boolean builtInPad, int smallestDp, int largestDp) {
        if (secondScreen) return Kind.TWO_SCREENS;
        if (hinge && largestDp * 2 <= smallestDp * 3) return Kind.FOLDABLE;
        if (builtInPad) return Kind.HANDHELD;
        return smallestDp >= 600 ? Kind.TABLET : Kind.PHONE;
    }

    /** What a box of the picture is: the device's body, a screen with the game, the companion, Android or nothing on it, no TV, a TV's stand, a fold */
    public enum Look { SHELL, GAME, COMPANION, ANDROID, OFF, NO_TV, STAND, FOLD }

    /** One box of the picture: where (fractions of the picture's width and height), what it is, its word, the group it leads to (null: none), and what is said for it */
    public static final class Box {
        public final float l, t, r, b;
        public final Look look;
        public final String word, group, says;
        Box(float l, float t, float r, float b, Look look, String word, String group, String says) {
            this.l = l; this.t = t; this.r = r; this.b = b; this.look = look; this.word = word; this.group = group; this.says = says;
        }
        @Override public String toString() { return look + (word != null ? " " + word : "") + (group != null ? " > " + group : "") + " at " + Math.round(l * W) + "," + Math.round(t * H); }
    }

    /** The settings the picture follows, whether a TV or monitor is connected, and whether the second screen is a clip-on one, above the built-in screen */
    public static final class State {
        public boolean swap, tv, tvPlay, tvCompanion, beside, clipOn;
    }

    // The picture is 200 x 100 units: the device on the left, the TV on the right. Each one-screen device: its body, then its screen
    private static final float W = 200, H = 100;
    private static final float[] TOP = {14, 4, 104, 52}, BOTTOM = {36, 58, 82, 96}, CLIP_ON = {30, 4, 88, 42}, BELOW_IT = {14, 48, 104, 96}, TV_AT = {138, 22, 196, 55};
    private static final float[][] BODY = {
            null,                       // TWO_SCREENS: two screens, no body around them
            {10, 6, 116, 94},           // FOLDABLE: open like a book
            {2, 20, 122, 84},           // HANDHELD: a wide body with its grips
            {4, 10, 120, 90},           // TABLET: sideways
            {4, 26, 120, 78}};          // PHONE: sideways
    private static final float[][] SCREEN = {null, {13, 9, 113, 91}, {24, 27, 100, 77}, {8, 14, 116, 86}, {7, 29, 117, 75}};

    private static Box box(float[] at, Look look, String word, String group, String says) {
        return new Box(at[0] / W, at[1] / H, at[2] / W, at[3] / H, look, word, group, says);
    }

    private static boolean gameOnTv(State s) { return s.tv && s.tvPlay; }

    /** Companion on a TV takes a connected TV only while the game is not there (Companion.companionOnTv) */
    private static boolean companionOnTv(State s) { return s.tv && s.tvCompanion && !s.tvPlay; }

    private static String builtInIs(State s) { return s.clipOn ? "下屏" : "上屏"; }

    private static String secondIs(State s) { return s.clipOn ? "上屏" : "下屏"; }

    /** The boxes of the picture, back to front */
    public static List<Box> picture(Kind k, State s) {
        List<Box> out = new ArrayList<>();
        if (k == Kind.TWO_SCREENS) {
            // the built-in screen on top and the second one below it (the Thor), or a clip-on screen on top of the built-in one
            float[] builtIn = s.clipOn ? BELOW_IT : TOP, second = s.clipOn ? CLIP_ON : BOTTOM;
            String builtInIs = builtInIs(s), secondIs = secondIs(s);
            if (gameOnTv(s)) {   // the game on the TV, the companion on the second screen, the built-in one black (Companion.cover)
                out.add(box(builtIn, Look.OFF, "关闭", TV, builtInIs + "：在电视游玩时熄屏"));
                out.add(box(second, Look.COMPANION, "伴侣", COMPANION, secondIs + "：副屏伴侣"));
            } else {
                float[] game = s.swap ? second : builtIn, other = s.swap ? builtIn : second;
                String gameIs = s.swap ? secondIs : builtInIs, otherIs = s.swap ? builtInIs : secondIs;
                out.add(box(game, Look.GAME, "游戏", SECOND, gameIs + "：游戏画面"));
                // with the companion on a TV, Peanuts closes its page on the other screen (Companion.show): Android's own screen is there
                if (companionOnTv(s)) out.add(box(other, Look.ANDROID, "Android", SECOND, otherIs + "：Android 系统桌面"));
                else out.add(box(other, Look.COMPANION, "伴侣", COMPANION, otherIs + "：副屏伴侣"));
            }
        } else {
            float[] body = BODY[k.ordinal()], screen = SCREEN[k.ordinal()];
            String here = "此" + k.noun;
            out.add(box(body, Look.SHELL, null, null, null));
            if (gameOnTv(s)) out.add(box(screen, Look.COMPANION, "伴侣", COMPANION, here + "：副屏伴侣"));
            else if (s.beside && !companionOnTv(s)) {   // CompanionBeside, as BesideLayout lays it out: side by side, or on a foldable stacked
                float gx = k == Kind.FOLDABLE ? screen[2] : screen[0] + Math.round((screen[2] - screen[0]) * 0.61f);
                float gy = k == Kind.FOLDABLE ? screen[1] + Math.round((screen[2] - screen[0]) * 9 / 16f) : screen[3];
                out.add(box(new float[] {screen[0], screen[1], gx, gy}, Look.GAME, "游戏", DISPLAY, here + "：游戏画面"));
                float[] page = k == Kind.FOLDABLE ? new float[] {screen[0], gy + 1, screen[2], screen[3]} : new float[] {gx + 1, screen[1], screen[2], screen[3]};
                out.add(box(page, Look.COMPANION, "伴侣", COMPANION, here + "：连接手柄时与游戏同屏并排显示伴侣"));
            } else out.add(box(screen, Look.GAME, "游戏", DISPLAY, here + "：游戏画面"));
            if (k == Kind.FOLDABLE) out.add(box(new float[] {62.5f, screen[1], 63.5f, screen[3]}, Look.FOLD, null, null, null));
        }
        if (!s.tv) out.add(box(TV_AT, Look.NO_TV, "无电视", TV, "未连接电视或显示器"));
        else {
            out.add(box(new float[] {163, 55, 171, 63}, Look.STAND, null, null, null));
            out.add(box(new float[] {153, 62, 181, 66}, Look.STAND, null, null, null));
            if (gameOnTv(s)) out.add(box(TV_AT, Look.GAME, "游戏", TV, "电视：游戏画面"));
            else if (companionOnTv(s)) out.add(box(TV_AT, Look.COMPANION, "伴侣", COMPANION, "电视：副屏伴侣"));
            else out.add(box(TV_AT, Look.ANDROID, "Android", TV, "电视：Android 系统输出画面"));
        }
        return out;
    }

    /** One sentence of what the picture shows */
    public static String line(Kind k, State s) {
        String here = "此" + k.noun;
        if (k == Kind.TWO_SCREENS) {
            String builtIn = builtInIs(s), second = secondIs(s);
            if (gameOnTv(s)) return "游玩时，游戏显示在电视上，副屏伴侣显示在" + second + "，" + builtIn + "保持关闭。";
            String game = s.swap ? second : builtIn, other = s.swap ? builtIn : second;
            if (companionOnTv(s)) return "游玩时，游戏显示在" + game + "，副屏伴侣显示在电视上。";
            return "游玩时，游戏显示在" + game + "，副屏伴侣显示在" + other + "。";
        }
        if (gameOnTv(s)) return "游玩时，游戏显示在电视上，副屏伴侣显示在" + here + "上。";
        if (companionOnTv(s)) return "游玩时，游戏显示在" + here + "上，副屏伴侣显示在电视上。";
        if (s.beside) return "连接手柄时，游戏与伴侣并排共享屏幕。未连接手柄时，游戏全屏显示，可通过游戏内菜单中的“副屏伴侣”将其叠加显示在画面上。";
        return "游戏全屏显示，可通过游戏内菜单中的“副屏伴侣”将其叠加显示在画面上。";
    }

    /** The line at the end of Screens about the rows a device without a second screen does not show; null on a device with one */
    public static String missing(Kind k) {
        if (k == Kind.TWO_SCREENS) return null;
        return "“副屏显示”、“无伴侣游戏副屏显示”与“交换主副屏”仅适用于机身自带双屏的设备，当前" + k.noun + "没有内置副屏。";
    }
}
