"""Fail closed on missing runners or empty results. All fixtures are synthetic."""
import json
import re
import sys
import uuid
import xml.etree.ElementTree as ET
from pathlib import Path


def device(data):
    options = []
    for runtime, devices in data["devices"].items():
        version = re.fullmatch(r"com\.apple\.CoreSimulator\.SimRuntime\.iOS-(\d+(?:-\d+)*)", runtime)
        if not version:
            continue
        number = tuple(map(int, version[1].split("-")))
        if number[0] < 16:
            continue
        for entry in devices:
            if entry.get("isAvailable") is not True or not entry["name"].startswith("iPhone"):
                continue
            udid = str(uuid.UUID(entry["udid"])).upper()
            # Closest common native canvases to the reference phone (not its outer frame).
            preferred = {"iPhone 16 Pro": 4, "iPhone 15 Pro": 3, "iPhone 16": 2, "iPhone 15": 1}
            options.append((preferred.get(entry["name"], 0), number, entry.get("state") == "Booted", entry["name"], udid))
    if not options:
        raise ValueError("No available iPhone simulator with iOS 16 or later")
    return max(options)[-1]


def scheme(data):
    names = {s for group in ("workspace", "project") for s in data.get(group, {}).get("schemes", [])}
    for candidate in ("CalendarCore-Package", "CalendarCore"):
        if candidate in names:
            return candidate
    raise ValueError("CalendarCore package scheme missing: " + ", ".join(sorted(names)))


def android(folder):
    expected = {"com.grapsee.calendar.CodecTest": 7, "com.grapsee.calendar.EntryTest": 11}
    counts = {}
    for f in Path(folder).glob("TEST-*.xml"):
        suite = ET.parse(f).getroot()
        for case in suite.iter("testcase"):
            if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
                raise ValueError("JUnit test was unsuccessful: " + str(case.get("name")))
            key = case.attrib["classname"]
            names = counts.setdefault(key, set())
            if case.attrib["name"] in names:
                raise ValueError("Duplicate JUnit case")
            names.add(case.attrib["name"])
    for cls, floor in expected.items():
        if len(counts.get(cls, ())) < floor:
            raise ValueError(f"Expected at least {floor} distinct passing cases from {cls}")
    return f"Android: {sum(map(len, counts.values()))} distinct test cases passed"


ANDROID_OS_PERMISSIONS = {"android.permission.INTERNET", "android.permission.POST_NOTIFICATIONS"}
# The exact existing AndroidX app-owned signature permission was already
# present in the 618b7ae APK. It is not a new OS capability and must retain
# signature protection; do not remove it just to produce a smaller list.
ANDROIDX_RECEIVER_PERMISSION = "com.grapsee.calendar.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"


def _manifest_permission_entries(xmltree):
    """Read permission attributes from SDK aapt dump xmltree output."""
    result = []
    current = None
    for line in xmltree.splitlines():
        element = re.match(r"^\s*E: ([^ ]+) \(line=\d+\)\s*$", line)
        if element:
            name = element[1]
            current = (name,{}) if name == "permission" or name.startswith("uses-permission") else None
            if current is not None:
                result.append(current)
            continue
        if current is None:
            continue
        attribute = re.match(r"^\s*A: android:([A-Za-z]+)\(0x[0-9a-fA-F]+\)=(.+)$",line)
        if attribute:
            key, value = attribute.groups()
            if key in current[1]:
                raise ValueError("Duplicate merged manifest permission attribute")
            current[1][key] = value.strip()
    return result


def android_permissions(report, xmltree):
    """Verify actual SDK aapt reports for the merged APK, not just source XML."""
    expected = ANDROID_OS_PERMISSIONS | {ANDROIDX_RECEIVER_PERMISSION}
    package_seen = False
    requested, declared = set(), set()
    for raw in report.splitlines():
        line = raw.strip()
        if not line:
            continue
        if line == "package: com.grapsee.calendar" and not package_seen:
            package_seen = True
            continue
        permission = re.fullmatch(r"uses-permission: name='([^']+)'", line)
        declaration = re.fullmatch(r"permission: (?:name='([^']+)'|([^ ]+))",line)
        if permission:
            value = permission[1]
            if value not in expected or value in requested:
                raise ValueError("Unexpected or duplicate merged APK permission")
            requested.add(value)
        elif declaration:
            value = declaration[1] or declaration[2]
            if value != ANDROIDX_RECEIVER_PERMISSION or value in declared:
                raise ValueError("Unexpected or duplicate merged APK permission declaration")
            declared.add(value)
        else:
            raise ValueError("Unexpected merged APK permission entry")
    if not package_seen or requested != expected or declared != {ANDROIDX_RECEIVER_PERMISSION}:
        raise ValueError("Merged APK permissions differ from approved capabilities and existing AndroidX marker")
    xml_requested, xml_declared = set(), set()
    for tag, attrs in _manifest_permission_entries(xmltree):
        raw_name = attrs.get("name","")
        match = re.fullmatch(r'"([^"]+)"(?: \(Raw: "\1"\))?', raw_name)
        if not match:
            raise ValueError("Missing or ambiguous merged manifest permission name")
        name = match[1]
        if tag == "uses-permission":
            if name not in expected or name in xml_requested or set(attrs) != {"name"}:
                raise ValueError("Unexpected merged manifest permission request")
            xml_requested.add(name)
        elif tag == "permission":
            level = attrs.get("protectionLevel","")
            if name != ANDROIDX_RECEIVER_PERMISSION or name in xml_declared or not re.fullmatch(r"\(type 0x1[01]\)0x0*2",level):
                raise ValueError("AndroidX receiver permission is not proven signature-only")
            if set(attrs) != {"name","protectionLevel"}:
                raise ValueError("Unexpected AndroidX permission declaration attributes")
            xml_declared.add(name)
        else:
            raise ValueError("Unexpected SDK-specific merged permission")
    if xml_requested != expected or xml_declared != {ANDROIDX_RECEIVER_PERMISSION}:
        raise ValueError("Merged manifest does not corroborate approved permissions and AndroidX signature declaration")
    return "Android merged APK permissions: INTERNET and POST_NOTIFICATIONS only, plus existing app-owned AndroidX signature permission"


def ios(summary, *, ui=False):
    floor, suite = (19, 'UI tests') if ui else (8, 'package tests')
    passed = summary["passedTests"]
    devices = [e["device"].get("platform") for e in summary["devicesAndConfigurations"]]
    if not devices or any(platform != "iOS Simulator" for platform in devices):
        raise ValueError("Tests were not run solely on an iOS simulator")
    if (summary["totalTestCount"] != passed or summary["result"] != "Passed" or type(passed) is not int or passed < floor
            or summary["failedTests"] != 0 or summary["skippedTests"] != 0
            or summary["expectedFailures"] != 0):
        raise ValueError(f"iOS result missing {floor} passing {suite} or contains nonpasses")
    return f"iOS simulator: {passed} {suite} passed"


if __name__ == "__main__":
    mode, path, *extra = sys.argv[1:]
    if mode == "android":
        print(android(path))
    elif mode == "android-permissions":
        if len(extra) != 1:
            raise ValueError("Both SDK aapt permission and manifest reports are required")
        print(android_permissions(Path(path).read_text(),Path(extra[0]).read_text()))
    elif mode == "ios-ui":
        print(ios(json.loads(Path(path).read_text()), ui=True))
    else:
        print({"device": device, "scheme": scheme, "ios": ios}[mode](json.loads(Path(path).read_text())))
