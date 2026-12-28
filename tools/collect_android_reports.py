#!/usr/bin/env python3
"""Combine Obsidian TXT reports received through WhatsApp, or diagnostic ZIPs, into Excel CSV.

The script never extracts a ZIP and limits the size of each report. No upload occurs.
"""
import argparse
import csv
import io
import json
from pathlib import Path
import re
import zipfile

MAX_REPORT = 4 * 1024 * 1024
MARKER = 'OBSIDIAN_REPORT_JSON_V1\t'
HEADERS = ['report_id', 'created_utc', 'app_version', 'build_code', 'manufacturer', 'model',
           'cpu_soc', 'android_build', 'gpu_driver', 'android', 'api', 'abis', 'total_ram_mb', 'available_ram_mb', 'process_pss_mb',
           'native_heap_mb', 'process_rss_mb', 'process_swap_mb', 'thermal_status', 'gpu', 'last_exit_reason', 'fps',
           'frame_p95_ms', 'render_distance', 'error', 'description']


def spreadsheet_value(value):
    text = str(value or '')[:4000]
    if text.lstrip().startswith(('=', '+', '-', '@')):
        text = "'" + text
    return text


def read_report(path):
    if path.stat().st_size > MAX_REPORT:
        raise ValueError('report exceeds 4 MiB')
    if path.suffix.lower() == '.zip':
        with zipfile.ZipFile(path) as archive:
            entry = archive.getinfo('resumen-excel.csv')
            if entry.file_size > MAX_REPORT:
                raise ValueError('CSV inside ZIP exceeds 4 MiB')
            text = archive.read(entry).decode('utf-8-sig')
        rows = list(csv.DictReader(io.StringIO(text), delimiter=';'))
        if len(rows) != 1:
            raise ValueError('expected one summary row')
        row = rows[0]
    elif path.suffix.lower() == '.json':
        row = json.loads(path.read_text(encoding='utf-8-sig')).get('spreadsheet_summary')
    else:
        text = path.read_text(encoding='utf-8-sig')
        lines = [line for line in text.splitlines() if line.startswith(MARKER)]
        if not lines:
            raise ValueError('not a Obsidian report (machine-readable summary missing)')
        row = json.loads(lines[-1][len(MARKER):])
    if not isinstance(row, dict) or not re.fullmatch(r'[a-fA-F0-9-]{36}', str(row.get('report_id', ''))):
        raise ValueError('missing or invalid report ID')
    if not set(HEADERS).issubset(row):
        raise ValueError('incomplete report summary')
    return {key: spreadsheet_value(row[key]) for key in HEADERS}


def collect(paths):
    rows, errors = {}, []
    for path in paths:
        try:
            row = read_report(path)
            rows[row['report_id']] = row  # TXT and ZIP for the same report are one case.
        except (OSError, ValueError, KeyError, TypeError, UnicodeError, zipfile.BadZipFile) as error:
            errors.append((path, str(error)))
    return sorted(rows.values(), key=lambda row: row['created_utc']), errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('reports', nargs='+', type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    paths = []
    for path in args.reports:
        paths.extend(sorted(p for p in path.iterdir() if p.suffix.lower() in {'.txt', '.zip', '.json'})) if path.is_dir() else paths.append(path)
    rows, errors = collect(paths)
    if not rows:
        raise SystemExit('No valid Obsidian reports; output was not modified.')
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open('w', encoding='utf-8-sig', newline='') as output:
        writer = csv.DictWriter(output, fieldnames=HEADERS, delimiter=';')
        writer.writeheader()
        writer.writerows(rows)
    print(f'{len(rows)} unique reports saved to {args.output}')
    for path, error in errors:
        print(f'Skipped {path.name}: {error}')


if __name__ == '__main__':
    main()
