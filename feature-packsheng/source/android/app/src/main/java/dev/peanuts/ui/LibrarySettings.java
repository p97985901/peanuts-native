package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.Toast;

import dev.peanuts.PeanutsPrefs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 设置 › 游戏库（LibraryFolders、密钥、固件、重扫描、双屏伴侣与其它扩展功能入口）。
 * 请求码 60..70 保持与旧版本一致，以兼容系统文件选择器返回的回调。
 */
public final class LibrarySettings {
    static final String KEYS_FIRMWARE_GUIDANCE = "固件版本应与密钥版本一致。";
    static final int REQ_KEYS = 60, REQ_FIRMWARE = 64, REQ_SHEET_UPDATE = 65, REQ_SHEET_DLC = 66, REQ_FIRMWARE_ZIP = 67;
    public static final int REQ_MOD_FOLDER = 69, REQ_MOD_ZIP = 70;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static String fontsState;
    private static PUi.Setting keysRow, fontsRow, directNspRow, companionsRow, themeRow, hapticsRow, motionRow, soundsRow, swapRow, tvRow, tvCompanionRow, besideRow, bottomRow, gamesRow, smoothRow, mixAudioRow, devRow, homeViewRow, rescanRow;
    private static Activity rowsOf;
    private static boolean rescanAsked;   // Rescan was tapped: its row says what the scan found

    private LibrarySettings() {}

    public static void add(Activity a, LinearLayout content) {
        rowsOf = a;
        BottomScreen.page(a);
        PUi.add(content, PUi.section(a, "游戏库"), 16);
        LinearLayout card = PUi.add(content, PUi.listCard(a), 8);
        LibraryFolders.rows(a, card);
        keysRow = new PUi.Setting(a, "🔑", "密钥", Haptics.on(Haptics.Word.TICK, v -> pickKeys(a))).chevron(a);
        card.addView(keysRow.view);
        fontsRow = new PUi.Setting(a, "🔤", "固件", Haptics.on(Haptics.Word.TICK, v -> pickFirmwareSource(a))).chevron(a);
        card.addView(fontsRow.view);
        PUi.add(card, PUi.body(a, KEYS_FIRMWARE_GUIDANCE), 12);
        rescanRow = new PUi.Setting(a, "🔄", "重新扫描", Haptics.on(Haptics.Word.CLICK, v -> { rescanAsked = true; Library.rescan(a); scanned(); })).value(rescanValue(a)).chevron(a);
        card.addView(rescanRow.view);
        PUi.Setting charge = new PUi.Setting(a, "🔌", "仅在充电时构建", null).value("新构建仅在设备接入电源充电时启动")
                .toggle(a, PeanutsPrefs.buildOnlyCharging(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.buildOnlyCharging(a, on); dev.peanuts.build.BuildPipeline.lookAgain(a); });
        charge.view.setOnClickListener(v -> charge.toggle.toggle());
        card.addView(charge.view);
        PUi.Setting night = new PUi.Setting(a, "🌙", "夜间自动构建", null).value("构建将在 " + dev.peanuts.build.BuildQueue.nightHours() + " 期间启动")
                .toggle(a, PeanutsPrefs.buildOvernight(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.buildOvernight(a, on); dev.peanuts.build.BuildPipeline.lookAgain(a); if (on) askAlarms(a); });
        night.view.setOnClickListener(v -> night.toggle.toggle());
        card.addView(night.view);
        directNspRow = new PUi.Setting(a, "", "直接加载 NSP / XCI", null)
                .toggle(a, PeanutsPrefs.directNsp(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.directNsp(a, on); refreshRows(); });
        directNspRow.view.setOnClickListener(v -> directNspRow.toggle.toggle());
        card.addView(directNspRow.view);
        card.addView(new PUi.Setting(a, "🧹", "释放空间", Haptics.on(Haptics.Word.TICK, v -> freeUpSpace(a)))
                .value("删除已完成构建的游戏对应的原始安装包或转储").chevron(a).view);
        String played = dev.peanuts.launch.PlayTime.totalLine(a);
        if (played != null) { PUi.Setting pr = new PUi.Setting(a, "⏱️", "累计游玩", null).value(played); pr.view.setClickable(false); pr.view.setFocusable(false); card.addView(pr.view); }
        homeViewRow = new PUi.Setting(a, "", "主页视图", Haptics.on(Haptics.Word.TICK, v -> Library.chooseView(a, LibrarySettings::refreshRows))).chevron(a);
        card.addView(homeViewRow.view);
        themeRow = new PUi.Setting(a, "🎨", "主题", Haptics.on(Haptics.Word.TICK, v -> ThemePage.open(a))).chevron(a);
        card.addView(themeRow.view);
        hapticsRow = new PUi.Setting(a, "📳", "触觉反馈", v -> {
            boolean off = !PeanutsPrefs.hapticsOff(a);
            PeanutsPrefs.hapticsOff(a, off);
            Haptics.refresh(a);
            Haptics.play(v, Haptics.Word.CLICK);
            refreshRows();
        });
        card.addView(hapticsRow.view);
        motionRow = new PUi.Setting(a, "🎞️", "动画效果", v -> {
            PeanutsPrefs.motionReduced(a, !PeanutsPrefs.motionReduced(a));
            Motion.refresh(a);
            Haptics.play(v, Haptics.Word.CLICK);
            refreshRows();
        });
        card.addView(motionRow.view);
        soundsRow = new PUi.Setting(a, "", "界面音效", v -> {
            Sounds.on(a, !Sounds.on(a));
            Haptics.refresh(a);
            Haptics.play(v, Haptics.Word.CLICK);
            refreshRows();
        });
        card.addView(soundsRow.view);
        Popups.rows(a, card);
        swapRow = null;
        if (dev.peanuts.Companion.hasSecondDisplay(a)) {
            swapRow = new PUi.Setting(a, "🔃", "交换主副屏", v -> {
                PeanutsPrefs.swapScreens(a, !PeanutsPrefs.swapScreens(a));
                Haptics.play(v, Haptics.Word.CLICK);
                refreshRows();
            });
            card.addView(swapRow.view);
        }
        tvRow = new PUi.Setting(a, "", "电视与显示器", v -> {
            PeanutsPrefs.tvPlay(a, !PeanutsPrefs.tvPlay(a));
            Haptics.play(v, Haptics.Word.CLICK);
            refreshRows();
        });
        card.addView(tvRow.view);
        bottomRow = gamesRow = null;
        if (dev.peanuts.Companion.hasSecondDisplay(a)) {
            bottomRow = new PUi.Setting(a, "📱", "副屏显示", v -> {
                PeanutsPrefs.bottomScreen(a, !PeanutsPrefs.bottomScreen(a));
                BottomScreen.settingChanged();
                Haptics.play(v, Haptics.Word.CLICK);
                refreshRows();
            });
            card.addView(bottomRow.view);
            gamesRow = new PUi.Setting(a, "🎮", "无伴侣游戏副屏显示", v -> {
                if (!PeanutsPrefs.bottomScreen(a)) { Haptics.play(v, Haptics.Word.REJECT); return; }
                boolean in = PeanutsPrefs.bottomScreenInGames(a);
                boolean stats = PeanutsPrefs.bottomScreenGamesPage(a).equals(PeanutsPrefs.GAMES_STATS);
                if (!in) { PeanutsPrefs.bottomScreenInGames(a, true); PeanutsPrefs.bottomScreenGamesPage(a, PeanutsPrefs.GAMES_STATS); }
                else if (stats) PeanutsPrefs.bottomScreenGamesPage(a, PeanutsPrefs.GAMES_COVER);
                else PeanutsPrefs.bottomScreenInGames(a, false);
                Haptics.play(v, Haptics.Word.CLICK);
                refreshRows();
            });
            card.addView(gamesRow.view);
        }
        tvCompanionRow = new PUi.Setting(a, "", "电视上显示伴侣", null).toggle(a, PeanutsPrefs.tvCompanion(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.tvCompanion(a, on); refreshRows(); });
        tvCompanionRow.view.setOnClickListener(v -> { if (tvCompanionRow.toggle.isEnabled()) tvCompanionRow.toggle.toggle(); });
        card.addView(tvCompanionRow.view);
        besideRow = null;
        if (!dev.peanuts.Companion.hasSecondDisplay(a)) {
            besideRow = new PUi.Setting(a, "", "伴侣同屏并排显示", null).toggle(a, PeanutsPrefs.beside(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.beside(a, on); refreshRows(); });
            besideRow.view.setOnClickListener(v -> besideRow.toggle.toggle());
            card.addView(besideRow.view);
        }
        companionsRow = new PUi.Setting(a, "🖥️", "双屏伴侣", Haptics.on(Haptics.Word.TICK, v -> a.startActivity(new Intent().setClassName(a.getPackageName(), "dev.peanuts.CatalogActivity"))))
                .chevron(a);
        card.addView(companionsRow.view);
        card.addView(new PUi.Setting(a, "🙂", "Mii 形象", Haptics.on(Haptics.Word.TICK, v -> a.startActivity(new Intent().setClassName(a.getPackageName(), "dev.peanuts.mii.MiiActivity"))))
                .value("创建供游戏使用的个人 Mii 角色").chevron(a).view);
        companionsRow.view.setOnLongClickListener(v -> {
            boolean on = !PeanutsPrefs.developerReadout(a);
            PeanutsPrefs.developerReadout(a, on);
            Toast.makeText(a, "开发者副屏调试读数：" + (on ? "已开启" : "已关闭"), Toast.LENGTH_SHORT).show();
            refreshRows();
            return true;
        });
        PUi.Setting modsTab = new PUi.Setting(a, "", "模组标签页", null).value("在快捷菜单中显示金手指与模组")
                .toggle(a, PeanutsPrefs.modsTabAll(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.modsTabAll(a, on); });
        modsTab.view.setOnClickListener(v -> modsTab.toggle.toggle());
        card.addView(modsTab.view);
        PUi.Setting quick = new PUi.Setting(a, "", "快捷菜单按键", null).chevron(a).value(QuickButton.label(a));
        quick.view.setOnClickListener(v -> QuickButton.row(a, () -> quick.value(QuickButton.label(a))));
        card.addView(quick.view);
        if (dev.peanuts.update.Updates.offer() != null) {
            PUi.Setting up = new PUi.Setting(a, "", "应用更新", Haptics.on(Haptics.Word.TICK, v -> UpdatePage.open(a))).chevron(a);
            UpdateHint.follow(up.view, () -> up.value(UpdateHint.line()));
            card.addView(up.view);
        }
        card.addView(new PUi.Setting(a, "", "更新日志", Haptics.on(Haptics.Word.TICK, v -> UpdatePage.openNotes(a))).chevron(a)
                .value("查看 " + dev.nxnative.android.BuildConfig.VERSION_NAME + " 版本更新内容").view);
        PUi.Setting beta = new PUi.Setting(a, "", "测试版更新", null).value("新版本在成为正式版前的首日也推送测试版提示")
                .toggle(a, PeanutsPrefs.betaUpdates(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.betaUpdates(a, on); UpdatePage.betaChanged(a, on); });
        beta.view.setOnClickListener(v -> beta.toggle.toggle());
        card.addView(beta.view);
        if (dev.peanuts.build.Kits.remote()) card.addView(KitsUi.row(a));
        else if (dev.peanuts.build.ModKits.fetches()) card.addView(KitsUi.modRow(a));
        smoothRow = new PUi.Setting(a, "", "纯净体验", null)
                .toggle(a, dev.peanuts.smooth.Smooth.on(a), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.smooth(a, on); refreshRows(); });
        smoothRow.view.setOnClickListener(v -> smoothRow.toggle.toggle());
        card.addView(smoothRow.view);
        smoothBox = new LinearLayout(a);
        smoothBox.setOrientation(LinearLayout.VERTICAL);
        smoothBox.setBackground(PUi.round(PUi.col(a, dev.nxnative.android.R.color.bn_tint), PUi.dp(a, 14), 0, 0));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bp.leftMargin = PUi.dp(a, 52); bp.rightMargin = PUi.dp(a, 6); bp.bottomMargin = PUi.dp(a, 6);
        card.addView(smoothBox, bp);
        smoothPart(a, smoothBox, new PUi.Setting(a, "", "启动画面", null), dev.peanuts.smooth.SmoothItems.START_LOG);
        smoothPart(a, smoothBox, new PUi.Setting(a, "", "着色器准备提示", null), dev.peanuts.smooth.SmoothItems.WARM);
        smoothPart(a, smoothBox, new PUi.Setting(a, "", "显卡驱动提示", null), dev.peanuts.smooth.SmoothItems.SKIP);
        mixAudioRow = new PUi.Setting(a, "", "允许与其他应用同时发声", null)
                .toggle(a, PeanutsPrefs.mixAudio(a), (b, on) -> {
                    Feel.toggled(b, on);
                    PeanutsPrefs.mixAudio(a, on);
                    refreshRows();
                });
        mixAudioRow.view.setOnClickListener(v -> mixAudioRow.toggle.toggle());
        card.addView(mixAudioRow.view);
        devRow = new PUi.Setting(a, "", "开发者视图", null)
                .toggle(a, dev.peanuts.smooth.DevView.on(a), (b, on) -> { Feel.toggled(b, on); dev.peanuts.smooth.DevView.on(a, on); refreshRows(); });
        devRow.view.setOnClickListener(v -> devRow.toggle.toggle());
        card.addView(devRow.view);
        PUi.Setting amiibo = new PUi.Setting(a, "", "amiibo", null).value("让游戏可在 Peanuts 虚拟感应台读取你的 amiibo（下次启动生效）。关闭后将不再提供虚拟 amiibo。")
                .toggle(a, dev.peanuts.amiibo.AmiiboSwitch.all(a), (b, on) -> { Feel.toggled(b, on); dev.peanuts.amiibo.AmiiboSwitch.all(a, on); });
        amiibo.view.setOnClickListener(v -> amiibo.toggle.toggle());
        card.addView(amiibo.view);
        PUi.Setting pics = new PUi.Setting(a, "", "amiibo 图像", null)
                .value("开启后会在浏览 amiibo 页面时从 GitHub 上的 AmiiboAPI (raw.githubusercontent.com) 下载其图像。关闭后则不下载图像，直接显示应用内置卡片。")
                .toggle(a, dev.peanuts.amiibo.AmiiboSwitch.pictures(a), (b, on) -> { Feel.toggled(b, on); dev.peanuts.amiibo.AmiiboSwitch.pictures(a, on); });
        pics.view.setOnClickListener(v -> pics.toggle.toggle());
        card.addView(pics.view);
        refreshRows();
    }

    private static LinearLayout smoothBox;

    private static void smoothPart(Activity a, LinearLayout box, PUi.Setting r, String key) {
        r.value(dev.peanuts.smooth.SmoothItems.of(key).line).toggle(a, PeanutsPrefs.smoothItem(a, key), (b, on) -> { Feel.toggled(b, on); PeanutsPrefs.smoothItem(a, key, on); refreshRows(); });
        r.view.setOnClickListener(v -> r.toggle.toggle());
        r.view.getChildAt(0).setVisibility(android.view.View.GONE);
        r.view.setMinimumHeight(PUi.dp(a, 52));
        r.view.setPadding(PUi.dp(a, 4), PUi.dp(a, 6), PUi.dp(a, 12), PUi.dp(a, 6));
        ((android.widget.TextView) ((LinearLayout) r.view.getChildAt(1)).getChildAt(0)).setTextSize(15);
        box.addView(r.view);
    }

    private static CharSequence companionsValue(Activity a) {
        String base = dev.peanuts.Companion.hasSecondDisplay(a)
                ? "专为单个游戏打造的副屏交互页（如地图或道具栏），可安装、更新或移除。"
                : "专为单个游戏打造的交互页（如地图或道具栏），游玩时可在旁侧同屏或游戏内菜单显示，可安装、更新或移除。";
        return PeanutsPrefs.developerReadout(a) ? PUi.joined(base, "已开启开发者调试读数（长按可关闭）") : base;
    }

    static void refreshRows() {
        Activity a = rowsOf;
        if (a == null || keysRow == null) return;
        keysRow.value(keysValue(a));
        fontsRow.value(fontsValue(a, "游戏和伴侣均需系统字体。若缺少字体，部分游戏可能无法启动。"));
        if (directNspRow != null) directNspRow.value(PeanutsPrefs.directNsp(a)
                ? "已开启：NSP 和 XCI 不生成 .nup 副本"
                : "已关闭：导入为 .nup 副本");
        if (companionsRow != null) companionsRow.value(companionsValue(a));
        if (homeViewRow != null) homeViewRow.value(HomeViews.NAMES[HomeViews.of(PeanutsPrefs.homeView(a))]);
        if (themeRow != null) themeRow.value(Themes.name(Themes.current(a)));
        if (hapticsRow != null) hapticsRow.value(PeanutsPrefs.hapticsOff(a) ? "已关闭。点击可恢复跟随系统触摸反馈设置。"
                : "跟随系统：按 Android 系统触摸反馈设置。点击可关闭应用自身的触觉反馈。");
        if (motionRow != null) motionRow.value(PeanutsPrefs.motionReduced(a) ? "减弱动效：仅保留淡入淡出和进度条动画。点击恢复跟随系统。"
                : "跟随系统：按 Android 系统动画设置。点击可切换为减弱动效。");
        if (soundsRow != null) soundsRow.value(Sounds.on(a) ? "已开启：点击操作、选择和开始游玩时播放轻柔音效。手机静音或系统关闭触摸提示音时自动静音。"
                : "已关闭。开启后将在应用与游戏内菜单中提供柔和提示音。");
        if (smoothRow != null) {
            boolean on = dev.peanuts.smooth.Smooth.on(a);
            smoothRow.value(dev.peanuts.smooth.SmoothItems.rowLine(on, dev.peanuts.smooth.Smooth.picked(a)));
            if (smoothBox != null) smoothBox.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE);
        }
        if (mixAudioRow != null) mixAudioRow.value(PeanutsPrefs.mixAudio(a)
                ? "已开启：音乐或视频可与游戏同时播放。"
                : "已关闭：启动游戏时会暂停音乐或视频播放。");
        if (devRow != null) devRow.value(dev.peanuts.smooth.DevView.on(a) ? "已开启：显示面向测试人员的提示与游戏内菜单的工程术语。点击关闭。"
                : "已关闭：隐藏测试提示，游戏内菜单使用通俗语言（日志仍保留完整记录）。点击开启。");
        if (swapRow != null) swapRow.value(PeanutsPrefs.swapScreens(a)
                ? "已开启：游戏在另一屏幕启动，伴侣留在本屏（适合外接顶部副屏），下次启动生效。点击换回。"
                : "已关闭：游戏在本屏启动，伴侣在另一屏幕显示，下次启动生效。点击切换。");
        if (tvRow != null) tvRow.value(PeanutsPrefs.tvPlay(a)
                ? "在电视上游玩：外接电视或显示器时游戏自动全屏在该屏幕上启动。点击恢复跟随系统。"
                : "跟随系统：由 Android 系统决定电视或显示器显示的内容。点击切换为在电视上游玩。");
        if (bottomRow != null) bottomRow.value(PeanutsPrefs.bottomScreen(a) ? "已开启：副屏显示当前选中的游戏及操作面板。点击交还 Android 桌面。"
                : "已关闭：浏览主页时副屏保留 Android 系统桌面。点击开启。");
        if (besideRow != null) besideRow.value(PeanutsPrefs.beside(a)
                ? "已开启：连接手柄时，游戏与伴侣将同屏并排显示。可在游戏内菜单的“排列屏幕”调整位置。"
                : "已关闭：游戏保持全屏；可通过游戏内菜单中的“伴侣”按钮临时唤出。");
        if (tvCompanionRow != null) {
            boolean play = PeanutsPrefs.tvPlay(a);
            tvCompanionRow.view.setAlpha(play ? 0.5f : 1f);
            tvCompanionRow.toggle.setEnabled(!play);
            tvCompanionRow.value(play ? "已开启“在电视上游玩”：主画面将在电视显示，伴侣留在本机。"
                    : PeanutsPrefs.tvCompanion(a) ? "已开启：在本机游玩时，连接的电视或显示器会展示双屏伴侣。"
                    : "已关闭：伴侣仅在本设备显示。");
        }
        if (gamesRow != null) {
            boolean on = PeanutsPrefs.bottomScreen(a);
            gamesRow.view.setAlpha(on ? 1f : 0.5f);
            gamesRow.value(!on ? "需先开启：请先打开“副屏显示”。"
                    : !PeanutsPrefs.bottomScreenInGames(a) ? "Android 原生：游玩时副屏保留系统桌面。点击切换为实时性能统计。"
                    : PeanutsPrefs.bottomScreenGamesPage(a).equals(PeanutsPrefs.GAMES_STATS)
                    ? "性能统计：游玩时显示帧率、帧生成时间、GPU、CPU、温度、电量与内存占用。在主屏四指轻点可显示或隐藏。点击切换为游戏封面。"
                    : "游戏封面：游玩时副屏展示当前游戏封面。在主屏四指轻点可显示或隐藏。点击改由 Android 原生接管。");
        }
        ScreensCard.refresh();
    }

    /** Rescan's row follows the scan: Library calls this when one ends */
    static void scanned() {
        if (rescanRow != null && rowsOf != null) rescanRow.value(rescanValue(rowsOf));
    }

    /** 扫描状态与结果说明：扫描时同步主页提示，完成后显示库中游戏总数 */
    private static String rescanValue(Activity a) {
        Library lib = Library.of(a);
        if (lib != null && lib.scanningNow()) { int n = PeanutsPrefs.roots(a).size(); return "正在查找 " + n + " 个文件夹…"; }
        if (!rescanAsked || lib == null) return "重新读取文件夹中的游戏与资源";
        int n = lib.gamesShown();
        return "完成：库中共有 " + n + " 款游戏，点击可重新读取文件夹。";
    }

    static CharSequence keysValue(Activity a) {
        if (!PeanutsPrefs.hasKeys(a)) return "构建游戏前必需此文件。点击选择从本人主机导出的 prod.keys。";
        return PUi.joined("已导入 prod.keys（" + PeanutsPrefs.keysFile(a).length() + " 字节）", ImporterPort.get().available() ? null : "当前构建未包含导入器");
    }

    private static String firmwareTried;

    private static void firmwareAfterAccess(Activity a) {
        String fw = PeanutsPrefs.firmwareDir(a);
        if (fw == null || !fw.startsWith("/") || fw.equals(firmwareTried) || PeanutsPrefs.hasFonts(a) || !Environment.isExternalStorageManager()) return;
        if ("正在读取固件…".equals(fontsState) || !new File(fw).exists()) return;
        firmwareTried = fw;
        extractFonts(a, fw, null);
    }

    public static void resume(Activity a) {
        if (fontsState != null && fontsState.startsWith("等待文件访问权限") && Environment.isExternalStorageManager()) fontsState = null;
        firmwareAfterAccess(a);
        LibraryFolders.resumed(a);
        SetupPage.resumed(a);
        refreshRows();
    }

    static String firmwareState() { return fontsState; }

    static CharSequence fontsValue(Activity a, String none) {
        firmwareAfterAccess(a);
        String fw = PeanutsPrefs.firmwareDir(a);
        if (fontsState != null) return fontsState;
        if (PeanutsPrefs.hasFonts(a)) return "已添加固件" + (fw != null ? "：" + fw : "");
        return fw != null ? PUi.joined(fw, "尚未成功提取") : none;
    }

    public static void pickKeys(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        PUi.add(box, PUi.body(a, KEYS_FIRMWARE_GUIDANCE), 0);
        PUi.sheet(a, "固件与密钥", box)
                .setPositiveButton("选择密钥文件", (d, w) -> pickFile(a, REQ_KEYS, "请选择你的 prod.keys"))
                .setNegativeButton("取消", null).show();
    }

    static void pickFile(Activity a, int request, String title) { pickFile(a, request, title, "*/*"); }

    private static final String[] ZIP_TYPES = {"application/zip", "application/x-zip-compressed", "application/x-zip", "multipart/x-zip", "application/octet-stream"};

    static void pickFile(Activity a, int request, String title, String mime) {
        Toast.makeText(a, title, Toast.LENGTH_LONG).show();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE);
        if ("application/zip".equals(mime)) i.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, ZIP_TYPES);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        a.startActivityForResult(i, request);
    }

    static void pickFirmwareSource(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        PUi.add(box, PUi.body(a, "请选择已解包出 NCA 文件的固件文件夹，或直接选择包含 NCA 文件的固件 .zip 压缩包。"), 0);
        PUi.add(box, PUi.body(a, KEYS_FIRMWARE_GUIDANCE), 12);
        PUi.add(box, new PUi.Setting(a, "📁", "文件夹", v -> { d[0].dismiss(); pickFolder(a, REQ_FIRMWARE, "请选择固件文件夹"); }).chevron(a).view, 12);
        PUi.add(box, new PUi.Setting(a, "🗜️", "ZIP 压缩包", v -> { d[0].dismiss(); pickFile(a, REQ_FIRMWARE_ZIP, "请选择固件 ZIP 文件", "application/zip"); }).chevron(a).view, 0);
        d[0] = PUi.sheet(a, "固件", box).setPositiveButton("取消", null).show();
    }

    static void pickFolder(Activity a, int request, String title) {
        Toast.makeText(a, title, Toast.LENGTH_LONG).show();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        a.startActivityForResult(i, request);
    }

    static void addBuildFolder(Activity a) { buildFolderFromSheet = true; LibraryFolders.pick(a, dev.peanuts.folders.FolderKinds.BUILDS, false); }

    private static boolean buildFolderFromSheet;

    public static boolean result(Activity a, int request, int result, Intent data) {
        if (BuildLogUi.result(a, request, result, data)) return true;
        if (PackImportUi.result(a, request, result, data)) return true;
        if (KitImportUi.result(a, request, result, data)) return true;
        if (dev.peanuts.mods.CheatImportUi.result(a, request, result, data)) return true;
        if (request == ThemePage.REQUEST) { if (result == Activity.RESULT_OK) ThemePage.recreate(a); return true; }
        if (GamePictures.result(a, request, result, data)) return true;
        if (dev.nxnative.android.CheatsBridge.result(a, request, result, data)) return true;
        if (dev.peanuts.amiibo.AmiiboPage.result(a, request, result, data)) return true;
        dev.peanuts.folders.FolderKind kind = dev.peanuts.folders.FolderKinds.ofRequest(request);
        if (kind != null) {
            boolean none = result != Activity.RESULT_OK || data == null || data.getData() == null;
            String p = none ? null : Upstream.treeToPath(data.getData());
            boolean sheet = buildFolderFromSheet && kind == dev.peanuts.folders.FolderKinds.BUILDS;
            buildFolderFromSheet = false;
            LibraryFolders.picked(a, kind, p, none);
            if (sheet && p != null && GameSheet.current != null) GameSheet.current.chooseBuildFolder(dev.peanuts.folders.FolderList.clean(p));
            return true;
        }
        if (request < REQ_KEYS || request > REQ_MOD_ZIP) return false;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        Uri u = data.getData();
        if (request == REQ_KEYS) { copyKeys(a, u); return true; }
        if (request == REQ_FIRMWARE_ZIP) { pickedFirmwareZip(a, u); return true; }
        if (request == REQ_MOD_FOLDER) { dev.peanuts.settings.ModsSection.pickedFolder(a, u); return true; }
        if (request == REQ_MOD_ZIP) { dev.peanuts.settings.ModsSection.pickedZip(a, u, displayName(a, u)); return true; }
        if (request == REQ_SHEET_UPDATE || request == REQ_SHEET_DLC) {
            String p = Upstream.documentToPath(u);
            if (p == null || !new File(p).isFile()) { error(a, "请从手机本地存储中选择该文件（不要从“最近”或云盘选取），以便应用通过路径打开。"); return true; }
            if (GameSheet.current != null) GameSheet.current.picked(request, new File(p));
            return true;
        }
        String p = Upstream.treeToPath(u);
        if (p == null) { error(a, "该文件夹不在手机本地存储中（可能是云盘目录）。请选择内置存储或 SD 卡中的文件夹。"); return true; }
        switch (request) {
            case REQ_FIRMWARE:
                PeanutsPrefs.firmwareDir(a, p);
                if (Environment.isExternalStorageManager()) extractFonts(a, p, null);
                else { firmwareTried = null; fontsState = "等待文件访问权限：授予“所有文件访问权限”后，系统将自动读取固件。"; }
                break;
            default: return true;
        }
        if (!Environment.isExternalStorageManager()) askAccess(a, "应用需要“所有文件访问权限”才能读取 " + p + "。请授予权限后返回。");
        refreshRows();
        Library.changed(a);
        return true;
    }

    static void askAlarms(Activity a) {
        if (dev.peanuts.build.BuildPipeline.exactAlarms(a)) return;
        new AlertDialog.Builder(a).setTitle("允许闹钟与提醒权限")
                .setMessage("夜间自动构建需要设置 " + dev.peanuts.build.BuildQueue.NIGHT_FROM + ":00 的定时唤醒以便按时开工。请允许“闹钟和提醒”权限，否则系统可能会在夜间挂起前提前终止后台等待。")
                .setPositiveButton("前往设置", (d, w) -> {
                    try { a.startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + a.getPackageName()))); }
                    catch (RuntimeException e) { Toast.makeText(a, "当前系统未提供“闹钟和提醒”设置页", Toast.LENGTH_LONG).show(); }
                }).setNegativeButton("稍后", null).show();
    }

    static void askAccess(Activity a, String why) {
        new AlertDialog.Builder(a).setTitle("允许文件访问").setMessage(why).setPositiveButton("前往设置", (d, w) -> openAccessSettings(a)).setNegativeButton("稍后", null).show();
    }

    static void openAccessSettings(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            a.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    private static void copyKeys(Activity a, Uri u) {
        File out = PeanutsPrefs.keysFile(a);
        out.getParentFile().mkdirs();
        File tmp = new File(out.getPath() + "." + System.nanoTime() + ".tmp");
        ImporterPort imp = ImporterPort.get();
        new Thread(() -> {
            try (InputStream in = a.getContentResolver().openInputStream(u); OutputStream o = new FileOutputStream(tmp)) {
                if (in == null) throw new IOException("未选中有效文件");
                byte[] buf = new byte[65536]; int n; long total = 0;
                while ((n = in.read(buf)) > 0) { o.write(buf, 0, n); total += n; if (total > 1 << 20) throw new IOException("文件过大，不像有效的 prod.keys"); }
            } catch (IOException | SecurityException e) { tmp.delete(); String why = "keys: " + e.getMessage(); UI.post(() -> keysRefused(a, why)); return; }
            if (!imp.available()) {
                boolean moved = tmp.renameTo(out);
                if (!moved) tmp.delete();
                UI.post(() -> {
                    if (!moved) { error(a, "无法将密钥保存到 " + out); return; }
                    SetupPage.keysRejected = false;
                    keysLanded(a);
                });
                return;
            }
            int r = imp.keys(tmp.getPath());
            String err = imp.lastError();
            boolean placed = r == 0 && tmp.renameTo(out);
            if (!placed) {
                tmp.delete();
                ImporterPort.Holder.KEYS_OK = false;
                ImporterPort.ensureKeys(a);
            } else ImporterPort.Holder.KEYS_OK = true;
            UI.post(() -> {
                if (!placed) { keysRefused(a, "keys refused by the importer: " + err); return; }
                SetupPage.keysRejected = false;
                Haptics.play(a.getWindow().getDecorView(), Haptics.Word.CLICK);
                Toast.makeText(a, "密钥已加载", Toast.LENGTH_LONG).show();
                keysLanded(a);
            });
        }, "peanuts-keys").start();
    }

    private static void keysRefused(Activity a, String why) {
        android.util.Log.w("peanuts", why);
        if (SetupPage.needed(a)) { SetupPage.keysRejected = true; Haptics.play(a.getWindow().getDecorView(), Haptics.Word.REJECT); keysLanded(a); return; }
        error(a, "该文件不是应用可识别的 prod.keys，原有密钥未被修改。请选择与你固件版本一致的主机 prod.keys。");
    }

    private static void keysLanded(Activity a) {
        if (PeanutsPrefs.hasKeys(a) && fontsState != null && fontsState.startsWith("未能添加固件：请先添加")) { fontsState = null; firmwareTried = null; }
        firmwareAfterAccess(a);
        refreshRows();
        if (GameSheet.current != null) GameSheet.current.keysChanged();
        Library.changed(a);
    }

    private static void extractFonts(Activity a, String source, File deleteAfter) {
        ImporterPort imp = ImporterPort.get();
        if (!imp.available()) {
            fontsState = "当前构建未包含导入器，将在包含导入器的构建中读取固件。";
            refreshRows();
            if (deleteAfter != null) deleteAfter.delete();
            return;
        }
        fontsState = "正在读取固件…";
        refreshRows();
        File out = PeanutsPrefs.fontsDir(a);
        out.mkdirs();
        new Thread(() -> {
            if (!ImporterPort.ensureKeys(a)) {
                if (deleteAfter != null) deleteAfter.delete();
                UI.post(() -> { fontsState = "未能添加固件：请先添加你的 prod.keys（上方的“密钥”行）。添加密钥后将自动尝试读取，若未生效请重新选择固件。"; fontsLanded(a); });
                return;
            }
            int r = imp.firmwareFonts(source, out.getPath());
            String err = imp.lastError();
            if (r == 0) PeanutsPrefs.firmwareRead(a, FIRMWARE_READ);
            if (deleteAfter != null) deleteAfter.delete();
            UI.post(() -> { fontsState = r == 0 ? null : "未能添加固件：" + err
                    + "\n" + KEYS_FIRMWARE_GUIDANCE; fontsLanded(a); });
        }, "peanuts-fonts").start();
    }

    private static boolean triedMoreFonts;
    static final int FIRMWARE_READ = 3;

    public static void addMissingFonts(Activity a) {
        if (triedMoreFonts) return;
        triedMoreFonts = true;
        if (PeanutsPrefs.firmwareRead(a) >= FIRMWARE_READ) return;
        File d = PeanutsPrefs.fontsDir(a);
        String src = PeanutsPrefs.firmwareDir(a);
        boolean haveAll = new File(d, "cjk_sc.ttf").isFile() && new File(PeanutsPrefs.miiModelDir(a), "ShapeHigh.dat").isFile()
                && dev.peanuts.users.FirmwarePictures.dir(a).isDirectory();
        if (src == null || !new File(d, "standard.ttf").isFile() || haveAll || !src.startsWith("/") || !new File(src).exists()) return;
        extractFonts(a, src, null);
    }

    private static void fontsLanded(Activity a) {
        refreshRows();
        if (GameSheet.current != null) GameSheet.current.keysChanged();
        Library.changed(a);
    }

    private static void pickedFirmwareZip(Activity a, Uri u) {
        String local = Upstream.documentToPath(u);
        if (local != null && new File(local).isFile()) {
            PeanutsPrefs.firmwareDir(a, local);
            extractFonts(a, local, null);
            return;
        }
        fontsState = "正在复制固件压缩包…";
        refreshRows();
        new Thread(() -> {
            File tmp = new File(a.getCacheDir(), "firmware_import.zip");
            long size = sizeOf(a, u);   // 0: the provider does not say
            try (InputStream in = a.getContentResolver().openInputStream(u); OutputStream o = new FileOutputStream(tmp)) {
                if (in == null) throw new IOException("未选中有效文件");
                byte[] buf = new byte[1 << 20]; int n; long total = 0, shown = 0;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n); total += n;
                    if (total > 8L << 30) throw new IOException("文件过大，不像固件 ZIP 压缩包");
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - shown >= 500) {
                        shown = now;
                        String line = "正在复制固件压缩包，" + (total >> 20) + (size > 0 ? " / " + (size >> 20) : "") + " MB";
                        UI.post(() -> { if (fontsState != null && fontsState.startsWith("正在复制固件压缩包")) { fontsState = line; refreshRows(); } });
                    }
                }
            } catch (IOException | RuntimeException e) {
                tmp.delete();
                UI.post(() -> { fontsState = "未能添加固件：无法复制压缩包（" + e.getMessage() + "）"; refreshRows(); });
                return;
            }
            String name = displayName(a, u);
            UI.post(() -> { PeanutsPrefs.firmwareDir(a, name != null ? name : "固件 ZIP"); extractFonts(a, tmp.getPath(), tmp); });
        }, "peanuts-firmware-copy").start();
    }

    /** The picked file's size from its provider, 0 when it does not say */
    private static long sizeOf(Activity a, Uri u) {
        try (android.database.Cursor c = a.getContentResolver().query(u, new String[] {android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return Math.max(0, c.getLong(0));
        } catch (Exception ignored) { /* no size: the line counts up without one */ }
        return 0;
    }

    private static String displayName(Activity a, Uri u) {
        try (android.database.Cursor c = a.getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) { }
        return null;
    }

    static void freeUpSpace(Activity a) {
        java.util.Set<String> protectedDirect = new java.util.HashSet<>();
        for (LibraryScanner.Title t : Library.titlesNow()) {
            if (t.base != null && t.base.isDirect()) protectedDirect.addAll(dev.peanuts.build.NspDirect.referencedFiles(t.base.file));
        }
        java.util.List<LibraryScanner.Title> ready = new java.util.ArrayList<>();
        for (LibraryScanner.Title t : Library.titlesNow()) {
            if (t.status != LibraryScanner.Status.READY || t.base == null || !t.base.isNup() || !t.base.file.isFile() || t.base.file.length() == 0) continue;
            for (LibraryScanner.Source s : t.originals) {
                if (s.file.isFile() && !protectedDirect.contains(dev.peanuts.build.NspDirect.canon(s.file))) { ready.add(t); break; }
            }
        }
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(PUi.dp(a, 20), PUi.dp(a, 4), PUi.dp(a, 20), 0);
        AlertDialog[] d = new AlertDialog[1];
        if (ready.isEmpty()) PUi.add(box, PUi.small(a, "没有可清理的项目：当前没有同时存在原始转储文件的已构建游戏（或者游戏库仍在扫描中）。"), 0);
        else PUi.add(box, PUi.small(a, "这些游戏已完成构建，无需保留原始安装包/转储文件即可正常游玩与重新构建。若日后计划应用新的游戏更新补丁，请保留原始文件：更新补丁只能对原始文件生效。"), 8);
        for (LibraryScanner.Title t : ready) {
            for (LibraryScanner.Source s : t.originals) {
                if (!s.file.isFile() || protectedDirect.contains(dev.peanuts.build.NspDirect.canon(s.file))) continue;
                File f = s.file;
                String size = String.format(java.util.Locale.ROOT, "%.1f GB", f.length() / 1e9);
                PUi.Setting[] row = new PUi.Setting[1];
                row[0] = new PUi.Setting(a, "🗑️", t.name.isEmpty() ? t.titleId : t.name, v -> PUi.confirmDanger(a, "删除原始游戏文件？",
                        "即将删除 " + f.getName() + "（" + size + "）。" + (t.name.isEmpty() ? "该游戏" : t.name) + "仍可从已构建版本继续游玩并保留存档。若以后需应用新版本更新，需要重新提供此文件。", "删除", () -> {
                            row[0].value("正在删除 " + f.getName() + "…");
                            row[0].view.setEnabled(false);
                            row[0].view.setAlpha(0.6f);
                            new Thread(() -> {
                            LibraryScanner.icon(a, t);
                            boolean ok = f.isFile() && t.base.file.isFile() && t.base.file.length() > 0 && f.delete();
                            UI.post(() -> {
                                if (a.isFinishing() || a.isDestroyed()) return;
                                Toast.makeText(a, ok ? "已删除 " + f.getName() + "，释放 " + size : "未能删除 " + f.getName(), Toast.LENGTH_LONG).show();
                                if (d[0] != null) d[0].dismiss();
                                Library.rescan(a);
                            });
                        }, "peanuts-free-space").start();
                        }))
                        .value(PUi.joined("原始文件 " + size, f.getName()));
                box.addView(row[0].view);
            }
        }
        d[0] = PUi.sheet(a, "释放空间", box).setPositiveButton("完成", null).show();
    }

    static void error(Activity a, String msg) { if (a.isFinishing() || a.isDestroyed()) return; Haptics.play(a.getWindow().getDecorView(), Haptics.Word.REJECT); new AlertDialog.Builder(a).setTitle("游戏库").setMessage(msg).setPositiveButton("确定", null).show(); }
}
