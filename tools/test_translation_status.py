"""Translation checks must stay independent of the parked language files."""

from pathlib import Path
import tempfile
import unittest

import translation_status as translations


class TranslationTest(unittest.TestCase):
    def test_active_catalogues_stay_aligned(self):
        english = translations.catalogue(translations.RES / "values")
        italian = translations.catalogue(translations.RES / "values-it")
        self.assertTrue(english)
        self.assertEqual(english.keys(), italian.keys())
        for key in english:
            with self.subTest(key=key):
                self.assertTrue(translations.slots_ok(english[key], italian[key]))

    def test_numbered_arguments_can_move_without_changing_types(self):
        self.assertEqual([], translations.arguments("60% of total · 60% del totale · 60\u00a0% de · 60 % der"))
        source = {"text": "%1$s · %2$.2f%%"}
        self.assertTrue(translations.slots_ok(source, {"text": "%2$.2f%% · %1$s"}))
        self.assertFalse(translations.slots_ok(source, {"text": "%1$.2f%% · %2$s"}))
        self.assertFalse(translations.slots_ok(source, {"text": "%1$s"}))
        self.assertFalse(translations.slots_ok({"text": "%s %d"}, {"text": "%d %s"}))

    def test_plural_changes_and_stale_arguments(self):
        source = {"one": "%1$d trip", "other": "%1$d trips"}
        self.assertFalse(translations.slots_ok(source, {"text": "%1$d viaggi"}))
        self.assertFalse(translations.slots_ok(source, {"one": " ", "other": "%1$d viaggi"}))
        self.assertTrue(translations.slots_ok(source, {**source, "many": "%1$d viaggi"}))
        self.assertNotEqual(translations.signatures({"trips": source}),
                            translations.signatures({"trips": {**source, "one": "%1$d journey"}}))

    def test_italian_quantity_and_duplicate_forms(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp) / "values-it"
            directory.mkdir()
            path = directory / "test.xml"
            data = ('<resources><plurals name="journeys"><item quantity="one">un viaggio</item>'
                    '<item quantity="other">%1$d viaggi</item></plurals></resources>')
            path.write_text(data)
            with self.assertRaisesRegex(ValueError, "Missing plural quantities.*many"):
                translations.catalogue(directory)
            path.write_text(data.replace('</plurals>', '<item quantity="many">%1$d viaggi</item></plurals>'))
            self.assertEqual("%1$d viaggi", translations.catalogue(directory)["journeys"]["many"])
            path.write_text(data.replace('quantity="other"', 'quantity="one"'))
            with self.assertRaisesRegex(ValueError, "duplicate quantity"):
                translations.catalogue(directory)

    def test_non_translatable_values_are_excluded_and_duplicates_are_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            data = ('<resources><string name="name">PitStop</string>'
                    '<string name="unit" translatable="false">L</string></resources>')
            (directory / "strings.xml").write_text(data)
            self.assertEqual({"name": {"text": "PitStop"}}, translations.catalogue(directory))
            (directory / "other.xml").write_text(data)
            with self.assertRaisesRegex(ValueError, "Duplicate translation key name"):
                translations.catalogue(directory)


if __name__ == "__main__":
    unittest.main()
