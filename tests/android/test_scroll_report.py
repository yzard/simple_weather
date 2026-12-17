import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from unittest.mock import patch

from scroll_report import main, read_frames, summary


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

    def test_first_five_are_selected_per_swipe(self) -> None:
        header = "Flags,IntendedVsync,FrameDeadline,GpuCompleted,FrameCompleted,AnimationStart,PerformTraversalsStart,"
        fast = "0,100,8000100,7000100,7000100,200,1000200,"
        slow = "0,100,25000100,21000100,21000100,200,18000200,"
        output = StringIO()
        with tempfile.TemporaryDirectory() as folder:
            paths = [Path(folder) / name for name in ('first', 'second')]
            paths[0].write_text("\n".join([header] + [fast] * 5 + [slow]))
            paths[1].write_text("\n".join([header, slow] + [fast] * 5))
            with patch("sys.argv", ["scroll_report", *map(str, paths)]), redirect_stdout(output):
                main()
        combined, initial = output.getvalue().splitlines()[-2:]
        self.assertIn("2 over 1/60 s", combined)
        self.assertIn("First five per swipe 0/10", initial)
        self.assertIn("1 over 1/60 s, animation P95 18.00 ms", initial)

    def test_deadline_at_submission_excludes_missing_timestamps(self) -> None:
        history = """Flags,IntendedVsync,FrameDeadline,GpuCompleted,FrameCompleted,CommandSubmissionCompleted,
0,100,8000100,10000100,10000100,8000100,
0,100,8000100,10000100,10000100,7000100,
0,100,8000100,10000100,10000100,0,
0,100,25000100,10000100,10000100,7000100,
---PROFILEDATA---
"""
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'swipe'
            path.write_text(history)
            self.assertIn("deadline reached by submission on 1/2 timed misses", summary(read_frames(path)))
