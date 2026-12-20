# BandPilot 1.3.1 更新说明（修复频段排行页整页空白）

versionCode **11** / versionName **1.3.1** / minSdk **29（Android 10+）** / targetSdk 35。
签名证书与 1.0.x / 1.1.0 / 1.2.0–1.3.0 完全一致（SHA-256 `0ee6c8e49203e7dcc6ac5b91bae243fa336c26e155f82583dcccde5aa730bf44`），可直接覆盖 1.3.0 安装。

APK：[`dist/BandPilot-1.3.1-android10plus.apk`](../dist/BandPilot-1.3.1-android10plus.apk)
APK SHA-256：`91b399578f303f02767429562b89782c648348d8f416cb95de5edacdf2323775`

## 1. 问题现象

用户截图：顶部显示 `BandPilot · 中国联通 · 4G LTE`，底部 root ✓；频段页筛选停在 `NR 5G`，只看到「实测库：0 个频段」，下面整张卡片空白，没有任何频段行。

## 2. 根因：不是数据为空，是卡片被压成 0 高度

频段页的实际数据（中国联通）包含 3 个 NR 频段：**n78 / n8 / n1**（另有 LTE B3 / B1 / B8），`Engine.recommend()` 始终能产出 6 行；截图里的「实测库 0 个频段」只表示尚未测速，不影响先验排行。

真正的原因在页面测量：

- 滚动容器使用了 `ScrollView.isFillViewport = true`，`pageHost` 是纵向 `LinearLayout`；
- 当频段页在 `pageHost` 首次 measure 之前就完成了一次 `render()`（快速切页、刷新回调早于首帧布局、配置变化等），
  ScrollView 的填充视口重测会把整屏高度压给第一张 `GlassCard`，后面的排行卡片与评分说明卡片被量成 **0 高度**；
- 排行行其实已创建在 `body` 里，但整张 listCard 高度为 0，于是画面表现为「整页空白」，既看不到频段行，也看不到空状态文案。

在 Robolectric 原生图形下可以稳定复现：控制卡 GlassCard 高 2157px、其 body 仅 431px；排行卡与说明卡都是 0px，且频段行文本确实存在于被压成 0 高度的视图中。

## 3. 修复

- `MainActivity`：`ScrollView.isFillViewport` 改为 **false**，让 `pageHost` 始终按内容高度测量；三张 GlassCard 各自 wrap_content，不再出现第一张吃满整屏、后续卡片折叠。
- 自动刷新/手动刷新/切换筛选后的 `render()` 现在不论先于还是晚于首帧布局，都能正常显示排行。
- 新增回归测试 `BandPageLayoutTest.bandsPage_firstLayoutBeforeMeasure_stillRendersRows`：
  - 在 decor 首次 measure 之前强制渲染频段页（中国联通 + NR 筛选）；
  - 断言 `page_host` 恰好 3 张卡片且每张高度 > 0；
  - 断言文本包含 `n78`、`n8`、`n1` 与「综合分」。

修复后同一场景：控制卡 431px、排行卡 913px、说明卡 397px；可见 n78（82 分）、n8（66 分）、n1（62 分）三行。

## 4. 保留 1.3.0 的全部改动

- 无开屏广告，权限就绪后直接进入主界面；主界面四页结构与交互不变。
- MediaTek `AT+EPBSE / AT+EPBSEH` 频段级命令族 + root `rild-atci` 桥接、`/dev/radio/*` 候选串口。
- 自动刷新复用后端缓存，手动「刷新诊断」/顶部刷新/特权变化才重新探测。

## 5. 验证

- Android 单元测试 **47 项全过**（原 46 项 + 频段页首帧布局回归 1 项）。
- `tests/verify_tables.py` 468 项通过。
- APK：`versionCode 11 / versionName 1.3.1 / minSdk 29`；`apksigner` 验证通过；证书 SHA-256 不变；APK 内无开屏海报资源。
- 本构建环境未连接真机；修复依据 Robolectric 原生图形复现与回归测试，真机重建验证步骤：安装 1.3.1 后切到「频段」页，若默认「全部」正常，点「NR 5G」应立即出现 n78 / n8 / n1 三行。
