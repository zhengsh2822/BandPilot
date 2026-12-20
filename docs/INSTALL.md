# BandPilot 1.2.4 安装与首次使用

> [!WARNING]
> **BandPilot 可能动了一些人的蛋糕。** 项目可能因不可抗力因素随时下架或停更，请及时保存安装包与源码副本。
>
> 1.2.4 以原始求助海报为底图，**完整保留原始赞赏码与「自愿赠予」等原文**，改用无损 PNG 资源；在赞赏码上下留白加入治疗求助说明；启动弹窗为 5 秒倒计时。AT 真机时序未在实体设备逐项验证；请确认随时可以点「恢复默认」，再进行测试。

## 文件

| 文件 | 说明 |
| --- | --- |
| [`dist/BandPilot-1.2.4-android10plus.apk`](../dist/BandPilot-1.2.4-android10plus.apk) | 安装包，minSdk 29 / Android 10 及以上 |
| [`dist/BandPilot-1.2.4-android10plus.apk.sha256`](../dist/BandPilot-1.2.4-android10plus.apk.sha256) | APK 校验和 |
| [`dist/BandPilot-1.2.4-unsigned.ipa`](../dist/BandPilot-1.2.4-unsigned.ipa) | iOS 16+ 未签名 IPA（需自备证书重签） |
| [`dist/BandPilot-1.2.4-unsigned.ipa.sha256`](../dist/BandPilot-1.2.4-unsigned.ipa.sha256) | IPA 校验和 |
| [`dist/adb_install.bat`](../dist/adb_install.bat) | 插 USB 后双击：空间诊断 + root 兜底安装 |
| [`ios/`](../ios/) | iOS 16+ 工程源码，在 Mac/CI 上构建未签名 IPA |
| [`docs/RELEASE_NOTES-1.2.4.md`](RELEASE_NOTES-1.2.4.md) | 本次全部变更 |
| [GitHub Release](https://github.com/budongdaimadejilao/BandPilot/releases/tag/v1.2.4) | 发布页与可下载附件 |

## 环境要求

- **系统**：Android 10（API 29）及以上；毛玻璃在 Android 12+ 为原生模糊，Android 10/11 自动降级半透明玻璃。
- **普通使用（查看、推荐、测速）**：授予「电话状态」「精确位置」并打开系统定位开关。
- **频段级强锁**：需要 **root** 或 **Shizuku（ADB 调试授权）**，且机型向 AP 暴露了可用 AT 串口。App 自动识别 Quectel 新/老命令族、华为 `AT^SYSCFGEX`、展锐 `AT+SPLBAND`、联发科 `AT+EPBSE`/`AT+EPBSEH`（天玑 9400+ 等，`/dev/ttyC0` 实测可用）；并动态枚举 `/dev` 串口（含 `/dev/radio/ptty*`、`/dev/radio/atci*`）、尝试备用波特率；root 下 MediaTek 还会经 `rild-atci` 套接字桥接通道重试。
- **只有通用制式通道**：按策略切换 `仅 NR / NR+LTE / 全制式 / 仅 LTE`，应用会明确提示锁不到具体频段；可配合「厂商工程模式」手工勾选。
- **Shizuku**：安装并启动 Shizuku 服务后打开本 App，会自动弹出一次授权请求；授权成功后顶栏显示 `ADB ✓`，并自动重探 AT 通道，无需重启 App。
- **root**：在 Magisk / KernelSU / APatch 弹窗或管理器里放行后切回 App，会自动重查 root 并重探锁频通道（无需重启）；仍显示未授权时看「运行日志」里的 `root 检测未通过：…` 原因（su 超时 / 被拒绝 / 路径问题），兼容 `su -c id`、`su 0 id` 与非常规路径的 su。
- **iOS**：部署目标 iOS 16.0+，提供同源频段先验、Field Test 解码、测速记录与启动求助弹窗（同一张无损海报）；iOS 不开放基带锁频接口。
- **Apple A 系列**：仅纳入芯片目录/基带对照/通道说明（iOS 无 Android 运行环境与频段锁定通道）。

## 校验

校验值应与 `.sha256` 一致：

```text
APK  a0252d63e4fd7085083a8c4b4cd3e59b18f9249ee37282403ad82957ba552809
IPA  222e891e4f422204d2cf5510d523e2cd498af2e38bf4f92131cc0820d71c00e1
```

## 首次启动

1. 安装 APK，授予「电话状态 / 精确位置」并打开系统定位。
2. 启动首页会展示求助海报：**原始赞赏码完整保留**；赞赏码上方为「目前爷爷确诊肺癌晚期，」「需资金医治，还请各位多多支持。」，下方为「后续若有善款将全部用于爷爷治疗。」；底部独立控制栏显示 **5 秒倒计时 + 进度条**，可点「跳过」或右上角「X」立即关闭；点海报外/返回键同样关闭，关闭后继续后续流程。
3. 概览页默认进入**智能匹配**：根据终端 5G 能力、当前驻留频段与信号、实测速率自动选择 峰值/均衡/覆盖；手动点选策略会固定为手动模式，长按策略条可恢复自动。
4. 4G 终端会自动切换为 LTE 主锁方案；点「强锁最优频段」：
   - 「通道就绪：AT 串口 · …」→ 写入 → 回读校验 → 驻留确认 → 失败降级/自动恢复；
   - 「未发现可用 AT 通道」→ 只切换网络制式，并明确标注；频段级可点「厂商工程模式」手工选择。
5. **小区页**可查看「下发基站信息」：服务小区标识（NCI/CI、TAC、PCI）、频点带宽、RSRP/RSRQ/SINR/RSSI、CQI/TA、NR CSI-RS、SIM 卡槽、邻区摘要，以及 AT 直读。
6. 频段页点按任意行可单独强锁该频段（NR 自动带 LTE 锚点）；顶部可过滤 NR / LTE。
7. 工具页提供主动扫描、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复默认与运行日志。
8. 换地方变慢或想还原：点「恢复默认」，清除全部锁定并恢复自动选网。

## iOS 安装

- 直接使用 [`dist/BandPilot-1.2.4-unsigned.ipa`](../dist/BandPilot-1.2.4-unsigned.ipa)，或从 `ios/build_ipa.sh` / GitHub Actions 的 `bandpilot-ipa` 产物取得同名文件（由 GH Actions macos-15 实际构建，bundle `io.bandpilot.app`，1.2.4 build 9，最低 iOS 16.0，arm64）。
- 用 Sideloadly / ESign / AltStore 等以自己的 Apple 开发者证书重签后侧载。未签名 IPA 直接安装会失败。
- 弹窗与 Android 端一致：同一张含完整原始赞赏码的求助海报、5 秒倒计时与跳过按钮。

## 签名与升级

- versionCode 9 / versionName 1.2.4 / minSdk 29 / targetSdk 35。
- 签名证书与 1.0.x / 1.1.0 / 1.2.0 / 1.2.1 / 1.2.2 / 1.2.3 相同：`CN=BandPilot, OU=Personal, O=BandPilot, L=Shenzhen, ST=Guangdong, C=CN`
- 证书 SHA-256：`0ee6c8e49203e7dcc6ac5b91bae243fa336c26e155f82583dcccde5aa730bf44`
- 可直接覆盖安装 1.0.x / 1.1.0 / 1.2.0 / 1.2.1 / 1.2.2 / 1.2.3，策略、实测库与最近强锁记录保留。
- 公开源码仓库不包含签名私钥；自行构建会回退 debug 签名（无法覆盖官方包），发布请使用自己的密钥并备份。

## 注意事项

- 强锁到没有部署的频段可能短暂掉到无服务；内置驻留检测与自动恢复，但极端环境下仍可能无信号数秒。
- 通用制式通道的「仅 NR」会失去 CS 回落，语音可能不通；需要语音时选「均衡」或「覆盖」。
- 各芯片厂商对 AT 节点 / `su` / Shizuku 权限的系统策略不同；探测结果与失败原因会如实显示在「锁频通道能力」卡片。
- 频段级锁定需要机型暴露对应通道；高通零售机常见可用路径为制式控制 + 厂商工程模式，QMI/Diag 写频不在本 App 范围内。
- 运营商部署评级是参考基线，会随现网变化；本机实测数字才是结论。
