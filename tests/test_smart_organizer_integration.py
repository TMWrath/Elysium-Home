import unittest
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/tmwrath/elysiumhome'
class OrganizerIntegrationTest(unittest.TestCase):
    def test_settings_exposes_review(self):
        self.assertIn('buildSmartOrganizerUi()', (ROOT / 'MainActivity.kt').read_text())
    def test_workspace_owns_organizer_state(self):
        self.assertIn('key.startsWith("smart_organizer_")', (ROOT / 'workspaces/WorkspaceRepository.kt').read_text())
    def test_ui_uses_classifier_and_safe_merge(self):
        source = (ROOT / 'MainActivity.kt').read_text()
        for token in ['SmartAppOrganizer.classify(', 'SmartAppOrganizer.merge(', 'smart_organizer_correction_', 'smart_organizer_link_', 'smart_organizer_managed_']:
            self.assertIn(token, source)
if __name__ == '__main__': unittest.main()
