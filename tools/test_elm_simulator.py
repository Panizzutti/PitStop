"""Verify the synthetic station, departure and parking sequence without a socket."""

import unittest

import elm_simulator as elm


class RefuelTrip(unittest.TestCase):
    def frame(self, command, seconds):
        return elm.answer(command, seconds, addressed=command.startswith("22"), refuel=240)

    def counters(self, seconds):
        lines = self.frame("0917", seconds).split("\r")
        raw = bytes.fromhex(" ".join(line.split(":")[1] for line in lines[1:]))
        self.assertEqual(len(raw), int(lines[0], 16))
        self.assertEqual(raw[:3], b"\x49\x17\x01")
        return int.from_bytes(raw[7:11], "big"), int.from_bytes(raw[15:19], "big")

    def test_diagnostic_session_and_rate_fallback(self):
        def probe(command, **kwargs):
            return elm.answer(command, 0, addressed=True, refuel=30, needs_session=True, **kwargs)
        self.assertEqual("688 03 7F 22 31", probe("22D526"))
        self.assertEqual("688 06 50 03 00 32 01 F4", probe("1003"))
        self.assertEqual("688 05 62 D5 26 06 40", probe("22D526", opened=True))
        self.assertEqual("NO DATA", elm.answer("015E", 39, refuel=30, no_rate=True))
        self.assertEqual("41 40 40 00 00 11", elm.answer("0140", 39, refuel=30, no_rate=True))

    def test_from_station_to_home(self):
        for second in (0, 130, 239):
            self.assertEqual((853940, 512500), self.counters(second))
            self.assertEqual("41 0D 00", self.frame("010D", second))
            self.assertEqual("41 5E 00 00", self.frame("015E", second))
            self.assertEqual("688 07 62 D4 9C 00 01 4D 92", self.frame("22D49C", second))
        self.assertEqual("41 0D 3C", self.frame("010D", 300))
        self.assertEqual("41 5E 00 48", self.frame("015E", 300))
        self.assertEqual((853950, 512506), self.counters(300))
        for second in (780, 1201):
            self.assertEqual((854030, 512554), self.counters(second))
            self.assertEqual("41 0D 00", self.frame("010D", second))
            self.assertEqual("41 5E 00 00", self.frame("015E", second))
            self.assertEqual("688 07 62 D4 9C 00 01 4D 9B", self.frame("22D49C", second))

    def test_profile_and_address_selection(self):
        self.assertEqual("NO DATA", elm.answer("22D526", 0, addressed=True))
        self.assertEqual("?", elm.answer("22D526", 0, refuel=240))
        self.assertEqual("688 05 62 D5 26 06 40", self.frame("22D526", 0))
        self.assertEqual("688 05 62 D5 4A 0D 00", self.frame("22D54A", 0))
        self.assertEqual("688 05 62 D5 4B 09 00", self.frame("22D54B", 0))
        self.assertEqual("688 05 62 D5 19 0D 08", self.frame("22D519", 0))
        self.assertEqual("688 05 62 D5 25 19 00", self.frame("22D525", 0))
        self.assertEqual("688 05 62 D5 20 00 2D", self.frame("22D520", 0))
        self.assertEqual("688 05 62 D5 2F 00 40", self.frame("22D52F", 0))
        self.assertEqual("688 05 62 D5 2E 21 34", self.frame("22D52E", 0))
        self.assertEqual("688 05 62 D5 55 20 44", self.frame("22D555", 0))
        self.assertEqual("688 05 62 D5 43 18 F0", self.frame("22D543", 0))
        self.assertEqual("NO DATA", self.frame("01A6", 0))
        self.assertEqual("49 00 00 00 02 00", self.frame("0900", 0))
        self.assertEqual("NO DATA", elm.answer("0900", 0))
        self.assertEqual("688 07 62 D4 9C 00 01 48 20", elm.answer("22D49C", 0, True, True))


if __name__ == "__main__":
    unittest.main()
