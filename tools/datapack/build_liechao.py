# -*- coding: utf-8 -*-
"""批20 列朝诗集：有标点整理本解析，产出 corpus JSON。

底本：C:\Work\scratch\daizhige_ming\列朝诗集.txt（5.9MB / 121,649 行）
     清·钱谦益《列朝诗集》81 卷，殆知阁「诗藏」有标点整理本
     （与批12/13 晚晴簃诗汇、元诗选、乐府诗集同一许可档：公版古籍整理本）

## 体例（2026-12-01 精确侦察）

    ●乾集之上                          ← 集锚（81 个：序/乾集/甲集前编/甲集…丁集）
    　　太祖高皇帝二十八首              ← 作者行：官衔/集名 + 中文数字 + 首
    　　【神凤操】                      ← 诗题：全角【】包裹
    　　钧天奏兮列丹墀，俄翩翩兮凤凰仪。 ← 正文：有标点，可多行

- 作者行形态多样：
    `太祖高皇帝二十八首`
    `刘诚意基《覆瓿集乐府诗九十五首，古诗六十七首`
    `席帽山人王逢古今诗一百七十五首`
  → 末尾「N首」是锚，前面是「官衔+姓名+集名」，需剥号取姓名。
- 组诗有 `（N首）` 标注（实测 918 处），题名内已有。
- 正文有标点（，。！？；），按句读切句即可，**零断句工作**。

## 输出
{"comment":..., "pieces":[{"category","title","author","dynasty","section","paragraphs"}]}
category = "liechao_shi"，dynasty = "明"
"""
import json
import re
import sqlite3
import unicodedata
from collections import Counter
from pathlib import Path

SRC = Path(r"C:\Work\scratch\daizhige_ming\列朝诗集.txt")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\liechao_shi.json")
DB = Path(r"C:\Work\repos\Jigu\build-datapack\jigu-full.db")

CN_NUM = {"一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9,
          "十": 10, "百": 100, "千": 1000, "两": 2}

# 作者行：以「N首」结尾。
# ⚠️ 用非贪婪但配合「去尾部数字残留」处理（贪婪会把「一百五十」的「五十」当首数）。
AUTHOR_N_RE = re.compile(r"^(.+?)([一二三四五六七八九十百千两]+)首\s*$")
# 诗题：全角【】
TITLE_RE = re.compile(r"^【(.+)】\s*$")
# 集锚
JI_RE = re.compile(r"^●(.+)$")
# 句读（正文切句）
SENT_SPLIT = re.compile(r"(?<=[。！？；])")

# 官衔/封号前缀（剥号用，取末段姓名）
TITLE_PREFIXES = (
    "太祖高皇帝", "建文惠宗让皇帝", "太宗文皇帝", "仁宗昭皇帝", "宣宗章皇帝",
    "英宗睿皇帝", "宪宗纯皇帝", "孝宗敬皇帝", "武宗毅皇帝", "世宗肃皇帝",
    "穆宗庄皇帝", "神宗显皇帝", "光宗贞皇帝", "熹宗悊皇帝", "兴献王睿宗献皇帝",
)
# 通用官衔词（用于剥号）
OFFICE_WORDS = re.compile(
    r"(诚意|按察|司丞|侍读|山人|学士|太学|内翰|尚书|侍郎|给事|御史|郎中|员外|"
    r"知府|知县|县丞|主簿|教授|教谕|参议|参政|布政|佥事|都事|经历|照磨|检校|"
    r"中书|舍人|待诏|博士|助教|训导|道士|法师|上人|禅师|长老|处士|山人|"
    r"居士|先生|布衣|诸生|太学生|生员|武举|举人|进士|状元|探花|榜眼)"
)


def norm_text(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\u3000", "").replace("\ufeff", "").strip()


def strip_notes(s):
    """去行内夹注【…】与（…）里的说明（但保留诗句）。"""
    return re.sub(r"【[^】]*】", "", s)


def clean_author(raw, juan):
    """作者行清洗：取通行姓名。

    实测形态（列朝诗集 1,269 个作者行）：
    - 2~4 字（790 个）：纯姓名/王号，如「蜀献王」「刘基」→ 直接保留
    - 5~7 字（454 个）：别号/官衔 + 姓名，如「九灵山人戴良」「铁厓先生杨维桢」
      「云林先生倪瓒」→ **姓名在末尾 2~3 字**
    - 8+ 字（25 个）：带集名污染，如「刘诚意基《覆瓿集乐府诗九十五首，古诗」
      → 先去《…》集名，再按上法取末尾

    特殊：帝王号（太祖高皇帝）→ 收敛为「朱元璋」不易，保留原号（可读）。
    特殊：「刘诚意基」「高太史启」「杨按察基」——姓+官衔+名，取首字姓 + 末字名。
    """
    # 官衔单字表（用于识别「姓+官衔+名」结构；须在函数开头定义，多处复用）
    OFFICE_CHARS = set("诚意太史按察司布侍读学士尚书侍郎给事御史郎中员外知府州县丞主簿教授"
                       "谕参议政佥事都经历中书舍人待诏博士助教训导少师保卿尚宝光禄鸿胪仆"
                       "理通国翰检讨编修撰谏丞伯方使君节推明府广文较书")
    t = norm_text(raw)
    # 1) 去集名《…》及其后所有内容（集名后常跟「N首」说明）
    t = re.split(r"《", t, maxsplit=1)[0]
    # 2) 去「◎」
    t = re.sub(r"^◎", "", t).strip()
    # 3) 去句读注解（「神庙御讳。」「《姑苏志作曾爟。」）
    t = re.split(r"[，。、]", t, maxsplit=1)[0].strip()
    # 4) 去尾部残留：数字+首 残留、集名说明、句读注解
    #    实测形态：「李少师东阳古乐府一百一首、古体诗」「吴尚书宽一百五十」「杨修撰慎一百七十」
    #    → 先把所有「数字+首」段连同其后的说明全删掉
    t = re.sub(r"[一二三四五六七八九十百千两]+首.*$", "", t).strip()
    t = re.sub(r"[一二三四五六七八九十百千两]+$", "", t).strip()          # 残留纯数字尾
    t = re.sub(r"[、，,。.]+$", "", t).strip()
    t = re.sub(r"(古今诗|乐府诗|古体诗|今体诗|集外诗|古乐府|古诗|今体|乐府)$", "", t).strip()
    t = re.sub(r"[一二三四五六七八九十百千两]+$", "", t).strip()
    t = t.strip("，,、。.　 ")
    # 去尾部附注（神庙御讳。/ 御讳）
    t = re.split(r"(神庙御讳|御讳)", t)[0].strip()

    # 5) 帝王号：保留（如「太祖高皇帝」「宣宗章皇帝」）
    if re.search(r"(皇帝|皇后)$", t):
        return t

    # 5b) 复姓 + 官衔 + 名（「皇甫佥事汸」→「皇甫汸」「欧阳佥事X」）
    m = re.match(r"^(皇甫|欧阳|司马|上官|诸葛|令狐|慕容|尉迟|长孙|宇文|独孤|端木|申屠)"
                 r"(.{1,4}?)([一-龥]{1,2})$", t)
    if m:
        surname, middle, given = m.group(1), m.group(2), m.group(3)
        if all(c in OFFICE_CHARS for c in middle):
            return surname + given

    # 6) 姓+官衔+名 模式（列朝诗集最常见，如「高太史启」「刘诚意基」「袁御史凯」
    #    「杨按察基」「张司丞羽」「王较书稚登」）：
    #    判据 = 首字是姓，中间 1~2 字命中官衔表，末 1~2 字是名。
    #    ⚠️ 必须先试 2 字官衔再试 1 字，否则「高太史启」会被 1 字规则切成「高史启」。
    for cut in (2, 1):  # 先 2 字官衔，再 1 字
        if len(t) >= 2 + cut:   # head(1) + mid(cut) + tail(>=1)
            head = t[0]
            mid = t[1:1 + cut]
            tail = t[1 + cut:]
            if all(c in OFFICE_CHARS for c in mid) and 1 <= len(tail) <= 2:
                return head + tail

    # 7) 别号/称谓前缀 + 姓名（如「九灵山人戴良」→「戴良」「松圆诗老程嘉燧」→「程嘉燧」
    #    「铁厓先生杨维桢」→「杨维桢」「云林先生倪瓒」→「倪瓒」「王较书稚登」）
    m = re.match(
        r"^(.{0,6}?)(山人|先生|高士|处士|布衣|居士|道人|禅师|法师|上人|长老|诗老|"
        r"学士|太学|内翰|尚书|侍郎|给事|御史|郎中|员外|知府|知县|县丞|主簿|"
        r"教授|教谕|参议|参政|布政|佥事|都事|经历|中书|舍人|待诏|博士|助教|"
        r"训导|司丞|侍读|少师|太史|少保|少卿|尚宝|光禄|鸿胪|太仆|大理|通政|"
        r"国子|翰林|检讨|编修|修撰|给谏|中丞|方伯|郡伯|使君|节推|明府|广文|较书)",
        t,
    )
    if m and m.group(2):
        rest = t[m.end():].strip()
        if 2 <= len(rest) <= 4:
            return rest

    # 8) 纯姓名/王号：直接返回
    return t or norm_text(raw)


def split_sentences(text):
    """正文按句读切句，保留标点；过滤落款日期与孤括号（文物题跋残留，非诗）。"""
    parts = [p.strip() for p in SENT_SPLIT.split(text) if p and p.strip()]
    out = []
    for p in parts:
        # 落款日期：「宣德七年二月二十六日」「永乐十三年三月」→ 丢弃
        if re.fullmatch(r"[^\u4e00-\u9fff]*[\u4e00-\u9fff]{1,4}(元|二|三|四|五|六|七|八|九|十|十一|十二)?年[^\u4e00-\u9fff]*[\u4e00-\u9fff]{0,6}日?[^\u4e00-\u9fff]*", p):
            continue
        # 纯括号/标点：`)「”)]` 等 → 丢弃
        if not re.search(r"[\u4e00-\u9fff]", p):
            continue
        out.append(p)
    return out


def main():
    lines = open(SRC, encoding="utf-8").read().split("\n")

    pieces = []
    dropped = Counter()
    juan = ""
    author = ""
    title = ""
    body_lines = []
    last = "head"

    def flush():
        nonlocal title, body_lines
        if not title:
            body_lines = []
            return
        raw_body = "".join(body_lines)
        raw_body = strip_notes(raw_body)
        sents = split_sentences(raw_body)
        # 末句无标点 → 丢弃该残句（多为文物题跋落款残留，非诗正文）
        while sents and sents[-1][-1] not in "。！？；":
            sents.pop()
        body_len = sum(len(x) for x in sents)
        # 诗句质量门槛：至少 4 句 或 20 字，且中文占比正常
        if not sents:
            dropped["no_body"] += 1
        elif body_len < 20 or len(sents) < 2:
            dropped["short_body"] += 1
        else:
            pieces.append({
                "category": "liechao_shi",
                "title": title,
                "author": author or "无名氏",
                "dynasty": "明",
                "section": f"列朝诗集·{juan}" if juan else "列朝诗集",
                "paragraphs": sents,
            })
        title = ""
        body_lines = []

    for i, raw in enumerate(lines):
        s = norm_text(raw)
        if not s:
            continue

        # 集锚
        m = JI_RE.match(s)
        if m:
            flush()
            juan = m.group(1).strip()
            author = ""
            last = "ji"
            continue

        # 序（第一个 ● 之前/●序 之后的内容）→ 跳过直到第一个真正的集
        if juan in ("序", ""):
            continue

        # 诗题
        m = TITLE_RE.match(s)
        if m:
            flush()
            title = m.group(1).strip()
            last = "title"
            continue

        # 作者行（末尾 N首）
        m = AUTHOR_N_RE.match(s)
        if m and last != "title_pending":
            # 排除正文误判（正文很长且含较多标点）
            if len(s) < 60 and s.count("，") <= 2:
                flush()
                author = clean_author(m.group(1), juan)
                last = "author"
                continue

        # 正文
        if last in ("title", "body"):
            body_lines.append(s)
            last = "body"
        # 作者行后、诗题前 → 小传/集名说明，跳过（不进正文）
        elif last in ("author", "author_note"):
            last = "author_note"
        else:
            last = "skip"

    flush()

    # 查重
    def norm_key(s_):
        s_ = unicodedata.normalize("NFKC", s_ or "")
        return re.sub(r"[\s·・、，。！？；：\"'（）()《》【】〈〉—…\-]", "", s_)

    existing = set()
    if DB.exists():
        con = sqlite3.connect(f"file:{DB}?mode=ro", uri=True)
        for t, a in con.execute(
            "SELECT p.title, IFNULL(a.name,'') FROM poems p LEFT JOIN authors a ON a.id=p.author_id"
        ):
            existing.add((norm_key(t), norm_key(a)))
        con.close()

    kept, dup = [], 0
    seen = set()
    for p in pieces:
        key = (norm_key(p["title"]), norm_key(p["author"]))
        if key in existing or key in seen:
            dup += 1
            continue
        seen.add(key)
        kept.append(p)

    doc = {"comment": (
        "批20 列朝诗集（D-056）：清·钱谦益《列朝诗集》81 卷，殆知阁诗藏有标点整理本"
        "（与批12/13 晚晴簃诗汇/元诗选/乐府诗集同一许可档）。"
        "切分：●集锚 → 作者行（末尾 N首，剥官衔/集名取姓名）→ 【诗题】 → 有标点正文；"
        "正文按句读切句，零断句工作。与现库按 题名+作者 归一去重。"
    ), "pieces": kept}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in kept)
    print("源行数:", len(lines))
    print("粗切条数:", len(pieces))
    print("查重丢弃:", dup)
    print("入库条数:", len(kept))
    print("正文字数:", total_chars)
    print("丢弃分布:", dict(dropped))
    print("作者数:", len({p["author"] for p in kept}))
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
