package com.example.mahjongtable.p4f2c9a17

import com.example.mahjongtable.p4f2c9a17.content.HomeVolume
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

/**
 * 应用入口：**只有一个窗口**。
 *
 * HUD 不再是第二个浮窗 —— 它被拆成两个**挂载在 3D 实体上的面板**
 * （悬浮信息面板 + 桌沿 dock 面板，见 `MahjongTableScene` 与 `MahjongHud.kt`）。
 *
 * 早期曾把 HUD 放进独立 WindowContainer，原因是"与 3D 牌桌同窗的整窗 2D 面板会截断空间射线"。
 * 现在改用世界空间的小面板（无碰撞体、不覆盖整窗），既合并回单窗口，也不再挡射线。
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                HomeVolume()
            }
        }
    }
