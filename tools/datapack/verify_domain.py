# -*- coding: utf-8 -*-
"""数据域验证脚本（D-078 / D-098）。

用途：改动 `--domain` 相关逻辑（PROSE_CATS / PROSE_REMOVED / SHIHUA_CATS /
domain_allows）后，**必须跑这个脚本**确认三条命令仍产出正确结果。

## 为什么需要
D-078 实现了 `--domain` 但**从未实测**——直到 2026-12-15 用户追问才跑，
期间一度误判 `prose` 产出 0 条（实际是查错了库文件）。
这个脚本把验证固化，避免再次「写了但没验证」。

## 用法
    python tools/datapack/verify_domain.py

它会依次构建三个域并检查分类组成，全部通过才返回 0。
注意：会覆盖 build-datapack/*.db 与 assets/data/jigu.zip，
      跑完记得用 `--domain all` 重新构建一次再打包 APK。
"""
import sqlite3
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
BUILD = REPO / "tools/datapack/build.py"
DB = REPO / "build-datapack/jigu-full.db"
DATASET = Path("C:/Work/scratch/chinese-poetry")

PROSE_9 = {"lunyu", "sishu", "guwen", "laozi", "zhuangzi",
           "shishuo", "shiji", "youmengying", "sunzi"}
PROSE_REMOVED = {"guanzi", "guoyu", "hanfeizi", "huainanzi", "liezi", "lvshi",
                 "mengxue", "mozi", "shangjunshu", "xunzi", "yanzi",
                 "zhanguoce", "zuozhuan"}
SHIHUA = {"shihua"}


def build(domain: str) -> bool:
    print(f"\n{'='*56}\n== 构建 --domain {domain} ==\n{'='*56}")
    r = subprocess.run(
        [sys.executable, "-I", str(BUILD), "--dataset", str(DATASET),
         "--domain", domain],
        capture_output=True, text=True, encoding="utf-8", errors="ignore",
    )
    if r.returncode != 0:
        print(f"  ❌ 构建失败:\n{r.stderr[-500:]}")
        return False
    for line in r.stdout.split("\n"):
        if "合计" in line or "打包" in line:
            print(f"  {line.strip()}")
    return True


def check(domain: str) -> bool:
    if not DB.exists():
        print("  ❌ 数据库不存在")
        return False
    c = sqlite3.connect(f"file:{DB}?mode=ro", uri=True)
    n = c.execute("select count(*) from poems").fetchone()[0]
    cats = {r[0] for r in c.execute("select distinct category from poems")}
    c.close()

    ok = True
    print(f"  条数: {n:,}")
    print(f"  分类数: {len(cats)}")

    if domain == "prose":
        extra = cats - PROSE_9 - SHIHUA
        missing = PROSE_9 - cats
        if extra:
            print(f"  ❌ 多出非古文分类: {sorted(extra)}")
            ok = False
        if missing:
            print(f"  ❌ 缺少古文: {sorted(missing)}")
            ok = False
        if ok:
            print("  ✅ 只含 9 本古文 + 诗话")
    elif domain == "poetry":
        bad = cats & (PROSE_9 | PROSE_REMOVED)
        if bad:
            print(f"  ❌ 包含古文: {sorted(bad)}")
            ok = False
        else:
            print("  ✅ 不含任何古文")
        # 关键大类应在
        for must in ("tang_poem", "song_poem"):
            if must not in cats:
                print(f"  ❌ 缺少 {must}")
                ok = False
    elif domain == "all":
        # 全量应同时含诗词与古文
        if not (cats & PROSE_9):
            print("  ❌ 全量缺少古文")
            ok = False
        if "tang_poem" not in cats:
            print("  ❌ 全量缺少唐诗")
            ok = False
        if ok:
            print("  ✅ 诗词 + 古文齐全")

    return ok


def main():
    if not DATASET.exists():
        print(f"❌ 数据集不存在: {DATASET}")
        return 1
    all_ok = True
    for domain in ("poetry", "prose", "all"):
        if not build(domain):
            all_ok = False
            continue
        if not check(domain):
            all_ok = False
    print(f"\n{'='*56}")
    print("✅ 三个数据域全部正确" if all_ok else "❌ 存在错误，见上")
    if all_ok:
        print("⚠️ 注意：assets/data/jigu.zip 现在是 --domain all 的产物，可直接打包 APK")
    return 0 if all_ok else 1


if __name__ == "__main__":
    sys.exit(main())
