package com.jigu.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 中国传统色标准调色板（D-070 / D-054 决策 4）。
 *
 * **来源**：`docs/research/JIZHI-COLOR.md` 的 28 个 ✅ 档色，色值取自
 * 郭浩/李健明《中国传统色》、zhongguose.com、中科院《色谱》(1957) 交叉校验。
 *
 * **为什么单独建文件**：此前节气色分散在 Theme.kt 的 TERM_TONES 里手工调，
 * 色名与色值无统一出处、无法复用。集中后：
 * 1. 每个色有名、有出处、有色值，可追溯
 * 2. 节气换肤 / 卡片装饰 / 暗色点缀 都从这里取
 * 3. 新增配色场景（如分享卡、名句卡）不必再造色值
 *
 * **⚠️ 已修正的命名冲突**：旧 Theme.kt 把「白露·秋分」的月白写成 #5C7C99（青灰蓝），
 * 但标准「月白」是 #D6ECF0（微带青蓝的白）。本次按 D-054 决策 4 修正。
 * 注：月白作主色太浅（对比度不足），故节气主色改用「黛蓝」系的深色，
 * 月白只作浅色装饰 / 暗色模式的亮色点缀。详见 TERM_TONES。
 */
object TraditionalColors {

    // ---------- 红系（11）----------
    /** 玉红：比印章朱红更暖更亮，宜卡片装饰，不宜替换印章 */
    val YuHong = Color(0xFFC04851)

    /** 合欢红：浅粉，暗色模式「夜樱」点缀，不宜作正文文字（对比低） */
    val HeHuanHong = Color(0xFFF0A1A8)

    /** 胭脂：印章朱红的姊妹色，宜暗色模式主色备选 */
    val YanZhi = Color(0xFF9D2933)

    /** 绯红：亮深红，《说文》「绯，帛赤色也」 */
    val FeiHong = Color(0xFFC83C23)

    /** 枣红：沉稳深红，宜暗色角标 */
    val ZaoHong = Color(0xFFC32136)

    /** 绛紫：深紫红 */
    val JiangZi = Color(0xFF8C4356)

    /** 桃红：明亮粉红 */
    val TaoHong = Color(0xFFF47983)

    /** 海棠红：粉红偏深 */
    val HaiTangHong = Color(0xFFDB5A6B)

    /** 樱桃色：樱桃红 */
    val YingTaoSe = Color(0xFFC93756)

    /** 酡颜：饮酒后脸色，橙红 */
    val TuoYan = Color(0xFFF9906F)

    /** 殷红：深正红 */
    val YanHong = Color(0xFFBE002F)

    // ---------- 青蓝系（7）----------
    /** 黛蓝：深青蓝，宜节气主色（立冬/小雪） */
    val DaiLan = Color(0xFF425066)

    /** 黛绿：青绿偏暗 */
    val DaiLv = Color(0xFF426666)

    /** 黛（青黑）：青黑偏紫 */
    val Dai = Color(0xFF4A4266)

    /** 花青：深靛蓝 */
    val HuaQing = Color(0xFF003472)

    /** 竹青：竹叶青 */
    val ZhuQing = Color(0xFF789262)

    /** 青碧：明亮的青绿 */
    val QingBi = Color(0xFF48C0A3)

    /** 缥（缥色）：淡青绿 */
    val PiaoSe = Color(0xFF7FECAD)

    // ---------- 白黄系（5）----------
    /** 鸭卵青：极淡青白（近宣纸） */
    val YaMaoQing = Color(0xFFE0EEE8)

    /** 缃色：浅黄（《释名》缃，桑也，如桑叶初生之色） */
    val XiangSe = Color(0xFFF0C239)

    /** 秋香色：暗黄绿，宜节气主色（立秋/处暑） */
    val QiuXiangSe = Color(0xFFD9B611)

    /** 牙色：象牙白偏黄 */
    val YaSe = Color(0xFFEEDEB0)

    /** 藕荷：浅紫粉 */
    val OuHe = Color(0xFFE4C6D0)

    // ---------- 黑褐系（4）----------
    /** 玄色：赤黑 */
    val XuanSe = Color(0xFF622A1D)

    /** 玄青：深青黑，宜节气主色（大雪/冬至） */
    val XuanQing = Color(0xFF3D3B4F)

    /** 鸦青：鸦羽青黑 */
    val YaQing = Color(0xFF424C50)

    /** 月白：微带青蓝的白（D-054 修正：旧值 #5C7C99 是错误标注） */
    val YueBai = Color(0xFFD6ECF0)

    /** 缟：素白（《说文》「缟，鲜色也」） */
    val Gao = Color(0xFFF2ECDE)

    /** 全部颜色按名索引（调试 / 未来「色彩图鉴」页可用） */
    val all: Map<String, Color> = linkedMapOf(
        "玉红" to YuHong, "合欢红" to HeHuanHong, "胭脂" to YanZhi, "绯红" to FeiHong,
        "枣红" to ZaoHong, "绛紫" to JiangZi, "桃红" to TaoHong, "海棠红" to HaiTangHong,
        "樱桃色" to YingTaoSe, "酡颜" to TuoYan, "殷红" to YanHong,
        "黛蓝" to DaiLan, "黛绿" to DaiLv, "黛" to Dai, "花青" to HuaQing,
        "竹青" to ZhuQing, "青碧" to QingBi, "缥色" to PiaoSe,
        "鸭卵青" to YaMaoQing, "缃色" to XiangSe, "秋香色" to QiuXiangSe,
        "牙色" to YaSe, "藕荷" to OuHe,
        "玄色" to XuanSe, "玄青" to XuanQing, "鸦青" to YaQing,
        "月白" to YueBai, "缟" to Gao,
    )
}
