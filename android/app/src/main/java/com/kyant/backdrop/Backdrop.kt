// 内嵌自 Kyant0/AndroidLiquidGlass（io.github.kyant0:backdrop 2.0.2，Apache-2.0）
// 为适配项目现有 Compose 1.8.3 做了最小修改：去 KMP expect/actual、移除 @Language/toColorLong/kyant shapes 依赖
package com.kyant.backdrop

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density

interface Backdrop {

    val isCoordinatesDependent: Boolean

    fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)? = null
    )
}
