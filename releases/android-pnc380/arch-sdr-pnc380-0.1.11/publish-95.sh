#!/bin/bash
set -euo pipefail
arch-release-publish \
  --slug arch-sdr-pnc380 \
  --name "ARCH-SDR PNC380" \
  --version "0.1.11" \
  --version-code 12 \
  --category "SDR接收" \
  --description "海能达 PNC380 非触屏按键版 OpenWebRX+ 客户端" \
  --source /srv/arch-releases/incoming/arch-sdr-pnc380-0.1.11
