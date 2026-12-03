#!/bin/bash
set -e
curl -sS --max-time 5 http://127.0.0.1:8073/arch-sdr/stream.mp3 -o /tmp/arch-sdr-fm.mp3 || true
stat -c '%n %s bytes' /tmp/arch-sdr-fm.mp3
ffprobe -v error -show_entries stream=codec_name,sample_rate,channels -of default=noprint_wrappers=1 /tmp/arch-sdr-fm.mp3
ffmpeg -hide_banner -i /tmp/arch-sdr-fm.mp3 -af volumedetect -f null - 2>&1 | grep -E 'mean_volume|max_volume'
