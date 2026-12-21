from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/tmwrath/elysiumhome'
MAIN = (ROOT / 'MainActivity.kt').read_text()

class LivePaletteTest(unittest.TestCase):
    def test_no_home_rebuild_or_package_scan_on_color_change(self):
        refresh = MAIN.split('private val refreshPalette = Runnable {')[1].split('\n    }')[0]
        for action in ['applySimpleMediaTint()', 'paletteBindings.publish', 'ThemedAppIcons.retint']:
            self.assertIn(action, refresh)
        for action in ['buildSimpleHomeUi()', 'rebuildWidgetLayer()', 'loadApps()', 'refreshSimpleMedia()']:
            self.assertNotIn(action, refresh)

    def test_player_binds_every_control_and_art_source(self):
        player = MAIN.split('private fun buildSimpleMediaPage(')[1].split('private fun showSimpleCarouselPage')[0]
        for action in ['setColorFilter', 'progressTintList', 'progressBackgroundTintList', 'thumbTintList']:
            self.assertRegex(player, r'onPalette \{[^}]*' + action)
        self.assertIn('bindWhileAttached(mediaBindings)', player)
        self.assertIn('MediaWidgetTintPolicy.showsAlbumArtBackground', player)

    def test_icons_reuse_mask_and_sideblade_follows(self):
        icons = (ROOT / 'ThemedAppIcons.kt').read_text()
        self.assertNotIn('palette', icons.split('data class Key(')[1].split(')')[0])
        self.assertIn('ThemedAppIcons.retint', (ROOT / 'SidebladeService.kt').read_text())
