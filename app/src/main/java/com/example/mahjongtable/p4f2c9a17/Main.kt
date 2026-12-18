package com.example.mahjongtable.p4f2c9a17

import androidx.compose.ui.unit.dp
import com.example.mahjongtable.p4f2c9a17.content.HUD_CONTAINER_ID
import com.example.mahjongtable.p4f2c9a17.content.HomeVolume
import com.example.mahjongtable.p4f2c9a17.content.MahjongHudWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.resize.ContainerResizeType

/** 牌桌默认窗口的容器 id，与 AndroidManifest 里的 pico.spatial.windowcontainer.id 保持一致。 */
private const val TABLE_CONTAINER_ID = "YourVolumetricWindowContainer"

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                HomeVolume()
            }
        }

        // HUD 单独一个浮窗，不与 3D 牌桌同处一个容器：
        // 同一容器里铺满整窗的 2D 面板会截断空间射线（点手牌没反应），
        // 拆开后牌桌窗口只剩 3D 内容，射线才能正常打到手牌上。
        WindowContainer(
            id = HUD_CONTAINER_ID,
            form = Form.Planar,
            resizeType = ContainerResizeType.ContentMinSize,
            defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
            defaultSize = WindowContainerSize(width = 900.dp, height = 260.dp),
            // 开窗时铺一层系统材质底板：HUD 的药丸底色（fillPrimary）需要衬在材质上才看得清
            enableMaterialBackground = true,
            // 放在牌桌窗口下方，避免压住牌桌和手牌
            placement = {
                containers
                    .firstOrNull { it.id == TABLE_CONTAINER_ID }
                    ?.let { Placement.bottom(it) }
                    ?: Placement.none()
            },
        ) {
            PicoTheme {
                MahjongHudWindow()
            }
        }
    }
