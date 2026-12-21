"""Cross-APK visual contract: read-only theme sharing, real wallpaper transparency."""
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = '{http://schemas.android.com/apk/res/android}'

class WallpaperThemeBridgeTest(unittest.TestCase):
    def test_wallpaper_window_really_shows_system_wallpaper(self):
        styles = ET.parse(ROOT / 'wallpaper/src/main/res/values/styles.xml')
        items = {i.attrib['name']: i.text for i in styles.findall('.//style/item')}
        self.assertEqual('true', items.get('android:windowShowWallpaper'))
        self.assertEqual('@android:color/transparent', items.get('android:windowBackground'))

    def test_activity_uses_elysium_surfaces_not_opaque_page(self):
        source = (ROOT / 'wallpaper/src/main/java/com/tmwrath/elysiumwallpaper/WallpaperSettingsActivity.kt').read_text()
        self.assertIn('setBackgroundColor(uiTheme.overlay)', source)
        self.assertNotIn('setBackgroundColor(0xff0d0d0d.toInt())', source)
        self.assertIn('uiTheme.accent', source)
        self.assertIn('showDesign(it, false)', source)  # Theme refresh preserves unsaved drafts.

    def test_provider_is_read_only_and_exposes_only_theme(self):
        path = ROOT / 'app/src/main/java/com/tmwrath/elysiumhome/CompanionThemeProvider.kt'
        self.assertTrue(path.exists(), 'Missing read-only theme provider')
        source = path.read_text()
        self.assertIn('callingPackage != "com.tmwrath.tmw"', source)
        self.assertIn('SharedPreferencesWorkspaceRepository', source)
        self.assertNotIn('.all', source)
        self.assertNotIn('.edit()', source)
        self.assertIn('UnsupportedOperationException', source)
        manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
        providers = manifest.findall('.//provider')
        self.assertTrue(any(p.get(ANDROID+'authorities') == 'com.tmwrath.elysiumhome.theme' for p in providers))

    def test_client_has_standalone_fallback_and_elysium_opacities(self):
        path = ROOT / 'wallpaper/src/main/java/com/tmwrath/elysiumwallpaper/WallpaperUiTheme.kt'
        self.assertTrue(path.exists(), 'Missing companion theme consumer')
        source = path.read_text()
        self.assertIn('runCatching', source)
        self.assertIn('surfaceColor(205, 0.05f)', source)
        self.assertIn('surfaceColor(210, 0.09f)', source)
        self.assertIn('surfaceColor(236, 0.07f)', source)
        self.assertIn('com.tmwrath.elysiumhome.theme', source)

if __name__ == '__main__': unittest.main()
