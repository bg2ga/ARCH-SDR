# ARCH-SDR卫星

独立 Android 应用，包名 `cn.mlcia.archsdr.satellite`，用于 Airspy R2 的卫星接收、图像解码和寻星。

## 当前版本

- 版本：0.2.4
- versionCode：7
- 最低系统：Android 8.0（API 26）
- 架构：arm64-v8a、armeabi-v7a
- 解码：SatDump 1.2.2 原生卫星插件和管线目录
- 寻星：TLE 搜索、方位角、仰角、距离、AOS/LOS
- 界面：Apple 风格深色移动界面，接收/寻星/设置三页
- 升级：`https://hljrsa.cn:50113/releases/ota/arch-sdr-satellite-version.json`

## 硬件链路

```text
1.8 米正馈天线
→ 1.69 GHz 振子
→ 1.69 GHz 带通滤波器
→ 1.69 GHz 外部 LNA（独立供电）
→ Airspy R2
→ USB OTG
→ Android 手机
```

没有 LNB，没有本振和 IF 换算。Airspy 直接调谐到 1692.14 MHz（LRIT）或 1695.4 MHz（HRIT）。Bias-T 默认关闭。

## 构建

需要：

- Android SDK Platform 35
- Build Tools 35.0.0
- NDK 25.2.9519653
- CMake 3.22.1
- JDK 17
- Python 3 + Mako（仅生成 VOLK 头文件时需要）

主要命令：

```powershell
# arm64 native bridge
cmake -S native-bridge -B native-bridge/build-direct -G Ninja `
  -DCMAKE_TOOLCHAIN_FILE="D:/CODEX/OpenWebRX+/tools/android-sdk/ndk/25.2.9519653/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DCMAKE_BUILD_TYPE=Release
cmake --build native-bridge/build-direct --config Release

# armv7 native bridge
cmake -S native-bridge -B native-bridge/build-armeabi -G Ninja `
  -DCMAKE_TOOLCHAIN_FILE="D:/CODEX/OpenWebRX+/tools/android-sdk/ndk/25.2.9519653/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=armeabi-v7a -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release `
  -DSATDUMP_PREBUILT="$PWD/armv7-native/lib/armeabi-v7a"
cmake --build native-bridge/build-armeabi --config Release

powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1
```

产物在 `dist/ARCH-SDR-Satellite-0.2.4.apk`。

## 发布到 95

按 95 主更新库规范，将 APK、源码包、压缩包和 `notes.md` 放到：

```text
/srv/arch-releases/incoming/arch-sdr-satellite-0.2.4/
```

然后执行：

```bash
arch-release-publish \
  --slug arch-sdr-satellite \
  --name "ARCH-SDR卫星" \
  --version 0.2.4 \
  --version-code 7 \
  --category "SDR接收" \
  --description "Airspy R2 直采 GK-2A LRIT/HRIT 红外云图接收" \
  --source /srv/arch-releases/incoming/arch-sdr-satellite-0.2.0
```

不要手工修改 `repository.json`，不要覆盖历史版本目录。

## 许可证与来源

本项目复用 SatDump 1.2.2 的原生核心、Airspy 插件和卫星管线插件。SatDump 为 GPL-3.0，许可证全文见 `LICENSES/SatDump-GPL-3.0.txt`。发布时需同时保留源码来源说明。

SatDump 源码目录：`D:/CODEX/OpenWebRX+/server/satdump-v1.2.2/source`。

## 已知限制

- Airspy R2 尚未到货，当前构建只能完成编译、JNI 链接、APK 签名与资源完整性验证；天线和 USB OTG 实测需要设备到货后完成。
- HRIT 需要约 6 MS/s，手机 CPU、USB 带宽和散热压力明显高于 LRIT，建议先验证 LRIT。
- GK-2A 密钥准备沿用 SatDump 的公开样例流程；若自动准备失败，应在后续版本加入“手动导入密钥”入口，不在公开 APK 中打包私钥。
- 本应用不伪装成 SatDump 原版应用，也不复用 `cn.mlcia.archsdr.pnc380` 包名。







