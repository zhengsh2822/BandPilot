# BandPilot 1.3.0 更新说明（去广告 · MediaTek root 频段锁 · 懒重探优化）

versionCode **10** / versionName **1.3.0** / minSdk **29（Android 10+）** / targetSdk 35。
签名证书与 1.0.x / 1.1.0 / 1.2.0–1.2.4 完全一致（SHA-256 `0ee6c8e49203e7dcc6ac5b91bae243fa336c26e155f82583dcccde5aa730bf44`），可直接覆盖 1.2.4 安装，策略、实测库与上次强锁记录保留。

APK：[`dist/BandPilot-1.3.0-android10plus.apk`](../dist/BandPilot-1.3.0-android10plus.apk)
APK SHA-256：`68387804a71e51a2e5f43397d063f75a0360108a5c5ea6c98db53e2edee8920e`

## 1. 移除开屏广告，主界面保持不变

- Android 删除 `ui/LaunchPoster.kt`、`LaunchPosterTest.kt` 与 `assets/launch_poster.png`；`MainActivity` 不再创建任何启动弹窗/定时任务，权限就绪后直接进入主界面。
- Shizuku 授权请求改到权限就绪后异步触发，不再依赖开屏弹窗关闭。
- iOS 删除 `LaunchPosterOverlay.swift` 与 `Resources/launch_poster.png`，`ContentView` 直接展示 `TabView`。
- 四页结构、顶栏、底部导航、强锁卡片、文档与设置逻辑保持不变；APK 体积从 13.05MB 降到 10.46MB。

## 2. 更强 root 锁频：MediaTek AT+EPBSE / AT+EPBSEH

在原有 Quectel / 华为 / 展锐 / 制式 / 工程模式之上，新增 MediaTek EngineerMode 同款命令族，针对已 root 的天玑/Helio 设备：

- **命令**：
  - `AT+EPBSE=?` / `AT+EPBSE?` / `AT+EPBSE=<GSM>,<UMTS>,<LTE×8>`（LTE 位图，十进制 32-bit words）。
  - `AT+EPBSEH=?` / `AT+EPBSEH?` / `AT+EPBSEH="gsm","umts","lte","nr"`（十六进制 words；NR 支持独立 SA/NSA 频段掩码）。
- **完整闭环**：先读固件支持集合 → 拒绝超出支持范围的目标 → 写入 → 回读当前 LTE/NR → 比对；恢复默认时写回固件支持的全集并用 `verifyRestored()` 回读。
- **候选串口**：`/dev/radio/pttycmd1`、`/dev/radio/pttyeng`、`/dev/radio/atci1`、`/dev/radio/atci-serv-fw`、`/dev/radio/atci2`、`/dev/radio/ptty2cmd1`，动态枚举增加 `/dev/radio/ptty*`、`/dev/radio/atci*`。
- **root `rild-atci` 套接字**：root 下若 `/dev/socket/rild-atci` 存在且 ATCI 槽位属性为空/0，`AtBackend` 通过 `CLASSPATH=<base.apk> app_process` 启动 `AtciBridge.java`，按「大端 4 字节长度 + CR 结尾 AT 命令」发送并读取回显；这是独立于 tty 的新通道，失败时自动回退其他候选。
- **固件不给 `+EPBSE` 的情况**：从 `+EPBSEH` 的 GSM/UMTS/LTE 字段还原支持/当前掩码；只支持 `+EPBSE` 时退化为仅 LTE 锁。
- **安全边界**：探测阶段先识别命令族并校验支持集合，识别失败不写；每个写入命令都有回读校验与失败恢复。

## 3. 启动与探测优化

- **懒重探**：自动刷新（权限回调、强锁/恢复后刷新、页面恢复）复用已识别的后端缓存；只有顶部刷新按钮、工具页「刷新诊断」或 root/Shizuku 特权状态变化时才重新枚举全部串口与波特率。
- **更快的探测命令**：AT 命令族查询等待时间从 900ms 降到 800ms，减少无效等待。
- **更短的启动流程**：去掉开屏图片解码、Dialog 与 5 秒倒计时，启动直接进入业务界面。
- **APK 资源瘦身**：移除 2.6MB 无损海报资源，包体明显减小。

## 4. 已有能力保留

- AT 探测：动态 `/dev` 枚举、115200 + 备用波特率（921600/460800/230400/57600/9600）、特权变化自动重探。
- 命令族：Quectel 新式 `QNWPREFCFG`、Quectel 老式 `QCFG`、华为 `AT^SYSCFGEX`、展锐 `AT+SPLBAND`。
- 制式后端：`cmd phone set-preferred-network-type` 双卡槽尝试，回退 `preferred_network_mode` / `mode1` / `mode2`。
- 厂商工程模式、RadioInfo、Diag/QMI 节点探测、四页 UI、自动匹配策略与实测库。

## 5. 更强的 QMI/Diag 路线说明

已调研两条更强路线，本次没有引入原生代码：

- **Qualcomm QMI（QRTR）**：需 `AF_QIPCRTR` 原生 socket 与 QMI NAS `set system selection preference`，通常由 `qcom-band-menu` 这类带 NDK 的独立组件实现；本工程当前没有 NDK/CMake 依赖，未打包原生 QMI 客户端。已有高通通道仍是 AT 串口（若暴露）→ 制式控制 → 工程模式，Diag/QMI 节点只做探测展示。
- **MediaTek ATCI**：已按上面第 2 节以纯 Java + root `app_process` 的方式接入，不需要 NDK。
- 如果后续要覆盖高通零售机，建议单独集成 QMI 原生模块或使用专用工具；本次以 MediaTek root 增强 + 去广告 + 性能优化为主。

## 6. 验证

- Android 单元测试 **46 项全过**：新增 `MtkMasks` 打包/解包、`AT+EPBSE` 解析与命令生成、`AT+EPBSEH` 解析/合并命令、`/dev/radio/*` 候选识别测试；删除 5 项启动海报测试。
- `tests/verify_tables.py`：468 项通过。
- APK：versionCode 10 / versionName 1.3.0 / minSdk 29；`apksigner` 验证通过；证书 SHA-256 不变；APK assets 不含 `launch_poster.*`，`classes.dex` 含 `AtciBridge`。
- Android 10 冒烟测试覆盖「启动后无开屏弹窗 + 四页正常」。
- 真机边界：构建环境未连接 Android 真机/模拟器；MediaTek AT+EPBSE/AT+EPBSEH 与 ATCI 套接字的真机时序、SELinux/root 行为以实际机型为准；界面会如实显示探测结果。
- iOS 工程已同步 1.3.0（去广告），本次未上传仓库/触发 CI，IPA 需在 macOS 或 CI 重新构建。
