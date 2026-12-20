# BandPilot 定制版 安装与首次使用

基于上游 BandPilot 1.3.2 的 Android 定制 Fork：Jetpack Compose + AndroidLiquidGlass 液态玻璃 UI，包名 `io.bandpilot.app.custom`，额外内置 Qualcomm QMI（QRTR）频段通道（骁龙机型需 root）。

## 下载

- 安装包：[GitHub Releases · v1.3.2-custom](https://github.com/zhengsh2822/BandPilot/releases/tag/v1.3.2-custom)
  - `BandPilot_v1.3.2_release.apk`（3.33 MB，arm64-v8a，minSdk 29 / Android 10+，versionCode 12 / versionName 1.3.2）
  - `BandPilot_v1.3.2_release.apk.sha256`
- APK SHA-256：`a1d929fa5018d908d715e943f6395cef7ab6d5a897de30ca1ac484e60e1f3c17`
- 通道能力矩阵：[`CAPABILITY_MATRIX.md`](CAPABILITY_MATRIX.md)

## 环境要求

- **系统**：Android 10（API 29）及以上，arm64 设备。
- **普通使用（查看、推荐、测速）**：授予「电话状态」「精确位置」并打开系统定位开关。
- **频段级强锁**：需要 **root** 或 **Shizuku（ADB 调试授权）**，且机型向 AP 暴露了可用通道。
  - 高通骁龙：优先 Qualcomm QMI（QRTR）通道，需 root；旧固件自动回退 `0x2B` 合并掩码。
  - 联发科：`AT+EPBSE` / `AT+EPBSEH`，root 下也可走 `rild-atci` 套接字。
  - 其它：Quectel 新/老、华为、展锐 AT 命令族按 probe 结果自动识别。
- **只有通用制式通道**：按策略切换 `仅 NR / NR+LTE / 全制式 / 仅 LTE`，应用会明确提示锁不到具体频段；可配合「厂商工程模式」手工勾选。
- **root**：Magisk / KernelSU / APatch 的超级用户列表需允许 `BandPilot`（定制版包名 `io.bandpilot.app.custom`）；授权弹窗点「允许」后无需重启，切回 App 自动重查并重探通道。
- **Shizuku**：启动 Shizuku 服务后打开 App 会自动弹出一次授权请求；授权成功后顶栏显示 `ADB ✓` 并自动重探 AT 通道。

## 首次启动

1. 安装 APK，授予「电话状态 / 精确位置」并打开系统定位。
2. 无开屏广告，直接进入概览页（四页：概览 / 频段 / 小区 / 工具）。
3. 概览页默认**智能匹配**：按终端 5G 能力、驻留频段与信号、实测速率自动选择 峰值 / 均衡 / 覆盖；手动点选固定为手动模式，长按策略条恢复自动。
4. 点「强锁最优频段」：QMI / AT 写入 → 回读校验 → 驻留确认 → 失败降级 / 自动恢复；只有制式通道时切换制式并如实提示。
5. **频段**页：完整排行与部署说明，点按任意行可单独强锁（NR 自动带 LTE 锚点）。
6. **小区**页：当前驻留小区、下发基站信息、芯片与诊断、通道能力逐项。
7. **工具**页：主动扫描、被动观测 90 秒、一键测速、厂商工程模式、RadioInfo、导出报告、恢复默认与运行日志；顶部刷新按钮 / 「刷新诊断」强制重新探测。
8. 换地方变慢或想还原：点「恢复默认」清除全部锁定并恢复自动选网。

## 签名与升级

- versionCode 12 / versionName 1.3.2 / minSdk 29 / targetSdk 35，包名 `io.bandpilot.app.custom`，可与上游原版共存安装。
- 定制版 APK 由本项目自己的密钥签名（证书 SHA-256：`e32f3f2869946b1ec16ce42041319d037afe1e96478d75524d383b1f752c45e1`），与上游作者证书不同；后续定制版可直接覆盖升级。
- 公开仓库不包含签名私钥（`*.jks`、`keystore.properties` 已被 `.gitignore` 排除）；自行构建会回退 debug 签名（无法覆盖正式包）。

## 注意事项

- 强锁到没有部署的频段可能短暂掉到无服务；内置驻留检测与自动恢复，但极端环境下仍可能无信号数秒。
- 通用制式通道的「仅 NR」会失去 CS 回落，语音可能不通；需要语音时选「均衡」或「覆盖」。
- MediaTek `AT+EPBSE/AT+EPBSEH` 与不同固件字段长度/短格式存在差异，App 已按固件返回的支持集合做边界校验与回读；实际可用性以机型为准。
- 骁龙机型优先走 Qualcomm QMI（QRTR）通道（需 root），失败时退到制式控制 + 厂商工程模式；Diag/NV 写频仍由专用工具处理。
- 运营商部署评级是参考基线，会随现网变化；本机实测数字才是结论。
