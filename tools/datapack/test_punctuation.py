# -*- coding: utf-8 -*-
"""D-102 数据卫生回归测试：全库不得有「汉字间半角标点」。

加入 test_pipeline.py 的方式是独立的（见文件末尾说明），
这里作为可单独运行的检查脚本，也可被 tools/datapack/test_pipeline.py 引用。

用法：
    python tools/datapack/test_punctuation.py
"""
import json
import re
import sqlite3
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
DB = REPO / "build-datapack/jigu-full.db"

HAN = r"\u3400-\u4dbf\u4e00-\u9fff"
# 汉字 + 半角标点 + 汉字：中文正文里绝不该出现
PAT = re.compile(rf"([{HAN}])([,.;:!?])([{HAN}])")
# 全角右引号后 + 半角标点 + 汉字
PAT2 = re.compile(rf"([」』”’》〉])([,.;:!?])(?=[{HAN}])")


def main() -> int:
    if not DB.exists():
        print(f"跳过：{DB} 不存在（先跑 build.py）")
        return 0

    conn = sqlite3.connect(f"file:{DB}?mode=ro", uri=True)
    bad = []
    for cat, title, pj in conn.execute("select category, title, paragraphs from poems"):
        text = "".join(json.loads(pj))
        for m in PAT.finditer(text):
            lo = max(0, m.start() - 20)
            bad.append((cat, title, m.group(0), text[lo:m.end() + 20]))
            if len(bad) >= 20:
                break
        if len(bad) >= 20:
            break
    conn.close()

    if bad:
        print(f"❌ 发现 {len(bad)}+ 处汉字间半角标点（D-102 回归）：")
        for cat, title, hit, ctx in bad:
            print(f"   [{cat}]《{title[:20]}》 {hit!r}")
            print(f"      …{ctx}…")
        return 1

    print("ok  半角标点转全角（D-102）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
