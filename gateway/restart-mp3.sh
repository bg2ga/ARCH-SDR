#!/bin/bash
set -e
echo 1 | sudo -S install -m 644 /tmp/arch_sdr_gateway.py /opt/arch-sdr-gateway/arch_sdr_gateway.py
echo 1 | sudo -S systemctl restart arch-sdr-gateway
sleep 2
curl -sS --max-time 8 http://127.0.0.1:8099/arch-sdr/health
echo
curl -sS -X POST -H 'Content-Type: application/json' -d '{"id":"h07050lsb"}' http://127.0.0.1:8099/arch-sdr/api/select
echo
sleep 1
curl -sS --max-time 5 http://127.0.0.1:8099/arch-sdr/stream.mp3 -o /tmp/arch-sdr-test.mp3 || true
stat -c '%n %s bytes' /tmp/arch-sdr-test.mp3
ffprobe -v error -show_entries stream=codec_name,sample_rate,channels -of default=noprint_wrappers=1 /tmp/arch-sdr-test.mp3
