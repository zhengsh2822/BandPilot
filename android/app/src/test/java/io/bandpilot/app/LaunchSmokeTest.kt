package io.bandpilot.app

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplication

/**
 * 启动冒烟测试 —— 在 JVM 上用真实的 Android 框架代码跑一遍 Compose 版 MainActivity.onCreate。
 *
 * 覆盖：
 * 1. onCreate 不抛异常（启动不闪退）；
 * 2. 顶栏、底部 4 标签液态玻璃导航、Hero 强锁按钮、策略分段控件、评分环、锁定横幅都在；
 * 3. 逐个点击底部标签，4 个页面都能渲染且内容正确切换。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class LaunchSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun grantRuntimePermissions() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadow = Shadow.extract<ShadowApplication>(app)
        shadow.grantPermissions(
            android.Manifest.permission.READ_PHONE_STATE,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }

    private fun hasText(text: String): Boolean =
        composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun composeUiLaunches_andAllFourTabsRender() {
        composeRule.waitForIdle()

        // 顶栏 / 底部导航 / 权限胶囊
        composeRule.onNodeWithTag("header").assertExists()
        composeRule.onNodeWithTag("bottom_nav").assertExists()
        composeRule.onNodeWithTag("root_chip").assertExists()

        // 概览页：Hero 强锁按钮 + 策略分段 + 评分环 + 锁定横幅
        composeRule.onNodeWithTag("btn_lock_best").assertExists().assertIsEnabled()
        composeRule.onAllNodesWithText("强锁最优频段", substring = true).fetchSemanticsNodes().isNotEmpty()
        composeRule.onNodeWithTag("strategy_control").assertExists()
        composeRule.onNodeWithTag("score_ring").assertExists()
        composeRule.onNodeWithTag("btn_restore").assertExists()
        composeRule.onNodeWithTag("lock_status_banner").assertExists()
        assert(hasText("未锁定 · 自动选网")) { "默认应显示未锁定状态" }

        // 切到「频段」页
        composeRule.onNodeWithTag("tab_1").performClick()
        composeRule.waitForIdle()
        assert(hasText("频段排行")) { "频段页应显示频段排行" }
        composeRule.onNodeWithTag("filter_ALL").assertExists()

        // 切到「小区」页
        composeRule.onNodeWithTag("tab_2").performClick()
        composeRule.waitForIdle()
        assert(hasText("设备与诊断")) { "小区页应显示设备与诊断" }
        assert(hasText("锁频通道能力")) { "小区页应显示通道能力" }

        // 切到「工具」页
        composeRule.onNodeWithTag("tab_3").performClick()
        composeRule.waitForIdle()
        assert(hasText("快捷操作")) { "工具页应显示快捷操作" }
        composeRule.onNodeWithTag("act_sweep").assertExists()
        composeRule.onNodeWithTag("act_export").assertExists()
        composeRule.onNodeWithTag("log_view").assertExists()

        // 切回「概览」页
        composeRule.onNodeWithTag("tab_0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_lock_best").assertExists()
    }
}
