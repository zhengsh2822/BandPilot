# BandPilot · 频段领航

**按运营商选出最合适的频段，用本机实测做验证，再把结论变成可执行的频段 / 制式锁定。**

一套数据、两个平台：Android 10+（Kotlin，可构建 APK）与 iOS 16+（SwiftUI 源码，提供能力范围内的分析与记录）。

> [!WARNING]
> **BandPilot 可能动了一些人的蛋糕。**
> 项目随时可能因不可抗力因素下架、停止维护或删除仓库。需要的话请尽快下载、Star 或 Fork 留档，且用且珍惜。
>
> [!NOTE]
> **本仓库为定制 Fork（基于上游 BandPilot 1.3.2）**：Android 端 UI 重写为 Jetpack Compose + AndroidLiquidGlass 液态玻璃底部导航，包名为 `io.bandpilot.app.custom`；保留上游 1.3.2 全部能力（root 授权自动重查、MediaTek AT+EPBSE/AT+EPBSEH、rild-atci 等），并额外内置 Qualcomm QMI（QRTR）频段锁定通道（骁龙 7+ Gen 2 / 865 等实测可用，需 root）。`dist/` 为上游原版发布产物，定制版 APK 由本地构建输出到 `apk_output/`。

---

## 项目介绍

手机默认会在运营商配置的频段之间自动切换，但「当前驻留的频段」不一定是你所在位置、所在时段最快的那个。BandPilot 做的事情是：

1. 从 MCC/MNC 识别运营商，读取当前驻留小区和频段（NR / LTE）；
2. 根据内置的运营商频谱部署表，结合**本机测速结果**，给出当前使用场景下最值得优先使用的频段组合；
3. 在设备有可用 AT 通道时，把推荐结果真正写成频段级锁定，并完成**写入 → 回读校验 → 驻留确认 → 失败回退**闭环；
4. 没有 AT 通道时，退到 Android 通用制式控制，并在界面上明确说明「锁不到具体频段」；
5. 把设置、实测库和最近一次强锁记录持久化到本机，方便下次启动继续比较。

它更像一个**现场网络诊断 + 可控实验工具**，而不是一张宣称「全国通用」的固定频段表。运营商部署会变、基站会变、你的位置也会变，App 里的**实测数据**比任何静态推荐更重要。

## 功能一览

| 模块 | 能做什么 |
| --- | --- |
| 运营商识别 | 内置 31 家运营商 PLMN 库；多源优先级（SIM PLMN > 网络 PLMN > 服务小区 PLMN > SPN/名称）；3 位 MNC、虚商标注；支持手动切换/恢复自动 |
| 授权与系统 | **Android 10+**；**root 或 Shizuku ADB 调试授权**（su 优先、Shizuku 次之）；Android 12+ 真实毛玻璃 / 10–11 半透明降级 |
| 芯片与基带识别 | SoC 目录（骁龙 / 天玑 / Exynos / 麒麟 / 展锐 / Tensor / Apple A 目录）；营销机型名、基带厂商双路推断 |
| 下发基站信息 | 小区页新增：NCI/CI、TAC、PCI、ARFCN、带宽、RSRP/RSRQ/SINR/RSSI、CQI/TA、NR CSI-RS、SIM 卡槽、邻区、AT 直读 QENG |
| 自动匹配方案 | 按 5G 能力、驻留频段/信号、实测速率自动在峰值/均衡/覆盖间匹配；4G 终端自动切 LTE 主锁；长按策略条恢复自动 |
| 启动流程 | **无开屏广告**：权限就绪后直接进入首页；主界面四页结构与交互保持不变 |
| 频段知识库 | 31 个 LTE 频段、27 个 NR 频段；源自 3GPP TS 36.101 / TS 38.104 的 ARFCN 换算与反解 |
| 三种策略 | **峰值**（容量 93% + 覆盖 7%）、**均衡**（55% + 45%，默认）、**覆盖**（20% + 80%） |
| 组合强锁 | 主频段 + 同制式备选 + LTE 锚点前二；毫米波不进入强锁主频段，降低「一锁就失联」的概率 |
| 实测优先 | 逐频段扫描 / 被动观测 / 一键测速；实测库持久化，先验 42% + 实测 58% 加权，足够快的实测可以翻转先验结论 |
| 写入闭环 | Qualcomm QMI / AT 写入 → 回读解析比对（不一致自动重试）→ 等待驻留 → 未驻留降级只锁主频段 → 仍失败自动恢复自动选网 |
| 通道能力探测 | 高通优先探测 QMI NAS（QRTR），其余逐个候选串口尝试 AT 回显；探测通用制式通道；在界面逐项展示「能做什么 / 做不了什么」 |
| 单频段强锁 | 频段页点按任意一行即可单独强锁；NR 自动带上 LTE 锚点 |
| 诊断工具 | 主动扫描测速、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复运营商默认、运行日志 |
| 玻璃质感 UI | Jetpack Compose 重写 + AndroidLiquidGlass 液态玻璃底部导航（实时模糊、折射与透镜选中态）；浅色 / 深色主题跟随系统；Edge-to-Edge；手绘矢量图标 |
| iOS 配套 | 同源运营商频段数据、Field Test 读数解码、手动绑定频段 + 测速记录；受平台限制不提供锁频 |

**Android 强锁前提**：设备已 **root** 或已通过 **Shizuku（ADB 调试授权）** 获得 shell 特权，且基带向 AP 暴露了可用通道。仅支持通用制式的机器只能切 NR / LTE / 全制式，不能锁具体频段。

## 下载与安装

当前版本：**1.3.2「修复 root 授权后未识别」**（Android versionCode 12 / minSdk 29；iOS 1.3.2 build 12，CI 构建未签名 IPA；修复 root 授权后状态不刷新、su 弹窗 5 秒超时、部分 root 管理器 su 路径/语法不兼容；保留 1.3.1 的频段排行页修复、去广告与 MediaTek root 锁频；主界面布局保持不变）。

定制 Fork 同步上游 1.3.2（versionCode 12 / versionName 1.3.2），Android 侧额外提供 Compose 液态玻璃 UI 与 Qualcomm QMI 频段通道，包名 `io.bandpilot.app.custom`；下表 `dist/` 链接仍为上游原版产物，定制版 APK 输出在 `apk_output/`（不随源码入库）。

| 文件 | 位置 |
| --- | --- |
| 安装包 APK | [`dist/BandPilot-1.3.2-android10plus.apk`](dist/BandPilot-1.3.2-android10plus.apk) |
| APK SHA-256 | `0d23ec94f718029eae40caa3c5794ad58270a1857881c5d836f2ec5b54fa6571` |
| 校验和文件 | [`dist/BandPilot-1.3.2-android10plus.apk.sha256`](dist/BandPilot-1.3.2-android10plus.apk.sha256) |
| iOS 未签名 IPA | [`dist/BandPilot-1.3.2-unsigned.ipa`](dist/BandPilot-1.3.2-unsigned.ipa) |
| IPA SHA-256 | `e3828da3392d56f69eec734ce7581f182b6f7bd8190890a5c1cd7a2263900818` |
| IPA 校验和文件 | [`dist/BandPilot-1.3.2-unsigned.ipa.sha256`](dist/BandPilot-1.3.2-unsigned.ipa.sha256) |
| 安装说明 | [`docs/INSTALL.md`](docs/INSTALL.md) |
| 更新说明 1.3.2 | [`docs/RELEASE_NOTES-1.3.2.md`](docs/RELEASE_NOTES-1.3.2.md) |
| 更新说明 1.3.1 | [`docs/RELEASE_NOTES-1.3.1.md`](docs/RELEASE_NOTES-1.3.1.md) |
| 更新说明 1.3.0 | [`docs/RELEASE_NOTES-1.3.0.md`](docs/RELEASE_NOTES-1.3.0.md) |
| iOS 工程源码 | [`ios/`](ios/)（版本 1.3.2，已去除启动弹窗；IPA 已由 CI 构建，见上） |
| 更新说明 1.2.4 | [`docs/RELEASE_NOTES-1.2.4.md`](docs/RELEASE_NOTES-1.2.4.md) |
| 更新说明 1.2.3 | [`docs/RELEASE_NOTES-1.2.3.md`](docs/RELEASE_NOTES-1.2.3.md) |
| 更新说明 1.2.2 | [`docs/RELEASE_NOTES-1.2.2.md`](docs/RELEASE_NOTES-1.2.2.md) |
| 更新说明 1.2.1 | [`docs/RELEASE_NOTES-1.2.1.md`](docs/RELEASE_NOTES-1.2.1.md) |
| 更新说明 1.2.0 | [`docs/RELEASE_NOTES-1.2.0.md`](docs/RELEASE_NOTES-1.2.0.md) |
| 更新说明 1.1.0 | [`docs/RELEASE_NOTES-1.1.0.md`](docs/RELEASE_NOTES-1.1.0.md) |
| USB 安装脚本 | [`dist/adb_install.bat`](dist/adb_install.bat) |
| 发布页 | [GitHub Releases](https://github.com/budongdaimadejilao/BandPilot/releases) |
| 界面预览 | [`docs/preview.html`](docs/preview.html)（下载后用浏览器打开） |

快速安装：

1. 下载 APK，并用 `.sha256` 校验完整性；
2. 在 Android 10 及以上设备允许「安装未知应用」，侧载安装；
3. 授予「电话状态」「精确位置」权限，打开系统定位总开关；
4. 要使用频段级强锁：设备需 **root**，或安装并启动 **Shizuku** 后打开本 App 授予 ADB 授权；没有 AT 通道时 App 会如实提示，只切换制式；
5. 测试前确认「恢复默认」可用。建议先备份当前 APK / 关键数据，再在可接受范围内测试。

> [!IMPORTANT]
> 1.3.2 的 Shizuku 远程执行、MediaTek `AT+EPBSE/AT+EPBSEH`/`rild-atci` 真机时序、厂商工程 Activity 拉起**尚未在实体手机上逐项验证**（验证覆盖到 49 项单测、Android 10/14 启动冒烟、频段页首帧布局回归、root 身份识别测试和编译/签名校验，构建环境未连接真机/模拟器）。不同厂商对 AT 节点、`su` 与 Shizuku 的限制差异很大，实际效果取决于机型、基带与运营商现网覆盖。运营商部署评级仅作参考，本机实测才是结论。

## 界面预览

<p align="center">
  <img src="docs/screenshots/overview.png?v=2" width="31%" alt="概览（浅色）">
  <img src="docs/screenshots/bands.png?v=2" width="31%" alt="频段排行（浅色）">
  <img src="docs/screenshots/overview_dark.png?v=2" width="31%" alt="概览（深色）">
</p>
<p align="center">
  <img src="docs/screenshots/cells.png?v=2" width="31%" alt="小区与下发基站信息">
  <img src="docs/screenshots/tools.png?v=2" width="31%" alt="工具">
  <img src="docs/screenshots/bands_dark.png?v=2" width="31%" alt="频段排行（深色）">
</p>
<p align="center"><sub>以上为定制版实机截图：Jetpack Compose + AndroidLiquidGlass 液态玻璃底部导航，浅色 / 深色跟随系统（红米 Note 12 Turbo · 中国联通 5G NR，数据为当时现网实测）。</sub></p>

四页结构：

- **概览**：Hero 强锁卡（运营商 / 策略 / 最优频段 / 评分环 / 锁定集合 / 强锁与恢复）、快览统计、推荐 Top 5、当前小区；
- **频段**：全部 / NR 5G / LTE 4G 过滤、完整排行与部署说明，点按任意行单锁；
- **小区**：当前驻留小区（频段 / PCI / ARFCN / 频点 / RSRP / SINR / RSRQ / TAC / CI）、新增「下发基站信息」卡（服务小区 / SIM / 邻区 / AT 直读）、芯片与诊断、通道能力逐项；
- **工具**：主动扫描测速、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复默认与运行日志。

完整预览页见 [`docs/preview.html`](docs/preview.html)（下载后用浏览器打开，展示上述实机截图）。

## 1.3.2 更新亮点（root 授权后自动生效）

- **根因**：`RootShell.isRoot()` 会把首次失败缓存到下一次手动刷新；`MainActivity.onResume()` 只检查 Shizuku 不检查 root；`su -c id` 仅等 5 秒，Magisk 授权弹窗点得慢就超时；用户在管理器里放行 root 后切回 App 仍显示「未授权」。
- **修复**：su 等待 5s → 8s；`onResume` / `onWindowFocusChanged(true)` 清 root 缓存并重查；刷新后 900ms 补一次轻量重查；检出 root 立即 `refresh(forceProbe = true)` 重探通道。
- **兼容**：严格按独立 `uid=0` 判定；支持 `su -c id`、`su 0 id` 及 `/system/bin/su`、`/debug_ramdisk/su`、`/data/adb/ksu/bin/su`、`/data/adb/ap/bin/su` 等路径，覆盖 Magisk / KernelSU / APatch。
- **诊断**：失败原因写入 `RootShell.lastRootDiagnostic` 并追加到工具页运行日志（超时 / 被拒绝 / 路径问题）。
- **iOS**：源码同步 1.3.2、无开屏弹窗；GitHub Actions `Build iOS IPA`（[run 50594486250](https://github.com/budongdaimadejilao/BandPilot/actions/runs/50594486250)）成功构建 `BandPilot-1.3.2-unsigned.ipa`（1.3.2 build 12，bundle `io.bandpilot.app`，arm64，MinimumOSVersion 16.0）。
- **验证**：49 项 Android 单测全过（新增 `RootProbeTest` 2 项）；`verify_tables.py` 468 项通过；APK versionCode 12 / 1.3.2，签名证书不变；Android CI ([run 50594486196](https://github.com/budongdaimadejilao/BandPilot/actions/runs/50594486196)) 与 iOS CI 均成功。
- 详细见 [`docs/RELEASE_NOTES-1.3.2.md`](docs/RELEASE_NOTES-1.3.2.md)。

## 1.3.1 更新亮点（历史）

- **根因**：`ScrollView.isFillViewport = true` 在频段页于首帧 measure 之前完成 `render()`（快速切页、异步刷新早于布局）时，把整屏高度量给第一张 `GlassCard`，排行卡与说明卡被压成 0 高度；频段行实际已生成，只是整张卡不可见。
- **修复**：关闭 `isFillViewport`，`pageHost` 始终按内容高度测量；中国联通 + NR 筛选下稳定显示 n78 / n8 / n1 三行（修复前 3 张卡片高度 2157/0/0，修复后 431/913/397）。
- **回归测试**：`BandPageLayoutTest.bandsPage_firstLayoutBeforeMeasure_stillRendersRows` 在 decor 首次 measure 前渲染频段页，断言三张卡片高度 >0 且 n78 / n8 / n1 与综合分文本可见。
- **验证**：47 项 Android 单测全过；`verify_tables.py` 468 项通过；APK versionCode 11 / 1.3.1，签名证书不变。
- 详细见 [`docs/RELEASE_NOTES-1.3.1.md`](docs/RELEASE_NOTES-1.3.1.md)。

## 1.3.0 更新亮点（历史）

- **移除开屏广告**：删除 Android `LaunchPoster.kt`、`assets/launch_poster.png`、iOS `LaunchPosterOverlay.swift` 与 `Resources/launch_poster.png`；权限就绪后直接进入主页，主界面与四页结构不变；APK 体积从 13.05MB 降到 10.46MB。
- **MediaTek 频段锁**：新增 `AT+EPBSE` / `AT+EPBSEH` 命令族（EngineerMode 同款），支持 LTE+NR 位图读写、固件支持范围校验、回读校验与恢复默认；候选串口增加 `/dev/radio/pttycmd1`、`pttyeng`、`atci1`、`atci-serv-fw`、`atci2`、`ptty2cmd1`，动态枚举加入 `/dev/radio/*`。
- **root `rild-atci` 通道**：root 下额外通过 `app_process` 运行 `AtciBridge`，连接 `/dev/socket/rild-atci`（大端长度 + AT 命令帧格式）；套接字无回显时自动回退其他串口/制式路径。
- **探测优化**：自动刷新复用已识别的后端；只有手动「刷新诊断」、顶部刷新按钮或特权变化时才重新枚举串口/波特率，减少重复探测耗时。
- **保留**：Quectel 新/老、华为、展锐命令族、动态串口与备用波特率、Shizuku 授权后自动重探、双卡制式回退、厂商工程模式、全部四页 UI。
- 验证：**46 项 Android 单测全过**；`verify_tables.py` 468 项通过；APK（versionCode 10 / 1.3.0）`apksigner` 校验通过，签名证书不变；APK 已不含任何开屏海报资源。
- 详细见 [`docs/RELEASE_NOTES-1.3.0.md`](docs/RELEASE_NOTES-1.3.0.md)。

## 1.2.4 更新亮点（历史）

- **原始赞赏码完整保留**：直接以用户提供的原始海报为底图，不再重采样赞赏码，不删除「自愿赠予」等原海报文字；仅修改白色留白区。
- **无损 PNG**：`assets/launch_poster.png` 与 iOS `Resources/launch_poster.png` 采用无损格式，APK、IPA 内嵌资源的赞赏码/头像/点赞徽标/「自愿赠予」区域均与底图逐像素一致。
- **求助说明**：仅在赞赏码上方留白加入「目前爷爷确诊肺癌晚期，」「需资金医治，还请各位多多支持。」，下方留白加入「后续若有善款将全部用于爷爷治疗。」。
- **开屏弹窗**：保留 1.2.3 的 5 秒倒计时、进度条、独立底栏、跳过/X/外部/返回键关闭与淡入动效。
- **iOS**：同一张无损 PNG，最低 iOS 16.0；本次 CI（macos-15）实际构建 `BandPilot-1.2.4-unsigned.ipa`。
- **验证**：48 项 Android 单测全过；468 项数据表校验通过；APK `apksigner` 与证书校验通过；iOS CI 构建成功且 CgBI 资源解码后赞赏码像素一致。
- 详细见 [`docs/RELEASE_NOTES-1.2.4.md`](docs/RELEASE_NOTES-1.2.4.md)。

## 1.2.3 更新亮点（历史）

- **求助海报**：启动弹窗使用含赞赏码的完整海报；赞赏码周围写明「目前爷爷确诊肺癌晚期，需资金医治，还请各位多多支持。后续若有善款将全部用于爷爷治疗。」
- **5 秒倒计时**：进度条 + 文案放在海报下方独立底栏，每秒刷新，满 5 秒自动关闭；「跳过」、X、点外部、返回键均可提前关闭，回调仅一次。
- **弹窗优化**：更大的海报占比、底部独立控制栏、淡入缩放动效，不再遮挡海报上的文字与感谢语。
- **AT 探测增强**：动态枚举 `/dev` 串口（含 MTK `ttyMT*`）、115200 无回显时尝试备用波特率；Shizuku 授权后自动重探，不再沿用旧缓存；Quectel 按固件实际支持的 `lte_band`/`nr5g_band`/`nsa_nr5g_band` 子命令读写。
- **非 AT 回退**：制式控制自动尝试双卡槽并回退 `preferred_network_mode` / `mode1` / `mode2`；厂商工程模式继续作为频段级手选入口。AT 之外的通用频段级 QMI/Diag 写频不在本 App 范围内。
- **iOS**：新增同款 5 秒启动弹窗；部署目标降至 iOS 16.0；CI 产出未签名 `BandPilot-1.2.3-unsigned.ipa`。
- 验证：**48 项 Android 单测全过**；`verify_tables.py` 468 项通过；APK 通过 `apksigner` 校验，签名证书不变。
- 详细见 [`docs/RELEASE_NOTES-1.2.3.md`](docs/RELEASE_NOTES-1.2.3.md)。

## 1.2.2 更新亮点（历史）

- 启动弹窗 5 秒倒计时 + 跳过按钮；该版本曾使用纯品牌横幅启动图，1.2.4 已恢复为含原始赞赏码与完整求助说明的无损海报。
- 详细见 [`docs/RELEASE_NOTES-1.2.2.md`](docs/RELEASE_NOTES-1.2.2.md)。

## 1.2.1 更新亮点（保留原有 AT，仅加健壮性 · 历史）

- **写入前读回**：写入频段锁定前先读回当前 LTE/NR 设置并记入步骤（Quectel 新式 `lte_band`/`nr5g_band`、华为 `AT^SYSCFGEX?`、展锐 `AT+SPLBAND=3`、制式通道 `preferred_network_mode`）。
- **回读校验与重试修正**：写入后回读比对，不一致自动重试并**再次回读**；`verified` 以最终回读为准（修复重试成功后仍判未校验的问题），回读明细与结果一并写入步骤。
- **失败/未驻留一律恢复自动选网并回读确认**：写入失败、重试失败、无法确认驻留（未读到小区且不支持回读）都会执行 `clear()` 并回读校验，避免残留半写入状态或误报成功；恢复结果如实写入日志与强锁记录。
- **探测失败归因更清楚**：AT 串口逐个给出「存在但打不开（权限/独占）」「可打开但无 AT 回显（独占或波特率）」「有回显但未识别命令族（拒绝盲写）」的原因明细，方便判断是通道问题还是命令族问题。
- **「恢复默认」增强**：下发恢复后调用 `verifyRestored()` 回读确认，读回仍有限制时如实提示并保留记录。
- **通道标注更明确**：AT 通道标注「频段级强锁」，通用制式通道标注「仅制式级切换（锁不到具体频段）」；写入/降级/恢复步骤编号清晰。
- 验证：**43 项单测全过**（新增 `StrongLockTest` 6 项：写入失败恢复、重试后回读一致、回读仍不一致恢复、无小区无回读不误报、恢复校验失败如实报告、制式通道标注仅制式级）；`AtParseTest` 增至 11 项；`verify_tables.py` 468 项通过。
- 详细见 [`docs/RELEASE_NOTES-1.2.1.md`](docs/RELEASE_NOTES-1.2.1.md)。

## 1.2.0 更新亮点（历史）

- **Android 10+ 与 Shizuku**：minSdk 29；`ShizukuProvider` + `ShizukuBridge`，root/Shizuku 双特权通道；授权后自动刷新通道能力；无特权如实报错。
- **芯片/机型/基带识别**：`DeviceCatalog` 覆盖骁龙、天玑/Helio、Exynos、麒麟、展锐、Google Tensor 与 Apple A 系列目录；营销机型名 + 基带厂商推断。
- **全芯片通道兼容**：AT 四命令族自动识别（Quectel 新/老、华为 `AT^SYSCFGEX`、展锐 `AT+SPLBAND`）；MTK BandSelect / 三星 RAT Selection / 华为项目菜单 / 展锐工程模式（`am start` 兜底）；Diag/QMI 节点探测；Android 10/11 `cmd phone` 缺失回退 `settings`。
- **下发基站信息**：小区页新卡展示服务小区全字段（NCI/CI、TAC、PCI、带宽、RSRP/RSRQ/SINR/RSSI、CQI/TA、NR CSI-RS）、SIM 卡槽、邻区和 AT 直读 QENG。
- **更准的运营商识别**：多源优先级 + 3 位 MNC + 虚商标注 + 识别依据/置信度。
- **自动匹配最优方案**：按 5G 能力/驻留频段/信号/实测自动选择峰值/均衡/覆盖；4G 终端自动切 LTE 主锁；长按策略条恢复自动。
- **启动海报弹窗**：启动首页展示宣传图，≤3 秒自动关闭、点 X 立即关闭；其余现有 UI 结构保持不变。
- 详细变更见 [`docs/RELEASE_NOTES-1.2.0.md`](docs/RELEASE_NOTES-1.2.0.md)。

## 1.1.0 更新亮点（历史）

- **三策略选频**：峰值 / 均衡 / 覆盖，对应 31 家运营商 × 3 策略全部与经验最优对齐（数据集 `hint` 校准）。
- **组合强锁**：不再单锁一个频段，而是「主频段 + 同制式备选 + LTE 锚点前二」；毫米波不进入强锁主频段。
- **实测驱动**：实测库跨启动保留；权重为先验 42% + 实测 58%，相对名次与绝对速率双归一。
- **闭环与回退**：写入后回读解析比对，不一致自动重试；驻留失败降级单锁；仍失败自动 `clear()` 恢复自动选网。
- **能力如实呈现**：AT 通道做频段级强锁；只有通用制式通道时按策略映射为 `NR only / NR+LTE / 全制式`，并明确提示锁不到具体频段。
- **玻璃 UI**：真实毛玻璃卡片、极光渐变背景、深浅双主题、底部悬浮玻璃胶囊导航、自定义 Canvas 矢量图标。
- **更多可控项**：手动切换 31 家运营商、频段页单频段强锁、最近强锁记录落盘。
- 详细变更见 [`docs/RELEASE_NOTES-1.1.0.md`](docs/RELEASE_NOTES-1.1.0.md)。

## 它是如何工作的

| 环节 | Android | iOS |
| --- | --- | --- |
| 识别运营商 | SIM/网络/服务小区 PLMN（MCC+MNC）→ 内置 31 家库；SPN/名称兜底；虚商标注；再退通用先验 | CoreTelephony 取 MCC/MNC + 运营商名，同一套内置库 |
| 频段先验 | 每家运营商 6–10 个频段的实测带宽、覆盖评级、部署角色 | 同一份数据 |
| 读当前频段 | `TelephonyManager.allCellInfo` → `CellIdentityLte.getEarfcn()` / `CellIdentityNr.getNrarfcn()`，ARFCN 反解频段；NR 优先用 `CellIdentityNr.getBands()` 权威值 | 平台不开放，改由 Field Test 读数 + 内置解码器补齐 |
| 实测速率 | 内置 HTTP 吞吐测试（Cloudflare / Cachefly / OVH 三级回退），稳态窗口算法 | 同一套端点与算法（URLSession delegate 逐块计时） |
| 锁定频段 | Qualcomm QMI 通道（QRTR 直连 NAS/DMS，读写 LTE / NR-SA / NR-NSA 掩码，root）+ AT 通道（Quectel `QNWPREFCFG`/`QCFG`、华为 `AT^SYSCFGEX`、展锐 `AT+SPLBAND`、MTK `AT+EPBSE`/`AT+EPBSEH`）+ 通用制式控制（`cmd phone` / `settings`）+ 厂商工程模式；root 或 Shizuku 特权执行，逐项 probe 自证 | 无下发通道：频段选择在基带固件内完成，AP 侧没有该接口 |
| 个性化疗效 | 逐频段扫描测速 → 本机频段速度库 → 推荐排序被实测覆盖 | 手动绑定频段 + 测速 → 累积成个人频段速度库 |

**关键设计取舍**：所谓「最快频段」不是常量。同一张卡在写字楼、地铁、郊区，最快的频段会从 n79 掉到 n28；同一频段在晚高峰可能比凌晨慢 10 倍。因此本项目采用：

> **静态部署先验（回答该运营商哪些频段有容量）+ 本机实测（回答此刻哪条真的快）加权**，而不是硬编码一张「标准答案表」。

内置表是**参考评级**，任何人拿它当结论都不可靠 —— App 里那一列「实测 Mbps」才是结论。

## 目录

```text
BandPilot/
├── shared/carrier_bands.json       # 单一数据源（两端共用，构建时拷进各自资源目录）
├── android/                        # Kotlin + Gradle，minSdk 29 / targetSdk 35（内置 Shizuku AAR 于 app/libs）
│   └── app/src/main/java/io/bandpilot/app/
│       ├── MainActivity.kt         # 玻璃 UI 四页（概览 / 频段 / 小区 / 工具）+ 强锁交互
│       ├── ui/FlTheme.kt / FlComponents.kt / FlIcons.kt / FlScreens.kt # Compose 主题、组件、矢量图标与四页界面
│       ├── ui/LiquidGlassTabBar.kt # AndroidLiquidGlass 液态玻璃底部导航封装（com/kyant/backdrop 源码）
│       ├── core/QualcommQmiBackend  # core/BandLock.kt 内：高通 QMI NAS 频段通道（qcom-nas-ctl）
│       └── core/
│           ├── Arfcn.kt            # EARFCN / NR-ARFCN ↔ MHz 换算 + 频段表
│           ├── BandLock.kt         # AT 命令族（Quectel/华为/展锐/MediaTek）、制式后端、能力 probe、AT 直读
│           ├── MtkAt.kt            # MediaTek AT+EPBSE/AT+EPBSEH 掩码解析与命令封装
│           ├── AtciBridge.java     # root 下 app_process 桥接 /dev/socket/rild-atci
│           ├── BandStore.kt        # 实测库 / 策略 / 自动模式 / 手动运营商 / 最近强锁 持久化
│           ├── CarrierResolver.kt  # 多源运营商识别 + 虚商标注 + 厂商通道说明/Diag 探测
│           ├── CellMonitor.kt      # 小区 / 下发基站全字段解析、SIM 卡槽、5G 能力判定
│           ├── DeviceCatalog.kt    # SoC 与基带目录（骁龙/天玑/Exynos/麒麟/展锐/Tensor/Apple A）
│           ├── Engine.kt           # 策略化推荐、最优频段组合、自动策略、强锁闭环、扫频、报告落盘
│           ├── RootShell.kt        # su + Shizuku 特权执行器、Shizuku 桥、设备画像
│           ├── SpeedTest.kt        # 吞吐实测
│           └── Model.kt
├── ios/                            # SwiftUI，deploymentTarget 16.0
│   ├── project.yml                 # XcodeGen 工程描述
│   ├── build_ipa.sh                # 一键出未签名 IPA / 重签名 IPA
│   └── BandPilot/
│       ├── ContentView.swift       # 概览 / 频段 / 实测 / 工具（无启动弹窗）
│       ├── Core/{BandTables,Arfcn,AppModel,SpeedRunner}.swift
│       └── Resources/carrier_bands.json
├── tests/verify_tables.py          # 数据表独立校验（468 项）
├── docs/                           # 安装说明、更新说明、能力矩阵、截图与 HTML 预览
├── dist/                           # APK、校验和、adb 安装脚本
└── .github/workflows/              # Android / iOS 云端构建
```

## 构建

### Android（APK）

需要 JDK 17+（CI 使用 21）、Android SDK（platform 35、build-tools 35.0.0）、Gradle 8.11+。

```bash
cd android
gradle :app:testDebugUnitTest --no-daemon
gradle :app:assembleRelease --no-daemon
# 产物：app/build/outputs/apk/release/app-release.apk
```

**签名说明**

- 公开仓库**不包含** `bandpilot-release.jks`，也不包含签名口令；`.gitignore` 会排除 `*.jks`、`keystore.properties` 和 `local.properties`。
- 如果存在 `android/keystore.properties`，Gradle 会用它配置正式签名；否则读取 `BANDPILOT_STORE_FILE / BANDPILOT_STORE_PASSWORD / BANDPILOT_KEY_ALIAS / BANDPILOT_KEY_PASSWORD` 环境变量；两者都没有时自动回退 debug 签名，保证源码可直接编译安装测试包。
- 自行构建的 debug 签名包无法覆盖官方 1.1.0，会提示签名不一致；需要卸载旧版或使用自己的正式密钥。
- 1.3.2 APK 由作者的原始密钥签名，证书 SHA-256：

```text
0ee6c8e49203e7dcc6ac5b91bae243fa336c26e155f82583dcccde5aa730bf44
```

`android/keystore.properties` 示例（本地创建，**不要提交**）：

```properties
storeFile=app/your-release.jks
storePassword=***
keyAlias=bandpilot
keyPassword=***
```

签名密钥请离线备份。密钥丢失后，已安装用户无法直接覆盖升级。

### iOS（IPA）

iOS 产物必须在 macOS 上编译（Apple 工具链限定），Windows 侧只能生成源码与工程。

```bash
cd ios
brew install xcodegen
./build_ipa.sh                      # → build/BandPilot-1.3.2-unsigned.ipa
./build_ipa.sh resign "证书名"      # → build/BandPilot-resigned.ipa（可选）
```

未签名 IPA 可用 Sideloadly、ESign、AltStore 等工具重签后安装。重签只解决安装与分发问题，不改变基带能力。推送到 GitHub 后，`.github/workflows/ios.yml` 会在 `macos-15` runner 上归档并上传未签名 IPA 产物。

## iOS 的能力边界

iOS 上没有「锁频段」这件事可做，原因在架构而不在权限：

- 频段选择由**基带处理器固件**完成，AP 侧只拿到聚合后的 `CTTelephonyNetworkInfo`（运营商、制式），**不暴露** EARFCN / ARFCN、RSRP、SINR、PCI。
- 即使越狱，新版本 iOS 的 PPL / SSV 保护也使 `CommCenter` 补丁链不可用；旧版本上的 band lock 仍需要基带侧的 NV / EFS 写入通道，AP 不具备。
- 重签、企业签、超级签名只影响代码签名与安装，不授予任何基带接口。

所以 iOS 端把「选最快频段」拆成三件真实可做的事：

1. **部署先验**：内置 31 家运营商的频段评级（含每段带宽与覆盖特性），回答「这张卡在哪些频段有容量」；
2. **Field Test 解码**：`*3001#12345#*` 里能读到的 band / earfcn / nrarfcn，抄进「工具」页后换算成频段、中心频率、本运营商的排名与角色；
3. **实测绑定**：「实测」页选定当前频段 → 测速 → 写入本机频段速度库，参与后续推荐。

## Android 的锁频通道

不是所有 root 机都能锁频段，入口由基带厂商决定。App 会逐个 probe，并把结果显示在「锁频通道能力」卡片里：

| 后端 / 厂商 | 适用 | 命令 | 探测方式 |
| --- | --- | --- | --- |
| **AT · Quectel 新式** | 暴露 AT 串口的高通/外挂模组机型 | `AT+QNWPREFCFG="lte_band",1:3:8` / `"nr5g_band"` / `"nsa_nr5g_band"` | 逐个候选串口验证 `AT` 回显 → 查询回显识别命令族 → 回读校验 + 重试 |
| **AT · Quectel 老式** | 老固件模组 | `AT+QCFG="band",0,<lte hex>,<lte hex>`（仅 LTE） | 同上，`AT+QCFG="band"` 回显识别 |
| **AT · 华为 Balong** | 海思/华为模组（若暴露串口） | `AT^SYSCFGEX="03",3FFFFFFF,1,2,<lte掩码>,,`（仅 LTE；NR 请求明确拒绝） | `AT^SYSCFGEX?` 回显识别 + 掩码回读校验 |
| **AT · 紫光展锐** | 展锐模组/设备（若暴露串口） | `AT+SPLBAND=1,…`（LTE 位图）/ `=2,…`（NR FDD/TDD）/ `=3` 回读 | `AT+SPLBAND=3/0` 回显识别；未收录频段拒绝写入 |
| **AT · 联发科 MTK** | 天玑/Helio 机型（如 MT6991 天玑 9400+ 的 `/dev/ttyC0`；root 下另可用 `rild-atci` 套接字） | `AT+EPBSE?` / `AT+EPBSEH?` 读写 GSM/UMTS/LTE/NR 掩码；写入 `AT+EPBSEH="gsm","umts","<lte 区块>","<nr 区块>"`，仅 LTE 固件走 `AT+EPBSE=` | `AT+EPBSE?` / `AT+EPBSEH?` 回显识别 + 回读校验；恢复回写探测时保存的原始掩码基线 |
| **Qualcomm QMI（QRTR）** | 高通骁龙机型（SM7475 骁龙 7+ Gen 2 / 红米 Note 12 Turbo、SM8250 骁龙 865 / 小米 10 实测可用），需 root | 随包附带的 `qcom-nas-ctl` 经 `AF_QIPCRTR` 直连 NAS/DMS：`GET` 读回 RAT/LTE/NR-SA/NR-NSA，`SET` 写 LTE（TLV 0x15/0x24）与 NR（0x2F/0x30，旧固件自动回退 0x2B 合并掩码），`reset` 按 DMS 硬件支持频段恢复全频段 | 只读 probe（`hardware` + `get`）+ 写后 `get` 回读比对 + 驻留观测；探测成功时跳过耗时 AT 串口枚举；即时生效，无需重启 modem |
| **制式控制（通用）** | Android 10+ 且有 root 或 Shizuku | `cmd phone set-preferred-network-type 0 <RILConstants>`；失败回退 `settings put global preferred_network_mode`（回读 mode/mode1）；NR only=23 / NR+LTE=24 / NR+LTE+GSM+WCDMA=27 / LTE only=11 | `cmd phone help` 探测 + 写入后读回校验 |
| **厂商工程模式** | MTK / 三星 Exynos / 华为 / 荣耀 / 展锐 / 小米 / OPPO / 一加 / realme / vivo / iQOO / Google | 拉起 BandSelect、RAT Selection（*#2263#）、项目菜单、展锐工程模式等 | 包存在性检查；`startActivity` 被拒时用 root/Shizuku `am start` |
| **Diag/NV（仅探测）** | 高通平台 | `/dev/diag`、`/dev/qmi` 等节点存在性检测；NV 写频不执行 | `test -e` 只读探测；频段级锁定优先走上方的 QMI NAS 通道 |

制式控制锁不到具体频段，但可以排掉慢制式（例如强制 NR only 避免拥塞的 LTE 锚点），在 AT 通道不可用的机器上是有效补充。特权来源：**root(su) 优先 → Shizuku(ADB shell) 次之**。逐厂商细节与失败原因见 [`docs/CAPABILITY_MATRIX.md`](docs/CAPABILITY_MATRIX.md)。

## 数据集的边界

[`shared/carrier_bands.json`](shared/carrier_bands.json) 的内容分两类：

- **规范硬数据**（可直接验算）：31 个 LTE 频段的 `earfcn_lo/hi`、`dl_low`；27 个 NR 频段的 `nrarfcn_lo/hi`、`f_low/f_high`、最大带宽。全部出自 3GPP TS 36.101 / TS 38.104，App 的换算与反解依赖这套表。
- **运营商部署评级**（参考值，会随现网变化）：每家 `rank[]` 里的 `score`（容量）、`cov`（覆盖）、`role`（角色）、`bw`（常见带宽）、`note`（部署说明）。这部分按公开频谱分配与商用部署整理，不是逐站实测值。`hint.fastest/balanced/coverage` 是据此给出的经验最优。

新增运营商：往 `carriers[]` 加一条，同步 `shared/carrier_bands.json`、`android/app/src/main/assets/` 与 `ios/BandPilot/Resources/`，两端同时生效。

### 数据集自检

```bash
python tests/verify_tables.py
```

用与 App 完全无关的 Python 实现重算 3GPP 公式并交叉校验 468 项：LTE 每个频段的 EARFCN 下边界精确等于 `dl_low`；NR 每个频段的 ARFCN 边界换算频率落在 `[f_low, f_high]`；EARFCN 区间不重叠；运营商引用的频段在表内；PLMN 不重复；外加 7 个公开案例（n41 / n78 / n79 / n28 / n261 等）硬对答案。

当前结果：**468 项全部通过**。这套校验在开发中抓到过两个真实数据错误（n261 的 ARFCN 区间偏移、n20 上边界越界），说明「频段表看着合理」与「能在设备上反解出正确频段」是两件事。

## Android 使用流程

1. 装 APK，授予「电话状态 + 精确位置」，打开系统定位；无开屏广告，直接进入主界面。
2. 想用非 root 特权：安装并启动 Shizuku（ADB 调试授权），打开 App 后自动弹出一次授权；顶栏显示 `ADB ✓`（root 则 `root ✓`）。
3. **概览**页 Hero 卡：默认**智能匹配**策略；点运营商名可切换/恢复自动识别；手动点选「峰值 / 均衡 / 覆盖」会固定为手动模式，长按策略条恢复智能匹配。
4. 点「强锁最优频段」：AT 通道执行写入 → 回读校验 → 驻留确认 → 必要时降级 / 恢复；只有通用制式通道时切换制式并明确提示；4G 终端自动使用 LTE 主锁方案。
5. **频段**页：看完整排行与部署说明；按「全部 / NR 5G / LTE 4G」过滤；点按任意一行可单锁。
6. **小区**页：看当前驻留小区、新增「下发基站信息」（服务小区 / SIM / 邻区 / AT 直读）、芯片与基带诊断、通道能力与厂商通道说明。
7. **工具**页：「主动扫描测速」「被动观测 90 秒」「一键测速」「厂商工程模式」「RadioInfo」「导出报告」「恢复默认」与运行日志。
8. 实测结果写入本机实测库并参与推荐加权；换地方慢了就点「恢复默认」清掉锁定。
9. 深浅色跟随系统；策略/自动模式、实测库、手动运营商、上次强锁均会持久化。

## 隐私与权限

- **无账号体系、无登录**；源码依赖中没有接入广告或统计 SDK。
- **Shizuku**：仅在检测到 Shizuku 服务时请求一次动态授权，用于执行 `cmd phone` / `settings` / `am start` / AT 串口探测；不读取 Shizuku 自身数据。
- 策略、实测库、手动选择的运营商、最近一次强锁记录与运行日志只保存在本机应用存储中。
- 网络权限只用于内置 HTTP 测速（Cloudflare / Cachefly / OVH 端点及回退）和拉取测速资源。
- `READ_PHONE_STATE` / `READ_PHONE_NUMBERS` 用于运营商与网络状态；`ACCESS_FINE_LOCATION` 用于读取小区信息（Android 要求）；`QUERY_ALL_PACKAGES` 用于打开厂商工程模式界面。应用没有申请存储或短信权限。
- Android 清单中 `usesCleartextTraffic="false"`，不允许明文 HTTP。

## 已知限制

- **1.2.1 没有真机 / 模拟器连接**：Shizuku 远程执行、各芯片厂商真机 AT 节点权限与时序、厂商工程 Activity 拉起未在实体设备上验证；AT 健壮性由 43 项单测（含 `StrongLockTest` 6 项与 Robolectric API 29/34 启动冒烟、离屏渲染）覆盖。请把第一条真机测试当作实验，先准备好恢复网络的方法。
- **高通机型优先走 QMI 通道（需 root）**：`/dev/smd8` 等标准 Qualcomm AT 只有 27.007 基础命令、没有锁频命令族；本定制版由 `qcom-nas-ctl` 经 QRTR 直连 QMI NAS/DMS 读写掩码（旧固件兼容 `0x2B` 合并掩码），探测失败时会如实显示并退到制式控制。其它未暴露通道的机型只能切制式，属于基带/系统策略边界。
- **通用制式通道锁不到具体频段**，这是 Android 公共 API 的能力边界。
- **毫米波在国内基本不部署**；应用会排除毫米波作为强锁主频段，但部分海外运营商峰值策略仍可能推荐 n261 / n260 用于展示，不会把它写入强锁主频段。
- **运营商部署评级会过期**。`version` 字段（`2026.12-r1`）标记数据版本，现网变化请自行更新 `rank[]`。
- **测速受服务端与骨干网影响**。跨网访问 Cloudflare 在国内可能偏低，端点已做三级回退；要绝对数值请换成本地测速服务端（`SpeedTest` 构造参数可换 URL）。
- **iOS 无法给出 RSRP / SINR / PCI**，这是平台数据边界，不是权限问题。
- **强制 NR only 会失去 CS 回落**，可能无法接打电话；需要语音时选「均衡」或「覆盖」。
- **Apple A 系列**仅列入芯片目录、基带对照与通道说明；iOS 不提供 Android 执行环境，也没有基带锁频接口，Android 端无法在 iPhone 上运行。
- **部分旧机型 / 厂商系统**在 Android 10/11 上可能缺少 `cmd phone` 子命令或限制 `settings` 写入 `preferred_network_mode`；应用会回退并如实报告读回结果。
- **部分系统 / 基带限制 `su` 或 AT 节点**，使用前请确认设备与系统的兼容性。

## 写在最后

BandPilot 是一个个人向的网络实验工具：它把「哪条频段可能更快」从一句经验说法，拆成了可量化、可记录、可回退的流程。也正因为涉及运营商频段与设备底层能力，它**可能动了一些人的蛋糕**，后续可能因不可抗力因素随时下架或停止更新。

如果它对你有用：

- 趁还在，尽快下载 APK 与源码，或者直接 Fork 一份；
- 不要只收藏链接，把 `.apk`、`.sha256`、自己的签名密钥分别留档；
- 遇到问题欢迎在仓库里提 Issue，但请先说明机型、系统、root 方式、基带通道探测结果和复现步骤。

且用且珍惜。

