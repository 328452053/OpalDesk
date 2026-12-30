#!/usr/bin/env python3
"""Summarize Android gfxinfo framestats and meminfo without treating GPU completion as display presentation."""
import argparse
import csv
import json
import math
import re
from pathlib import Path

NS_PER_MS = 1_000_000
MAX_FRAME_NS = 3_000 * NS_PER_MS


def percentile(values, quantile):
    if not values:
        return None
    ordered = sorted(values)
    index = max(0, math.ceil(len(ordered) * quantile) - 1)
    return round(ordered[index], 2)


def distribution(values):
    return dict(samples=len(values), p50_ms=percentile(values, .50),
                p95_ms=percentile(values, .95), p99_ms=percentile(values, .99))


def integer_field(row, key):
    try:
        return int(row.get(key))
    except (TypeError, ValueError):
        return None


def optional_stamp(row, key):
    value = integer_field(row, key)
    return value if value is not None and value > 0 else None


def valid_frames(gfxinfo):
    for block in re.findall(r'^---PROFILEDATA---\s*\n(.*?)^---PROFILEDATA---',
                            gfxinfo, re.MULTILINE | re.DOTALL):
        for row in csv.DictReader(block.strip().splitlines()):
            try:
                frame = {key: int(row[key]) for key in (
                    'Flags', 'IntendedVsync', 'FrameCompleted', 'FrameDeadline')}
            except (KeyError, TypeError, ValueError):
                continue  # A damaged row must not hide the rest of a valid ring.
            duration = frame['FrameCompleted'] - frame['IntendedVsync']
            if frame['Flags'] != 0 or frame['IntendedVsync'] <= 0 or not 0 < duration < MAX_FRAME_NS:
                continue
            # Android event ids are opaque signed integers, unlike monotonic timestamps.
            frame['InputEventId'] = integer_field(row, 'InputEventId')
            for key in ('HandleInputStart', 'DrawStart', 'SyncQueued',
                        'CommandSubmissionCompleted', 'GpuCompleted'):
                frame[key] = optional_stamp(row, key)
            yield frame


def stage_window(frames, start, end):
    # These endpoints belong to the same frame. Never turn zero, sentinel, inverted or
    # unavailable timestamps into a fictitious zero-duration stage.
    return distribution([(f[end] - f[start]) / NS_PER_MS for f in frames
                         if f[start] is not None and f[end] is not None
                         and f['IntendedVsync'] <= f[start] < f[end] <= f['FrameCompleted']])


def summarize(gfxinfo, meminfo=''):
    frames = list(valid_frames(gfxinfo))
    render = [(f['FrameCompleted'] - f['IntendedVsync']) / NS_PER_MS for f in frames]
    handled = [(f['FrameCompleted'] - f['HandleInputStart']) / NS_PER_MS for f in frames
               if f['InputEventId'] and f['HandleInputStart'] is not None
               and f['IntendedVsync'] <= f['HandleInputStart'] < f['FrameCompleted']]
    deadline_samples = [f for f in frames if f['FrameDeadline'] > f['IntendedVsync']]
    misses = sum(f['FrameCompleted'] > f['FrameDeadline'] for f in deadline_samples)
    histogram = {key: int(match.group(1)) if (match := re.search(regex, gfxinfo, re.MULTILINE)) else None
                 for key, regex in {'frames': r'^Total frames rendered: (\d+)',
                                     'janky_frames': r'^Janky frames: (\d+)',
                                     'p50_ms': r'^50th percentile: (\d+)ms',
                                     'p95_ms': r'^95th percentile: (\d+)ms',
                                     'p99_ms': r'^99th percentile: (\d+)ms'}.items()}
    pss = re.search(r'TOTAL PSS:\s*(\d+)', meminfo)
    return dict(render_ring=distribution(render), handle_input_to_frame_complete=distribution(handled),
                ui_draw_to_sync_queue=stage_window(frames, 'DrawStart', 'SyncQueued'),
                gpu_submission_to_completion=stage_window(frames, 'CommandSubmissionCompleted', 'GpuCompleted'),
                ring_deadline_misses=misses, ring_frames_with_deadlines=len(deadline_samples),
                gfxinfo_histogram=histogram, total_pss_kb=int(pss.group(1)) if pss else None,
                input_to_present_ms=None,
                note='Ring may be bounded; histogram covers the reset interval. Handler-to-frame is not input-to-photon.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('gfxinfo', type=Path)
    parser.add_argument('--meminfo', type=Path)
    args = parser.parse_args()
    mem = args.meminfo.read_text(errors='replace') if args.meminfo else ''
    print(json.dumps(summarize(args.gfxinfo.read_text(errors='replace'), mem), indent=2))


if __name__ == '__main__':
    main()
