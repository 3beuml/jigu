# -*- coding: utf-8 -*-
"""批23 管子全本：维基文库 86 篇，替换旧 1 段选段。

底本：C:\Work\scratch\wikisource_src\管子.json（88 子页已下载）
     维基文库《管子》，PD-old，**有标点**（实测牧民 109 逗号、七法 273）。

## 结构（2026-12-03 实测）
- 页面命名有两套并存：
  a) `管子/第NN篇篇名`（如 第01篇牧民、第02篇形勢）——**主套，篇目标号规范**
  b) `管子/篇名`（如 管子/勢）——个别单篇
  c) `管子/七法/七法`、`管子/七法/四傷百匿`——**七法篇的嵌套小节**（会与主套重复）
- 88 页里 81 页有标点
- 策略：**优先用「第NN篇X」主套**，再补「篇名」式单页，**排除第 3 类嵌套小节**（避免重复）

## 输出
category="guanzi", dynasty="战国", title="管子·篇名", section="管子"
"""
import json
import re
from pathlib import Path

SRC = Path(r"C:\Work\scratch\wikisource_src\管子.json")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\guanzi_full.json")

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


def t2s(x): return _base(x).translate(VARIANT_MAP)


def strip_markup(t):
    t = re.sub(r"<!--.*?-->", "", t, flags=re.S)
    for _ in range(3):
        t = re.sub(r"\{\{[^{}]*\}\}", "", t)
    t = re.sub(r"<[^>]+>", "", t)
    t = re.sub(r"\[\[([^\]|]*\|)?([^\]]*)\]\]", r"\2", t)
    t = re.sub(r"'''?", "", t)
    t = re.sub(r"^=+\s*(.*?)\s*=+\s*$", r"【\1】", t, flags=re.M)
    return t


def split_paras(text):
    out = []
    for c in re.split(r"\n\s*\n", text):
        c = c.strip()
        if not c:
            continue
        c = re.sub(r"\n+", "", c)
        c = t2s(c).strip()
        if c and re.search(r"[\u4e00-\u9fff]", c):
            out.append(c)
    return out


def main():
    data = json.load(open(SRC, encoding="utf-8"))

    # 分类：主套「第NN篇X」/ 单篇「X」/ 嵌套「X/Y」（Y 与 X 不同）
    numbered = {}   # 篇名 → (title, 序号)
    single = {}     # 篇名 → title
    nested = []

    for title, raw in data.items():
        sub = title.split("/", 1)[1] if "/" in title else title
        if "/" in sub:
            nested.append(title)
            continue
        m = re.match(r"^第([0-9零一二三四五六七八九十百]+)篇(.+)$", sub)
        if m:
            numbered[m.group(2)] = (title, m.group(1))
        else:
            single[sub] = title

    print(f"主套（第NN篇）: {len(numbered)} | 单篇: {len(single)} | 嵌套（排除）: {len(nested)}")

    pieces = []
    seen_names = set()

    def add(name_raw, title):
        if name_raw in seen_names:
            return
        paras = split_paras(strip_markup(data[title]))
        total = sum(len(p) for p in paras)
        if total < 100:
            return
        seen_names.add(name_raw)
        pieces.append({
            "category": "guanzi",
            "title": f"管子·{t2s(name_raw)}",
            "author": "管仲",
            "dynasty": "春秋",
            "section": "管子",
            "paragraphs": paras,
        })

    # 先主套（有规范序号）：按繁转简后的篇名分组，同篇多写法时保留内容最长的
    groups = {}   # 简体篇名 → [(title, num, 段落)]
    for name_raw, (title, num) in numbered.items():
        key = t2s(name_raw)
        paras = split_paras(strip_markup(data[title]))
        total = sum(len(p) for p in paras)
        if total < 100:
            continue
        groups.setdefault(key, []).append((title, num, paras))
    # 单篇补充（未在主套出现的）
    for name_raw, title in single.items():
        key = t2s(name_raw)
        if key in groups:
            continue
        paras = split_paras(strip_markup(data[title]))
        total = sum(len(p) for p in paras)
        if total < 100:
            continue
        groups.setdefault(key, []).append((title, "", paras))

    dup_count = 0
    for key, cands in groups.items():
        # 同篇多写法（如 權修/權脩、大匡/匡君大匡）→ 取内容最长者，避免重复收录
        if len(cands) > 1:
            dup_count += len(cands) - 1
            cands.sort(key=lambda x: -sum(len(p) for p in x[2]))
        _, num, paras = cands[0]
        pieces.append({
            "category": "guanzi",
            "title": f"管子·{key}",
            "author": "管仲",
            "dynasty": "春秋",
            "section": "管子",
            "paragraphs": paras,
        })
    if dup_count:
        print(f"  去重：合并 {dup_count} 个同篇异写（權修/權脩、大匡/匡君大匡 等）")

    doc = {"comment": (
        "批23 管子全本（D-063）：维基文库《管子》，PD-old，有标点。"
        f"以「第NN篇」主套为准（{len(numbered)} 篇）+ 单篇补充，排除「七法/…」嵌套小节防重复。"
        "繁转简 + 异体归一。**替换旧 1 段选段**。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("篇数:", len(pieces))
    print("正文字数:", total_chars)
    print("总段数:", sum(len(p["paragraphs"]) for p in pieces))
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
