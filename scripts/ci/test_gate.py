import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from gate import android, android_permissions, device, ios, scheme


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
        synth = {"result": "Passed", "passedTests": 19, "totalTestCount": 19, "failedTests": 0,
                 "skippedTests": 0, "expectedFailures": 0,
                 "devicesAndConfigurations": [{"device": {"platform": "iOS Simulator"}}]}
        self.assertIn("19 UI tests passed", ios(synth, ui=True))
        for change in (dict(passedTests=18, totalTestCount=18), dict(skippedTests=1),
                       dict(devicesAndConfigurations=[{"device": {"platform": "iOS"}}])):
            with self.subTest(change=change), self.assertRaises(ValueError):
                ios(dict(synth, **change), ui=True)

    def test_android_merged_apk_permissions(self):
        marker = "com.grapsee.calendar.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        package = "package: com.grapsee.calendar\n"
        internet = "uses-permission: name='android.permission.INTERNET'\n"
        notices = "uses-permission: name='android.permission.POST_NOTIFICATIONS'\n"
        signature = f"permission: {marker}\nuses-permission: name='{marker}'\n"
        xml = (
            "E: manifest (line=1)\n"
            '  E: uses-permission (line=2)\n    A: android:name(0x01010003)="android.permission.INTERNET" (Raw: "android.permission.INTERNET")\n'
            '  E: uses-permission (line=3)\n    A: android:name(0x01010003)="android.permission.POST_NOTIFICATIONS" (Raw: "android.permission.POST_NOTIFICATIONS")\n'
            f'  E: permission (line=4)\n    A: android:name(0x01010003)="{marker}" (Raw: "{marker}")\n'
            '    A: android:protectionLevel(0x01010009)=(type 0x11)0x2\n'
            f'  E: uses-permission (line=5)\n    A: android:name(0x01010003)="{marker}" (Raw: "{marker}")\n'
            "  E: application (line=6)\n"
        )
        report = package+internet+notices+signature
        self.assertIn("existing app-owned AndroidX signature permission",android_permissions(report,xml))
        self.assertIn("INTERNET and POST_NOTIFICATIONS only",android_permissions(package+notices+signature+internet,xml))
        for malformed in (package+internet+signature, package+notices+signature, internet+notices+signature,
                          package+internet+notices, report+notices,
                          package.replace("com.grapsee.calendar","other.app")+internet+notices+signature,
                          report+"uses-permission: name='android.permission.ACCESS_FINE_LOCATION'\n",
                          report+"permission: com.grapsee.calendar.EXTRA\n",
                          report+"uses-permission-sdk-23: name='android.permission.READ_CONTACTS'\n",
                          package+internet+signature+"uses-permission: name='android.permission.POST_NOTIFICATIONS' maxSdkVersion='32'\n"):
            with self.subTest(malformed=malformed), self.assertRaises(ValueError):
                android_permissions(malformed,xml)
        for malformed in ("",xml.replace("0x11)0x2","0x11)0x1"),xml.replace("0x11)0x2","0x11)0x12"),
                          xml.replace("E: permission (line=4)","E: service (line=4)"),
                          xml.replace('E: uses-permission (line=3)','E: uses-permission-sdk-23 (line=3)'),
                          xml.replace('E: application (line=6)','E: uses-permission (line=6)\n A: android:name(0x01010003)="android.permission.READ_CONTACTS"')):
            with self.subTest(malformed=malformed), self.assertRaises(ValueError):
                android_permissions(report,malformed)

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
