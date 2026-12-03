# ARCH-SDR PNC380 0.1.11

- 参考 ARCH 公网版网络对讲接收链路，改为无信号不发送音频、不发送静音保活流。
- 航空静噪按 RF S-meter 判断，阈值 -50 dB，低于门限时 APP 进入“静噪待机”。
- APP 待机使用 8 秒长轮询，信号出现后才建立 ADPCM 音频流并预缓冲约 200 ms。
- 移植 PNC380 安全 AudioTrack 生命周期：由写入线程释放，避免 Android 7 跨线程 HAL 崩溃。
- 音量键改为 APP 内音量控制，修复 PNC380 勿扰模式下的 SecurityException。
- 保留 48 kHz IMA-ADPCM 直解、跨波段切台优化、放大字体和航空 15 个频率。

APK SHA-256: 26257ef80aaf26cd8e1a8772a01c795e590f0e08aefdeecffa31fa2386a25798
