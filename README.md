# BandPilot · 频段领航（定制 Fork）

**按运营商选出最合适的频段，用本机实测验证，再把结论写成可执行的频段 / 制式锁定。**

本仓库是 [budongdaimadejilao/BandPilot](https://github.com/budongdaimadejilao/BandPilot) 1.3.2 的 Android 定制 Fork：以同步上游为主，UI 重写为 Jetpack Compose + 液态玻璃底部导航，并额外内置 Qualcomm QMI 频段通道与自己设备的兼容修复。

## 定制区别

- **UI 重写**：Jetpack Compose + AndroidLiquidGlass 液态玻璃底部导航（实时模糊、折射与透镜选中态），浅色 / 深色跟随系统，Edge-to-Edge 沉浸适配
- **包名** `io.bandpilot.app.custom`，可与上游原版共存安装
- **Qualcomm QMI（QRTR）频段通道**（需 root）：随包 `qcom-nas-ctl` 直连 NAS / DMS，读写 LTE / NR-SA / NR-NSA 掩码，写后回读校验、可恢复默认
- **设备兼容修复**（定制增强）：
  - 红米 Note 12 Turbo（骁龙 7+ Gen 2 / SM7475）：QMI 频段通道适配，实测可锁 NR n78 + LTE 锚点并驻留
  - 小米 10（骁龙 865 / SM8250）：兼容旧固件仅接受 `0x2B` 合并掩码的 QMI 写入；自动过滤硬件不支持的频段，避免整单被拒；升级后逐字节比对覆盖 helper
- **同步上游 1.3.2**：root 授权后自动重查识别、MediaTek `AT+EPBSE/AT+EPBSEH` 天玑频段锁定（红米 K80 Ultra / 天玑 9400+ 上游已修复）、`rild-atci` 通道、频段页首帧空白修复

## 下载与安装

| 文件 | 位置 |
| --- | --- |
| 安装包 APK | [GitHub Releases · v1.3.2-custom](https://github.com/zhengsh2822/BandPilot/releases/tag/v1.3.2-custom)（`BandPilot_v1.3.2_release.apk`，3.33 MB，arm64-v8a，Android 10+） |
| APK SHA-256 | `a1d929fa5018d908d715e943f6395cef7ab6d5a897de30ca1ac484e60e1f3c17` |
| 安装说明 | [`docs/INSTALL.md`](docs/INSTALL.md) |
| 通道能力矩阵 | [`docs/CAPABILITY_MATRIX.md`](docs/CAPABILITY_MATRIX.md) |

版本基于上游 1.3.2（versionCode 12 / versionName 1.3.2，minSdk 29 / targetSdk 35）。

快速安装：

1. 下载 APK，并用 Release 里的 `.sha256` 校验完整性；
2. 在 Android 10 及以上设备允许「安装未知应用」，侧载安装；
3. 授予「电话状态」「精确位置」权限，打开系统定位总开关；
4. 频段级强锁需 **root**（无 root 但装有 Shizuku 时可用通用制式控制）；没有可用通道时 App 会如实提示；
5. 测试前确认「恢复默认」可用。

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
- **小区**：当前驻留小区、下发基站信息、芯片与诊断、通道能力逐项；
- **工具**：主动扫描测速、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复默认与运行日志。

完整预览页见 [`docs/preview.html`](docs/preview.html)（下载后用浏览器打开）。

## 功能一览

| 模块 | 能做什么 |
| --- | --- |
| 运营商识别 | 内置 31 家运营商 PLMN 库；SIM / 网络 / 服务小区多源优先级；3 位 MNC、虚商标注；支持手动切换 / 恢复自动 |
| 频段知识库 | 31 个 LTE 频段、27 个 NR 频段；3GPP TS 36.101 / TS 38.104 的 ARFCN 换算与反解 |
| 三种策略 | **峰值**（容量 93% + 覆盖 7%）、**均衡**（55% + 45%，默认）、**覆盖**（20% + 80%） |
| 组合强锁 | 主频段 + 同制式备选 + LTE 锚点前二；毫米波不进入强锁主频段 |
| 实测优先 | 逐频段扫描 / 被动观测 / 一键测速；实测库持久化，先验 42% + 实测 58% 加权 |
| 写入闭环 | QMI / AT 写入 → 回读解析比对（不一致自动重试）→ 等待驻留 → 未驻留降级 → 仍失败自动恢复选网 |
| 通道探测 | 高通优先探测 QMI NAS（QRTR），其余逐个候选串口尝试 AT 回显；界面逐项展示「能做什么 / 做不了什么」 |
| 单频段强锁 | 频段页点按任意一行单独强锁；NR 自动带上 LTE 锚点 |
| 诊断工具 | 主动扫描测速、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复默认、运行日志 |
| 基站信息 | 小区页展示 NCI / CI / TAC / PCI / ARFCN / 带宽 / RSRP / RSRQ / SINR / 邻区 / SIM 卡槽等全字段 |
| 液态玻璃 UI | Jetpack Compose + AndroidLiquidGlass 底部导航；浅色 / 深色跟随系统；Edge-to-Edge；无开屏广告 |
| 授权与特权 | root（su）优先、Shizuku（ADB 调试授权）次之；无特权时如实提示 |

**Android 强锁前提**：设备已 **root** 或已通过 **Shizuku** 获得 shell 特权，且基带向 AP 暴露了可用通道。仅支持通用制式的机器只能切 NR / LTE / 全制式，不能锁具体频段。

## Android 的锁频通道

不是所有 root 机都能锁频段，入口由基带厂商决定。App 会逐个 probe，并把结果显示在「锁频通道能力」卡片里：

| 后端 / 厂商 | 适用 | 命令 |
| --- | --- | --- |
| **Qualcomm QMI（QRTR）** | 高通骁龙机型（SM7475 骁龙 7+ Gen 2 / 红米 Note 12 Turbo、SM8250 骁龙 865 / 小米 10 实测可用），需 root | 随包 `qcom-nas-ctl` 经 `AF_QIPCRTR` 直连 NAS/DMS：`GET` 读回 RAT/LTE/NR-SA/NR-NSA，`SET` 写 LTE（TLV 0x15/0x24）与 NR（0x2F/0x30，旧固件自动回退 0x2B 合并掩码），`reset` 按硬件支持恢复全频段；写后 `get` 回读比对，即时生效 |
| **AT · 联发科 MTK** | 天玑 / Helio 机型（如天玑 9400+ 的 `/dev/ttyC0`；root 下也可走 `rild-atci` 套接字） | `AT+EPBSE?` / `AT+EPBSEH?` 读写 GSM/UMTS/LTE/NR 掩码；写入 `AT+EPBSEH="gsm","umts","<lte 区块>","<nr 区块>"`，仅 LTE 固件走 `AT+EPBSE=`；恢复回写探测时的原始掩码基线 |
| **AT · Quectel 新式 / 老式** | 暴露 AT 串口的高通 / 外挂模组机型 | `AT+QNWPREFCFG="lte_band",…` / `"nr5g_band"` / `"nsa_nr5g_band"`；老固件 `AT+QCFG="band",0,…` |
| **AT · 华为 Balong** | 海思 / 华为模组（若暴露串口） | `AT^SYSCFGEX`（仅 LTE；NR 请求明确拒绝） |
| **AT · 紫光展锐** | 展锐模组 / 设备（若暴露串口） | `AT+SPLBAND=1,…`（LTE）/ `=2,…`（NR）/ `=3` 回读 |
| **制式控制（通用）** | Android 10+ 且有 root 或 Shizuku | `cmd phone set-preferred-network-type 0 <RILConstants>`，失败回退 `settings put global preferred_network_mode`；NR only=23 / NR+LTE=24 / NR+LTE+全制式=27 / LTE only=11 |
| **厂商工程模式** | MTK / Exynos / 华为 / 荣耀 / 展锐 / 小米 / OPPO / 一加 / realme / vivo / Google | 拉起 BandSelect、RAT Selection（`*#2263#`）、项目菜单、展锐工程模式等 |
| **Diag/NV（仅探测）** | 高通平台 | `/dev/diag`、`/dev/qmi` 等节点存在性检测；NV 写频不执行 |

制式控制锁不到具体频段，但可以排掉慢制式（例如强制 NR only 避免拥塞的 LTE 锚点）。特权来源：**root(su) 优先 → Shizuku(ADB shell) 次之**。逐厂商细节与失败原因见 [`docs/CAPABILITY_MATRIX.md`](docs/CAPABILITY_MATRIX.md)。

## 目录

```text
BandPilot/
├── shared/carrier_bands.json       # 单一数据源（运营商与频段表）
├── android/                        # Kotlin + Gradle，minSdk 29 / targetSdk 35
│   ├── app/src/main/cpp/qcom_nas_ctl.c   # Qualcomm QMI NAS 辅助程序源码
│   ├── app/src/main/assets/qcom-nas-ctl  # 预编译 arm64 产物
│   └── app/src/main/java/io/bandpilot/app/
│       ├── MainActivity.kt         # Compose 承载 + 强锁交互
│       ├── ui/                     # Compose 主题 / 组件 / 图标 / 四页界面 / 液态玻璃导航
│       ├── core/BandLock.kt        # QMI、AT 命令族（Quectel/华为/展锐/MTK）、制式后端、能力 probe
│       ├── core/AtciBridge.java    # root 下 app_process 桥接 /dev/socket/rild-atci
│       ├── core/Engine.kt          # 策略推荐、最优频段组合、强锁闭环、扫频
│       ├── core/RootShell.kt       # su + Shizuku 特权执行器、设备画像
│       └── core/                   # Arfcn / BandStore / CarrierResolver / CellMonitor / DeviceCatalog / SpeedTest …
├── tests/verify_tables.py          # 数据表独立校验（468 项）
├── docs/                           # 安装说明、能力矩阵、更新说明、截图与 HTML 预览
├── dist/、ios/、.github/           # 同步上游保留，不保证与定制版一致
└── apk_output/                     # 本地构建产物（.gitignore 排除，不入库）
```

## 构建

需要 JDK 17+、Android SDK（compileSdk 36）与 Gradle。

```bash
cd android
gradlew.bat :app:testDebugUnitTest --no-daemon
gradlew.bat :app:assembleRelease --no-daemon
```

**签名说明**

- 仓库**不包含**签名密钥：`*.jks`、`keystore.properties` 已在 `.gitignore` 排除。
- 存在 `android/keystore.properties` 时用它配置正式签名；否则读取 `BANDPILOT_STORE_FILE / BANDPILOT_STORE_PASSWORD / BANDPILOT_KEY_ALIAS / BANDPILOT_KEY_PASSWORD` 环境变量；都没有时自动回退 debug 签名，保证源码可直接编译测试包。
- `qcom-nas-ctl` 为 arm64 预编译产物（随 APK 打包，首次使用时按字节比对覆盖安装到应用私有目录）。

## 隐私与权限

- **无账号体系、无登录**；源码依赖中没有接入广告或统计 SDK。
- **Shizuku**：仅在检测到 Shizuku 服务时请求一次动态授权，用于执行 `cmd phone` / `settings` / `am start` / AT 串口探测。
- 设置、实测库、手动选择的运营商、最近一次强锁记录与运行日志只保存在本机应用存储中。
- 网络权限只用于内置 HTTP 测速（Cloudflare / Cachefly / OVH 端点及回退）。
- `READ_PHONE_STATE` / `READ_PHONE_NUMBERS` 用于运营商与网络状态；`ACCESS_FINE_LOCATION` 用于读取小区信息（Android 要求）；`QUERY_ALL_PACKAGES` 用于打开厂商工程模式界面。应用不申请存储或短信权限。
- Android 清单中 `usesCleartextTraffic="false"`，不允许明文 HTTP。

## 已知限制

- **高通机型优先走 QMI 通道（需 root）**：`/dev/smd8` 等标准 Qualcomm AT 没有锁频命令族；探测失败时会如实显示并退到制式控制。
- **通用制式通道锁不到具体频段**，这是 Android 公共 API 的能力边界。
- **运营商部署评级会过期**，以 App 内本机实测为准。
- **强制 NR only 会失去 CS 回落**，可能无法接打电话；需要语音时选「均衡」或「覆盖」。
- **毫米波在国内基本不部署**，应用不会把 n261 / n260 写入强锁主频段。
- **部分旧机型 / 厂商系统**在 Android 10/11 上可能缺少 `cmd phone` 子命令或限制 `settings` 写入，应用会回退并如实报告读回结果。
- **部分系统 / 基带限制 `su` 或 AT 节点**，使用前请确认设备与系统的兼容性。

## 上游与致谢

- 上游项目：[budongdaimadejilao/BandPilot](https://github.com/budongdaimadejilao/BandPilot)
- 液态玻璃组件：[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)
- 通道细节：[`docs/CAPABILITY_MATRIX.md`](docs/CAPABILITY_MATRIX.md) · 安装说明：[`docs/INSTALL.md`](docs/INSTALL.md)
