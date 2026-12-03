#!/bin/bash
set -e
echo 1 | sudo -S install -m 644 /tmp/arch_sdr_gateway.py /opt/arch-sdr-gateway/arch_sdr_gateway.py
echo 1 | sudo -S install -m 644 /tmp/presets.json /opt/arch-sdr-gateway/presets.json
echo 1 | sudo -S systemctl restart arch-sdr-gateway
sleep 3
curl -sS --max-time 8 http://127.0.0.1:8099/arch-sdr/health
echo
curl -sS -X POST -H 'Content-Type: application/json' -d '{"id":"h07050lsb"}' http://127.0.0.1:8099/arch-sdr/api/select
echo
sleep 2
curl -sS --max-time 8 http://127.0.0.1:8099/arch-sdr/api/state
echo
