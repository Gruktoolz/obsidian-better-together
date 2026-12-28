import importlib.util
import io
import csv
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('collector', ROOT / 'tools/collect_android_reports.py')
collector = importlib.util.module_from_spec(spec)
spec.loader.exec_module(collector)


class AndroidReportsTest(unittest.TestCase):
    def fixture(self):
        row = {key: '' for key in collector.HEADERS}
        row.update(report_id='12345678-1234-1234-1234-123456789abc',
                   model='TEST FIXTURE', created_utc='2026-10-29T00:00:00Z',
                   description='=HYPERLINK("not-real")')
        return row

    def test_txt_and_zip_are_deduplicated_and_formulas_are_inert(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            row = self.fixture()
            txt = root / 'report.txt'
            txt.write_text('Test fixture only\n' + collector.MARKER + json.dumps(row) + '\n')
            output = io.StringIO()
            writer = csv.DictWriter(output, fieldnames=collector.HEADERS, delimiter=';')
            writer.writeheader()
            writer.writerow(row)
            archive = root / 'report.zip'
            with zipfile.ZipFile(archive, 'w') as z:
                z.writestr('resumen-excel.csv', output.getvalue())
            rows, errors = collector.collect([txt, archive])
            self.assertEqual(errors, [])
            self.assertEqual(len(rows), 1)
            self.assertTrue(rows[0]['description'].startswith("'="))

    def test_unrelated_files_do_not_become_false_crash_cases(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'not-a-report.txt'
            path.write_text('hello')
            rows, errors = collector.collect([path])
            self.assertEqual(rows, [])
            self.assertEqual(len(errors), 1)

    def test_zip_member_is_bounded_without_extracting(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'too-large.zip'
            with zipfile.ZipFile(path, 'w', compression=zipfile.ZIP_DEFLATED) as z:
                z.writestr('resumen-excel.csv', 'x' * (collector.MAX_REPORT + 1))
            rows, errors = collector.collect([path])
            self.assertEqual(rows, [])
            self.assertIn('exceeds', errors[0][1])


if __name__ == '__main__':
    unittest.main()
