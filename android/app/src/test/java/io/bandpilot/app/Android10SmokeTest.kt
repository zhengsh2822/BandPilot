package io.bandpilot.app

import android.app.Application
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

/** Android 10（API 29）兼容冒烟测试：minSdk 29 下启动、四页切换、下发基站卡片均正常（液态玻璃走静态回退）。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w393dp-h851dp-xxhdpi")
class Android10SmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun grant() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadow.extract<ShadowApplication>(app).grantPermissions(
            android.Manifest.permission.READ_PHONE_STATE,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }

    private fun hasText(text: String): Boolean =
        composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun android10_launches_andAllPagesWork() {
        grant()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("header").assertExists()
        composeRule.onNodeWithTag("bottom_nav").assertExists()
        composeRule.onNodeWithTag("btn_lock_best").assertExists()
        composeRule.onNodeWithTag("strategy_control").assertExists()
        composeRule.onNodeWithTag("lock_status_banner").assertExists()

        composeRule.onNodeWithTag("tab_2").performClick()
        composeRule.waitForIdle()
        assert(hasText("下发基站信息")) { "小区页应包含新增的下发基站信息卡片" }
        assert(hasText("设备与诊断")) { "小区页应包含设备与诊断" }
        assert(hasText("锁频通道能力")) { "小区页应包含锁频通道能力" }

        composeRule.onNodeWithTag("tab_1").performClick()
        composeRule.waitForIdle()
        assert(hasText("频段排行")) { "频段页正常" }

        composeRule.onNodeWithTag("tab_3").performClick()
        composeRule.waitForIdle()
        assert(hasText("快捷操作")) { "工具页正常" }

        composeRule.onNodeWithTag("tab_0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_lock_best").assertExists()
    }
}
