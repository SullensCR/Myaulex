import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location('compare_benchmarks', Path(__file__).with_name('compare-benchmarks.py'))
compare = importlib.util.module_from_spec(spec)
spec.loader.exec_module(compare)

class ComparisonTest(unittest.TestCase):
    def setUp(self):
        self.baseline = {'frames': 100, 'stopReason': 'duration complete', 'captureDurationMs': 60000,
                         'fpsAverage': 100, 'frameMsP99': 12}

    def test_medians_ranges_and_direction(self):
        candidate = dict(self.baseline, fpsAverage=110, frameMsP99=10)
        result = compare.compare([self.baseline] * 3, [candidate] * 3)
        self.assertFalse(result['warnings'])
        self.assertEqual(10, result['metrics']['fpsAverage']['changePercent'])
        self.assertLess(result['metrics']['frameMsP99']['changePercent'], 0)

    def test_duration_and_settings_warnings(self):
        candidate = dict(self.baseline, captureDurationMs=30000, memoryMaxBytes=4000)
        warnings = compare.compare([self.baseline], [candidate])['warnings']
        self.assertTrue(any('durations differ' in w for w in warnings))
        self.assertTrue(any('memoryMaxBytes' in w for w in warnings))
        self.assertTrue(any('Fewer than three' in w for w in warnings))

    def test_rejects_interrupted_or_truncated_runs(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / 'summary.json'
            for change in ({'truncated': True}, {'stopReason': 'world changed'}, {'frames': 1}):
                path.write_text(json.dumps(dict(self.baseline, **change)))
                with self.assertRaises(ValueError): compare.load(path)
            path.write_text(json.dumps(self.baseline))
            self.assertEqual(self.baseline, compare.load(path))

if __name__ == '__main__':
    unittest.main()
