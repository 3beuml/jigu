# -*- coding: utf-8 -*-
"""通用：维基文库分页下载器（D-063 三本白文挂账书补全用）。

子代理已证：维基 `action=raw` 逐页可取（世说 37 页 + 庄子 33 页全部成功）。
本模块封装「列子页 → 逐页下载 → 存本地」，供 管子/吕氏春秋/韩非子 复用。

⚠️ 维基 TLS 握手约 40% 超时（子代理实测）→ 必须重试。
"""
import json
import re
import time
import urllib.parse
import urllib.request
from pathlib import Path

UA = {"User-Agent": "JiguResearch/1.0 (poetry app data pipeline)"}
API = "https://zh.wikisource.org/w/api.php"
RAW = "https://zh.wikisource.org/w/index.php?title={}&action=raw"


def _get(url, retries=5, timeout=25):
    last = None
    for i in range(retries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read().decode("utf-8", "ignore")
        except Exception as e:
            last = e
            time.sleep(1.5 * (i + 1))
    raise RuntimeError(f"下载失败: {url} ({last})")


def list_subpages(prefix: str, limit: int = 500) -> list[str]:
    """列出 `<prefix>/...` 的所有子页面。"""
    out, cont = [], None
    while True:
        params = {
            "action": "query", "list": "allpages", "apprefix": prefix + "/",
            "aplimit": 200, "format": "json",
        }
        if cont:
            params["apcontinue"] = cont
        url = API + "?" + urllib.parse.urlencode(params)
        data = json.loads(_get(url))
        pages = data.get("query", {}).get("allpages", [])
        out.extend(p["title"] for p in pages)
        cont = data.get("continue", {}).get("apcontinue")
        if not cont or len(out) >= limit:
            break
        time.sleep(0.2)
    return out


def fetch_raw(title: str) -> str:
    return _get(RAW.format(urllib.parse.quote(title)))


def download_book(prefix: str, outdir: Path, pattern: str | None = None) -> dict:
    """下载一本书的全部子页，返回 {title: raw_text}。"""
    outdir.mkdir(parents=True, exist_ok=True)
    subs = list_subpages(prefix)
    if pattern:
        rx = re.compile(pattern)
        subs = [s for s in subs if rx.search(s)]
    print(f"  {prefix}: 子页 {len(subs)} 个")
    got = {}
    for i, t in enumerate(subs):
        try:
            got[t] = fetch_raw(t)
        except Exception as e:
            print(f"    ⚠️ {t}: {e}")
        if (i + 1) % 20 == 0:
            print(f"    已下载 {i+1}/{len(subs)}")
        time.sleep(0.15)
    # 落盘（便于复跑/复核）
    dump = outdir / (prefix.replace("/", "_") + ".json")
    dump.write_text(json.dumps(got, ensure_ascii=False), encoding="utf-8")
    print(f"  {prefix}: 成功 {len(got)}/{len(subs)}，存 {dump.name}")
    return got


if __name__ == "__main__":
    import sys
    base = Path(r"C:\Work\scratch\wikisource_src")
    for book in (sys.argv[1:] or ["管子", "呂氏春秋", "韓非子"]):
        print(f"== {book} ==")
        download_book(book, base)
