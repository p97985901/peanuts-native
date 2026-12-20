package dev.nxnative.android;

import java.util.List;

/**
 * A game whose file or folder is gone (deleted, moved, renamed; for a .nup used where it is, also its permission taken back): what the card and the readiness check
 * say, and picking it again, which links the card to the new file when it holds the same game, so its pack, settings and saves (all kept by title ID or by the
 * card) stay. No Android classes: GameFileJvmTest checks it.
 */
final class GameFile {
    private GameFile() {}

    /** The card's and the readiness check's sentence */
    static String goneText(String name) { return "游戏文件已丢失：" + name + "。请重新选择文件，或移除该游戏。"; }

    /**
     * Whether a game read by its path is gone: nothing there, while the app may read where it was (All files access, or the game in app storage). Without access
     * nothing can be told (the card asks for access instead)
     */
    static boolean gone(boolean exists, boolean readable) { return readable && !exists; }

    /** Why the picked file cannot take the card's place, in a sentence; null when it can (the same title ID) */
    static String relinkProblem(String cardTitle, String cardName, String pickedTitle, String pickedName) {
        if (pickedTitle == null) return pickedName + " 不是本应用可读取的游戏文件。";
        if (!pickedTitle.equalsIgnoreCase(cardTitle))
            return pickedName + " 属于另一款游戏（" + pickedTitle + "），而非 " + cardName + "（" + cardTitle + "）。请选择 " + cardName + " 对应的文件，或通过“添加游戏”新增。";
        return null;
    }

    /**
     * The pack folder a card should use when the one it remembers is gone (deleted, moved): null while it is there (nothing changes), else the pack the usual search
     * found (the app's packs/&lt;id&gt; first, Folders.packFor), else the app's packs/&lt;id&gt;, where Prepare and Import pack… put one. Never the folder that is gone
     */
    static String packFix(String remembered, boolean there, String found, String appPack) {
        if (there) return null;
        if (found != null && !found.equals(remembered)) return found;
        return appPack.equals(remembered) ? null : appPack;
    }

    /** The card's and Play's sentence for a picked save folder that is gone */
    static String saveGoneText(String name) { return "存档文件夹 " + name + " 已丢失。请改用应用内部存档，或重新选择该文件夹。"; }

    /**
     * Whether a picked save folder (Folders, folder_save_&lt;id&gt;) is gone: picked, not there, where the app may look (All files access, or app storage). A gone
     * folder is never made again by itself: the next start would play a new empty save in it
     */
    static boolean saveGone(String picked, boolean exists, boolean readable) { return picked != null && readable && !exists; }

    /** The index of the card with this game path, -1 when none */
    static <T extends GameList.View> int index(List<T> list, String gameDir) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).gameDir().equals(gameDir)) return i;
        return -1;
    }
}
