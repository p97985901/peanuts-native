package dev.nxnative.android;

import android.content.Context;
import android.content.SharedPreferences;

/** 启动器自身及每游戏设置存储（触控布局保存在 TouchControls）。 */
final class Prefs {
    private Prefs() {}

    @SuppressWarnings("deprecation")
    static SharedPreferences open(Context c, String name) { return c.getSharedPreferences(name, Context.MODE_MULTI_PROCESS); }
    static SharedPreferences of(Context c) { return open(c, "launcher"); }

    static boolean overlay(Context c) { return of(c).getBoolean("overlay", true); }
    static void overlay(Context c, boolean on) { of(c).edit().putBoolean("overlay", on).commit(); }

    static long bananasPopped(Context c) { return of(c).getLong("bananas_popped", 0); }
    static long addBananaPopped(Context c) { long n = bananasPopped(c) + 1; of(c).edit().putLong("bananas_popped", n).commit(); return n; }

    static boolean overlayItem(Context c, String key) { return of(c).getBoolean("overlay_" + key, true); }
    static void overlayItem(Context c, String key, boolean on) { of(c).edit().putBoolean("overlay_" + key, on).commit(); }

    static final String[] WINDOWS = {"original", "2560x1440", "1920x1080", "1280x720", "960x540", "848x480"},
            WINDOW_NAMES = {"原生（游戏自身分辨率）", "手机 1440p (2560x1440)", "手机 1080p (1920x1080)", "手机 720p (1280x720)", "手机 540p (960x540)", "手机 480p (848x480)"},
            WINDOW_SHORT = {"原生", "1440p", "1080p", "720p", "540p", "480p"};
    static final String WINDOW_DEFAULT = "1920x1080";
    static String windowName(String v, boolean shortName) {
        int i = java.util.Arrays.asList(WINDOWS).indexOf(v);
        return i < 0 ? v : (shortName ? WINDOW_SHORT : WINDOW_NAMES)[i];
    }
    static String window(Context c) { return of(c).getString("window", WINDOW_DEFAULT); }
    static void window(Context c, String v) { of(c).edit().putString("window", v).commit(); }

    static String gameKey(String key, String titleId) { return key + "@" + titleId; }
    static boolean rumble(Context c) { return of(c).getBoolean("rumble", true); }
    static void rumbleDefault(Context c, boolean on) { of(c).edit().putBoolean("rumble", on).commit(); }
    static boolean rumble(Context c, String titleId) { return of(c).getBoolean(gameKey("rumble", titleId), rumble(c)); }
    static void rumble(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("rumble", titleId), on).commit(); }

    static boolean pinThreads(Context c) { return of(c).getBoolean("pin_threads", false); }
    static void pinThreadsDefault(Context c, boolean on) { of(c).edit().putBoolean("pin_threads", on).commit(); }
    static boolean pinThreads(Context c, String titleId) { return of(c).getBoolean(gameKey("pin_threads", titleId), pinThreads(c)); }
    static void pinThreads(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("pin_threads", titleId), on).commit(); }

    static void dropXboxSwap(Context c) {
        SharedPreferences sp = of(c);
        SharedPreferences.Editor e = null;
        for (String k : new java.util.ArrayList<>(sp.getAll().keySet())) {
            if (!k.equals("xbox_buttons") && !k.startsWith("xbox_buttons@")) continue;
            if (e == null) e = sp.edit();
            int v; try { v = sp.getInt(k, 0); } catch (ClassCastException x) { v = 0; }
            String id = k.startsWith("xbox_buttons@") ? k.substring("xbox_buttons@".length()) : null;
            String map = id == null ? padMap(c) : padMap(c, id);
            if (v == 2 && map.isEmpty()) e.putString(id == null ? "pad_map" : gameKey("pad_map", id), "BUTTON_A=A,BUTTON_B=B");
            e.remove(k);
        }
        if (e != null) e.commit();
    }

    static String padFirst(Context c) { return of(c).getString("pad_first", ""); }
    static void padFirst(Context c, String key) { of(c).edit().putString("pad_first", key == null ? "" : key).commit(); }

    static String padMap(Context c) { return of(c).getString("pad_map", !BuildConfig.NX_PEANUTS_ID.isEmpty() ? PEANUTS_PAD_MAP : ""); }
    static final String PEANUTS_PAD_MAP = "BUTTON_A=A,BUTTON_B=B,BUTTON_X=X,BUTTON_Y=Y";
    static void padMapDefault(Context c, String spec) { of(c).edit().putString("pad_map", spec == null ? "" : spec).commit(); }
    static void padMapReset(Context c) { of(c).edit().remove("pad_map").commit(); }
    static String padMap(Context c, String titleId) { return of(c).getString(gameKey("pad_map", titleId), padMap(c)); }
    static boolean ownPadMap(Context c, String titleId) { return of(c).contains(gameKey("pad_map", titleId)); }
    static void padMap(Context c, String titleId, String spec) { put(c, gameKey("pad_map", titleId), spec); }

    static final String[] ROTATION_NAMES = {"横屏", "自动"};
    static boolean rotationAuto(Context c) { return of(c).getBoolean("rotation_auto", false); }
    static void rotationAuto(Context c, boolean on) { of(c).edit().putBoolean("rotation_auto", on).commit(); }
    static final String[] DISPLAY_NAMES = {"适应屏幕（保持比例）", "拉伸至全屏"};
    static boolean stretch(Context c, String titleId) { return of(c).getBoolean(gameKey("stretch", titleId), false); }
    static void stretch(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("stretch", titleId), on).commit(); }
    static int pictureSize(Context c, String titleId) { return PictureFit.size(of(c).getInt(gameKey("picture_size", titleId), PictureFit.SIZE_MAX)); }
    static void pictureSize(Context c, String titleId, int pct) { of(c).edit().putInt(gameKey("picture_size", titleId), PictureFit.size(pct)).commit(); }

    static int panelSize(Context c) { return PanelLook.of(of(c).getInt("panel_size", PanelLook.NORMAL)); }
    static void panelSize(Context c, int v) { of(c).edit().putInt("panel_size", PanelLook.of(v)).commit(); }
    static int panelPad(Context c) { return PadPanel.open(of(c).getInt("panel_pad", PadPanel.OPEN_BOTH)); }
    static void panelPad(Context c, int v) { of(c).edit().putInt("panel_pad", PadPanel.open(v)).commit(); }
    static boolean panelHinted(Context c) { return of(c).getBoolean("panel_hint", false); }
    static void panelHinted(Context c, boolean v) { of(c).edit().putBoolean("panel_hint", v).commit(); }
    static int panelText(Context c) { return PanelLook.of(of(c).getInt("panel_text", PanelLook.NORMAL)); }
    static void panelText(Context c, int v) { of(c).edit().putInt("panel_text", PanelLook.of(v)).commit(); }

    static final int[] PACE_CAPS = {0, 45, 40, 30, 20};
    static int paceMax(String titleId) { return FrameRateCaps.paceMax(Profile.of(titleId)); }
    static int[] paceCaps(String titleId) { return FrameRateCaps.paceCaps(Profile.of(titleId)); }

    static int displayMaxHz(android.view.Display d) {
        if (d == null) return 60;
        int hz = Math.round(d.getRefreshRate());
        android.view.Display.Mode current = d.getMode();
        for (android.view.Display.Mode m : d.getSupportedModes())
            if (current == null || m.getPhysicalWidth() == current.getPhysicalWidth() && m.getPhysicalHeight() == current.getPhysicalHeight()) hz = Math.max(hz, Math.round(m.getRefreshRate()));
        return hz >= 30 && hz <= 240 ? hz : 60;
    }
    static int displayMaxHz(Context c) {
        android.view.Display d = null;
        try { if (c instanceof android.app.Activity) d = ((android.app.Activity) c).getDisplay(); } catch (RuntimeException e) { d = null; }
        if (d == null) {
            android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            d = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
        }
        return displayMaxHz(d);
    }
    static int[] paceOffered(Context c, String titleId) { return FrameRateCaps.paceOffered(Profile.of(titleId), displayMaxHz(c)); }
    static String screenNote(Context c, String titleId) {
        if (!limited(titleId)) return null;
        int hz = displayMaxHz(c);
        return FrameRateCaps.hidesAbove(paceCaps(titleId), hz) ? "当前屏幕最高支持 " + FrameRateCaps.screenMax(hz) + " fps。" : null;
    }
    static String screenRunsNote(Context c, String titleId) {
        if (!limited(titleId)) return null;
        int v = paceCap(c, titleId), hz = displayMaxHz(c), run = FrameRateCaps.onScreen(v, hz);
        return run != v ? (v <= 0 ? 60 : v) + " fps 将在当前屏幕上按 " + FrameRateCaps.limitRate(v, hz) + " fps 运行。" : null;
    }
    static int[] offeredCaps(Context c, String titleId, int liveRates) {
        if (limited(titleId)) return paceOffered(c, titleId);
        int rates = liveRates >= 0 ? liveRates : ownRate(c, titleId) ? 0 : hostRates(c, titleId);
        return FrameRateCaps.targetCaps(Profile.of(titleId), rates);
    }
    static int[] offeredCaps(Context c, String titleId) { return offeredCaps(c, titleId, -1); }
    static int hostRates(Context c, String titleId) { return limited(titleId) ? -1 : of(c).getInt(gameKey("host_rates", titleId), -1); }
    static void hostRates(Context c, String titleId, int mask) { if (of(c).getInt(gameKey("host_rates", titleId), -1) != mask) of(c).edit().putInt(gameKey("host_rates", titleId), mask).commit(); }

    static boolean paced(String titleId) { Profile p = Profile.of(titleId); return p != null && p.decoupled; }
    static boolean decouple(Context c, String titleId) { return of(c).getBoolean(gameKey("decouple", titleId), true); }
    static void decouple(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("decouple", titleId), on).commit(); }
    static boolean steps(String titleId) { return FrameRateCaps.steps(Profile.of(titleId)); }
    static boolean fullVegetation(Context c, String titleId) { return of(c).getBoolean(gameKey("full_vegetation", titleId), Recommend.bool(rec(c, titleId, Recommend.VEGETATION), true)); }
    static void fullVegetation(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("full_vegetation", titleId), on).commit(); }
    static String sceneRes(Context c, String titleId) { return of(c).getString(gameKey("scene_res", titleId), ""); }
    static void sceneRes(Context c, String titleId, String name) {
        if (name == null || name.isEmpty()) of(c).edit().remove(gameKey("scene_res", titleId)).commit(); else of(c).edit().putString(gameKey("scene_res", titleId), name).commit();
    }
    static boolean gameOption(Context c, String titleId, String env) { return of(c).getBoolean(gameKey("opt_" + env, titleId), Recommend.bool(rec(c, titleId, Recommend.OPTION + env), false)); }
    static void gameOption(Context c, String titleId, String env, boolean on) { of(c).edit().putBoolean(gameKey("opt_" + env, titleId), on).commit(); }
    static void gameOptionGroup(Context c, String titleId, String group, String env) {
        Profile p = Profile.of(titleId);
        if (p == null) return;
        SharedPreferences.Editor e = of(c).edit();
        for (Profile.Option o : Profile.groupMembers(p.options, group)) e.putBoolean(gameKey("opt_" + o.env, titleId), o.env.equals(env));
        e.commit();
    }
    static boolean hold60(Context c, String titleId) { return of(c).getBoolean(gameKey("hold60", titleId), Recommend.bool(rec(c, titleId, Recommend.HOLD60), false)); }
    static void hold60(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("hold60", titleId), on).commit(); }
    static final String HOLD60_TEXT = "关闭：无法维持 60 fps 时按实机逻辑降至 30 fps。开启：始终保持 60 fps 模式且不插入锁帧等待，不会降至 30 fps，但帧率波动会更明显，低于 60 fps 时游戏速度会略微放慢。仅在 60 fps 上限下生效";
    static boolean limited(String titleId) { return FrameRateCaps.limited(Profile.of(titleId)); }
    static final String HEAT_TEXT = "设备温度较高，当前已暂锁 30 fps；降温 30 秒后将恢复原定帧率。";
    static int profileLimit(String titleId) { Profile p = Profile.of(titleId); return p == null ? 0 : p.fpsLimit; }
    static int paceOf(int v) { return v <= 0 || v >= 60 ? 0 : v >= 45 ? 45 : v >= 40 ? 40 : v >= 30 ? 30 : 20; }
    static String paceLabel(int v) { return v == FrameRateCaps.GAME_OWNED ? "游戏原生" : (v <= 0 ? 60 : v) + " fps" + (v > 60 ? "（实验性）" : ""); }
    static int paceCap(Context c, String titleId) {
        migrateFpsCap(c, titleId);
        int pl = profileLimit(titleId);
        Integer r = recCap(c, titleId);
        Profile p = Profile.of(titleId);
        boolean owned = FrameRateCaps.ownedBefore(p);
        int defaultCap = owned ? FrameRateCaps.defaultLimit(p) : of(c).getInt("fps_cap", -1);
        int v = FrameRateCaps.normalize(of(c).getInt(gameKey("fps_cap", titleId), r != null ? r : pl > 0 && !owned ? pl : defaultCap), paceMax(titleId));
        if (p != null && !p.fpsModes.isEmpty()) return p.fpsMode(v);
        return v > 0 && p != null && v < p.fpsLimitMin ? p.fpsLimitMin : v;
    }
    static Integer recCap(Context c, String titleId) { return Recommend.cap(rec(c, titleId, Recommend.FPS_CAP), limited(titleId)); }
    static final String[] GAME_SETTINGS = {"window", "render_pct", "gfx_quality", "fps_cap", "gpu_driver", "gpu_ts", "pause_return", "ndsr_choice2", "ndsr_sharp", "drs2", "ram_saver", "decouple", "hold60", "full_vegetation", "gsr2_clarity", "dlss_sharp", "dlss_mode", "scene_res", "res_preset", "aspect", "cheats", "console_mode", "res_scale"};
    static void resetGame(Context c, String titleId) {
        SharedPreferences.Editor e = of(c).edit();
        for (String k : GAME_SETTINGS) e.remove(gameKey(k, titleId));
        e.remove(gameKey("lp_mode", titleId));
        Profile p = Profile.of(titleId);
        if (p != null) {
            for (Profile.Option opt : p.options) e.remove(gameKey("opt_" + opt.env, titleId));
        }
        e.commit();
        TouchControls.resetGame(c, titleId);
    }

    static void rememberFacts(Context c, String driverChoice, String vulkan) {
        String k = Recommend.keep(vulkan);
        if (k.isEmpty()) return;
        String info = Readiness.facts(vulkan).getOrDefault("driver.info", "");
        SharedPreferences p = of(c);
        if (!k.equals(p.getString("vk_facts@" + driverChoice, "")) || !info.equals(p.getString("vk_info@" + driverChoice, "")))
            p.edit().putString("vk_facts@" + driverChoice, k).putString("vk_info@" + driverChoice, info).commit();
    }
    static void rememberGlFacts(Context c, String glFacts) {
        String k = Recommend.keep(glFacts);
        if (!k.isEmpty() && of(c).getString("vk_facts@" + Recommend.SYSTEM, "").isEmpty()) of(c).edit().putString("vk_facts@" + Recommend.SYSTEM, k).commit();
    }
    static java.util.Map<String, String> facts(Context c, String driverChoice) { return Readiness.facts(of(c).getString("vk_facts@" + driverChoice, "")); }
    static java.util.Map<String, String> driverFacts(Context c, String driverChoice) {
        java.util.Map<String, String> f = facts(c, driverChoice);
        String info = of(c).getString("vk_info@" + driverChoice, "");
        if (!info.isEmpty()) f.put("driver.info", info);
        return f;
    }

    private static String pinnedFor, pinnedDriver;
    static void pinDriver(Context c, String titleId) { pinnedDriver = recommendedDriver(c, titleId); pinnedFor = titleId; }

    static String recommendedDriver(Context c, String titleId) {
        if (titleId == null) return null;
        if (titleId.equals(pinnedFor)) return pinnedDriver;
        Profile p = Profile.of(titleId);
        if (p == null || p.recommend.isEmpty()) return null;
        java.util.Map<String, String> sys = facts(c, Recommend.SYSTEM);
        String want = Recommend.driver(Recommend.parse(p.recommend), sys);
        if (want == null) return null;
        java.util.Map<String, java.util.Map<String, String>> inst = new java.util.LinkedHashMap<>();
        for (GpuDriver.Info i : GpuDriver.installed(c)) inst.put(i.dir.getName(), facts(c, i.dir.getName()));
        return Recommend.resolveDriver(want, sys, inst, of(c).getString("gpu_driver", ""));
    }

    static String driverChoice(Context c, String titleId) {
        GpuDriver.Info i = GpuDriver.selected(c, titleId);
        return i == null ? Recommend.SYSTEM : i.dir.getName();
    }

    static java.util.Map<String, String> recommended(Context c, String titleId) {
        Profile p = titleId == null ? null : Profile.of(titleId);
        if (p == null || p.recommend.isEmpty()) return java.util.Collections.emptyMap();
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>(Recommend.values(Recommend.parse(p.recommend), facts(c, driverChoice(c, titleId))));
        String d = recommendedDriver(c, titleId);
        if (d != null) out.put(Recommend.DRIVER, d);
        return out;
    }
    static String rec(Context c, String titleId, String setting) { return recommended(c, titleId).get(setting); }

    static java.util.List<Recommend.State> recStates(Context c, String titleId) {
        java.util.List<Recommend.State> out = new java.util.ArrayList<>();
        Profile p = Profile.of(titleId);
        if (p == null) return out;
        java.util.Map<String, String> r = recommended(c, titleId);
        if (!ResPresets.presets(p).isEmpty()) out.add(state(Recommend.RES_PRESET, resolutionChoice(c, titleId), ownResolution(c, titleId), r));
        out.add(state(Recommend.DRIVER, driverChoice(c, titleId), GpuDriver.choice(c, titleId) != null, r));
        boolean dlss = dlssGame(titleId);
        out.add(state(Recommend.UPSCALER, dlss ? Recommend.DLSS_MODES[GameUpscaler.dlssMode(c, titleId)] : Recommend.UPSCALERS[GameUpscaler.mode(c, titleId)],
                      dlss ? GameUpscaler.ownDlssMode(c, titleId) : GameUpscaler.ownMode(c, titleId), r));
        if (steps(titleId)) out.add(state(Recommend.HOLD60, Recommend.onOff(hold60(c, titleId)), own(c, "hold60", titleId), r));
        boolean lim = limited(titleId);
        out.add(state(Recommend.FPS_CAP, Recommend.capName(lim ? paceCap(c, titleId) : fpsCap(c, titleId), lim), ownFpsCap(c, titleId), r));
        if (drsGame(titleId)) out.add(state(Recommend.DRS, Recommend.DRS_VALUES[drs(c, titleId)], ownDrs(c, titleId), r));
        if (p.vegetationDetail) out.add(state(Recommend.VEGETATION, Recommend.onOff(fullVegetation(c, titleId)), own(c, "full_vegetation", titleId), r));
        if (skipLayersGame(titleId)) out.add(state(Recommend.SKIP_LAYERS, Recommend.onOff(skipLayers(c, titleId)), own(c, "vk_skip_layers", titleId), r));
        out.add(state(Recommend.PSO_ASYNC, Recommend.onOff(psoAsync(c, titleId)), own(c, "vk_pso_async", titleId), r));
        for (Profile.Option o : p.options) {
            String k = Recommend.OPTION + o.env;
            out.add(new Recommend.State(k, o.label, Recommend.onOff(gameOption(c, titleId, o.env)), own(c, "opt_" + o.env, titleId), r.get(k)));
        }
        return out;
    }
    private static Recommend.State state(String setting, String value, boolean own, java.util.Map<String, String> r) {
        String v = setting.equals(Recommend.DRIVER) && Recommend.SYSTEM.equals(value) ? "system" : value, rv = r.get(setting);
        if (setting.equals(Recommend.DRIVER) && Recommend.SYSTEM.equals(rv)) rv = "system";
        return new Recommend.State(setting, Recommend.label(setting), v, own, rv);
    }
    private static boolean own(Context c, String key, String titleId) { return of(c).contains(gameKey(key, titleId)); }

    static void backToRecommended(Context c, String titleId) {
        SharedPreferences.Editor e = of(c).edit();
        for (Recommend.State s : recStates(c, titleId))
            if (s.recommended != null) for (String k : Recommend.prefKeys(s.setting, dlssGame(titleId))) e.remove(gameKey(k, titleId));
        e.commit();
    }

    static String recName(Context c, String titleId, String setting, String v) {
        if (setting.equals(Recommend.RES_PRESET)) { ResPresets.Preset p = ResPresets.of(ResPresets.presets(Profile.of(titleId)), v); return p == null ? v : p.label; }
        if (setting.equals(Recommend.DRIVER)) {
            if (v.equals("system")) return "系统驱动";
            for (GpuDriver.Info i : GpuDriver.installed(c)) if (i.dir.getName().equals(v)) return i.name;
        }
        if (v.equals("on") || v.equals("off")) return v.equals("on") ? "开启" : "关闭";
        if (setting.equals(Recommend.UPSCALER)) {
            boolean dl = dlssGame(titleId);
            int i = Recommend.index(dl ? Recommend.DLSS_MODES : Recommend.UPSCALERS, v);
            String n = i < 0 ? v : (dl ? DlssTune.MODE_NAMES : GameUpscaler.MODES)[i];
            return n.contains(" (") ? n.substring(0, n.indexOf(" (")) : n;
        }
        if (setting.equals(Recommend.DRS)) { int i = Recommend.index(Recommend.DRS_VALUES, v); return i < 0 ? v : DRS_NAMES[i]; }
        if (setting.equals(Recommend.FPS_CAP)) return v.equals("own") ? "游戏原生" : v + " fps";
        return v;
    }

    static String recCardName(Context c, String titleId, String setting, String v) {
        String n = recName(c, titleId, setting, v);
        if (v.equals("on") || v.equals("off")) {
            String what = setting.equals(Recommend.HOLD60) ? "锁定 60 帧" : setting.startsWith(Recommend.OPTION) ? optionLabel(titleId, setting) : Recommend.label(setting);
            return what + " " + n;
        }
        if (setting.equals(Recommend.FPS_CAP)) return n + " 上限";
        if (setting.equals(Recommend.DRS)) return "动态分辨率 " + n;
        return n;
    }
    private static String optionLabel(String titleId, String setting) {
        Profile p = Profile.of(titleId);
        if (p != null) for (Profile.Option o : p.options) if (setting.equals(Recommend.OPTION + o.env)) return o.label;
        return setting;
    }

    static boolean drsGame(String titleId) { Profile p = Profile.of(titleId); return p != null && p.drs; }
    static boolean presentOnly(String titleId) { Profile p = Profile.of(titleId); return p != null && p.presentOnly && !p.hasFpsVariant(); }
    static final String PRESENT_ONLY_NOTE = "实验性选项。改变帧率上限可能影响游戏速度或引发异常。";
    static boolean fpsVariant(String titleId) { Profile p = Profile.of(titleId); return p != null && p.hasFpsVariant(); }
    static final String FPS_VARIANT_NOTE = "60 fps 将使用修复过 60 帧速度的变体运行，将在下次启动时生效。";
    static final String FPS_VARIANT_MISSING = "当前构建未包含完整的 60 fps 变体，游戏已按原生帧率启动。请重新构建游戏以添加该变体。";
    static boolean dlssGame(String titleId) { Profile p = Profile.of(titleId); return p != null && p.dlss; }
    static final int[][] DRS = {{100, 100}, {80, 100}, {70, 100}, {60, 100}, {50, 100}, {40, 100}, {30, 100}};
    static final String[] DRS_NAMES = {"关闭", "80%", "70%", "60%", "50%", "40%", "30%"};
    static final int DRS_DEFAULT = 5;
    static int drs(Context c) { int v = of(c).getInt("drs2", DRS_DEFAULT); return v >= 0 && v < DRS.length ? v : DRS_DEFAULT; }
    static void drsDefault(Context c, int v) { of(c).edit().putInt("drs2", v).commit(); }
    static boolean ownDrs(Context c, String titleId) { return of(c).contains(gameKey("drs2", titleId)); }
    static int drs(Context c, String titleId) {
        int r = Recommend.index(Recommend.DRS_VALUES, rec(c, titleId, Recommend.DRS)), d = r >= 0 ? r : drs(c);
        int v = of(c).getInt(gameKey("drs2", titleId), d);
        return v >= 0 && v < DRS.length ? v : d;
    }
    static void drs(Context c, String titleId, Integer v) {
        if (v == null) of(c).edit().remove(gameKey("drs2", titleId)).commit(); else of(c).edit().putInt(gameKey("drs2", titleId), v).commit();
    }

    static String gameWindow(Context c, String titleId) { return of(c).getString(gameKey("window", titleId), defaultWindow(c, titleId)); }
    static String defaultWindow(Context c, String titleId) {
        if (of(c).contains("window")) return window(c);
        Profile p = Profile.of(titleId);
        return p != null && java.util.Arrays.asList(WINDOWS).contains(p.window) ? p.window : WINDOW_DEFAULT;
    }
    static void gameWindow(Context c, String titleId, String v) { put(c, gameKey("window", titleId), v); }
    static boolean ownWindow(Context c, String titleId) { return of(c).contains(gameKey("window", titleId)); }

    static String resPreset(Context c, String titleId) { return of(c).getString(gameKey("res_preset", titleId), ""); }
    static void resPreset(Context c, String titleId, String v) { put(c, gameKey("res_preset", titleId), v); }
    static String resolutionChoice(Context c, String titleId) {
        Profile p = Profile.of(titleId);
        java.util.List<ResPresets.Preset> ps = ResPresets.presets(p);
        if (ps.isEmpty()) return "";
        boolean legacy = ownWindow(c, titleId) || of(c).contains("window") || !sceneRes(c, titleId).isEmpty();
        String stored = ResPresets.mapStored(ps, p.presetFrom, resPreset(c, titleId)), r = rec(c, titleId, Recommend.RES_PRESET);
        if (stored.isEmpty() && !ownResolution(c, titleId) && ResPresets.of(ps, r) != null) stored = r;
        return ResPresets.current(ps, p, SceneRes.presets(p), stored, legacy, gameWindow(c, titleId), sceneRes(c, titleId));
    }
    static boolean testerRows(Context c) { return of(c).getBoolean("tester_rows", false); }
    static void testerRows(Context c, boolean on) { of(c).edit().putBoolean("tester_rows", on).commit(); }
    static boolean simpleRes(Context c, String titleId) { return !testerRows(c) && !ResPresets.presets(Profile.of(titleId)).isEmpty(); }
    static boolean ownResolution(Context c, String titleId) {
        return !resPreset(c, titleId).isEmpty() || ownWindow(c, titleId) || !sceneRes(c, titleId).isEmpty();
    }
    static String startWindow(Context c, String titleId) {
        return ResPresets.window(ResPresets.presets(Profile.of(titleId)), resolutionChoice(c, titleId), gameWindow(c, titleId));
    }
    static String startScene(Context c, String titleId) {
        java.util.List<ResPresets.Preset> ps = ResPresets.presets(Profile.of(titleId));
        return ps.isEmpty() ? sceneRes(c, titleId) : ResPresets.scene(ps, resolutionChoice(c, titleId), sceneRes(c, titleId));
    }

    static Profile.Render render(Context c, Profile p, String titleId) {
        return p.renderSetting(gameWindow(c, titleId), of(c).getInt(gameKey("render_pct", titleId), -1), of(c).getInt(gameKey("gfx_quality", titleId), -1));
    }
    static void render(Context c, String titleId, Profile.Render r) {
        of(c).edit().putString(gameKey("window", titleId), r.out).putInt(gameKey("render_pct", titleId), r.pct).putInt(gameKey("gfx_quality", titleId), r.quality ? 1 : 0).commit();
    }
    static boolean lowRam(Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return true;
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(m);
        return m.totalMem <= (12L << 30);
    }

    static final int[] FPS_CAPS = {0, 60, 30, 20, 15};
    static int capOf(int v) {
        if (v <= 0) return v;
        int best = 0;
        for (int k : FPS_CAPS) if (k > 0 && k <= v && k > best) best = k;
        return best;
    }
    static int fpsCap(Context c) { return capOf(of(c).getInt("fps_cap", 60)); }
    static void fpsCap(Context c, int v) { of(c).edit().putInt("fps_cap", v).commit(); }
    static int fpsCap(Context c, String titleId) {
        migrateFpsCap(c, titleId);
        Integer r = limited(titleId) ? null : recCap(c, titleId);
        int dflt = FrameRateCaps.targetDefault(Profile.of(titleId), of(c).contains("fps_cap") ? fpsCap(c) : null);
        int v = of(c).getInt(gameKey("fps_cap", titleId), r != null ? r : dflt);
        return limited(titleId) ? capOf(v) : FrameRateCaps.targetCap(v, offeredCaps(c, titleId));
    }
    static boolean chosenFpsCap(Context c, String titleId) { return ownFpsCap(c, titleId) || recCap(c, titleId) != null; }

    static boolean ownRate(Context c, String titleId) { return !limited(titleId) && !steps(titleId) && of(c).getBoolean(gameKey("own_rate", titleId), false); }
    static void ownRate(Context c, String titleId, boolean v) { if (ownRate(c, titleId) != v) of(c).edit().putBoolean(gameKey("own_rate", titleId), v).commit(); }
    static void fpsCap(Context c, String titleId, Integer v) {
        if (v == null) of(c).edit().remove(gameKey("fps_cap", titleId)).putString(gameKey(FPS_LIST, titleId), fpsList(titleId)).commit();
        else of(c).edit().putInt(gameKey("fps_cap", titleId), v).putString(gameKey(FPS_LIST, titleId), fpsList(titleId)).commit();
    }
    static boolean ownFpsCap(Context c, String titleId) { migrateFpsCap(c, titleId); return of(c).contains(gameKey("fps_cap", titleId)); }
    static final String FPS_LIST = "fps_cap_list";
    static String fpsList(String titleId) { return FrameRateCaps.list(Profile.of(titleId)); }
    static void migrateFpsCap(Context c, String titleId) {
        SharedPreferences sp = of(c);
        String key = gameKey("fps_cap", titleId), marker = gameKey(FPS_LIST, titleId);
        boolean saved = sp.contains(key);
        FrameRateCaps.Saved s = FrameRateCaps.migrateSaved(Profile.of(titleId), sp.getString(marker, null), saved ? sp.getInt(key, -1) : null);
        if (s == null) return;
        SharedPreferences.Editor e = sp.edit().putString(marker, s.marker);
        if (saved) { if (s.cap == null) e.remove(key); else e.putInt(key, s.cap); }
        e.commit();
    }

    static final int[] MOTION_PCT = {10, 20, 30, 40, 50, 60, 75, 100, 125, 150};
    static final String[] MOTION_NAMES = {"10%", "20%", "30%", "40%", "50%", "60%", "75%", "100%", "125%", "150%"};
    static final int MOTION_DEFAULT = 4;
    static boolean ownMotionSens(Context c, String titleId) { return of(c).contains(gameKey("motion_pct", titleId)); }
    static int motionSens(Context c, String titleId) {
        int pct = of(c).getInt(gameKey("motion_pct", titleId), MOTION_PCT[MOTION_DEFAULT]);
        int best = MOTION_DEFAULT;
        for (int i = 0; i < MOTION_PCT.length; i++) if (Math.abs(MOTION_PCT[i] - pct) < Math.abs(MOTION_PCT[best] - pct)) best = i;
        return best;
    }
    static float motionFactor(Context c, String titleId) { return MOTION_PCT[motionSens(c, titleId)] / 100f; }
    static void motionSens(Context c, String titleId, Integer v) {
        if (v == null) of(c).edit().remove(gameKey("motion_pct", titleId)).commit(); else of(c).edit().putInt(gameKey("motion_pct", titleId), MOTION_PCT[v]).commit();
    }
    static boolean pauseOnReturn(Context c, String titleId) { return of(c).getBoolean(gameKey("pause_return", titleId), true); }
    static void pauseOnReturn(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("pause_return", titleId), on).commit(); }

    static boolean skipLayersGame(String titleId) { Profile p = Profile.of(titleId); return p != null && !p.skipLayers.isEmpty(); }
    static String skipLayersKeys(String titleId) { Profile p = Profile.of(titleId); return p == null ? "" : p.skipLayers; }
    static boolean skipLayers(Context c, String titleId) { return of(c).getBoolean(gameKey("vk_skip_layers", titleId), Recommend.bool(rec(c, titleId, Recommend.SKIP_LAYERS), false)); }
    static void skipLayers(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("vk_skip_layers", titleId), on).commit(); }

    static boolean cheatsGame(String titleId) { return true; }   // PEANUTS: 所有游戏均支持金手指（dev.peanuts.mods，Mods & Cheats）
    static boolean cheats(Context c, String titleId) { return CheatsBridge.wanted(c, titleId, of(c).getBoolean(gameKey("cheats", titleId), false)); }
    static void cheats(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("cheats", titleId), on).commit(); }
    static java.util.Set<String> cheatsOn(Context c, String titleId) { return Cheats.decodeOn(of(c).getString(gameKey("cheats_on", titleId), "")); }
    static void cheatsOn(Context c, String titleId, java.util.Set<String> on) { of(c).edit().putString(gameKey("cheats_on", titleId), Cheats.encodeOn(on)).commit(); }
    static void cheatOn(Context c, String titleId, String key, boolean on) {
        java.util.Set<String> s = cheatsOn(c, titleId);
        if (on) s.add(key); else s.remove(key);
        cheatsOn(c, titleId, s);
    }

    static boolean instancedDraws(Context c, String titleId) { return of(c).getBoolean(gameKey("vk_instance", titleId), false); }
    static void instancedDraws(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("vk_instance", titleId), on).commit(); }
    static boolean psoAsync(Context c, String titleId) { return of(c).getBoolean(gameKey("vk_pso_async", titleId), Recommend.bool(rec(c, titleId, Recommend.PSO_ASYNC), true)); }
    static void psoAsync(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("vk_pso_async", titleId), on).commit(); }
    static boolean ramSaver(Context c, String titleId) { return of(c).getBoolean(gameKey("ram_saver", titleId), false); }
    static void ramSaver(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("ram_saver", titleId), on).commit(); }
    static boolean classicPasses(Context c, String titleId) { return of(c).getBoolean(gameKey("vk_classic_rp", titleId), false); }
    static void classicPasses(Context c, String titleId, boolean on) { of(c).edit().putBoolean(gameKey("vk_classic_rp", titleId), on).commit(); }

    static String gpuTs(Context c, String titleId) { return of(c).getString(gameKey("gpu_ts", titleId), null); }
    static void gpuTs(Context c, String titleId, String mode) { put(c, gameKey("gpu_ts", titleId), mode); }

    static boolean adbControl(Context c) { return AdbControl.allowed(BuildConfig.NX_PLAY || BuildConfig.NX_RELEASE, of(c).getBoolean("adb_control", false)); }
    static void adbControl(Context c, boolean on) { of(c).edit().putBoolean("adb_control", on).commit(); }

    static boolean keepScreenPreparing(Context c) { return of(c).getBoolean("keep_screen_preparing", true); }
    static void keepScreenPreparing(Context c, boolean on) { of(c).edit().putBoolean("keep_screen_preparing", on).commit(); }

    static String gameLang(Context c, String titleId) { return of(c).getString(gameKey("lang", titleId), null); }
    static void gameLang(Context c, String titleId, String code) { put(c, gameKey("lang", titleId), code); }

    static String gameEnv(Context c, String titleId) { return of(c).getString(gameKey("env", titleId), ""); }
    static void gameEnv(Context c, String titleId, String text) { put(c, gameKey("env", titleId), text == null || text.trim().isEmpty() ? null : text.trim()); }

    private static void put(Context c, String key, String v) {
        if (v == null) of(c).edit().remove(key).commit();
        else of(c).edit().putString(key, v).commit();
    }

    static String timeOverride(Context c) { return of(c).getString("time_override", ""); }
    static void timeOverride(Context c, String v) { put(c, "time_override", v == null || v.isEmpty() ? null : v); }

    static String folder(Context c, String key) { return of(c).getString("folder_" + key, null); }
    static void folder(Context c, String key, String path) { of(c).edit().putString("folder_" + key, path).commit(); }

    static java.io.File oldSaveDefault(java.io.File game, String id) {
        return new java.io.File(game.getAbsoluteFile().getParentFile(), (BuildConfig.NX_PLAY ? "saves/" : "saves-test/") + id);
    }

    static String migratedFrom(Context c, String titleId) { return of(c).getString(gameKey("save_migrated", titleId), null); }
    static void migratedFrom(Context c, String titleId, String path) { put(c, gameKey("save_migrated", titleId), path); }

    static java.io.File backupsDir(java.io.File game, String id) {
        return new java.io.File(game.getAbsoluteFile().getParentFile(), "save-backups/" + id);
    }

    static String buildTag(Context ctx) { return Signer.tag(buildTag(), BuildConfig.NX_PLAY, signers(ctx)); }

    private static String[] signers;

    static synchronized String[] signers(Context ctx) {
        if (signers != null) return signers;
        try {
            android.content.pm.SigningInfo si = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo;
            android.content.pm.Signature[] sig = si == null ? new android.content.pm.Signature[0] : si.getApkContentsSigners();
            String[] h = new String[sig.length];
            for (int i = 0; i < sig.length; i++) h[i] = Signer.sha256(sig[i].toByteArray());
            signers = h;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            signers = new String[0];
        }
        return signers;
    }

    static String signerId(Context ctx) { return Signer.shortId(signers(ctx)); }

    static String buildId() {
        if (!BuildConfig.NX_PEANUTS_ID.isEmpty()) return BuildConfig.NX_PEANUTS_ID;
        return Signer.buildId(BuildConfig.NX_PLAY, BuildConfig.VERSION_NAME, BuildConfig.NX_COMMIT, BuildConfig.NX_DIRTY, BuildConfig.NX_BRANCH);
    }

    private static String buildTag() {
        if (!BuildConfig.NX_PEANUTS_ID.isEmpty()) {   // PEANUTS: 中文构建标签 (0.1.24): "星战花生 <version>[-dev]", as Signer.buildTag's own tag
            String id = BuildConfig.NX_PEANUTS_ID;
            return "星战花生 " + (id.startsWith("peanuts-native-") ? id.substring("peanuts-native-".length()) : id);
        }
        return Signer.buildTag(BuildConfig.NX_PLAY, buildId());
    }

    static String aspect(Context c, String titleId) { return of(c).getString(gameKey("aspect", titleId), null); }
    static void aspect(Context c, String titleId, String label) { put(c, gameKey("aspect", titleId), label); }
}
