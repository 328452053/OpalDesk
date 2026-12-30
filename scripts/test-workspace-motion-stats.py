import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location('motion', Path(__file__).with_name('workspace-motion-stats.py'))
motion = importlib.util.module_from_spec(spec)
spec.loader.exec_module(motion)


class MotionStatsTest(unittest.TestCase):
    def test_real_time_vs_handler_metric_and_memory(self):
        raw = ('Total frames rendered: 2\nJanky frames: 1 (50%)\n95th percentile: 30ms\n'
               '---PROFILEDATA---\nFlags,IntendedVsync,FrameCompleted,FrameDeadline,InputEventId,HandleInputStart,\n'
               '0,100000000,110000000,116000000,1,101000000,\n'
               '0,200000000,230000000,216000000,0,201000000,\n'
               '1,300000000,310000000,316000000,3,301000000,\n'
               '0,400000000,9223372036854775807,416000000,4,401000000,\n'
               '---PROFILEDATA---\n')
        stats = motion.summarize(raw, 'TOTAL PSS: 21345')
        self.assertEqual(stats['render_ring'], {'samples': 2, 'p50_ms': 10., 'p95_ms': 30., 'p99_ms': 30.})
        self.assertEqual(stats['handle_input_to_frame_complete']['p95_ms'], 9.)
        self.assertEqual(stats['ring_deadline_misses'], 1)
        self.assertEqual(stats['gfxinfo_histogram']['p95_ms'], 30)
        self.assertEqual(stats['total_pss_kb'], 21345)
        self.assertIsNone(stats['input_to_present_ms'])

    def test_stage_windows_exclude_sentinels_missing_malformed_and_reversed_rows(self):
        head = ('Flags,IntendedVsync,FrameCompleted,FrameDeadline,DrawStart,SyncQueued,'
                'CommandSubmissionCompleted,GpuCompleted')
        raw = '\n'.join(['---PROFILEDATA---', head,
                         '0,100000000,130000000,116000000,102000000,104000000,106000000,128000000',
                         '0,invalid,230000000,216000000,0,0,0,0',
                         '0,300000000,330000000,316000000,bad,304000000,306000000,9223372036854775807',
                         '0,400000000,430000000,416000000,408000000,402000000,410000000,429000000',
                         '---PROFILEDATA---'])
        summary = motion.summarize(raw)
        self.assertEqual(summary['render_ring']['samples'], 3)
        self.assertEqual(summary['gpu_submission_to_completion']['samples'], 2)
        self.assertEqual(summary['gpu_submission_to_completion']['p95_ms'], 22.)
        self.assertEqual(summary['ui_draw_to_sync_queue']['samples'], 1)
        self.assertEqual(summary['ui_draw_to_sync_queue']['p95_ms'], 2.)
        self.assertEqual(motion.summarize('')['ui_draw_to_sync_queue']['p95_ms'], None)
        self.assertIsNone(summary['input_to_present_ms'])

    def test_nonpositive_vsync_and_absent_stages_are_not_timestamps(self):
        header = "Flags,IntendedVsync,FrameCompleted,FrameDeadline,DrawStart,SyncQueued,InputEventId,HandleInputStart"
        raw = "\n".join(["---PROFILEDATA---", header,
                         "0,0,30000000,16000000,,2000000,1,",
                         "0,-1,30000000,16000000,1,2000000,1,-1",
                         "0,100000000,130000000,116000000,,102000000,1,",
                         "0,200000000,230000000,216000000,0,202000000,1,0",
                         "---PROFILEDATA---"])
        data = motion.summarize(raw)
        self.assertEqual(data["render_ring"]["samples"], 2)
        self.assertEqual(data["ring_frames_with_deadlines"], 2)
        for stage in ("ui_draw_to_sync_queue", "gpu_submission_to_completion", "handle_input_to_frame_complete"):
            self.assertEqual(data[stage]["samples"], 0)
            self.assertIsNone(data[stage]["p95_ms"])

    def test_signed_event_identifier_is_not_a_timestamp(self):
        raw = "\n".join(["---PROFILEDATA---",
                         "Flags,IntendedVsync,FrameCompleted,FrameDeadline,InputEventId,HandleInputStart",
                         "0,100000000,130000000,116000000,-864525474,101000000",
                         "---PROFILEDATA---"])
        self.assertEqual(motion.summarize(raw)["handle_input_to_frame_complete"]["p95_ms"], 29.)

    def test_no_samples_not_zero_latency(self):
        self.assertEqual(motion.summarize('')['render_ring']['samples'], 0)
        self.assertIsNone(motion.summarize('')['render_ring']['p95_ms'])
        self.assertIsNone(motion.summarize('')['total_pss_kb'])


if __name__ == '__main__':
    unittest.main()
