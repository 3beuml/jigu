# -*- coding: utf-8 -*-
"""批23 韩非子全本：维基文库 55 篇，替换旧 4 段选段。

底本：C:\Work\scratch\wikisource_src\韓非子.json（80 子页已下载）
     维基文库《韓非子》，PD-old，**有标点**（实测解老 581 逗号、五蠹 439）。

## 结构（2026-12-03 实测）
- 80 个子页中：**22 个是「卷N」编号目录页**（韓非子/01、/02…，cjk<100，跳过）
- **58 个是真篇页**（韓非子/解老、/五蠹、/十過…，cjk 数百~六千）
- 正文带 header 模板 → 需剥；篇内用 `==小节==` 或空行分段

## 输出
category="hanfeizi", dynasty="战国", title="韩非子·篇名", section="韩非子"
"""
import json
import re
import unicodedata
from pathlib import Path

SRC = Path(r"C:\Work\scratch\wikisource_src\韓非子.json")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\hanfeizi_full.json")

# 韩非子 55 篇标准篇目（维基子页用繁体篇名；这是校验清单）
CANON = [
    "初見秦", "存韓", "難言", "愛臣", "主道", "有度", "二柄", "揚權", "八姦",
    "十過", "孤憤", "說難", "和氏", "姦劫弒臣", "亡徵", "三守", "備內", "南面",
    "飾邪", "解老", "喻老", "說林上", "說林下", "觀行", "安危", "守道", "用人",
    "功名", "大體", "內儲說上七術", "內儲說下六微", "外儲說左上", "外儲說左下",
    "外儲說右上", "外儲說右下", "難一", "難二", "難三", "難四", "難勢", "問辯",
    "問田", "定法", "說疑", "詭使", "六反", "八說", "八經", "五蠹", "顯學",
    "忠孝", "人主", "飭令", "心度", "制分",
]

# 异体字归一（同庄子/世说）
VARIANT_MAP = str.maketrans({
    "鼔": "鼓", "辤": "辞", "疎": "疏", "戸": "户", "徧": "遍",
    "筭": "算", "隄": "堤", "煑": "煮", "牀": "床", "眞": "真",
    "竝": "并", "敎": "教", "旣": "既", "飮": "饮", "昬": "昏",
    "觧": "解", "弔": "吊", "姦": "奸", "弒": "弑",
})

try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def _base(x): return _cc.convert(x)
except Exception:
    def _base(x): return x
    print("⚠️ opencc 不可用")


def t2s(x: str) -> str:
    return _base(x).translate(VARIANT_MAP)


def strip_markup(t: str) -> str:
    """剥维基 markup：header 模板、HTML 注释、链接、粗斜体。"""
    t = re.sub(r"<!--.*?-->", "", t, flags=re.S)
    # 模板（可能跨行）——只剥不嵌套的 {{...}}
    for _ in range(3):
        t = re.sub(r"\{\{[^{}]*\}\}", "", t)
    t = re.sub(r"<[^>]+>", "", t)
    t = re.sub(r"\[\[([^\]|]*\|)?([^\]]*)\]\]", r"\2", t)
    t = re.sub(r"'''?", "", t)
    # 标题行 ==X== / ===X===
    t = re.sub(r"^=+\s*(.*?)\s*=+\s*$", r"【\1】", t, flags=re.M)
    return t


def split_paras(text: str) -> list[str]:
    """分段：按空行拆；【小节】标题单独成段保留。"""
    chunks = re.split(r"\n\s*\n", text)
    out = []
    for c in chunks:
        c = c.strip()
        if not c:
            continue
        # 段内单换行 → 去掉（古籍排版）
        c = re.sub(r"\n+", "", c)
        c = t2s(c).strip()
        if c and re.search(r"[\u4e00-\u9fff]", c):
            out.append(c)
    return out


def main():
    data = json.load(open(SRC, encoding="utf-8"))

    pieces = []
    used = set()

    # 只为标准篇目生成（跳过卷目录页、未列入的）
    for canon in CANON:
        # 找匹配的维基页（篇名可能带繁体/异体）
        wkey = None
        for title, raw in data.items():
            sub = title.split("/", 1)[1] if "/" in title else title
            if sub == canon or t2s(sub) == t2s(canon):
                wkey = title
                break
        if not wkey:
            print(f"  ⚠️ 未找到篇: {canon}")
            continue
        paras = split_paras(strip_markup(data[wkey]))
        total = sum(len(p) for p in paras)
        if total < 100:
            print(f"  ⚠️ 内容过短跳过: {canon} ({total} 字)")
            continue
        used.add(wkey)
        pieces.append({
            "category": "hanfeizi",
            "title": f"韩非子·{t2s(canon)}",
            "author": "韩非",
            "dynasty": "战国",
            "section": "韩非子",
            "paragraphs": paras,
        })

    # 额外：维基有但不在标准 55 篇内的（如 說林 分上下已收）——记录
    extra = [t for t in data if t not in used]

    doc = {"comment": (
        "批23 韩非子全本（D-063）：维基文库《韓非子》，PD-old，有标点。"
        f"55 篇标准篇目收 {len(pieces)} 篇；跳过 22 个「卷N」目录页与未列篇。"
        "繁转简 + 异体归一（姦→奸、弒→弑等）。**替换旧 4 段选段**。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("篇数:", len(pieces), "/ 标准 55 篇")
    print("正文字数:", total_chars)
    print("总段数:", sum(len(p["paragraphs"]) for p in pieces))
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
