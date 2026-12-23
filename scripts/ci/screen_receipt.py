"""Select only the named UI attachment and record capture provenance without publishing a baseline."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import zlib

def dimensions(path):
    raw = path.read_bytes()
    if not raw.startswith(b'\x89PNG\r\n\x1a\n'):
        raise ValueError('Not a PNG capture')
    offset, kinds, dim = 8, [], None
    while offset < len(raw):
        if offset+12 > len(raw):
            raise ValueError('Truncated PNG chunk')
        n = int.from_bytes(raw[offset:offset+4], 'big')
        tag = raw[offset+4:offset+8]
        end = offset + 12 + n
        if end > len(raw) or zlib.crc32(raw[offset+4:end-4]) != int.from_bytes(raw[end-4:end], 'big'):
            raise ValueError('Invalid PNG chunk')
        payload = raw[offset+8:end-4]
        if not kinds and (tag != b'IHDR' or n != 13):
            raise ValueError('Missing PNG header')
        if tag == b'IHDR':
            if kinds:
                raise ValueError('Repeated PNG header')
            dim = struct.unpack('>II', payload[:8])
        kinds.append(tag)
        offset = end
    if not dim or not dim[0] < dim[1] or b'IDAT' not in kinds or kinds[-1] != b'IEND':
        raise ValueError('Missing or wrong orientation capture')
    return dim

SCREEN_TESTS = {
    'home': 'testCalendarHomeScreenshot',
    'agenda': 'testCalendarAgendaScreenshot',
    'day': 'testDayTimelineScreenshot',
    'three-day': 'testThreeDayTimelineScreenshot',
    'week': 'testWeekTimelineScreenshot',
    'year': 'testYearOverviewScreenshot',
    'detail': 'testEventDetailScreenshot',
    'editor': 'testEventEditorScreenshot',
    'search': 'testEventSearchScreenshot',
    'calendars': 'testCalendarsFocusSetsScreenshot',
    'templates': 'testEventTemplatesScreenshot',
    'settings': 'testCalendarSettingsScreenshot',
}


def test_id(tree, screen='home'):
    """Read the test's real identifier rather than guessing a toolchain-specific prefix."""
    expected = 'CalendarJourneyUITests/' + SCREEN_TESTS[screen]
    found = []
    def visit(node):
        if not isinstance(node, dict):
            return
        key = node.get('nodeIdentifier','')
        if (node.get('nodeType') == 'Test Case' and
                key.rstrip('()').endswith(expected) and
                node.get('result') == 'Passed'):
            found.append(key)
        for child in node.get('children', []):
            visit(child)
    for node in tree.get('testNodes', []):
        visit(node)
    if len(found) != 1:
        raise ValueError(f'Expected one passing {screen} UI test; got {len(found)}')
    return found[0]

def export_ios(directory, dst, screen='home'):
    suites = json.loads((directory/'manifest.json').read_text())
    matches = []
    prefix = f'calendar-{screen}-reference-ios'
    for s in suites:
        for a in s.get('attachments', []):
            name = a.get('suggestedHumanReadableName','')
            filename = a.get('exportedFileName','')
            if name.startswith(prefix) and filename.endswith('.png') and Path(filename).name == filename:
                matches.append(directory/filename)
    if len(matches) != 1:
        raise ValueError(f'Expected exactly one named Calendar {screen} attachment; found {len(matches)}')
    dimensions(matches[0])
    shutil.copyfile(matches[0], dst)

def main():
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest='mode', required=True)
    e = commands.add_parser('ios-attachment')
    e.add_argument('directory', type=Path)
    e.add_argument('destination', type=Path)
    e.add_argument('--screen', choices=tuple(SCREEN_TESTS), default='home')
    i = commands.add_parser('ios-test-id')
    i.add_argument('tree', type=Path)
    i.add_argument('--screen', choices=tuple(SCREEN_TESTS), default='home')
    r = commands.add_parser('receipt')
    r.add_argument('capture', type=Path)
    r.add_argument('--platform', choices=('android','ios'), required=True)
    r.add_argument('--device', required=True)
    r.add_argument('--screen', choices=tuple(SCREEN_TESTS), default='home')
    r.add_argument('--expected', help='Exact physical pixel dimensions, if configured')
    args = parser.parse_args()
    if args.mode == 'ios-test-id':
        return print(test_id(json.loads(args.tree.read_text()), args.screen))
    if args.mode == 'ios-attachment':
        return export_ios(args.directory, args.destination, args.screen)
    width, height = dimensions(args.capture)
    if args.expected and f'{width}x{height}' != args.expected:
        raise ValueError(f'Wrong capture size: {width}x{height} vs {args.expected}')
    data = dict(platform=args.platform, device=args.device, width=width, height=height,
                screen=args.screen, fixture_date='2027-01-12', theme='light', file=args.capture.name,
                git_sha=os.environ.get('GITHUB_SHA'), run_id=os.environ.get('GITHUB_RUN_ID'),
                sha256=hashlib.sha256(args.capture.read_bytes()).hexdigest())
    args.capture.with_suffix('.json').write_text(json.dumps(data, indent=2)+'\n')
    print(json.dumps(data))
if __name__ == '__main__':
    main()
