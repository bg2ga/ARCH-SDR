# FT8 / APRS 字段与 GitHub 参考

## FT8 常见显示字段

参考 FT8CN、ft8_lib 和 WSJT-X 系解码器的共同字段：

| 字段 | 说明 |
|---|---|
| UTC | 解码周期时间 |
| SNR / dB | FT8 解码信噪比 |
| DT | 收发时钟偏差，单位秒 |
| 频率 | 电台绝对频率或音频偏移 |
| 呼号 | 发射台呼号 |
| 网格 | Maidenhead locator |
| 国家/地区 | DXCC 或呼号前缀归属 |
| 距离/方位 | 由本台网格与对方网格计算 |
| 消息 | 原始 FT8 文本 |
| 目标呼号 | QSO 对方或呼叫对象 |

OpenWebRX 的 `WsjtParser` 已输出 `timestamp/db/dt/freq/msg/callsign/locator/callee/country/ccode`，APP 不需要重复实现 FT8 物理层解码。

## APRS 常见显示字段

参考 Dire Wolf 与 aprslib：

- 来源呼号、目标呼号、digipeater 路径
- 报文类型：position、compressed、Mic-E、status、message、object、item、third-party
- 经纬度、距离、方位
- 速度、航向、高度
- 风向、风速、阵风、温度、湿度、气压、雨量
- 备注、APRS 消息和 APRS 符号

## 本台位置

FT8/APRS 接收显示不要求用户发射，也不要求 GPS。采用手工 Maidenhead 网格即可：

```text
PN35gt
```

APP 将网格中心转换为经纬度，并使用 Haversine 公式计算距离、使用初始方位角公式计算方位。FT8 与 APRS 共用这一个本台网格设置。

## 来源链接

- https://github.com/N0BOY/FT8CN
- https://github.com/kgoba/ft8_lib
- https://github.com/wb2osz/direwolf
- https://github.com/rossengeorgiev/aprs-python
- https://github.com/jketterl/openwebrx
