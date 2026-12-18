"""搜索公开基金目录并按代码获取资料。只解析 JSON，不运行来源站脚本。"""
import asyncio
import json
import math
from pathlib import Path as FilePath
import logging
from typing import Literal
import unicodedata
import re
from datetime import datetime, timezone, timedelta
from html import unescape
from time import monotonic

import httpx
from fastapi import APIRouter, HTTPException, Path, Query

router = APIRouter(prefix="/api/v1/funds", tags=["基金对比"])
CN = timezone(timedelta(hours=8))
_cache = {}
_locks = [asyncio.Lock() for _ in range(16)]
_slots = asyncio.Semaphore(4)


def series(script, field):
    match = re.search(r"\bvar\s+" + field + r"\s*=\s*", script)
    if not match:
        raise ValueError(field)
    data, _ = json.JSONDecoder().raw_decode(script, match.end())
    return data


def number(value):
    n = float(value)
    if not math.isfinite(n):
        raise ValueError("non-finite value")
    return n


def parse(code, script, page):
    if not re.search(r'\bfS_code\s*=\s*"' + code + '"', script):
        raise ValueError("code mismatch")
    text = " ".join(unescape(re.sub(r"<[^>]*>", " ", page)).split())
    header = re.search(r"基金简称 (.{1,80}?) 基金代码 " + code + r".{0,60}?基金类型 (\S+)", text)
    if not header:
        raise ValueError("profile mismatch")
    name, category = header.groups()
    money = "货币" in category
    rows = {}
    if money:
        seven = dict(series(script, "Data_sevenDaysYearIncome"))
        for stamp, value in series(script, "Data_millionCopiesIncome")[-450:]:
            if value is not None:
                rows[stamp] = [number(value), number(seven[stamp]) if seven.get(stamp) is not None else None]
    else:
        for item in series(script, "Data_netWorthTrend")[-450:]:
            if item.get("y") is not None and number(item["y"]) > 0:
                change = item.get("equityReturn")
                rows[item["x"]] = [number(item["y"]), number(change) if change is not None else None]
    points = [[datetime.fromtimestamp(t / 1000, CN).date().isoformat(), *rows[t]] for t in sorted(rows)]
    if not points:
        raise ValueError("no history")
    fees = {}
    for key in ("管理费率", "托管费率", "销售服务费率", "最高申购费率", "最高赎回费率"):
        match = re.search(key + r" (\d+(?:\.\d+)?)%", text)
        fees[key] = float(match[1]) if match else None
    status = re.search(r"交易状态[：:]\s*(.{1,24}?) 购买手续费", text)
    minimum = re.search(r"购买 (\d+(?:\.\d+)?)元起", text)
    return dict(code=code, name=name, category=category, money=money, fees=fees, points=points,
                minimum=float(minimum[1]) if minimum else None,
                status=status[1] if status else "请查阅销售平台", checked=datetime.now(CN).isoformat(timespec="seconds"))


async def read(client, url, max_bytes=3_000_000):
    raw = bytearray()
    async with client.stream("GET", url) as response:
        response.raise_for_status()
        async for chunk in response.aiter_bytes():
            raw.extend(chunk)
            if len(raw) > max_bytes:
                raise ValueError("oversized response")
    return raw.decode("utf-8-sig")


async def fetch(code):
    async with _slots, httpx.AsyncClient(timeout=10, follow_redirects=False) as client:
        script, page = await asyncio.gather(
            read(client, f"https://fund.eastmoney.com/pingzhongdata/{code}.js"),
            read(client, f"https://fundf10.eastmoney.com/jbgk_{code}.html"))
        return parse(code, script, page)


_catalog = None
_catalog_lock = asyncio.Lock()


def normalize(text):
    return "".join(unicodedata.normalize("NFKC", text).casefold().split())


def parse_catalog(script):
    rows = series(script, "r")
    if not isinstance(rows, list):
        raise ValueError("invalid directory")
    entries = {}
    for row in rows:
        if not isinstance(row, list) or len(row)<5 or not all(isinstance(v,str) for v in row[:5]):
            continue
        code, initials, name, category, pinyin = row[:5]
        if not re.fullmatch("[0-9]{6}", code) or not name.strip() or not category.strip():
            continue
        entries[code] = (code,name,category,normalize(name),normalize(category),normalize(initials),normalize(pinyin))
    if not entries:
        raise ValueError("empty directory")
    return list(entries.values())


async def download_catalog():
    async with httpx.AsyncClient(timeout=12,follow_redirects=False) as client:
        text = await read(client, "https://fund.eastmoney.com/js/fundcode_search.js", 10_000_000)
    return await asyncio.to_thread(parse_catalog, text)


async def directory():
    global _catalog
    async with _catalog_lock:
        if _catalog and _catalog[0] > monotonic():
            return _catalog[1:]
        try:
            rows = await asyncio.wait_for(download_catalog(), timeout=18)
            _catalog = (monotonic()+21600, rows, datetime.now(CN).isoformat(timespec="seconds"), False)
        except (httpx.HTTPError, ValueError, OSError, asyncio.TimeoutError):
            if not _catalog:
                raise HTTPException(503, "基金目录暂不可用，请稍后重试。") from None
            _catalog = (monotonic()+120, _catalog[1], _catalog[2], True)
        return _catalog[1:]


def find_matches(rows, query, category, offset):
    terms = normalize(query)
    words = unicodedata.normalize("NFKC",query).casefold().split()
    matches = []
    for code,name,kind,title,group,initials,pinyin in rows:
        if category and category != kind:
            continue
        if not all(w in title or w in group or w in code or
                   (len(w)>1 and (w in initials or w in pinyin)) for w in words):
            continue
        score = (0 if terms in (title,code) else 1 if title.startswith(terms) else
                 2 if terms in title else 3 if initials.startswith(terms) or pinyin.startswith(terms) else 4)
        matches.append((score,len(title),code,name,kind))
    matches.sort()
    return len(matches), [dict(code=c,name=n,category=k) for _,_,c,n,k in matches[offset:offset+15]]


@router.get("/search")
async def search(q: str = Query(min_length=1,max_length=64), category: str = Query("", max_length=80),
                 offset: int = Query(0,ge=0,le=100000)):
    if not q.strip():
        raise HTTPException(422, "请输入基金名称或关键词")
    rows, checked, stale = await directory()
    total, items = await asyncio.to_thread(find_matches, rows, q, category, offset)
    return dict(items=items,total=total,checked=checked,stale=stale)




def eligible_group(kind, name, category):
    if re.search(r"持有|封闭|定开|滚动|发起定期|养老|后端|场内|分级|增强|杠杆|美元", name):
        return False
    if kind == "money":
        return category == "货币型-普通货币" and not name.endswith(("B","D","E","F","I","R","Y"))
    if kind == "bond":
        return category == "债券型-中短债" and "超短债" in name 
    return category == "指数型-股票" and re.search(r"(沪深300|中证500|中证A500|上证50)ETF联接[AC]$",name) is not None


def shortlist(rows, kind):
    # 覆盖整个目录，保留所有符合产品范围的份额，客户端评分后再合并。
    return [(code,name,category) for code,name,category,*_ in rows if eligible_group(kind,name,category)]


def parse_rating(page,category):
    text = " ".join(unescape(re.sub(r"<[^>]*>", " ", page)).split())
    match = re.search(r"类型[：:]\s*"+re.escape(category)+r"\s*\|\s*(低|中低|中|中高|高)风险", text)
    return match[1]+"风险" if match else None


def checked_candidate(row,kind,data,rating):
    code,name,category=row
    if (not rating or data["stale"] or data["category"]!=category or data["name"]!=name
        or not eligible_group(kind,data["name"],category) or data["status"]!="开放申购 开放赎回"
        or not data["minimum"] or data["fees"]["销售服务费率"] is None):
        return None
    points=data["points"]
    end=datetime.fromisoformat(points[-1][0]).date()
    if not 0 <= (datetime.now(CN).date()-end).days <= 7:
        return None
    points=[p for p in points if p[0]>=(end-timedelta(days=90)).isoformat()]
    if len(points)<40 or points[0][0]>(end-timedelta(days=80)).isoformat():
        return None
    result={**data,"rating":rating,"points":points}
    return result


_index_file = FilePath(__file__).resolve().parents[3] / "var" / "fund-screen-v2.json"
_scan = None
_scan_lock = asyncio.Lock()
_log = logging.getLogger(__name__)
KINDS = ("bond", "index", "money")


def load_index():
    try:
        data = json.loads(_index_file.read_text(encoding="utf8"))
        age = (datetime.now(CN)-datetime.fromisoformat(data["checked"])).total_seconds()
        if 0<=age<6*3600 and all(k in data["groups"] for k in KINDS):
            return data
    except (OSError,ValueError,KeyError,TypeError):
        pass
    return None


def save_index(data):
    try:
        _index_file.parent.mkdir(exist_ok=True)
        temp = _index_file.with_suffix(".tmp")
        temp.write_text(json.dumps(data,ensure_ascii=False,separators=(",",":")),encoding="utf8")
        temp.replace(_index_file)
    except OSError:
        _log.warning("无法保存公开基金缓存")


def new_scan(rows,checked,stale):
    groups={}
    for kind in KINDS:
        pool=shortlist(rows,kind)
        groups[kind]=dict(total=len(pool),pending=pool,items=[],examined=0,errors=0)
    return dict(directorySize=len(rows),checked=checked,stale=stale,groups=groups)


async def verify_public(client, row, kind):
    code,name,category=row
    page=await read(client, f"https://fundf10.eastmoney.com/jbgk_{code}.html")
    text=" ".join(unescape(re.sub(r"<[^>]*>", " ", page)).split())
    if not re.search(r"交易状态[：:]\s*开放申购 开放赎回 购买手续费", text) or not re.search(r"购买 (\d+(?:\.\d+)?)元起",text):
        return None
    profile=await read(client,f"https://fund.eastmoney.com/{code}.html")
    risk=parse_rating(profile,category)
    if risk not in {"money":["低风险"],"bond":["低风险","中低风险"],"index":["低风险","中低风险","中风险","中高风险"]}[kind]:
        return None
    script=await read(client,f"https://fund.eastmoney.com/pingzhongdata/{code}.js")
    data=parse(code,script,page)
    return checked_candidate(row,kind,{**data,"stale":False},risk)


async def scan_all(state):
    groups=state["groups"]
    # 轮流核验各类，限制并发。缺失数据不参与算分。
    async with httpx.AsyncClient(timeout=9,follow_redirects=False) as client:
        while any(g["pending"] for g in groups.values()):
            work=[]
            for _ in range(4):
                for kind,g in groups.items():
                    if g["pending"]:
                        work.append((kind,g["pending"].pop()))
            async def one(kind,row):
                g=groups[kind]
                try:
                    item=await asyncio.wait_for(verify_public(client,row,kind),timeout=25)
                    if item:
                        g["items"].append(item)
                except (HTTPException,httpx.HTTPError,ValueError,OSError,asyncio.TimeoutError,KeyError,TypeError,IndexError,OverflowError):
                    g["errors"]+=1
                g["examined"]+=1
                await asyncio.sleep(0.18)
            for i in range(0,len(work),4):
                await asyncio.gather(*(one(*job) for job in work[i:i+4]))
            await asyncio.to_thread(save_index,state)


_task=None


@router.get("/candidates")
async def candidates(kind: Literal["all","index","money","bond"]="all", progress:bool=False):
    global _scan,_task
    async with _scan_lock:
        if _scan is None:
            _scan=await asyncio.to_thread(load_index)
        if _scan is None or (datetime.now(CN)-datetime.fromisoformat(_scan["checked"])).total_seconds()>=21600:
            rows,checked,stale=await directory()
            if stale and _scan:
                _scan["stale"]=True
            else:
                _scan=new_scan(rows,checked,stale)
        state=_scan
        running=any(g["examined"]<g["total"] for g in state["groups"].values())
        if running and (_task is None or _task.done()):
            _task=asyncio.create_task(scan_all(state))
    groups={k:g for k,g in state["groups"].items() if kind=="all" or k==kind}
    total=sum(g["total"] for g in groups.values())
    examined=sum(g["examined"] for g in groups.values())
    return dict(total=total,examined=examined,directorySize=state["directorySize"],
                errors=sum(g["errors"] for g in groups.values()),checked=state["checked"],stale=state["stale"],
                verified=sum(len(g["items"]) for g in groups.values()),complete=examined==total,
                items=[] if progress and examined<total else [dict(item,kind=k) for k,g in groups.items() for item in g["items"]])


@router.get("/{code}")
async def snapshot(code: str = Path(pattern=r"^[0-9]{6}$")):
    async with _locks[int(code) % len(_locks)]:
        stamp, cached = _cache.get(code, (0, None))
        if cached and monotonic() - stamp < 900:
            return {**cached, "stale": False}
        try:
            data = await asyncio.wait_for(fetch(code), timeout=15)
        except (httpx.HTTPError, ValueError, KeyError, TypeError, IndexError, OSError, OverflowError, asyncio.TimeoutError):
            if cached:
                return {**cached, "stale": True}
            raise HTTPException(503, "未取得可信的净值及费率，请核对代码或稍后重试。") from None
        if len(_cache) >= 120 and code not in _cache:
            del _cache[next(iter(_cache))]
        _cache[code] = (monotonic(), data)
        return {**data, "stale": False}
