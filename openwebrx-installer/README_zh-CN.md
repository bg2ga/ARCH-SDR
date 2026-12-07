# ARCH OpenWebRX 树莓派5一键安装包

版本：`1.0.1`

适用于：

- Raspberry Pi 5
- Raspberry Pi OS 64 位 / Debian 12 Bookworm 或 Debian 13 Trixie
- aarch64 / arm64
- SDRplay RSP1（需要另外安装官方 SDRplay API v3）或其他可由 OpenWebRX 配置的 SDR

## 一键安装

```bash
curl -fsSL https://hljrsa.cn:50113/releases/apps/arch-openwebrx/1.0.1/install-online.sh | sudo bash
```

安装完成后会显示网页地址、用户名和随机生成的密码。密码同时保存在：

```text
/root/.arch-openwebrx-credentials
```

该文件权限为 `0600`，只有 root 可读。

### 自定义用户名和密码

```bash
curl -fsSL https://hljrsa.cn:50113/releases/apps/arch-openwebrx/1.0.1/install-online.sh | \
  sudo env ARCH_USER=admin ARCH_PASSWORD='换成你的密码' bash
```

也可以通过环境变量覆盖初始接收站名称和位置：

```bash
curl -fsSL https://hljrsa.cn:50113/releases/apps/arch-openwebrx/1.0.1/install-online.sh | \
  sudo env \
    ARCH_USER=admin \
    ARCH_PASSWORD='换成你的密码' \
    ARCH_RECEIVER_NAME='我的ARCH-SDR' \
    ARCH_RECEIVER_LOCATION='中国 哈尔滨' \
    ARCH_RECEIVER_COUNTRY='CN' \
    bash
```

## 手动下载压缩包

从发布页下载 `arch-openwebrx-rpi5-1.0.1.tar.gz`，然后：

```bash
tar -xzf arch-openwebrx-rpi5-1.0.1.tar.gz
cd arch-openwebrx-rpi5-1.0.1
sudo bash install.sh
```

## 安装后访问

假设树莓派 IP 为 `192.168.1.50`：

- OpenWebRX 网页：`http://192.168.1.50:8073/`
- APP 控制接口：`http://192.168.1.50:8073/arch-sdr/`
- OpenWebRX 内部端口：`127.0.0.1:8075`
- Gateway 内部端口：`127.0.0.1:8099`

局域网地址默认免密码；公网和 APP 访问需要 Nginx Basic Auth 用户名和密码。

不要把 `8075`、`8099` 直接暴露到公网。外网建议使用 HTTPS 反向代理、WireGuard 或 Tailscale。

## RSP1 / SDRplay API

OpenWebRX 使用 SDRplay 官方 API 控制 RSP1。由于 SDRplay API 是厂商软件，本发行包不直接再分发其二进制文件。

如果尚未安装 SDRplay API：

1. 打开 `https://www.sdrplay.com/downloads/`
2. 下载适用于 Linux ARM64 的 SDRplay API v3.15 或更新版本
3. 按厂商说明安装
4. 重新应用 ARCH 层并检查：

```bash
sudo arch-openwebrx-reapply
sudo arch-openwebrx-doctor
```

检查正确时应看到：

```text
SDRplay API v3 已安装
sdrplay API 服务运行中
检测到 SDRplay USB 设备
```

## 包含内容

- OpenWebRX+ 1.2.125 的 ARM 全架构重打包版本
- ARCH 简体中文界面、移动端布局和数字模式目录
- OpenWebRX 频率直调、滤波器重置、模式快捷入口等补丁
- 当前 53 个 ARCH 接收机 profile
- ARCH-SDR Gateway：频道切换、静噪、DMR 元数据、ADPCM 音频
- 预置 FT8、APRS、DMR 等解码依赖
- Nginx 8073 反向代理和 Basic Auth
- 局域网免密、公网需登录的访问规则
- SDRplay API 守护定时器（检测到 API 后启用）
- 维护检查工具

## 不包含

- SDRplay API 专有二进制
- 本机 OpenWebRX 用户数据库
- 本机 Wi-Fi 密码
- 本机 APRS、MQTT、上报服务凭据
- SSH 私钥、TLS 私钥或任何签名密钥
- RadioID 的 22 MB 动态数据库（由 OpenWebRX 功能后续更新）

## 常用维护命令

```bash
sudo arch-openwebrx-doctor
sudo systemctl status openwebrx arch-sdr-gateway nginx
sudo journalctl -u openwebrx -f
sudo journalctl -u arch-sdr-gateway -f
```

重新应用 ARCH 界面和配置层：

```bash
sudo arch-openwebrx-reapply
```

重新应用默认不会覆盖已有 `settings.json`。如确实要恢复默认 53 个频道配置：

```bash
sudo env ARCH_REPLACE_SETTINGS=1 arch-openwebrx-reapply
```

## 版本策略

为避免 OpenWebRX+ 后续版本破坏当前已验证的 ARCH 前端和直调补丁，安装脚本会锁定：

```text
openwebrx = 1.2.125
```

以后升级应使用 ARCH 发布的新一键安装包，而不是直接执行普通 `apt upgrade` 覆盖。