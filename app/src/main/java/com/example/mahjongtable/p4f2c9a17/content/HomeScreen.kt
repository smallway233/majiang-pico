package com.example.mahjongtable.p4f2c9a17.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/**
 * 首页：进入应用后先看到这里，而不是直接开牌局。
 *
 * - **AI 对战**：点击进入玩法选择页（`onChooseMode`）
 * - **多人对战**：暂未实现，`enabled = false` 置灰，不响应点击
 *
 * 版式：内容放在一张**圆角卡片**里（6.3 语义色体系的 `fillPrimary` 作表面色），
 * 卡片居中、四角可见圆角；窗口底色保持透明（manifest `materialbackground=0`），
 * 这样牌局页可以只保留文字药丸，不受整窗底色影响。
 *
 * 项目硬规则：2D UI 只用 SpatialUI；颜色/字号一律走主题角色（不写死 color / fontSize）。
 */
@Composable
fun HomeScreen(onChooseMode: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(28.dp)) // 圆角卡片
                .background(PicoTheme.colorScheme.fillPrimary)
                .padding(horizontal = 64.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("桌面对决 · 麻将", style = PicoTheme.typography.displaySmall)
            Spacer(Modifier.height(12.dp))
            Text("PICO Spatial 版 · 单机对战 3 个 AI", style = PicoTheme.typography.titleMedium)

            Spacer(Modifier.height(48.dp))

            Button(
                onClick = onChooseMode,
                modifier = Modifier.width(380.dp),
            ) {
                Text("AI 对战", style = PicoTheme.typography.titleLarge)
            }

            Spacer(Modifier.height(18.dp))

            Button(
                onClick = { /* 多人对战暂未实现 */ },
                enabled = false,
                modifier = Modifier.width(380.dp),
            ) {
                Text("多人对战（敬请期待）", style = PicoTheme.typography.titleLarge)
            }
        }
    }
}
