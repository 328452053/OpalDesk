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

    def test_no_samples_not_zero_latency(self):
        self.assertEqual(motion.summarize('')['render_ring']['samples'], 0)
        self.assertIsNone(motion.summarize('')['render_ring']['p95_ms'])
        self.assertIsNone(motion.summarize('')['total_pss_kb'])


if __name__ == '__main__':
    unittest.main()
