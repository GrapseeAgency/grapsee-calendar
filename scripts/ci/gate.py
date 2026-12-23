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


def ios(summary, *, ui=False):
    floor, suite = (2, 'UI journeys') if ui else (8, 'package tests')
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
    mode, path = sys.argv[1:]
    if mode == "android":
        print(android(path))
    elif mode == "ios-ui":
        print(ios(json.loads(Path(path).read_text()), ui=True))
    else:
        print({"device": device, "scheme": scheme, "ios": ios}[mode](json.loads(Path(path).read_text())))
