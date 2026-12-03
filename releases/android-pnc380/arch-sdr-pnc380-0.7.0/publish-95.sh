#!/bin/bash
set -euo pipefail
arch-release-publish \
  --slug arch-sdr-pnc380 \
  --name "ARCH-SDR" \
  --version "0.7.0" \
  --version-code 88 \
  --category "SDR接收" \
  --description "支持海能达 PNC380/PDC760 及高分辨率 Android 手机的 OpenWebRX+ 客户端" \
  --source /srv/arch-releases/incoming/arch-sdr-pnc380-0.7.0
