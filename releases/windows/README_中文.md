# ARCH-SDR Windows 1.0.0

ARCH-SDR 是 OpenWebRX+ 的轻量 Windows 启动器。双击后会以 Edge/Chrome 的应用窗口模式打开树莓派上的 OpenWebRX+ 网页。

## 使用

1. 确保树莓派已开机，OpenWebRX+ 正在运行。
2. 双击 `ARCH-SDR.exe`。
3. 程序优先打开：

   `http://mlcia.cn:8073/`

4. 如果域名在当前局域网内不可达，会自动尝试：

   `http://192.168.7.16:8073/`

5. 如果两个地址都不可达，会显示连接检查提示，并仍尝试打开远程地址。

不需要单独安装运行时。系统需要 Microsoft Edge 或 Google Chrome；没有时程序会调用默认浏览器。

## 网络要求

外网使用 `mlcia.cn:8073` 时，路由器需要将 TCP 8073 转发到树莓派：

- 外部端口：`8073`
- 内部设备：`192.168.7.16`
- 内部端口：`8073`
- 协议：`TCP`

如果树莓派关机、OpenWebRX+ 停止，或者端口映射不存在，APP 就无法打开页面。

## 文件

- `ARCH-SDR.exe`：主程序
- `ARCH-SDR.ico`：ARCH 系列通用图标
- `README_中文.md`：本说明

## 构建

源代码位于上一级 `src` 目录。

```bat
build.bat
```

需要 MinGW/LLVM-MinGW 的 `gcc` 和 `windres`。生成文件为 `dist\ARCH-SDR.exe`。

## 标识

- 产品名：ARCH-SDR
- 版本：1.0.0
- 图标：复用 ARCH-USB Windows 的 `arch.ico`
- 启动方式：独立浏览器应用窗口，不显示地址栏和标签栏
