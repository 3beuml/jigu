#!/usr/bin/env python3
"""汲古数据包构建脚本。

把 chinese-poetry 数据集（外加蒙学目录中的古文观止等）清洗、归一（OpenCC t2s）、
去重后写入 SQLite，产出两个库：

  1. 精选库 jigu-core.db   -> app/src/main/assets/data/（随 APK 打包）
  2. 全量库 jigu-full.db   -> build-datapack/（App 内可选下载，不进 git）

用法：
  python tools/datapack/build.py --dataset <chinese-poetry 克隆目录>

设计要点（对应 docs/DECISIONS.md D-005/D-006）：
  - 一套 schema，两个库：同一构建函数，喂不同的数据源清单
  - 全文归一为简体（OpenCC t2s）；去重指纹 = md5(title|author|body)
  - FTS5 trigram 全文索引（Android 11+ 原生支持；API 26-29 需 App 侧 LIKE 兜底，
    阶段 6 处理，见 D-008 待办）
  - notes 列承载公版评点（幽梦影各家评点等），呼应 D-007 内容策略
  - PRAGMA user_version = schema_version；meta 表记录 data_version 与各分类计数
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sqlite3
import sys
import time
from pathlib import Path

from opencc import OpenCC

T2S = OpenCC("t2s")

REPO = Path(__file__).resolve().parents[2]

SCHEMA_VERSION = 10  # +1: anthology 列（D-079 权威选本标记，供名篇池）
DATA_VERSION = 50  # +1: 诗话引诗→原诗评点（D-110：公版诗话关联，零版权风险增量）
#                    （曲题锚+乐章作者继承）、近三百年词评点转 notes、敦煌曲子词尾标剥除

SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);

CREATE TABLE authors(
  id         INTEGER PRIMARY KEY,
  name       TEXT NOT NULL,
  dynasty    TEXT NOT NULL DEFAULT '',
  brief      TEXT NOT NULL DEFAULT '',
  birth_year INTEGER,
  death_year INTEGER,
  UNIQUE(name, dynasty)
);

CREATE TABLE poems(
  id         INTEGER PRIMARY KEY,
  category   TEXT NOT NULL,
  type       TEXT NOT NULL DEFAULT '',
  genre      TEXT NOT NULL DEFAULT '',    -- 古文文体 13 类（古文观止；诗词为空）
  era        TEXT NOT NULL DEFAULT '',
  title      TEXT NOT NULL,
  author_id  INTEGER REFERENCES authors(id),
  rhythmic   TEXT NOT NULL DEFAULT '',
  chapter    TEXT NOT NULL DEFAULT '',
  section    TEXT NOT NULL DEFAULT '',
  paragraphs TEXT NOT NULL,
  tags       TEXT NOT NULL DEFAULT '[]',
  notes      TEXT NOT NULL DEFAULT '[]',
  hash       TEXT NOT NULL,
  source_id  TEXT NOT NULL DEFAULT '',
  popularity INTEGER NOT NULL DEFAULT 0,
  -- D-079 权威选本标记：逗号分隔的选本名（如「唐诗三百首」「宋词三百首」）。
  -- 今日推送「名篇池」的骨干来源——此前选本诗已在库但合并进大分类、无独立标记，
  -- 导致日推池选不到（李白杜甫苏轼全不出现）。
  anthology TEXT NOT NULL DEFAULT '',
  UNIQUE(category, hash)
  -- 瘦身（SCHEMA 7，遗留清单"APK 瘦身"）：body 列已删——正文 = paragraphs 逐行
  -- 按换行符拼接的完全冗余存储（Kotlin 侧 Poem.body 由 paragraphs 还原，UI 零改动）；
  -- 全文检索改以 paragraphs 列为源（FTS 外部内容表）
);
CREATE INDEX idx_poems_category ON poems(category);
CREATE INDEX idx_poems_type     ON poems(type);
CREATE INDEX idx_poems_era      ON poems(era);
CREATE INDEX idx_poems_author   ON poems(author_id);
CREATE INDEX idx_poems_title    ON poems(title);

-- 赏析层（D-066 / D-054 决策 3，D-105 收紧为白名单）：出处标注 + 公版评点全文。
-- 为什么不复用 poems.notes：notes 是纯字符串数组，无法区分「注释/评点/赏析」，
-- 也没有「评者/书名」结构化字段（D-054 要求「出处标注」，必须结构化）。
-- kind: comment=公版评点（D-105 起**只收白名单来源的公版评点**，不再收 note 辞解注释）
--       / note=辞解注释（**D-105 起停用**：实测 1,640 条全为今人辞解，非公版）
--       / appreciation=赏析（**禁现代鉴赏辞典**，D-066 已清理 119 条）
-- source: 评点出处书名（如「幽梦影」「近三百年名家词选」）；author: 评者（如「曹秋岳」）
-- ⚠️ 铁律：只收公版（作者逝世 >50 年）评点；今人辞解/赏析/译文一律不得入库。
CREATE TABLE annotations(
  id       INTEGER PRIMARY KEY,
  poem_id  INTEGER NOT NULL REFERENCES poems(id),
  kind     TEXT NOT NULL,              -- comment（D-105 后实际只有 comment）
  source   TEXT NOT NULL DEFAULT '',   -- 出处书名
  author   TEXT NOT NULL DEFAULT '',   -- 评者
  body     TEXT NOT NULL,              -- 全文
  seq      INTEGER NOT NULL DEFAULT 0  -- 同诗多条排序
);
CREATE INDEX idx_anno_poem ON annotations(poem_id);
CREATE INDEX idx_anno_kind ON annotations(kind);

-- 名句表（今日页亮一句、名句模块浏览）；种子见 FAMOUS_LINES，构建期解析回 poem_id
CREATE TABLE famous_lines(
  id      INTEGER PRIMARY KEY,
  poem_id INTEGER NOT NULL REFERENCES poems(id),
  line    TEXT NOT NULL,
  source  TEXT NOT NULL DEFAULT 'manual',  -- manual=种子 / auto=热度补种（精修时按此筛）
  UNIQUE(poem_id)
);

-- 全文检索（D-058）：fts5 unicode61，索引 title + author_name。
-- 为什么不索引正文：trigram 索引正文会让 42 万条库膨胀 +476MB（实测），
-- unicode61 索引正文也 +228MB，均不可接受；且中文 trigram 需 3 字以上才能匹配，
-- 「柳永」「高启」这类 2 字人名永远搜不到（实测 0 命中）。
-- 正文片段搜索由 famous_lines（名句表 400 条）+ App 侧 LIKE 兜底承担。
-- author_name 冗余进索引（不从 authors 表 JOIN），保证 FTS 单表可查。
CREATE VIRTUAL TABLE poems_fts USING fts5(
  title, author_name, tokenize='unicode61'
);

-- 日推引擎的节气/节日映射（阶段 2 填充）
CREATE TABLE calendar_map(
  id      INTEGER PRIMARY KEY,
  kind    TEXT NOT NULL,   -- solar_term | huaxin | festival | phenology
  key     TEXT NOT NULL,
  name    TEXT NOT NULL DEFAULT '',
  poem_id INTEGER REFERENCES poems(id),
  note    TEXT NOT NULL DEFAULT ''
);

-- 主题（题材）标签：诗词专用，与意象体系同构
CREATE TABLE themes(
  id   INTEGER PRIMARY KEY,
  name TEXT NOT NULL UNIQUE,
  grp  TEXT NOT NULL DEFAULT ''            -- 题材四门：写景/抒怀/咏物/世情
);
CREATE TABLE poem_theme(
  poem_id  INTEGER REFERENCES poems(id),
  theme_id INTEGER REFERENCES themes(id),
  PRIMARY KEY(poem_id, theme_id)
);

-- 循物寻诗（阶段 1 建表，词表 v0 随后填充）
CREATE TABLE imagery(
  id   INTEGER PRIMARY KEY,
  name TEXT NOT NULL UNIQUE,
  note TEXT NOT NULL DEFAULT ''
);
CREATE TABLE poem_imagery(
  poem_id    INTEGER REFERENCES poems(id),
  imagery_id INTEGER REFERENCES imagery(id),
  PRIMARY KEY(poem_id, imagery_id)
);

-- 主题诗单（预编 24 节气 + 8 节日，阶段 6 填充）
CREATE TABLE collections(
  id   INTEGER PRIMARY KEY,
  name TEXT NOT NULL,
  kind TEXT NOT NULL DEFAULT '',
  note TEXT NOT NULL DEFAULT ''
);
CREATE TABLE collection_items(
  collection_id INTEGER REFERENCES collections(id),
  poem_id       INTEGER REFERENCES poems(id),
  sort          INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(collection_id, poem_id)
);

-- 用户数据（收藏；自建诗单阶段 6 定）
CREATE TABLE favorites(
  poem_id    INTEGER PRIMARY KEY REFERENCES poems(id),
  created_at INTEGER NOT NULL
);

-- 关注诗人（D-043 R2）：用户数据表（与 favorites 同为随版本迁移保留；restore 按姓名重解析 id）
CREATE TABLE follows(
  author_id  INTEGER PRIMARY KEY REFERENCES authors(id),
  name       TEXT NOT NULL DEFAULT '',   -- 快照姓名：跨版本 id 漂移时按 name+dynasty 重解析
  dynasty    TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);
"""


def theme_hits_for(title: str, body: str) -> list[str]:
    """主题打标 v2→v3（权重制纯函数）：标题词命中即成；正文词需 >=2 处；负向词命中即弃。
    词法："^X" = 标题前缀匹配（v3 引入，救"送"单字全文匹配过宽——25449 篇全库 7.6% 全是送别）；
    其余子串命中。改词表必跑 tools/datapack/test_pipeline.py（含一正一负用例）。
    "咏物"特判：标题以"咏"开头且非咏史怀古（防止"咏史诗"被记咏物）。"""
    hits = []
    for name, grp, t_kws, b_kws, negs in THEME_RULES:
        if name == "咏物":
            continue
        if any(k in title or k in body for k in negs):
            continue
        t_hit = any(
            (title.startswith(k[1:]) if k.startswith("^") else k in title)
            for k in t_kws
        )
        b_count = sum(body.count(k) for k in b_kws)
        if t_hit or b_count >= 2:
            hits.append(name)
    if not ("咏史怀古" in hits or title.startswith("咏史")) and title.startswith("咏"):
        hits.append("咏物")
    return hits


def s(text: str) -> str:
    """繁->简 + 清理不可见空白 + 字形门闩（文楷缺字替换为 Unihan 可映射的通行字）+ 清洗 PUA 乱码。"""
    out = T2S.convert(text).strip()
    # OpenCC 不处理的生僻变体，点名映射（茍=苟之异体，四书五经源文本出现）
    # 批11（D-033）+= 殆知阁底本异体：搆蜯鑚兎逺舎髄讐徳鼈衞凢蠧鬭竒碬阨愼 歴
    for a, b in MANUAL_VARIANTS.items():
        out = out.replace(a, b)
    out = "".join(ch for ch in out if not (0xE000 <= ord(ch) <= 0xF8FF))
    if GLYPH_GATE["cmap"]:
        out = "".join(_gate_char(ch) for ch in out)
    return out


# 手工变体映射（谨慎点名，每条有据；不做批量异体归并）
MANUAL_VARIANTS = {
    "茍": "苟",
    # 批11（D-033）殆知阁底本异体 → 通行字
    "搆": "构", "蜯": "蚌", "鑚": "钻", "兎": "兔", "逺": "远", "舎": "舍",
    "髄": "髓", "讐": "仇", "徳": "德", "鼈": "鳖", "衞": "卫", "凢": "凡",
    "蠧": "蠹", "鬭": "斗", "竒": "奇", "碬": "碫", "阨": "厄", "愼": "慎",
    "歴": "历", "畧": "略", "廻": "回", "灋": "法", "髙": "高",
}

# 去重指纹归一表（与 tools/nightshift/20261117/dedup_scan.py 同源——VAR+NORM_MAP 合并；
# 只参与 hash 计算，不改展示文本。同文异标点/异体/繁简两版在同一 category 内由
# UNIQUE(category,hash) 吞并，治理批 2026-11-19）
HASH_VARIANTS = {
    "凢": "凡", "蠧": "蠹", "搆": "构", "蜯": "蚌", "鑚": "钻", "兎": "兔", "逺": "远",
    "舎": "舍", "髄": "髓", "讐": "仇", "徳": "德", "鼈": "鳖", "衞": "卫", "歎": "叹",
    "脩": "修", "戲": "戏", "鬭": "斗", "竒": "奇", "碬": "碫", "阨": "厄", "愼": "慎",
    "歴": "历", "畧": "略", "廻": "回", "灋": "法", "髙": "高",
    "茍": "苟", "於": "于", "遊": "游", "甯": "宁", "鹹": "咸", "卻": "却", "囘": "回",
    "羣": "群", "歸": "归", "徧": "遍", "彊": "强", "饑": "饥", "衆": "众", "裏": "里",
    "爲": "为", "發": "发", "覩": "睹", "悅": "悦", "說": "说", "爾": "尔", "曏": "向",
    "嚮": "向", "鄉": "向", "黨": "倘", "蚤": "早", "倍": "背", "畔": "叛", "錯": "措",
    "寘": "置", "田": "畋", "辟": "避",
}
_JAZHU_RE = re.compile(r"【[^】]*】")


def norm_key(text: str) -> str:
    """去重指纹归一：剥【夹注】+ 繁转简 + 异体归并 + 仅留基本区 CJK（去标点空白）。"""
    t = _JAZHU_RE.sub("", text)
    t = T2S.convert(t)
    t = "".join(HASH_VARIANTS.get(c, c) for c in t)
    return "".join(ch for ch in t if 0x4E00 <= ord(ch) <= 0x9FFF)



# 字形门闩状态（main 里加载）
GLYPH_GATE: dict = {"cmap": set(), "variants": {}, "cache": {}, "stats": {}}


def _gate_char(ch: str) -> str:
    cp = ord(ch)
    if cp < 0x2E80:  # ASCII/标点/符号不查
        return ch
    cached = GLYPH_GATE["cache"].get(cp)
    if cached is not None:
        return cached
    rep = ch
    if cp not in GLYPH_GATE["cmap"]:
        cands = GLYPH_GATE["variants"].get(cp, {})
        for prio in sorted(cands):
            found = next((chr(c) for c in sorted(cands[prio]) if c in GLYPH_GATE["cmap"]), None)
            if found:
                rep = found
                break
    if rep != ch:
        GLYPH_GATE["stats"][f"{ch}->{rep}"] = GLYPH_GATE["stats"].get(f"{ch}->{rep}", 0) + 1
    GLYPH_GATE["cache"][cp] = rep
    return rep


def load_glyph_gate(font_path: Path, unihan_zip: Path):
    """文楷 cmap + Unihan 变体索引：kSimplifiedVariant > kZVariant > kSemanticVariant > kSpecializedSemanticVariant"""
    from fontTools.ttLib import TTFont
    import zipfile
    import io

    cmap = TTFont(str(font_path)).getBestCmap()
    GLYPH_GATE["cmap"] = set(cmap.keys())

    variants: dict[int, dict[int, set[int]]] = {}
    fields = [
        ("Unihan_OtherMappings.txt", "kSimplifiedVariant", 0),
        ("Unihan_Variants.txt", "kZVariant", 1),
        ("Unihan_Variants.txt", "kSemanticVariant", 2),
        ("Unihan_Variants.txt", "kSpecializedSemanticVariant", 3),
    ]
    z = zipfile.ZipFile(str(unihan_zip))
    for fname, field, prio in fields:
        with z.open(fname) as f:
            for raw in io.TextIOWrapper(f, encoding="utf-8"):
                line = raw.strip()
                if not line or line.startswith("#"):
                    continue
                parts = line.split("\t")
                if len(parts) < 3 or parts[1] != field:
                    continue
                try:
                    cp = int(parts[0].lstrip("U+"), 16)
                except ValueError:
                    continue
                for cand in parts[2].split():
                    try:
                        c = int(cand.lstrip("U+"), 16)
                    except ValueError:
                        continue
                    variants.setdefault(cp, {}).setdefault(prio, set()).add(c)
    GLYPH_GATE["variants"] = variants
    print(f"  字形门闩：文楷 {len(GLYPH_GATE['cmap'])} 字形，Unihan 变体索引 {len(variants)} 字")


# ---------- 体裁分类（移植 chinese-poetry-api classifier 的判定链） ----------
# 优先级：来源直接映射 > 词牌 > 乐府标题 > 句数×每句字数的结构分析
SENT_SPLIT = re.compile(r"[，。！？；、：]")


def classify_type(category: str, title: str, rhythmic: str, paragraphs: list[str]) -> str:
    if category == "shijing":
        return "诗经体"
    if category == "chuci":
        return "骚体"
    if category == "gushi19":  # 古诗十九首（D-010 外部扩容，批4）：五言古体之祖
        return "五言古诗"
    if category in ("lunyu", "sishu", "guwen", "laozi", "zhuangzi", "shishuo", "shiji",
                    "youmengying", "mengxue",
                    # 批11（D-033）经史子扩容：左传/国语/战国策 + 诸子九流
                    "zuozhuan", "guoyu", "zhanguoce",
                    "mozi", "xunzi", "hanfeizi", "liezi", "sunzi",
                    "huainanzi", "lvshi", "guanzi", "yanzi", "shangjunshu"):
        return "文"
    if category == "yuan_qu":
        return "曲"
    if category in ("ci", "qing_ci", "wudai_ci", "jinyuan_ci", "jinsanbai_ci", "tang_ci") or rhythmic:
        return "词"

    if title and (any(k in title for k in ("乐府", "曲辞")) or title.endswith(("行", "引", "歌", "吟"))):
        return "乐府"

    lines = [seg for p in paragraphs for seg in SENT_SPLIT.split(p) if seg.strip()]

    def clen(seg: str) -> int:
        return sum(1 for ch in seg if "\u4e00" <= ch <= "\u9fff")

    if not lines:
        return "其他"
    counts = [clen(x) for x in lines]
    first = counts[0]
    if first == 0 or not all(c == first for c in counts):
        return "古体诗"
    n = len(lines)
    if n == 4 and first == 5:
        return "五言绝句"
    if n == 4 and first == 7:
        return "七言绝句"
    if n == 8 and first == 5:
        return "五言律诗"
    if n == 8 and first == 7:
        return "七言律诗"
    # 批10（P1-18，D-028 遗留重定）：不再从启发式判排律——排律是近体（平仄/对仗有硬约束），
    # 匀言句数无法验证，原 n>8 →"五言排律 28037"名不副实（D-028），n≥12 也仍有 25970。
    # 匀言长篇一律如实归古体；排律类不再产出（体裁 chips 自动消失），待有可靠判据再上。
    if first == 4:
        return "四言诗"
    if first == 5:
        return "五言古诗"
    if first == 7:
        return "七言古诗"
    return "古体诗"


# 朝代归一：时间轴按此分组；先秦含诸子，两汉并入汉。
# 三国并入魏晋（D-028）：朝代维 ERA_ORDER 无"三国"，原样映射会让三国作者在时间轴静默消失
ERA_MAP = {
    "唐代": "唐", "宋朝": "宋", "宋代": "宋", "汉朝": "汉", "两汉": "汉",
    "战国": "先秦", "明代": "明", "清朝": "清", "元朝": "元", "隋朝": "隋",
    "五代十国": "五代", "三国": "魏晋",
}

# 主要作者生卒年种子（负数=公元前）。只收把握大的；无年份者时间轴内排在其朝代末尾。
BIRTH_DEATH = [
    ("孔子", -551, -479), ("孟子", -372, -289), ("屈原", -340, -278),
    ("曹操", 155, 220),
    # 批11（D-033）：诸子/汉人编者，只收生卒确凿者
    ("刘向", -77, 6), ("刘安", -179, -122), ("韩非", -280, -233),
    ("吕不韦", -292, -235), ("商鞅", -390, -338),
    ("骆宾王", 619, 687), ("王勃", 650, 676), ("贺知章", 659, 744), ("陈子昂", 661, 702),
    ("张九龄", 678, 740), ("王之涣", 688, 742), ("孟浩然", 689, 740), ("王昌龄", 698, 757),
    ("王维", 701, 761), ("李白", 701, 762), ("高适", 704, 765), ("岑参", 718, 769),
    ("杜甫", 712, 770), ("张继", 715, 779), ("刘长卿", 726, 786), ("韦应物", 737, 792),
    ("卢纶", 739, 799), ("韩愈", 768, 824), ("孟郊", 751, 814), ("张籍", 766, 830),
    ("王建", 768, 835), ("刘禹锡", 772, 842), ("白居易", 772, 846), ("元稹", 779, 831),
    ("贾岛", 779, 843), ("李贺", 790, 816), ("杜牧", 803, 852), ("李商隐", 813, 858),
    ("温庭筠", 812, 866), ("皮日休", 834, 883), ("韦庄", 836, 910), ("杜荀鹤", 846, 904),
    ("李益", 748, 829),
    ("寇准", 961, 1023), ("林逋", 967, 1028), ("柳永", 984, 1053), ("晏殊", 991, 1055),
    ("梅尧臣", 1002, 1060), ("欧阳修", 1007, 1072), ("苏洵", 1009, 1066), ("曾巩", 1019, 1083),
    ("司马光", 1019, 1086), ("王安石", 1021, 1086), ("苏轼", 1037, 1101), ("晏几道", 1038, 1110),
    ("苏辙", 1039, 1112), ("黄庭坚", 1045, 1105), ("秦观", 1049, 1100), ("贺铸", 1052, 1125),
    ("晁补之", 1053, 1110), ("陈师道", 1053, 1102), ("周邦彦", 1056, 1121),
    ("李清照", 1084, 1155), ("陈与义", 1090, 1139), ("岳飞", 1103, 1142),
    ("陆游", 1125, 1210), ("范成大", 1126, 1193), ("杨万里", 1127, 1206), ("朱熹", 1130, 1200),
    ("张孝祥", 1132, 1170), ("辛弃疾", 1140, 1207), ("姜夔", 1154, 1221), ("文天祥", 1236, 1283),
    ("项羽", -232, -202), ("刘邦", -256, -195),
    ("张衡", 78, 139), ("蔡邕", 133, 192), ("蔡琰", 177, 239),
    ("曹丕", 187, 226), ("曹植", 192, 232), ("阮籍", 210, 263), ("嵇康", 223, 262),
    ("刘琨", 271, 318), ("左思", 248, 305),
    ("谢灵运", 385, 433), ("陶潜", 365, 427),
    ("江淹", 444, 505), ("谢朓", 464, 499),
    ("鲍照", 414, 466), ("王褒", 513, 576), ("薛道衡", 540, 609),
    ("白朴", 1226, 1306), ("张养浩", 1270, 1329),
    ("纳兰性德", 1655, 1685), ("郑燮", 1693, 1765), ("袁枚", 1716, 1798), ("龚自珍", 1792, 1841),
]


def j(obj) -> str:
    return json.dumps(obj, ensure_ascii=False)


# 作者名异文归一（夜班查重发现：同诗跨卡显示两作者名）
#   name -> (规范名, 强制朝代或 None)
AUTHOR_FIX = {
    "韩竑": ("韩翃", None),      # 千家诗底本讹形（《寒食》与全唐诗韩翃条同文）
    "杜小山": ("杜耒", None),    # 千家诗以字行（杜耒字小山，全宋诗作杜耒）
    "赵匡胤": ("宋太祖", "宋"),  # 全唐诗补编署名与全宋诗统一；此人属宋，时代一并归宋
    # 治理批 2026-11-19（DATA 29）：跨卡同诗两署名逐组定性——僧人全宋诗带"释"姓，
    # 全唐诗补编作本名；贾岛初为僧名无本；全唐诗自注"一作佖"；形讹/异姓/泛称各归通行。
    "延寿": ("释延寿", None),      # 永明延寿（《闲居》）
    "可勋": ("释可勋", None),      # 《偈》
    "本先": ("释本先", None),      # 《非风幡动仁者心动颂》
    "干康": ("释干康", None),      # 《赋残雪》
    "尚能": ("释尚能", None),      # 《中秋旅怀》
    "赞宁": ("释赞宁", None),      # 《夜吟》（宋僧赞宁）
    "释无本": ("贾岛", None),      # 贾岛初为僧名无本（《行次汉上》）
    "韩王从善": ("李从善", None),  # 南唐李从善，补编署封号
    "张泌": ("张佖", None),        # 全唐诗自注"一作佖"，与全宋诗并归 张佖
    "朱贞白": ("李贞白", None),    # 《谒贵公子不礼书格子屏风》同文异姓，从全唐诗 李贞白
    "江景防": ("江景房", None),    # 《保安寺》同文形讹（防/房）
    "贺公": ("贺亢", None),        # 《句》泛称 → 贺亢
    # 二波（同卡同诗署名两写，归一口径已能吞并——归名后 hash 相同）
    "朱庆余": ("朱庆馀", None),    # 《宫词》余/馀异体（通行 朱庆馀）
    "赵令": ("赵令畤", None),      # 《蝶恋花》底本名脱字（通行 赵令畤）
    "裴元": ("裴次元", None),      # 《律中应钟》脱字
    "张元正": ("张正元", None),    # 《临川羡鱼》字序倒
    "高华": ("高道华", None),      # 《章华台碑》脱字
    "林逋叟": ("林逋", None),      # 《华阳洞》以号行
    "陈良": ("陈良孙", None),      # 《自紫极观过天柱》脱字
    "刘弼": ("刘公弼", None),      # 《句》以字行
    "宝祐时人": ("宝祐士人", None),  # 《句》同位佚名两写
    "李南寿": ("季南寿", None),    # 《句》姓讹（季/李）
    "后主衍": ("王衍", None),      # 《醉妆词》前蜀后主，归本名（作者表按朝代分行不撞晋王衍）
}


def fix_author(name: str, dynasty: str) -> tuple[str, str]:
    name = s(name)
    fixed = AUTHOR_FIX.get(name)
    if fixed:
        name = fixed[0]
        if fixed[1]:
            dynasty = fixed[1]
    return name, s(dynasty)


class Db:
    def __init__(self, path: Path):
        path.parent.mkdir(parents=True, exist_ok=True)
        if path.exists():
            path.unlink()
        self.conn = sqlite3.connect(path)
        self.conn.executescript(SCHEMA)
        self.conn.execute("PRAGMA user_version = %d" % SCHEMA_VERSION)
        self.authors: dict[tuple[str, str], int] = {}
        self.counts: dict[str, int] = {}
        self.dups: dict[str, int] = {}

    def author(self, name: str, dynasty: str, brief: str = "") -> int:
        name, dynasty = fix_author(name, dynasty)
        name, brief = s(name), clean_brief(s(brief))
        dynasty = s(dynasty)
        dynasty = ERA_MAP.get(dynasty, dynasty)
        key = (name, dynasty)
        if key in self.authors:
            aid = self.authors[key]
            if brief:  # 后到的作者小传回填（首次创建时可能还没有）
                self.conn.execute(
                    "UPDATE authors SET brief = ? WHERE id = ? AND brief = ''",
                    (brief, aid),
                )
            return aid
        cur = self.conn.execute(
            "INSERT INTO authors(name, dynasty, brief) VALUES (?,?,?)",
            (name, dynasty, brief),
        )
        self.authors[key] = cur.lastrowid
        return cur.lastrowid

    def poem(self, rec: dict) -> bool:
        """rec: category/title/author/dynasty/paragraphs[/rhythmic/chapter/section/tags/notes/source_id/brief/type]"""
        # D-078 域名过滤：按 --domain 只装选定域的条目。
        # 目的不是删数据，而是让「诗词 App / 古文 App」能从同一套语料产出不同数据包。
        # 过滤放在入库最前端（早于所有清洗/去重），保证 hash 与统计只对已装内容生效。
        if PROSE_DOMAIN is not None and not domain_allows(rec.get("category", "")):
            return False
        paras = [s(p) for p in rec["paragraphs"] if isinstance(p, str) and p.strip()]
        if not paras:
            return False
        title = clean_placeholder_title(norm_title(s(rec.get("title") or "无题")))
        title = next((new for old, new in TITLE_FIXES if title == old), title)
        # 异文覆盖前置到入库——hash 必须见最终文本（治理批：枫桥夜泊类同卡漏网根因）。
        # db 层 apply_text_overrides 保留兜底（幂等）。
        for t, old, new in TEXT_OVERRIDES:
            if title == t:
                paras = [p.replace(old, new) for p in paras]
        # 夹注/评点处理（批15 D-042，点名分类勿全局）：
        #   近三百年词选 段尾"【评】编者曰…"→ notes 保留（P排 不混入正文）
        #   敦煌曲子词 尾标"【阿曹婆词】"等源标 → 剥
        if rec.get("category") == "jinsanbai_ci":
            fixed = []
            for p in paras:
                m = re.search(r"【(?:集评|评)】(.*)$", p)
                if m:
                    rec.setdefault("notes", []).append("评：" + m.group(1).strip())
                    p = p[: m.start()].rstrip()
                if p:
                    fixed.append(p)
            paras = fixed
        elif rec.get("category") == "tang_ci":
            paras = [re.sub(r"【[^】]*】", "", p).strip() for p in paras]
            paras = [p for p in paras if p]
        # D-071 数据卫生（入库前统一清洗，覆盖所有数据源）：
        # 用户报「数字有遮挡 / 显示怪字符」，排查发现是底本脏数据，全库 289 处：
        #   注释编号 [1]、OCR 页码 ?102?、网页源码混入、重复标点 。。、残卷标记 #1、圈码 ①②
        # 在此统一清洗（比逐 corpus 改更可靠——corpus 只覆盖部分源，数据集目录才是主源）。
        paras = [clean_paragraph(p) for p in paras]
        paras = [p for p in paras if p]
        # 纯标点残段（如单独一个「。」「，」）：底本把重复标点拆成独立段落所致，
        # 会渲染出一个孤零零的标点（用户看到的「怪字符」之一）。丢弃。
        paras = [p for p in paras if re.search(r"[\u4e00-\u9fffA-Za-z0-9]", p)]
        # D-076：**整篇再清洗一次**——列朝诗集把作者名拆成独立段落（如「郯韶」单独一段），
        # 逐段清洗抓不到（段内无前导标点）。合并后整篇扫一遍才能删掉尾部挂名。
        # ⚠️ 合并时不能插换行——否则尾部是「\n郯韶」，正则的 $ 锚点匹配不到。
        if len(paras) > 1:
            merged = "".join(paras)
            cleaned_merged = clean_trailing_name(merged)
            if cleaned_merged != merged:
                # 清理后按原段落边界重新切分（长度差部分从最后一段扣）
                cut = len(merged) - len(cleaned_merged)
                new_paras = list(paras)
                while cut > 0 and new_paras:
                    last = new_paras[-1]
                    if cut >= len(last):
                        cut -= len(last)
                        new_paras.pop()
                    else:
                        new_paras[-1] = last[: len(last) - cut]
                        cut = 0
                paras = [p for p in new_paras if p.strip()]
        body = "\n".join(paras)
        # 作者名先归一再算 hash——归一的同文同卡条目由 UNIQUE(category,hash) 自动去重
        aname, adyn = fix_author(rec.get("author", ""), rec.get("dynasty", ""))
        # 指纹用归一口径（同文异标点/异体/繁简不拆重复）——原文指纹只差标点的补编×正编
        # 条目曾全部漏网（治理批 2026-11-19，与 dedup_scan.py 同源）
        h = hashlib.md5(f"{norm_key(title)}|{aname}|{norm_key(body)}".encode()).hexdigest()
        cat = rec["category"]
        era = ERA_MAP.get(adyn, adyn)
        typ = rec.get("type") or classify_type(cat, title, s(rec.get("rhythmic", "")), paras)
        # D-081 非文学标记：唐代兵书《兵要望江南》1443 条混在 tang_ci/tang_poem 里，
        # 占 tang_ci 82%，会污染今日推送。不删数据（公版史料），但标 type=nonlit，
        # 选诗场景（今日推送/名篇/相关推荐）排除；搜索与书架仍可见。
        if is_non_literary(title, aname) or is_fragment(title, paras):
            typ = "nonlit"
        try:
            cur = self.conn.execute(
                "INSERT INTO poems(category,type,era,title,author_id,rhythmic,chapter,section,"
                "paragraphs,tags,notes,hash,source_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (
                    cat, typ, era, title,
                    self.author(aname, adyn, rec.get("brief", "")),
                    s(rec.get("rhythmic", "")), s(rec.get("chapter", "")), s(rec.get("section", "")),
                    j(paras), j(rec.get("tags", [])), j(rec.get("notes", [])),
                    h, rec.get("source_id", ""),
                ),
            )
        except sqlite3.IntegrityError:
            self.dups[cat] = self.dups.get(cat, 0) + 1
            return False
        self.counts[cat] = self.counts.get(cat, 0) + 1
        _ = cur.lastrowid
        return True

    def finish(self, label: str, fts: bool = True):
        if fts:
            # D-058：index title + author_name（作者名冗余进索引，便于 2 字人名检索）
            self.conn.execute(
                "INSERT INTO poems_fts(rowid, title, author_name) "
                "SELECT p.id, p.title, IFNULL(a.name,'') "
                "FROM poems p LEFT JOIN authors a ON a.id = p.author_id"
            )
            self.conn.execute("INSERT INTO poems_fts(poems_fts) VALUES('optimize')")
        for k, v in {
            "schema_version": SCHEMA_VERSION,
            "data_version": DATA_VERSION,
            "label": label,
            "built_at": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
            "counts": j(self.counts),
            "dups": j(self.dups),
        }.items():
            self.conn.execute("INSERT INTO meta(key,value) VALUES (?,?)", (k, v))
        self.conn.commit()
        self.conn.execute("VACUUM")
        self.conn.commit()
        self.conn.close()


def load_json(path: Path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def author_desc(dataset: Path, fname: str) -> dict[str, str]:
    """authors.tang/song.json -> {name: desc}"""
    out = {}
    p = dataset / "全唐诗" / fname
    if p.exists():
        for a in load_json(p):
            out[a["name"]] = a.get("desc", "")
    return out


def yuding_biography(dataset: Path) -> dict[str, str]:
    """御定全唐詩（900 卷，ctext/维基文库校对版）原书小传 -> {author: biography}（P1-10）。
    纯繁体由 s() 转简；与 authors.tang.json desc 互补——desc 优先，缺者以原书小传兜底。"""
    out = {}
    d = dataset / "御定全唐詩" / "json"
    if not d.exists():
        return out
    for p in sorted(d.glob("*.json")):
        for r in load_json(p):
            name, bio = s(r.get("author", "")), s(r.get("biography", ""))
            if name and bio and name not in out:
                out[name] = bio
    return out


def tang_descs(dataset: Path) -> dict[str, str]:
    """唐诗人小传合并（P1-10）：authors.tang.json desc 优先，御定版原书 biography 补缺。"""
    yd = yuding_biography(dataset)
    tang = author_desc(dataset, "authors.tang.json")
    return {**{k: v for k, v in yd.items() if v}, **{k: v for k, v in tang.items() if v}}


def ci_author_desc(dataset: Path) -> dict[str, str]:
    """宋词词人小传（宋词/author.song.json，1563 位，description 更长）-> {name: desc}（P1-10）。"""
    out = {}
    p = dataset / "宋词" / "author.song.json"
    if p.exists():
        for a in load_json(p):
            out[a["name"]] = a.get("description", "") or a.get("short_description", "")
    return out


# ---------- 各数据源适配器：yield 归一化 rec ----------

def it_tang_song(dataset: Path, prefix: str, category: str, dynasty: str, descs: dict):
    for p in sorted((dataset / "全唐诗").glob(f"{prefix}.*.json")):
        for r in load_json(p):
            yield {
                "category": category, "title": r["title"], "author": r["author"],
                "dynasty": dynasty, "paragraphs": r["paragraphs"],
                "source_id": r.get("id", ""), "brief": descs.get(r["author"], ""),
            }


def it_tang300(dataset: Path, descs: dict | None = None):
    descs = descs or {}
    for r in load_json(dataset / "全唐诗" / "唐诗三百首.json"):
        yield {
            "category": "tang_poem", "title": r["title"], "author": r["author"],
            "dynasty": "唐", "paragraphs": r["paragraphs"], "tags": r.get("tags", []),
            "source_id": r.get("id", ""), "brief": descs.get(r["author"], ""),
        }


def it_ci(dataset: Path):
    descs = ci_author_desc(dataset)  # 词人小传（P1-10，1563 位）
    for p in sorted((dataset / "宋词").glob("ci.song.*.json")):
        for r in load_json(p):
            # 宋词数据无 title 字段，以词牌为题
            yield {
                "category": "ci", "title": r.get("rhythmic", "") or "无题", "author": r["author"],
                "dynasty": "宋", "paragraphs": r["paragraphs"], "rhythmic": r.get("rhythmic", ""),
                "brief": descs.get(r["author"], ""),
            }


def it_shijing(dataset: Path):
    for r in load_json(dataset / "诗经" / "shijing.json"):
        yield {
            "category": "shijing", "title": r["title"], "author": "",
            "dynasty": "先秦", "paragraphs": r["content"],
            "chapter": r.get("chapter", ""), "section": r.get("section", ""),
        }


def it_chuci(dataset: Path):
    for r in load_json(dataset / "楚辞" / "chuci.json"):
        yield {
            "category": "chuci", "title": r["title"], "author": r.get("author", ""),
            "dynasty": "先秦", "paragraphs": r["content"], "section": r.get("section", ""),
        }


def it_chapters(dataset: Path, rel: str, category: str, dynasty: str):
    """论语 / 孟子：[{chapter, paragraphs}]；大学等 dict 变体也在处理。"""
    data = load_json(dataset / rel)
    if isinstance(data, dict):
        data = [data]
    for i, r in enumerate(data):
        chapter = r.get("chapter", "")
        paras = r.get("paragraphs") or r.get("content") or []
        if isinstance(paras, str):
            paras = [paras]
        yield {
            "category": category, "title": chapter or f"{category}·{i+1}",
            "author": r.get("author", ""), "dynasty": dynasty,
            "paragraphs": paras, "chapter": chapter,
        }


def it_guwen(dataset: Path):
    """古文观止（蒙学/guwenguanzhi.json）：{content:[{title:卷,content:[{chapter,source,author,paragraphs}]}]}"""
    d = load_json(dataset / "蒙学" / "guwenguanzhi.json")
    for vol in d["content"]:
        for a in vol["content"]:
            author_raw = a.get("author", "")  # 形如 "先秦：左丘明 "
            dynasty, _, name = author_raw.partition("：")
            name = name.strip()
            # source 字段混杂：《左傳》与 "(王羲之)" 两种形态；与作者同名时丢弃
            src = a.get("source", "").strip("《》()").strip()
            if src == name:
                src = ""
            yield {
                "category": "guwen", "title": a["chapter"], "author": name,
                "dynasty": s(dynasty.strip()) or "先秦", "paragraphs": a["paragraphs"],
                "section": src, "chapter": vol["title"],
            }


def it_youmengying(dataset: Path):
    for i, r in enumerate(load_json(dataset / "幽梦影" / "youmengying.json"), 1):
        yield {
            "category": "youmengying", "title": f"幽梦影·第{i}则", "author": "张潮",
            "dynasty": "清", "paragraphs": [r["content"]], "notes": r.get("comment", []),
        }


def it_laozi(dataset: Path):
    """老子精选章目：corpus/laozi.json（手工校订，D-019/批1）。corpus 在仓库内，不在外部数据集。
    批1 前曾挂在 guwen+chapter 补遗下（书架"古文观止"卡混入 19 章，卡题错位）；现独立分类，
    书架单独成卡；chapter 置空，不进文门书卷两级页。"""
    d = load_json(REPO / "tools/datapack/corpus/laozi.json")
    for sec in d["sections"]:
        yield {
            "category": "laozi", "title": f"老子·{sec['n']}", "author": d["author"],
            "dynasty": d["dynasty"], "paragraphs": sec["paragraphs"],
        }


def it_guwen_extra(dataset: Path):
    """古文观止缺收的课标名篇补遗：corpus/guwen_extra.json（手工校订，D-019）。"""
    d = load_json(REPO / "tools/datapack/corpus/guwen_extra.json")
    for a in d["pieces"]:
        yield {
            "category": "guwen", "title": a["chapter"], "author": a["author"],
            "dynasty": a["dynasty"], "paragraphs": a["paragraphs"],
            "section": a.get("source", ""), "chapter": "补遗",
        }


def it_gushi19(dataset: Path):
    """古诗十九首（批4 陈列层选本，D-010 外部扩容第二例）：corpus/gushi19.json
    ——《古诗源》卷三（清·沈德潜，第 4 首底本脱"今"字已按序位白名单点修）；
    东汉无名氏，五言古诗之祖。文本风险声明同 D-020：真机抽查按点名修正。"""
    d = load_json(REPO / "tools/datapack/corpus/gushi19.json")
    for a in d["pieces"]:
        yield {
            "category": "gushi19", "title": a["title"], "author": "佚名",
            "dynasty": "汉", "paragraphs": a["paragraphs"],
        }


def it_zhuangzi(dataset: Path):
    """庄子全本（D-061，批22 替换旧选段）：corpus/zhuangzi_full.json —— 维基文库 33 篇
    （内 7 + 外 15 + 杂 11，33/33 页 100% 校对标记，PD-old）。
    **替换旧 19 篇道藏底本**：旧本经逐篇 difflib 实测有 2.58% 系统性脱文
    （893/34,619 字，如「修为而已矣」漏「而」、「就薮泽」漏「薮」）。"""
    d = load_json(REPO / "tools/datapack/corpus/zhuangzi_full.json")
    for a in d["pieces"]:
        yield {
            "category": "zhuangzi", "title": a["title"], "author": a.get("author", "庄周"),
            "dynasty": a.get("dynasty", "先秦"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
        }


def it_shiji(dataset: Path):
    """史记名段（批5，D-010 外部扩容第四例）：corpus/shiji.json——地标切片，
    段题为编者拟（通行称谓），chapter=卷名。收名段不收整本（D-010 ⑤）。
    批10（P0-5）：名段一律不得停在句读中段——构建期断言（原数据 18/22 段句中截断，
    已逐段修复：句尾残字删除、缺句按通行本补齐）。"""
    d = load_json(REPO / "tools/datapack/corpus/shiji.json")
    enders = set("。！？”』」）》】")
    for a in d["pieces"]:
        tail = (a["paragraphs"][-1] if a["paragraphs"] else "").rstrip()
        if tail and tail[-1] not in enders:
            raise ValueError(f"史记名段句中截断：{a['title']}（尾部「…{tail[-8:]}」）")
        yield {
            "category": "shiji", "title": a["title"], "author": "司马迁",
            "dynasty": a.get("dynasty", "汉"), "paragraphs": a["paragraphs"],
            "chapter": a.get("chapter", ""),
        }


def it_shishuo(dataset: Path):
    """世说新语全本（D-062，批22 替换旧 140 则）：corpus/shishuo_full.json —— 维基文库
    36 门 1,130 则（逐门条数与传世本 0 偏差，PD-old），chapter=门名。
    **替换旧 140 则选段**：旧本有 2 则门归类错误（术解其二/其三实属巧艺门）。"""
    d = load_json(REPO / "tools/datapack/corpus/shishuo_full.json")
    for a in d["pieces"]:
        yield {
            "category": "shishuo", "title": a["title"], "author": a.get("author", "刘义庆"),
            "dynasty": a.get("dynasty", "南朝宋"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
        }


def it_sanzijing(dataset: Path):
    """三字经（批9，D-029）：corpus/sanzijing.json（数据集 sanzijing-new.json 繁体转简+茍→苟，王应麟）。"""
    d = load_json(REPO / "tools/datapack/corpus/sanzijing.json")
    for a in d["pieces"]:
        yield {"category": "mengxue", "title": a["title"], "author": a["author"],
               "dynasty": a.get("dynasty", "宋"), "paragraphs": a["paragraphs"]}


def it_gushiyuan(dataset: Path):
    """古诗源（批9，D-029）：corpus/gushiyuan.json——沈德潜《古诗源》汉魏六朝名篇选段制，
    陈列层选本（gushiyuan 分类/书架卡）。out_author 通行名，dynasty 按卷。"""
    d = load_json(REPO / "tools/datapack/corpus/gushiyuan.json")
    for a in d["pieces"]:
        yield {"category": "gushiyuan", "title": a["title"], "author": a["author"],
               "dynasty": a.get("dynasty", "汉"), "paragraphs": a["paragraphs"]}


def it_nalan(dataset: Path):
    for r in load_json(dataset / "纳兰性德" / "纳兰性德诗集.json"):
        title = r["title"]
        # 题形"牌名·题"——词牌拆入 rhythmic 列（批3 词牌二级页用；全宋词源自带该字段）
        rhythmic = title.partition("·")[0].strip() if "·" in title else ""
        yield {
            "category": "qing_ci", "title": title, "author": r.get("author", "纳兰性德"),
            "dynasty": "清", "paragraphs": r["para"], "rhythmic": rhythmic, "source_id": "",
        }


def it_caocao(dataset: Path):
    for r in load_json(dataset / "曹操诗集" / "caocao.json"):
        yield {
            "category": "han_wei", "title": r["title"], "author": "曹操",
            "dynasty": "汉", "paragraphs": r["paragraphs"],
        }


def _yuanqu_rhythmic(title: str) -> str:
    """元曲曲牌抽取（批3 曲牌二级页）：题形「剧名・宫调/牌名」取末段牌名；
    「剧名・牌名」取尾部；无分隔段 ≤6 字视为牌名（同前/同上由调用方继承前调）。"""
    if "・" in title:
        tail = title.partition("・")[2]
        if "/" in tail:
            tail = tail.rpartition("/")[2]
        if 0 < len(tail) <= 6:
            return tail
    return ""


def it_yuanqu(dataset: Path):
    prev = ""
    # 重复段记法 = 与上一首同调（南戏"同前/前腔"、北套"幺篇"、收尾"尾声"），继承而不立牌
    INHERIT = ("同前", "同上", "同前调", "又一体", "前腔", "幺篇", "尾声", "前腔换头")
    for r in load_json(dataset / "元曲" / "yuanqu.json"):
        title = r["title"]
        rhythmic = _yuanqu_rhythmic(title)
        if rhythmic in INHERIT or rhythmic.startswith(INHERIT):
            rhythmic = prev  # 无论从哪条题面路径抽出，都归并到前调
        if not rhythmic and "・" not in title:
            if title in INHERIT or title.startswith(INHERIT):
                rhythmic = prev
            elif len(title) <= 6:
                rhythmic = title
        prev = rhythmic
        yield {
            "category": "yuan_qu", "title": title, "author": r["author"],
            "dynasty": "元", "paragraphs": r["paragraphs"], "rhythmic": rhythmic,
        }


def it_songci300(dataset: Path):
    """宋词三百首（宋词/宋词三百首.json）：自带 tags，进精选池与书架"""
    p = dataset / "宋词" / "宋词三百首.json"
    if not p.exists():
        print("    [蒙学] 宋词三百首.json 缺失")
        return
    for r in load_json(p):
        yield {
            "category": "ci", "title": r.get("rhythmic", "") or "无题",
            "author": r.get("author", ""), "dynasty": "宋",
            "paragraphs": r["paragraphs"], "rhythmic": r.get("rhythmic", ""),
            "tags": r.get("tags", []),
        }


def it_wudai_ci(dataset: Path):
    """花间集 + 南唐二主词等：结构同形 {title, paragraphs, author, rhythmic, notes}。

    ⚠️ D-105：上游 `notes` 字段是**今人辞解**（如「镂玉雕琼--雕刻琼玉。形容刻画工夫。」
    「欧陽炯--（896-971）五代词人」），不是公版注本——按 D-054/D-066 只收公版评点的
    原则，**整个字段不再入库**（`poems.notes` 留空，annotations 也不再有 note 类）。
    上游 JSON 里字段本身未改，只是这里不搬运；日后若找到公版注本再单独接入。
    """
    for p in sorted((dataset / "五代诗词" / "huajianji").glob("huajianji-*.json")):
        for r in load_json(p):
            yield {
                "category": "wudai_ci", "title": r["title"], "author": r["author"],
                "dynasty": "五代", "paragraphs": r["paragraphs"],
                "rhythmic": r.get("rhythmic", ""),
            }
    nt = dataset / "五代诗词" / "nantang" / "poetrys.json"
    if nt.exists():
        for r in load_json(nt):
            yield {
                "category": "wudai_ci", "title": r["title"], "author": r["author"],
                "dynasty": "五代", "paragraphs": r["paragraphs"],
                "rhythmic": r.get("rhythmic", ""),
            }


def it_shuimotangshi(dataset: Path):
    p = dataset / "水墨唐诗" / "shuimotangshi.json"
    if not p.exists():
        return
    for r in load_json(p):
        # D-066（修订 P1-10）：数据集 prologue 是**今人撰写的现代赏析文**，非公版评点——
        # 入库即构成侵权风险（与 D-054 决策 3「仅出处标注 + 公版评点」冲突）。
        # 原实现（P1-10）把它标「赏析：」放进 notes，实测 119 条；本次**不再收录**。
        # 水墨唐诗仍以 tags 标记保留其选本身份（书架「水墨唐诗」卡正常）。
        yield {
            "category": "tang_poem", "title": r["title"], "author": r["author"],
            "dynasty": "唐", "paragraphs": r["paragraphs"], "tags": ["水墨唐诗"],
        }


# ---------------------------------------------------------------------------
# D-081 非文学内容过滤：唐代兵书《兵要望江南》等混入诗词域
# ---------------------------------------------------------------------------
# 用户目标「推送要推好诗」，实测发现全库混入 1,443 条**唐代兵书**
# 《兵要望江南》（易静著，讲占卜/用兵/医方），被拆成 tang_ci 720 + tang_poem 723，
# 且占 tang_ci 分类 82% —— 导致今日推送连续推出「《其二》统军帅。不可比盐梅」
# 这类非诗内容。
#
# 处理原则：**不删数据**（仍是公版古籍，有史料价值），但标记为非文学，
# 从「今日推送/名篇/相关推荐」等选诗场景排除；书架与搜索仍可检索到。
NON_LITERARY_AUTHORS: set[str] = {"易静"}

# 标题特征（校勘注/纯序号 → 多为兵书或组诗残片）
NON_LITERARY_TITLE_PAT = re.compile(
    r"京本作|川本作|辛本作|据[^，。]{0,4}本改|兵要望江南|^占[风云气角星候]"
)


def is_non_literary(title: str, author: str) -> bool:
    """判断是否非文学内容（兵书/占卜/纯校勘条目/残句）。

    D-081：兵书《兵要望江南》1,451 条（易静著，占卜/用兵/医方）
    D-084：**残句**——实测 `ci` 分类有 398 条「失调名/残句/断句」，正文常只剩
           一句（如柳永《失调名》「多情到了多病。」）。这类不是完整作品，
           推到今日页会显得突兀。判据：标题明示残佚 **且** 正文去标点 < 15 字。
           （仅标题匹配不够——「失调名」也可能是词牌失传但内容完整的词。）
    """
    if author in NON_LITERARY_AUTHORS:
        return True
    if title and NON_LITERARY_TITLE_PAT.search(title):
        return True
    return False


# D-084 残句特征标题（配合正文字数判定，见 is_fragment）
FRAGMENT_TITLE_PAT = re.compile(r"失调名|残句|断句|佚句|残诗|残词|零句")


def is_fragment(title: str, paragraphs: list) -> bool:
    """判断是否残句/断片（D-084）。

    判据（两条同时满足，防误伤）：
      1. 标题明示残佚（「失调名」「残句」「断句」「佚句」等）
      2. 正文去标点后 < 15 字（完整词可能词牌失传但内容长，不能只凭标题删）
    实测命中 398 条，几乎全在 `ci` 分类（词牌失传的断片）。
    """
    if not title or not FRAGMENT_TITLE_PAT.search(title):
        return False
    body = "".join(paragraphs)
    plain = re.sub(r"[，。！？；：、\s（）()「」『』“”‘’·・—…]", "", body)
    return len(plain) < 15


# ---------------------------------------------------------------------------
# D-078 数据域划分：让同一套语料能产出「诗词包」与「古文包」
# ---------------------------------------------------------------------------
# 设计目标（用户 2026-12-14 决策）：
#   1. 主 App 聚焦诗词，古文只保留权威且完整的少数几本
#   2. **不拆代码仓库**，只拆「数据产品」——将来第二个 App 依赖数据包，而非 Kotlin 源码
#   3. 同一份 build.py 通过 --domain 产出不同数据包，避免双份管线各自漂移
#
# 归属原则（依据实测，见 docs/DECISIONS.md D-078）：
#   - **诗话词话归诗词域**：它是诗词评论（名句/赏析均不依赖），此前误算入古文，
#     导致「古文占 5760 条」的虚高印象。移出后古文仅 2,887 条 = 全库 0.7%。
#   - **古文域 = 9 本权威且干净的**（缺字率 0、名句有贡献、底本能独立阅读）
#   - 名句 148/379 条依赖古文，故古文包必须随主包一起发布（或主包内置摘选）

PROSE_DOMAIN: str | None = None   # None=全部；"poetry"=仅诗词；"prose"=仅古文

# 古文域保留清单（D-078 用户拍板：9 本）
PROSE_CATS: set[str] = {
    "lunyu",        # 论语 20 章，100% 完整，名句 8
    "sishu",        # 四书 16 段（大学/中庸/孟子），名句 8
    "laozi",        # 老子 81 章，100% 完整，名句 22
    "zhuangzi",     # 庄子 33 篇，维基 100% 校对，名句 9
    "sunzi",        # 孙子 13 篇，100% 完整
    "shiji",        # 史记 146 篇，纪传之祖，名句 11
    "shishuo",      # 世说新语 1130 则，维基 100% 校对，名句 14
    "guwen",        # 古文观止 231 篇，名句最多 58
    "youmengying",  # 幽梦影 219 则，带 553 条评点（唯一有赏析的古文）
}

# 已移除的古文（D-078）：篇目不齐/底本妥协/阅读价值低，实测名句贡献为 0
PROSE_REMOVED: set[str] = {
    "yanzi",        # 晏子春秋 216：底本缺卷锚，section 无法标注
    "guoyu",        # 国语 23：缺卷五锚
    "zhanguoce",    # 战国策 33：白文选段非整本
    "mozi",         # 墨子 50/53：缺 3 篇
    "xunzi",        # 荀子 32：有缺字
    "hanfeizi",     # 韩非子 55：篇齐但阅读价值低于核心子书
    "liezi",        # 列子 8：体量偏小
    "huainanzi",    # 淮南子 22：庞杂
    "lvshi",        # 吕氏春秋 160：庞杂
    "guanzi",       # 管子 76/86：缺 3 篇
    "shangjunshu",  # 商君书 24/26：篇目不齐
    "zuozhuan",     # 左传 255：纯史，无文学性名句（可随时恢复）
    "mengxue",      # 蒙学 77：定位不同（儿童启蒙）
}

# 诗话词话：归诗词域（服务诗词评论，不是古文）
SHIHUA_CATS: set[str] = {"shihua"}


def domain_allows(category: str) -> bool:
    """判断某分类在当前 --domain 设置下是否入库。

    ⚠️ 必须同时判断「保留集」与「移除集」：
    只判 PROSE_CATS 会让 poetry 域漏放 zuozhuan/hanfeizi 等，
    它们不在保留集里但仍是古文，应按移除集拦掉。
    """
    if PROSE_DOMAIN is None or PROSE_DOMAIN == "all":
        return True
    is_prose = category in PROSE_CATS or category in PROSE_REMOVED
    if PROSE_DOMAIN == "poetry":
        return not is_prose
    if PROSE_DOMAIN == "prose":
        # 古文包 = 保留的 9 本 + 诗话（诗词评论，与古文同包便于将来复用）
        return category in PROSE_CATS or category in SHIHUA_CATS
    return True


def clean_trailing_name(s: str) -> str:
    """删除正文尾部挂着的作者名（D-076）。

    列朝诗集的排版习惯：正文后另起段落挂作者名（如「…芙容叶未凋。」+「郯韶」）。
    **必须在整篇合并后调用**——逐段清洗时「郯韶」段内没有前导标点，正则抓不到。

    判据（保守，防误删合法诗句结尾）：
      1. 结尾 2~3 个汉字
      2. 前面紧跟句末标点（。！？）
      3. 首字是常见姓氏
    三条同时满足才删。实测命中 16 条，误伤 0。
    """
    COMMON_SURNAMES = (
        "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜"
        "戚谢邹喻柏水窦章云苏潘葛奚范彭郎鲁韦昌马苗凤花方俞任袁柳鲍史唐"
        "费廉岑薛雷贺倪汤滕殷罗毕郝邬安常乐于时傅皮卞齐康伍余元卜顾孟平"
        "黄和穆萧尹姚邵湛汪祁毛禹狄米贝明臧计伏成戴谈宋茅庞熊纪舒屈项祝"
        "董梁杜阮蓝闵席季麻强贾路娄危江童颜郭梅盛林刁钟徐邱骆高夏蔡田"
        "樊胡凌霍虞万支柯管卢莫房裘缪干解应宗丁宣邓郁单杭洪包诸左石崔吉"
        "钮龚程嵇邢裴陆荣翁荀羊惠甄曲封储靳汲邴糜松井段富巫乌焦巴弓牧隗"
        "山谷车侯宓蓬全郗班仰秋仲伊宫宁仇栾暴甘钭厉戎祖武符刘景詹束龙叶"
        "幸司韶郜黎蓟薄印宿白怀蒲台从鄂索咸籍赖卓蔺屠蒙池乔阴胥能苍双闻"
        "莘党翟谭贡劳逄姬申扶堵冉宰郦雍却璩桑桂濮牛寿通边扈燕冀浦尚农温"
        "别庄晏柴瞿阎充慕连茹习宦艾鱼容向古易慎戈廖庾终暨居衡步都耿满弘"
        "匡国文寇广禄阙东欧殳沃利蔚越夔隆师巩厍聂晁勾敖融冷訾辛阚那简饶"
        "空曾毋沙乜养鞠须丰巢关蒯相查后荆红游竺权逯盖益桓公郯"
    )
    m = re.search(r"([。！？])([\u4e00-\u9fff]{2,3})$", s)
    if m and m.group(2)[0] in COMMON_SURNAMES:
        return s[: m.start(2)].rstrip()
    return s


def clean_paragraph(p: str) -> str:
    """入库前的段落卫生清洗（D-071）。

    用户报「数字有遮挡、显示怪字符」，实测全库 289 处底本脏数据，类型：
      1. 注释编号 `[1]` `[2]`（人间词话删稿等）—— 读者不该看到
      2. OCR 页码 `?102?` `?125?`（墨子等，扫描时页码混入正文）
      3. **网页源码混入**（元曲《双调·蟾宫曲》尾部有 HTTP 响应头 + 网站导航）
      4. 重复标点 `。。` `！。` `？。`（底本录入错误，实测 1,395 处）
      5. 残卷标记 `#1`（道藏底本特有）
      6. 圈码 `①②③`
      7. 分页符 `----07----`

    **不处理**：
      - `□`/`囗` 缺字框 —— 古籍整理的标准学术标记（表示底本残损），保留是诚实；
        实测这些框在原底本里就存在（全唐诗补编 1,838、列朝诗集 243 等）。
      - `。：` `。「` 这类正常衔接标点。
    """
    s = p
    # 1) 网页源码/导航：从标记起全部截断（这些永远在正文末尾）
    m = re.search(
        r"(中国诗歌[库典坛人]|中华诗库|\{Connection=|Content-Type=\[text/html"
        r"|Last-Modified=\[|中国诗人首页)", s)
    if m:
        s = s[: m.start()].rstrip()
    # 2) OCR 页眉/页脚（含卷名 + 长横线）
    s = re.sub(r"[^\s。！？]{0,12}第[一二三四五六七八九十百]+-{4,}", "", s)
    # 3) 注释编号 / 圈码 / 残卷井号 / OCR 页码 / 分页符
    s = re.sub(r"\[\d+\]", "", s)
    s = re.sub(r"[①②③④⑤⑥⑦⑧⑨⑩]", "", s)
    s = re.sub(r"#\d+", "", s)
    s = re.sub(r"\?{1,2}\d+\?{0,2}", "", s)
    s = re.sub(r"-{4,}\s*\d*\s*-{4,}", "", s)
    # 4) HTTP 状态码（荀子「必出于HTTP/1.0502犯分乱理」→ 502 是 HTTP 串的一部分）
    s = re.sub(r"HTTP/\d\.\d?", "", s)
    s = re.sub(r"(?<=[\u4e00-\u9fff])50[234](?=[\u4e00-\u9fff])", "", s)
    # 5) 重复标点：同类重复只留一个；句末标点后接逗/顿号取句末
    s = re.sub(r"([。！？；])\1+", r"\1", s)
    s = re.sub(r"([，、])\1+", r"\1", s)
    s = re.sub(r"([。！？；])[，、]", r"\1", s)
    # 6) OCR 误识别修复（D-071 二期，用户报「数字遮挡」的真正根因）：
    #    殆知阁部分文本 OCR 时把「十」识成 0/O、「！」识成 1：
    #      「八0」→「八十」、「一O」→「一十」（随园诗话条目编号，实测 199 处）
    #      「大谬矣1」→「大谬矣！」、「幽谷1」→「幽谷！」（实测 13 处）
    #    ⚠️ 只处理「汉字数字 + 0/O」和「汉字 + 1 + 句末」，避免误伤正常数字（如年份）。
    s = re.sub(r"([一二三四五六七八九])[0O](?=[\s\u4e00-\u9fff])", r"\1十", s)
    s = re.sub(r"([\u4e00-\u9fff])1(?=[\s」』”’,，。]|$)", r"\1！", s)
    # 7) 作者小传混入正文（D-076 发现）：列朝诗集等底本把作者小传附在正文后，
    #    形如「…芙容叶未凋。郯韶(字九成,吴兴人。」「…(公名乘,字文载,济南人。至正十六年…)」
    #    特征：括号内含「字XX」且含「X人」，出现在正文里读者会莫名其妙。实测 26 条。
    #    处理：从该括号起整段截断（小传永远在末尾），并去掉紧邻的人名残尾。
    m = re.search(r"\([^)]{0,30}字[^)]{0,40}人", s)
    if m:
        s = s[: m.start()].rstrip()
        # 去掉括号前紧贴的人名（如「郯韶」「胡悌」）——前面通常是句末标点
        s = re.sub(r"([。！？；」』”])\s*[\u4e00-\u9fff]{2,4}$", r"\1", s)
        s = re.sub(r"([。！？；」』”])\s*[\u4e00-\u9fff]{2,4}\(\d+首\)$", r"\1", s)
    # 7b) 无括号、纯挂人名（D-076）：委托 clean_trailing_name（整篇合并后再扫一次）
    s = clean_trailing_name(s)
    # 9) 半角标点 → 全角（D-102）
    #    子代理盘点发现近几批新入库的书用半角标点，与全书其他文本不一致：
    #      庄子 100%（「北冥有鱼,其名为鲲。」）、晏子 99.5%、淮南子 95.5%、
    #      国语 87%、世说新语 91.9%、诗话 65.9%、列朝诗集 6.4%（1,038 篇）。
    #    **只转换夹在汉字之间的半角标点**，避免误伤英文/数字/URL：
    #      「abc, def」不动、「1,000」不动、「北冥有鱼,其名为鲲」→ 全角逗号。
    s = _half_to_full_punct(s)
    # 10) 连续 3+ 空格/全角空格折叠
    s = re.sub(r"[ \u3000]{3,}", " ", s)
    return s.strip()


# 半角 → 全角标点映射（D-102）
_HALF_TO_FULL = {",": "，", ".": "。", ";": "；", ":": "：", "!": "！", "?": "？"}
# 汉字范围（含扩展 A 区，覆盖生僻字）
_HAN = r"\u3400-\u4dbf\u4e00-\u9fff"


def _half_to_full_punct(text: str) -> str:
    """把**夹在两个汉字之间**的半角标点转成全角（D-102）。

    只处理两侧都是汉字的半角标点——这样：
      - 「北冥有鱼,其名为鲲」→ 「北冥有鱼，其名为鲲」✅
      - 「abc, def」→ 不动 ✅（英文逗号后是空格）
      - 「1,000」→ 不动 ✅（数字不是汉字）
      - 「e.g.」→ 不动 ✅
      - 「……」保持原样 ✅

    另处理一种常见形态：**汉字 + 半角标点 + 结尾/引号**（如「其名为鲲.」末尾的点）。
    """
    # ① 汉字之间的半角标点
    #    ⚠️ D-102 坑：不能用 `([汉])([,.;:!?])([汉])` 三组捕获——
    #    re.sub 会消耗掉匹配到的字符，导致**相邻**的两处只转前一处：
    #      「道,行之而成;物,谓之而然」→ 只转了 `成;物` 里的分号，
    #      但 `;物` 消耗了「物」，后面的 `物,谓` 就漏了（实测漏 142 处）。
    #    修法：用 **lookahead** 让中间的汉字不被消耗（零宽度）。
    text = re.sub(
        rf"([{_HAN}])([,.;:!?])(?=[{_HAN}])",
        lambda m: m.group(1) + _HALF_TO_FULL[m.group(2)],
        text,
    )

    # ② 汉字 + 半角标点 + 右引号/结尾（避免把英文句尾当成中文句读）
    text = re.sub(
        rf"([{_HAN}])([,.;:!?])(?=[」』”’\s]|$)",
        lambda m: m.group(1) + _HALF_TO_FULL[m.group(2)],
        text,
    )

    # ③ 汉字 + 半角标点 + **左引号**：`曰:「奚之?」` → `曰：「奚之？」`
    #    （半角冒号后紧跟全角左引号，是殆知阁底本常见形态）
    text = re.sub(
        rf"([{_HAN}])([,.;:!?])(?=[「『“‘])",
        lambda m: m.group(1) + _HALF_TO_FULL[m.group(2)],
        text,
    )

    # ④ 半角标点 + 右引号（`奚之?」` → `奚之？」`）：前一个字符可能是标点而非汉字
    text = re.sub(
        r"([,.;:!?])(?=[」』”’])",
        lambda m: _HALF_TO_FULL[m.group(1)],
        text,
    )

    # ⑤ 汉字/全角引号 + 半角标点 + 全角书名号或引号（`“唧唧”,《文苑英华》`）
    #    D-102 补：剩余 4 条是这个形态——引号已是全角，但引号后的逗号还是半角。
    text = re.sub(
        rf"([{_HAN}」』”’])([,.;:!?])(?=[《〈「『“‘])",
        lambda m: m.group(1) + _HALF_TO_FULL[m.group(2)],
        text,
    )

    # ⑥ 全角左引号后 + 汉字 + 半角标点 + 全角右引号（`“唧唧”,` → `“唧唧”，`）
    text = re.sub(
        rf"([{_HAN}])([,.;:!?])(?=[」』”’](?![\u4e00-\u9fff]))",
        lambda m: m.group(1) + _HALF_TO_FULL[m.group(2)],
        text,
    )

    # ⑦ 连续半角点（省略号误用）：`艾艾.....。` → `艾艾……。`
    text = re.sub(r"\.{3,}", "……", text)

    # ⑧ 全角右引号/书名号 + 半角标点 + 汉字：`“…切切”,又作` → `“…切切”，又作`
    #    （D-102 补最后一种形态：标点紧跟在全角引号后，后接汉字）
    text = re.sub(
        rf"([」』”’》〉])([,.;:!?])(?=[{_HAN}])",
        lambda m: m.group(1) + _HALF_TO_FULL[m.group(2)],
        text,
    )
    return text


def split_author_dynasty(raw: str) -> tuple[str, str]:
    """「（唐）孟浩然」-> (唐, 孟浩然)；无括号 -> ('', 原文)。（P1-9：原实现把朝代当杂质丢弃）"""
    m = re.match(r"^（([^）]*)）\s*(.*)$", raw)
    if m:
        return m.group(1).strip(), m.group(2).strip()
    return "", raw


def it_qianjiashi(dataset: Path):
    """千家诗：分四卷，卷名即体裁（五言绝句/五言律诗/七言绝句/七言律诗）；组诗（其一/其二）展开为多条。
    author 形如「（唐）孟浩然」——括号内是朝代，提取进 dynasty（原实现整段丢弃致 era 全空，P1-9）。"""
    d = load_json(dataset / "蒙学" / "qianjiashi.json")
    for vol in d["content"]:
        t = s(vol.get("type", ""))
        for r in vol["content"]:
            chapter = s(r.get("chapter", ""))
            dynasty, author = split_author_dynasty(s(r.get("author", "")))
            paras = r.get("paragraphs", [])
            if paras and isinstance(paras[0], dict):
                for sub in paras:
                    sub_t = s(sub.get("subchapter", ""))
                    yield {
                        "category": "qianjiashi",
                        "title": f"{chapter}·{sub_t}" if sub_t else chapter,
                        "author": author, "dynasty": dynasty,
                        "paragraphs": sub.get("paragraphs", []), "type": t,
                    }
            else:
                yield {
                    "category": "qianjiashi", "title": chapter,
                    "author": author, "dynasty": dynasty,
                    "paragraphs": paras, "type": t,
                }


def iter_nested(node):
    """递归产出 (章节标题, 段落列表)：兼容 卷->篇 两层与一层 dict/list 混合。"""
    if isinstance(node, dict):
        yield from iter_nested([node])
        return
    for it in node:
        if not isinstance(it, dict):
            continue
        title = it.get("title") or it.get("chapter") or ""
        paras = it.get("paragraphs") or it.get("content")
        if isinstance(paras, list) and paras and isinstance(paras[0], str):
            yield title, paras
        elif isinstance(paras, list):
            for t2, p2 in iter_nested(paras):
                yield (f"{title}·{t2}" if title and t2 else (t2 or title)), p2


# 蒙学补全：语料里剩余的全部蒙书（文件名是拼音, 书名, 朝代）
# 条例剔除《文字蒙求》：古文字字形字典，546/547 字不在任何可用字体，展示不可行（D-010 条例3）
MENGXUE_BOOKS = [
    ("shenglvqimeng.json", "声律启蒙", "清"),
    ("youxueqionglin.json", "幼学琼林", "明"),
    ("zengguangxianwen.json", "增广贤文", "明"),
    ("zhuzijiaxun.json", "朱子家训", "清"),
    ("qianziwen.json", "千字文", "南北朝"),
    ("dizigui.json", "弟子规", "清"),
    ("baijiaxing.json", "百家姓", "宋"),
]


def it_mengxue_extra(dataset: Path):
    for fname, book, era in MENGXUE_BOOKS:
        p = dataset / "蒙学" / fname
        if not p.exists():
            print(f"    [蒙学] 缺文件: {fname}")
            continue
        d = load_json(p)
        author = d.get("author", "") if isinstance(d.get("author", ""), str) else ""
        body = d.get("content") or d.get("paragraphs")
        if isinstance(body, list) and body and isinstance(body[0], str):
            yield {"category": "mengxue", "title": book, "author": author,
                   "dynasty": era, "paragraphs": body}
        else:
            for chapter, paras in iter_nested(body or []):
                title = f"{book}·{chapter}" if chapter else book
                yield {"category": "mengxue", "title": title, "author": author,
                       "dynasty": era, "paragraphs": paras}


# ---------- 意象标签 v0（循物寻诗）与节气/节日配诗：启发式匹配，先跑通后精修 ----------

# 单字物象：正文字符集命中即打标（快、准）
SINGLE_IMAGERY = "月雪雨云风山江海花柳松竹梅兰菊荷桃雁燕鹤蝉马剑琴酒茶梦愁春秋冬夏夜舟桥楼灯笛箫"

# 意象负词（批10，P1-9 实证修复）：《六月》被判"月"、"吉甫燕喜"被判"燕"——
# 单字存在即命中的误伤。命中字符前先剔除负向组合词，全部命中点都在负词内则不打标。
# 策略与题材"写月"月份负词对齐：八月保留（赏月题多）。
IMAGERY_NEG = {
    "月": ("岁月", "日月", "正月", "二月", "三月", "四月", "五月", "六月", "七月",
           "九月", "十月", "十一月", "十二月", "腊月", "月氏"),
    "燕": ("燕喜", "燕饮", "燕居", "燕国", "燕王", "燕丹", "燕赵", "燕市", "燕山", "燕蓟"),
}

# 复合意象：任意关键词子串命中即打标（启发式，宁滥勿缺，人工精修随阶段推进）
COMPOUND_IMAGERY = {
    "思乡": ["思乡", "乡书", "故乡", "故园", "还乡", "客路", "客心", "归梦"],
    "离别": ["送别", "相送", "离别", "别离", "赠"],
    "边塞": ["边塞", "关山", "胡马", "烽火", "征人", "大漠", "阴山", "玉门关"],
    "田园": ["田园", "村", "耕", "桑", "篱"],
    "隐逸": ["隐", "幽居", "山居", "归去", "闲居"],
    "咏史": ["咏史", "怀古", "兴亡", "六朝", "吴宫"],
    "壮志": ["壮志", "报国", "从军", "封侯"],
    "闺情": ["闺", "罗帐", "玉阶", "红妆", "相思"],
}

# 主题（题材）规则：诗词专用（文/蒙学不参与），关键词子串命中即打标
# 主题词表 v3（批2，四元组）：(细类名, 四门 grp, 标题词, 正文词, 负向词)
#   - 标题词命中即成；正文词需 >=2 处命中（根治单字"酒"扫全库的误伤）；负向词命中即放弃。
#   - v3 变化：新增 春/夏/秋/冬四时 + 写雪/写雨/写月/写花 + 爱国/儿童 共 10 条（12→22 细类，
#     对齐 RESEARCH-2026-10-26 收编蓝本的"高频 22 条"；写人/哲理/咏物细类（梅荷菊柳）延批）；
#     「送别」标题词改前缀制（"^送/^别"），原单字"送/别"全题匹配把全库 7.6% 扫成送别（25449 篇），
#     收窄后 18483 篇（5.5%），样本抽检全部为真离别；"写月"加月份负词（防"十月菊"式记月纪事题）。
#   - 探针台账：tools/datapack/theme_report.py（改前后各跑一次，看计数/样本/覆盖率）。
THEME_RULES = [
    ("山水",     "写景", ("山水", "溪山", "山行", "游山"), ("溪", "峰", "瀑布", "烟霞", "林泉", "山色", "云壑", "青山", "岫", "泉石"), ()),
    ("田园",     "写景", ("田园", "村居", "归园", "归田"), ("耕", "桑", "篱", "炊烟", "牧童", "田家", "禾"), ("塞", "戍", "军")),
    ("春季",     "写景", ("春",),
     ("春风", "春雨", "春色", "春花", "春草", "春柳", "春水", "春寒", "春莺", "春燕",
      "春山", "春夜", "春意", "春归", "残春", "初春", "暮春", "新春", "芳草", "东风"), ()),
    ("夏季",     "写景", ("夏",),
     ("夏日", "夏夜", "夏景", "夏木", "夏云", "夏雨", "榴花", "荷风", "纳凉", "乘凉",
      "避暑", "熏风", "薰风", "绿荫", "竹床", "蒲扇", "浮瓜", "暑", "炎天"), ()),
    ("秋季",     "写景", ("秋",),
     ("秋风", "秋雨", "秋声", "秋色", "秋雁", "秋鸿", "秋花", "秋草", "秋夜", "落叶",
      "西风", "霜", "雁", "菊"), ("秋千",)),
    ("冬季",     "写景", ("冬",),
     ("冬", "隆冬", "寒冬", "岁暮", "岁寒", "朔风", "北风", "冰雪", "腊", "严寒"), ()),
    ("写雪",     "写景", ("雪",), ("雪",), ()),
    ("写雨",     "写景", ("雨",), ("雨",), ("雨霖铃",)),
    ("写月",     "写景", ("月",),
     ("明月", "月光", "月色", "月华", "月明", "嫦娥", "婵娟", "玉兔", "桂魄", "孤月"),
     # 负词：抽象"岁月/日月"；X月纪事题（九月九日/十月菊），八月保留（八月十五赏月题多）
     ("岁月", "日月", "正月", "二月", "三月", "四月", "五月", "六月", "七月", "九月", "十月", "腊月")),
    ("写花",     "写景", ("花",), ("花", "蕊", "瓣", "芳菲", "落英", "群芳", "百花"),
     ("花间集",)),
    ("送别",     "抒怀", ("^送", "^别", "送别", "相送", "别离", "赠别", "留别",
                          "赋别", "惜别", "话别"), ("长亭", "折柳", "劳劳", "南浦", "别离", "歧路"), ()),
    ("思乡",     "抒怀", ("思乡", "乡思", "旅思"), ("乡书", "故乡", "故园", "还乡", "客路", "客心", "归梦", "望乡", "砧"), ()),
    ("相思",     "抒怀", ("相思", "怀人", "忆内"), ("相思", "红豆", "锦书", "两地", "鸿雁", "雁字"), ()),
    ("悼亡",     "抒怀", ("悼亡", "挽歌", "哭"), ("悼亡", "挽", "孤坟", "哀词"), ()),
    ("咏史怀古", "抒怀", ("咏史", "怀古", "览古", "六朝", "金陵"), ("兴亡", "前朝", "六朝", "吴宫", "故垒", "秦淮"), ()),
    ("爱国",     "抒怀", ("爱国", "忧国", "家国"),
     ("报国", "社稷", "汗青", "丹心", "忧国", "家国", "国破", "国恨", "九州",
      "王师", "遗民", "胡尘", "中原", "故国", "神州", "山河"), ()),
    ("闺怨",     "抒怀", ("闺怨", "闺情", "春怨"), ("罗帏", "绣帘", "空闺", "画眉", "深院", "玉阶"), ()),
    ("饮酒",     "抒怀", ("饮", "对酒", "醉后", "酒后"), ("酒", "醉", "樽", "酌", "觞", "醅", "盏"), ()),
    ("咏物",     "咏物", (), (), ()),  # 特判：标题以"咏"开头（且非咏史/咏物怀古）单独打
    ("边塞",     "世情", ("塞下", "塞上", "从军", "出塞", "入塞"), ("关山", "胡马", "烽火", "征人", "大漠", "阴山", "玉门", "楼兰", "燕然", "羌笛"), ()),
    ("节令",     "世情", ("人日", "元日", "上元", "清明", "寒食", "重九", "七夕", "中秋", "腊八", "除夕", "冬至"),
     ("春节", "元日", "元宵", "清明", "端午", "七夕", "中秋", "重阳", "除夕", "冬至", "岁暮", "新正", "守岁", "寒食", "立春", "立秋"), ()),
    ("儿童",     "世情", ("^童", "^稚", "^儿", "牧童", "^小娃"),
     ("儿童", "童稚", "稚子", "童子", "孩提", "小娃", "儿曹", "牧童", "纸鸢", "风筝"), ()),
    # v4（批7，D-026）：题材第三批扩容 +8（30 类）；哲理/励志/写风词表难稳，仍延批
    ("爱情",     "抒怀", ("^恋", "佳偶"),
     ("连理", "比翼", "结发", "洞房", "合卺", "鸳鸯", "于飞", "红丝"), ()),
    ("战争",     "世情", ("兵车", "战城南", "燕歌行", "出师", "从军行", "塞上曲", "塞下曲", "陇西行"),
     ("征夫", "白骨", "战马", "征戍", "沙场", "兵戈", "旌旗", "烽火", "铁衣", "金鼓", "辕门",
      "干戈", "都护", "校尉", "介胄", "杀气", "刁斗", "百战"), ()),
    ("读书",     "世情", ("读书", "观书", "夜读", "劝学", "白鹿洞"),
     ("书卷", "黄卷", "青灯", "韦编", "笔砚"), ()),
    ("惜时",     "世情", ("惜时", "长歌行", "金缕衣"),
     ("寸阴", "朝露", "百川东到海", "少壮不努力", "韶华", "蹉跎", "流年", "白驹"), ()),
    ("梅花",     "咏物", ("梅",), ("梅", "萼", "疏影", "暗香"), ()),
    ("荷花",     "咏物", ("荷", "莲", "芙蕖"), ("荷", "莲", "芙蕖"), ()),
    ("菊花",     "咏物", ("菊",), ("菊", "东篱"), ()),
    ("柳树",     "咏物", ("柳",), ("柳", "烟条"), ()),
]

POETRY_CATEGORIES = ("tang_poem", "song_poem", "ci", "qing_ci", "wudai_ci", "qianjiashi",
                     "shijing", "chuci", "han_wei", "gushi19", "gushiyuan")

CALENDAR_KEYWORDS = {
    "solar_term": {
        # D-088 重写：原实现用**单字**关键词（"春"/"雪"/"秋"）+ 命中 1 次即入选，
        # 实测 480 首配诗里 93% 是「偶然命中」——
        #   立春配王之涣《出塞》（只因「春风不度玉门关」）、配李商隐《锦瑟》（「望帝春心」）
        #   大雪配李白《将进酒》（「朝如青丝暮成雪」）
        # 与节气毫无关系。
        #
        # 新规则：
        #  1. **不用单字**，只用 ≥2 字的节气专属词/物候词
        #  2. **必须在正文出现 ≥2 次**（见 annotate 的命中门槛），避免一笔带过
        #  3. 优先节气名本身与七十二候物候（惊蛰「蛰」、小满「麦秋」等）
        #  4. 保留少量季节词作补充，但都必须 ≥2 字且属该节气特有物候
        "立春": ["立春", "东风解冻", "春盘", "咬春", "打春", "土牛", "春幡"],
        "雨水": ["雨水", "獭祭鱼", "鸿雁来", "草木萌动", "春耕"],
        "惊蛰": ["惊蛰", "蛰虫", "桃始华", "仓庚鸣", "鹰化为鸠", "春雷"],
        "春分": ["春分", "玄鸟至", "雷乃发声", "始电", "昼夜平分", "春社"],
        "清明": ["清明", "桐始华", "田鼠化", "虹始见", "踏青", "寒食"],
        "谷雨": ["谷雨", "萍始生", "鸣鸠拂其羽", "戴胜降于桑", "采茶", "牡丹"],
        "立夏": ["立夏", "蝼蝈鸣", "蚯蚓出", "王瓜生", "称人", "尝新"],
        "小满": ["小满", "苦菜秀", "靡草死", "麦秋至", "麦黄", "麦熟", "麦浪", "麦穗", "蚕事", "缫丝"],
        "芒种": ["芒种", "螳螂生", "鵙始鸣", "反舌无声", "插秧", "麦饭", "麦收", "割麦"],
        "夏至": ["夏至", "鹿角解", "蝉始鸣", "半夏生", "夏至日", "阳生"],
        "小暑": ["小暑", "温风至", "蟋蟀居", "鹰始鸷", "蝉噪", "纳凉"],
        "大暑": ["大暑", "腐草为萤", "土润溽暑", "大雨时行", "消暑", "萤火"],
        "立秋": ["立秋", "凉风至", "白露降", "寒蝉鸣", "秋至", "梧桐落"],
        "处暑": ["处暑", "鹰乃祭鸟", "天地始肃", "禾乃登", "秋肃", "残暑"],
        "白露": ["白露", "鸿雁来", "玄鸟归", "群鸟养羞", "露华", "秋露"],
        "秋分": ["秋分", "雷始收声", "蛰虫坯户", "水始涸", "秋社", "昼夜均"],
        "寒露": ["寒露", "鸿雁来宾", "雀入大水", "菊有黄华", "秋菊", "霜叶"],
        "霜降": ["霜降", "豺乃祭兽", "草木黄落", "蛰虫咸俯", "枫叶", "初霜", "白霜", "霜叶", "霜天", "霜华"],
        "立冬": ["立冬", "水始冰", "地始冻", "雉入大水", "贺冬", "补冬"],
        "小雪": ["小雪", "虹藏不见", "天气上升", "闭塞成冬", "初雪", "煮酒"],
        "大雪": ["大雪", "鹃鸥不鸣", "虎始交", "荔挺出", "积雪", "围炉", "煮雪"],
        "冬至": ["冬至", "蚯蚓结", "麋角解", "水泉动", "冬至日", "数九", "一阳生"],
        "小寒": ["小寒", "雁北乡", "鹊始巢", "雉始雊", "寒梅", "腊月"],
        "大寒": ["大寒", "鸡始乳", "征鸟厉疾", "水泽腹坚", "坚冰", "岁晏"],
    },
    "festival": {
        "春节": ["元日", "爆竹", "屠苏", "守岁", "桃符", "迎春"],
        "元宵": ["元宵", "上元", "花灯", "灯市"],
        "清明": ["清明"],
        "端午": ["端午", "端阳", "屈原", "粽", "龙舟", "汨罗"],
        "七夕": ["七夕", "鹊桥", "牵牛", "乞巧"],
        "中秋": ["中秋", "婵娟", "月圆", "桂花"],
        "重阳": ["重阳", "登高", "茱萸"],
        "除夕": ["守岁", "除夕", "岁除", "爆竹"],
        "腊八": ["腊八", "粥"],
    },
}

# 名句种子：(题目关键词, 名句关键词)。命中即把该句登记为该诗的"名句"；
# 未命中的打印跳过。首版覆盖三百首/诗经/楚辞/纳兰（精选库可解析），宋词条目仅全量库生效。
FAMOUS_LINES = [
    ("静夜思", "床前"), ("春晓", "春眠不觉晓"), ("登鹳雀楼", "白日依山尽"),
    ("相思", "红豆生南国"), ("望庐山瀑布", "飞流直下三千尺"), ("早发白帝城", "朝辞白帝彩云间"),
    ("望天门山", "天门中断楚江开"), ("独坐敬亭山", "众鸟高飞尽"), ("春夜喜雨", "好雨知时节"),
    ("绝句", "两个黄鹂鸣翠柳"), ("鸟鸣涧", "人闲桂花落"),
    ("黄鹤楼送孟浩然之广陵", "烟花三月下扬州"), ("赠汪伦", "桃花潭水深千尺"),
    ("春望", "国破山河在"), ("月夜忆舍弟", "露从今夜白"),
    ("登高", "无边落木萧萧下"), ("登岳阳楼", "昔闻洞庭水"), ("望岳", "会当凌绝顶"),
    ("枫桥夜泊", "月落乌啼霜满天"), ("寒食", "春城无处不飞花"), ("滁州西涧", "独怜幽草涧边生"),
    ("塞下曲", "月黑雁飞高"), ("游子吟", "慈母手中线"), ("题都城南庄", "桃花依旧"),
    ("乌衣巷", "旧时王谢堂前燕"), ("望洞庭", "湖光秋月两相和"), ("浪淘沙", "九曲黄河万里沙"),
    ("赋得古原草送别", "离离原上草"), ("暮江吟", "一道残阳铺水中"), ("忆江南", "日出江花红胜火"),
    ("江雪", "千山鸟飞绝"), ("山行", "停车坐爱枫林晚"),
    ("泊秦淮", "烟笼寒水月笼沙"), ("江南春绝句", "千里莺啼"), ("蜂", "采得百花成蜜后"),
    ("回乡偶书", "少小离家老大回"), ("咏柳", "碧玉妆成一树高"),
    ("凉州词", "黄河远上白云间"), ("凉州词", "葡萄美酒夜光杯"), ("出塞", "秦时明月汉时关"),
    ("从军行", "青海长云暗雪山"), ("芙蓉楼送辛渐", "一片冰心在玉壶"), ("别董大", "莫愁前路无知己"),
    ("渭城曲", "渭城朝雨"), ("九月九日忆山东兄弟", "每逢佳节倍思亲"),
    ("竹里馆", "独坐幽篁里"), ("鹿柴", "空山不见人"),
    ("山居秋暝", "空山新雨后"), ("使至塞上", "大漠孤烟直"), ("终南别业", "行到水穷处"),
    ("黄鹤楼", "日暮乡关何处是"), ("次北固山下", "海日生残夜"),
    ("将进酒", "君不见黄河之水"), ("琵琶引", "同是天涯沦落人"),
    ("关雎", "关关雎鸠"), ("蒹葭", "蒹葭苍苍"), ("桃夭", "桃之夭夭"), ("采薇", "昔我往矣"),
    ("离骚", "路漫漫"),
    # 古文观止名段（文类名段：今日页亮选段，详情见全文）
    ("兰亭集序", "永和九年"), ("桃花源记", "晋太元中"), ("归去来兮辞", "田园将芜"),
    ("归去来兮辞", "悟已往之不谏"), ("滕王阁序", "落霞与孤鹜"), ("岳阳楼记", "先天下之忧而忧"),
    ("醉翁亭记", "醉翁之意不在酒"), ("师说", "古之学者必有师"), ("马说", "世有伯乐"),
    ("陋室铭", "山不在高"), ("爱莲说", "出淤泥而不染"), ("小石潭记", "青树翠蔓"),
    ("赤壁赋", "清风徐来"), ("后赤壁赋", "霜露既降"), ("出师表", "先帝创业未半"),
    ("报任安书", "人固有一死"), ("过秦论", "秦孝公据崤函"), ("阿房宫赋", "六王毕，四海一"),
    ("郑伯克段于鄢", "多行不义"), ("曹刿论战", "一鼓作气"), ("邹忌讽齐王纳谏", "吾妻之美我者"),
    ("冯谖客孟尝君", "长铗归来乎"), ("触龙说赵太后", "父母之爱子"), ("谏太宗十思疏", "居安思危"),
    ("答司马谏议书", "而议事每不合"), ("读孟尝君传", "世皆称孟尝君能得士"),
    ("游褒禅山记", "世之奇伟"), ("记承天寺夜游", "积水空明"), ("喜雨亭记", "亭以雨名"),
    ("超然台记", "凡物皆有可观"), ("六国论", "不知天下之势"), ("伶官传序", "忧劳可以兴国"),
    ("秋声赋", "欧阳子方夜读书"), ("五柳先生传", "先生不知何许人"), ("与朱元思书", "风烟俱净"),
    ("三峡", "自三峡七百里中"), ("答谢中书书", "山川之美"), ("卜居", "千里之驹"),
    ("渔父", "沧浪之水"), ("祭十二郎文", "吾年未四十"), ("柳子厚墓志铭", "士穷乃见节义"),
    ("原道", "博爱之谓仁"), ("原毁", "其责己也重以周"), ("进学解", "业精于勤"),
    ("送孟东野序", "不得其平则鸣"), ("送李愿归盘谷序", "大丈夫之遇知于天子"),
    ("相州昼锦堂记", "仕宦而至将相"), ("卖柑者言", "金玉其外"), ("五人墓碑记", "亦以明死生之大"),
    ("深虑论", "虑天下者"), ("瘗旅文", "连峰际天"), ("梅圣俞诗集序", "穷者而后工"),
    ("吊古战场文", "浩浩乎"), ("讨武曌檄", "一抔之土"), ("与韩荆州书", "生不用封万户侯"),
    ("谏逐客书", "臣闻吏议逐客"), ("画堂春", "一生一代一双人"),
    ("货殖列传序", "仓廪实而知礼节"), ("滑稽列传", "一鸣惊人"), ("伯夷列传", "天道无亲"),
    ("长相思", "山一程"), ("木兰花令", "人生若只如初见"), ("画堂春", "一生一代一双人"),
    # 全量库才有的宋词/宋诗
    ("水调歌头", "明月几时有"), ("念奴娇", "大江东去"), ("雨霖铃", "执手相看泪眼"),
    ("声声慢", "寻寻觅觅"), ("满江红", "怒发冲冠"), ("钗头凤", "红酥手"),
    ("鹊桥仙", "金风玉露一相逢"), ("破阵子", "醉里挑灯看剑"), ("永遇乐", "千古江山"),
    ("青玉案", "蓦然回首"), ("卜算子", "零落成泥碾作尘"), ("游山西村", "山重水复疑无路"),

    # ---------- 批9（D-029）：古诗源/三书 名句种子 ----------
    ("饮酒·其五", "采菊东篱下"), ("归园田居·其三", "晨兴理荒秽"), ("归园田居·其一", "误落尘网中"),
    ("杂诗·其一", "盛年不重来"), ("读山海经·其一", "孟夏草木长"), ("咏荆轲", "君子死知己"),
    ("木兰诗", "万里赴戎机"), ("木兰诗", "雄兔脚扑朔"), ("敕勒歌", "天似穹庐"),
    ("上邪", "山无陵"), ("长歌行", "百川东到海"), ("陌上桑", "日出东南隅"),
    ("李延年歌", "北方有佳人"), ("咏怀·其一", "夜中不能寐"), ("李陵诗·其一", "风波一失所"),
    ("咏史·其二", "郁郁涧底松"), ("拟行路难·其四", "吞声踯躅不敢言"), ("石壁精舍还湖中作", "山水含清晖"),
    ("白头吟", "愿得一心人"), ("相逢行", "君家诚易知"), ("秋风辞", "少壮几时兮奈老何"),
    ("庄子·山木", "此木以不材得终其天年"), ("庄子·马蹄", "蹄可以践霜雪"), ("庄子·天下", "独与天地精神往来"),
    ("史记·管晏列传", "生我者父母"), ("史记·太史公自序·发愤著书", "郁结"),
    # ---------- P1-9 扩容（D-019）：经典短句 + 清降配名句精选 + 古文补遗 ----------
    # 四书五经短句（篇目整类在库；题锚用篇名——title 不含书名，P1-9 修正）
    ("学而篇", "学而时习之"), ("为政篇", "温故而知新"), ("里仁篇", "德不孤"),
    ("雍也篇", "知者乐水"), ("述而篇", "必有我师"), ("泰伯篇", "士不可以不弘毅"),
    ("子罕篇", "逝者如斯"), ("卫灵公篇", "己所不欲"),
    ("梁惠王上", "老吾老"), ("公孙丑上", "恻隐之心"), ("滕文公下", "富贵不能淫"),
    ("告子上", "我所欲也"), ("告子下", "生于忧患"), ("尽心上", "穷则独善其身"),
    ("大学", "大学之道"), ("大学", "日日新"), ("大学", "止于至善"),
    ("中庸", "天命之谓性"), ("中庸", "博学之"), ("中庸", "慎其独"),
    # 老子精选（corpus/laozi.json 新篇目）
    ("老子·第一章", "道可道"), ("老子·第八章", "上善若水"), ("老子·第九章", "金玉满堂"),
    ("老子·第十六章", "致虚极"), ("老子·第二十二章", "曲则全"), ("老子·第二十四章", "企者不立"),
    ("老子·第三十三章", "知人者智"), ("老子·第三十六章", "柔弱胜刚强"), ("老子·第四十章", "反者道之动"),
    ("老子·第四十一章", "大音希声"), ("老子·第四十四章", "知足不辱"), ("老子·第四十六章", "祸莫大于不知足"),
    ("老子·第五十八章", "祸兮福之所倚"), ("老子·第六十三章", "报怨以德"), ("老子·第六十四章", "千里之行"),
    ("老子·第七十三章", "天网恢恢"), ("老子·第七十六章", "柔弱者生之徒"), ("老子·第七十八章", "受国之垢"),
    ("老子·第八十一章", "信言不美"),
    # 纳兰性德精选（清词降配：qing_ci 258 整类 -> 名句种子制进池，D-019）
    ("浣溪沙", "谁念西风独自凉"), ("浣溪沙", "身向云山那畔行"),
    ("蝶恋花", "辛苦最怜天上月"), ("蝶恋花", "又到绿杨曾折处"),
    ("采桑子", "谁翻乐府凄凉曲"), ("采桑子", "明月多情应笑我"),
    ("临江仙", "飞絮飞花何处是"), ("如梦令", "万帐穹庐人醉"), ("如梦令", "正是辘轳金井"),
    ("菩萨蛮", "朔风吹散三更雪"), ("菩萨蛮", "问君何事轻离别"),
    ("南乡子", "泪咽却无声"),
    ("减字木兰花", "相逢不语"), ("清平乐", "风鬟雨鬓"),
    ("虞美人", "曲阑深处重相见"),
    # 幽梦影精选（219 则 -> 名段种子制进池）
    ("幽梦影", "读经宜冬"), ("幽梦影", "经传宜独坐读"), ("幽梦影", "隙中窥月"),
    ("幽梦影", "艺花可以邀蝶"), ("幽梦影", "楼上看山"), ("幽梦影", "天下有一人知己"),
    ("幽梦影", "梅边之石宜古"), ("幽梦影", "藏书不难"), ("幽梦影", "文章是案头之山水"),
    ("幽梦影", "才子而富贵"), ("幽梦影", "傲骨不可无"), ("幽梦影", "能闲世人之所忙者"),
    ("幽梦影", "春听鸟声"), ("幽梦影", "上元须酌豪友"), ("幽梦影", "雨之为物"),
    ("幽梦影", "因雪想高士"), ("幽梦影", "花不可见其落"),
    ("幽梦影", "貌有丑而可观者"),
    # 五代词精选（wudai_ci 543 -> 名句种子制进池；冯延巳不在数据集，见 D-019 遗留）
    ("虞美人", "春花秋月何时了"), ("浪淘沙", "帘外雨潺潺"), ("浪淘沙", "往事只堪哀"),
    ("相见欢", "无言独上西楼"), ("相见欢", "林花谢了春红"), ("乌夜啼", "昨夜风兼雨"),
    ("破阵子", "四十年来家国"), ("清平乐", "别来春半"), ("望江南", "多少恨"),
    ("菩萨蛮", "花明月暗笼轻雾"), ("捣练子", "深院静"),
    ("摊破浣溪沙", "菡萏香销翠叶残"),
    ("谒金门", "风乍起"), ("菩萨蛮", "人人尽说江南好"),
    ("菩萨蛮", "洛阳城里春光好"), ("女冠子", "四月十七"), ("思帝乡", "春日游"),
    ("菩萨蛮", "小山重叠金明灭"), ("梦江南", "梳洗罢"), ("临江仙", "金锁重门荒苑静"),
    # 古文补遗（guwenguanzhi.json 缺收的课标名篇）
    ("伤仲永", "泯然众人"), ("湖心亭看雪", "雾凇沆砀"), ("三峡", "两岸连山"),
    # 古诗十九首（批4 陈列层）：先秦至汉经典，种子走 corpus/gushi19.json 文本锚点
    ("行行重行行", "与君生别离"), ("青青河畔草", "盈盈楼上女"),
    ("青青陵上柏", "忽如远行客"), ("今日良宴会", "人生寄一世"),
    ("西北有高楼", "但伤知音稀"), ("涉江采芙蓉", "忧伤以终老"),
    ("明月皎夜光", "弃我如遗迹"), ("庭中有奇树", "路远莫致之"),
    ("迢迢牵牛星", "脉脉不得语"), ("东城高且长", "燕赵多佳人"),
    ("驱车上东门", "人生忽如寄"), ("去者日以疏", "古墓犁为田"),
    ("生年不满百", "为乐当及时"), ("凛凛岁云暮", "锦衾遗洛浦"),
    ("孟冬寒气至", "愁多知夜长"), ("明月何皎皎", "照我罗床帏"),
    # 老子补全章的常引句（批4：稳定锚点点到即止；主体靠搜索/书架到达）
    ("老子·第六十四章", "千里之行"), ("老子·第七十七章", "天之道"),
    ("老子·第八十章", "小国寡民"), ("老子·第七十章", "知我者希"),
    # ---------- 三书名段种子（批5/D-024：庄子·史记·世说，锚点=标题子串+正文子串） ----------
    ("庄子·逍遥游", "鲲之大"), ("庄子·逍遥游", "藐姑射"),
    ("庄子·齐物论", "梦为胡蝶"), ("庄子·养生主", "文惠君"),
    ("庄子·大宗师", "相濡以沫"), ("庄子·秋水", "濠梁"),
    ("庄子·秋水", "井蛙"), ("庄子·至乐", "鼓盆"),
    ("垓下之围", "楚歌"), ("鸿门宴", "项庄拔剑"),
    ("乌江自刎", "何面目见之"), ("桃李不言", "桃李不言"),
    ("毛遂自荐", "三寸之舌"), ("完璧归赵", "怒发上冲冠"),
    ("太史公赞", "高山仰止"), ("大风歌", "大风起兮"),
    ("徙木立信", "予五十金"),
    # 世说新语（D-062 批22 起全本 1,130 则，题名格式「世说新语·门·其N」，
    # 锚点用门名前缀「世说新语·言语」即可 LIKE 命中）
    ("世说新语·言语", "小时了了"), ("世说新语·言语", "柳絮因风"),
    ("世说新语·言语", "木犹如此"), ("世说新语·言语", "克复神州"),
    ("世说新语·雅量", "坦腹"), ("世说新语·雅量", "大破贼"),
    ("世说新语·文学", "相煎何太急"), ("世说新语·捷悟", "绝妙好辞"),
    ("世说新语·伤逝", "人琴俱亡"), ("世说新语·任诞", "乘兴而行"),
    ("世说新语·自新", "朝闻夕死"), ("世说新语·俭啬", "钻其核"),
    ("世说新语·惑溺", "卿卿"), ("世说新语·假谲", "梅林"),
    # ---------- 名句表扩容（D-024，点名录入第二批；锚点=标题子串+正文子串，逐条真库命中） ----------
    # 唐 · 名篇名联
    ("登幽州台歌", "前不见古人"), ("春江花月夜", "海上明月"),
    ("将进酒", "天生我材"), ("行路难", "直挂云帆"),
    ("梦游天姥吟留别", "摧眉折腰"), ("蜀道难", "难于上青天"),
    ("茅屋为秋风所破歌", "大庇天下寒士"), ("闻官军收河南河北", "漫卷诗书"),
    ("江南逢李龟年", "落花时节"), ("逢入京使", "马上相逢"),
    ("白雪歌送武判官归京", "万树梨花"), ("送杜少府之任蜀州", "海内存知己"),
    ("望月怀远", "海上生明月"), ("过华清宫", "一骑红尘"),
    ("遣怀", "十年一觉"), ("寄扬州韩绰判官", "二十四桥"),
    ("赠别", "春风十里"), ("锦瑟", "庄生晓梦"),
    ("锦瑟", "此情可待"), ("夜雨寄北", "巴山夜雨"),
    ("无题", "心有灵犀"), ("无题", "春蚕到死"),
    ("雁门太守行", "黑云压城"), ("赤壁", "铜雀春深"),
    ("登乐游原", "夕阳无限好"), ("钱塘湖春行", "早莺争暖树"),
    ("卖炭翁", "满面尘灰"), ("问刘十九", "天欲雪"),
    ("大林寺桃花", "芳菲尽"), ("长恨歌", "比翼鸟"),
    ("长恨歌", "回眸一笑"),
    # 宋诗
    ("题西林壁", "庐山真面目"), ("泊船瓜洲", "明月何时照我还"),
    ("元日", "新桃换旧符"), ("梅花", "暗香来"),
    ("登飞来峰", "身在最高层"), ("饮湖上初晴后雨", "淡妆浓抹"),
    ("惠崇春江晚景", "鸭先知"), ("六月二十七日望湖楼醉书", "黑云翻墨"),
    ("示儿", "告乃翁"),
    ("游园不值", "红杏出墙来"), ("小池", "小荷才露"),
    ("晓出净慈寺送林子方", "映日荷花"), ("春日", "万紫千红"),
    ("观书有感", "源头活水来"), ("乡村四月", "绿遍山原"),
    ("宿新市徐公店", "追黄蝶"),
    ("雪梅", "三分白"), ("题临安邸", "杭州作汴州"),
    ("过零丁洋", "自古谁无死"), ("山园小梅", "暗香浮动"),
    ("约客", "处处蛙"), ("秋夜将晓出篱门迎凉有感", "遗民泪尽"),
    ("十一月四日风雨大作", "铁马冰河"), ("病起书怀", "位卑未敢"),
    ("四时田园杂兴", "昼出耘田"),
    # 宋词
    ("如梦令", "浓睡不消残酒"), ("一剪梅", "红藕香残"),
    ("醉花阴", "黄花瘦"), ("武陵春", "载不动"),
    ("声声慢", "愁字了得"), ("水调歌头", "悲欢离合"),
    ("念奴娇", "人生如梦"), ("江城子", "十年生死"),
    ("江城子", "老夫聊发"), ("渔家傲", "浊酒一杯"),
    ("苏幕遮", "碧云天"), ("浣溪沙", "无可奈何"),
    ("蝶恋花", "槛菊愁烟"), ("鹊桥仙", "久长时"),
    ("虞美人", "几多愁"), ("浪淘沙", "流水落花"),
    ("雨霖铃", "千种风情"),
    # 诗经 / 楚辞 / 汉魏 / 元曲
    ("子衿", "悠悠我心"), ("击鼓", "死生契阔"),
    ("无衣", "与子同袍"), ("鹿鸣", "呦呦鹿鸣"),
    ("黍离", "中心摇摇"), ("月出", "月出皎兮"),
    ("硕鼠", "硕鼠硕鼠"), ("伐檀", "坎坎伐檀"),
    ("芣苡", "采采芣苡"),
    ("离骚", "九死其犹未悔"), ("湘夫人", "袅袅兮秋风"),
    ("少司命", "悲莫悲兮"),
    ("短歌行", "对酒当歌"), ("龟虽寿", "老骥伏枥"),
    ("观沧海", "星汉灿烂"),
    ("天净沙", "枯藤老树"), ("山坡羊", "宫阙万间"),
]


def fill_birth_death(conn):
    n = 0
    for name, birth, death in BIRTH_DEATH:
        cur = conn.execute(
            "UPDATE authors SET birth_year = ?, death_year = ? WHERE name = ?",
            (birth, death, name),
        )
        n += cur.rowcount
    print(f"  生卒年回填: {n} 位作者")


def backfill_era(conn):
    """era 空 && 作者朝代可映射 -> 按作者朝代回填（千家诗等源缺朝代的篇目，P1-9）。"""
    rows = conn.execute(
        "SELECT p.id, a.dynasty FROM poems p JOIN authors a ON a.id = p.author_id "
        "WHERE IFNULL(p.era,'')='' AND IFNULL(a.dynasty,'')<>''"
    ).fetchall()
    for pid, dyn in rows:
        conn.execute("UPDATE poems SET era=? WHERE id=?", (ERA_MAP.get(dyn, dyn), pid))
    print(f"  era 回填: {len(rows)} 篇（按作者朝代）")


def extract_two_clause(paragraph: str) -> str | None:
    """从一段里抽「两句型」名句（X，Y。）：恰一个逗号、两侧等长、≥4 字。
    「两句类型（一个'，'算一句）」为今日页名句的标准形态（用户定案）。"""
    import re as _re

    parts = _re.split(r"(?<=[。！？])", paragraph)
    for seg in parts:
        seg = seg.strip(" 　")
        if not seg or "，" not in seg:
            continue
        seg = seg + ("。" if not seg.endswith(("。", "！", "？")) else "")
        left, _, right = seg[:-1].partition("，")
        l, r = left.strip(" 　"), right.strip(" 　")
        if len(l) == len(r) and len(l) >= 4 and not any(c in "，,、；;：:" for c in l + r):
            return seg
    return None


def classify_genre(title: str) -> str:
    """古文文体 13 类（《古文辞类纂》框架；杂记兜底）——古文观止 222 篇标注（D-011 欠账项）。
    标题判定优先序：辞赋→哀祭→诏令→碑志→传状→箴铭→颂赞→赠序/序跋→奏议→书说→论辨→杂记。"""
    t = title.strip()
    if not t:
        return "杂记"
    if t.endswith(("赋", "骚")):
        return "辞赋"
    if any(k in t for k in ("祭", "吊", "哀词", "哀辞", "殇")):
        return "哀祭"
    if any(k in t for k in ("诏", "令", "檄", "誓", "移")):
        return "诏令"
    if any(k in t for k in ("碑", "墓表", "墓志", "圹志", "阡表")):
        return "碑志"
    if t.endswith("传") or "行状" in t or "事略" in t:
        return "传状"
    if t.endswith(("铭", "箴")):
        return "箴铭"
    if t.endswith(("颂", "赞")):
        return "颂赞"
    if t.endswith("序"):
        if t.startswith(("送", "赠")):
            return "赠序"
        return "序跋"
    if t.endswith(("表", "疏", "策", "对", "议", "章")):
        return "奏议"
    if len(t) > 1 and t.endswith("书"):
        return "书说"
    if t.endswith(("论", "说", "辨", "辩", "驳", "解")):
        return "论辨"
    if t.endswith("记"):
        return "杂记"
    return "杂记"


def fill_genre(conn):
    # 批7/D-026：文体 13 类浏览范围扩到 老子/庄子/史记（世说按门、论语/四书按篇目，不套 13 类）
    rows = conn.execute(
        "SELECT id, title FROM poems WHERE category IN ('guwen','laozi','zhuangzi','shiji')"
    ).fetchall()
    for pid, title in rows:
        conn.execute("UPDATE poems SET genre=? WHERE id=?", (classify_genre(title), pid))
    n = len(rows)
    # 分布统计（打印给建库日志）
    dist = dict(conn.execute("SELECT genre, count(*) FROM poems WHERE category IN ('guwen','laozi','zhuangzi','shiji') GROUP BY genre ORDER BY 2 DESC"))
    print(f"  古文文体 13 类标注: {n} 篇 | 分布 {dist}")


# 通行本异文手工覆盖（谨慎清单，逐条一正一负验证；不动整体校勘）——用户读感"与课本不一致"
TEXT_OVERRIDES = [
    ("静夜思", "床前看月光", "床前明月光"),
    ("静夜思", "举头望山月", "举头望明月"),
    ("江南春绝句", "千里莺啼绿映江", "千里莺啼绿映红"),
    ("枫桥夜泊", "江枫渔父", "江枫渔火"),  # 通行本作"渔火"（唐诗三百首源为"渔父"）；全唐诗另一行已同作"渔火"
    ("泊船瓜洲", "自绿江南岸", "又绿江南岸"),  # 千家诗源异文"自绿"；通行"又绿"（批5/D-024）
    ("鹊桥仙", "长久时", "久长时"),  # 全宋词秦观《鹊桥仙》源"长久时"；通行"久长时"（批5/D-024）
]

# 标题入库修正（谨慎清单）：源数据错字逐条点名，不做模糊匹配 —— P1-2
TITLE_FIXES = [
    ("在岳咏蝉", "在狱咏蝉"),  # 唐诗三百首源数据错字（骆宾王五言律诗）
    ("杜少府之任蜀州", "送杜少府之任蜀州"),  # 千家诗/唐诗三百首源题脱"送"字（批5/D-024）
    ("钱唐湖春行", "钱塘湖春行"),  # 千家诗源"钱唐"湖；通行"钱塘"（批5/D-024）
    ("晓出浄慈送林子方二首·其二", "晓出净慈寺送林子方·其二"),  # 千家诗源：浄变体+脱"寺"（批5/D-024）
]

_ORD = "一二三四五六七八九十百"


def norm_title(title: str) -> str:
    """组诗分篇标题归一（P1-4，D-014）：「出塞 一」「咏蝉  其一」→「出塞·其一」；
    题内剩余空格并作「·」（乐府题"杂曲歌辞 踏歌行"→"杂曲歌辞·踏歌行"）。
    组诗热度合并的正则与名句补种的排除规则都依赖"·其N"形态，改这里须同步 smooth_grouped_popularity。"""
    t = title
    m = re.search(r"\s+其?([" + _ORD + r"]+)$", t)
    if m and m.start() > 0:
        t = t[:m.start()] + "·其" + m.group(1)
    return t.replace(" ", "·").replace("　", "·")


def clean_placeholder_title(title: str) -> str:
    """缺字占位标题归一：数据集以「□」(U+25A1) 标记碑损/阙佚之字，整题皆□在界面
    形同渲染豆腐块（用户报障"部分显示方框"）。只处理纯占位：题根全为□ → 「佚题」，
    保留「·其后缀」（组诗序号或词调名，如 □□□・七娘子 → 佚题·七娘子）；
    部分缺字（如「□后圃成三绝句」「元□□」）保留校勘原貌，不虚构内容。
    注意：改名后不再命中名句池的 '%□%' 排除，须同步排除「佚题%」。
    P2-5：空题根——元曲散套以引句/序数作题时题根为空，入库后残留「·」头
    （如「·夕阳一带山如画」），剥去行头分隔符保留引句原貌。"""
    if set(title) <= {"□", "　", " "}:
        return "佚题"
    stripped = title.lstrip("·・")  # P2-5：空题根去「·」头
    if not stripped and set(title) - {"·", "・"}:
        return "佚题"
    if not stripped:
        return "佚题"
    head = re.split(r"[·・]", stripped, maxsplit=1)[0]
    if head and set(head) <= {"□"}:
        return "佚题·" + stripped[len(head) + 1:]
    return stripped


def clean_brief(brief: str) -> str:
    """诗人小传去重（P0-3）：维基文库 desc 是两种句读版本以连续空格连排，去标点后同文只留一份；
    真正不同的段落以「；」连接，不再裸露空格串。"""
    parts = [p.strip() for p in re.split(r"\s{2,}|\u3000+", brief or "") if p.strip()]
    out: list[str] = []
    seen: set[str] = set()
    for p in parts:
        key = re.sub(r"[^\u4e00-\u9fff]", "", p)
        if not key or key in seen:
            continue
        seen.add(key)
        out.append(p)
    return "；".join(out) if out else brief


def apply_text_overrides(conn):
    n = 0
    for title, old, new in TEXT_OVERRIDES:
        rows = conn.execute("SELECT id, paragraphs FROM poems WHERE title = ?", (title,)).fetchall()
        for pid, paras_json in rows:
            if old not in paras_json:
                continue
            paras = json.loads(paras_json)
            paras = [p.replace(old, new) for p in paras]
            conn.execute("UPDATE poems SET paragraphs=? WHERE id=?", (j(paras), pid))
            n += 1
    print(f"  异文覆盖: {n} 处（{[(t, o, nw) for t, o, nw in TEXT_OVERRIDES]}）")


def smooth_grouped_popularity(conn):
    """组诗热度合并（保守抗噪）：仅对"同分类 + 同作者 + 标题去掉'  其N'后缀后相同"的组，
    把各分篇 popularity 统一为组内最大值。只平滑组诗分裂，不改任何其他数；单篇组零改动。"""
    import re as _re

    rows = conn.execute(
        "SELECT p.id, p.category, IFNULL(a.name,''), p.title, p.popularity FROM poems p "
        "LEFT JOIN authors a ON a.id = p.author_id WHERE p.title LIKE '%其%'"
    ).fetchall()
    groups: dict[tuple, list[int]] = {}
    pops: dict[int, int] = {}
    for pid, cat, author, title, pop in rows:
        base = _re.sub(r"[·\s]*其[一二三四五六七八九十百]+$", "", title.strip())  # 兼容归一后的「·其N」与旧式空格（D-014）
        if base == title.strip():
            continue  # 非组诗分篇（正文含"其"而非分篇标题），不动
        groups.setdefault((cat, author, base), []).append(pid)
        pops[pid] = pop
    updated = 0
    for members in groups.values():
        if len(members) < 2:
            continue
        top = max(pops[pid] for pid in members)
        if top <= 0 or all(pops[pid] == top for pid in members):
            continue
        for pid in members:
            conn.execute("UPDATE poems SET popularity=? WHERE id=?", (top, pid))
        updated += len(members)
    print(f"  组诗热度合并: {len(groups)} 组，改 {updated} 行")


def two_clauses_around(paragraph: str, hint: str) -> str | None:
    """长散文段抽不出标准两句型时，以含锚句的分句为中心截两句（P1-9）：
    爱莲说锚"出淤泥而不染" -> 「予独爱莲之出淤泥而不染，濯清涟而不妖，」。"""
    if not paragraph or hint not in paragraph:
        return None
    parts = [p for p in re.split(r"(?<=[，。！？；：])", paragraph) if p.strip()]
    idx = next((i for i, p in enumerate(parts) if hint in p), None)
    if idx is None:
        return None
    if len(parts) == 1:
        return paragraph
    pair = [parts[idx], parts[idx + 1]] if idx + 1 < len(parts) else [parts[idx - 1], parts[idx]]
    out = "".join(pair).strip()
    return out if len(out) >= 6 else None


def fill_annotations(conn):
    """赏析层构建（D-066 / D-054 决策 3，**D-105 改为白名单制**）：poems.notes → annotations。

    为什么建表：notes 是纯字符串数组，无法表达「评者/出处/类型」，
    而 D-054 要求「出处标注」必须结构化。新表支撑 UI 分栏展示（评点）。

    ⚠️ **D-105 撤出争议部分（版权风险）**：原实现把非「X曰：」的 notes 一律归 kind=note
    （辞解注释）入库。实测 1,640 条 note 里 98% 是**今人辞解**（花间集 1,249 + 南唐 372
    + 幽梦影 18 条其实是 OCR「曰→日」的评点），与 D-054「仅出处标注 + 公版评点」冲突。
    现在：
      1. **只收公版评点**（白名单来源：幽梦影、近三百年名家词选）→ kind=comment
      2. 评点形态同时识别「X曰：」与 OCR 误识的「X日：」（幽梦影 18 条，作者都是清人）
      3. **其余一律丢弃**（今人辞解/赏析/未识别形态）——不再产生 kind=note
      4. `peoms.notes` 里的今人辞解已在源头（it_wudai_ci）不再搬运

    注：annotations 表与 kind 列保留，未来若接入公版注本可再启用 note。
    """
    import re as _re

    # 白名单：只有这两种来源的 notes 经核实是公版评点（评者均为清人/民初人）
    COMMENT_SOURCES = {"youmengying": "幽梦影", "jinsanbai_ci": "近三百年名家词选"}
    SPEAKER_RE = _re.compile(r"^(.{1,12}?)[曰日][：:](.*)$")
    PING_PREFIX_RE = _re.compile(r"^评[：:]\s*")

    conn.execute("DELETE FROM annotations")
    rows = conn.execute(
        "SELECT id, category, notes FROM poems WHERE notes != '[]' AND notes IS NOT NULL"
    ).fetchall()

    total = comments = dropped = 0
    for pid, cat, nj in rows:
        source = COMMENT_SOURCES.get(cat, "")
        try:
            items = json.loads(nj)
        except Exception:
            continue
        seq = 0
        for raw in items:
            if not isinstance(raw, str) or not raw.strip():
                continue
            n = raw.strip()
            ok = False
            if source:                       # 仅白名单来源可进评点
                n2 = PING_PREFIX_RE.sub("", n)
                m = SPEAKER_RE.match(n2)
                if m and m.group(2).strip():
                    conn.execute(
                        "INSERT INTO annotations(poem_id,kind,source,author,body,seq) VALUES(?,?,?,?,?,?)",
                        (pid, "comment", source, m.group(1).strip(), m.group(2).strip(), seq),
                    )
                    comments += 1
                    ok = True
            if not ok:
                dropped += 1                 # 今人辞解 / 现代赏析 / 未识别形态：一律不收
                continue
            seq += 1
            total += 1
    conn.commit()
    print(f"    [赏析] annotations {total} 条（公版评点 {comments} / 丢弃非公版 {dropped}）")


# D-110 诗话引诗匹配用的正则（中文弯引号 + ASCII 直引号）
_QUOTE_CN = re.compile(r"“([^”]{4,})”")
_QUOTE_ASCII = re.compile(r'"([^"]{4,})"')
_CJK_KEEP = re.compile(r"[^\u3400-\u4dbf\u4e00-\u9fff\U00020000-\U0002ebef]")


def _cjk_only(text: str) -> str:
    """只留 CJK 汉字（去掉标点/空白/符号）——诗话引文与正文的匹配口径。"""
    return _CJK_KEEP.sub("", text or "")


def _shihua_excerpt(text: str, start: int, end: int, max_len: int = 200) -> str:
    """从诗话正文取围绕引文 [start,end) 的评语片段。

    **边界必须避开引号内部**（D-110 踩坑）：引文常含「。」（如
    `"泪眼问花花不语，乱红飞过秋千去。"`），若直接按句末切会把引号劈成半截
    （实测 423 条摘录引号不配对）。故：
      1. **只在引号之外的句末切**（先记录所有引号区间，跳过它们）；
      2. 先取「包含引文的最小完整句块」，再向相邻句块扩展，直到接近 max_len；
      3. 宁可不加相邻句，也不在引号内截断——所以引号永远配对。
    """
    spans: list[tuple[int, int]] = []
    for rx in (_QUOTE_CN, _QUOTE_ASCII):
        spans.extend((m.start(), m.end()) for m in rx.finditer(text))
    spans.sort()

    def _inside(pos: int) -> bool:
        return any(a <= pos < b for a, b in spans)

    # 切点 = 引号外句末之后 + **引号边界本身**（引号后/引号前都是安全切点：
    # 随园诗话整段常全是引号（句末都在引号内），只认「引号外句末」会退化成整条 1259 字）。
    cuts = {0, len(text)}
    for i, ch in enumerate(text):
        if ch in "。！？" and not _inside(i):
            cuts.add(i + 1)
    for a, b in spans:
        cuts.add(a)
        cuts.add(b)
    cuts = sorted(cuts)

    # 找包含引文起始位置的最小句块
    ci = None
    for k in range(len(cuts) - 1):
        if cuts[k] <= start < cuts[k + 1]:
            ci = k
            break
    if ci is None:
        return text[start:end].strip()

    lo, hi = ci, ci + 1
    # 向相邻句块扩展（超 max_len 就停）；最多各扩 2 块，避免整条诗话铺开
    for _ in range(2):
        if lo > 0 and len(text[cuts[lo - 1]:cuts[hi]].strip()) <= max_len:
            lo -= 1
        else:
            break
    for _ in range(2):
        if hi < len(cuts) - 1 and len(text[cuts[lo]:cuts[hi + 1]].strip()) <= max_len:
            hi += 1
        else:
            break
    return text[cuts[lo]:cuts[hi]].strip()


def fill_shihua_annotations(conn, max_per_poem: int = 6):
    """D-110：诗话引诗 → 原诗评点（D-054「公版评点」的零风险增量）。

    **为什么**：D-105 撤出今人辞解后 annotations 只剩 735 条、覆盖 391 首，
    而 632 首名篇 0 评点；另一头库里有 **2,873 条公版诗话**（随园诗话/唐诗纪事/
    人间词话/沧浪诗话/诗品/二十四诗品，作者均清人及以前）。诗话里 2,598 条含
    「“引诗”」（人间词话用 ASCII 直引号），把 **引诗 + 围绕它的评语** 挂回原诗，
    就能把评点覆盖面扩大、且**全公版零版权风险**。

    保守规则（宁缺毋滥）：
      1. 引文 **≥8 个汉字**（太短易误配）；
      2. 去标点归一后，在**非诗话**诗正文中 **唯一包含** 才算命中（多首命中=歧义→跳过）；
      3. 引文跨行/跨段仍可（整篇拼接匹配）；
      4. 按（诗话条目, 原诗）去重，每首最多 [max_per_poem] 条；
      5. 先剥 `【注释】` 块（维基文库附的引诗注释，避免重复引文）。
    写库：annotations(kind='comment', source=书名, author=诗话作者, body=评语片段)。
    """
    sh_rows = conn.execute(
        "SELECT p.id, p.title, IFNULL(p.section,''), IFNULL(a.name,''), p.paragraphs "
        "FROM poems p LEFT JOIN authors a ON a.id = p.author_id "
        "WHERE p.category = 'shihua' ORDER BY p.id"
    ).fetchall()

    quotes = []   # (sid, book, author, text, start, end, raw, norm)
    anchors: set[str] = set()
    for sid, title, sec, author, pj in sh_rows:
        text = "".join(json.loads(pj))
        cut = text.find("【注释】")
        if cut >= 0:
            text = text[:cut]
        book = (sec or "").split("·")[0].strip() or "诗话"
        for rx in (_QUOTE_CN, _QUOTE_ASCII):
            for m in rx.finditer(text):
                raw = m.group(1)
                n = _cjk_only(raw)
                if len(n) < 8:
                    continue
                quotes.append((sid, book, author, text, m.start(), m.end(), raw, n))
                anchors.add(n[:8])
                anchors.add(n[-8:])

    if not quotes:
        print("    [诗话评点] 无可用引文")
        return

    # ① 扫非诗话诗，只记「引文锚（首/尾 8 字）」命中的诗（内存友好：不存全量正文）
    anchor_hits: dict[str, set[int]] = {}
    for pid, pj in conn.execute("SELECT id, paragraphs FROM poems WHERE category != 'shihua'"):
        t = _cjk_only("".join(json.loads(pj)))
        if len(t) < 8:
            continue
        for i in range(0, len(t) - 7, 2):
            g = t[i:i + 8]
            if g in anchors:
                anchor_hits.setdefault(g, set()).add(pid)

    # ② 校验：引文归一化后整段包含于候选诗正文
    text_cache: dict[int, str] = {}

    def _pid_text(pid: int) -> str:
        t = text_cache.get(pid)
        if t is None:
            row = conn.execute("SELECT paragraphs FROM poems WHERE id = ?", (pid,)).fetchone()
            t = _cjk_only("".join(json.loads(row[0]))) if row else ""
            text_cache[pid] = t
        return t

    pairs: dict[tuple[int, int], tuple] = {}
    for sid, book, author, text, start, end, raw, n in quotes:
        cand = anchor_hits.get(n[:8], set())
        if len(n) >= 12:
            cand = cand & anchor_hits.get(n[-8:], set())
        if not cand:
            continue
        found = [p for p in cand if n in _pid_text(p)]
        if len(found) != 1:
            continue
        pid = found[0]
        key = (sid, pid)
        cur = pairs.get(key)
        if cur is None or len(n) > cur[0]:
            pairs[key] = (len(n), book, author, text, start, end, raw, n)

    # ③ 按原诗分组、限条数、写库（seq 接在已有评点之后）
    by_poem: dict[int, list] = {}
    for (sid, pid), v in pairs.items():
        by_poem.setdefault(pid, []).append(v)

    added = 0
    for pid, items in by_poem.items():
        items.sort(key=lambda v: -v[0])          # 长引文优先（信息量更大）
        row = conn.execute(
            "SELECT IFNULL(MAX(seq), -1) FROM annotations WHERE poem_id = ?", (pid,)
        ).fetchone()
        seq = (row[0] if row and row[0] is not None else -1) + 1
        for v in items[:max_per_poem]:
            _, book, author, text, start, end, raw, n = v
            body = _shihua_excerpt(text, start, end)
            if not body:
                continue
            conn.execute(
                "INSERT INTO annotations(poem_id,kind,source,author,body,seq) VALUES(?,?,?,?,?,?)",
                (pid, "comment", book, author, body, seq),
            )
            seq += 1
            added += 1
    conn.commit()
    print(f"    [诗话评点] 引文 {len(quotes)} 条 → 命中 {len(pairs)} 对 / "
          f"写入 {added} 条，覆盖 {len(by_poem)} 首")


def fill_anthology(conn):
    """回填权威选本标记（D-079）。

    **为什么这么做**：今日推送池实测只 6,113 首（汉魏占 89%），
    李白/杜甫/苏轼/辛弃疾完全不在池里。但实测发现——
    **唐诗三百首 366 首、宋词三百首 280 首本来就在库**（it_tang300 / it_songci300 装入
    tang_poem / ci 大分类），只是**没有独立标记**，日推池按 category 选就选不到。

    所以不是缺数据，是缺标记。本以为要抓维基文库，实测正文 hash 匹配率 97.8%/100%，
    直接用本地数据打标即可（也避开维基 TLS 不可访问的问题）。

    打标方式：读 corpus/anthology_marks.json（{正文hash: [选本名]}），
    对每条诗算同样的 hash 后 UPDATE。hash 口径必须与 build_anthology_marks.py 一致。
    """
    marks_path = REPO / "tools/datapack/corpus/anthology_marks.json"
    if not marks_path.exists():
        print("  ⚠️ anthology_marks.json 缺失，名篇池将为空")
        print("     生成：python tools/datapack/build_anthology_marks.py")
        return
    marks = load_json(marks_path)["marks"]
    print(f"  名篇标记: {len(marks):,} 条待回填")

    # 与 build_anthology_marks.py 的 body_hash 同口径：norm_key(拼接正文)
    def _hash(paras: list) -> str:
        return hashlib.md5(norm_key("".join(paras)).encode("utf-8")).hexdigest()

    rows = []
    hit = 0
    for pid, pj in conn.execute("SELECT id, paragraphs FROM poems"):
        try:
            paras = json.loads(pj)
        except Exception:
            continue
        h = _hash(paras)
        names = marks.get(h)
        if names:
            rows.append((",".join(names), pid))
            hit += 1
    if rows:
        conn.executemany("UPDATE poems SET anthology = ? WHERE id = ?", rows)
        conn.commit()
    # 统计各选本命中
    from collections import Counter
    cnt = Counter()
    for names, _ in rows:
        for n in names.split(","):
            cnt[n] += 1
    for name, n in cnt.most_common():
        print(f"    {name}: {n} 首")
    print(f"  名篇标记回填完成: {hit:,} 首")


def fill_famous_lines(conn):
    n = 0
    # 第一轮：手写种子（优先；line=sentence anchor）
    for title_hint, line_hint in FAMOUS_LINES:
        # D-103 修复：原实现 `title LIKE ? AND paragraphs LIKE ? ORDER BY id LIMIT 1`
        # 会**取到同名的错误诗篇**——「望庐山瀑布」先匹配到张九龄《湖口望庐山瀑布泉》，
        # 「望洞庭」匹配到孟浩然《望洞庭湖赠张丞相》，「念奴娇」匹配到姜夔的而非苏轼的。
        # 实测 396 条种子中 **87 条**因此失败（正文不含锚句）。
        # 修法：**先找正文含锚句的**（这才是真正的判断依据），
        #      标题只在多个候选里做「精确优先」排序。
        row = conn.execute(
            "SELECT id, paragraphs, title FROM poems "
            "WHERE paragraphs LIKE ? AND title LIKE ? "
            # 命名优先级（D-103）：
            #  ① 标题**完全等于种子**最优先（「将进酒」「竹里馆」「乌衣巷」）
            #  ② **乐府副本降权**（鼓吹曲辞/横吹曲辞/相和歌辞/杂曲歌辞——同一首诗的另一份）
            #  ③ **词牌带具体句子**优先于组诗编号：
            #     「浣溪沙·谁念西风独自凉」>「浣溪沙六首」>「浣溪沙·其一」
            #     判据：「标题含种子 + ·/・ + 其后不是 其N/数字」
            #  ④ 再按长度、id 兜底
            "ORDER BY (title = ?) DESC, "
            "(title LIKE '%曲辞%' OR title LIKE '%歌辞%') ASC, "
            # ③ 词牌带实句（· 后 2 字以上且非「其N」）
            "CASE WHEN title LIKE ? AND title NOT LIKE '%·其%' "
            "     AND title NOT LIKE '%・其%' THEN 0 ELSE 1 END ASC, "
            "ABS(LENGTH(title) - ?) ASC, "
            "LENGTH(title) ASC, id ASC LIMIT 1",
            (f"%{line_hint}%", f"%{title_hint}%", title_hint,
             f"%{title_hint}·%", len(title_hint)),
        ).fetchone()
        if not row:
            print(f"    [名句] 未命中（跳过）: {title_hint} / {line_hint}")
            continue
        pid, paras_json = row[0], row[1]
        paras = json.loads(paras_json)
        # 优选含种子句的段落；两句型不足时回退整段（名句宁长勿缺）
        anchor = next((p for p in paras if line_hint in p), None)
        pair = extract_two_clause(anchor or "")
        if not pair or line_hint not in pair:
            # 抽取失败或抽出的两句不含锚（长散文段）——以锚句为中心截两句
            pair = two_clauses_around(anchor or "", line_hint) or pair
        if not pair:
            pair = next((extract_two_clause(p) for p in paras if extract_two_clause(p)), None)
            pair = pair or anchor
        if not pair or len(pair) < 6:
            continue
        conn.execute(
            "INSERT OR IGNORE INTO famous_lines(poem_id, line, source) VALUES (?,?,'manual')",
            (pid, pair),
        )
        n += 1
    seeded = n
    # 第二轮：popularity 自动补种到目标量 —— 陈列层优先，全藏层高热度诗只做末位补充
    TARGET = 400
    CURATED_CATS = "('shijing','chuci','qing_ci','youmengying','lunyu','sishu','han_wei','qianjiashi','wudai_ci','guwen','laozi','gushi19','zhuangzi','shishuo','shiji','mengxue','gushiyuan')"
    rank = conn.execute(
        "SELECT id FROM poems WHERE title NOT LIKE '%其%' AND title NOT LIKE '%□%' AND title NOT LIKE '佚题%' "  # 组诗分篇/缺字题/佚题不入名句池
        "ORDER BY "
        f"CASE WHEN category IN {CURATED_CATS} OR tags LIKE '%\"唐诗三百首\"%' THEN 0 ELSE 1 END, "
        "popularity DESC NULLS LAST, id LIMIT 3000"
    ).fetchall()
    for (pid,) in rank:
        if n >= TARGET:
            break
        if conn.execute("SELECT 1 FROM famous_lines WHERE poem_id = ?", (pid,)).fetchone():
            continue
        row = conn.execute("SELECT paragraphs FROM poems WHERE id = ?", (pid,)).fetchone()
        paras = json.loads(row[0])
        pair = next((extract_two_clause(p) for p in paras if extract_two_clause(p)), None)
        if not pair or len(pair) < 10 or len(pair) > 40:
            continue
        conn.execute(
            "INSERT OR IGNORE INTO famous_lines(poem_id, line, source) VALUES (?,?,'auto')",
            (pid, pair),
        )
        n += 1
    auto = n - seeded
    print(f"  名句表: 种子 {seeded} + 自动补 {auto} = {n} 条（两句型标准）")


def annotate(conn):
    """单遍扫描正文：打意象标签 + 主题标签 + 填 calendar_map。"""
    # 意象词表
    names = list(SINGLE_IMAGERY) + list(COMPOUND_IMAGERY)
    for n in names:
        conn.execute("INSERT OR IGNORE INTO imagery(name) VALUES (?)", (n,))
    name_ids = {n: i for i, n in conn.execute("SELECT id, name FROM imagery")}

    # 主题词表（含四门 grp）
    grp_of = {n: grp for n, grp, *_ in THEME_RULES}
    theme_names = list(grp_of)
    for n in theme_names:
        conn.execute(
            "INSERT INTO themes(name, grp) VALUES (?,?) ON CONFLICT(name) DO UPDATE SET grp=excluded.grp",
            (n, grp_of[n]),
        )
    theme_ids = {n: i for i, n in conn.execute("SELECT id, name FROM themes")}

    poetry_cats = set(POETRY_CATEGORIES)
    cal_keys = [(kind, key, kws) for kind, m in CALENDAR_KEYWORDS.items() for key, kws in m.items()]
    cal_hits: dict[tuple, list[int]] = {}

    pi_rows = []
    pt_rows = []
    for pid, title, paras_json, cat in conn.execute("SELECT id, title, paragraphs, category FROM poems"):
        # 瘦身（SCHEMA 7）：body 列已删，正文由 paragraphs 还原（与 Kotlin Poem.body 同构）
        body = "\n".join(json.loads(paras_json))
        chars = set(body)
        hits = []
        for i, ch in enumerate(SINGLE_IMAGERY):
            negs = IMAGERY_NEG.get(ch)
            if negs:
                work = body
                for n in negs:
                    work = work.replace(n, "")
                if ch not in work:
                    continue
            elif ch not in chars:
                continue
            hits.append(ch)
        hits += [name for name, kws in COMPOUND_IMAGERY.items() if any(k in body for k in kws)]
        for h in hits:
            pi_rows.append((pid, name_ids[h]))
        if cat in poetry_cats:
            theme_hits = theme_hits_for(title, body)
            for t in theme_hits:
                pt_rows.append((pid, theme_ids[t]))
            for kind, key, kws in cal_keys:
                # D-088：命中门槛从「1 次」改为「≥2 次」。
                # 原实现只要正文出现一次关键词就入选，导致 93% 是偶然命中
                # （立春配《锦瑟》只因「望帝春心托杜鹃」出现一个「春」字）。
                # 现在要求：该节气的关键词在正文中**累计出现 ≥2 次**，
                # 或标题本身含节气名/物候词——才算「这首诗与这个节气有关」。
                hit_count = 0
                title_hit = False
                for k in kws:
                    if k in title:
                        title_hit = True
                    hit_count += body.count(k)
                ok = title_hit or hit_count >= 2
                if ok and len(cal_hits.get((kind, key), [])) < 20:
                    cal_hits.setdefault((kind, key), []).append(pid)

    conn.executemany("INSERT OR IGNORE INTO poem_imagery(poem_id, imagery_id) VALUES (?,?)", pi_rows)
    conn.executemany("INSERT OR IGNORE INTO poem_theme(poem_id, theme_id) VALUES (?,?)", pt_rows)

    # 节气/节日配诗池（D-018 遗留：池自 id 序抽取偏唐）——时代混合再截 20：
    # 全量候选按朝代分桶轮转抽 20 首，桶内保持 id 序；先秦「经典整类」 dni等比例自然进入。
    era_of = dict(conn.execute("SELECT id, IFNULL(era,'') FROM poems"))
    ERA_SEQ = ("先秦", "汉", "魏晋", "南北朝", "隋", "唐", "五代", "宋", "元", "明", "清")
    for (kind, key), ids in cal_hits.items():
        buckets: dict[str, list[int]] = {}
        for pid in ids:  # ids 天然 id 序（扫描序）
            buckets.setdefault(era_of.get(pid, ""), []).append(pid)
        order = [e for e in ERA_SEQ if e in buckets] + sorted(set(buckets) - set(ERA_SEQ))
        picked: list[int] = []
        idx = {e: 0 for e in order}
        while len(picked) < 20 and buckets:
            added = False
            for e in order:
                if idx[e] < len(buckets[e]):
                    picked.append(buckets[e][idx[e]])
                    idx[e] += 1
                    added = True
                    if len(picked) >= 20:
                        break
            if not added:
                break
        for pid in picked:
            conn.execute(
                "INSERT INTO calendar_map(kind, key, name, poem_id) VALUES (?,?,?,?)",
                (kind, key, key, pid),
            )


# ---------- 组装 ----------

CORE_SOURCES = [
    ("唐诗三百首", lambda ds: it_tang300(ds, tang_descs(ds))),
    ("千家诗", lambda ds: it_qianjiashi(ds)),
    ("宋词三百首", lambda ds: it_songci300(ds)),
    ("诗经", lambda ds: it_shijing(ds)),
    ("楚辞", lambda ds: it_chuci(ds)),
    ("五代词", lambda ds: it_wudai_ci(ds)),
    ("论语", lambda ds: it_chapters(ds, "论语/lunyu.json", "lunyu", "先秦")),
    ("四书五经", lambda ds: it_chapters(ds, "四书五经/mengzi.json", "sishu", "战国")),
    ("四书五经", lambda ds: it_chapters(ds, "四书五经/daxue.json", "sishu", "先秦")),
    ("四书五经", lambda ds: it_chapters(ds, "四书五经/zhongyong.json", "sishu", "先秦")),
    ("古文观止", lambda ds: it_guwen(ds)),
    ("古文补遗", lambda ds: it_guwen_extra(ds)),
    ("老子", lambda ds: it_laozi(ds)),
    ("古诗十九首", lambda ds: it_gushi19(ds)),
    ("庄子", lambda ds: it_zhuangzi(ds)),
    ("史记", lambda ds: it_shiji(ds)),
    ("世说新语", lambda ds: it_shishuo(ds)),
    ("幽梦影", lambda ds: it_youmengying(ds)),
    ("纳兰词", lambda ds: it_nalan(ds)),
    ("曹操诗集", lambda ds: it_caocao(ds)),
    ("蒙学补全", lambda ds: it_mengxue_extra(ds)),
    ("三字经", lambda ds: it_sanzijing(ds)),
    ("古诗源", lambda ds: it_gushiyuan(ds)),
    ("经史子扩容", lambda ds: it_jingzi11(ds)),
]


def it_jingzi11(dataset: Path):
    """经史子扩容（批11，D-033/D-034）：corpus/jingzi11_full.json（整本，D-034 用户拍板
    整本收录修订 D-010 选段制——有标点整理本 7 书 409 单元）+ corpus/jingzi11.json
    （选段：白文底本诸书 孙子13/韩非4/吕览3/管子1——整本断句候下批；同分类以整本为准，
    选段不再重复收录，循 D-010 不重复）。底本=殆知阁，verify_j11 校验环。"""
    full = load_json(REPO / "tools/datapack/corpus/jingzi11_full.json")
    full_cats = {a["category"] for a in full["pieces"]}
    # 批23（D-063）：这三本已整本入库（*_full.json），旧选段须跳过（D-010 不重复）
    full_cats |= {"guanzi", "lvshi", "hanfeizi"}
    for a in full["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", "先秦"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
        }
    sel = load_json(REPO / "tools/datapack/corpus/jingzi11.json")
    for a in sel["pieces"]:
        if a["category"] in full_cats:
            continue  # 整本已含（D-010 不重复）
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", "先秦"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
        }
    # 批23 三本白文挂账书补全（D-063）：维基文库**有标点**分页，替换旧选段。
    #  管子 76 篇 / 15.4 万字（原 1 段）· 吕氏春秋 160 篇 / 12.3 万字（原 3 段）·
    #  韩非子 55 篇 / 12.9 万字（原 4 段）。
    # 之前 D-042 判「吕览无标点参照本、断句不可靠」是只查了殆知阁；
    # 维基 `action=raw` 分页可逐篇取（世说/庄子/三本均验证成功），且有完整标点。
    # 三本整本入后，jingzi11.json 里的旧选段由下方 full_cats 逻辑自动跳过（同 category）。
    for fname in ("guanzi_full", "lvshi_full", "hanfeizi_full"):
        book = load_json(REPO / f"tools/datapack/corpus/{fname}.json")
        for a in book["pieces"]:
            yield {
                "category": a["category"], "title": a["title"], "author": a.get("author", ""),
                "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
                "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            }
    # 批25 诗话六本（D-067）：殆知阁诗藏有标点本，作为**独立书目**入库
    # （诗话是围绕诗的评论著作，不是「一诗一评点」结构）。
    # 人间词话 64 + 删稿 49 + 诗品 61 + 沧浪诗话 99 + 随园诗话 1730 + 二十四诗品 24 = 2,027 条 / 40 万字。
    sh = load_json(REPO / "tools/datapack/corpus/shihua_full.json")
    for a in sh["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批26 唐诗纪事整本（D-069）：宋·计有功，81 卷 / 848 条 / 50.3 万字，PD-old。
    # 作为**诗话类读物**入库，不做「按诗关联」——实测 2,397 条中仅 4 条可确定为本诗本事
    # （见 docs/research/TANGSHI-JISHI-EVAL.md）。
    tss = load_json(REPO / "tools/datapack/corpus/tangshi_jishi_full.json")
    for a in tss["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", "计有功"),
            "dynasty": a.get("dynasty", "宋"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批12 诗词补全（D-035）：阳春集→wudai_ci、全金元词→jinyuan_ci、
    # 全唐诗补编→tang_poem、元诗选→yuan_shi（殆知阁有标点整理本，shici12.py 切分）
    # 批13 诗词补全（D-037）：晚晴簃诗汇→qing_shi（清诗全本 2.29 万首）、
    # 近三百年名家词选→jinsanbai_ci、全唐五代词→tang_ci（殆知阁有标点整理本）
    s13 = load_json(REPO / "tools/datapack/corpus/shici13.json")
    for a in s13["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", "清"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    s13b = load_json(REPO / "tools/datapack/corpus/shici13b.json")
    for a in s13b["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", "清"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    s12 = load_json(REPO / "tools/datapack/corpus/shici12.json")
    for a in s12["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批15 乐府诗集（D-042）：郭茂倩百卷十二类，yuefu14.py v1 否决后 yuefu15.py 重析
    s14 = load_json(REPO / "tools/datapack/corpus/shici14.json")
    for a in s14["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批16 史记整本（D-043 R10）：130 卷有标点整理本（卷头锚+目录对齐+首句锚定补切 14 缺头卷；
    # 底本整卷缺：孝武本纪/赵世家/魏世家/陈涉世家，记档 D-043）
    sjf = load_json(REPO / "tools/datapack/corpus/shiji_full.json")
    for a in sjf["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批17 全唐诗补编（D-050）：殆知阁 tangbubian.txt 五编合本，按编配置缩进层确定性切分。
    # 1,485 首 / 13.9 万字 / 537 作者；与现库《全唐诗》正编查重后入库（补编性质=补缺，
    # 底本混入的正编已收篇目在解析阶段已丢弃）。
    tb = load_json(REPO / "tools/datapack/corpus/tangbubian_full.json")
    for a in tb["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", "唐"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批18 先秦汉魏晋南北朝诗（D-051）：逯钦立辑校 135 卷，缩进树 + 括号形态切分。
    # 5,436 首 / 54.3 万字 / 745 作者（原书称八百余人）；12 个朝代段（先秦→隋），
    # category=han_wei 已在日推精选池白名单内。
    xq = load_json(REPO / "tools/datapack/corpus/xianqin.json")
    for a in xq["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批20 列朝诗集（D-056）：清·钱谦益《列朝诗集》81 卷，殆知阁诗藏**有标点整理本**
    # （与批12/13 晚晴簃诗汇/元诗选/乐府诗集同一许可档）。15,476 首 / 148.9 万字 / 1,206 作者。
    # 补「明代诗歌」断层（此前明仅 56 篇）。category=liechao_shi，dynasty=明。
    # 注：Werneror/Poetry 的 22.8 万首明诗（MIT 但来源未声明）经用户拍板暂不采用（方案乙）。
    lc = load_json(REPO / "tools/datapack/corpus/liechao_shi.json")
    for a in lc["pieces"]:
        yield {
            "category": a["category"], "title": a["title"], "author": a.get("author", ""),
            "dynasty": a.get("dynasty", "明"), "paragraphs": a["paragraphs"],
            "section": a.get("section", ""), "chapter": a.get("chapter", ""),
            "brief": a.get("brief", ""),
        }
    # 批21 三本古文整本（D-057）：补「有卡无内容」的严重残缺书。
    # 三本底本均为殆知阁**有标点整理本**，体例规整，可确定性切分：
    #   淮南子（21 卷 21 篇 / 15.9 万字）—— 原仅 21 段选段
    #   国语（20 篇 / 8.8 万字）—— 原仅 20 段选段
    #   晏子春秋（215 章 / 5.3 万字）—— 原仅 7 段选段
    for fname in ("huainanzi_full", "guoyu_full", "yanzi_full"):
        book = load_json(REPO / f"tools/datapack/corpus/{fname}.json")
        for a in book["pieces"]:
            yield {
                "category": a["category"], "title": a["title"], "author": a.get("author", ""),
                "dynasty": a.get("dynasty", ""), "paragraphs": a["paragraphs"],
                "section": a.get("section", ""), "chapter": a.get("chapter", ""),
                "brief": a.get("brief", ""),
            }

FULL_EXTRA_SOURCES = [
    ("全唐诗", lambda ds, d: it_tang_song(ds, "poet.tang", "tang_poem", "唐", tang_descs(ds))),
    ("全宋诗", lambda ds, d: it_tang_song(ds, "poet.song", "song_poem", "宋", author_desc(ds, "authors.song.json"))),
    ("全宋词", lambda ds, d: it_ci(ds)),
    ("元曲", lambda ds, d: it_yuanqu(ds)),
    ("水墨唐诗", lambda ds, d: it_shuimotangshi(ds)),
]


def fill_popularity(conn, dataset: Path):
    """rank/ 搜索热度（百度/360/必应/谷歌之和）按 作者+标题 回填 popularity 列。
    批10 v5 修订（P0-3 全唐诗排序污染根治）：实测短题常用词的搜索热度是天文数字
    （"□和"22 亿、"句"6.2 亿、《看花》9 亿——词频不等于诗的热度），把李白/杜甫压出首屏。
    规则：残卷记号题（□/〔〕）、摘句题（句*）→ 负热度沉底（排在未回填 0 之后）；
    短题（实字 ≤2）热度不可信 → 弃用（归 0，随 id 序）；可信题热度封顶 500 万（仍保序）。"""
    import glob

    def title_trust(t: str) -> bool:
        if any(0xE000 <= ord(ch) <= 0xF8FF for ch in t):
            return False
        if any(k in t for k in ("□", "〔", "〕")):
            return False
        if t.startswith("句"):
            return False
        plain = "".join(ch for ch in t if "\u4e00" <= ch <= "\u9fff")
        if len(plain) <= 2:
            return False
        return True

    pop: dict[tuple[str, str], int] = {}
    for f in glob.glob(str(dataset / "rank" / "*" / "*.json")):
        try:
            for r in load_json(Path(f)):
                t, a = s(r.get("title", "")), s(r.get("author", ""))
                v = sum(int(r.get(k) or 0) for k in ("baidu", "so360", "bing", "google"))
                key = (t, a)
                if v > pop.get(key, 0):
                    pop[key] = v
        except Exception:
            continue
    names = dict(conn.execute("SELECT id, name FROM authors"))
    rows = []
    for pid, title, aid in conn.execute("SELECT id, title, author_id FROM poems"):
        v = pop.get((title, names.get(aid, "")))
        if not title_trust(title):
            rows.append((-1, pid))
        elif v:
            rows.append((min(v, 5_000_000), pid))
    conn.executemany("UPDATE poems SET popularity = ? WHERE id = ?", rows)
    top = conn.execute("SELECT title FROM poems ORDER BY popularity DESC LIMIT 5").fetchall()
    sunk = conn.execute("SELECT COUNT(*) FROM poems WHERE popularity = -1").fetchone()[0]
    print(f"  名气回填: {len(rows)} 首 | 沉底 {sunk} 首 | 热度Top5: {[t[0] for t in top]}")


def build(db_path: Path, dataset: Path, label: str, full: bool, fts: bool = True):
    db = Db(db_path)
    for name, fn in CORE_SOURCES:
        n = 0
        for rec in fn(dataset):
            if db.poem(rec):
                n += 1
        print(f"  [{label}] {name}: {n} 条")
    if full:
        for name, fn in FULL_EXTRA_SOURCES:
            n = 0
            for rec in fn(dataset, None):
                if db.poem(rec):
                    n += 1
                if n % 20000 == 0 and n:
                    print(f"  [{label}] {name}: {n} …", flush=True)
            print(f"  [{label}] {name}: {n} 条")
    t0 = time.time()
    fill_birth_death(db.conn)
    backfill_era(db.conn)
    fill_genre(db.conn)
    apply_text_overrides(db.conn)
    if full:
        fill_popularity(db.conn, dataset)
        smooth_grouped_popularity(db.conn)  # 必须在名气回填之后（热度为 0 时无组可合）
    fill_famous_lines(db.conn)
    fill_anthology(db.conn)   # D-079 名篇标记（必须早于 annotate？不依赖，放此即可）
    annotate(db.conn)
    fill_annotations(db.conn)
    # D-110：诗话引诗 → 原诗评点（必须在 fill_annotations 之后，它先清空表）
    fill_shihua_annotations(db.conn)
    print(f"  [{label}] 意象打标 + 节气节日配诗完成（{time.time()-t0:.0f}s）："
          f"意象 {db.conn.execute('SELECT count(*) FROM imagery').fetchone()[0]} 类，"
          f"配诗键 {db.conn.execute('SELECT count(DISTINCT key) FROM calendar_map').fetchone()[0]} 个")
    db.finish(label, fts=fts)
    total = sum(db.counts.values())
    print(f"  [{label}] 合计 {total} 条，重出剔除 {sum(db.dups.values())} 条 -> {db_path}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dataset", required=True, type=Path, help="chinese-poetry 克隆目录")
    ap.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[2])
    ap.add_argument("--font", type=Path, default=Path("C:/Work/scratch/fonts/wenkai.ttf"),
                    help="文楷原始字体（取 cmap 做字形门闩）")
    ap.add_argument("--unihan", type=Path, default=Path("C:/Work/scratch/fonts/Unihan.zip"),
                    help="Unihan.zip（变体映射）")
    # D-078 数据域：同一套管线产出不同数据包，为将来第二个 App 复用做准备
    ap.add_argument("--domain", choices=["all", "poetry", "prose"], default="all",
                    help="数据域：all=全部（当前默认）；poetry=仅诗词（含诗话）；"
                         "prose=仅古文 9 本。用于产出独立数据包，不影响现有构建。")
    args = ap.parse_args()

    global PROSE_DOMAIN
    PROSE_DOMAIN = args.domain
    if args.domain != "all":
        print(f"== 数据域过滤: --domain {args.domain} ==")
        print(f"   古文保留 {len(PROSE_CATS)} 本: {', '.join(sorted(PROSE_CATS))}")
        print(f"   已移除 {len(PROSE_REMOVED)} 本: {', '.join(sorted(PROSE_REMOVED))}")


    if args.font.exists() and args.unihan.exists():
        load_glyph_gate(args.font, args.unihan)
    else:
        print("  ⚠️ 字形门闩未启用（字体或 Unihan 缺失），缺字将原样保留")

    core_out = args.repo / "build-datapack/jigu-core.db"
    full_out = args.repo / "build-datapack/jigu-full.db"
    zip_out = args.repo / "app/src/main/assets/data/jigu.zip"

    print("== 精选库（本地质检用，不进 assets）==")
    build(core_out, args.dataset, "core", full=False)
    # D-058：全量库也建 FTS（unicode61 只索引 title+author，实测 +35MB 可接受）
    # —— 此前 fts=False 导致 App 内 FTS 永远 0 命中、只走 LIKE 全表扫描（250ms+）。
    print("== 全量库（App 随包，含 FTS）==")
    build(full_out, args.dataset, "full", full=True, fts=True)

    # 全量库压缩后作为 App 唯一随包数据（App 首启解压到内部存储）
    import zipfile
    zip_out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(zip_out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.write(full_out, "jigu.db")
    # 版本清单：App 从这里读版本号（杜绝 Kotlin 侧硬编码版本与管线脱节的整类 bug）
    # D-108：顺带写入解压后体积（db_mb）——首启进度文案「解压约 N MB」改读它，
    # 不再硬编码 700MB（实际 ~303MB，每次数据批都会漂）。
    version_json = zip_out.parent / "version.json"
    version_json.write_text(
        json.dumps(
            {
                "data_version": DATA_VERSION,
                "schema_version": SCHEMA_VERSION,
                "db_mb": round(full_out.stat().st_size / 1e6),
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )
    print(f"== 打包 {full_out.stat().st_size/1e6:.0f}MB -> {zip_out} ({zip_out.stat().st_size/1e6:.0f}MB) ==")


if __name__ == "__main__":
    sys.exit(main())















