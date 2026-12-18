import asyncio
from datetime import date
import json
import httpx
import pytest
from koalaq_hub.ledger import periods, ledger_question, query_ledger, for_model

TODAY = date(2026,1,3)


class LedgerFixture:
    base_url = 'http://ledger.test'

    def _build_headers(self):
        return {'Authorization':'fixture'}

    def async_client(self):
        def handle(req):
            assert req.method == 'GET' and req.headers['Authorization'] == 'fixture'
            month = req.url.path.split('/')[-1]
            def row(day, handle, money, name, **extra):
                return dict(fdate=month+'-'+day,handle=handle,money=money,tname=name,note='private',**extra)
            flows = [row('01',0,'100.10','工资'),row('02',1,'120.30','餐饮/午餐'),
                     row('02',2,'320','转账'),row('02',0,'21','红包',exempt=True),
                     row('02',1,'45','购物',excludeFromStatistics=True)]
            if month == '2025-12':
                flows = [row('27',1,'12','餐饮/午餐'),row('28',1,'2.50','餐饮/早餐')]
            return httpx.Response(200,json={'code':0,'data':{'flows':flows}})
        return httpx.AsyncClient(transport=httpx.MockTransport(handle))


def test_cross_year_and_exclusions():
    def report(text):
        return asyncio.run(query_ledger(LedgerFixture(),text,today=TODAY))
    data = report('最近收入支出结余多少')['current']
    assert (data['start'],data['income'],data['expense'],data['balance']) == ('2025-12-28',10010,12280,-2270)
    assert report('最近吃饭花了多少')['current']['expense'] == 12280
    assert report('最近超过100元的消费')['current']['expense'] == 12030
    assert report('今天收入多少')['current']['items'] == []
    result = for_model(report('这周比上周支出多了多少'))
    assert result['previous']['expense'] == '12.00'
    assert result['expenseChanges']['餐饮'] == '108.30'
    assert 'private' not in json.dumps(result)


def test_month_and_guard():
    assert periods('本月比上月结余如何', today=date(2024,3,31))[1] == (date(2024,2,1),date(2024,2,29))
    assert ledger_question('为什么本月结余减少了')
    assert ledger_question('分析一下最近的收入和支出')
    assert not ledger_question('工资收入8000元')
    assert not ledger_question('预算还能花多少')
    with pytest.raises(ValueError):
        periods('最近9999天')


def test_tool_uses_same_ledger(monkeypatch):
    from koalaq_hub.tools.builtin import easy_accounts
    monkeypatch.setattr(easy_accounts,'_get_client',lambda _:LedgerFixture())
    async def fixed_query(client, text, period, category):
        return await query_ledger(client, text, period, category, today=TODAY)
    monkeypatch.setattr('koalaq_hub.ledger.query_ledger', fixed_query)
    output = asyncio.run(easy_accounts.LedgerSummaryTool().execute({'period':'this_month'}, {'request_text':'分析本月收支'}))
    assert output['success']
    result = json.loads(output['result'])
    assert result['current']['balance'] == '-20.20'
    assert 'items' not in result['current']
