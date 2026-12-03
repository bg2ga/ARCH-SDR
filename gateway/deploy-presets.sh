#!/bin/bash
set -e
echo 1 | sudo -S install -m 644 /tmp/presets.json /opt/arch-sdr-gateway/presets.json
curl -sS --max-time 8 http://127.0.0.1:8099/arch-sdr/api/presets | head -c 500
echo
