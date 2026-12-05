package com.jigu.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * 语义色（D-075 / 配色调研遗留项）。
 *
 * **为什么建**：调研发现代码里有 **49 处零散 `copy(alpha = …)`**，20 种不同组合，
 * 光「分割线」就用了 5 个不同 alpha（0.06 / 0.15 / 0.2 / 0.25 / 0.35）——
 * 同一个 App 里同类元素浓淡不一，且各自拍脑袋定，改主题时无法统一调整。
 *
 * **设计原则**（张彦远「运墨而五色具」）：
 * 层次用**明度**做，且成体系。所以这里不是再造一堆 alpha，
 * 而是把已有的 20 种组合**收敛成语义槽位**——每个槽位一个含义，全 App 同义同值。
 *
 * **用法**：`HorizontalDivider(color = SemanticColors.divider)`，
 * 而不是 `HorizontalDivider(color = SemanticColors.divider)`。
 *
 * **不动的地方**：品牌色透明度（朱印高亮 `primary.copy(alpha=0.15f)` 是「墨迹未干」的
 * 语义，属交互反馈，保留原样可避免破坏既有观感）。
 */
object SemanticColors {

    // ---------- 分割线（原 21 处 / 5 种 alpha → 收敛为 3 档）----------

    /** 极淡分隔：列表内相邻项之间（原 `onSurface.copy(alpha = 0.06f)`，6 处） */
    val dividerFaint: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)

    /** 常规分隔：区块之间（原 `outline.copy(alpha = 0.2f)`，8 处，最常用） */
    val divider: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.outline.copy(alpha = 0.20f)

    /** 强调分隔：需要明确分隔两个语义区（原 0.25/0.35/0.9 三档合并） */
    val dividerStrong: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)

    // ---------- 面（卡片 / chip 底，原 11 处 / 3 种 alpha）----------

    /** 卡片底：比背景略深一档（原 `surfaceVariant.copy(alpha = 0.55f)`） */
    val cardSurface: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)

    /** 未选中 chip 底（原 `surfaceVariant.copy(alpha = 0.5f)`，8 处） */
    val chipIdle: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f)

    /** 选中 chip 底：朱印淡染（原 `primary.copy(alpha = 0.14f)`，7 处） */
    val chipSelected: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

    // ---------- 文字层级补充（onSurfaceVariant 已有主槽位，这里只补极淡档）----------

    /** 占位/极淡文字（原 0.25/0.32 两档合并） */
    val textFaint: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)

    /** 辅助文字（原 0.55/0.6/0.7/0.8 四档收敛；主次文字请优先用 onSurfaceVariant 本身） */
    val textAux: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
}
