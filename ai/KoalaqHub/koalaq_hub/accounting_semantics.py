"""Deterministic semantics for high-confidence bookkeeping requests."""

from __future__ import annotations

import datetime
import re
from decimal import Decimal, InvalidOperation
from typing import Dict, Optional


_WRITE_WORDS = (
    "花费", "花了", "消费", "支出", "支付", "付款", "买了", "购买",
    "收入", "工资", "奖金", "到账", "收款", "赚", "报销", "外快",
    "记账", "记一笔", "记录",
)
_QUERY_WORDS = (
    "多少", "几笔", "查询", "查一下", "统计", "合计", "总共", "一共",
    "预算", "还剩", "剩余", "分析", "明细", "趋势",
)
_MUTATION_WORDS = ("删除", "撤销", "取消", "修改", "改成", "更新")
_TRANSFER_WORDS = ("转账", "转入", "转出")
_MULTI_ENTRY_PATTERNS = (
    re.compile(r"(?:两|三|四|五|六|七|八|九|十|\d+)\s*笔"),
    re.compile(r"还有\s*(?:一|1)?\s*笔"),
    re.compile(r"分别"),
)
_AMOUNT_PATTERNS = (
    re.compile(
        r"(?:花费|花了|消费|支出|支付|付款|买了|购买|收入|工资|奖金|到账|收款|赚了|报销)"
        r"\s*(?:了)?\s*(?:人民币|￥|¥)?\s*(-?\d+(?:\.\d{1,2})?)\s*(?:元|块)?"
    ),
    re.compile(r"(?:人民币|￥|¥)\s*(-?\d+(?:\.\d{1,2})?)\s*(?:元|块)?"),
    re.compile(r"(-?\d+(?:\.\d{1,2})?)\s*(?:元|块)(?!\d)"),
)
_INCOME_WORDS = (
    "收入", "工资", "薪资", "奖金", "到账", "收款", "赚", "外快",
    "兼职", "副业", "稿费", "佣金", "报销", "销售收入", "服务收入",
    "收红包", "收到红包", "收礼金", "收到礼金", "卖了", "卖出", "退款", "返现",
    "利息", "收益", "理赔", "中奖", "生活费收入", "收到生活费",
)
_SCENES = (
    "早餐", "早饭", "午餐", "午饭", "晚餐", "晚饭", "夜宵", "餐饮", "餐食",
    "打车", "公交", "地铁", "交通", "购物", "买菜", "房租", "水费",
    "电费", "燃气", "话费", "网费", "医疗", "药品", "娱乐", "工资",
    "奖金", "外快", "兼职", "副业", "稿费", "佣金", "报销",
)

CATEGORY_RULES = (
    ("兼职", ("外快", "兼职", "副业", "稿费", "劳务", "佣金")),
    ("工资", ("工资", "薪资", "薪水", "奖金", "绩效")),
    ("收入", ("收入", "到账", "收款", "赚钱", "赚", "入账")),
    ("购物", ("购物", "买", "购买", "采购", "淘宝", "京东", "拼多多", "超市", "商场", "日用品", "衣服", "鞋", "化妆", "数码", "家居", "家具", "礼物", "网购")),
    ("餐饮", ("午饭", "午餐", "晚饭", "晚餐", "早餐", "早饭", "吃饭", "餐饮", "餐食", "饮食", "饭", "菜", "外卖", "咖啡", "奶茶", "零食", "餐厅", "火锅", "烧烤")),
    ("交通", ("交通", "打车", "出租车", "滴滴", "地铁", "公交", "公交车", "高铁", "火车", "机票", "加油", "停车", "过路费")),
    ("住房", ("房租", "租房", "住宿", "酒店", "水费", "电费", "燃气", "物业")),
    ("医疗", ("看病", "医疗", "医院", "买药", "药品", "挂号")),
)


def accounting_handle_for_request(request_text: str) -> int:
    text = str(request_text or "")
    if any(word in text for word in _TRANSFER_WORDS):
        return 2
    if any(word in text for word in ("支出", "支付", "付款", "付了", "花了", "花费", "消费", "扣款", "偿还")):
        return 1
    if any(word in text for word in _INCOME_WORDS):
        return 0
    return 1


def _extract_amount(text: str) -> Optional[str]:
    for pattern in _AMOUNT_PATTERNS:
        match = pattern.search(text)
        if not match:
            continue
        try:
            amount = abs(Decimal(match.group(1)))
        except InvalidOperation:
            return None
        if amount <= 0:
            return None
        return format(amount.normalize(), "f")
    scrubbed = re.sub(r"\d{4}[-/.年]\d{1,2}(?:[-/.月]\d{1,2}日?)?", "", text)
    scrubbed = re.sub(r"(?:下个?月|\d{1,2}月)\d{1,2}[日号]", "", scrubbed)
    scrubbed = re.sub(r"\d{1,2}:\d{2}", "", scrubbed)
    numbers = re.findall(r"(?<![\d.])-?\d+(?:\.\d{1,2})?(?![\d.])", scrubbed)
    if len(numbers) != 1:
        return None
    try:
        amount = abs(Decimal(numbers[0]))
    except InvalidOperation:
        return None
    return format(amount.normalize(), "f") if amount > 0 else None


def _entry_subject(text: str, income: bool) -> str:
    for scene in _SCENES:
        if scene in text:
            normalized = {"早饭": "早餐", "午饭": "午餐", "晚饭": "晚餐"}.get(scene, scene)
            suffix = "收入" if income else "支出"
            return normalized if normalized.endswith(suffix) else f"{normalized}{suffix}"
    return "其他收入" if income else "其他支出"


def single_accounting_arguments_for_request(request_text: str) -> Optional[Dict[str, str]]:
    text = re.sub(r"\s+", "", str(request_text or "").strip())
    if not text or not (any(word in text for word in _WRITE_WORDS) or any(scene in text for scene in _SCENES)):
        return None
    if any(word in text for word in _QUERY_WORDS + _MUTATION_WORDS + _TRANSFER_WORDS):
        return None
    if allows_multiple_accounting_entries(text):
        return None
    amount = _extract_amount(text)
    if amount is None:
        return None
    title = _entry_subject(text, accounting_handle_for_request(text) == 0)
    return {"title": title, "money": amount, "note": title}


def allows_multiple_accounting_entries(request_text: str) -> bool:
    text = re.sub(r"\s+", "", str(request_text or "").strip())
    if any(pattern.search(text) for pattern in _MULTI_ENTRY_PATTERNS):
        return True
    return len(re.findall(r"-?\d+(?:\.\d{1,2})?\s*(?:元|块)", text)) > 1


def accounting_date_for_request(request_text: str, today: Optional[datetime.date] = None) -> str:
    text = str(request_text or "")
    today = today or datetime.datetime.now().date()
    match = re.search(r"(?<!\d)(20\d{2})\s*[年./-]\s*(\d{1,2})\s*[月./-]\s*(\d{1,2})", text)
    if match:
        return datetime.date(*map(int, match.groups())).isoformat()
    # “今天预订下周一的午饭”按用餐日记录，保留仅提及今天的普通记账。
    if "大后天" in text:
        return (today + datetime.timedelta(days=3)).isoformat()
    if "后天" in text:
        return (today + datetime.timedelta(days=2)).isoformat()
    weekday = re.search(r"(下下|下)(?:个)?(?:周|星期|礼拜)([一二三四五六日天])", text)
    if weekday:
        target = "一二三四五六日".index(weekday[2].replace("天", "日"))
        days = 7 * len(weekday[1]) + target - today.weekday()
        return (today + datetime.timedelta(days=days)).isoformat()
    month_day = re.search(r"(明年|今年)?(\d{1,2})月(\d{1,2})(?![\d.]|元|块)[日号]?", text)
    if month_day:
        year = today.year + int(month_day[1] == "明年")
        return datetime.date(year, int(month_day[2]), int(month_day[3])).isoformat()
    next_month = re.search(r"下个?月(\d{1,2})[日号]", text)
    if next_month:
        return datetime.date(today.year + today.month // 12, today.month % 12 + 1, int(next_month[1])).isoformat()
    if "大前天" in text:
        offset = -3
    elif "前天" in text:
        offset = -2
    elif "昨天" in text or "昨日" in text or "昨晚" in text:
        offset = -1
    elif any(word in text for word in ("明天", "明晚", "明早", "明日")):
        offset = 1
    elif "今天" in text or "今日" in text or "今晚" in text:
        offset = 0
    else:
        offset = None
    if offset is not None:
        return (today + datetime.timedelta(days=offset)).isoformat()

    # “11.5”在记账语句中更常见的是金额，不能直接解释成11月5日。
    # 斜杠、连字符具有明确日期含义；点号日期必须带“日/号”消歧。
    short_match = re.search(r"(?<![\d.])(\d{1,2})\s*[/－—-]\s*(\d{1,2})(?![\d.]|\s*元)", text)
    dotted_date_match = re.search(r"(?<![\d.])(\d{1,2})\s*\.\s*(\d{1,2})\s*(?:日|号)", text)
    explicit_short_date = short_match or dotted_date_match
    if explicit_short_date:
        month, day = map(int, explicit_short_date.groups())
        return datetime.date(today.year, month, day).isoformat()

    return today.isoformat()


def accounting_time_for_request(request_text: str, now: Optional[datetime.datetime] = None) -> str:
    text = str(request_text or "")
    now = now or datetime.datetime.now()
    hour, minute = now.hour, now.minute
    match = re.search(
        r"(?<!\d)(凌晨|早上|上午|中午|下午|傍晚|晚上|夜里)?\s*(\d{1,2})\s*"
        r"(?:(?:[:：]\s*(\d{1,2}))|(?:点|时)(?:(?:\s*(\d{1,2})\s*分?)|\s*半)?)", text,
    )
    if match:
        period = match.group(1) or ""
        hour = int(match.group(2))
        minute = 30 if "半" in match.group(0) else int(match.group(3) or match.group(4) or 0)
        if period in ("下午", "傍晚", "晚上", "夜里") and hour < 12:
            hour += 12
        elif period == "中午" and hour < 11:
            hour += 12
        elif period == "凌晨" and hour == 12:
            hour = 0
    elif any(word in text for word in ("早餐", "早饭", "早上", "上午", "明早")):
        hour, minute = 8, 0
    elif any(word in text for word in ("午饭", "午餐", "中午")):
        hour, minute = 12, 0
    elif any(word in text for word in ("下午茶", "下午点心", "下午")):
        hour, minute = 15, 0
    elif any(word in text for word in ("晚饭", "晚餐", "傍晚")):
        hour, minute = 18, 0
    elif any(word in text for word in ("昨晚", "今晚", "明晚", "晚上", "晚间", "夜里")):
        hour, minute = 20, 0
    elif "夜宵" in text:
        hour, minute = 21, 0
    return f"{hour:02d}:{minute:02d}:00"


# family, candidate names, user wording. Names/IDs always come from the live tree.
# Aliases of sibling categories are deliberately kept separate.
SUBCATEGORY_RULES = (
    ("餐饮", ("早餐", "早饭"), ("早餐", "早饭", "早点")),
    ("餐饮", ("午餐", "午饭"), ("午餐", "午饭", "中饭")),
    ("餐饮", ("晚餐", "晚饭"), ("晚餐", "晚饭")),
    ("餐饮", ("夜宵", "宵夜"), ("夜宵", "宵夜")),
    ("餐饮", ("饮品", "饮料", "咖啡", "奶茶"), ("饮品", "饮料", "咖啡", "奶茶", "果汁")),
    ("餐饮", ("零食", "点心"), ("零食", "点心", "饼干", "薯片")),
    ("餐饮", ("水果",), ("水果", "苹果", "香蕉", "橘子")),
    ("购物", ("服饰鞋包", "衣服", "服装", "鞋包"), ("服饰", "衣服", "外套", "裤子", "裙子", "鞋", "背包", "手提包")),
    ("购物", ("生活用品", "日用品", "日用"), ("生活用品", "日用品", "纸巾", "洗衣液", "洗洁精", "牙膏", "牙刷")),
    ("购物", ("数码家电", "数码", "家电"), ("数码", "家电", "买手机", "买电脑", "买耳机", "买键盘", "买冰箱", "买洗衣机")),
    ("购物", ("美妆护肤", "美妆", "护肤"), ("美妆", "护肤", "化妆品", "口红", "面霜", "防晒霜")),
    ("交通", ("公交地铁", "公交", "地铁"), ("公交", "地铁", "公交卡")),
    ("交通", ("打车", "出租车"), ("打车", "出租车", "滴滴", "网约车")),
    ("交通", ("加油", "油费"), ("加油", "油费", "汽油")),
    ("交通", ("停车", "停车费"), ("停车", "停车费")),
    ("交通", ("火车机票", "火车", "机票"), ("火车", "高铁", "动车", "机票", "飞机票")),
    ("住房", ("房租", "租房"), ("房租", "租房")),
    ("住房", ("水电燃气", "水费", "电费", "燃气"), ("水费", "电费", "燃气", "天然气")),
    ("住房", ("物业", "物业费"), ("物业", "物业费")),
    ("住房", ("网络通讯", "通讯", "话费", "网费"), ("网络通讯", "话费", "网费", "宽带", "流量包", "手机充值")),
    ("休闲娱乐", ("电影",), ("电影", "电影票", "影院")),
    ("休闲娱乐", ("游戏",), ("游戏", "游戏充值", "游戏皮肤")),
    ("休闲娱乐", ("运动", "健身"), ("运动", "健身", "篮球", "羽毛球", "游泳")),
    ("休闲娱乐", ("旅行", "旅游"), ("旅行", "旅游", "景点", "门票")),
    ("医疗健康", ("看病", "就医", "医疗"), ("看病", "就医", "挂号", "门诊")),
    ("医疗健康", ("药品", "买药"), ("买药", "药品", "药店", "感冒药")),
    ("医疗健康", ("体检",), ("体检",)),
    ("学习办公", ("书籍", "图书", "买书"), ("书籍", "图书", "买书", "教材", "参考书")),
    ("学习办公", ("课程", "培训"), ("课程", "培训", "网课", "学费", "补习")),
    ("学习办公", ("文具", "办公用品"), ("文具", "办公用品", "笔记本纸", "买笔", "买本子")),
    ("学习办公", ("软件订阅", "软件"), ("软件订阅", "软件", "ChatGPT", "chatgpt", "GPT订阅", "订阅服务")),
    ("宠物", ("宠物食品", "宠物粮"), ("宠物食品", "猫粮", "狗粮", "宠物粮")),
    ("宠物", ("宠物用品",), ("宠物用品", "猫砂", "猫窝", "狗窝", "牵引绳")),
    ("宠物", ("宠物医疗", "宠物看病"), ("宠物医疗", "宠物看病", "猫看病", "狗看病", "猫买药", "狗买药", "兽医", "宠物医院")),
    ("母婴", ("奶粉辅食", "奶粉", "辅食"), ("奶粉", "辅食")),
    ("母婴", ("童装玩具", "童装", "玩具"), ("童装", "玩具", "婴儿服", "宝宝衣服", "给宝宝买衣服")),
    ("资金往来", ("人情礼金", "礼金"), ("人情礼金", "随礼", "份子钱", "送礼金")),
    ("资金往来", ("请客送礼", "请客", "送礼"), ("请客", "送礼", "送礼物")),
    ("职业收入", ("工资", "薪资", "工资收入"), ("工资", "薪资", "薪水")),
    ("职业收入", ("奖金",), ("奖金", "绩效")),
    ("职业收入", ("兼职", "副业", "兼职收入"), ("兼职", "副业", "外快", "稿费", "劳务")),
    ("经营收入", ("销售收入", "销售"), ("销售收入", "销售收款", "销售到账")),
    ("经营收入", ("服务收入", "服务费"), ("服务收入", "服务费收入", "服务费到账")),
    ("保险理财", ("利息",), ("利息",)),
    ("保险理财", ("投资收益", "投资"), ("投资收益", "基金收益", "股票收益", "分红")),
    ("保险理财", ("保险赔付", "理赔"), ("保险赔付", "保险理赔", "理赔款")),
    ("资金往来", ("收红包", "红包"), ("收红包", "收到红包", "红包收入")),
    ("资金往来", ("收礼金", "礼金"), ("收礼金", "收到礼金", "礼金收入")),
    ("好运收入", ("中奖",), ("中奖", "彩票中奖")),
)

CATEGORY_GROUPS = (
    ("餐饮", ("餐饮", "饮食"), ("餐饮", "饮食", "吃饭", "用餐", "外卖", "饿了么", "餐厅", "火锅", "烧烤")),
    ("购物", ("购物",), ("购物", "买东西", "淘宝", "天猫", "京东", "拼多多", "超市", "商场", "网购", "购买", "买")),
    ("交通", ("交通", "出行"), ("交通", "出行", "过路费")),
    ("住房", ("住房", "居住", "居家"), ("住房", "住宿", "酒店")),
    ("休闲娱乐", ("休闲娱乐", "娱乐"), ("休闲", "娱乐")),
    ("医疗健康", ("医疗健康", "医疗", "健康"), ("医疗", "健康", "医院")),
    ("学习办公", ("学习办公", "学习", "办公"), ("学习", "办公")),
    ("宠物", ("宠物",), ("宠物",)),
    ("母婴", ("母婴",), ("母婴", "宝宝", "婴儿")),
    ("资金往来", ("资金往来", "人情往来"), ("资金往来", "人情往来", "礼金", "红包")),
    ("职业收入", ("职业收入", "工作收入"), ("职业收入", "工作收入")),
    ("经营收入", ("经营收入",), ("经营收入", "营业收入")),
    ("保险理财", ("保险理财", "理财"), ("保险", "理财", "投资")),
    ("二手买卖", ("二手买卖", "二手"), ("二手", "闲鱼", "卖了", "卖出")),
    ("好运收入", ("好运收入",), ("好运收入", "中奖")),
    ("生活费", ("生活费",), ("生活费",)),
)


def select_accounting_type(request_text: str, types: list[dict], wanted_handle: int, allow_fallback: bool = True) -> Optional[dict]:
    """Select by evidence and hierarchy, never by the first database row.

    Equal evidence is ambiguous: use the common parent or an explicit other
    category. A longer *category name* alone is not evidence of a better match.
    """
    candidates = []
    for parent in types:
        if parent.get("disable") or parent.get("archive"):
            continue
        for item, depth in [(parent, 0), *((c, 1) for c in parent.get("childrenTypes") or [])]:
            action = item.get("action") or parent.get("action") or {}
            if item.get("disable") or item.get("archive") or action.get("disable"):
                continue
            if action.get("handle") not in (wanted_handle, None):
                continue
            candidates.append({"item": {**item, "action": action or None}, "depth": depth,
                               "name": str(item.get("tname") or item.get("name") or ""),
                               "root": str(parent.get("tname") or parent.get("name") or ""),
                               "parent_id": parent.get("id")})
    text = str(request_text or "").casefold()

    def longest(words):
        return max((len(word) for word in words if word.casefold() in text), default=0)

    def roots_for(family):
        names = next((names for key, names, _ in CATEGORY_GROUPS if key == family), (family,))
        return [c for c in candidates if c["depth"] == 0 and any(n in c["name"] for n in names)]

    def resolve(scored):
        if not scored:
            return None
        best = max(score for score, _ in scored)
        matches = {c["item"].get("id"): c for score, c in scored if score == best}
        if len(matches) == 1:
            return next(iter(matches.values()))["item"]
        parent_ids = {c["parent_id"] for c in matches.values()}
        if len(parent_ids) == 1:
            roots = [c for c in candidates if c["depth"] == 0 and c["item"].get("id") in parent_ids]
            if len(roots) == 1:
                return roots[0]["item"]
        return None

    scored = []
    literal_parents = []
    family_evidence = {}
    for family, names, keywords in SUBCATEGORY_RULES:
        evidence = longest(keywords)
        if not evidence:
            continue
        family_evidence[family] = max(family_evidence.get(family, 0), evidence)
        roots = {c["item"].get("id") for c in roots_for(family)}
        for c in candidates:
            # Exact subtype names or explicit aliases only; substring matches
            # must not make "书籍" arbitrarily beat a custom "电子书籍".
            if c["name"] not in names:
                continue
            if c["depth"] and c["parent_id"] not in roots:
                continue
            directional = (c["item"].get("action") or {}).get("handle") == wanted_handle
            scored.append(((2, evidence, int(directional)), c))

    for c in candidates:
        name = c["name"].casefold()
        if name and name in text:
            directional = (c["item"].get("action") or {}).get("handle") == wanted_handle
            # Literal subtypes/custom names are stronger than a broad parent.
            family_root = any(c["name"] in names for _, names, _ in CATEGORY_GROUPS)
            if c["depth"] or not family_root:
                scored.append(((2, len(name), int(directional)), c))
            else:
                literal_parents.append(((len(name), int(directional)), c))
    # A stronger context still matters when its subtype is unavailable:
    # “宠物医院看病” must fall back to 宠物, never the human 看病 subtype.
    strongest = max(family_evidence.values(), default=0)
    strong_roots = {c["item"].get("id") for family, evidence in family_evidence.items()
                    if evidence == strongest for c in roots_for(family)}
    if strong_roots:
        scored = [(score, c) for score, c in scored
                  if score[1] >= strongest or c["parent_id"] in strong_roots]
    matched = resolve(scored)
    if matched:
        return matched

    parents = list(literal_parents)
    for family, _, keywords in CATEGORY_GROUPS:
        evidence = max(longest(keywords), family_evidence.get(family, 0))
        if evidence:
            for c in roots_for(family):
                directional = (c["item"].get("action") or {}).get("handle") == wanted_handle
                parents.append(((evidence, int(directional)), c))
    matched = resolve(parents)
    if matched:
        return matched
    if not allow_fallback:
        return None
    # Do not fall back to salary, breakfast or an arbitrary first parent.
    for name in (("其他收入", "其他") if wanted_handle == 0 else ("其他支出", "其他")):
        other = [((int((c["item"].get("action") or {}).get("handle") == wanted_handle),), c)
                 for c in candidates if c["name"] == name]
        matched = resolve(other)
        if matched:
            return matched
    return None
