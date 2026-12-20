package dev.peanuts.ui;

/**
 * What About › Credits and Licenses list, with where each opens (its GitHub page or its notice). The README's credits are the source: the makers of the
 * three projects Peanuts Native stands on, up to ten of its contributors, and the notices of android/NOTICE.md and
 * dm/third_party/README.md for the parts the app carries. peanuts/tests/test_peanuts_cracked.py checks the contributors against peanuts/contributors.tsv.
 */
final class AboutData {
    private AboutData() {}

    static final String REPO = "https://github.com/igawa6/peanuts-native";
    static final String CONTRIBUTORS = REPO + "/graphs/contributors";

    /** The makers: name, project, page */
    static final String[][] MADE_BY = {
            {"igawa6", "星战花生", "https://github.com/igawa6"},
            {"moceure", "Banana Native", "https://git.eden-emu.dev/moceure"},
            {"seedds", "nxnative", "https://github.com/seedds"},
    };

    /** The contributors named on the page, ten at most, from peanuts/contributors.tsv; "Everyone on GitHub" has the rest */
    static final String[] CONTRIBUTED = {"davdxpx", "intermission88", "tapionallanaire", "g0giberry", "rossmessing", "zeedif", "Alliance-Sky", "Sed-El"};   // PEANUTS: peanuts/contributors.tsv

    /** Built on: name, what it is, its license, its page */
    static final String[][] BUILT_ON = {
            {"Banana Native", "moceure", "GPL-3.0-or-later", "https://git.eden-emu.dev/moceure/BananaNative"},
            {"nxnative", "seedds", "MIT", "https://github.com/seedds/nxnative"},
            {"Eden Duo", "副屏伴侣运行时", "查看声明", "https://github.com/igawa6/eden-duo"},
            {"全部声明", "本应用的开源许可声明", "阅读", REPO + "/blob/main/android/NOTICE.md"},
    };

    /** In the app: name, what it does here, its license, its notice */
    static final String[][] THIRD_PARTY = {
            {"帧生成", "源自 Eden 与 lsfg-vk", "GPL-3.0-or-later", REPO + "/blob/main/android/NOTICE.md"},
            {"FidelityFX FSR 1", "FSR 画面缩放器", "MIT", REPO + "/blob/main/dm/third_party/README.md"},
            {"libadrenotools", "加载自定义 GPU 驱动", "BSD-2", REPO + "/blob/main/dm/third_party/README.md"},
            {"Zstandard", "解压着色器库", "BSD", REPO + "/blob/main/dm/third_party/README.md"},
            {"Noto Sans", "游戏回退字体", "OFL-1.1", REPO + "/blob/main/dm/third_party/README.md"},
            {"Ryujinx", "着色器转译与默认 Mii 资源", "MIT", REPO + "/blob/main/dm/third_party/README.md"},
            {"nx2android", "部分适配修复", "MIT", "https://github.com/shirai91/nx2android"},
            {"vee", "Mii 配色与面部布局", "MIT", "https://github.com/j0lol/vee"},
            {"bcdec", "解压 Mii 部件纹理", "MIT", "https://github.com/iOrange/bcdec"},
            {"AmiiboAPI", "全部 amiibo 名称、用途与图像", "MIT", "https://github.com/N3evin/AmiiboAPI"},
            {"ACNH 60 FPS + SpeedFix", "tmouh 的集合啦动物森友会 60 FPS 补丁", "CC BY-NC 4.0", "https://github.com/tmouh/acnh-60fps"},
    };
}
