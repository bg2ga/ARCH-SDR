#!/bin/bash
set -euo pipefail
arch-release-publish \
  --slug arch-sdr \
  --name "ARCH-SDR" \
  --version "1.2.0" \
  --version-code 3 \
  --category "SDR接收" \
  --description "树莓派 OpenWebRX+ 安卓客户端" \
  --source /srv/arch-releases/incoming/arch-sdr-1.2.0
