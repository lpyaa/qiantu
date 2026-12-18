"""Shared read-only ledger calculations. All amounts are integer cents."""
import calendar
import re
from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP

DAY = timedelta(days=1)


def ledger_question(text):
    if re.search(r'预算|还能花|余额|转账|导出|修改|删除|记一笔|帮我记|异常消费', text):
        return False
    return bool(re.search(r'收支|收入|支出|净赚|还剩|剩了|消费|花|开支|开销|结余|盈余|存下|攒|赚|挣|入不敷出|账单|工资|餐饮|省钱|财务状况|进账|入账|剩下', text)
                and re.search(r'多少|几笔|统计|查|分析|总结|比较|相比|对比|比上|趋势|为何|为什么|怎么|如何|有没有|是否|是不是|哪里|哪类|哪些|最多|占比|习惯|建议|入不敷出|多了|少了|合理|高了|低了|平均|日均|帮我看|情况|概览|排行|[?？]', text))


def periods(text, period='', today=None):
    end = today or date.today()
    monday = end - DAY * end.weekday()
    first = end.replace(day=1)
    last = first - DAY
    days = re.search(r'近(\d+)天', text)
    compare = bool(re.search(r'对比|相比|比较|比上|和上|跟上|环比|变化|增长|减少|多了|少了|趋势|差异', text))
    explicit = re.search(r'(?:(\d{4})年)?(1[0-2]|0?[1-9])月(?:(\d{1,2})[日号])?',text)
    if explicit:
        year = int(explicit[1] or end.year)
        month = int(explicit[2])
        start = date(year, month, int(explicit[3] or 1))
        end = start if explicit[3] else date(year,month,calendar.monthrange(year,month)[1])
    elif '去年' in text:
        start,end = date(end.year-1,1,1),date(end.year-1,12,31)
    elif re.search(r'今天|今日', text):
        start = end
    elif re.search(r'昨天|昨日', text):
        start = end = end - DAY
    elif days:
        count = int(days[1])
        if not 1 <= count <= 366:
            raise ValueError('支持查询近 1 到 366 天')
        start = end - DAY * (count - 1)
    elif re.search(r'本周|这周|这(个)?星期', text) or (compare and '上周' in text):
        start = monday
    elif re.search(r'上周|上个?星期', text):
        start, end = monday - 7*DAY, monday - DAY
    elif re.search(r'本月|这个?月', text) or (compare and re.search(r'上个?月', text)):
        start = first
    elif re.search(r'上个?月', text):
        start, end = last.replace(day=1), last
    elif re.search(r'今年|本年', text):
        start = first.replace(month=1)
    elif re.search(r'近一个月|近一月', text):
        start = end - 29*DAY
    elif re.search(r'最近|近期|近一周', text):
        start = end - 6*DAY
    elif period in ('today','yesterday','this_week','last_week','this_month','last_month','last_30_days','this_year'):
        return periods(dict(today='今天',yesterday='昨天',this_week='本周',last_week='上周',
                            this_month='本月',last_month='上月',last_30_days='近30天',this_year='今年')[period]
                       + ('对比' if compare else ''), today=end)
    else:
        start = end - 6*DAY
    if not compare:
        return (start, end), None
    if start.day == 1 and re.search(r'月|环比', text) and start.month == end.month:
        last = start - DAY
        return (start,end), (last.replace(day=1), last.replace(day=min(last.day,end.day)))
    offset = 7*DAY if start == monday and re.search(r'周|星期',text) else end-start+DAY
    return (start,end), (start-offset,end-offset)


def cents(value):
    return int((Decimal(str(value))*100).quantize(Decimal('1'), rounding=ROUND_HALF_UP))


def aggregate(flows, span, category='', minimum=None, account=''):
    start,end = span
    rows = []
    totals = [0,0]
    groups = [{},{}]
    for f in flows:
        handle = f['handle']
        if handle not in (0,1) or f.get('exempt') or f.get('excludeFromStatistics'):
            continue
        day = date.fromisoformat(f['fdate'])
        if not start <= day <= end:
            continue
        name = f.get('tname') or '未分类'
        if category and category not in name.split('/'):
            continue
        if account and account != f.get('aname'):
            continue
        amount = cents(f['money'])
        if minimum is not None and amount <= minimum:
            continue
        key = name if category else name.split('/')[0]
        groups[handle][key] = groups[handle].get(key,0) + amount
        totals[handle] += amount
        rows.append(dict(date=day.isoformat(), name=name, amount=amount, handle=handle))
    return dict(start=start.isoformat(), end=end.isoformat(), income=totals[0], expense=totals[1],
                balance=totals[0]-totals[1], groups=groups, items=sorted(rows,key=lambda r:r['date'],reverse=True))


async def query_ledger(client, text, period='', category='', today=None):
    current, previous = periods(text, period, today)
    month = (previous or current)[0].replace(day=1)
    flows = []
    async with client.async_client() as http:
        while month <= current[1]:
            response = await http.get(f'{client.base_url}/flow/getFlowListMain/3/0/{month:%Y-%m}',
                                      headers=client._build_headers())
            response.raise_for_status()
            body = response.json()
            if body.get('code') != 0 or not isinstance((body.get('data') or {}).get('flows'), list):
                raise RuntimeError('账本读取不完整')
            flows.extend(body['data']['flows'])
            month += DAY * calendar.monthrange(month.year,month.month)[1]
    search = text
    for alias, name in [('吃饭','餐饮'),('伙食','餐饮'),('饭钱','餐饮'),('早饭','早餐'),('午饭','午餐'),('晚饭','晚餐')]:
        search = search.replace(alias,name)
    names = set('餐饮 交通 购物 早餐 午餐 晚餐 娱乐 住房 医疗 工资 奖金 兼职'.split())
    for f in flows:
        names.update((f.get('tname') or '').split('/'))
    category = max((n for n in names if n and n in search),key=len,default=category or '')
    if re.search(r'收支|结余|盈余|入不敷出', text) and not re.search(r'仅限|只看',text):
        category = ''
    account = max((f['aname'] for f in flows if f.get('aname') and f['aname'] in text),key=len,default='')
    limit = re.search(r'(?:超过|大于|高于|单笔过)(\d+(?:\.\d+)?)',text)
    minimum = cents(limit[1]) if limit else None
    scope = ' · '.join(filter(None,[account, category, '单笔超过'+limit[1]+'元' if limit else '']))
    return dict(scope=scope, current=aggregate(flows,current,category,minimum,account),
                previous=aggregate(flows,previous,category,minimum,account) if previous else None)


def for_model(report):
    """Expose only aggregates in yuan, never notes, IDs or individual entries."""
    def yuan(n):
        return format(Decimal(n)/100,'.2f')
    def compact(data):
        days = (date.fromisoformat(data['end'])-date.fromisoformat(data['start'])).days+1
        result = {k:data[k] for k in ('start','end')}
        result.update({k:yuan(data[k]) for k in ('income','expense','balance')})
        for i,key in enumerate(('income','expense')):
            result[key+'Count'] = sum(r['handle']==i for r in data['items'])
            result[key+'DailyAverage'] = yuan(Decimal(data[key])/days)
            result[key+'Categories'] = {k:yuan(v) for k,v in sorted(data['groups'][i].items(),key=lambda x:-x[1])[:12]}
        return result
    current,previous = report['current'],report['previous']
    result = dict(unit='元', scope=report['scope'] or '全部收支', current=compact(current))
    if previous:
        result['previous'] = compact(previous)
        result['change'] = {k:yuan(current[k]-previous[k]) for k in ('income','expense','balance')}
        for i,key in enumerate(('income','expense')):
            a,b = current['groups'][i],previous['groups'][i]
            changes = {k:a.get(k,0)-b.get(k,0) for k in a.keys() | b.keys()}
            result[key+'Changes'] = {k:yuan(v) for k,v in sorted(changes.items(),key=lambda x:-abs(x[1]))[:10]}
    return result
