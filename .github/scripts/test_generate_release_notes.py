import tempfile
import unittest
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate_release_notes as grn


class GenerateReleaseNotesTest(unittest.TestCase):
    def test_categorizes_added_changed_and_removed_commits(self) -> None:
        subjects = [
            "Add Classic rock & Christian genres (#23)",
            "Improve local spoken voice with three options",
            "Remove TheAudioDB song lookup",
            "Bump version to 2.0.2 [skip ci]",
            "Use Palette.elevated for unselected voice tile",
        ]
        notes = grn.format_release_notes(subjects, version="2.0.3")
        self.assertIn("Added:\n- Add Classic rock & Christian genres.", notes)
        self.assertIn("Changed:\n- Improve local spoken voice with three options.", notes)
        self.assertIn("Removed:\n- Remove TheAudioDB song lookup.", notes)
        self.assertNotIn("Bump version", notes)
        self.assertNotIn("Palette.elevated", notes)
        self.assertLessEqual(len(notes), grn.MAX_CHANGELOG_CHARS)

    def test_respects_fdroid_500_char_limit(self) -> None:
        subjects = [f"Add feature number {i} with a very descriptive summary for users" for i in range(30)]
        notes = grn.format_release_notes(subjects, version="2.1.0")
        self.assertLessEqual(len(notes), grn.MAX_CHANGELOG_CHARS)
        self.assertTrue(notes.startswith("Added:\n- "))

    def test_fallback_when_no_user_facing_commits(self) -> None:
        notes = grn.format_release_notes(["Bump version to 2.0.4 [skip ci]"], version="2.0.4")
        self.assertEqual(notes, "Bug fixes and improvements in Soundtrail 2.0.4.")

    def test_existing_changelog_is_preserved_without_force(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            target = root / grn.CHANGELOG_DIR / "32.txt"
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text("Hand-written notes\n", encoding="utf-8")

            rc = grn.main(["--version", "2.0.3", "--version-code", "32", "--root", str(root)])
            self.assertEqual(rc, 0)
            self.assertEqual(target.read_text(encoding="utf-8"), "Hand-written notes\n")


if __name__ == "__main__":
    unittest.main()
