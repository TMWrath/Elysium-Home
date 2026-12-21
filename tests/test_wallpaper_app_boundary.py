"""Packaging acceptance contracts for the independent wallpaper application."""
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT = Path(__file__).resolve().parents[1]
A = '{http://schemas.android.com/apk/res/android}'
class WallpaperBoundaryTest(unittest.TestCase):
    def test_wallpaper_is_independent_installable_app(self):
        build = ROOT / 'wallpaper/build.gradle.kts'
        self.assertTrue(build.exists(), 'Standalone wallpaper application is missing')
        self.assertIn('applicationId = "com.tmwrath.tmw"', build.read_text())
        self.assertNotIn('project(":app")', build.read_text())
    def test_launcher_does_not_bundle_wallpaper_art(self):
        art = [p for p in (ROOT / 'app/src/main/res').rglob('*')
               if p.is_file() and (p.name.startswith('wallpaper_') or p.name == 'default_wallpaper.jpg')]
        self.assertEqual([], art)
        self.assertGreater(len(list((ROOT / 'wallpaper/src/main/res').rglob('wallpaper_wrath_*'))), 25)
    def test_brand_and_companion_package(self):
        root = ET.parse(ROOT / 'wallpaper/src/main/AndroidManifest.xml')
        self.assertEqual('T.M. Wrath', root.getroot().find('application').get(A+'label'))
        launcher = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
        self.assertTrue(any(x.get(A+'name') == 'com.tmwrath.tmw' for x in launcher.iter('package')))
    def test_only_wallpaper_app_registers_live_service(self):
        launcher = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
        self.assertFalse(any(x.get(A+'permission') == 'android.permission.BIND_WALLPAPER' for x in launcher.iter('service')))
        manifest = ROOT / 'wallpaper/src/main/AndroidManifest.xml'
        self.assertTrue(manifest.exists())
        root = ET.parse(manifest)
        self.assertTrue(any(x.get(A+'permission') == 'android.permission.BIND_WALLPAPER' for x in root.iter('service')))
        self.assertFalse(any(x.get(A+'name') == 'android.intent.category.HOME' for x in root.iter('category')))
    def test_launcher_can_discover_wallpapers_and_settings(self):
        root = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
        queries = root.getroot().find('queries')
        self.assertTrue(any(x.get(A+'name') == 'android.service.wallpaper.WallpaperService' for x in queries.iter('action')))
        self.assertTrue(any(x.get(A+'name') == '.NativeWallpaperActivity' for x in root.iter('activity')))
    def test_launcher_has_no_automatic_wallpaper_restore_receiver(self):
        root = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
        self.assertFalse(any(x.get(A+'name') == '.WallpaperBindingGuardReceiver' for x in root.iter('receiver')))
if __name__ == '__main__': unittest.main()
