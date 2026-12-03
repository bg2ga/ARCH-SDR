#!/bin/bash
set -e
echo 1 | sudo -S apt-get update
echo 1 | sudo -S env DEBIAN_FRONTEND=noninteractive apt-get install -y python3-aiohttp
echo 1 | sudo -S mkdir -p /opt/arch-sdr-gateway
echo 1 | sudo -S install -m 644 /tmp/arch_sdr_gateway.py /opt/arch-sdr-gateway/arch_sdr_gateway.py
echo 1 | sudo -S install -m 644 /tmp/presets.json /opt/arch-sdr-gateway/presets.json
echo 1 | sudo -S install -m 644 /tmp/arch-sdr-gateway.service /etc/systemd/system/arch-sdr-gateway.service
echo 1 | sudo -S systemctl daemon-reload
echo 1 | sudo -S systemctl enable arch-sdr-gateway
echo 1 | sudo -S systemctl restart arch-sdr-gateway
sleep 2
echo "== service =="
systemctl --no-pager --full status arch-sdr-gateway || true
echo "== health =="
curl -sS --max-time 8 http://127.0.0.1:8099/arch-sdr/health
echo
echo "== presets =="
curl -sS --max-time 8 http://127.0.0.1:8099/arch-sdr/api/presets | head -c 1200
echo
