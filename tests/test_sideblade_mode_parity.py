#!/usr/bin/env python3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SIDE = ROOT / "app/src/main/java/com/tmwrath/elysiumhome/SidebladeService.kt"
MAIN = ROOT / "app/src/main/java/com/tmwrath/elysiumhome/MainActivity.kt"


def test_sideblade_has_no_toast_notifications():
    source = SIDE.read_text()
    assert "Toast.makeText" not in source
    assert "android.widget.Toast" not in source


def test_sideblade_consumes_launcher_mode_presentation():
    source = SIDE.read_text()
    assert 'SidebladePresentationPolicy.forLauncherMode(prefs.getString("launcher_mode", "normal"))' in source
    assert 'key == "launcher_mode"' in source
    assert "presentation.showAppIcons" in source
    assert "presentation.showAppSubtitles" in source
    assert "presentation.showFavoriteLabels" in source


def test_simple_app_menu_routes_app_info():
    source = MAIN.read_text()
    assert "SimpleAppActionPolicy.actions(systemApp)" in source
    assert 'SimpleAppAction.APP_INFO -> "App info" to { openAppInfo(entry) }' in source
