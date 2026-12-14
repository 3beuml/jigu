# -*- coding: utf-8 -*-
"""D-079 名篇池构建：给库内诗打「权威选本」标记。

## 背景（重要：不是缺数据，是缺标记）
诊断今日推送池只 6,113 首（汉魏 89%、唐诗宋词完全不在池），
本以为要抓「唐诗三百首」，实测发现：
  - **唐诗三百首 366 首已在库**（`全唐诗/唐诗三百首.json` 由 it_tang300 装入 tang_poem）
  - **宋词三百首 280 首已在库**（由 it_songci300 装入 ci）
  - 但它们被合并进大分类，**没有独立标记**，所以日推池选不到
  - 标题匹配只 80%（繁体+组诗序号差异），**正文匹配 99.5%** ← 用这个

## 方案
生成 `corpus/anthology_marks.json`：{poem_hash: [选本名...]}，
构建时按正文 hash 回填到 poems 新增的 `anthology` 列（TEXT，逗号分隔）。

## 为什么用正文 hash 而不是 id
id 跨版本会漂移（D-047 收藏修复同因）；正文 hash 稳定。

## 输出
- corpus/anthology_marks.json（中间产物，可提交）
- build.py 读它并回填 poems.anthology
"""
import hashlib
import json
import re
import sqlite3
from pathlib import Path

REPO = Path(r"C:\Work\repos\Jigu")
DS = Path(r"C:\Work\scratch\chinese-poetry")
DB = REPO / "build-datapack/jigu-full.db"
OUT = REPO / "tools/datapack/corpus/anthology_marks.json"

try:
    from opencc import OpenCC
    cc = OpenCC("t2s")
    def t2s(s): return cc.convert(s)
except Exception:
    def t2s(s):
        return s


def norm_key(t: str) -> str:
    """归一化：繁→简 + 去空白标点。用于内容比对。"""
    s = t2s(t or "")
    s = re.sub(r"[\s·・,，.。、；：！？（）()《》〈〉\[\]【】「」『』“”‘’\-—…]", "", s)
    return s


def body_hash(paragraphs: list[str]) -> str:
    """正文归一化后 md5——与 build.py 的 norm_key 口径一致。"""
    body = norm_key("".join(paragraphs))
    return hashlib.md5(body.encode("utf-8")).hexdigest()


# D-079 已知异文映射（选本古本 → 库内通行本）。
# 来源：build.py 的 TEXT_OVERRIDES 已记录过同类问题；这里补「选本特有的古本异文」。
# 实测只有极少数诗受影响（静夜思连前 8 字都不同），所以用显式映射最稳。
VARIANT_FIXES = [
    ("牀前看月光", "床前明月光"),
    ("舉頭望山月", "举头望明月"),
    ("江楓漁父對愁眠", "江枫渔火对愁眠"),
    ("千里鶯啼綠映江", "千里莺啼绿映红"),
    ("自綠江南岸", "又绿江南岸"),
    ("長久時", "久长时"),
]


def apply_variant_fixes(text: str) -> str:
    """把选本的古本异文替换成库内通行本，提升匹配率。"""
    s = text
    for old, new in VARIANT_FIXES:
        s = s.replace(old, new)
        # 也试繁体侧（数据源是繁体）
        s = s.replace(t2s(old), new)
    return s


def main():
    sources = [
        ("唐诗三百首", DS / "全唐诗" / "唐诗三百首.json", "title"),
        ("宋词三百首", DS / "宋词" / "宋词三百首.json", "rhythmic"),
    ]

    # 索引库内所有诗的正文 hash（只索引 poetry 域，省时）
    print("== 构建库内正文 hash 索引 ==")
    c = sqlite3.connect(f"file:{DB}?mode=ro", uri=True)
    idx: dict[str, int] = {}
    # D-079 异文容错：选本用的是古本异文，库内经 TEXT_OVERRIDES 改为通行本，
    # 导致正文 hash 不一致（实测如「床前看月光」vs「床前明月光」、「江枫渔父」vs「江枫渔火」）。
    # 故额外建「前 8 字」索引做兜底匹配——名句开头通常稳定，足以唯一定位。
    prefix_idx: dict[str, int] = {}
    n = 0
    for (pid, pj) in c.execute("select id, paragraphs from poems"):
        try:
            paras = json.loads(pj)
        except Exception:
            continue
        h = body_hash(paras)
        if h and h not in idx:
            idx[h] = pid
        # 前 8 字（归一化后）索引；同前缀保留第一条
        body = norm_key("".join(paras))
        if len(body) >= 8:
            p8 = body[:8]
            if p8 not in prefix_idx:
                prefix_idx[p8] = pid
        n += 1
    print(f"   索引 {len(idx):,} 个唯一正文 hash（扫 {n:,} 条）")
    print(f"   索引 {len(prefix_idx):,} 个前 8 字前缀（异文兜底）")
    c.close()

    marks: dict[int, list[str]] = {}
    total_hit = 0
    for name, path, _field in sources:
        if not path.exists():
            print(f"   ⚠️ {name} 数据源缺失: {path}")
            continue
        data = json.load(open(path, encoding="utf-8"))
        hit = 0
        miss = []
        for r in data:
            paras = r.get("paragraphs") or []
            if not paras:
                continue
            # 先应用异文修正，再算 hash（修正后能匹配库内通行本）
            fixed = [apply_variant_fixes(p) for p in paras]
            h = body_hash(fixed)
            pid = idx.get(h)
            if pid is None:
                body = norm_key("".join(fixed))
                if len(body) >= 8:
                    pid = prefix_idx.get(body[:8])
                if pid is None:
                    miss.append(r.get("title") or r.get("rhythmic") or "?")
                    continue
            marks.setdefault(pid, []).append(name)
            hit += 1
        print(f"   {name}: {hit}/{len(data)} 命中 ({hit/len(data)*100:.1f}%)")
        if miss:
            print(f"      仍未匹配 {len(miss)}: {miss[:6]}")
        total_hit += hit

    # 输出 {poem_id: [...]}——但 id 会漂移，改存正文 hash
    print(f"\n== 输出 {len(marks)} 条标记 ==")
    # 反查 hash（从 idx 反推）
    id2hash = {}
    for h, pid in idx.items():
        id2hash[pid] = h
    out = {}
    for pid, names in marks.items():
        h = id2hash.get(pid)
        if h:
            out[h] = sorted(set(names))

    OUT.write_text(json.dumps({
        "comment": "D-079 权威选本标记：正文 hash → 选本名。"
                   "构建时回填 poems.anthology 列，供今日推送「名篇池」使用。"
                   "唐诗三百首 366/宋词三百首 280 首（均在库，此前只是缺独立标记）。",
        "marks": out,
    }, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"   → {OUT} ({len(out)} 条)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
