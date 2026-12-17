import tempfile
import unittest
from pathlib import Path

from scroll_report import read_frames, summary


class ScrollReportTest(unittest.TestCase):
    def test_first_window_only_and_deadline_equality(self) -> None:
        history = """---PROFILEDATA---
Flags,IntendedVsync,FrameDeadline,GpuCompleted,FrameCompleted,
0,100,8000100,8000100,10000100,
0,100,25000100,24000100,26000100,
1,100,200,300,300,
---PROFILEDATA---
"""
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'swipe'
            path.write_text(history + history)
            frames = read_frames(path)
        self.assertEqual(len(frames), 2)
        self.assertIn("1/2 (50.00%) missed, 1/1", summary(frames))
        self.assertIn("max 26.00 ms, 1 over 25 ms", summary(frames))

    def test_pending_fold_frame_does_not_inflate_maximum(self) -> None:
        history = """Flags,IntendedVsync,FrameDeadline,GpuCompleted,FrameCompleted,IssueDrawCommandsStart,SwapBuffers,
0,100,8000100,7000100,7000100,1000100,4000100,
0,200,8000200,2314885530818453514,2314885530818453536,1000200,5000200,
---PROFILEDATA---
"""
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'swipe'
            path.write_text(history)
            result = summary(read_frames(path))
        self.assertIn("0/1 (0.00%)", result)
        self.assertIn("max 7.00 ms", result)
        self.assertIn("issue-to-swap P95 3.00 ms (1 frames)", result)

    def test_no_history_is_not_zero_jank(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'empty'
            path.write_text("No process found")
            with self.assertRaisesRegex(ValueError, "missing framestats"):
                read_frames(path)
