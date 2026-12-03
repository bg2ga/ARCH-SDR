# ARCH-SDR 0.8.0

## FT8 解码重做

- 每条 FT8 解码现在显示：UTC、SNR、DT、频率、呼号、Maidenhead 网格、国家、距离、方位和原始消息。
- 主界面显示最新记录，点击解码区进入全屏窗口；解码历史由 30 条提升到 80 条，并统一最新在前。
- 解析 OpenWebRX 已提供的结构化字段：`callsign`、`locator`、`country`、`ccode`、`db`、`dt`、`freq`、`msg`、`callee`。
- 对 OpenWebRX 未提供呼号的自由文本消息，APP 会从消息内容中提取呼号与网格。
- 国家优先使用 OpenWebRX 的 DXCC/呼号查询结果，缺失时按国家代码和常见呼号前缀补全中文名称。
- 距离和方位使用本台 Maidenhead 网格与对方网格计算，采用 Haversine 大圆距离。

## APRS 解码重做

- 按 OpenWebRX APRS 结构显示：时间、来源、目标、路径、报文类型、经纬度、距离、方位、速度、航向、高度、气象、备注、消息和 APRS 符号。
- 支持 position/compressed/Mic-E、status、message、object、item、third-party 等报文类型。
- 气象字段支持风向、风速、阵风、温度、湿度、气压和小时雨量。

## 本台位置与配置

设置页新增“数字解码”分组：

- `本台呼号`：例如 `BG2GA`，用于标记“呼叫本台”和“发给本台”的报文。
- `本台网格`：支持 4/6/8 位 Maidenhead，例如 `PN35gt`，同时用于 FT8 和 APRS 距离/方位计算。
- 不需要 GPS/定位权限，避免海能达设备定位权限和室内定位不稳定问题。

## GitHub 参考

- [N0BOY/FT8CN](https://github.com/N0BOY/FT8CN)
  - `Ft8Message.java` 使用 UTC、SNR、DT、频率、呼号、网格、呼叫对象等字段。
  - `CallingListAdapter.java` 显示呼号、国家/地区、消息和基于 Maidenhead 网格计算的距离。
- [kgoba/ft8_lib](https://github.com/kgoba/ft8_lib)
  - FT8 消息结构和呼号/网格字段定义。
- [wb2osz/direwolf](https://github.com/wb2osz/direwolf)
  - APRS 解码、位置、符号、天气和报文类型处理。
- [rossengeorgiev/aprs-python](https://github.com/rossengeorgiev/aprs-python)
  - APRS position、weather、message、third-party 字段解析。
- OpenWebRX 内置 `owrx/wsjt.py` 和 `owrx/aprs` 解析器是服务端原始数据来源。

## 验证

- PDC760 真机：Android 7.1.2，600×1024，320 dpi。
- 本台呼号 `BG2GA`、本台网格 `PN35gt` 已在设置页保存并验证。
- 实时 FT8 已验证 `呼号/网格/国家/SNR/DT/频率/距离/方位`。
- APRS 格式化使用包含位置、速度、航向、高度、气象、备注和路径的完整样本验证。
- 2026-11-22 22:22 在 144.640 MHz 监听约 35 秒，当时哈尔滨方向没有收到 APRS 空口报文，因此 APRS 显示使用结构化样本验证。
- versionName：`0.8.0`
- versionCode：`89`
- 包名保持：`cn.mlcia.archsdr.pnc380`

## APK 校验

APK SHA-256 由发布服务器自动写入 OTA 清单。
