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
import com.example.mahjongtable.p4f2c9a17.game.engine.GameMode
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/**
 * 玩法选择页：首页点「AI 对战」后先到这里，选定玩法再进入牌局。
 *
 * 四个玩法（[GameMode]）全部开放：血战到底 / 血流成河 / 广东推倒胡 / 练习模式，
 * 按钮的标题与副标题直接取枚举的 `label` / `subtitle`，文案与引擎规则同源。
 *
 * 版式与首页一致：内容放在居中圆角卡片里，颜色/字号全走 PicoTheme 角色。
 */
@Composable
fun ModeSelectScreen(
    onSelectMode: (GameMode) -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(PicoTheme.colorScheme.fillPrimary)
                .padding(horizontal = 64.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("选择玩法", style = PicoTheme.typography.displaySmall)
            Spacer(Modifier.height(12.dp))
            Text("选定玩法后进入牌局（前三个为 1 人 + 3 个 AI）", style = PicoTheme.typography.titleMedium)

            Spacer(Modifier.height(40.dp))

            for ((i, mode) in GameMode.entries.withIndex()) {
                if (i > 0) Spacer(Modifier.height(16.dp))
                ModeButton(mode, onSelectMode)
            }

            Spacer(Modifier.height(32.dp))

            Button(
                onClick = onBack,
                modifier = Modifier.width(460.dp),
            ) {
                Text("返回首页", style = PicoTheme.typography.titleLarge)
            }
        }
    }
}

/** 一个玩法：两行文字的按钮（玩法名 + 规则副标题）。 */
@Composable
private fun ModeButton(mode: GameMode, onSelect: (GameMode) -> Unit) {
    Button(
        onClick = { onSelect(mode) },
        modifier = Modifier.width(460.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(mode.label, style = PicoTheme.typography.titleLarge)
            Text(mode.subtitle, style = PicoTheme.typography.titleSmall)
        }
    }
}
