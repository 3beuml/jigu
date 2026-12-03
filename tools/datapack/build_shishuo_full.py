# -*- coding: utf-8 -*-
"""批22 世说新语全本：维基文库 36 门 1,130 则，替换旧 140 则。

底本：C:\Work\scratch\shishuo_zhuangzi_src\shishuo_body_final.json
     维基文库《世說新語》36 门分页，PD-old。
     实测 1,130 则（36 门逐门条数与传世本 0 偏差），正文 61,514 字。

## 体例
维基 JSON: {"德行": ["则1", "则2", ...], "言语": [...], ...}
- 门名 36 门（德行/言语/政事/文学/方正…）
- 每门一个数组，每个元素是一则（已带标点）
- 刘孝标注已单独剥离（shishuo_notes_final.json），本批不用

## 输出
category="shishuo", dynasty="南朝宋", title="世说新语·德行·其一"（门+序号）
section="世说新语·德行"
"""
import json
import re
import unicodedata
from collections import Counter
from pathlib import Path

SRC = Path(r"C:\Work\scratch\shishuo_zhuangzi_src\shishuo_body_final.json")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\shishuo_full.json")

# 36 门的繁简映射（维基可能用繁体门名；含异体字兜底）
GATE_T2S = {
    "德行": "德行", "言語": "言语", "政事": "政事", "文學": "文学",
    "方正": "方正", "雅量": "雅量", "識鑒": "识鉴", "賞譽": "赏誉",
    "品藻": "品藻", "規箴": "规箴", "捷悟": "捷悟", "夙惠": "夙惠",
    "豪爽": "豪爽", "容止": "容止", "自新": "自新", "企羨": "企羡",
    "傷逝": "伤逝", "棲逸": "栖逸", "賢媛": "贤媛", "術解": "术解",
    "巧蓺": "巧艺", "巧藝": "巧艺", "巧艺": "巧艺",        # 蓺/藝 异体
    "寵禮": "宠礼", "任誕": "任诞", "簡傲": "简傲",
    "排調": "排调", "輕詆": "轻诋", "假譎": "假谲", "黜免": "黜免",
    "儉嗇": "俭啬", "汰侈": "汰侈", "忿狷": "忿狷", "讒險": "谗险",
    "尤悔": "尤悔", "紕漏": "纰漏", "惑溺": "惑溺",
    "仇隟": "仇隙", "仇隙": "仇隙",                        # 隟/隙 异体
}

CN_ORD = ["一", "二", "三", "四", "五", "六", "七", "八", "九", "十",
          "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十"]


def cn_num(n):
    """1..99 → 中文数字（用于「其一」…「其一百三十」）"""
    if n <= 20:
        return CN_ORD[n - 1]
    if n < 100:
        tens, ones = divmod(n, 10)
        s = (CN_ORD[tens - 1] if tens > 1 else "") + "十"
        return s + (CN_ORD[ones - 1] if ones else "")
    hundreds, rest = divmod(n, 100)
    s = CN_ORD[hundreds - 1] + "百"
    return s + (cn_num(rest) if rest else "")


# 异体字归一表（维基底本常用 → 通行简体；实测仅 31 处）
VARIANT_MAP = str.maketrans({
    "鼔": "鼓", "辤": "辞", "疎": "疏", "戸": "户", "徧": "遍",
    "筭": "算", "隄": "堤", "煑": "煮", "牀": "床", "眞": "真",
    "竝": "并", "敎": "教", "旣": "既", "飮": "饮", "昬": "昏",
    "觧": "解", "弔": "吊",
})

try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def _t2s_base(x): return _cc.convert(x)
except Exception:
    def _t2s_base(x): return x
    print("⚠️ opencc 不可用")


def t2s(x: str) -> str:
    """繁转简 + 异体字归一（opencc t2s 不处理 疎/戸/辤 这类异体）。"""
    return _t2s_base(x).translate(VARIANT_MAP)


def norm_text(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\u3000", "").replace("\ufeff", "").strip()


def clean_item(s):
    s = norm_text(s)
    s = re.sub(r"<!--.*?-->", "", s)
    s = re.sub(r"\{\{[^{}]*\}\}", "", s)
    s = re.sub(r"<[^>]+>", "", s)
    s = re.sub(r"\n+", "", s)
    return t2s(s.strip())


def main():
    data = json.load(open(SRC, encoding="utf-8"))

    pieces = []
    gate_stats = {}

    for gate_raw, items in data.items():
        gate = GATE_T2S.get(gate_raw, t2s(gate_raw))
        if not isinstance(items, list):
            items = [items]
        n = 0
        for raw in items:
            text = clean_item(raw)
            if not text or not re.search(r"[\u4e00-\u9fff]", text):
                continue
            if len(text) < 8:      # 过短的残条丢弃
                continue
            n += 1
            pieces.append({
                "category": "shishuo",
                "title": f"世说新语·{gate}·其{cn_num(n)}",
                "author": "刘义庆",
                "dynasty": "南朝宋",
                "section": f"世说新语·{gate}",
                "paragraphs": [text],
            })
        gate_stats[gate] = n

    doc = {"comment": (
        "批22 世说新语全本（D-062）：维基文库《世說新語》36 门分页，PD-old。"
        "实测 1,130 则（逐门条数与传世本 0 偏差），繁转简、剥 wiki markup。"
        "**替换旧 140 则**（旧的 2 则门归类错误：术解其二/其三实属巧艺门）。"
        "刘孝标注未取（维基另有独立标注数据，未来「注释」维度可用）。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("总则数:", len(pieces))
    print("正文字数:", total_chars)
    print("门数:", len(gate_stats))
    print("逐门:", gate_stats)
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
