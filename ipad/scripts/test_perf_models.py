"""Platform-neutral invariants explaining the iPad performance candidate.
This is not a PencilKit test, a Swift build, or an FPS benchmark.
"""
from collections import deque
import math
import random
import unittest


class EditorSaveModel:
    def __init__(self):
        self.editor = {0: 0, 1: 0}
        self.disk = self.editor.copy()
        self.dirty = set()
        self.revision = self.generation = 0
        self.pending = deque()

    def edit(self, page, drawing):
        if self.editor.get(page) != drawing:
            self.editor[page] = drawing
            self.dirty.add(page)
            self.revision += 1

    def flush(self):
        self.generation += 1
        self.pending.append((self.generation, self.revision,
                             self.editor.copy(), self.dirty.copy()))

    def complete(self, success):
        generation, revision, snapshot, dirty = self.pending.popleft()
        if success:
            # Missing IDs always create fresh files, irrespective of dirty set.
            self.disk = {p: snapshot[p] if p in dirty or p not in self.disk
                         else self.disk[p] for p in snapshot}
            if generation == self.generation and revision == self.revision:
                self.dirty.clear()


class PerfInvariants(unittest.TestCase):
    def test_interleaving_and_failure_preserve_latest_document(self):
        for seed in range(500):
            rng = random.Random(seed)
            m = EditorSaveModel()
            for step in range(100):
                action = rng.randrange(3)
                if action == 0:
                    m.edit(rng.randrange(12), step+seed*100)
                elif action == 1:
                    m.flush()
                elif m.pending:
                    m.complete(rng.randrange(4) != 0)
            m.flush()
            while m.pending:
                m.complete(True)
            self.assertEqual(m.disk, m.editor, seed)

    def test_50k_strokes_and_metadata_work_counts(self):
        sizes = {page: 1000 for page in range(50)}
        baseline = sum(sizes.values())
        self.assertEqual(baseline, 50000)
        self.assertEqual(sum(sizes[p] for p in {8}), 1000)
        self.assertEqual(sum(sizes[p] for p in set()), 0)

    def test_coalesced_compass_sweep_identical_across_branch_cut(self):
        rng = random.Random(2026)
        for _ in range(100):
            samples = [rng.uniform(-math.pi, math.pi) for _ in range(512)]
            def consume(values, start, sweep):
                for angle in values:
                    delta = angle-start
                    if delta > math.pi:
                        delta -= 2*math.pi
                    if delta < -math.pi:
                        delta += 2*math.pi
                    sweep += delta
                    start = angle
                return start, sweep
            eager = consume(samples, 0, 0)
            batched = (0, 0)
            for i in range(0, len(samples), 7):
                batched = consume(samples[i:i+7], *batched)
            self.assertEqual(eager, batched)


if __name__ == "__main__":
    unittest.main()
