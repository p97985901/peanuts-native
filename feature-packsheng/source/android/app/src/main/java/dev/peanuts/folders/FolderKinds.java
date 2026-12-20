package dev.peanuts.folders;

import android.app.Activity;
import android.content.Context;

import dev.peanuts.PeanutsPrefs;
import dev.peanuts.launch.FrontendFolder;
import dev.peanuts.ui.PUi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 所有类型的文件夹，按“设置 › 游戏库”中的顺序排列（支持添加多个）。选择器请求码保持与旧版一致
 * （LibrarySettings: 61 游戏文件夹、62 更新与 DLC 文件夹、68 构建文件夹），以确保应用更新后打开的文件夹选择仍能正确返回。
 */
public final class FolderKinds {
    private FolderKinds() {}

    public static final FolderKind GAMES = new FolderKind("games", "游戏文件夹", "游戏", "folder-games",
            "支持 NSP、NSZ、XCI、XCZ、.nup 文件及解包目录",
            "应用会在主页显示该目录中的所有游戏。",
            "请选择存放游戏的文件夹", 61, 0, false,
            new FolderKind.Store() {
                @Override public List<String> read(android.content.Context c) { return PeanutsPrefs.gameDirs(c); }
                @Override public void write(android.content.Context c, List<String> dirs) { PeanutsPrefs.gameDirs(c, dirs); }
            }, null);

    public static final FolderKind ADDONS = new FolderKind("addons", "更新与 DLC 文件夹", "更新与 DLC", "addons",
            "按 Title ID 自动匹配对应游戏",
            "其中的更新和 DLC 会按 Title ID 自动匹配到对应游戏。",
            "请选择存放更新或 DLC 的文件夹", 62, 0, false,
            new FolderKind.Store() {
                @Override public List<String> read(android.content.Context c) { return PeanutsPrefs.addonDirs(c); }
                @Override public void write(android.content.Context c, List<String> dirs) { PeanutsPrefs.addonDirs(c, dirs); }
            }, null);

    public static final FolderKind BUILDS = new FolderKind("builds", "构建文件夹", "构建输出", "folder-build",
            "存放新构建的目录，每个游戏一个文件夹",
            "新构建默认保存在主构建目录，也可在游戏详情页单独指定。",
            "请选择构建输出文件夹", 68, 0, true,
            new FolderKind.Store() {
                @Override public List<String> read(android.content.Context c) { return PeanutsPrefs.buildDirs(c); }
                @Override public void write(android.content.Context c, List<String> dirs) { PeanutsPrefs.buildDirs(c, dirs); }
            }, null);

    /** 前端图片目录（ES-DE、Cocoon 等）：各游戏的封面和横幅将从此读取，游戏选项 › 图片仍可单独指定 */
    public static final FolderKind MEDIA = new FolderKind("media", "前端图片文件夹", "前端图片", "picture",
            "读取 ES-DE、Cocoon 等前端刮削的封面与横幅图片",
            "各游戏会使用前端已刮削到此目录的封面与横幅。应用仅复制图片，不会修改此目录。",
            "请选择前端的 downloaded_media 文件夹", 75, 0, false,
            new FolderKind.Store() {
                @Override public List<String> read(android.content.Context c) { return PeanutsPrefs.mediaDirs(c); }
                @Override public void write(android.content.Context c, List<String> dirs) { PeanutsPrefs.mediaDirs(c, dirs); }
            },
            new FolderKind.Hooks() {
                @Override public CharSequence state(android.content.Context c, String path) {
                    String l = FrontendMedia.layout(FrontendMedia.systemDir(new java.io.File(path)));
                    if (l != null) return l;
                    return android.os.Environment.isExternalStorageManager() ? "其中未找到适用于 Switch 的 ES-DE 或 Cocoon 图片" : "请授予所有文件访问权限以读取该目录";
                }
            });

    /**
     * 前端导出目录（FrontendFolder）：在其中为每个已就绪的游戏维护一个小型入口文件，供 Cocoon 等前端列出并直接启动。
     */
    public static final FolderKind FRONTEND = new FolderKind("frontend", "前端导出文件夹", "前端导出", "external",
            "为每个就绪的游戏生成一个小型入口文件，供 Cocoon 等前端列出并启动。",
            "每个就绪的游戏都会在此处生成对应名称的小型入口文件，Cocoon 等前端可直接显示并由此启动游戏。应用会自动更新且仅修改自身写入的文件。",
            "请选择前端用于扫描游戏的文件夹", 74, 1, false,
            new FolderKind.Store() {
                @Override public List<String> read(Context c) {
                    String d = PeanutsPrefs.frontendDir(c);
                    List<String> dirs = new ArrayList<>();
                    if (d != null) dirs.add(d);
                    return dirs;
                }
                @Override public void write(Context c, List<String> dirs) { FrontendFolder.set(c, dirs.isEmpty() ? null : dirs.get(0), null); }
            },
            new FolderKind.Hooks() {
                @Override public void removing(Activity a, String path, Runnable remove) {
                    PUi.confirmDanger(a, "关闭前端导出文件夹？", "应用会移除写入到 " + path + " 中的入口文件，前端下次重新扫描后将不再列出这些游戏。你的游戏本体、构建和存档都会保留。",
                            "关闭", remove);
                }
                @Override public CharSequence state(Context c, String path) { return FrontendFolder.state(c); }
                @Override public String removeLabel() { return "关闭"; }
                @Override public CharSequence removeNote() { return "关闭只会删除应用写入该文件夹的入口文件。你的游戏、构建和存档均会保留。"; }
                @Override public CharSequence sheetLine(Context c, String path) { return FRONTEND.about; }
                @Override public void rows(Activity a, Runnable refresh) { FrontendFolder.onRun(refresh); }
                @Override public void resumed(Activity a) { FrontendFolder.resumed(a); }
                @Override public CharSequence accessNeed(String path) { return "应用需要“所有文件访问权限”才能向 " + path + " 写入入口文件。请开启权限后返回。"; }
            });

    public static final List<FolderKind> ALL = Collections.unmodifiableList(Arrays.asList(GAMES, ADDONS, BUILDS, MEDIA, FRONTEND));

    /** 按键名获取对应类型 */
    public static FolderKind of(String key) {
        for (FolderKind k : ALL) if (k.key.equals(key)) return k;
        return null;
    }

    /** 按请求码获取对应类型 */
    public static FolderKind ofRequest(int request) {
        for (FolderKind k : ALL) if (k.request == request) return k;
        return null;
    }
}
