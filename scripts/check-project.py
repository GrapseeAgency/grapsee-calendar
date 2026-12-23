#!/usr/bin/env python3
"""Offline structural checks; this does not compile or exercise either mobile UI."""
from pathlib import Path
import json, plistlib, re, struct, sys, xml.etree.ElementTree as ET

base = Path(__file__).resolve().parents[1]
def check(condition, message):
    if not condition:
        raise SystemExit("FAIL: " + message)
    print("PASS:", message)

manifest = ET.parse(base / "android/app/src/main/AndroidManifest.xml").getroot()
ns = "{http://schemas.android.com/apk/res/android}"
# Optional local reminders only. They request notification access when enabled;
# this repository still disallows internet, location, contacts and exact-alarm permissions.
requested_permissions = [
    element.get(ns + "name")
    for element in manifest
    if element.tag.startswith("uses-permission")
]
check(requested_permissions == ["android.permission.POST_NOTIFICATIONS"],
      "Android declares no permissions except optional local notifications")
app = manifest.find("application")
check(app.get(ns + "allowBackup") == "false", "Android backup disabled")
notice_receivers = app.findall("receiver")
check(len(notice_receivers) == 1
      and notice_receivers[0].get(ns + "name") == ".CalendarNoticeReceiver"
      and notice_receivers[0].get(ns + "exported") == "false",
      "Calendar notice receiver is explicitly non-exported")
activity = app.find("activity")
check(activity.get(ns + "name") == ".MainActivity" and activity.find("intent-filter/category").get(ns+"name") == "android.intent.category.LAUNCHER", "Android launcher wiring")
ET.parse(base / "android/app/src/main/res/drawable/mark.xml")
wrapper = (base / "android/gradle/wrapper/gradle-wrapper.properties").read_text()
check("gradle-8.10.2-bin.zip" in wrapper and re.search(r"^distributionSha256Sum=[0-9a-f]{64}$",wrapper,re.M), "Gradle wrapper distribution is pinned")
pbx = (base / "ios/GrapseeCalendar.xcodeproj/project.pbxproj").read_text()
ids = re.findall(r"^\s*([A-F0-9]{24})\s*=\s*\{",pbx,re.M)
all_ids = set(re.findall(r"\b[A-F0-9]{24}\b",pbx))
check(len(ids) == len(set(ids)) and set(ids) == all_ids, "Xcode object IDs unique and all references defined")
for path in re.findall(r"lastKnownFileType = [^;]+; path = ([^;]+);",pbx):
    check((base/"ios"/path).exists(), "Xcode resource/source exists: " + path)
scheme = ET.parse(base / "ios/GrapseeCalendar.xcodeproj/xcshareddata/xcschemes/GrapseeCalendar.xcscheme")
check(all(r.get("BlueprintIdentifier") in all_ids for r in scheme.iter("BuildableReference")), "Shared scheme references a defined target")
privacy = plistlib.loads((base/"ios/CalendarApp/PrivacyInfo.xcprivacy").read_bytes())
check(privacy["NSPrivacyTracking"] is False and not privacy["NSPrivacyCollectedDataTypes"], "iOS manifest declares no tracking/data collection")
icon = base/"ios/CalendarApp/Assets.xcassets/AppIcon.appiconset"
asset = json.loads((icon/"Contents.json").read_text())["images"][0]
buf = (icon/asset["filename"]).read_bytes()
check(buf[:8] == bytes.fromhex("89504e470d0a1a0a") and struct.unpack(">II",buf[16:24]) == (1024,1024), "Catalog references a real 1024px app icon")
for md in [base/"README.md",*(base/"docs").glob("*.md")]:
    for link in re.findall(r"\[[^\]]+\]\(([^)]+)\)",md.read_text()):
        if "://" not in link and not link.startswith("#"):
            check((md.parent/link.split("#")[0]).exists(), md.name + " -> " + link)
