from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] / 'app/src/main/java/com/tmwrath/elysiumhome/SidebladeService.kt').read_text()


class DrawerCostTest(unittest.TestCase):
    def test_open_does_not_scan_packages_or_inflate_every_app(self):
        start = SOURCE.split('override fun onStartCommand')[1].split('override fun onDestroy')[0]
        self.assertNotIn('loadApps()', start)
        self.assertNotIn('list.addView(itemRow(', SOURCE)
        self.assertIn('convertView as? DrawerRow', SOURCE)
        self.assertNotIn('addOnGlobalLayoutListener', SOURCE)

    def test_rail_targets_data_not_attached_children(self):
        self.assertIn('adapter.items.indexOfFirst', SOURCE)
        self.assertIn('scroll.setSelectionFromTop', SOURCE)
        self.assertNotIn('list.childCount', SOURCE)

    def test_detach_cancels_work(self):
        self.assertIn('finishClosingDrawer()', SOURCE)
        self.assertIn('cancelRailReset()', SOURCE)
        self.assertIn('appLoader.shutdownNow()', SOURCE)
        self.assertLess(SOURCE.index('appLoader.execute'), SOURCE.index('packageManager.queryIntentActivities'))
