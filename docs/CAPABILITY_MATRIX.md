# 锁频通道能力矩阵

这份文档回答一个问题：**为什么同一个 App 在 A 手机上能锁频段、在 B 手机上只能锁制式。**

根因是「频段选择」发生在基带固件内部，AP（应用处理器）侧要不要开放下发通道，完全由基带厂商的固件与 OEM 的策略决定。
本 App 不去猜，而是**逐个探测**，探测结果直接决定走哪条路。

---

## 1. 三个可用后端

### 后端 A：AT 命令通道（能锁**具体频段**）

链路：`root shell` → 独占打开串口节点 → `stty` 配置 raw/波特率 → 写 AT → 读回显。

```
exec 3<>/dev/at_mdm0
stty -F /dev/at_mdm0 115200 raw -echo
printf "AT+QNWPREFCFG=\"lte_band\",1:3:8\r" >&3
dd bs=1 count=1024 <&3
```

| 命令族 | 语法 | 适用固件 |
|---|---|---|
| Quectel 新式 | `AT+QNWPREFCFG="lte_band",1:3:8` / `"nr5g_band",41:79` / `"nsa_nr5g_band",…` | Quectel 模组与部分 ODM 固件 |
| Quectel 老式 | `AT+QCFG="band",0,<lte_mask_hex>,<lte_mask_hex>` | 老版 Quectel 固件 |
| 联发科 MTK | `AT+EPBSE=<gsm>,<umts>,<lte 区块…>`（LTE）/ `AT+EPBSEH="<gsm>","<umts>","<lte 区块>","<nr 区块>"`（LTE+NR） | 天玑/Helio（MT6991 天玑 9400+ 的 `/dev/ttyC0` 实测可读可写；root 下另可用 `/dev/socket/rild-atci` 套接字） |
| 华为 / 展锐 | `AT^SYSCFGEX`（仅 LTE）/ `AT+SPLBAND`（LTE+NR） | 见 §1.2.0 芯片厂商表 |
| 清除 | `AT+QNWPREFCFG="lte_band",0`；MTK 回写探测时保存的原始掩码基线 | — |

探测流程（`AtBackend.probe()`）：候选节点列表 → `test -e` 存在性 → 发 `AT` 校验回显 `OK` → 按厂商顺序查 `QNWPREFCFG` / `QCFG` / `SYSCFGEX` / `SPLBAND` / `EPBSE(EPBSEH)` 支持。
root 下若存在 MediaTek `rild-atci` 套接字，还会经 `AtciBridge`（`app_process` 加载本 APK 内的桥）以「大端 4 字节长度 + CR 结尾 AT 命令」走该通道。
**只有 probe 通过才允许 apply**，避免在用户机器上盲发命令。

候选节点（按命中率排序）：
`/dev/at_mdm0`、`/dev/smd11`、`/dev/smd7`、`/dev/smd8`、`/dev/ttyHS0`、`/dev/ttyHS1`、`/dev/ttyGS0`、`/dev/ccci_uart1`、`/dev/umts_at`、`/dev/radio_at`、`/dev/radio/pttycmd1`、`/dev/radio/atci1`、`/dev/radio/pttyeng`

### 后端 A2：Qualcomm QMI（QRTR，能锁**具体频段**，需 root）

高通骁龙机型的标准 AT（如 `/dev/smd8`）只有 27.007 基础命令、没有 `QNWPREFCFG` 等锁频命令族；因此高通平台单独走 QMI NAS：

- 随 APK 附带 arm64 辅助程序 `assets/qcom-nas-ctl`（源码 `android/app/src/main/cpp/qcom_nas_ctl.c`，NDK clang 编译）。
- 通过 `AF_QIPCRTR`（QRTR）控制服务发现 NAS(3)/DMS(2) 服务，绑定 SIM1 后收发 QMI：
  - `GET`（0x0034）：解析 RAT(0x11)、legacy(0x12)、LTE 低 64(0x15)、LTE 扩展(0x23)、NR-SA(0x2C)、NR-NSA(0x2D)、NR 模式(0x2B len=4)；
  - `SET`（0x0033，附带 duration TLV 0x17=1）：LTE 用 0x15（B1–B64）或 0x24（含 B65+ 时 32 字节扩展位图，二者不能同时发）；NR 写 0x2F（SA）/0x30（NSA），并尝试 0x2B 合并掩码（被拒绝仅记 WARN）；
  - `hardware`：DMS GET_BANDS（0x0045），解析 0x01 legacy、0x10/0x12 LTE、0x13 NR 硬件支持列表；
  - `reset`：DMS 读硬件支持，把 legacy / LTE / NR 全部写回硬件支持掩码（等价自动全频段）。
- 探测为纯只读（`hardware` + `get`）；写入为 QMI forcing（即时生效、无需重启 modem）；回读校验用 `get` 比对；恢复后 `get` 与硬件支持掩码一致。
- 实测：红米 Note 12 Turbo（23049RAD8C / SM7475 骁龙 7+ Gen 2 / Android 17，root）锁定 NR n78 + LTE B3/B8 回读一致并驻留 n78，恢复后回读与硬件支持频段一致；探测成功时跳过耗时的 AT 串口枚举。
- 前提：root（Shizuku 的 shell uid 通常无法直连 QRTR，会如实报告不可用）。

### 后端 B：制式控制（**所有** Android 14+ root 机可用，但只锁 RAT）

| 目标 | RILConstants 值 | 命令 |
|---|---|---|
| 仅 NR | 23 | `cmd phone set-preferred-network-type 0 23` |
| NR + LTE | 24 | 同上 `24` |
| NR + LTE + GSM/WCDMA（推荐默认） | 27 | 同上 `27` |
| 仅 LTE | 11 | 同上 `11` |

回退链：`cmd phone`（先查 `cmd phone help` 是否含该子命令）→ `settings put global preferred_network_mode` → 读回校验。

锁不到具体频段，但能排掉慢制式 —— 例如强制 NR only 可避开拥塞的 LTE 锚点导致的掉速，
在 AT 通道不存在时这是**唯一 100% 有效**的手段。

### 后端 C：厂商工程模式（无 root 也能用，覆盖面最广）

程序不调内部接口，只把厂商自己的工程模式 Activity 拉起来，由用户在原生界面上勾选频段。实测入口：

| 厂商 | Activity | 拨号码 |
|---|---|---|
| 三星 | `com.samsung.android.app.telephonyui.hiddennetworksetting.MainActivity` | `*#2263#`（RAT Selection） |
| 三星 | `com.samsung.android.servicemode.ServiceMode` | `*#0011#` |
| 联发科 | `com.mediatek.engineermode.EngineerMode` / `.bandmode.BandMode` | `*#*#3646633#*#*` |
| 小米 | `com.android.settings.TestingSettings` | `*#*#6484#*#*` |
| OPPO / 一加 / realme | `com.oppo.engineermode.EngineerMode` 等 | `*#800#` |
| vivo | `com.vivo.engineermode.EngineerMode` | `*#*#4838#*#*` |
| 华为 / 荣耀 | `com.huawei.android.projectmenu.ProjectMenuActivity` | `*#*#2846579#*#*` |
| 紫光展锐 | `com.sprd.engineermode.EngineerMode` | `*#*#83781#*#*` |
| AOSP / Pixel | `com.android.settings.RadioInfo` | `*#*#4636#*#*` |

`VendorEngineerMode.launch()` 按"机型厂商优先 + 全表兜底"的顺序逐个尝试，命中即打开；
全部失败时把候选包名与拨号码打到日志里，用户手工执行。

---

## 2. 按基带平台的实际可达性

| 平台 | AT 通道 | 制式控制 | 工程模式 | 说明 |
|---|---|---|---|---|
| **高通 Snapdragon 8 系 / 7 系**（`sm8*`/`sm7*`/`kona`/`lahaina`/`taro`/`kalama`/`pineapple`） | 标准 AT 无锁频命令族 | ✓ | ✓ RadioInfo | 已内置 Qualcomm QMI（QRTR）频段通道（root）：经 `qcom-nas-ctl` 直连 NAS 读写 LTE / NR-SA / NR-NSA 掩码，即时生效并支持回读校验；红米 Note 12 Turbo（SM7475 骁龙 7+ Gen 2 / Android 17）实测可锁 n78 并回读驻留、恢复默认 |
| **联发科 Dimensity / Helio**（`mt*`） | 部分（`/dev/ttyC0` 实测可用；`AT+EPBSE/EPBSEH`，与 EM BandSelect 同款） | ✓ | ✓ **BandMode** | 天玑 9400+（MT6991 / Android 17 / HyperOS 4）实测 `/dev/ttyC0` 回显正常，可读回 GSM/UMTS/LTE/NR 区块位图并写入；恢复时回写探测保存的原始基线 |
| **三星 Exynos** | 罕见 | ✓ | ✓ **RAT Selection** | `*#2263#` 里可直接限制 band；程序只能拉起入口，选项需人工点 |
| **海思 Kirin** | 罕见 | ✓ | ✓ 项目菜单 | 项目菜单可看网络信息，频段限制能力随固件版本差异大 |
| **紫光展锐 UNISOC** | 少见 | ✓ | ✓ 工程模式 | 常见于入门机型 |
| **Apple 基带（iOS）** | — | — | — | 无下发通道（见 README §4） |

> "部分机型"的含义：`probe()` 会在你的机器上给出确定答案（可用 / 节点不存在 / 无 AT 回显 / 未识别命令族），
> App 的「锁频通道能力」卡片会原样显示这个原因，不需要你猜。

---

## 3. 为什么不用「改 QCN / 刷 MBN」这条路

这两个方法确实能改频段（NV 项 `NV_LTE_BAND_PREF`、`NV_LTE_BC_CONFIG` 等），但：

1. 需要 QCN 备份、diag 口、专用协议栈，误写会**永久破坏**射频校准数据；
2. 每次换运营商/出差都要重刷，不可自动化；
3. 不同平台 NV 编号完全不同，无法做成通用 App。

本项目的取舍：**只做可逆、可自动化的通道**（AT / 制式 / 工程模式），
把不可逆的深水区留给专业工具，并在 UI 里明确标注"未执行"的能力。

---

## 4. 频段锁定失效时的排查顺序

1. 「锁频通道能力」卡片是否显示 AT 可用？不可用 → 看原因（节点不存在 / 无回显 / 命令族不识别）。
2. 锁了但没驻留 → 该频段在此处没有基站覆盖，或运营商未部署（`observed=false`）。
   用 n79 举例：只有热点/场馆有，居民区锁上去会直接掉到无服务。
3. 锁了但更慢 → 频段有容量不等于此刻有资源。看 RSRP/SINR：SINR < 0dB 说明干扰重，
   换低频段（n28/n5/n8）通常更稳。
4. 语音不通（VoLTE 掉） → 强制 NR only 会失去 CS 回落，改 27（NR+LTE+GSM+WCDMA）。
5. 全部恢复 → 「恢复运营商默认」或 `AT+QNWPREFCFG="lte_band",0`；MTK 为回写探测时读到的原始掩码基线（`AT+EPBSEH` / `AT+EPBSE`）。

---

## 1.2.0 通道矩阵更新（Android 10+ / Shizuku / 芯片厂商适配）

### 特权执行顺序

1. **root**：`su -c <cmd>`（`id` 返回 `uid=0` 即判定成功）。
2. **Shizuku（ADB 调试授权）**：`Shizuku.pingBinder()` 与 `checkSelfPermission()` 通过后，通过反射调用 Shizuku API 13 的 `newProcess` 以 shell(uid 2000) 执行 `sh -c <cmd>`。
3. 两者都不可用：`RootShell.run` 返回明确失败原因，所有后端 probe 均报告不可用，界面不会假装成功。

### 芯片厂商 → 通道

| 芯片/模组厂商 | AT 命令族 / 入口 | 回读校验 | 备注 |
| --- | --- | --- | --- |
| 高通（Qualcomm） | **Qualcomm QMI（QRTR）**：`qcom-nas-ctl` 直连 NAS/DMS（GET/SET 频段掩码，TLV 0x15/0x24/0x2F/0x30/0x2B），需 root；AT 串口仅在 QMI 不可用时探测 | 支持（写后 `get` 回读比对；恢复后与 DMS 硬件支持掩码一致） | 实测 SM7475 骁龙 7+ Gen 2（红米 Note 12 Turbo）可锁定 n78 + LTE 锚点并驻留；QMI 不可用时退到制式控制 + RadioInfo |
| 联发科（MediaTek） | 串口优先 `ccci_uart1/2`、`ttyC0/1`、`ttyHS*`；`AT+EPBSE?`（GSM/UMTS/LTE 掩码）/ `AT+EPBSEH?`（NR 掩码）；工程模式 `BandSelect` / `BandMode` / `NetworkSetting`（`am start` 兜底） | 支持（`AT+EPBSE?` / `AT+EPBSEH?` 回读比对；恢复校验与探测基线一致） | 写入走 EM 同款格式：有 NR 能力时统一 `AT+EPBSEH="gsm","umts","lte 3 区块","nr 区块"`，未指定制式的掩码沿用原值不额外收窄；仅 LTE 固件走 `AT+EPBSE=<gsm>,<umts>,<lte…>` |
| 三星（Exynos） | `umts_at`、`ttyGS*` 等串口；隐藏网络设置 RAT Selection（`*#2263#`）/ ServiceMode | — | 部分运营商固件会限制 RAT Selection |
| 海思（Kirin / Balong） | AT 串口优先 `ttyGS*`、`ttyHS*`、`ttyS1`、`at_mdm0`；`AT^SYSCFGEX` 仅支持 LTE 掩码 | 支持（`AT^SYSCFGEX?` 位图解析） | 请求 NR 锁定时明确拒绝并说明，不写入 |
| 紫光展锐（Unisoc） | AT 串口优先 `ttyGS*`、`ttyHS*`、`ttyS1`；`AT+SPLBAND=1,…`(LTE) / `=2,…`(NR) | NR 支持（`AT+SPLBAND=3`） | 未收录频段的掩码拒绝写入；LTE 位图按公开文档 B1–B32 低段 / B33–B64 TDD / B65–B80 高段 |
| Google Tensor | 同 Exynos 衍生基带：制式控制 + RadioInfo/工程菜单；若暴露 AT 串口则自动识别 | — | — |
| Apple A 系列 | 无 Android 执行环境与公开基带锁定接口 | — | 仅进入芯片目录、基带对照与通道说明 |

### Android 10 / 11 兼容

- `CellInfo` 高版本字段（`CellIdentityNr.getBands()`、`tac`、`bandwidth`、`CSI-RS` 等）逐个 `SDK_INT` 判断 + `runCatching`，缺失时退回 ARFCN 反推与可读字段。
- 毛玻璃 `RenderEffect` 仅 Android 12+ 启用；Android 10/11 使用半透明玻璃底色 + 高光 + 描边，布局与配色不变。
- 通用制式控制：`cmd phone set-preferred-network-type` 不存在或失败时回退 `settings put global preferred_network_mode`，并回读 `preferred_network_mode` / `preferred_network_mode1` 判断是否生效。

---

## 1.2.3 探测与回退增强（回应“为什么只能 AT”）

**AT 只是“频段级强锁”的可用入口之一，并非本 App 的偏好。** 频段选择由基带固件完成，AP 侧可用的下发路径由 OEM 与基带厂商决定；Android 公开 SDK 没有“锁定 LTE/NR 频段”的 API。各路径的实际情况：

| 路径 | 粒度 | 前提 | 本 App 1.2.3 的处理 |
| --- | --- | --- | --- |
| AT 串口 | 具体频段 | root/Shizuku 可打开串口；固件支持 Quectel/华为/展锐等命令族 | 固定候选 + `/dev` 动态枚举（新增 MTK `ttyMT*`）；115200 优先，失败时对高概率串口尝试 921600/460800/230400/57600/9600；按 Quectel 实际支持的 `lte_band`/`nr5g_band`/`nsa_nr5g_band` 子命令读写并回读校验 |
| 通用制式（cmd phone / settings） | 仅 RAT：NR only / NR+LTE / LTE only / 全制式 | root 或 Shizuku | `cmd phone set-preferred-network-type` 尝试双卡槽 0/1；失败回退写 `preferred_network_mode`、`mode1`、`mode2` 并回读任意一个一致值 |
| 厂商工程模式 | 具体频段（手工勾选） | 厂商保留对应 Activity | 启动 MTK BandSelect/BandMode、三星 RAT Selection（*#2263#）、华为/荣耀项目菜单、展锐工程模式、RadioInfo 等；`startActivity` 被拒时走 root/Shizuku `am start` |
| Qualcomm QMI（QRTR） | 具体频段（LTE / NR-SA / NR-NSA 掩码） | root；`qcom-nas-ctl` 经 AF_QIPCRTR 直连 NAS/DMS | 已内置：只读 probe（hardware + get）→ SET → 回读校验 → 驻留观测 → reset 回写硬件支持全频段；即时生效，无需重启 modem |
| Diag/QMI/NV 写频（NV 项） | 具体频段（厂商 NV） | 专用协议栈、QCN 备份与高风险操作 | 不在 App 内写 NV；需 QXDM/QPST 等专用工具（高通机型优先用上面的 QMI NAS 通道） |

**特权状态会变化，所以探测结果不能永久缓存**：`BackendRegistry` 以 `RootShell.privilegeLabel()` 为缓存键，Shizuku 授权成功后自动重新探测；「刷新诊断」也会调用 `invalidate()` 强制重新枚举串口、波特率与命令族。

**关于“保证成功”**：对暴露 AT 或厂商频段菜单的机型，上述路径已尽量自动化并给出真实回读结果；对没有开放通道的零售机，Android 应用层只有制式级控制与工程模式手选。任何声称跨全部机型“一键强锁任意频段必定成功”的说法，都不符合基带权限模型。

**排查顺序**：先看「锁频通道能力」卡片的失败明细（节点不存在 / 打不开 / 无 AT 回显 / 有回显但命令族未知）→ 看是否已授予 root 或 Shizuku 并在授权后点「刷新诊断」→ 看「厂商工程模式」是否有可用入口 → 用「通用制式」保住可用网络 → 最后才考虑专用工具。

---

## 1.3.0 root 增强（MediaTek AT+EPBSE/AT+EPBSEH + rild-atci）

### 新增 MediaTek 频段级命令族

| 项目 | 命令 / 行为 |
| --- | --- |
| LTE 读写 | `AT+EPBSE?`、`AT+EPBSE=?`、`AT+EPBSE=<gsm>,<umts>,<lte×8>`（十进制 32-bit word，bit0=B1） |
| NR 读写 | `AT+EPBSEH?`、`AT+EPBSEH=?`、`AT+EPBSEH="gsm","umts","lte","nr"`（十六进制 word；NR 为独立频段掩码） |
| 兼容退化 | 固件不答 `+EPBSE` 时从 `+EPBSEH` 还原 GSM/UMTS/LTE 掩码；只答 `+EPBSE` 时只支持 LTE 锁 |
| 安全边界 | 目标频段须在 `AT+EPBSE=?`/`AT+EPBSEH=?` 支持集合内；写入后回读比对；恢复默认写回支持全集并回读 |

### 新增 root 串口/套接字

- 串口候选：`/dev/radio/pttycmd1`、`/dev/radio/pttyeng`、`/dev/radio/atci1`、`/dev/radio/atci-serv-fw`、`/dev/radio/atci2`、`/dev/radio/ptty2cmd1`（实际命令族仍由回显决定）。
- 动态枚举增加 `/dev/radio/ptty*`、`/dev/radio/atci*`、`/dev/radio/at*`。
- root 下额外尝试 `/dev/socket/rild-atci`：`app_process` 运行 `io.bandpilot.app.core.AtciBridge`（文件大端长度 + CR 结尾 AT 命令）；要求 ATCI 槽位属性为空或 `0`，只覆盖 1 号卡槽；失败自动回退其他路径。

### 启动与探测优化

- 删除 Android/iOS 开屏海报与弹窗代码，主界面直接展示。
- 自动刷新复用探测缓存；顶部刷新按钮、工具页「刷新诊断」、root/Shizuku 状态变化时才重新探测。

### 高通 QMI（定制 fork 已内置）

- 本定制 fork 额外内置 Qualcomm QMI（QRTR）NAS 通道（见上方「后端 A2」），覆盖骁龙 7+ Gen 2（红米 Note 12 Turbo）、骁龙 865（小米 10）等实测机型；上游 1.3.2 未包含该路径，高通仅探测 Diag/QMI 节点。
