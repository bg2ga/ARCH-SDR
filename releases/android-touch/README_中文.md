# ARCH-SDR Android 1.2.0

ARCH-SDR 是树莓派 OpenWebRX+ 的安卓客户端。

## 1.2.0 更新

- OTA 主更新源迁移到 ARCH 95 主更新服务器。
- 新版检查地址固定为：
  https://hljrsa.cn:50113/releases/ota/arch-sdr-version.json
- versionCode 提升到 3，因此旧版 1.1.0 可以通过旧服务器过渡清单升级。
- 保留 1.1.0 的状态栏安全区、接收机侧栏收起/展开和 APP 内在线升级功能。
- 更新检查只走 HTTPS；保留 SDR 所需的 mlcia.cn 和 192.168.7.16 明文访问例外。

## 安装

安装文件：ARCH-SDR-1.2.0.apk

最低支持 Android 6.0（API 23），目标 SDK 35。

## 登录

- 用户名：bg2ga
- 首次使用需要输入管理员提供的访问密码。
- 登录信息使用 Android Keystore + AES-GCM 加密保存在本机。

## 更新源

- OTA 目录：https://hljrsa.cn:50113/releases/ota
- 清单文件：arch-sdr-version.json
- 内网主库：http://192.168.28.95:8098/
- 公网页面：https://hljrsa.cn:50113/releases/

95 是唯一主更新库。旧服务器只保留一次性的过渡清单，不再作为永久更新源。

## 技术信息

- 包名：cn.mlcia.archsdr
- 版本：1.2.0
- versionCode：3
- 最低 SDK：23
- 目标 SDK：35
- 签名：v1 / v2 / v3
- 签名证书 SHA-256：8e75c41dc87a5f0deab61eee5f2426161f0ca9cbc7a5826e327714f73b064a39

## 构建与发布

构建：

    build-apk.bat

95 发布 slug：

    arch-sdr

发布目录：

    /srv/arch-releases/incoming/arch-sdr-1.2.0/

必须使用 arch-release-publish 发布，不要手工编辑 repository.json，不要覆盖历史版本。

签名密钥必须继续使用原 keystore；签名密钥和密码不得上传到公开 release。
