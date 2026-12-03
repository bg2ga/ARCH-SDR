#!/bin/bash
set -e
STAMP=$(date +%Y%m%d-%H%M%S)
echo 1 | sudo -S cp /etc/nginx/sites-available/arch-sdr /etc/nginx/sites-available/arch-sdr.bak-sdr-gateway-$STAMP
echo 1 | sudo -S install -m 644 /tmp/arch-sdr.nginx.conf /etc/nginx/sites-available/arch-sdr
echo 1 | sudo -S /usr/sbin/nginx -t
echo 1 | sudo -S systemctl reload nginx
sleep 1
echo "== gateway health via 8073 =="
curl -sS --max-time 8 http://127.0.0.1:8073/arch-sdr/health
echo
echo "== presets via 8073 =="
curl -sS --max-time 8 http://127.0.0.1:8073/arch-sdr/api/presets | head -c 300
echo
echo "== AAC headers =="
curl -sSI --max-time 8 http://127.0.0.1:8073/arch-sdr/stream.aac || true
echo "== backup =="
ls -1 /etc/nginx/sites-available/arch-sdr.bak-sdr-gateway-* | tail -1
