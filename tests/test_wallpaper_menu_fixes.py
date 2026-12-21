import unittest
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/tmwrath/elysiumhome'
class RegressionTest(unittest.TestCase):
    def test_wallpaper_metadata_requested(self):
        source = (ROOT / 'NativeWallpaperActivity.kt').read_text()
        self.assertIn('Intent(WallpaperService.SERVICE_INTERFACE), android.content.pm.PackageManager.GET_META_DATA', source)
    def test_main_wallpaper_settings_request_service_metadata(self):
        source = (ROOT / 'MainActivity.kt').read_text()
        section = source.split('addSettingsSection(list, "Installed live wallpapers")')[1].split('private fun applyNativeWallpaperImage')[0]
        self.assertIn('Intent(android.service.wallpaper.WallpaperService.SERVICE_INTERFACE), PackageManager.GET_META_DATA', section)
        self.assertIn('WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, info.component', section)

    def test_installed_wallpaper_is_one_row_with_optional_settings_action(self):
        source = (ROOT / 'MainActivity.kt').read_text()
        section = source.split('private fun buildNativeWallpaperSettingsUi()')[1].split('private fun applyNativeWallpaperImage')[0]
        self.assertNotIn('addSettingsSection(list, "T.M. Wrath")', section)
        self.assertNotIn('"$name settings"', section)
        self.assertIn('wallpaperProviderRow(', section)
        self.assertIn('settingsAction = info.settingsActivity?.let', section)
        self.assertIn('setOnClickListener { previewAction() }', source)
        self.assertIn('contentDescription = "Open $title settings"', source)

    def test_wallpaper_service_visibility_is_declared(self):
        import xml.etree.ElementTree as ET
        manifest = ET.parse(ROOT.parents[3] / 'AndroidManifest.xml').getroot()
        actions = manifest.findall('./queries/intent/action')
        self.assertIn('android.service.wallpaper.WallpaperService', [a.get('{http://schemas.android.com/apk/res/android}name') for a in actions])

    def test_menu_symbols_have_clock_shadow(self):
        source = (ROOT / 'MainActivity.kt').read_text().split('fun quickMenuRow(')[1].split('text = label')[0]
        self.assertIn('setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)', source)

    def test_quick_menu_outlines_both_tinted_symbols_and_labels(self):
        src = (ROOT / 'MainActivity.kt').read_text()
        row = src.split('fun quickMenuRow(')[1].split('setOnClickListener')[0]
        self.assertEqual(2, row.count('QuickMenuText('))
        self.assertEqual(2, row.count('setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)'))
        for tint in ('C_TEXT', 'C_GOLD'):
            self.assertIn('setTextColor(' + tint + ')', row)
        outline = src.split('class QuickMenuText(')[1].split('super.onDraw(canvas)')[0]
        self.assertIn('Paint.Style.STROKE', outline)
        self.assertIn('Color.BLACK', outline)
        self.assertIn('paint.set(original)', outline)

if __name__ == '__main__': unittest.main()
