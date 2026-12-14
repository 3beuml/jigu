# -*- coding: utf-8 -*-
"""D-079 抓取两个权威选本：唐詩三百首 / 宋詞三百首（维基文库，公版）。

## 为什么需要它们
今日推送池实测只 6,113 首（全库 1.44%），其中汉魏占 89%——
**李白、杜甫、苏轼、辛弃疾完全不在池里**。而 `popularity`（搜索热度）经实测不可靠
（6,911 首卡在 500 万上限、禅宗偈子也满分），不能用于选诗。
→ 补两个公认选本作为「名篇池」骨干。

## 结构差异（实测）
- **宋詞三百首**：单页，`=='''词牌'''（[[Author:作者|作者]]）==` + `<poem>...</poem>`
- **唐詩三百首**：主页只有 `# 作者 [[诗题]]` 链接列表，正文需逐首抓（约 320 次请求）

## 输出
corpus/tang300.json、corpus/songci300.json（标准 pieces 格式，繁→简）

用法：
  python tools/datapack/fetch_anthology.py --which songci   # 只抓宋词（快）
  python tools/datapack/fetch_anthology.py --which tang     # 只抓唐诗（慢，320 请求）
  python tools/datapack/fetch_anthology.py --which all
"""
import argparse
import json
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from wikisource_fetch import fetch_raw

REPO = Path(__file__).resolve().parents[2]
CORPUS = REPO / "tools/datapack/corpus"

try:
    from opencc import OpenCC
    _cc = OpenCC("t2s")
    def to_simplified(s: str) -> str:
        return _cc.convert(s)
except Exception:
    print("⚠️ opencc 不可用，保留繁体")
    def to_simplified(s: str) -> str:
        return s


def strip_wiki(text: str) -> str:
    """去掉维基标记，保留纯文本。"""
    s = text
    # [[目标|显示]] → 显示；[[目标]] → 目标
    s = re.sub(r"\[\[([^\]|]+)\|([^\]]+)\]\]", r"\2", s)
    s = re.sub(r"\[\[([^\]]+)\]\]", r"\1", s)
    # {{模板}} 整个删除（简单非嵌套）
    s = re.sub(r"\{\{[^{}]*\}\}", "", s)
    # HTML 标签
    s = re.sub(r"<[^>]+>", "", s)
    # 粗斜体
    s = s.replace("'''", "").replace("''", "")
    return s.strip()


def parse_author_field(raw: str) -> str:
    """从 {{header ... | author = X }} 取作者。"""
    m = re.search(r"\|\s*author\s*=\s*([^\n|]+)", raw)
    if not m:
        return ""
    return strip_wiki(m.group(1)).strip()


def parse_title_field(raw: str) -> str:
    m = re.search(r"\|\s*title\s*=\s*([^\n|]+)", raw)
    if not m:
        return ""
    return strip_wiki(m.group(1)).strip()


def parse_poem_block(raw: str) -> list[str]:
    """取 <poem>...</poem> 内的行（去空行）。"""
    m = re.search(r"<poem>(.*?)</poem>", raw, re.S)
    if not m:
        return []
    body = m.group(1)
    lines = []
    for line in body.split("\n"):
        t = strip_wiki(line).strip()
        if t:
            lines.append(t)
    return lines


# ---------------------------------------------------------------------------
# 宋詞三百首：单页解析
# ---------------------------------------------------------------------------
def fetch_songci300() -> list[dict]:
    print("== 抓取 宋詞三百首 ==")
    raw = fetch_raw("宋詞三百首")
    print(f"   主页长度 {len(raw)}")

    # 结构：=='''词牌'''（[[Author:作者|作者]]）==
    # 作者行也可能直接写名字
    pattern = re.compile(
        r"==\s*'''([^']+)'''\s*[（(]([^）)]*)[）)]\s*==", re.S)
    heads = list(pattern.finditer(raw))
    print(f"   识别词牌标题 {len(heads)} 个")

    pieces = []
    for i, h in enumerate(heads):
        title_raw = h.group(1)
        author_raw = h.group(2)
        start = h.end()
        end = heads[i + 1].start() if i + 1 < len(heads) else len(raw)
        seg = raw[start:end]
        lines = parse_poem_block(seg)
        if not lines:
            continue
        pieces.append({
            "title": to_simplified(strip_wiki(title_raw)),
            "author": to_simplified(strip_wiki(author_raw)),
            "dynasty": "宋",
            # ⚠️ 正文也必须转简体（首版漏了，导致标题简/正文繁混排）
            "paragraphs": [to_simplified("".join(lines))],
            "source": "宋詞三百首（朱孝臧编）",
        })
    print(f"   解析出 {len(pieces)} 首")
    return pieces


# ---------------------------------------------------------------------------
# 唐詩三百首：主页取链接 → 逐首抓
# ---------------------------------------------------------------------------
def fetch_tang300(limit: int | None = None) -> list[dict]:
    print("== 抓取 唐詩三百首 ==")
    raw = fetch_raw("唐詩三百首")

    links = re.findall(r"\[\[([^\]|]+)(?:\|([^\]]+))?\]\]", raw)
    targets = []
    seen = set()
    for target, display in links:
        if target.startswith(("Category:", "category:", "File:", "Author:", "wikipedia:")):
            continue
        if target in seen:
            continue
        # 排除「千家詩」这类非诗题的链接（原序里的引用）
        if target in ("千家詩",):
            continue
        seen.add(target)
        targets.append((target, display or target))

    print(f"   候选诗题 {len(targets)} 个")
    if limit:
        targets = targets[:limit]
        print(f"   --limit {limit}，只抓前 {limit} 首")

    pieces = []
    fail = []
    for i, (target, display) in enumerate(targets):
        try:
            page = fetch_raw(target)
            lines = parse_poem_block(page)
            if not lines:
                fail.append((target, "无 poem 块"))
                continue
            title = parse_title_field(page) or strip_wiki(display)
            author = parse_author_field(page)
            pieces.append({
                "title": to_simplified(title),
                "author": to_simplified(author),
                "dynasty": "唐",
                # 正文同样转简体（与标题一致，避免简繁混排）
                "paragraphs": [to_simplified("".join(lines))],
                "source": "唐詩三百首（蘅塘退士编）",
            })
        except Exception as e:
            fail.append((target, str(e)[:40]))
        if (i + 1) % 40 == 0:
            print(f"   进度 {i+1}/{len(targets)}  成功 {len(pieces)}")
        time.sleep(0.15)

    print(f"   完成：成功 {len(pieces)}，失败 {len(fail)}")
    for t, why in fail[:10]:
        print(f"     ✗ {t}: {why}")
    return pieces


def save(pieces: list[dict], name: str) -> None:
    out = CORPUS / name
    doc = {
        "comment": f"D-079 {name}：权威选本入库，供今日推送「名篇池」使用。"
                   f"底本=维基文库（公版），繁→简已转换。共 {len(pieces)} 首。",
        "pieces": pieces,
    }
    out.write_text(json.dumps(doc, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"   → {out}  ({len(pieces)} 首)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--which", choices=["tang", "songci", "all"], default="all")
    ap.add_argument("--limit", type=int, default=None, help="唐诗只抓前 N 首（调试用）")
    args = ap.parse_args()

    if args.which in ("songci", "all"):
        pieces = fetch_songci300()
        if pieces:
            save(pieces, "songci300.json")

    if args.which in ("tang", "all"):
        pieces = fetch_tang300(limit=args.limit)
        if pieces:
            save(pieces, "tang300.json")

    return 0


if __name__ == "__main__":
    sys.exit(main())
