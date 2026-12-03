#!/bin/bash
set -e
TARGET=/var/www/arch-sdr-update/arch-sdr-version.json
STAMP=$(date +%Y%m%d-%H%M%S)
echo 1 | sudo -S cp "$TARGET" "$TARGET.bak-95-transition-$STAMP"
echo 1 | sudo -S install -m 644 /tmp/arch-sdr-version.json "$TARGET"
echo "== transition manifest =="
curl -fsS --max-time 8 "http://127.0.0.1:8073/arch-sdr-version.json?t=$STAMP"
echo
echo "== status =="
curl -sS -o /dev/null -w "OTA HTTP %{http_code} type=%{content_type}\n" --max-time 8 "http://127.0.0.1:8073/arch-sdr-version.json"
echo "== backup =="
ls -1 "$TARGET".bak-95-transition-* | tail -1
