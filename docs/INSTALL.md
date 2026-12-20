# BandPilot 1.3.2 安装与首次使用

> [!WARNING]
> **BandPilot 可能动了一些人的蛋糕。** 项目可能因不可抗力因素随时下架或停更，请及时保存安装包与源码副本。
>
> 1.3.2 修复 root 授权后仍显示「未授权」的问题：延长 su 弹窗等待、在 onResume / 窗口重新获焦时清缓存重查 root、兼容 Magisk / KernelSU / APatch 的 su 路径与语法；保留 1.3.1 的频段页修复、去广告与 root 下 MediaTek 频段锁。AT 真机时序尚未在实体设备逐项验证；请确认随时可以点「恢复默认」，再进行测试。
>
> 本仓库为基于 1.3.2 的定制 Fork：Android UI 为 Jetpack Compose + AndroidLiquidGlass，包名 `io.bandpilot.app.custom`；保留上游全部功能并额外内置 Qualcomm QMI（QRTR）频段通道（骁龙机型需 root）。`dist/` 为上游原版产物，定制版 APK 输出在 `apk_output/`。

## 文件

| 文件 | 说明 |
| --- | --- |
| [`dist/BandPilot-1.3.2-android10plus.apk`](../dist/BandPilot-1.3.2-android10plus.apk) | 安装包，minSdk 29 / Android 10 及以上，versionCode 12 |
| [`dist/BandPilot-1.3.2-android10plus.apk.sha256`](../dist/BandPilot-1.3.2-android10plus.apk.sha256) | APK 校验和 |
| [`dist/BandPilot-1.3.2-unsigned.ipa`](../dist/BandPilot-1.3.2-unsigned.ipa) | iOS 16+ 未签名 IPA（1.3.2 build 12，arm64，CI 构建） |
| [`dist/BandPilot-1.3.2-unsigned.ipa.sha256`](../dist/BandPilot-1.3.2-unsigned.ipa.sha256) | IPA 校验和 |
| [`dist/adb_install.bat`](../dist/adb_install.bat) | 插 USB 后双击：空间诊断 + root 兜底安装 |
| [`ios/`](../ios/) | iOS 16+ 工程源码（1.3.2，已去除启动弹窗） |
| [`docs/RELEASE_NOTES-1.3.2.md`](RELEASE_NOTES-1.3.2.md) | root 识别修复与排查步骤 |
| [`docs/RELEASE_NOTES-1.3.1.md`](RELEASE_NOTES-1.3.1.md) | 频段页空白修复与根因 |
| [`docs/RELEASE_NOTES-1.3.0.md`](RELEASE_NOTES-1.3.0.md) | 去广告与 root 锁频增强 |
| [GitHub 仓库](https://github.com/budongdaimadejilao/BandPilot) | 源码与历史版本 |

## 环境要求

- **系统**：Android 10（API 29）及以上；毛玻璃在 Android 12+ 为原生模糊，Android 10/11 自动降级半透明玻璃。
- **普通使用（查看、推荐、测速）**：授予「电话状态」「精确位置」并打开系统定位开关。
- **频段级强锁**：需要 **root** 或 **Shizuku（ADB 调试授权）**，且机型向 AP 暴露了可用通道。App 会自动识别 Quectel 新/老、华为、展锐、MediaTek（AT+EPBSE/AT+EPBSEH）命令族，并动态枚举 `/dev` 串口、尝试备用波特率。
- **root 专属增强**：MediaTek 设备额外尝试 `/dev/socket/rild-atci`（由 root 进程里的 `app_process` 加载 `AtciBridge` 连接，按 1 号卡槽），以及 `/dev/radio/pttycmd1`、`pttyeng`、`atci1`、`atci-serv-fw`、`atci2`、`ptty2cmd1` 候选。
- **Qualcomm QMI（定制增强）**：骁龙机型（SM7475 骁龙 7+ Gen 2、SM8250 骁龙 865 等，需 root）由随包附带的 `qcom-nas-ctl` 经 QRTR 直连 NAS/DMS 读写 LTE/NR 掩码，旧固件自动回退 `0x2B` 合并掩码；探测成功时跳过 AT 串口枚举。
- **只有通用制式通道**：按策略切换 `仅 NR / NR+LTE / 全制式 / 仅 LTE`，应用会明确提示锁不到具体频段；可配合「厂商工程模式」手工勾选。
- **root**：Magisk / KernelSU / APatch 的超级用户列表需允许 `BandPilot`（定制版包名 `io.bandpilot.app.custom`）；授权弹窗点「允许」后无需重启，App 在 `onResume` / 窗口重新获焦时自动重查并重探通道。若仍显示未授权，查看工具页「运行日志」中的 `root 检测未通过` 原因。
- **Shizuku**：安装并启动 Shizuku 服务后打开本 App，会自动弹出一次授权请求；授权成功后顶栏显示 `ADB ✓`，并自动重探 AT 通道，无需重启 App。
- **iOS**：最低 iOS 16.0，提供同源频段先验、Field Test 解码、测速记录；无开屏广告；iOS 不开放基带锁频接口。
- **Apple A 系列**：仅纳入芯片目录/基带对照/通道说明（iOS 无 Android 运行环境与频段锁定通道）。

## 校验

校验值应与 `.sha256` 一致：

```text
APK  0d23ec94f718029eae40caa3c5794ad58270a1857881c5d836f2ec5b54fa6571
IPA  e3828da3392d56f69eec734ce7581f182b6f7bd8190890a5c1cd7a2263900818
```

## 首次启动

1. 安装 APK，授予「电话状态 / 精确位置」并打开系统定位。
2. **无开屏广告**，直接进入概览页；主界面四页结构与原有布局保持一致。切到「频段」页应显示全部排行；点「NR 5G」后（中国联通）显示 n78 / n8 / n1，点「LTE 4G」显示 B3 / B1 / B8；若出现整页空白，说明仍是 1.3.0 或更早版本，请安装 1.3.2。
3. 概览页默认进入**智能匹配**：根据终端 5G 能力、当前驻留频段与信号、实测速率自动选择 峰值/均衡/覆盖；手动点选策略会固定为手动模式，长按策略条可恢复自动。
4. 4G 终端会自动切换为 LTE 主锁方案；点「强锁最优频段」：
   - 「通道就绪：AT 串口 · …」→ 写入 → 回读校验 → 驻留确认 → 失败降级/自动恢复；
   - MediaTek root 机可能显示 `MediaTek AT+EPBSE/EPBSEH` 或 `rild-atci 套接字（root 桥）`；
   - 「未发现可用 AT 通道」→ 只切换网络制式，并明确标注；频段级可点「厂商工程模式」手工选择。
5. **小区页**可查看「下发基站信息」：服务小区标识（NCI/CI、TAC、PCI）、频点带宽、RSRP/RSRQ/SINR/RSSI、CQI/TA、NR CSI-RS、SIM 卡槽、邻区摘要，以及 AT 直读。
6. 频段页点按任意行可单独强锁该频段（NR 自动带 LTE 锚点）；顶部可过滤 NR / LTE。
7. 工具页提供主动扫描、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复默认与运行日志；顶部刷新按钮/工具页「刷新诊断」会强制重新探测串口与命令族。
8. 换地方变慢或想还原：点「恢复默认」，清除全部锁定并恢复自动选网。

## iOS 安装

- iPhone 端源码已同步 1.3.2 并移除启动弹窗；GitHub Actions `Build iOS IPA` 已成功构建 `BandPilot-1.3.2-unsigned.ipa`（1.3.2 build 12，bundle `io.bandpilot.app`，arm64，MinimumOSVersion 16.0，包内不含 `launch_poster*`）。
- 用 Sideloadly / ESign / AltStore 等以自己的 Apple 开发者证书重签后侧载。未签名 IPA 直接安装会失败。
- 也可在 macOS 上运行 `ios/build_ipa.sh` 自行重建；既有 1.2.4 的未签名 IPA 仍在 `dist/` 中仅作历史对照。

## 签名与升级

- versionCode 12 / versionName 1.3.2 / minSdk 29 / targetSdk 35。
- 签名证书与 1.0.x / 1.1.0 / 1.2.0–1.3.1 相同：`CN=BandPilot, OU=Personal, O=BandPilot, L=Shenzhen, ST=Guangdong, C=CN`
- 证书 SHA-256：`0ee6c8e49203e7dcc6ac5b91bae243fa336c26e155f82583dcccde5aa730bf44`
- 可直接覆盖安装 1.0.x / 1.1.0 / 1.2.x / 1.3.0 / 1.3.1，策略、实测库与最近强锁记录保留。
- 公开源码仓库不包含签名私钥；自行构建会回退 debug 签名（无法覆盖官方包），发布请使用自己的密钥并备份。

## 注意事项

- 强锁到没有部署的频段可能短暂掉到无服务；内置驻留检测与自动恢复，但极端环境下仍可能无信号数秒。
- 通用制式通道的「仅 NR」会失去 CS 回落，语音可能不通；需要语音时选「均衡」或「覆盖」。
- MediaTek AT+EPBSE/AT+EPBSEH 与不同固件字段长度/短格式存在差异，App 已按固件返回的支持集合做边界校验与回读；实际可用性以机型为准。
- 骁龙机型在本定制版中优先走内置 Qualcomm QMI（QRTR）通道（需 root），失败时退到制式控制 + 厂商工程模式；Diag/NV 写频仍由专用工具处理。
- 运营商部署评级是参考基线，会随现网变化；本机实测数字才是结论。

