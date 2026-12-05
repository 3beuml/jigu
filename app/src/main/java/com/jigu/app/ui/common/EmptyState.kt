package com.jigu.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigu.app.ui.theme.Wenkai

/**
 * 空状态（D-073 / UI 调研 A6）。
 *
 * **为什么建**：调研原话——「空状态是全 App 唯一什么都不展示的时刻，最适合用
 * `PoemCard` 的朱印语言」。此前收藏空态是一行裸文字（`FavoritesScreen.kt:110`），
 * 与整个 App 的纸墨朱印气质脱节。
 *
 * **设计**：复用分享卡的视觉语言——朱红「汲古」小印 + 一句温和的话 + 一条淡墨细线。
 * 不画插画（美术已终止 D-040）、不用图标（Material 图标在这个语境里太「现代 App」）。
 * 朱印本身既是品牌标记，也承担「这里本该有东西」的视觉提示。
 *
 * **文案原则**：不催促、不推销、不制造焦虑。汲古的定位是「把诗送进生活」，
 * 而不是「拉用户进来」——所以空态说「还没有收藏」而不是「快去收藏！」。
 *
 * @param title 一句话（可带诗意，但要说清状态）
 * @param hint 操作引导（可选，具体到「点哪里」）
 */
@Composable
fun EmptyState(
    title: String,
    hint: String = "",
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 72.dp, bottom = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // 朱印：2×2 小方章，竖排「汲古」，与分享卡同款视觉
        Column(
            modifier = Modifier
                .size(width = 44.dp, height = 88.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF9E2F26)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "汲",
                fontFamily = Wenkai,
                fontSize = 19.sp,
                color = Color(0xFFFFF6F2),
            )
            Text(
                text = "古",
                fontFamily = Wenkai,
                fontSize = 19.sp,
                color = Color(0xFFFFF6F2),
            )
        }

        // 淡墨细线（不是分割线，是「留白里的呼吸」）
        Box(
            modifier = Modifier
                .size(width = 32.dp, height = 1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        )

        Text(
            text = title,
            fontFamily = Wenkai,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (hint.isNotBlank()) {
            Text(
                text = hint,
                fontFamily = Wenkai,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
        // 底部留一点空白，让内容偏上（视觉重心在印章，不在画面中心）
        Box(Modifier.height(24.dp))
    }
}
