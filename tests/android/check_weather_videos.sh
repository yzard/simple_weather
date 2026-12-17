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
