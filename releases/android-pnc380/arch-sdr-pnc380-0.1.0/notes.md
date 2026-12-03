# ARCH-SDR PNC380 0.1.0 原型

- 独立非触屏 PNC380 SDR 客户端，包名 cn.mlcia.archsdr.pnc380。
- 320x240 横屏，两列预设卡片，方向键移动，OK 选择，数字键 1-9 直选。
- 树莓派 arch-sdr-gateway 控制 OpenWebRX+ 的 profile、频率、模式、带宽和静噪。
- gateway 输出连续 AAC 音频，切换频段时保持播放器连接。
- 首批 9 个 HF/航空/VHF/UHF 预设。
- 当前原型先用于局域网真机验收；公网认证与 95 OTA 将在下一版接入。
