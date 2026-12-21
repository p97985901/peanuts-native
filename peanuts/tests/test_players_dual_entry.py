from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def test_players_page_keeps_button_mapping_and_coop_as_separate_actions():
    src = (ROOT / "android/app/src/main/java/dev/peanuts/ingame/PlayersTab.java").read_text()
    assert 'mapping.setTag("coop:button-mapping")' in src
    assert 'openPlayerButtonMapping((android.app.Activity) c)' in src
    assert 'coop.setTag("coop:menu")' in src
    assert src.index('add(mapping);') < src.index('add(coop);')
    assert 'mapping.setFocusable(true)' in src and 'mapping.setClickable(true)' in src
    assert 'coop.setFocusable(true)' in src and 'coop.setClickable(true)' in src


def test_player_button_mapping_routes_to_existing_per_game_editor():
    src = (ROOT / "android/app/src/main/java/dev/nxnative/android/InGamePanel.java").read_text()
    assert 'PadMapUi.forGame(activity, game.game(), () -> {});' in src
