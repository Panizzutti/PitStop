"""Checks for the optional Android emulator replay. No device is required."""

import contextlib
import io
import unittest
from unittest.mock import patch

import replay_stop as route


class ReplayTest(unittest.TestCase):
    def test_preview_never_needs_a_device(self):
        with patch.object(route, "adb") as adb, patch.object(route.time, "sleep") as pause:
            with contextlib.redirect_stdout(io.StringIO()):
                for scenario in route.SCENARIOS:
                    route.replay(None, scenario, preview=True)
            adb.assert_not_called()
            pause.assert_not_called()

    def test_requires_an_emulator_and_running_monitoring(self):
        with patch.object(route, "adb") as adb:
            for serial in ("phone", "emulator-5554; echo", "emulator-123456", "192.0.2.1:5555"):
                with self.assertRaises(ValueError):
                    route.check_emulator(serial)
            adb.assert_not_called()
            for responses in (["0"], ["1", "KO"], ["1", "test\nOK", ""]):
                adb.side_effect = responses
                with self.assertRaises(ValueError):
                    route.check_emulator("emulator-5554")

    def test_stops_have_distinct_routes_and_late_photos(self):
        for scenario in route.SCENARIOS:
            steps = list(route.events(scenario))
            self.assertEqual(steps, sorted(steps, key=lambda row: row[0]))
            pictures = [t for t, action, _ in steps if action == "photos"]
            if scenario in ("visit", "long"):
                self.assertEqual(len(pictures), 1)
                self.assertEqual(pictures[0] > 1200, scenario == "long")
            else:
                self.assertEqual(pictures, [])
            self.assertEqual(all(action == "drive" for _, action, _ in steps), scenario == "pass")
            self.assertTrue(all(action == "drive" and offset > 200
                                for _, action, offset in steps[-3:]))

    def test_running_visit_writes_only_four_test_files(self):
        def answer(serial, *args):
            if args[0] == "emu":
                return "OK"
            if "getprop" in args:
                return "1"
            if "dumpsys" in args:
                return route.PACKAGE + "/.stops.StopService"
            return ""

        with patch.object(route, "adb", side_effect=answer) as adb, \
                patch.object(route.time, "sleep"), contextlib.redirect_stdout(io.StringIO()):
            route.replay("emulator-5554", "visit", preview=False)
        photos = [item.args for item in adb.call_args_list if item.args[1] == "push"]
        self.assertEqual(len(photos), 4)
        for args, sample in zip(photos, route.PHOTOS):
            self.assertEqual(args[2], str(route.SAMPLES / sample))
            self.assertTrue(args[3].startswith("/sdcard/DCIM/Camera/PitStop-test-"))
            self.assertTrue(args[3].endswith(sample))


if __name__ == "__main__":
    unittest.main()
