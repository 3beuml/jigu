# -*- coding: utf-8 -*-
"""批23 吕氏春秋全本：维基文库 26 卷，替换旧 3 段选段。

底本：C:\Work\scratch\wikisource_src\呂氏春秋.json（26 卷已下载）
     维基文库《呂氏春秋》，PD-old，**有标点**（实测卷二十六 402 逗号、卷三 358）。

## 结构（2026-12-03 实测）
- 26 个卷页：`呂氏春秋/卷一` … `呂氏春秋/卷二十六`
- ⚠️ 卷一、卷二、卷四是 `#REDIRECT [[呂氏春秋注/...]]`（重定向到注本，无正文）
- 其余卷带完整正文，卷内有 `==篇名==` 小节标题
- 每卷含 4-5 篇（十二纪各 4 篇 + 八览 + 六论）

## 处理
- 跟重定向：卷一/二/四 需改抓 `呂氏春秋注/孟春紀` 等（注本含正文，但需剥注）
- 或：卷内按 `==篇名==` 拆篇

## 输出
category="lvshi", dynasty="战国", title="吕氏春秋·篇名", section="吕氏春秋·卷N"
"""
import json
import re
import urllib.parse
from pathlib import Path

SRC = Path(r"C:\Work\scratch\wikisource_src\呂氏春秋.json")
OUT = Path(r"C:\Work\repos\Jigu\tools\datapack\corpus\lvshi_full.json")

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


def t2s(x): return _base(x).translate(VARIANT_MAP)


def strip_markup(t):
    t = re.sub(r"<!--.*?-->", "", t, flags=re.S)
    for _ in range(3):
        t = re.sub(r"\{\{[^{}]*\}\}", "", t)
    t = re.sub(r"<[^>]+>", "", t)
    t = re.sub(r"\[\[([^\]|]*\|)?([^\]]*)\]\]", r"\2", t)
    t = re.sub(r"'''?", "", t)
    return t


def main():
    data = json.load(open(SRC, encoding="utf-8"))

    # 补：卷一/卷二 是重定向页（#REDIRECT 呂氏春秋注/孟春紀、仲春紀），
    # 从单独下载的 呂氏春秋_redirect.json 并入（结构同为 ==篇名== 小节）
    redir_file = SRC.parent / "呂氏春秋_redirect.json"
    if redir_file.exists():
        redir = json.load(open(redir_file, encoding="utf-8"))
        data["呂氏春秋/卷一"] = redir.get("呂氏春秋注/孟春紀", "")
        data["呂氏春秋/卷二"] = redir.get("呂氏春秋注/仲春紀", "")
        print(f"  已并入重定向卷: {list(redir.keys())}")

    pieces = []
    redirects = []

    for title in sorted(data, key=lambda x: x):
        raw = data[title]
        # 卷号
        m = re.search(r"卷([一二三四五六七八九十百]+)$", title)
        juan = m.group(1) if m else ""

        body = strip_markup(raw)
        # 重定向检测
        if body.strip().startswith("#REDIRECT") or len(re.findall(r"[\u4e00-\u9fff]", body)) < 50:
            redirects.append(title)
            continue

        # 按 ==篇名== 拆篇
        # 先还原标题标记（strip_markup 未剥 ==）
        sections = re.split(r"\n==\s*([^=\n]+?)\s*==\n", "\n" + body)
        # sections[0] 是首段前内容，之后是 (篇名, 正文) 对
        if len(sections) >= 3:
            for i in range(1, len(sections), 2):
                name = sections[i].strip()
                text = sections[i + 1] if i + 1 < len(sections) else ""
                paras = [t2s(re.sub(r"\n+", "", c.strip())) for c in re.split(r"\n\s*\n", text)]
                paras = [p for p in paras if p and re.search(r"[\u4e00-\u9fff]", p)]
                total = sum(len(p) for p in paras)
                if total < 100:
                    continue
                pieces.append({
                    "category": "lvshi",
                    "title": f"吕氏春秋·{t2s(name)}",
                    "author": "吕不韦",
                    "dynasty": "战国",
                    "section": f"吕氏春秋·卷{juan}",
                    "paragraphs": paras,
                })
        else:
            # 无小节标题：整卷作一篇
            paras = [t2s(re.sub(r"\n+", "", c.strip())) for c in re.split(r"\n\s*\n", body)]
            paras = [p for p in paras if p and re.search(r"[\u4e00-\u9fff]", p)]
            total = sum(len(p) for p in paras)
            if total >= 100:
                pieces.append({
                    "category": "lvshi",
                    "title": f"吕氏春秋·卷{juan}",
                    "author": "吕不韦",
                    "dynasty": "战国",
                    "section": f"吕氏春秋·卷{juan}",
                    "paragraphs": paras,
                })

    doc = {"comment": (
        "批23 吕氏春秋全本（D-063）：维基文库《呂氏春秋》26 卷，PD-old，有标点。"
        f"按卷内 ==篇名== 拆篇，收 {len(pieces)} 篇。"
        f"⚠️ {len(redirects)} 卷是重定向页（{','.join(redirects)}）→ 需另行补抓。"
        "**替换旧 3 段选段**。"
    ), "pieces": pieces}
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")

    total_chars = sum(sum(len(x) for x in p["paragraphs"]) for p in pieces)
    print("篇数:", len(pieces))
    print("正文字数:", total_chars)
    print("总段数:", sum(len(p["paragraphs"]) for p in pieces))
    print("重定向卷（需补）:", redirects)
    print("输出:", OUT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
