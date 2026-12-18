import unittest
from unittest.mock import AsyncMock, patch
from fastapi import FastAPI
from fastapi.testclient import TestClient
from koalaq_hub.api.endpoints import funds

PAGE = "基金简称 测试基金 基金代码 110020（前端） 基金类型 指数型-股票 交易状态： 暂停申购 开放赎回 购买手续费 管理费率 0.15% 托管费率 0.05%"
SCRIPT = 'var fS_code = "110020";var Data_netWorthTrend = [{"x":1704038400000,"y":1.12,"equityReturn":0.3}];'


class FundTest(unittest.TestCase):
    def setUp(self):
        funds._cache.clear()
        app = FastAPI()
        app.include_router(funds.router)
        self.client = TestClient(app)

    def tearDown(self):
        funds._cache.clear()

    def test_data_date_fees_status(self):
        item = funds.parse("110020", SCRIPT, PAGE)
        self.assertEqual(item["points"], [["2024-01-01",1.12,0.3]])
        self.assertEqual(item["fees"]["管理费率"],0.15)
        self.assertIsNone(item["fees"]["销售服务费率"])
        self.assertIn("暂停申购",item["status"])

    def test_invalid_code_never_downloaded(self):
        with patch.object(funds,"fetch",new_callable=AsyncMock) as fetch:
            self.assertEqual(self.client.get("/api/v1/funds/abc123").status_code,422)
            fetch.assert_not_called()
        with self.assertRaises(ValueError):
            funds.parse("110021", SCRIPT, PAGE)

    def test_cache_and_stale(self):
        url="/api/v1/funds/110020"
        with patch.object(funds,"fetch",new_callable=AsyncMock) as fetch:
            fetch.return_value=funds.parse("110020", SCRIPT, PAGE)
            self.assertFalse(self.client.get(url).json()["stale"])
            self.assertFalse(self.client.get(url).json()["stale"])
            self.assertEqual(fetch.await_count,1)
            funds._cache["110020"]=(-1000,fetch.return_value)
            fetch.side_effect=ValueError()
            self.assertTrue(self.client.get(url).json()["stale"])
            self.assertEqual(self.client.get("/api/v1/funds/000001").status_code,503)

class DirectoryTest(unittest.TestCase):
    def setUp(self):
        app = FastAPI()
        app.include_router(funds.router)
        self.client = TestClient(app)
        self.rows = funds.parse_catalog('var r = [["000001","HXCZHH","华夏成长混合","混合型","HUAXIACHENGZHANGHUNHE"],["110020","YFDHS300","易方达沪深300ETF联接A","指数型","YIFANGDAHUSHEN300"],["110021","YFDHS300C","易方达沪深300ETF联接C","指数型","YIFANGDAHUSHEN300C"]];')
        funds._catalog=None

    def tearDown(self):
        funds._catalog=None

    def test_routes_and_filter(self):
        with patch.object(funds,"download_catalog",new_callable=AsyncMock,return_value=self.rows) as download:
            def query(q,**kw):
                return self.client.get("/api/v1/funds/search",params=dict(q=q,**kw)).json()
            for q in ["易方达 沪深300","沪深３００","yfd","YiFangDa","指数型"]:
                self.assertEqual(query(q)["total"],2)
            self.assertEqual(query("华夏")["items"][0]["code"],"000001")
            self.assertEqual(query("华夏",category="指数型")["items"],[])
            self.assertEqual(query("110020")["total"],1)
            self.assertEqual(query("易方达",offset=1)["items"][0]["code"],"110021")
            download.assert_awaited_once()
            funds._catalog=(-1,self.rows,"2026-01-01",False)
            download.side_effect=ValueError()
            self.assertTrue(query("华夏")["stale"])

    def test_error_and_blank(self):
        with patch.object(funds,"download_catalog",side_effect=ValueError()):
            self.assertEqual(self.client.get("/api/v1/funds/search",params={"q":"   "}).status_code,422)
            self.assertEqual(self.client.get("/api/v1/funds/search",params={"q":"债券"}).status_code,503)

class CandidateTests(unittest.TestCase):
    def setUp(self):
        self.day = funds.datetime.now(funds.CN).date()
        self.data = dict(stale=False, category='货币型-普通货币', name='测试货币A',
                         minimum=10, status='开放申购 开放赎回', fees={'销售服务费率':0.2},
                         points=[[(self.day-funds.timedelta(days=i)).isoformat(),0.2,1] for i in reversed(range(100))])

    def test_groups_keep_both_classes(self):
        rows=[('111111','甲超短债A','债券型-中短债'),('222222','甲超短债C','债券型-中短债'),
              ('333333','乙30天持有超短债A','债券型-中短债'),('444444','甲沪深300ETF联接C','指数型-股票'),
              ('555555','甲行业ETF联接A','指数型-股票')]
        self.assertEqual(len(funds.shortlist(rows,'bond')),2)
        self.assertEqual(funds.shortlist(rows,'index'),[rows[3]])

    def test_unverified_products_not_returned(self):
        row=('111111','测试货币A','货币型-普通货币')
        for override in [dict(stale=True),dict(minimum=None),dict(status='暂停申购 开放赎回'),
                         dict(points=self.data['points'][:-10]),dict(points=self.data['points'][-10:])]:
            self.assertIsNone(funds.checked_candidate(row,'money',{**self.data,**override},'低风险'))
        self.assertIsNone(funds.checked_candidate(row,'money',self.data,None))
        self.assertEqual(funds.checked_candidate(row,'money',self.data,'低风险')['rating'],'低风险')

    def test_full_scan_and_cache_resume(self):
        import asyncio
        rows=[(str(100000+i),str(i)+'货币A','货币型-普通货币') for i in range(17)]
        state=funds.new_scan(rows,'2026-12-16T12:00:00+08:00',False)
        async def verify(client,row,kind):
            if row[0]=='100009':
                raise ValueError('missing')
            return dict(code=row[0])
        with patch.object(funds,'verify_public',side_effect=verify),patch.object(funds,'save_index'),patch.object(funds.asyncio,'sleep',new_callable=AsyncMock):
            asyncio.run(funds.scan_all(state))
        group=state['groups']['money']
        self.assertEqual((group['total'],group['examined'],group['errors'],len(group['items'])),(17,17,1,16))
        self.assertEqual(len({s['code'] for s in group['items']}),16)
