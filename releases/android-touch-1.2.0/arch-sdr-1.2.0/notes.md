# ARCH-SDR 1.2.0

- 将安卓 APP 的 OTA 主更新源迁移到 ARCH 95 主更新服务器。
- 新 OTA 地址：https://hljrsa.cn:50113/releases/ota/arch-sdr-version.json
- versionCode 提升到 3，versionName 提升到 1.2.0，供 1.1.0 通过旧服务器过渡清单升级。
- 保留 1.1.0 的状态栏安全区、接收机侧栏收起/展开和 APP 内在线升级功能。
- 更新检查使用 HTTPS；SDR 页面仅对 mlcia.cn 和 192.168.7.16 保留明文访问例外。
