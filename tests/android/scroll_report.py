"""Summarize one fresh gfxinfo framestats dump per swipe without exporting window names."""

import argparse
import csv
import math
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Frame:
    budget_ns: int
    duration_ns: int
    missed: bool
    issue_to_swap_ns: int | None
    animation_ns: int | None
    submission_ns: int | None


def read_frames(path: Path) -> list[Frame]:
    lines = path.read_text().splitlines()
    start = next((index for index, line in enumerate(lines) if line.startswith("Flags,")), None)
    if start is None:
        raise ValueError(f"{path}: missing framestats CSV header")
    # Samsung prints process and window summaries. Read the first history only.
    end = next(
        (index for index in range(start + 1, len(lines)) if lines[index].strip() == "---PROFILEDATA---"), len(lines)
    )
    frames = []
    for row in csv.DictReader(lines[start:end]):
        if row['Flags'] != '0':
            continue
        intended = int(row['IntendedVsync'])
        deadline = int(row['FrameDeadline'])
        gpu = int(row['GpuCompleted'])
        completed = int(row['FrameCompleted'])
        # An in-flight Fold frame can still contain eight ASCII spaces. Android
        # excludes it from Total frames rendered until completion.
        if completed == 0x2020202020202020:
            continue
        if min(deadline, completed, gpu) <= intended or max(completed, gpu) == 2**63 - 1:
            raise ValueError(f"{path}: incomplete frame at {intended}")
        issue_to_swap = None
        if 'IssueDrawCommandsStart' in row and 'SwapBuffers' in row:
            issue = int(row['IssueDrawCommandsStart'])
            swap = int(row['SwapBuffers'])
            if intended <= issue <= swap:
                issue_to_swap = swap - issue
        animation = None
        if 'AnimationStart' in row and 'PerformTraversalsStart' in row:
            start_ns = int(row['AnimationStart'])
            traversal = int(row['PerformTraversalsStart'])
            if intended <= start_ns <= traversal <= completed:
                animation = traversal - start_ns
        submitted = int(row.get("CommandSubmissionCompleted") or 0)
        submission_ns = submitted - intended if intended <= submitted <= completed else None
        frames.append(
            Frame(deadline - intended, completed - intended, gpu >= deadline, issue_to_swap, animation, submission_ns)
        )
    if not frames:
        raise ValueError(f"{path}: no complete frames")
    return frames


def summary(frames: list[Frame]) -> str:
    times = sorted(frame.duration_ns / 1_000_000 for frame in frames)
    short = [frame for frame in frames if frame.budget_ns < 10_000_000]
    missed = sum(frame.missed for frame in frames)
    intervals = sorted(frame.issue_to_swap_ns / 1_000_000 for frame in frames if frame.issue_to_swap_ns is not None)
    animations = sorted(frame.animation_ns / 1_000_000 for frame in frames if frame.animation_ns is not None)
    render = ""
    if intervals:
        render = f", issue-to-swap P95 {intervals[math.ceil(len(intervals)*0.95)-1]:.2f} ms ({len(intervals)} frames)"
    if animations:
        render += f", animation P95 {animations[math.ceil(len(animations)*0.95)-1]:.2f} ms ({len(animations)} frames)"
    misses = [frame for frame in frames if frame.missed and frame.submission_ns is not None]
    if misses:
        late = sum(frame.submission_ns >= frame.budget_ns for frame in misses)
        render += f", deadline reached by submission on {late}/{len(misses)} timed misses"
    return (
        f"{missed}/{len(frames)} ({100 * missed / len(frames):.2f}%) missed, "
        f"{sum(frame.missed for frame in short)}/{len(short)} with budgets under 10 ms, "
        f"P95 {times[math.ceil(len(times)*0.95)-1]:.2f} ms, "
        f"P99 {times[math.ceil(len(times)*0.99)-1]:.2f} ms, "
        f"max {times[-1]:.2f} ms, {sum(t>25 for t in times)} over 25 ms, "
        f"{sum(frame.duration_ns * 60 > 1_000_000_000 for frame in frames)} over 1/60 s{render}"
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dumps", type=Path, nargs="+")
    combined = []
    initial = []
    for path in parser.parse_args().dumps:
        frames = read_frames(path)
        print(path.name, summary(frames))
        combined.extend(frames)
        initial.extend(frames[:5])
    print("Combined", summary(combined))
    print("First five per swipe", summary(initial))


if __name__ == "__main__":
    main()
