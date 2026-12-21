from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]

def test_shipped_sources_have_no_removed_server_or_probe_wiring():
    paths = [ROOT / 'android/app/src/main/java', ROOT / 'dm/peanuts']
    banned = ('CoopMenu', 'CoopClient', 'coop_probe', 'probe_enabled', 'coop_state.json', '[coop-probe]')
    for base in paths:
        for file in base.rglob('*'):
            if file.is_file() and file.suffix in {'.java', '.c', '.cpp', '.h', '.S'}:
                text = file.read_text(errors='ignore')
                for token in banned:
                    assert token not in text, f'{token} remains in {file.relative_to(ROOT)}'

def test_players_copy_is_reached_by_actual_text_helper():
    ui = (ROOT / 'android/app/src/main/java/dev/peanuts/ui/UiZh.java').read_text()
    tab = (ROOT / 'android/app/src/main/java/dev/peanuts/ingame/PlayersTab.java').read_text()
    listing = (ROOT / 'android/app/src/main/java/dev/peanuts/ingame/PlayersList.java').read_text()
    assert 't.setText(UiZh.text(s))' in tab
    for pair in ['"No name", "未命名"', '"Host", "房主"', '"Joined just now", "刚刚加入"']:
        assert pair in ui
    assert 'PlayersList.heading(r)' in tab and 'UiZh.text' in tab
    assert '"You left the room."' in listing
