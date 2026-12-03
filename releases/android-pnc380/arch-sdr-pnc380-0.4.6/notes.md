# ARCH-SDR PNC380 0.4.6

- PNC380 机身音量键实际控制语音通话通道，APP 改为使用 STREAM_VOICE_CALL。
- AudioTrack 与音频焦点改为 USAGE_VOICE_COMMUNICATION，机身音量旋钮现在可以控制 APP 输出。
- 实测语音通话扬声器音量从 1 调到 3，STREAM_MUSIC 保持 10 不变。
- 保留固定 50% PCM 输出幅度、5 MHz 业余窗口、快速切频和完整退出功能。

APK SHA-256: 554a12c245b31cfa50f93a0219044bf0949245446162dc784d65fd1ef4737f53
