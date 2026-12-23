package com.jigu.app.ui.detail

import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigu.app.data.JiguSettings
import com.jigu.app.data.PoemsDb
import com.jigu.app.ui.attributionSubtitle
import com.jigu.app.ui.signatureOf
import com.jigu.app.ui.theme.PoemBodySmallStyle
import com.jigu.app.ui.theme.PoemTextStyle
import com.jigu.app.ui.theme.PoemTitleStyle
import com.jigu.app.ui.theme.Wenkai
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.jigu.app.ui.theme.SemanticColors

/** 详情页：原文 / 诗人小传 / 意象与标签 / 相关诗词；横竖排切换（D-007 雅言取材）。
 *  批11：赏画体系整体拆除（用户定案美术搁置）——正文背景画、赏画行、鉴赏入口已移除。
 *  highlight（D-043 R1）：名句搜索直达时高亮命中的句/段（竖排模式暂不标记）。 */
@Composable
fun DetailScreen(
    id: Int,
    onBack: () -> Unit,
    onOpen: (Int) -> Unit,
    highlight: String = "",
    // D-100：详情页补收藏/做卡片/作者跳转——原来从搜索、书库、诗历点进来是死路
    onCard: (Int) -> Unit = {},
    onOpenAuthor: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    var poem by remember { mutableStateOf<PoemsDb.Poem?>(null) }
    var related by remember { mutableStateOf<List<PoemsDb.Poem>>(emptyList()) }
    // D-100：收藏状态（切换后靠版本号触发重算）
    var favVersion by remember { mutableStateOf(0) }
    val isFav = remember(poem, favVersion) {
        runCatching {
            val cur = poem
            cur != null && PoemsDb.get(context).favoriteIds().contains(cur.id)
        }.getOrDefault(false)
    }
    // 赏析层（D-066 / D-105）：公版评点（原「注释」栏已按 D-105 撤出）
    var anno by remember { mutableStateOf<PoemsDb.Annotations?>(null) }
    var vertical by rememberSaveable { mutableStateOf(false) }
    // D-112（P2-4）：正文字号档位（小/标准/大/特大），详情页工具栏「字号」里切
    var textScale by remember { mutableStateOf(JiguSettings.textScale(context)) }
    var showTextScale by remember { mutableStateOf(false) }
    val bodySize = textScale.bp
    val bodyScroll = rememberScrollState()

    var themes by remember { mutableStateOf<List<String>>(emptyList()) }
    // R8 古文阅读器化：段落锚点目录 + 续读进度（散文类目专用）
    var showParaSheet by remember { mutableStateOf(false) }
    var paraYs by remember { mutableStateOf<Map<Int, Float>>(emptyMap()) }
    var colRootY by remember { mutableStateOf(0f) }
    var jumpPara by remember { mutableStateOf<Int?>(null) }
    var restoredRead by remember { mutableStateOf(false) }
    val readPrefs = context.getSharedPreferences("jigu_prefs", android.content.Context.MODE_PRIVATE)
    LaunchedEffect(id) {
        withContext(Dispatchers.IO) {
            val db = PoemsDb.get(context)
            db.poemById(id)?.let {
                poem = it
                themes = db.themesFor(it.id)
                related = db.related(it)
                anno = db.annotationsFor(it.id)
            }
        }
    }
    // 横竖互切时复位：旧滚动位跨排式残留会标题出画、首列被裁（P0-2）
    LaunchedEffect(vertical) {
        bodyScroll.scrollTo(0)
    }
    // R8 续读：散文类目——重开恢复上次滚动比（竖排不恢复）
    LaunchedEffect(poem?.id, vertical) {
        val cur = poem ?: return@LaunchedEffect
        if (vertical || cur.category !in PROSE_CATEGORIES) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        if (!restoredRead && bodyScroll.maxValue > 0) {
            val ratio = readPrefs.getFloat("read_$id", 0f)
            if (ratio > 0.02f && ratio < 0.98f) {
                bodyScroll.scrollTo((ratio * bodyScroll.maxValue).toInt())
            }
            restoredRead = true
        }
    }
    DisposableEffect(poem?.id) {
        onDispose {
            val cur = poem
            if (cur != null && cur.category in PROSE_CATEGORIES && bodyScroll.maxValue > 0) {
                val ratio = (bodyScroll.value.toFloat() / bodyScroll.maxValue).coerceIn(0f, 1f)
                readPrefs.edit().putFloat("read_$id", ratio).apply()
            }
        }
    }
    // R8 段落跳转
    LaunchedEffect(jumpPara, paraYs.size) {
        val target = jumpPara ?: return@LaunchedEffect
        val y = paraYs[target] ?: return@LaunchedEffect
        bodyScroll.animateScrollTo((y - colRootY - 90f).toInt().coerceAtLeast(0))
        jumpPara = null
    }

    val p = poem
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = if (vertical) "竖排" else "横排",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton2(text = if (vertical) "横排" else "竖排") { vertical = !vertical }
            TextButton2(text = "字号") { showTextScale = true }
            val cur0 = poem
            if (cur0 != null && !vertical && cur0.category in PROSE_CATEGORIES && cur0.paragraphs.size > 2) {
                TextButton2(text = "段落") { showParaSheet = true }
            }
            // D-100：详情页补收藏/做卡片。
            // 原来详情页只有「返回 / 横竖排 / 段落」——从搜索、书库、诗历点进来的每一首
            // 都**无法收藏、无法做卡片**，只能退回今日页碰运气。这是明显的功能死路。
            cur0?.let { cur ->
                IconButton(onClick = {
                    PoemsDb.get(context).toggleFavorite(cur.id)
                    favVersion += 1
                }) {
                    Icon(
                        if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (isFav) "取消收藏" else "收藏",
                        tint = if (isFav) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton2(text = "做卡片") { onCard(cur.id) }
            }
        }

        if (p == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(bodyScroll)
                .padding(horizontal = 32.dp),  // R7：页边留白 28→32
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = p.title,
                // D-072：去掉硬编码 FontFamily.Serif —— 与全局 JiguTypography（文楷）统一家族。
                // 此前标题用系统 Serif、正文用文楷，一家页面里两套字体，层级感直接失效。
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            // D-106：署名行可点 → 诗人主页（R2「诗人是第一公民」）。
            // 此前是纯 Text：读诗时看到陌生作者没有任何路径看到他是谁，
            // 只能退出→找作者维度→搜人名。onOpenAuthor / author/{id} 路由早已就绪。
            val authorId = p.authorId
            if (authorId > 0) {
                Text(
                    text = signatureOf(p),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clickable { onOpenAuthor(authorId) },
                )
            } else {
                Text(
                    text = signatureOf(p),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                )
            }
            if (attributionSubtitle(p).isNotBlank()) {
                Text(
                    text = attributionSubtitle(p),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 20.dp),
                )
            } else {
                Spacer(modifier = Modifier.height(20.dp))
            }

            // D-104：名句提示。
            // 数据里已有 396 条名句（famous_lines），但**详情页从来没展示过**——
            // 只在今日页用过。读者打开《将进酒》时看不到「君不见黄河之水天上来」
            // 被标出来，浪费了这批经人工/权威选本确认的名句。
            // 放在正文上方、以淡色引文式呈现，不抢正文视觉。
            if (!vertical && p.famousLine.isNotBlank() &&
                p.paragraphs.any { it.contains(p.famousLine.take(4)) }
            ) {
                Text(
                    text = p.famousLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp),
                )
            }

            if (vertical) {
                VerticalPoem(p.paragraphs, bodySize)
            } else if (p.category in PROSE_CATEGORIES) {
                // R8 阅读器化：散文逐段渲染并捕获段锚（目录跳段/续读定位）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { colRootY = it.positionInRoot().y },
                ) {
                    p.paragraphs.forEachIndexed { i, para ->
                        Text(
                            text = INDENT + para,
                            style = PoemTextStyle.copy(
                                fontSize = bodySize.sp,
                                lineHeight = (bodySize * 1.72).sp,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { c ->
                                    paraYs = paraYs + (i to c.positionInRoot().y)
                                },
                        )
                    }
                }
            } else {
                PoemBody(p.paragraphs, p.category, highlight, baseSize = bodySize)
            }
            Spacer(Modifier.height(28.dp))

            // 意象 / 标签（P1-16）：分类与意象分两行；季节词归一（秋天/秋 并存去重）
            val seasonCanon = mapOf("春天" to "春", "夏天" to "夏", "秋天" to "秋", "冬天" to "冬")
            val tagChips = p.tags.map { seasonCanon[it] ?: it }.distinct()
            val imageryChips = p.imagery.distinct()
            if (tagChips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tagChips.forEach { chip -> Chip(chip) }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (imageryChips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    imageryChips.forEach { chip -> Chip(chip) }
                }
                Spacer(Modifier.height(24.dp))
            }

            // 诗人小传（公版）
            if (p.brief.isNotBlank()) {
                SectionTitle("诗人小传")
                Text(
                    text = p.brief,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
            }

            // 赏析层（D-066 / D-054 决策 3，**D-105 收紧**）：只展示公版评点，带出处标注。
            // 原「注释」栏（kind=note，1,640 条今人辞解）已按 D-105 从数据层撤出——
            // 实测那是现代词典式注释而非公版，故 UI 也不再有「注释」区块。
            // 先取局部变量：anno 是 delegated property，Kotlin 无法智能转换。
            val a = anno
            if (a != null && a.comments.isNotEmpty()) {
                SectionTitle("评点")
                a.comments.forEach { c ->
                    Column(modifier = Modifier.padding(vertical = 5.dp)) {
                        Text(
                            text = c.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // 出处标注（D-054 决策 3）：评者 / 书名
                        val attribution = listOfNotNull(
                            c.author.takeIf { it.isNotBlank() }?.let { "—— $it" },
                            c.source.takeIf { it.isNotBlank() }?.let { "《$it》" },
                        ).joinToString(" ")
                        if (attribution.isNotBlank()) {
                            Text(
                                text = attribution,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            // 底本缺字说明（D-076）：正文含 □ 时给一次解释。
            // □ 是古籍整理的标准学术标记（底本残损），数据层保留是诚实；
            // 但读者第一次见到会以为是乱码/缺字体，需一句话说清。
            if (p.paragraphs.any { it.contains('□') || it.contains('囗') }) {
                Text(
                    text = "文中的 □ 表示底本此处残损，原字无法辨认——保留空缺而非臆补。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 12.dp),
                )
                Spacer(Modifier.height(12.dp))
            }

            // 相关诗词
            if (related.isNotEmpty()) {
                SectionTitle("相关诗词")
                related.forEach { rp ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(rp.id) }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = "《${rp.title}》",
                            style = PoemTitleStyle,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "${rp.author} ｜ " + rp.body.replace('\n', ' ').take(28) + "…",
                            style = PoemBodySmallStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(color = SemanticColors.divider)
                }
            }
            Spacer(Modifier.height(com.jigu.app.DOCK_CLEARANCE))
        }
    }

    if (showParaSheet && p != null) {
        ParaSheet(
            paragraphs = p.paragraphs,
            onDismiss = { showParaSheet = false },
            onJump = { i ->
                showParaSheet = false
                jumpPara = i
            },
        )
    }

    // D-112（P2-4）：字号选择弹窗——四档，选了即存、即生效（正文字号随 `bodySize` 重算）
    if (showTextScale) {
        TextScaleSheet(
            current = textScale,
            onDismiss = { showTextScale = false },
            onPick = { scale ->
                textScale = scale
                JiguSettings.setTextScale(context, scale)
                showTextScale = false
            },
        )
    }
}

/** D-112：字号档位弹窗（小/标准/大/特大）。每档用对应字号预览一句诗，所见即所得。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextScaleSheet(
    current: JiguSettings.TextScale,
    onDismiss: () -> Unit,
    onPick: (JiguSettings.TextScale) -> Unit,
) {
    val labels = mapOf(
        JiguSettings.TextScale.SMALL to "小",
        JiguSettings.TextScale.NORMAL to "标准",
        JiguSettings.TextScale.LARGE to "大",
        JiguSettings.TextScale.XLARGE to "特大",
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "正文字号",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        Column(modifier = Modifier.padding(bottom = 32.dp)) {
            JiguSettings.TextScale.entries.forEach { scale ->
                val selected = scale == current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(scale) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = labels[scale] ?: scale.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.width(56.dp),
                    )
                    Text(
                        text = "床前明月光，疑是地上霜。",
                        style = PoemTextStyle.copy(fontSize = scale.bp.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    if (selected) {
                        Text(
                            "✓",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                HorizontalDivider(color = SemanticColors.divider)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParaSheet(
    paragraphs: List<String>,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "段落目录",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            items(paragraphs.size) { i ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onJump(i) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        "第${i + 1}段",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        paragraphs[i].take(24) + if (paragraphs[i].length > 24) "…" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = SemanticColors.divider)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun Chip(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.shapes.small,
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun TextButton2(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** 竖排（P0-1/P0-2 修订）：段落分列、列内自上而下；用 RTL 布局方向实现段与列自右向左。
 * 字体改文楷子集（原 Serif 平台字体缺生僻字出豆腐）。
 *
 * **D-111（P2-2）竖排不再丢标点**：原实现把标点字符直接跳过（竖排按古书式去标点），
 * 读者看到的是无标点文字、断句全靠猜。文楷自带竖排标点形式（U+FE10–FE19 / U+FE30–FE4F），
 * 子集已收录这 42 个码位（`tools/fonts/subset_font.py`）；本函数把横排标点按字体 `vert` 表
 * 映射成竖排码位（，→︐ 。→︒ 「→﹁ 等），竖排里标点**正确竖置**。
 * 无竖排形式的字符（ASCII 括号/引号、—、· 等）保留原形，至少不丢。
 * P排-1 同步：句读组建列（一列一句读组 ≤12 字，取法龙谱句断），多行段=章时列距加空；
 * 小序/长段仍按定长分列。 */
private val VERTICAL_PUNCT_MAP: Map<Char, Char> = mapOf(
    '，' to '︐', '。' to '︒', '、' to '︑', '；' to '︔', '：' to '︓',
    '！' to '︕', '？' to '︖', '（' to '︵', '）' to '︶',
    '「' to '﹁', '」' to '﹂', '『' to '﹃', '』' to '﹄',
    '“' to '﹃', '”' to '﹄', '‘' to '﹁', '’' to '﹂',
    '《' to '︽', '》' to '︾', '〈' to '︿', '〉' to '﹀',
    '【' to '︻', '】' to '︼', '〔' to '︹', '〕' to '︺',
    '〖' to '︗', '〗' to '︘', '…' to '︙',
)
private const val VERTICAL_MAX_COLUMN = 12

/** 竖排展示字符：标点换成竖排形式；无映射的保留原字符。 */
internal fun verticalChar(ch: Char): Char = VERTICAL_PUNCT_MAP[ch] ?: ch

@Composable
private fun VerticalPoem(paragraphs: List<String>, baseSize: Int = 25) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            paragraphs.forEachIndexed { index, para ->
                val lines = paragraphToLines(para, maxSentence = VERTICAL_MAX_COLUMN)
                val columns = if (lines.size > 10) {
                    para.chunked(VERTICAL_MAX_COLUMN)
                } else lines
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = if (index > 0 && lines.size > 1) Modifier.padding(start = 8.dp) else Modifier,
                ) {
                    columns.forEach { colText ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            colText.forEach { ch ->
                                // D-111：标点不丢，映射为竖排形式（︐︒﹁﹂…）；其余原样渲染
                                val shown = verticalChar(ch)
                                // D-076：缺字框在竖排里同样弱化（否则单字独立渲染时更醒目）
                                val isMissing = ch == '□' || ch == '囗'
                                Text(
                                    text = shown.toString(),
                                    fontSize = baseSize.sp,
                                    lineHeight = (baseSize * 1.17).sp,
                                    fontFamily = Wenkai,
                                    color = if (isMissing) {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    } else {
                                        MaterialTheme.colorScheme.onBackground
                                    },
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
