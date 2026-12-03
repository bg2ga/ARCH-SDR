#!/bin/bash
set -e
BASE=http://127.0.0.1:8099
echo "== select 7050 =="
curl -sS -X POST -H 'Content-Type: application/json' -d '{"id":"h07050lsb"}' "$BASE/arch-sdr/api/select"
echo
sleep 2
curl -sS "$BASE/arch-sdr/api/state"
echo
echo "== capture AAC =="
curl -sS --max-time 6 "$BASE/arch-sdr/stream.aac" -o /tmp/arch-sdr-test.aac || true
stat -c '%n %s bytes' /tmp/arch-sdr-test.aac
ffprobe -v error -show_entries stream=codec_name,sample_rate,channels -of default=noprint_wrappers=1 /tmp/arch-sdr-test.aac
echo "== select air =="
curl -sS -X POST -H 'Content-Type: application/json' -d '{"id":"air121500"}' "$BASE/arch-sdr/api/select"
echo
sleep 2
curl -sS "$BASE/arch-sdr/api/state"
echo
