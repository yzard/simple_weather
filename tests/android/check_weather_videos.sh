#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../src/android/app/src/main/res/raw"

clips=(sky_*.mp4)
if [[ ${#clips[@]} != 25 ]]; then
    echo "Expected 25 weather videos, found ${#clips[@]}" >&2
    exit 1
fi
for clip in "${clips[@]}"; do
    metadata=$(ffprobe -v error -select_streams v:0 \
        -show_entries stream=codec_name,width,height,r_frame_rate,avg_frame_rate,nb_frames,duration \
        -of csv=p=0 "$clip")
    case "$metadata" in
        hevc,2160,3840,60/1,60/1,12.000000,720|hevc,2160,3840,60/1,60/1,14.000000,840) ;;
        *) echo "Unexpected video format in $clip ($metadata)" >&2; exit 1 ;;
    esac
    ffmpeg -nostdin -v error -xerror -i "$clip" -map 0:v:0 -f null -
    echo "$clip OK"
done

# The top edge of the card crosses row 182. Frames must include both the
# airborne splash aligned to the rim, on the same five-second loop.
python3 - <<'PY'
from pathlib import Path

for density in ("light", "heavy"):
    path = Path(f"splash_{density}.webp")
    raw = path.read_bytes()
    assert raw[:4] == b"RIFF" and raw[8:12] == b"WEBP", path
    assert raw[12:16] == b"VP8X", path
    assert 1 + int.from_bytes(raw[24:27], "little") == 2160, path
    assert 1 + int.from_bytes(raw[27:30], "little") == 202, path
    offset = 12
    durations = []
    impacts = 0
    while offset < len(raw):
        size = int.from_bytes(raw[offset + 4 : offset + 8], "little")
        chunk = raw[offset + 8 : offset + 8 + size]
        if raw[offset : offset + 4] == b"ANMF":
            top = 2 * int.from_bytes(chunk[3:6], "little")
            height = 1 + int.from_bytes(chunk[9:12], "little")
            durations.append(int.from_bytes(chunk[12:15], "little"))
            if top < 182 and top + height >= 175:
                impacts += 1
        offset += 8 + size + size % 2
    assert len(durations) == 300 and sum(durations) == 5000 and set(durations) == {16, 17}, path
    assert impacts >= 285, (path, impacts)
    print(f"{path} OK ({impacts} frames with impacts)")
PY
