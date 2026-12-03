# ARCH-SDR PNC380 0.1.12

- 无信号时网关完全不发送音频；APP 释放 AudioTrack 并进入“静噪待机”。
- 待机状态改为 8 秒长轮询，不再发送静音音频，也不再高频轮询。
- 信号超过 RF S-meter 门限后才建立 ADPCM 音频流，预缓冲约 200 ms 播放。
- 航空 15 个频率统一使用自动静噪，门限 -50 dB。
- 参考 ARCH 公网版网络对讲模式，移植 PNC380 安全 AudioTrack 释放、短预缓冲和空闲结束逻辑。
- 修复音量键在 PNC380 勿扰模式下触发 SecurityException 的问题。
- 保留 48 kHz IMA-ADPCM 直解、跨波段快速切换和放大字体。

APK SHA-256: 5faada9447ad436c7b32985b4d120371e0aa920968865a3cfac856131cf9d2a7
