package dev.nxnative.android;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 单个游戏的专属设置页（性能、游戏、存档、存储）。
 */
final class GameSettings {
    private GameSettings() {}

    static final String PERFORMANCE = "performance", GAME = "game", SAVES = "saves", STORAGE = "storage";

    private static String tab = PERFORMANCE;
    private static String shown = "picture";
    private static boolean advancedOpen;
    private static boolean custom;
    private static String customFor;

    static void open(MainActivity a, Game g) {
        tab = Profile.missing(g.titleId, g.name) == null ? PERFORMANCE : SAVES;
        a.gameSettings(g);
    }

    static void openOn(MainActivity a, Game g, String t) { tab = t; GamePagePort.at(t); a.gameSettings(g); }   // PEANUTS

    private static final java.util.Map<String, Boolean> UPDATE = new java.util.concurrent.ConcurrentHashMap<>();   // pack folder: the last answer of the check below
    private static final dev.peanuts.ui.OffMain UPDATE_CHECK = new dev.peanuts.ui.OffMain(
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "peanuts-shader-update")), new android.os.Handler(android.os.Looper.getMainLooper())::post);

    /**
     * An optional shader update (Pack.shaderUpdateAvailable): this app version makes its games' shaders in a newer way; the game plays with the ones it has until the player
     * updates them. Shown on every tab of the game's page, under the tabs, with the button and no time promised (a game's whole shader set is made again on the phone).
     * Whether to offer it reads the header of every older library of the pack (ShaderLibs.playable): on an SD card a build was writing to, that held the main thread
     * past Android's 5 s (an ANR on 0.1.10). The page shows the answer last read for the pack and asks again off the main thread (OffMain); an answer that changed
     * builds the page once more, while it still shows the game
     */
    private static void shaderUpdateCard(MainActivity a, LinearLayout content, Game g) {
        if (Profile.of(g.titleId) == null) return;
        String key = g.packDir, id = g.titleId;
        File game = new File(g.gameDir), pack = new File(g.packDir);
        Boolean shown = UPDATE.get(key);
        // shortcut: a check of another game still running starts none for this one (OffMain); its card comes with the page's next build, upgrade to a queue if that shows
        UPDATE_CHECK.run(() -> game.exists() && Pack.shaderUpdateAvailable(pack, id), () -> !a.isFinishing(), now -> {
            Boolean was = UPDATE.put(key, now);
            if (now != (was != null && was)) a.gameSettingsAgainFor(id);
        }, e -> android.util.Log.w("GameSettings", "shader update check: " + e));   // no card: the game plays as it is
        if (shown == null || !shown) return;
        LinearLayout card = Ui.add(content, Ui.card(a), 12);
        card.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
        card.addView(Ui.text(a, "有可用的着色器更新", 15, R.color.bn_text, 700));
        TextView t = Ui.add(card, Ui.small(a, "可选：当前状态下游戏仍可正常运行。本版本 " + a.getString(R.string.app_name) + " 使用新版编译器构建着色器。"
                + "更新会重新编译本游戏的全部着色器，大型游戏耗时可能较长，建议连接充电器后进行。"), 6);
        t.setTextSize(13);
        Ui.add(card, Ui.action(a, 0, "更新着色器", Ui.Kind.PRIMARY, v -> a.updateShaders(g)), 10);
    }

    static boolean stepTab(Game g, int delta) {
        if (dev.peanuts.mods.CheatsPage.stepTab(g.titleId, delta)) return true;   // PEANUTS
        { Boolean s = GamePagePort.step(g, delta); if (s != null) return s; }   // PEANUTS
        String[] keys = Profile.missing(g.titleId, g.name) == null ? new String[] {PERFORMANCE, GAME, SAVES, STORAGE} : new String[] {SAVES, STORAGE};
        int cur = Math.max(0, Arrays.asList(keys).indexOf(tab));
        int next = PadPanel.tab(cur, delta, keys.length);
        if (next == cur) return false;
        tab = keys[next];
        return true;
    }

    private static final class Section {
        final String key, emoji, label;
        final LinearLayout rows;
        final List<String> titles = new ArrayList<>();
        String info;

        Section(MainActivity a, String key, String emoji, String label) { this.key = key; this.emoji = emoji; this.label = label; rows = Ui.listCard(a); }

        boolean empty() { return rows.getChildCount() == 0; }

        Ui.Setting add(Ui.Setting s) { rows.addView(s.view); titles.add(s.title.getText().toString()); return s; }
    }

    static void build(MainActivity a, LinearLayout content, Game g, Runnable again, Runnable close) {
        if (GamePagePort.build(a, content, g, again, close)) return;   // PEANUTS
        if (dev.peanuts.mods.CheatsPage.build(a, content, g.titleId, g.name, g.gameDir, g.packDir, again, close)) return;   // PEANUTS
        String id = g.titleId;
        if (!id.equals(customFor)) { customFor = id; custom = false; }
        boolean wide = a.getResources().getConfiguration().screenWidthDp >= 600 && !GamePagePort.harvesting();   // PEANUTS
        String missing = Profile.missing(id, g.name);
        content.addView(header(a, g, missing == null, wide, close));
        String[] keys = missing == null ? new String[] {PERFORMANCE, GAME, SAVES, STORAGE} : new String[] {SAVES, STORAGE};
        String[] labels = missing == null ? new String[] {"性能", "游戏", "存档", "存储"} : new String[] {"存档", "存储"};
        int t = Math.max(0, Arrays.asList(keys).indexOf(tab));
        tab = keys[t];
        Ui.add(content, Ui.tabs(a, labels, t, k -> { tab = keys[k]; a.gameSettingsTop(); }), 4);
        if (missing != null) Ui.add(content, Ui.small(a, missing), 12);
        if (Edition.offered(g)) {
            LinearLayout ed = Ui.add(content, Ui.listCard(a), 12);
            boolean on = Edition.on(a, id);
            Ui.Setting s = new Ui.Setting(a, "🎮", "Switch 2 版", null)
                    .value(on ? "将启动 Switch 2 版（独立数据包），与原 Switch 版共享同一份存档。" : "当前启动原 Switch 版。开启后将启动 Switch 2 版，两者共用存档。")
                    .toggle(a, on, (b, x) -> { Edition.set(a, id, x); again.run(); });
            ed.addView(s.view);
        }
        shaderUpdateCard(a, content, g);
        if (!tab.equals(PERFORMANCE) && !tab.equals(GAME)) { a.gameTab(content, g, tab.equals(SAVES)); return; }
        boolean perf = tab.equals(PERFORMANCE);
        if (perf) Ui.add(content, Ui.statusChip(a, chipText(a, id)), 12, Ui.wrap());
        TextView hint = Ui.add(content, Ui.small(a, "以下配置仅对当前游戏生效。“默认”会跟随“设置”中的全局默认值。"), 6);
        hint.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0);

        java.util.Map<String, Ui.Setting> recRows = new java.util.HashMap<>();
        Runnable[] refresh = {() -> {}};
        List<Recommend.State> states = Prefs.recStates(a, id);
        String recLine = Recommend.line(states, (s, v) -> Prefs.recCardName(a, id, s, v));
        if (recLine != null) {
            LinearLayout card = Ui.add(perf ? content : new LinearLayout(a), Ui.card(a), 12);
            card.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
            card.addView(Ui.text(a, "为本机推荐", 15, R.color.bn_text, 700));
            Ui.Segmented[] seg = new Ui.Segmented[1];
            seg[0] = Ui.add(card, new Ui.Segmented(a, new String[] {"推荐", "自定义"}, 0, k -> {
                if (k == 1) { custom = true; refresh[0].run(); return; }
                if (Recommend.changedCount(Prefs.recStates(a, id)) == 0) { custom = false; refresh[0].run(); return; }
                new PadFocus.Builder(a).setTitle("应用推荐配置 · " + g.name)
                        .setMessage("将为本机有推荐值的设置项恢复推荐预设，你所调整的其他设置项保持不变。")
                        .setPositiveButton("应用推荐配置", (x, w) -> { Prefs.backToRecommended(a, id); custom = false; again.run(); })
                        .setNegativeButton("取消", (x, w) -> seg[0].select(1)).setOnCancelListener(x -> seg[0].select(1)).show();
            }), 10);
            TextView values = Ui.add(card, Ui.body(a, recLine), 8);
            values.setTextSize(14);
            TextView changed = Ui.add(card, Ui.small(a, ""), 2);
            refresh[0] = () -> {
                List<Recommend.State> now = Prefs.recStates(a, id);
                for (Recommend.State st : now) { Ui.Setting r = recRows.get(st.setting); if (r != null) decorate(a, id, r, st); }
                int n = Recommend.changedCount(now);
                String l = Recommend.line(now, (s, v) -> Prefs.recCardName(a, id, s, v)), c = Recommend.changedLine(n);
                if (n > 0) custom = false;
                seg[0].select(n > 0 || custom ? 1 : 0);
                if (l != null) values.setText(l);
                changed.setText(c != null ? c + " 点击“推荐”可一键恢复。" : custom ? "自定义模式已启用：请自行调整下方任意设置。" : "");
                changed.setVisibility(changed.length() == 0 ? View.GONE : View.VISIBLE);
            };
        }

        Section picture = new Section(a, "picture", "🖼️", "画面"), speed = new Section(a, "speed", "⏱️", "速度"),
                options = new Section(a, "options", "🌿", "游戏选项"), controls = new Section(a, "controls", "🕹️", "控制"),
                advanced = new Section(a, "advanced", "🧪", "高级");
        picture.info = "游戏运行中可通过游戏内面板实时修改超分缩放和窗口显示；其余项将于下次启动时生效。";
        speed.info = "游戏运行中可通过游戏内面板实时修改帧率上限、锁定 60 帧和全速运行。";
        Profile prof = Profile.of(id);
        if (prof == null || prof.options.stream().noneMatch(o -> o.live)) options.info = "以上选项将在下次启动游戏时生效。";
        advanced.info = "仅供测试和问题排查使用。";

        // ---- 画面 ----
        List<ResPresets.Preset> rps = ResPresets.presets(prof);
        boolean simple = Prefs.simpleRes(a, id);
        if (!rps.isEmpty()) {
            String rc = Prefs.resolutionChoice(a, id);
            picture.add(track(recRows, Recommend.RES_PRESET, prepared(new Ui.Setting(a, "🖼️", "分辨率", v -> presets(a, g, again)), presetValue(a, g, rps, rc, simple)).note(ResPresets.NOTE).chevron(a)));
            if (ResPresets.ADVANCED.equals(rc) && !simple) {
                if (prof.hasResolution()) picture.add(new Ui.Setting(a, "🪟", "窗口", v -> resolution(a, g, again)).value(windowLabel(a, id)).chevron(a).sub());
                if (!SceneRes.presets(prof).isEmpty())
                    picture.add(prepared(new Ui.Setting(a, "🎬", "3D 场景", v -> scene(a, g, again)), sceneValue(a, g, SceneRes.presets(prof))).chevron(a).sub());
            }
        } else {
            if (prof != null && prof.hasResolution())
                picture.add(new Ui.Setting(a, "🖼️", "分辨率", v -> resolution(a, g, again)).value(windowLabel(a, id)).chevron(a));
            if (!SceneRes.presets(prof).isEmpty())
                picture.add(prepared(new Ui.Setting(a, "🎬", "3D 场景", v -> scene(a, g, again)), sceneValue(a, g, SceneRes.presets(prof))).chevron(a));
        }
        { Ui.Setting cm = ScreenMode.row(a, g, again); if (cm != null) picture.add(cm); }
        { Ui.Setting rs = ResScale.row(a, g, again); if (rs != null) picture.add(rs); }
        if (prof != null && prof.renderCfg()) renderRows(a, g, prof, picture, again);
        if (simple) {
        } else if (Prefs.dlssGame(id)) {
            int dm = GameUpscaler.dlssMode(a, id);
            picture.add(track(recRows, Recommend.UPSCALER, new Ui.Setting(a, "🔍", "超分缩放", v -> dlssMode(a, g, again)).value(shortName(DlssTune.MODE_NAMES[dm])).chevron(a)));
            if (DlssTune.showsClarity(dm))
                picture.add(new Ui.Setting(a, "🌀", "动态清晰度", v -> clarity(a, g, again)).value(dflt(GameUpscaler.ownClarity(a, id), DlssTune.clarityName(GameUpscaler.clarity(a, id)))).chevron(a).sub());
            if (DlssTune.showsSharp(dm))
                picture.add(new Ui.Setting(a, "✨", DlssTune.sharpTitle(dm), v -> dlssSharp(a, g, again)).value(dflt(GameUpscaler.ownDlssSharp(a, id), DlssTune.sharpName(GameUpscaler.dlssSharp(a, id)))).chevron(a).sub());
        } else {
            picture.add(track(recRows, Recommend.UPSCALER, new Ui.Setting(a, "🔍", "超分缩放", v -> upscaler(a, g, again)).value(shortName(GameUpscaler.MODES[GameUpscaler.mode(a, id)])).chevron(a)));
            if (GameUpscaler.mode(a, id) == GameUpscaler.MODE_FSR)
                picture.add(new Ui.Setting(a, "✨", "FSR 锐度", v -> sharpness(a, g, again)).value(dflt(GameUpscaler.ownSharp(a, id), GameUpscaler.sharpName(a, id))).chevron(a).sub());
        }
        picture.add(new Ui.Setting(a, "📺", "显示方式", v -> display(a, g, again)).value(displayLabel(a, id)).chevron(a));
        picture.add(new Ui.Setting(a, "📼", "CRT 滤镜", v -> crt(a, g, again)).value(CrtFilter.label(CrtFilter.mode(a, id))).chevron(a));
        if (!aspects(prof).isEmpty())
            picture.add(new Ui.Setting(a, "🔳", "画面比例", v -> aspect(a, g, again)).value(aspectLabel(a, id)).chevron(a));

        // ---- 速度 ----
        Ui.Setting cap = speed.add(track(recRows, Recommend.FPS_CAP, new Ui.Setting(a, "⏱️", "帧率上限", v -> cap(a, g, again)).value(capLabel(a, id)).chevron(a)));
        if (Prefs.limited(id) && Prefs.presentOnly(id)) { cap.badge("实验性"); speed.info += " " + Prefs.PRESENT_ONLY_NOTE; }
        if (Prefs.limited(id) && Prefs.fpsVariant(id)) speed.info += " " + Prefs.FPS_VARIANT_NOTE;
        if (Prefs.steps(id)) {
            Ui.Setting hold = new Ui.Setting(a, "🎯", "锁定 60 帧", null).toggle(a, Prefs.hold60(a, id), (b, on) -> { Prefs.hold60(a, id, on); refresh[0].run(); });
            hold.says("不主动降至 30 fps；低于 60 fps 时帧间隔会较不均匀", "无法稳住 60 fps 时降至 30 fps");
            speed.add(track(recRows, Recommend.HOLD60, hold));
        }
        if (Prefs.paced(id)) {
            Ui.Setting full = new Ui.Setting(a, "🏃", "全速运行", null).toggle(a, Prefs.decouple(a, id), (b, on) -> Prefs.decouple(a, id, on));
            full.says("掉帧时保持正常游戏速度", "随帧率下降同步放慢速度");
            speed.add(full);
        }
        if (Prefs.drsGame(id) && !simple)
            speed.add(track(recRows, Recommend.DRS, new Ui.Setting(a, "📏", "动态分辨率", v -> drs(a, g, again)).value(drsValue(Prefs.drs(a, id))).chevron(a)));
        speed.add(new Ui.Setting(a, "✨", "帧生成", v -> a.frameGen()).value(Lsfg.summary(a)).note("全局设置：开关与 Lossless.dll 对全部游戏生效").chevron(a));   // PEANUTS
        speed.add(track(recRows, Recommend.DRIVER, new Ui.Setting(a, "🎮", "GPU 驱动", v -> dev.peanuts.ui.DriverActivity.openForGame(a, g.titleId, g.name)).value(driverShort(a, id)).chevron(a)));

        // ---- 游戏选项 ----
        if (prof != null && prof.vegetationDetail) {
            Ui.Setting vegetation = new Ui.Setting(a, "🌿", "完整植被", null)
                    .toggle(a, Prefs.fullVegetation(a, id), (button, on) -> { Prefs.fullVegetation(a, id, on); refresh[0].run(); });
            vegetation.says("完整渲染草木与植被", "减少草木与植被以减轻 GPU 压力");
            options.add(track(recRows, Recommend.VEGETATION, vegetation));
        }
        if (Prefs.skipLayersGame(id)) {
            Ui.Setting hid = new Ui.Setting(a, "🚀", "关闭隐藏图层", null).toggle(a, Prefs.skipLayers(a, id), (b, on) -> { Prefs.skipLayers(a, id, on); refresh[0].run(); });
            hid.badge("实验性").says("跳过后续会被覆盖的隐藏图层", "绘制所有图层");
            options.add(track(recRows, Recommend.SKIP_LAYERS, hid));
        }
        if (prof != null && !prof.options.isEmpty()) {
            File packDir = g.packDir != null ? new File(g.packDir) : null;
            java.util.Map<String, Ui.Setting> rowSettings = new java.util.LinkedHashMap<>();
            boolean[] updating = new boolean[1];

            Runnable updateRows = () -> {
                updating[0] = true;
                try {
                    for (Profile.Option opt : prof.options) {
                        Ui.Setting s = rowSettings.get(opt.env);
                        if (s == null) continue;
                        Profile.Option source = Profile.findImpliedBy(prof.options, opt, env -> Prefs.gameOption(a, id, env));
                        boolean supported = opt.isSupported(packDir);
                        s.value(opt.description);
                        s.status(!supported ? "需要重新准备：需修改游戏代码（存储 › 重新准备）" : source != null ? "已由 " + source.label + " 自动开启" : null);
                        if (source != null) {
                            s.toggle.setChecked(true);
                            s.toggle.setEnabled(false);
                            s.view.setAlpha(0.6f);
                        } else {
                            s.toggle.setChecked(Prefs.gameOption(a, id, opt.env));
                            s.toggle.setEnabled(true);
                            s.view.setAlpha(1.0f);
                        }
                    }
                } finally {
                    updating[0] = false;
                }
            };

            java.util.Set<String> groupsShown = new java.util.HashSet<>();
            for (Profile.Option opt : prof.options) {
                if (!opt.group.isEmpty()) {
                    Profile.OptionGroup grp = null;
                    for (Profile.OptionGroup x : prof.optionGroups) if (x.name.equals(opt.group)) grp = x;
                    if (grp != null && groupsShown.add(grp.name)) options.add(optionGroupRow(a, g, prof, grp, packDir, again));
                    continue;
                }
                Ui.Setting setting = new Ui.Setting(a, optionIcon(opt.env), opt.label, null)
                        .toggle(a, Prefs.gameOption(a, id, opt.env), (button, checked) -> {
                            if (updating[0]) return;
                            Prefs.gameOption(a, id, opt.env, checked);
                            updateRows.run();
                            refresh[0].run();
                        });
                rowSettings.put(opt.env, setting);
                options.add(track(recRows, Recommend.OPTION + opt.env, setting));
            }
            updateRows.run();
        }

        if (LinkPlay.has(id))
            options.add(new Ui.Setting(a, "🔗", "联机游玩", v -> LinkPlay.dialog(a, g, again)).value(LinkPlay.label(a, id)).chevron(a));
        options.add(new Ui.Setting(a, "🌐", "游戏语言", v -> language(a, g, again)).value(GameLanguage.label(Prefs.gameLang(a, id), phoneTag())).chevron(a));
        if (prof != null && prof.timeOfDay)
            options.add(new Ui.Setting(a, "🕒", "主机时间", v -> TimeOfDay.dialog(a, again)).value(TimeOfDay.label(a)).chevron(a));
        if (dev.peanuts.amiibo.AmiiboSwitch.offered(a, id)) options.add(new Ui.Setting(a, "🏷️", "amiibo", null).toggle(a, dev.peanuts.amiibo.AmiiboSwitch.on(a, id), (b, on) -> dev.peanuts.amiibo.AmiiboSwitch.game(a, id, on)).says(dev.peanuts.amiibo.AmiiboSwitch.ON, dev.peanuts.amiibo.AmiiboSwitch.OFF));   // PEANUTS: amiibo

        // ---- Controls ----
        controls.add(new Ui.Setting(a, "📳", "震动", null).toggle(a, Prefs.rumble(a, id), (b, on) -> Prefs.rumble(a, id, on)).says("触发手柄震动，未接手柄时由手机马达震动", "关闭震动"));
        controls.add(new Ui.Setting(a, "🕹️", "按键映射", v -> PadMapUi.forGame(a, g, again)).value(PadMapUi.label(a, id)).chevron(a));
        controls.add(new Ui.Setting(a, "🎮", "屏幕虚拟按键", v -> TouchControls.gameDialog(a, g, again)).value(TouchControls.gameLabel(a, id)).chevron(a));
        controls.add(new Ui.Setting(a, "🎯", "体感灵敏度", v -> motionSens(a, g, again)).value(Prefs.MOTION_NAMES[Prefs.motionSens(a, id)]).note("手机陀螺仪转向时的放大倍率；下次启动生效").chevron(a));

        // ---- 高级 ----
        advanced.add(new Ui.Setting(a, "⏲️", "GPU 计时", v -> gpuTiming(a, g, again)).value(gpuTsLabel(a, id)).note("GPU 时间戳的采样方式：分段计时有助于游戏动态分辨率感知真实负载").chevron(a));
        advanced.add(new Ui.Setting(a, "🧩", "实例化绘制", null).toggle(a, Prefs.instancedDraws(a, id), (b, on) -> Prefs.instancedDraws(a, id, on))
                .says("将重复网格合并为单次实例化绘制", "逐个独立绘制网格"));
        advanced.add(new Ui.Setting(a, "🧱", "经典渲染通道", null).toggle(a, Prefs.classicPasses(a, id), (b, on) -> Prefs.classicPasses(a, id, on))
                .says("在高通驱动下减少每通道 CPU 开销", "使用动态渲染（Dynamic Rendering）"));
        Ui.Setting pso = new Ui.Setting(a, "🧵", "后台管线编译", null).toggle(a, Prefs.psoAsync(a, id), (b, on) -> { Prefs.psoAsync(a, id, on); refresh[0].run(); })
                .says("后台异步编译：可能短暂延后出现，但显著减少卡顿", "绘制时实时编译：冷缓存下可能明显卡顿");
        advanced.add(track(recRows, Recommend.PSO_ASYNC, pso));
        advanced.add(new Ui.Setting(a, "💾", "内存节省模式", null).toggle(a, Prefs.ramSaver(a, id), (b, on) -> Prefs.ramSaver(a, id, on))
                .says("将纹理数据映射至磁盘文件：需数 GB 可用存储空间", "将纹理数据压缩保存在运行内存中"));
        advanced.add(new Ui.Setting(a, "⚡", "使用大核", null).toggle(a, Prefs.pinThreads(a, id), (b, on) -> Prefs.pinThreads(a, id, on))
                .says("尽量将高负载线程避开小核心", "由 Android 系统自行调度线程核心"));
        advanced.add(new Ui.Setting(a, "⏸️", "切回时暂停", null).toggle(a, Prefs.pauseOnReturn(a, id), (b, on) -> Prefs.pauseOnReturn(a, id, on))
                .says("从后台返回时暂停等待点击继续", "从后台返回时立即继续运行"));
        Ui.Setting advRow = new Ui.Setting(a, "🛠️", "高级开关", null).chevron(a);
        advRow.view.setOnClickListener(v -> AdvancedPage.show(a, id, g.name, again));
        advRow.value(AdvancedSettings.count(a, id) == 0 ? "搜索所有开关，每项默认均为自动" : AdvancedSettings.count(a, id) + " 项已设置");
        advanced.add(advRow);
        String env = Prefs.gameEnv(a, id);
        int envLines = env.isEmpty() ? 0 : env.split("\n").length;
        advanced.add(new Ui.Setting(a, "📝", "额外环境变量", v -> env(a, g, again))
                .value(envLines == 0 ? "无" : envLines + " 行：" + env.replace('\n', ' ')).chevron(a));

        options.rows.addView(dev.peanuts.mods.CheatsPage.entry(a, id, g.name, g.gameDir, g.packDir, again));   // PEANUTS
        options.rows.addView(dev.peanuts.settings.CompanionSection.view(a, id, dev.peanuts.settings.CompanionSection.root(g.packDir)));   // PEANUTS
        Section[] all = GamePagePort.harvesting() ? new Section[] {picture, speed, options, controls, advanced} : perf ? new Section[] {picture, speed, advanced} : new Section[] {options, controls};   // PEANUTS
        View reset = recLine != null ? null : Ui.button(a, "恢复默认", Ui.Kind.SOFT, v -> new PadFocus.Builder(a).setTitle("恢复默认 · " + g.name)
                .setMessage("该游戏将重新沿用全局设置（额外环境变量行会保留）。")
                .setPositiveButton("恢复", (x, w) -> { Prefs.resetGame(a, id); again.run(); }).setNegativeButton("取消", null).show());
        if (wide) rail(a, content, all, reset, again);
        else column(a, content, all, reset);
        refresh[0].run();
    }

    private static LinearLayout header(MainActivity a, Game g, boolean play, boolean wide, Runnable close) {
        LinearLayout out = new LinearLayout(a);
        out.setOrientation(LinearLayout.VERTICAL);
        LinearLayout h = Ui.row(a);
        h.setMinimumHeight(Ui.dp(a, 56));
        h.addView(Ui.back(a, v -> close.run()));
        TextView t = Ui.text(a, g.name, g.name.length() > 30 ? 19 : 22, R.color.bn_text, 800);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setAccessibilityHeading(true);
        if (wide) {
            t.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 8), 0);
            h.addView(t, Ui.weight());
        } else h.addView(Ui.spacer(a));
        if (play) {
            android.widget.Button b = Ui.button(a, "开始游玩", Ui.Kind.PRIMARY, dev.peanuts.ui.Feel.launch(v -> a.launch(g)));   // PEANUTS
            b.setCompoundDrawablesRelativeWithIntrinsicBounds(Ui.icon(a, R.drawable.ic_play, R.color.bn_on_banana), null, null, null);
            b.setCompoundDrawablePadding(Ui.dp(a, 4));
            b.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 18), 0);
            h.addView(b, Ui.wrap());
        }
        out.addView(h);
        if (!wide) {
            t.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0);
            Ui.add(out, t, 4);
        }
        TextView meta = Ui.small(a, "");
        meta.setPadding(Ui.dp(a, wide ? 62 : 4), 0, Ui.dp(a, 4), 0);
        meta.setVisibility(View.GONE);
        Ui.add(out, meta, 2);
        GameMeta.loadControl(new File(g.gameDir), Edition.control(a, g), m -> { String l = m.line(); if (l != null) { meta.setText(l); meta.setVisibility(View.VISIBLE); } });
        return out;
    }

    private static void column(MainActivity a, LinearLayout content, Section[] all, View reset) {
        for (Section s : all) {
            if (s.empty()) continue;
            if (!s.key.equals("advanced")) {
                Ui.add(content, Ui.section(a, s.label), 20);
                Ui.add(content, s.rows, 6);
                if (s.info != null) info(a, content, s.info);
                continue;
            }
            LinearLayout head = Ui.row(a);
            head.setMinimumHeight(Ui.dp(a, 44));
            head.setBackground(Ui.ripple(a, Ui.round(android.graphics.Color.TRANSPARENT, Ui.dp(a, 12), 0, 0)));
            head.addView(Ui.section(a, s.label), Ui.weight());
            TextView act = Ui.text(a, "", 13, R.color.bn_accent, 700);
            act.setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 4), 0);
            head.addView(act);
            ImageView ch = new ImageView(a);
            ch.setImageDrawable(Ui.icon(a, R.drawable.ic_chevron, R.color.bn_accent));
            ch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            head.addView(ch, new LinearLayout.LayoutParams(Ui.dp(a, 20), Ui.dp(a, 20)));
            head.setClickable(true);
            head.setFocusable(true);
            Ui.add(content, head, 12);
            TextView sum = info(a, content, s.info + " " + String.join("、", s.titles) + "。");
            Ui.add(content, s.rows, 6);
            Runnable show = () -> {
                s.rows.setVisibility(advancedOpen ? View.VISIBLE : View.GONE);
                sum.setText(advancedOpen ? s.info : s.info + " " + String.join("、", s.titles) + "。");
                act.setText(advancedOpen ? "收起" : "展开 " + s.titles.size() + " 项");
                ch.setRotation(advancedOpen ? -90 : 90);
                head.setContentDescription(advancedOpen ? "收起高级设置" : "展开高级设置（共 " + s.titles.size() + " 项）");
            };
            head.setOnClickListener(v -> { advancedOpen = !advancedOpen; show.run(); });
            show.run();
        }
        if (reset != null) Ui.add(content, reset, 20, Ui.wrap());
    }

    private static void rail(MainActivity a, LinearLayout content, Section[] all, View reset, Runnable again) {
        Section cur = null;
        for (Section s : all) if (!s.empty() && s.key.equals(shown)) cur = s;
        if (cur == null) for (Section s : all) if (!s.empty()) { cur = s; break; }
        if (cur == null) return;
        LinearLayout body = Ui.add(content, Ui.row(a), 16);
        body.setGravity(Gravity.TOP);
        LinearLayout nav = new LinearLayout(a);
        nav.setOrientation(LinearLayout.VERTICAL);
        for (Section s : all) {
            if (s.empty()) continue;
            Ui.add(nav, Ui.navItem(a, s.emoji, s.label, s == cur, v -> { shown = s.key; again.run(); }), 2);
        }
        body.addView(nav, new LinearLayout.LayoutParams(Ui.dp(a, 210), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rp = Ui.weight();
        rp.setMarginStart(Ui.dp(a, 20));
        body.addView(right, rp);
        right.addView(Ui.section(a, cur.label));
        Ui.add(right, cur.rows, 6);
        if (cur.info != null) info(a, right, cur.info);
        if (reset != null) Ui.add(right, reset, 20, Ui.wrap());
    }

    private static TextView info(MainActivity a, LinearLayout parent, String s) {
        TextView t = Ui.add(parent, Ui.small(a, s), 6);
        t.setTextSize(12);
        t.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0);
        return t;
    }

    static String optionIcon(String env) {
        String e = env.toUpperCase(java.util.Locale.ROOT);
        return e.contains("RES") ? "🔭" : e.contains("POOL") || e.contains("MEM") ? "🧠" : e.contains("FPS") || e.contains("RATE") ? "⏩" : "🎚️";
    }

    private static Ui.Setting prepared(Ui.Setting s, String v) {
        String tail = " \u00b7 需要重新准备";
        boolean need = v.endsWith(tail);
        s.value(need ? v.substring(0, v.length() - tail.length()) : v);
        return s.status(need ? "需要重新准备：需从游戏文件生成此 3D 场景尺寸（存储 › 重新准备）" : null);
    }

    static String drsValue(int i) { return i <= 0 ? "关闭" : "窗口分辨率的 " + Prefs.DRS_NAMES[i] + " ~ 100%"; }

    static String shortName(String s) { int i = s.indexOf(" ("); return i > 0 ? s.substring(0, i) : s; }

    static String driverShort(MainActivity a, String id) { GpuDriver.Info i = GpuDriver.selected(a, id); return i == null ? "系统驱动" : i.label(); }

    static String chipText(MainActivity a, String id) {
        GpuDriver.Info i = GpuDriver.selected(a, id);
        String d = i != null ? i.label() : Readiness.driverWord(Prefs.facts(a, Recommend.SYSTEM));
        if (d == null) d = "系统驱动";
        String n = GpuGl.name();
        return n != null ? n + " · " + d : d;
    }

    private static String renderNoteFor;

    private static void renderRows(MainActivity a, Game g, Profile p, Section s, Runnable again) {
        String id = g.titleId;
        Profile.Render cur = Prefs.render(a, p, id);
        RenderLabels l = new RenderLabels(a);
        String[] outs = p.renderOutputs(), outLabels = new String[outs.length], pctLabels = new String[Profile.RENDER_PCTS.length];
        for (int i = 0; i < outs.length; i++) outLabels[i] = l.out(p, outs[i]);
        for (int i = 0; i < pctLabels.length; i++) pctLabels[i] = l.pct(Profile.RENDER_PCTS[i]);
        java.util.function.Consumer<Profile.Render> pick = r -> {
            renderNoteFor = p.renderRestartNote(r, null, cur, Prefs.lowRam(a)) ? id : null;
            Prefs.render(a, id, r);
            again.run();
        };
        s.add(new Ui.Setting(a, "🖼️", l.resTitle, v -> radio(a, l.resTitle + " · " + g.name, outLabels, Arrays.asList(outs).indexOf(cur.out),
                w -> pick.accept(new Profile.Render(outs[w], cur.pct, cur.quality)))).value(l.out(p, cur.out)).chevron(a));
        int pi = Math.max(0, indexOfPct(cur.pct));
        s.add(new Ui.Setting(a, "🔍", l.upscaleTitle, v -> radio(a, l.upscaleTitle + " · " + g.name, pctLabels, pi,
                w -> pick.accept(new Profile.Render(cur.out, Profile.RENDER_PCTS[w], cur.quality)))).value(pctLabels[pi]).chevron(a));
        s.add(new Ui.Setting(a, "✨", l.gfxTitle, v -> radio(a, l.gfxTitle + " · " + g.name, l.gfx, cur.quality ? 0 : 1,
                w -> pick.accept(new Profile.Render(cur.out, cur.pct, w == 0)))).value(l.gfx[cur.quality ? 0 : 1]).chevron(a));
        if (id.equals(renderNoteFor)) { s.info = s.info == null ? l.restartNote : l.restartNote + " " + s.info; renderNoteFor = null; }
    }
    static int indexOfPct(int pct) { for (int i = 0; i < Profile.RENDER_PCTS.length; i++) if (Profile.RENDER_PCTS[i] == pct) return i; return -1; }
    private static void radio(MainActivity a, String title, String[] labels, int checked, java.util.function.IntConsumer picked) {
        new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(labels, checked, (x, w) -> { dev.peanuts.ui.Feel.picked(x); x.dismiss(); picked.accept(w); }).setNegativeButton("取消", null).show();
    }

    static String windowLabel(MainActivity a, String id) {
        String w = Prefs.gameWindow(a, id);
        Profile p = Profile.of(id);
        if (p != null && p.modeOf(w) >= 0) return p.modeLabel(p.modeOf(w));
        return Prefs.windowName(w, false);
    }

    static String capLabel(MainActivity a, String id) {
        if (!Prefs.limited(id) && Prefs.ownRate(a, id)) return "游戏原生";
        if (Prefs.limited(id)) {
            int v = Prefs.paceCap(a, id), hz = Prefs.displayMaxHz(a);
            return Prefs.paceLabel(v) + (FrameRateCaps.onScreen(v, hz) != v ? "（本机屏幕按 " + FrameRateCaps.limitRate(v, hz) + " fps 运行）" : "");
        }
        int v = Prefs.fpsCap(a, id);
        Profile p = Profile.of(id);
        if (v < 0 && p != null && p.fpsTarget > 0) return p.fpsTarget + " fps";
        return MainActivity.capLabel(v);
    }

    private static Ui.Setting track(java.util.Map<String, Ui.Setting> rows, String setting, Ui.Setting s) { rows.put(setting, s); return s; }

    static void decorate(MainActivity a, String id, Ui.Setting row, Recommend.State st) {
        String t = Recommend.tag(st);
        row.tag(a, t, "已更改".equals(t));
        row.note(st.changed() ? "推荐：" + Prefs.recName(a, id, st.setting, st.recommended) : null);
    }

    static final String[] GPU_TS = {"segment", "submission"};

    private static String gpuTsName(String mode) { return mode.equals("segment") ? "按分段（Per segment）" : "按提交（Per submission）"; }

    static String gpuTsLabel(MainActivity a, String id) {
        String m = Prefs.gpuTs(a, id);
        Profile p = Profile.of(id);
        return m != null ? gpuTsName(m) : "游戏默认 · " + gpuTsName(p == null ? "submission" : p.gpuTs);
    }

    private static void gpuTiming(MainActivity a, Game g, Runnable done) {
        Profile p = Profile.of(g.titleId);
        String[] labels = {"游戏默认（" + gpuTsName(p == null ? "submission" : p.gpuTs) + "）", "按分段（Per segment）", "按提交（Per submission）"};
        String m = Prefs.gpuTs(a, g.titleId);
        int checked = m == null ? 0 : 1 + Math.max(0, Arrays.asList(GPU_TS).indexOf(m));
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        box.addView(Ui.small(a, "按分段：使游戏获取到的 GPU 时间戳精准反映真实分段耗时，便于动态分辨率调节。按提交：同一提交共用完成时间戳（旧有行为）。若 env.txt 中有 DM_NVN_GPU_TS 将以其为准。"));
        android.widget.RadioGroup rg = new android.widget.RadioGroup(a);
        for (int k = 0; k < labels.length; k++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(a);
            rb.setText(labels[k]);
            rb.setId(k + 1);
            rg.addView(rb);
        }
        rg.check(checked + 1);
        rg.setOnCheckedChangeListener((x, w) -> {
            Prefs.gpuTs(a, g.titleId, w <= 1 ? null : GPU_TS[w - 2]);
            d[0].dismiss();
            done.run();
        });
        Ui.add(box, rg, 8);
        d[0] = Ui.sheet(a, "GPU 计时 · " + g.name, box).setNegativeButton("取消", null).show();
    }

    private static java.util.Map<String, String> packScenes(Game g) {
        File pd = g.packDir != null ? new File(g.packDir) : null;
        try { return pd != null ? Pack.read(pd).scenes : java.util.Map.of(); } catch (java.io.IOException | RuntimeException e) { return java.util.Map.of(); }
    }

    private static String presetValue(MainActivity a, Game g, List<ResPresets.Preset> ps, String rc, boolean simple) {
        if (ResPresets.ADVANCED.equals(rc)) return simple ? "自定义配置（分别设置窗口与 3D 场景）" : "高级：分别设置窗口与 3D 场景";
        ResPresets.Preset p = ResPresets.of(ps, rc);
        if (p == null) return "";
        String l = ResPresets.label(ps, rc);
        File pd = g.packDir != null ? new File(g.packDir) : null;
        return !p.overlay() || SceneRes.overlay(packScenes(g), pd, p.id) != null ? l : l + " \u00b7 需要重新准备";
    }

    private static void presets(MainActivity a, Game g, Runnable done) {
        List<ResPresets.Preset> ps = ResPresets.presets(Profile.of(g.titleId));
        if (ps.isEmpty()) return;
        java.util.Map<String, String> rows = packScenes(g);
        File pd = g.packDir != null ? new File(g.packDir) : null;
        String recPreset = Prefs.rec(a, g.titleId, Recommend.RES_PRESET);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        boolean simple = Prefs.simpleRes(a, g.titleId);
        box.addView(Ui.small(a, ResPresets.NOTE + " 菜单和文字仍会跟随窗口清晰度。标有“约”的尺寸为估算值，3D 场景尺寸在准备游戏时从文件生成。"));
        android.widget.RadioGroup rg = new android.widget.RadioGroup(a);
        for (int k = 0; k <= (simple ? ps.size() - 1 : ps.size()); k++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(a);
            if (k < ps.size()) {
                ResPresets.Preset p = ps.get(k);
                boolean missing = p.overlay() && SceneRes.overlay(rows, pd, p.id) == null;
                rb.setText(ResPresets.itemText(p, k == 0, p.id.equals(recPreset)) + (missing ? " · 需要重新准备" : ""));
            } else rb.setText("高级（测试人员用）\n分别设置窗口与 3D 场景分辨率");
            rb.setId(k + 1);
            rg.addView(rb);
        }
        String rc = Prefs.resolutionChoice(a, g.titleId);
        ResPresets.Preset cur = ResPresets.of(ps, rc);
        if (cur != null) rg.check(ps.indexOf(cur) + 1);
        else if (!simple) rg.check(ps.size() + 1);
        rg.setOnCheckedChangeListener((x, w) -> {
            Prefs.resPreset(a, g.titleId, w <= ps.size() ? ps.get(w - 1).id : ResPresets.ADVANCED);
            d[0].dismiss();
            done.run();
        });
        Ui.add(box, rg, 8);
        d[0] = Ui.sheet(a, "分辨率 \u00b7 " + g.name, box).setNegativeButton("取消", null).show();
    }

    private static String sceneValue(MainActivity a, Game g, List<SceneRes.Preset> ps) {
        String choice = Prefs.sceneRes(a, g.titleId), label = SceneRes.label(ps, choice);
        SceneRes.Preset p = SceneRes.of(ps, choice);
        if (p == null || p.arg()) return label;
        File pd = g.packDir != null ? new File(g.packDir) : null;
        return SceneRes.overlay(ps, packScenes(g), pd, choice) != null ? label : label + " \u00b7 需要重新准备";
    }

    private static void scene(MainActivity a, Game g, Runnable done) {
        List<SceneRes.Preset> ps = SceneRes.presets(Profile.of(g.titleId));
        if (ps.isEmpty()) return;
        String[] labels = new String[ps.size() + 1];
        labels[0] = "游戏默认（使用自带动态分辨率）";
        for (int k = 0; k < ps.size(); k++) labels[k + 1] = ps.get(k).label;
        SceneRes.Preset cur = SceneRes.of(ps, Prefs.sceneRes(a, g.titleId));
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        boolean args = ps.stream().allMatch(SceneRes.Preset::arg);
        box.addView(Ui.small(a, args
                ? "通过游戏自身设置参数调整 3D 场景占比：数值越高越清晰但越慢，菜单与界面文字始终保持锐利。将在下次启动时生效（env.txt 中的 DM_GAME_ARGS_ADD 优先）。"
                : "在画面放大前调整 3D 场景渲染比例，降低比例可提高速度但画面略软，菜单与文字仍保持清晰。该文件在准备阶段生成，下次启动生效（env.txt 中的 DM_ROMFS_OVERLAY 优先）。"));
        android.widget.RadioGroup rg = new android.widget.RadioGroup(a);
        for (int k = 0; k < labels.length; k++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(a);
            rb.setText(labels[k]);
            rb.setId(k + 1);
            rg.addView(rb);
        }
        rg.check(cur == null ? 1 : ps.indexOf(cur) + 2);
        rg.setOnCheckedChangeListener((x, w) -> {
            Prefs.sceneRes(a, g.titleId, w <= 1 ? null : ps.get(w - 2).name);
            keepAdvanced(a, g);
            d[0].dismiss();
            done.run();
        });
        Ui.add(box, rg, 8);
        d[0] = Ui.sheet(a, "3D 场景 · " + g.name, box).setNegativeButton("取消", null).show();
    }

    static String phoneTag() { return java.util.Locale.getDefault().toLanguageTag(); }

    static void language(android.app.Activity a, Game g, Runnable done) {
        String[] labels = new String[GameLanguage.CODES.length + 1];
        labels[0] = GameLanguage.label(null, phoneTag());
        System.arraycopy(GameLanguage.NAMES, 0, labels, 1, GameLanguage.NAMES.length);
        String m = Prefs.gameLang(a, g.titleId);
        int checked = m == null ? 0 : 1 + Math.max(0, Arrays.asList(GameLanguage.CODES).indexOf(m));
        new PadFocus.Builder(a).setTitle("游戏语言 · " + g.name).setSingleChoiceItems(labels, checked, (x, w) -> {
            Prefs.gameLang(a, g.titleId, w == 0 ? null : GameLanguage.CODES[w - 1]);
            x.dismiss();
            done.run();
        }).setNegativeButton("取消", null).show();
    }

    private static void keepAdvanced(MainActivity a, Game g) {
        if (!ResPresets.presets(Profile.of(g.titleId)).isEmpty()) Prefs.resPreset(a, g.titleId, ResPresets.ADVANCED);
    }

    private static String windowTitle(Game g) { return ResPresets.presets(Profile.of(g.titleId)).isEmpty() ? "分辨率" : "窗口"; }

    private static void resolution(MainActivity a, Game g, Runnable done) {
        Profile mp = Profile.of(g.titleId);
        String[] modes = mp != null ? mp.modes() : null;
        if (modes != null) {
            new PadFocus.Builder(a).setTitle(windowTitle(g) + " · " + g.name).setSingleChoiceItems(new String[] {mp.modeLabel(0), mp.modeLabel(1)},
                    mp.modeOf(Prefs.gameWindow(a, g.titleId)), (x, w) -> {
                Prefs.gameWindow(a, g.titleId, modes[w]);
                keepAdvanced(a, g);
                x.dismiss();
                done.run();
            }).setNegativeButton("取消", null).show();
            return;
        }
        String[] labels = new String[Prefs.WINDOWS.length + 1];
        labels[0] = "默认（" + Prefs.windowName(Prefs.defaultWindow(a, g.titleId), false) + "）";
        { Profile lp = Profile.of(g.titleId); for (int li = 0; li < Prefs.WINDOWS.length; li++) labels[li + 1] = lp != null ? lp.windowLabel(Prefs.WINDOWS[li], Prefs.WINDOW_NAMES[li]) : Prefs.WINDOW_NAMES[li]; }
        int checked = Prefs.ownWindow(a, g.titleId) ? 1 + Math.max(0, Arrays.asList(Prefs.WINDOWS).indexOf(Prefs.gameWindow(a, g.titleId))) : 0;
        new PadFocus.Builder(a).setTitle(windowTitle(g) + " · " + g.name).setSingleChoiceItems(labels, checked, (x, w) -> {
            Prefs.gameWindow(a, g.titleId, w == 0 ? null : Prefs.WINDOWS[w - 1]);
            keepAdvanced(a, g);
            x.dismiss();
            done.run();
        }).setNegativeButton("取消", null).show();
    }

    static final String FILL_NAME = "填满屏幕（游戏按本机屏幕比例绘制；下次启动时生效）";
    static boolean fillable(Profile p, String mainBuild) { return p != null && p.fillable(mainBuild); }
    static boolean fillable(android.content.Context a, String id) { return fillable(Profile.of(id), mainBuild(a, id)); }
    static boolean filling(android.content.Context a, String id) { return fillable(a, id) && ScreenShape.CHOICE.equals(Prefs.aspect(a, id)); }
    static String mainBuild(android.content.Context a, String id) {
        Game hit = null;
        for (Game g : Game.load(a)) if (g.titleId.equalsIgnoreCase(id) && (hit == null || g.used > hit.used)) hit = g;
        return hit == null ? null : mainBuild(hit);
    }
    static String mainBuild(Game g) {
        if (g == null || g.packDir == null || g.packDir.isEmpty()) return null;
        try {
            return BuildCheck.builds(Pack.read(new File(g.packDir))).get("main");
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }
    static String displayLabel(android.content.Context a, String id) { return filling(a, id) ? "填满屏幕" : Prefs.DISPLAY_NAMES[Prefs.stretch(a, id) ? 1 : 0]; }
    static void setDisplay(android.content.Context a, String id, int w) {
        Prefs.stretch(a, id, w == 1);
        if (w == 2) Prefs.aspect(a, id, ScreenShape.CHOICE);
        else if (filling(a, id)) Prefs.aspect(a, id, null);
    }
    private static void display(MainActivity a, Game g, Runnable done) {
        boolean fill = fillable(Profile.of(g.titleId), mainBuild(g));
        boolean guess = fill && Profile.of(g.titleId).aspectUntested;
        String[] names = fill ? new String[] {Prefs.DISPLAY_NAMES[0], Prefs.DISPLAY_NAMES[1], FILL_NAME + (guess ? "。未经该游戏实测，可能画面错位或无法启动；切回“适应屏幕”即可还原" : "")} : Prefs.DISPLAY_NAMES;
        new PadFocus.Builder(a).setTitle("显示方式 · " + g.name).setSingleChoiceItems(names, filling(a, g.titleId) ? 2 : Prefs.stretch(a, g.titleId) ? 1 : 0, (x, w) -> {
            setDisplay(a, g.titleId, w);
            x.dismiss();
            done.run();
        }).setNegativeButton("取消", null).show();
    }

    private static Ui.Setting optionGroupRow(MainActivity a, Game g, Profile prof, Profile.OptionGroup grp, File packDir, Runnable again) {
        List<Profile.Option> members = Profile.groupMembers(prof.options, grp.name);
        Profile.Option cur = Profile.groupChoice(prof.options, grp.name, env -> Prefs.gameOption(a, g.titleId, env));
        Ui.Setting s = new Ui.Setting(a, optionIcon(members.get(0).env), grp.label, v -> optionGroup(a, g, prof, grp, again)).chevron(a);
        s.value(cur == null ? "默认" : cur.label).note(cur == null ? grp.description : cur.description);
        s.status(cur != null && !cur.isSupported(packDir) ? "需要重新准备：需修改游戏代码（存储 › 重新准备）" : null);
        return s;
    }

    private static void optionGroup(MainActivity a, Game g, Profile prof, Profile.OptionGroup grp, Runnable done) {
        List<Profile.Option> members = Profile.groupMembers(prof.options, grp.name);
        Profile.Option cur = Profile.groupChoice(prof.options, grp.name, env -> Prefs.gameOption(a, g.titleId, env));
        String[] labels = new String[members.size() + 1];
        boolean[] enabled = new boolean[labels.length];
        labels[0] = "默认"; enabled[0] = true;
        int checked = 0;
        for (int k = 0; k < members.size(); k++) {
            labels[k + 1] = members.get(k).label; enabled[k + 1] = true;
            if (members.get(k) == cur) checked = k + 1;
        }
        new PadFocus.Builder(a).setTitle(grp.label + " · " + g.name).setSingleChoiceItems(capItems(a, labels, enabled), checked, (x, w) -> {
            Prefs.gameOptionGroup(a, g.titleId, grp.name, w == 0 ? null : members.get(w - 1).env);
            x.dismiss();
            done.run();
        }).setNegativeButton("取消", null).show();
    }

    private static android.widget.ListAdapter capItems(MainActivity a, String[] labels, boolean[] enabled) {
        return new android.widget.ArrayAdapter<String>(a, android.R.layout.simple_list_item_single_choice, labels) {
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int position) { return enabled[position]; }
            @Override public View getView(int position, View convert, ViewGroup parent) {
                View v = super.getView(position, convert, parent); v.setEnabled(enabled[position]); v.setAlpha(enabled[position] ? 1f : 0.4f); return v;
            }
        };
    }

    private static void cap(MainActivity a, Game g, Runnable done) {
        if (Prefs.limited(g.titleId)) {
            int[] choices = FrameRateCaps.menu(), allowed = Prefs.paceCaps(g.titleId);
            boolean[] enabled = new boolean[choices.length + 1]; enabled[0] = true;
            String[] labels = new String[choices.length + 1];
            int pl = Prefs.profileLimit(g.titleId);
            Integer rc = Prefs.recCap(a, g.titleId);
            Profile p = Profile.of(g.titleId);
            if (rc != null) labels[0] = "推荐（" + Prefs.paceLabel(rc) + "）";
            else if (FrameRateCaps.ownedBefore(p)) labels[0] = "默认（" + Prefs.paceLabel(FrameRateCaps.defaultLimit(p)) + "）";
            else if (pl > 0) labels[0] = "默认（本游戏默认：" + Prefs.paceLabel(Prefs.paceOf(pl)) + "）";
            else labels[0] = "默认（全局设置：" + Prefs.paceLabel(Prefs.paceOf(Prefs.fpsCap(a))) + "）";
            int checked = 0, cur = Prefs.paceCap(a, g.titleId), hz = Prefs.displayMaxHz(a);
            for (int k = 0; k < choices.length; k++) {
                boolean has = FrameRateCaps.contains(allowed, choices[k]);
                enabled[k + 1] = has && FrameRateCaps.contains(FrameRateCaps.onScreen(allowed, hz), choices[k]);
                labels[k + 1] = Prefs.paceLabel(choices[k]) + (enabled[k + 1] ? "" : has ? "，当前屏幕最高支持 " + FrameRateCaps.screenMax(hz) + " fps" : "，该游戏不支持");
                if (Prefs.ownFpsCap(a, g.titleId) && choices[k] == cur) checked = k + 1;
            }
            new PadFocus.Builder(a).setTitle("帧率上限 · " + g.name).setSingleChoiceItems(capItems(a, labels, enabled), checked, (x, w) -> {
                if (!enabled[w]) return;
                Prefs.fpsCap(a, g.titleId, w == 0 ? null : choices[w - 1]);
                x.dismiss(); done.run();
            }).setNegativeButton("取消", null).show();
            return;
        }
        int[] choices = FrameRateCaps.targetMenu(), offered = Prefs.offeredCaps(a, g.titleId);
        int n = choices.length;
        boolean[] enabled = new boolean[n + 2]; enabled[0] = enabled[1] = true;
        String[] labels = new String[n + 2];
        Integer rc = Prefs.recCap(a, g.titleId);
        Profile tp = Profile.of(g.titleId);
        int dflt = FrameRateCaps.targetDefault(tp, Prefs.of(a).contains("fps_cap") ? Prefs.fpsCap(a) : null);
        labels[0] = rc != null || dflt >= 0 || tp == null ? firstLabel(rc != null ? MainActivity.capLabel(rc) : null, MainActivity.capLabel(Prefs.fpsCap(a))) : "默认（本游戏默认：" + tp.fpsTarget + " fps）";
        labels[1] = MainActivity.capLabel(-1);
        int checked = 0;
        boolean own = Prefs.ownFpsCap(a, g.titleId);
        int cur = Prefs.fpsCap(a, g.titleId);
        if (own && cur < 0) checked = 1;
        for (int k = 0; k < n; k++) {
            labels[k + 2] = (choices[k] == 0 ? "游戏原生" : MainActivity.capLabel(choices[k]));
            enabled[k + 2] = FrameRateCaps.contains(offered, choices[k]);
            if (!enabled[k + 2]) labels[k + 2] += "，该游戏不支持";
            if (own && choices[k] == cur) checked = k + 2;
        }
        new PadFocus.Builder(a).setTitle("帧率上限 · " + g.name).setSingleChoiceItems(capItems(a, labels, enabled), checked, (x, w) -> {
            if (!enabled[w]) return;
            Prefs.fpsCap(a, g.titleId, w == 0 ? null : w == 1 ? -1 : choices[w - 2]);
            x.dismiss();
            done.run();
        }).setNegativeButton("取消", null).show();
    }

    private static void env(MainActivity a, Game g, Runnable done) {
        EditText t = new EditText(a);
        t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        t.setMinLines(4);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextSize(13);
        t.setHint("DM_WATCH_STALL=25");
        t.setText(Prefs.gameEnv(a, g.titleId));
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, "每行一条 KEY=VALUE 格式的环境变量（以 # 开头为注释）。它们在 env.txt 之后读取并优先仅对 " + g.name + " 生效。"));
        Ui.add(box, t, 8);
        Ui.sheet(a, "额外环境变量 · " + g.name, box).setPositiveButton("保存", (x, w) -> { Prefs.gameEnv(a, g.titleId, t.getText().toString()); done.run(); })
                .setNeutralButton("清除", (x, w) -> { Prefs.gameEnv(a, g.titleId, null); done.run(); }).setNegativeButton("取消", null).show();
    }

    static String dflt(boolean own, String v) { return v; }

    private static String firstLabel(String recName, String settingsValue) { return recName != null ? "推荐（" + recName + "）" : "默认（全局设置：" + settingsValue + "）"; }
    private static String recLabel(String[] names, String[] words, String recommended) { int i = Recommend.index(words, recommended); return i >= 0 && i < names.length ? names[i] : null; }

    private static void choose(MainActivity a, String title, String[] items, String first, boolean own, int cur, java.util.function.Consumer<Integer> set, Runnable done) {
        String[] labels = new String[items.length + 1];
        labels[0] = first;
        System.arraycopy(items, 0, labels, 1, items.length);
        new PadFocus.Builder(a).setTitle(title).setSingleChoiceItems(labels, own ? cur + 1 : 0, (x, w) -> { set.accept(w == 0 ? null : w - 1); x.dismiss(); done.run(); })
                .setNegativeButton("取消", null).show();
    }

    private static void upscaler(MainActivity a, Game g, Runnable done) {
        choose(a, "超分缩放 · " + g.name, GameUpscaler.MODES, firstLabel(recLabel(GameUpscaler.MODES, Recommend.UPSCALERS, Prefs.rec(a, g.titleId, Recommend.UPSCALER)), GameUpscaler.MODES[GameUpscaler.mode(a)]), GameUpscaler.ownMode(a, g.titleId), GameUpscaler.mode(a, g.titleId),
               v -> GameUpscaler.mode(a, g.titleId, v), done);
    }

    private static void sharpness(MainActivity a, Game g, Runnable done) {
        choose(a, "FSR 锐度 · " + g.name, GameUpscaler.SHARP_NAMES, firstLabel(null, GameUpscaler.sharpName(GameUpscaler.sharp(a))), GameUpscaler.ownSharp(a, g.titleId),
               GameUpscaler.sharpIndex(GameUpscaler.sharp(a, g.titleId)), v -> GameUpscaler.sharp(a, g.titleId, v == null ? null : GameUpscaler.SHARPS[v]), done);
    }

    private static void crt(MainActivity a, Game g, Runnable done) {
        choose(a, "CRT 滤镜 · " + g.name, CrtFilter.MODES, firstLabel(null, CrtFilter.label(CrtFilter.mode(a))), CrtFilter.ownMode(a, g.titleId), CrtFilter.mode(a, g.titleId),
               v -> CrtFilter.mode(a, g.titleId, v), done);
    }

    private static void dlssMode(MainActivity a, Game g, Runnable done) {
        choose(a, "超分缩放 · " + g.name, DlssTune.MODE_NAMES, firstLabel(recLabel(DlssTune.MODE_NAMES, Recommend.DLSS_MODES, Prefs.rec(a, g.titleId, Recommend.UPSCALER)), DlssTune.MODE_NAMES[DlssTune.MODE_DEFAULT]), GameUpscaler.ownDlssMode(a, g.titleId), GameUpscaler.dlssMode(a, g.titleId),
               v -> GameUpscaler.dlssMode(a, g.titleId, v), done);
    }

    static final String CLARITY_LEFT = "稳定", CLARITY_RIGHT = "清晰";
    private static void clarity(MainActivity a, Game g, Runnable done) {
        StepSlider.dialog(a, "动态清晰度", " · " + g.name, DlssTune.clarityNames(), GameUpscaler.clarity(a, g.titleId), CLARITY_LEFT, CLARITY_RIGHT,
                          DlssTune.clarityName(DlssTune.CLARITY_DEFAULT), GameUpscaler.ownClarity(a, g.titleId), v -> GameUpscaler.clarity(a, g.titleId, v), done);
    }
    private static void dlssSharp(MainActivity a, Game g, Runnable done) {
        StepSlider.dialog(a, DlssTune.sharpTitle(GameUpscaler.dlssMode(a, g.titleId)), " · " + g.name, DlssTune.sharpNames(), GameUpscaler.dlssSharp(a, g.titleId), "较柔", "较锐",
                          DlssTune.sharpName(DlssTune.SHARP_DEFAULT), GameUpscaler.ownDlssSharp(a, g.titleId), v -> GameUpscaler.dlssSharp(a, g.titleId, v), done);
    }

    private static void motionSens(MainActivity a, Game g, Runnable done) {
        StepSlider.dialog(a, "体感灵敏度", " · " + g.name, Prefs.MOTION_NAMES, Prefs.motionSens(a, g.titleId), "较慢", "较快",
                          Prefs.MOTION_NAMES[Prefs.MOTION_DEFAULT], Prefs.ownMotionSens(a, g.titleId), v -> Prefs.motionSens(a, g.titleId, v), done);
    }
    private static void drs(MainActivity a, Game g, Runnable done) {
        DrsSlider.dialog(a, " · " + g.name, Prefs.drs(a, g.titleId), firstLabel(recLabel(Prefs.DRS_NAMES, Recommend.DRS_VALUES, Prefs.rec(a, g.titleId, Recommend.DRS)), Prefs.DRS_NAMES[Prefs.drs(a)]), Prefs.ownDrs(a, g.titleId), v -> Prefs.drs(a, g.titleId, v), done);
    }

    static List<String> aspects(Profile p) {
        List<String> out = new ArrayList<>();
        if (p == null) return out;
        for (String v : p.variants.split(",")) { int eq = v.indexOf('='); if (eq > 0 && v.substring(eq + 1).matches("[0-9]+:[0-9]+")) out.add(v.substring(eq + 1)); }
        for (String v : p.cameraAspects.split(",")) if (v.matches("[0-9]+:[0-9]+") && !out.contains(v)) out.add(v);
        if (!p.cameraAspects.isEmpty()) out.add(ScreenShape.CHOICE);
        return out;
    }

    static String aspectLabel(android.content.Context a, String id) {
        String l = Prefs.aspect(a, id);
        Profile p = Profile.of(id);
        if (ScreenShape.CHOICE.equals(l) && aspects(p).contains(l)) return "屏幕比例";
        return l == null || !aspects(p).contains(l) ? "16:9（原版比例）" : l + (p.aspectVariant(l) != null ? "（原生布局）" : "（3D 视角）");
    }

    private static void aspect(MainActivity a, Game g, Runnable done) {
        List<String> as = aspects(Profile.of(g.titleId));
        String[] labels = new String[as.size() + 1];
        labels[0] = "16:9（原版比例）";
        for (int k = 0; k < as.size(); k++) labels[k + 1] = ScreenShape.CHOICE.equals(as.get(k)) ? "屏幕比例（按本机窗口比例填充画面；下次启动生效）"
                    : as.get(k) + (Profile.of(g.titleId).aspectVariant(as.get(k)) != null ? "（原生：镜头与菜单均已按 " + as.get(k) + " 排版）"
                    : "（3D 视角适配；HUD 与菜单仍保持 16:9）");
        String cur = Prefs.aspect(a, g.titleId);
        int checked = cur == null ? 0 : Math.max(0, as.indexOf(cur) + 1);
        new PadFocus.Builder(a).setTitle("画面比例 · " + g.name).setSingleChoiceItems(labels, checked, (x, w) -> {
            Prefs.aspect(a, g.titleId, w == 0 ? null : as.get(w - 1));
            x.dismiss();
            done.run();
        }).setNegativeButton("取消", null).show();
    }
}
