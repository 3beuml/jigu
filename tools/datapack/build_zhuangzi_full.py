# -*- coding: utf-8 -*-
"""批22 庄子全本：维基文库 33 篇，替换旧 19 篇（道藏底本有 2.58% 脱文）。

底本：C:\Work\scratch\shishuo_zhuangzi_src\zhuangzi_body_final.json
     维基文库《莊子》33 篇分页，**33/33 页 {{Textquality|100%}} 校对标记**，PD-old。

## 为什么要替换（D-061）
现库 19 篇底本是道藏 `庄子.txt`，与维基逐篇比对实测：
- 平均相似度 0.9688，**维基独有 893 字 / 34,619 字 = 2.58%（旧底本脱文）**
- 举例（刻意篇）：道藏「修为[]已矣」→ 维基「修为而已矣」；「就[]泽」→「就薮泽」
继续用旧底本 = 把 2.58% 的漏字带进 App。

## 体例
维基 JSON: {篇名(繁体): [段落...]}
- 篇名需转简体（如 逍遙遊→逍遥游）
- 正文是段落数组，每段已是完整段落（有标点）
- 33 篇：内 7 + 外 15 + 杂 11

## 输出
category="zhuangzi", dynasty="先秦", title="庄子·篇名", section 按内/外/杂篇
"""
import json
import re
import unicodedata
from pathlib import Path

SRC = Path(r"C:\Work\scratch\shishuo_zhuangzi_src\zhuangzi_body_final.json")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\zhuangzi_full.json")

# 篇名繁简映射（维基是繁体，现库/UI 要简体）
T2S = {
    "逍遙遊": "逍遥游", "齊物論": "齐物论", "養生主": "养生主", "人間世": "人间世",
    "德充符": "德充符", "大宗師": "大宗师", "應帝王": "应帝王",
    "駢拇": "骈拇", "馬蹄": "马蹄", "胠篋": "胠箧", "在宥": "在宥", "天地": "天地",
    "天道": "天道", "天運": "天运", "刻意": "刻意", "繕性": "缮性", "秋水": "秋水",
    "至樂": "至乐", "達生": "达生", "山木": "山木", "田子方": "田子方",
    "知北遊": "知北游",
    "庚桑楚": "庚桑楚", "徐無鬼": "徐无鬼", "則陽": "则阳", "外物": "外物",
    "寓言": "寓言", "讓王": "让王", "盜跖": "盗跖", "說劍": "说剑",
    "漁父": "渔父", "列禦寇": "列御寇", "天下": "天下",
}

# 内篇 7 / 外篇 15 / 杂篇 11（按篇序）
NEI = ["逍遥游", "齐物论", "养生主", "人间世", "德充符", "大宗师", "应帝王"]
WAI = ["骈拇", "马蹄", "胠箧", "在宥", "天地", "天道", "天运", "刻意", "缮性",
       "秋水", "至乐", "达生", "山木", "田子方", "知北游"]
ZA = ["庚桑楚", "徐无鬼", "则阳", "外物", "寓言", "让王", "盗跖", "说剑",
      "渔父", "列御寇", "天下"]


def norm_text(s):
    s = unicodedata.normalize("NFKC", s or "")
    return s.replace("\u3000", "").replace("\ufeff", "").strip()


# 异体字归一表（维基底本常用 → 通行简体；实测仅 23 处，但影响搜索与显示一致性）
VARIANT_MAP = str.maketrans({
    "鼔": "鼓", "辤": "辞", "疎": "疏", "戸": "户", "徧": "遍",
    "筭": "算", "隄": "堤", "煑": "煮", "牀": "床", "眞": "真",
    "竝": "并", "敎": "教", "旣": "既", "飮": "饮", "昬": "昏",
    "觧": "解", "弔": "吊",
})

# 繁转简（维基是繁体，App 全库简体；用 build.py 同款 opencc）
try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def _t2s_base(x: str) -> str:
        return _cc.convert(x)
except Exception:  # 兜底：不转（会有繁体残留，但不丢字）
    def _t2s_base(x: str) -> str:
        return x
    print("⚠️ opencc 不可用，正文未繁转简")


def t2s(x: str) -> str:
    """繁转简 + 异体字归一（opencc t2s 不处理 鼔/辤/疎 这类异体）。"""
    return _t2s_base(x).translate(VARIANT_MAP)


def clean_para(s):
    """段落清洗：剥维基 markup 残留、去多余空白。"""
    s = norm_text(s)
    # 剥 HTML 注释与 wiki 模板残留
    s = re.sub(r"<!--.*?-->", "", s)
    s = re.sub(r"\{\{[^{}]*\}\}", "", s)
    s = re.sub(r"<[^>]+>", "", s)
    # 全角括号注释保留（是原文的一部分）
    return s.strip()


def split_paragraphs(raw):
    """维基原文用双换行分段；按此拆段（分段是 D-046 R8 段落目录的前提）。"""
    if isinstance(raw, list):
        chunks = []
        for x in raw:
            chunks.extend(re.split(r"\n{2,}", str(x)))
    else:
        chunks = re.split(r"\n{2,}", str(raw))
    out = []
    for c in chunks:
        c = clean_para(c)
        if c and re.search(r"[\u4e00-\u9fff]", c):
            out.append(t2s(c))
    return out


def main():
    data = json.load(open(SRC, encoding="utf-8"))

    pieces = []
    missing = []

    # 按标准篇序输出（保证内/外/杂顺序）
    ordered = [(n, "内篇") for n in NEI] + [(n, "外篇") for n in WAI] + [(n, "杂篇") for n in ZA]

    for name_s, part in ordered:
        # 找维基里的繁体 key
        wkey = None
        for k in data:
            if T2S.get(k) == name_s or k == name_s:
                wkey = k
                break
        if not wkey:
            missing.append(name_s)
            continue
        body = data[wkey]
        paras = split_paragraphs(body)
        total = sum(len(p) for p in paras)
        if total < 50:
            missing.append(f"{name_s}(内容过短)")
            continue
        pieces.append({
            "category": "zhuangzi",
            "title": f"庄子·{name_s}",
            "author": "庄周",
            "dynasty": "先秦",
            "section": f"庄子·{part}",
            "paragraphs": paras,
        })

    doc = {"comment": (
        "批22 庄子全本（D-061）：维基文库《莊子》33 篇（内7+外15+杂11），PD-old，"
        "33/33 页 100% 校对标记。**替换旧 19 篇道藏底本**——旧本经逐篇 difflib 实测"
        "有 2.58% 系统性脱文（893/34,619 字），如「修为而已矣」漏「而」、「就薮泽」漏「薮」。"
        "篇名繁转简；正文按段落保留，剥 wiki markup。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("篇数:", len(pieces))
    print("正文字数:", total_chars)
    print("总段数:", sum(len(p["paragraphs"]) for p in pieces))
    print("缺失:", missing if missing else "无（33 篇齐）")
    from collections import Counter
    print("分部:", dict(Counter(p["section"] for p in pieces)))
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
