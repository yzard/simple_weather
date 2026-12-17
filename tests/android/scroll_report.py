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
        if min(deadline, completed, gpu) <= intended or max(completed, gpu) == 2**63 - 1:
            raise ValueError(f"{path}: incomplete frame at {intended}")
        frames.append(Frame(deadline - intended, completed - intended, gpu >= deadline))
    if not frames:
        raise ValueError(f"{path}: no complete frames")
    return frames


def summary(frames: list[Frame]) -> str:
    times = sorted(frame.duration_ns / 1_000_000 for frame in frames)
    short = [frame for frame in frames if frame.budget_ns < 10_000_000]
    missed = sum(frame.missed for frame in frames)
    return (
        f"{missed}/{len(frames)} ({100 * missed / len(frames):.2f}%) missed, "
        f"{sum(frame.missed for frame in short)}/{len(short)} with budgets under 10 ms, "
        f"P95 {times[math.ceil(len(times)*0.95)-1]:.2f} ms, "
        f"P99 {times[math.ceil(len(times)*0.99)-1]:.2f} ms, "
        f"max {times[-1]:.2f} ms, {sum(t>25 for t in times)} over 25 ms"
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dumps", type=Path, nargs="+")
    combined = []
    for path in parser.parse_args().dumps:
        frames = read_frames(path)
        print(path.name, summary(frames))
        combined.extend(frames)
    print("Combined", summary(combined))


if __name__ == "__main__":
    main()
