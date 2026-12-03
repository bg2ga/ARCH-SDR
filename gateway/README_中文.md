# ARCH-SDR PNC380 Gateway

树莓派 5 上的 OpenWebRX 控制桥和连续音频流服务。

## 功能

- 保持一个本机 OpenWebRX WebSocket 会话。
- 接收 APP 的预设 id。
- 自动发送 selectprofile / dspcontrol / setfrequency 相关命令。
- 设置频率、模式、带宽和静默。
- 丢弃 FFT，只保留解调后的音频。
- 把 ADPCM 音频解码成 PCM，再编码成连续 MP3 流。
- 无音频或切换 profile 时输出静音，避免 APP 播放器断开。

## 地址

局域网控制接口：

    http://192.168.7.16:8073/arch-sdr/

直连服务端口：

    http://127.0.0.1:8099/arch-sdr/

预设：

    GET /arch-sdr/api/presets

状态：

    GET /arch-sdr/api/state

选择预设：

    POST /arch-sdr/api/select
    Content-Type: application/json
    {"id":"h07050lsb"}

音频流：

    GET /arch-sdr/stream.mp3

## 服务

安装：

    sudo bash install.sh

查看日志：

    journalctl -u arch-sdr-gateway -f

重启：

    sudo systemctl restart arch-sdr-gateway

## 预设

编辑：

    /opt/arch-sdr-gateway/presets.json

每个预设必须写明：

- profile：例如 rsp1|40m
- freq：绝对频率 Hz
- mode：lsb/usb/cw/am/nfm/wfm
- lowCut/highCut
- squelchMode：off/auto
- squelchDb：OpenWebRX squelch_level

修改后重启 gateway。

## 注意

- 这是第一阶段原型，先用局域网访问验证交互和音频。
- 公网和 APP 身份验证要在 Nginx/APP 层继续接入。
- OpenWebRX 的中心频率是共享的；当前按单控制终端设计。
