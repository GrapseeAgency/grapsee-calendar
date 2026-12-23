import json
from pathlib import Path
import struct
import tempfile
import unittest
import zlib
from screen_receipt import dimensions, export_ios, test_id


def png():
    # A valid tiny 2x3 RGB fixture independent of the reference or calendar.
    def chunk(name, data):
        return struct.pack('>I', len(data))+name+data+struct.pack('>I', zlib.crc32(name+data))
    return (b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR', struct.pack('>IIBBBBB',2,3,8,2,0,0,0))+
            chunk(b'IDAT',zlib.compress(bytes(3*(1+2*3))))+chunk(b'IEND',b''))

class CaptureGateTests(unittest.TestCase):
    def test_real_id(self):
        node = {'nodeType':'Test Case', 'nodeIdentifier':'CalendarJourneyUITests/testCalendarHomeScreenshot()', 'result':'Passed'}
        interaction = dict(node, nodeIdentifier='CalendarJourneyUITests/testReferenceMonthHomeAndInteractions()', result='Failed')
        tree = {'testNodes':[{'children':[node, interaction]}]}
        self.assertEqual(test_id(tree), node['nodeIdentifier'])
        for bad in ([], [node, node], [dict(node, result='Skipped')], [dict(node, result='Failed')], [interaction], [dict(node,nodeIdentifier='someOtherTest()')]):
            with self.assertRaises(ValueError):
                test_id({'testNodes':bad})

    def test_agenda_selection_and_attachment_while_other_test_fails(self):
        agenda = {'nodeType':'Test Case', 'nodeIdentifier':'CalendarJourneyUITests/testCalendarAgendaScreenshot()', 'result':'Passed'}
        home = dict(agenda, nodeIdentifier='CalendarJourneyUITests/testCalendarHomeScreenshot()', result='Failed')
        data = {'testNodes':[agenda, home]}
        self.assertEqual(test_id(data, 'agenda'), agenda['nodeIdentifier'])
        with self.assertRaises(ValueError):
            test_id(data, 'home')
        with tempfile.TemporaryDirectory() as t:
            folder = Path(t)
            (folder/'shown.png').write_bytes(png())
            selection = [{'attachments':[{'exportedFileName':'shown.png', 'suggestedHumanReadableName':'calendar-agenda-reference-ios'}]}]
            (folder/'manifest.json').write_text(json.dumps(selection))
            with self.assertRaises(ValueError):
                export_ios(folder, folder/'actual.png', 'home')
            export_ios(folder, folder/'actual.png', 'agenda')
            self.assertEqual(dimensions(folder/'actual.png'), (2,3))

    def test_independent_timeline_and_year_ids(self):
        targets = {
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
        def node(method, status):
            return dict(nodeType='Test Case', nodeIdentifier=f'CalendarJourneyUITests/{method}()', result=status)
        tree = {'testNodes':[node(method, 'Passed') for method in targets.values()] +
                              [node('testTimetableNavigationAndTimedCreation', 'Failed')]}
        for screen, method in targets.items():
            with self.subTest(screen=screen):
                self.assertEqual(test_id(tree, screen), node(method, 'Passed')['nodeIdentifier'])
                with self.assertRaises(ValueError):
                    test_id({'testNodes':[node(method, 'Failed')]}, screen)

    def test_png(self):
        with tempfile.TemporaryDirectory() as t:
            p = Path(t)/'x'
            p.write_bytes(png())
            self.assertEqual(dimensions(p), (2,3))
            for bad in (b'', png()[:-1], png()[:-5]+b'wrong'):
                p.write_bytes(bad)
                with self.assertRaises(ValueError):
                    dimensions(p)

    def test_only_named_png(self):
        with tempfile.TemporaryDirectory() as t:
            directory = Path(t)
            file = directory/'export.png'
            file.write_bytes(png())
            a = dict(exportedFileName=file.name, suggestedHumanReadableName='calendar-home-reference-ios_0.png')
            def manifest(items):
                (directory/'manifest.json').write_text(json.dumps([{'attachments':items}]))
            dst = directory/'selected.png'
            manifest([dict(a,suggestedHumanReadableName='random.png'), a])
            export_ios(directory,dst)
            self.assertEqual(file.read_bytes(),dst.read_bytes())
            for rows in ([],[a,a],[dict(a,exportedFileName='../export.png')],[dict(a,suggestedHumanReadableName='other')]):
                manifest(rows)
                with self.assertRaises(ValueError):
                    export_ios(directory,dst)

if __name__ == '__main__':
    unittest.main()
