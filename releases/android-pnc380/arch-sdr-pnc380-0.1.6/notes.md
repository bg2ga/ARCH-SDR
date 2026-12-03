# ARCH-SDR PNC380 0.1.6

- 顶部“短波”后新增“收音”分类。
- 收音分类按频率升序包含 19 个哈尔滨、黑龙江省级和中央级 FM 频率。
- 新增 OpenWebRX WFM 高清音频解码和重采样。
- 改用 Media3 ExoPlayer，兼容 PNC380 Android 7。
- gateway 改为严格 20ms 实时节拍发送，修复音频缓冲增长与卡顿。
- PNC380 真机验证：90.4 MHz 哈尔滨综合广播可正常播放。
