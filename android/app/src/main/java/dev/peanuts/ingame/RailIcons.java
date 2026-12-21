package dev.peanuts.ingame;

/** Icon resource names for the quick-menu rail. Keep aliases for the localized tab labels used by the launcher. */
public final class RailIcons {
    private RailIcons() {}

    public static String iconOf(String tab) {
        if (tab == null) return "settings";
        switch (tab) {
            case "Peanuts": return "peanut";
            case "Performance": case "性能": return "bolt";
            case "Display": case "显示": return "display";
            case "Cheats": case "金手指": return "cheats";
            case "Mods": case "模组": return "mods";
            case "Controls": case "控制": return "controller";
            case "amiibo": return "amiibo";
            case "Players": case "玩家": return "players";
            case "General": case "通用": return "settings";
            default: return "settings";
        }
    }
}
