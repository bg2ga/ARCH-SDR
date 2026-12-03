# ARCH-SDR PNC380 0.1.0 原型

- 全新独立按键版 APP，包名 cn.mlcia.archsdr.pnc380。
- 复用 ARCH 公网版 PNC380 的两列卡片和方向键交互思路。
- 新增树莓派 arch-sdr-gateway，直接控制 OpenWebRX+。
- 新增连续 AAC 音频流，避免切换 profile 时 APP 重新连接。
- 首批内置 9 个预设频道。
- 当前先供局域网真机测试，公网认证和 95 OTA 后续接入。
