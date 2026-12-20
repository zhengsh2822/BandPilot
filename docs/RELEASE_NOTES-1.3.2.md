# BandPilot 1.3.2 更新说明（修复 root 授权后仍显示未授权）

versionCode **12** / versionName **1.3.2** / minSdk **29（Android 10+）** / targetSdk 35。
签名证书与 1.0.x / 1.1.0 / 1.2.0–1.3.1 完全一致（SHA-256 `0ee6c8e49203e7dcc6ac5b91bae243fa336c26e155f82583dcccde5aa730bf44`），可直接覆盖 1.3.1 安装。

APK：[`dist/BandPilot-1.3.2-android10plus.apk`](../dist/BandPilot-1.3.2-android10plus.apk)
APK SHA-256：`0d23ec94f718029eae40caa3c5794ad58270a1857881c5d836f2ec5b54fa6571`

iOS IPA：[`dist/BandPilot-1.3.2-unsigned.ipa`](../dist/BandPilot-1.3.2-unsigned.ipa)
IPA SHA-256：`e3828da3392d56f69eec734ce7581f182b6f7bd8190890a5c1cd7a2263900818`

## 1. 问题：已经给了 root，App 仍显示「未授权」

1.3.1 的 root 探测有一个生命周期缺口：

- `RootShell.isRoot()` 会把第一次失败结果一直缓存到下一次手动刷新；
- MainActivity 的 `onResume()` 只重新检查 Shizuku，不检查 root；
- `su -c id` 只等 5 秒；Magisk 的授权弹窗如果超过 5 秒才被点「允许」，这一次会超时失败；
- 用户随后在 Magisk 弹窗里点了允许，或去 Magisk / KernelSU / APatch 管理器里打开 BandPilot 的超级用户开关再切回 App，
  `onResume()` 不会清缓存重查，界面就停留在「未授权 / 无特权」，AT 与频段锁全部不可用——但 root 其实已经生效。

另外，一些 root 管理器的 su 路径不在默认 PATH，或只支持 `su 0 id` 形态，也会让旧探测失败。

## 2. 修复

### RootShell 探测增强（core/RootShell.kt）
- **超时 5s → 8s**：给 Magisk/KernelSU 授权弹窗留足确认时间。
- 严格按独立 `uid=0`（`uid=0(root)` / `uid=0`）判定，不把 `uid=1000/2000` 或 `myuid=0` 误判为 root。
- 兼容多个 root 管理器：
  - 首选 `su -c id`；
  - 非超时、非明确拒绝时再试 `su 0 id`；
  - 再尝试 `/system/bin/su`、`/system/xbin/su`、`/sbin/su`、`/su/bin/su`、`/debug_ramdisk/su`、`/data/adb/ksu/bin/su`、`/data/adb/ap/bin/su`。
- 弹窗超时或被拒绝时不再连续触发第二次 su 弹窗。
- 新增 `RootShell.lastRootDiagnostic`：记录最近一次 su 的退出码 / 超时 / 拒绝原因，写入「运行日志」。

### MainActivity 重新检测时机
- `onResume()`：从 Magisk 授权弹窗或 root 管理器切回时，清掉 root 缓存并重查。
- `onWindowFocusChanged(true)`：窗口重新获焦时同样重查，覆盖弹窗关闭后回到 App 的场景。
- 首次刷新结束 900ms 后补一次轻量重查（每次刷新最多一次，1.5 秒节流）。
- 一旦检出 root：写日志「检测到 root 授权已生效，重新探测锁频通道…」，并 `refresh(forceProbe = true)` 重新枚举 AT/MediaTek 通道。
- 仍未通过时，日志追加「root 检测未通过：<su 原因>」，方便判断是超时、被拒绝还是 su 路径问题。
- 首次权限申请期间不触发 root 重查，避免和系统权限弹窗叠加 su 弹窗。
- root 已确认后刷新复用缓存，避免 Magisk「每次询问」模式下重复弹 su；Shizuku 状态变化时仍会清缓存重查。

## 3. 保留 1.3.1 / 1.3.0 的改动

- 频段排行页首帧布局修复（n78 / n8 / n1 正常显示）。
- 无开屏广告；MediaTek `AT+EPBSE/AT+EPBSEH` 与 root `rild-atci` 桥接；自动刷新复用探测缓存。

## 4. 如果仍显示未授权，请按这个顺序核对

1. 打开 Magisk / KernelSU / APatch 的超级用户列表，确认 `BandPilot`（包名 `io.bandpilot.app`）为「允许」；如果只有 Shizuku 被允许，root 并没有给到本 App。
2. 若把 BandPilot 配进了 Magisk DenyList / 隐藏列表，先移出（否则 su 可能被主动拒绝）。
3. 回到 App，停留在首页 1~2 秒或点一次顶部刷新按钮；新版本会自动重查并重新探测通道。
4. 打开工具页「运行日志」，看是否有 `root 检测未通过：su -c id → code=124`（弹窗超时）或 `code=1 · Permission denied`（被拒绝）等记录，据此在 root 管理器里放行。
5. 分身/工作资料/应用双开里的 BandPilot 使用独立 UID，root 授权要单独确认。

## 5. 验证

- Android 单元测试 **49 项全过**（原 47 项 + `RootProbeTest` 2 项，覆盖 Magisk/KernelSU/APatch 的 `uid=0` 输出和非 root 误判）。
- `verify_tables.py` 468 项通过。
- APK：`versionCode 12 / versionName 1.3.2 / minSdk 29`；`apksigner` 通过；签名证书 SHA-256 不变。
- **Android CI**：GitHub Actions `Build Android APK` [run 50594486196](https://github.com/budongdaimadejilao/BandPilot/actions/runs/50594486196) 成功。
- **iOS CI**：GitHub Actions `Build iOS IPA` [run 50594486250](https://github.com/budongdaimadejilao/BandPilot/actions/runs/50594486250) 成功；IPA 1.3.2 build 12，bundle `io.bandpilot.app`，arm64，MinimumOSVersion 16.0，134699 字节；包内仅 `BandPilot`、`Info.plist`、`carrier_bands.json`、`PkgInfo`，不含 `launch_poster*`。
- 构建环境未连接真机，root 授权弹窗与厂商 ROM 的真机交互行为以实际设备为准；root 失败原因会直接显示在运行日志中。


