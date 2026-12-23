import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from gate import android, device, ios, scheme


class GateTests(unittest.TestCase):
    phone = {"name": "iPhone Fixture", "isAvailable": True, "udid": "12345678-abcd-abcd-abcd-1234567890ab"}

    def test_device_rejects_wrong_platform(self):
        with self.assertRaises(ValueError):
            device({"devices": {"com.apple.CoreSimulator.SimRuntime.tvOS-26-0": [self.phone]}})

    def test_device_rejects_unavailable_and_old(self):
        with self.assertRaises(ValueError):
            device({"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-26-0": [dict(self.phone, isAvailable=False)],
                                "com.apple.CoreSimulator.SimRuntime.iOS-15-0": [self.phone]}})

    def test_device_uses_available_iphone_only(self):
        runtime = "com.apple.CoreSimulator.SimRuntime.iOS-18-6"
        self.assertEqual(device({"devices": {runtime: [dict(self.phone, name="iPad"), self.phone]}}),
                         self.phone["udid"].upper())

    def test_iphone_capture_prefers_a_match_over_unrelated_max_size(self):
        runtime = "com.apple.CoreSimulator.SimRuntime.iOS-18-6"
        base = dict(self.phone, name="iPhone 16 Pro", udid="12345678-abcd-abcd-abcd-1234567890ac")
        self.assertEqual(device({"devices": {runtime: [dict(self.phone, name="iPhone 16 Pro Max"), base]}}),
                         base["udid"].upper())

    def test_scheme(self):
        self.assertEqual(scheme({"workspace": {"schemes": ["CalendarCore"]}}), "CalendarCore")
        self.assertEqual(scheme({"workspace": {"schemes": ["CalendarCore", "CalendarCore-Package"]}}), "CalendarCore-Package")
        with self.assertRaises(ValueError):
            scheme({"project": {"schemes": ["GrapseeCalendar"]}})

    def test_ios_gate(self):
        sample = {"result": "Passed", "passedTests": 8, "totalTestCount": 8, "failedTests": 0,
                  "skippedTests": 0, "expectedFailures": 0,
                  "devicesAndConfigurations": [{"device": {"platform": "iOS Simulator"}}]}
        self.assertIn("8 package tests passed", ios(sample))
        for change in (dict(result="Failed"), dict(passedTests=0), dict(skippedTests=1),
                       dict(failedTests=1), dict(expectedFailures=1), dict(totalTestCount=9),
                       dict(devicesAndConfigurations=[]),
                       dict(devicesAndConfigurations=[{"device": {"platform": "macOS"}}])):
            with self.subTest(change=change), self.assertRaises(ValueError):
                ios(dict(sample, **change))

    def test_ios_ui_gate(self):
        synth = {"result": "Passed", "passedTests": 2, "totalTestCount": 2, "failedTests": 0,
                 "skippedTests": 0, "expectedFailures": 0,
                 "devicesAndConfigurations": [{"device": {"platform": "iOS Simulator"}}]}
        self.assertIn("2 UI journeys passed", ios(synth, ui=True))
        with self.assertRaises(ValueError):
            ios(synth)
        for change in (dict(passedTests=1, totalTestCount=1), dict(skippedTests=1),
                       dict(devicesAndConfigurations=[{"device": {"platform": "iOS"}}])):
            with self.subTest(change=change), self.assertRaises(ValueError):
                ios(dict(synth, **change), ui=True)

    def test_android_gate(self):
        with tempfile.TemporaryDirectory() as tmp:
            def write(suite, count, tag=None, duplicate=False):
                root = ET.Element("testsuite")
                for n in range(count):
                    c = ET.SubElement(root, "testcase", classname="com.grapsee.calendar."+suite, name="test"+str(0 if duplicate else n))
                    if tag and n == count-1:
                        ET.SubElement(c, tag)
                ET.ElementTree(root).write(Path(tmp, "TEST-"+suite+".xml"))
            with self.assertRaises(ValueError):
                android(tmp)
            write("CodecTest", 7)
            write("EntryTest", 11)
            self.assertIn("18 distinct test cases passed", android(tmp))
            for tag in ("error", "failure", "skipped"):
                write("CodecTest", 7, tag)
                with self.subTest(tag=tag), self.assertRaises(ValueError):
                    android(tmp)
            write("CodecTest", 7, duplicate=True)
            with self.assertRaises(ValueError):
                android(tmp)
            write("CodecTest", 6)
            with self.assertRaises(ValueError):
                android(tmp)


if __name__ == "__main__":
    unittest.main()
