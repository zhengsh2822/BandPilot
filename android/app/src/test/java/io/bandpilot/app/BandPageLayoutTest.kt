package io.bandpilot.app

import android.app.Application
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import io.bandpilot.app.core.BandTables
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplication

/**
 * 频段排行页回归测试：页面在首帧布局前就完成 render（快速切页/异步刷新）时，
 * 仍须渲染出三张卡片与频段行，不能出现整页空白（ScrollView.isFillViewport 曾引发的线上问题；
 * Compose 版改为 verticalScroll + AnimatedContent，保留同样的回归断言）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class BandPageLayoutTest {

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
    fun bandsPage_rendersRowsAfterStateChange() {
        grant()
        val activity = composeRule.activity
        val tables = BandTables.get(activity)
        val cucc = tables.carriers.first { it.id == "cucc" }

        composeRule.runOnUiThread {
            activity.carrier = cucc
            activity.detectedCarrier = cucc
            activity.loadedOnce = true
            activity.bandFilter = "NR"
            activity.tab = 1
            activity.render(false)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("filter_NR").assertExists()
        assert(hasText("频段排行")) { "频段页应渲染排行卡片" }
        assert(hasText("n78")) { "中国联通 NR 排行应包含 n78" }
        assert(hasText("n8")) { "中国联通 NR 排行应包含 n8" }
        assert(hasText("n1")) { "中国联通 NR 排行应包含 n1" }
        assert(hasText("综合分")) { "应显示综合分列" }
        assert(hasText("评分怎么来的")) { "应渲染评分说明卡片" }
    }
}
