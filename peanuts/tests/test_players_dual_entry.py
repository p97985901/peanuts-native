from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def test_players_page_has_server_coop_but_no_controller_button_mapping():
    src = (ROOT / "android/app/src/main/java/dev/peanuts/ingame/PlayersTab.java").read_text()
    assert 'coop.setTag("coop:menu")' in src
    assert '打开服务器联机菜单' in src and 'CoopMenu.show(c)' in src
    assert '手柄按键配置' not in src
    assert '打开手柄按键配置' not in src
    assert 'coop.setFocusable(true)' in src and 'coop.setClickable(true)' in src


def test_rail_keeps_players_and_controller_as_distinct_bottom_entries():
    mods = (ROOT / "android/app/src/main/java/dev/nxnative/android/ModsPanel.java").read_text()
    icons = (ROOT / "android/app/src/main/java/dev/peanuts/ingame/RailIcons.java").read_text()
    rail = (ROOT / "android/app/src/main/java/dev/peanuts/ingame/Rail.java").read_text()
    panel = (ROOT / "android/app/src/main/java/dev/nxnative/android/SidePanel.java").read_text()
    assert 'names.add(PLAYERS)' in mods and 'names.add("控制")' in mods
    assert mods.index('names.add("通用")') < mods.index('names.add("控制")')
    assert 'SidePanel.TAB_GENERAL = names.indexOf("通用")' in mods
    assert 'case "Controls": case "控制": return "controller"' in icons
    assert 'case "Players": case "玩家": return "players"' in icons
    assert 'private final ScrollView tabScroll' in rail
    assert 'tabScroll.setClipToPadding(false)' in rail and 'tabs.setClipChildren(false)' in rail
    assert 'tabs.addView(item, lp)' in rail
    assert 'tabScroll.scrollTo(0, max)' in rail
    assert 'int top = Math.max(0, tabScroll.getHeight() - (natural - lp.topMargin))' in rail
    assert 'item.addView(ic, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))' in rail
    assert 'return Look.dp(c, gameItem != null || names.length > 6 ? 46 : 50)' in rail
    assert 'int max = Math.max(0, tabs.getHeight() - tabScroll.getHeight())' in rail
    assert 'if (tab == TAB_CONTROLS) { controls(); return; }' in panel
    controls = panel[panel.index('private void controls()'):panel.index('private void cheatRows()')]
    assert 'rows.controls(box)' in controls
    assert "rumble" in controls.lower() and "vibration" in controls.lower()
    assert 'Button mapping' in panel
    touch = (ROOT / "android/app/src/main/java/dev/nxnative/android/TouchControls.java").read_text()
    assert 'static final String[] MODE_NAMES = {"Auto", "On", "Off"}' in touch
    assert 'ed.setText(dev.peanuts.ui.UiZh.text("Edit layout"))' in touch
    assert 'controlRows(Context ctx, LinearLayout box)' in touch
