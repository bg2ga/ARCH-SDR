#!/bin/bash
set -e
BASE=http://127.0.0.1:8073/arch-sdr
curl -sS -X POST -H 'Content-Type: application/json' -d '{"id":"u438500"}' "$BASE/api/select"
echo
sleep 2
curl -sS "$BASE/api/state"
echo
curl -sS --max-time 5 "$BASE/stream.aac" -o /tmp/arch-sdr-proxy.aac || true
stat -c '%n %s bytes' /tmp/arch-sdr-proxy.aac
ffprobe -v error -show_entries stream=codec_name,sample_rate,channels -of default=noprint_wrappers=1 /tmp/arch-sdr-proxy.aac
