# ARCH-SDR Android 1.1.0

ARCH-SDR 是树莓派 5 OpenWebRX+ 的安卓客户端。

## 1.1.0 更新

- 修复手机顶部状态栏遮挡“ARCH-SDR / 检查更新 / 退出登录”的问题。
- 修复顶部“接收机”按钮不能收起、再次点开右侧面板的问题。
- 新增在线升级：每次启动检查版本，有新版时在 APP 内下载并调起安卓安装器。
- 继续使用原有账号自动登录；网页端布局修复无需重新安装 APP 也会生效。

## 安装

安装文件：ARCH-SDR-1.1.0.apk

最低支持 Android 6.0（API 23），建议 Android 8.0 以上。
第一次从浏览器或其他来源安装时，需要在系统中允许“安装未知来源应用”。后续在线升级会复用该权限。

## 登录

第一次打开 APP 时输入：

- 用户名：bg2ga
- 密码：love2823

验证通过后，账号信息使用 Android Keystore + AES-GCM 加密保存在手机内。以后启动 APP 会自动验证并登录。
点击顶部“退出登录”可以清除保存的账号。

## 在线升级

APP 启动时会请求：

    http://mlcia.cn:8073/arch-sdr-version.json

发现 versionCode 大于当前版本时，会显示更新内容和“下载并安装”按钮。下载过程会校验：

- 文件大小
- SHA-256
- APK 包名
- versionCode
- APK 签名与当前 APP 是否为同一证书

任一校验失败都不会允许安装。

## 访问策略

- 局域网访问 http://192.168.7.16:8073/ ：不需要网页密码。
- 外网访问 http://mlcia.cn:8073/ ：必须通过用户名和密码验证。
- 安卓 APP：首次必须登录；以后自动登录。
- 升级清单和 APK 下载地址公开，仅用于更新；SDR 主界面仍然受账号验证保护。

## 技术信息

- 包名：cn.mlcia.archsdr
- 版本：1.1.0
- versionCode：2
- 最低 SDK：23
- 目标 SDK：35
- 签名：v1 / v2 / v3
- 签名证书 SHA-256：8e75c41dc87a5f0deab61eee5f2426161f0ca9cbc7a5826e327714f73b064a39

## 构建与发布

工程目录：

    D:\CODEX\OpenWebRX+\ARCH-SDR-Android

构建：

    build-apk.bat

发布更新：

    .\publish-update.ps1 -VersionCode 2 -VersionName "1.1.0" -Notes "本次更新内容"

详细步骤见 发布更新说明.md。

## 重要

必须妥善备份：keystore\arch-sdr-release.jks

Android 只允许使用同一签名证书的 APK 覆盖安装。以后发布升级版必须继续使用这个密钥，不能重新生成。

当前公网入口仍是 HTTP，Basic Auth 密码没有 TLS 加密保护；后续建议增加 HTTPS。
