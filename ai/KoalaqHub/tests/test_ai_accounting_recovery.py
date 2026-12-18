import asyncio
import datetime
import json

from koalaq_hub.tools.builtin import easy_accounts
from koalaq_hub.tools.builtin.easy_accounts import AddFlowTool


class _FakeResponse:
    def __init__(self, data):
        self.status_code = 200
        self._data = data

    def json(self):
        return self._data


class _FakeHttpClient:
    def __init__(self):
        self.posted_payload = None

    async def get(self, url, headers=None):
        if url.endswith("/account/getAccount"):
            return _FakeResponse({"code": 0, "data": [{"id": 11, "name": "支付宝"}, {"id": 12, "name": "微信"}]})
        if url.endswith("/type/getType"):
            return _FakeResponse({
                "code": 0,
                "data": [{
                    "id": 21,
                    "tname": "餐饮",
                    "action": {"id": 31, "handle": 1},
                    "childrenTypes": [],
                }],
            })
        if url.endswith("/action/getAction"):
            return _FakeResponse({
                "code": 0,
                "data": [{"id": 31, "handle": 1, "disable": False}],
            })
        raise AssertionError(f"unexpected GET: {url}")

    async def post(self, url, headers=None, json=None):
        self.posted_payload = json
        return _FakeResponse({"code": 0, "data": {"id": 99}})


class _FakeAsyncClientContext:
    def __init__(self, http_client):
        self.http_client = http_client

    async def __aenter__(self):
        return self.http_client

    async def __aexit__(self, exc_type, exc, tb):
        return False


class _FakeEasyAccountsClient:
    base_url = "http://easy-accounts.test"

    def __init__(self, http_client):
        self.http_client = http_client

    def _build_headers(self, content_type=None):
        return {}

    def async_client(self):
        return _FakeAsyncClientContext(self.http_client)


def test_add_flow_schema_allows_recoverable_local_model_omissions():
    required = AddFlowTool().definition.to_function_calling_format()["function"]["parameters"]["required"]

    assert required == ["money"]


def test_breakfast_add_flow_repairs_missing_action_type_and_date(monkeypatch):
    http_client = _FakeHttpClient()
    client = _FakeEasyAccountsClient(http_client)
    monkeypatch.setattr(easy_accounts, "_get_client", lambda context: client)
    AddFlowTool._dedupe_cache = {}
    AddFlowTool._dedupe_lock = None

    result = asyncio.run(AddFlowTool().execute(
        {"money": "1.5"},
        {
            "user_id": "user-1",
            "conversation_id": "conversation-1",
            "round_id": "round-1",
            "request_text": "今天早餐花费1.5",
        },
    ))

    assert result["success"] is True
    details = json.loads(result["result"])
    assert details["flowId"] == 99
    assert details["referencesRepaired"] is True
    assert http_client.posted_payload["accountId"] is None
    assert http_client.posted_payload["typeId"] == 21
    assert http_client.posted_payload["actionId"] == 31
    assert http_client.posted_payload["fDate"] == datetime.date.today().isoformat()
    assert http_client.posted_payload["occurredAt"].endswith("08:00:00")
    assert http_client.posted_payload["money"] == "1.5"


def test_today_lunch_decimal_amount_overrides_hallucinated_future_date(monkeypatch):
    http_client = _FakeHttpClient()
    client = _FakeEasyAccountsClient(http_client)
    monkeypatch.setattr(easy_accounts, "_get_client", lambda context: client)
    AddFlowTool._dedupe_cache = {}
    AddFlowTool._dedupe_lock = None

    result = asyncio.run(AddFlowTool().execute(
        {"money": "11.5", "fDate": "2099-11-05", "occurredAt": "2099-11-05 12:00:00"},
        {
            "user_id": "user-1",
            "conversation_id": "conversation-lunch",
            "round_id": "round-lunch",
            "request_text": "今天午饭11.5",
        },
    ))

    assert result["success"] is True
    assert http_client.posted_payload["money"] == "11.5"
    assert http_client.posted_payload["fDate"] == datetime.date.today().isoformat()
    assert http_client.posted_payload["occurredAt"] == f"{datetime.date.today().isoformat()} 12:00:00"

class _MealHttpClient(_FakeHttpClient):
    async def get(self, url, headers=None):
        if url.endswith('/type/getType'):
            return _FakeResponse({'code':0,'data':[{
                'id':21,'tname':'餐饮','action':{'id':31,'handle':1},
                'childrenTypes':[
                    {'id':22,'tname':'早餐','action':{'id':31,'handle':1}},
                    {'id':23,'tname':'午餐','action':{'id':31,'handle':1}},
                    {'id':24,'tname':'晚餐','action':{'id':31,'handle':1}},
                ],
            }]})
        return await super().get(url, headers)


def test_lunch_and_dinner_override_valid_but_wrong_breakfast_id_and_generated_note(monkeypatch):
    for request_text, expected in [('今天午餐14.5元',23),('昨天晚饭25元',24)]:
        http_client = _MealHttpClient()
        client = _FakeEasyAccountsClient(http_client)
        monkeypatch.setattr(easy_accounts, '_get_client', lambda context: client)
        AddFlowTool._dedupe_cache = {}
        AddFlowTool._dedupe_lock = None
        result = asyncio.run(AddFlowTool().execute(
            {'money':'14.5','typeId':22,'actionId':31,'title':'早餐支出','note':'早餐支出'},
            {'request_text':request_text},
        ))
        assert result['success'] is True
        assert http_client.posted_payload['typeId'] == expected


def test_multiple_meal_entries_use_each_entry_subject(monkeypatch):
    for note, expected in [('早餐支出',22),('午餐支出',23),('晚餐支出',24)]:
        http_client = _MealHttpClient()
        client = _FakeEasyAccountsClient(http_client)
        monkeypatch.setattr(easy_accounts, '_get_client', lambda context: client)
        result = asyncio.run(AddFlowTool().execute(
            {'money':'10','note':note},
            {'request_text':'分别记录早餐8元、午餐14.5元、晚餐25元'},
        ))
        assert result['success'] is True
        assert http_client.posted_payload['typeId'] == expected

class _AllCategoryHttpClient(_FakeHttpClient):
    def __init__(self, types):
        super().__init__()
        self.types = types

    async def get(self, url, headers=None):
        if url.endswith('/type/getType'):
            return _FakeResponse({'code':0,'data':self.types})
        if url.endswith('/action/getAction'):
            return _FakeResponse({'code':0,'data':[{'id':15,'handle':0},{'id':16,'handle':1},{'id':17,'handle':2}]})
        return await super().get(url, headers)


def test_all_purposes_repair_valid_but_wrong_first_child_before_posting(monkeypatch):
    from test_accounting_routing import default_category_tree, CATEGORY_EXAMPLES
    for text, handle, parent, child in CATEGORY_EXAMPLES:
        types = default_category_tree()
        http_client = _AllCategoryHttpClient(types)
        client = _FakeEasyAccountsClient(http_client)
        monkeypatch.setattr(easy_accounts, '_get_client', lambda context: client)
        wrong = next(p for p in types if p['tname']=='餐饮')['childrenTypes'][0]
        expected = next(c for p in types if p['tname']==parent and p['action']['handle']==handle for c in p['childrenTypes'] if c['tname']==child)
        result = asyncio.run(AddFlowTool().execute(
            {'money':'10','typeId':wrong['id'],'actionId':16,'title':'早餐支出','note':'早餐支出'},
            {'request_text':text},
        ))
        assert result['success'] is True, (text,result)
        assert http_client.posted_payload['typeId'] == expected['id'], text
        assert http_client.posted_payload['actionId'] == expected['action']['id'], text


def test_unknown_purpose_never_preserves_models_arbitrary_first_child(monkeypatch):
    from test_accounting_routing import default_category_tree
    for with_other in (False, True):
        types = default_category_tree() if with_other else [{'id':21,'tname':'餐饮','action':{'id':16,'handle':1},'childrenTypes':[{'id':22,'tname':'早餐','action':{'id':16,'handle':1}}]}]
        http_client = _AllCategoryHttpClient(types)
        client = _FakeEasyAccountsClient(http_client)
        monkeypatch.setattr(easy_accounts, '_get_client', lambda context: client)
        result = asyncio.run(AddFlowTool().execute(
            {'money':'10','typeId':types[0]['childrenTypes'][0]['id'],'actionId':16},
            {'request_text':'记一笔支出10元'},
        ))
        if with_other:
            assert result['success'] is True
            expected = next(p['id'] for p in types if p['tname']=='其他支出')
            assert http_client.posted_payload['typeId'] == expected
        else:
            assert result['success'] is False
            assert http_client.posted_payload is None

class _UnavailableCategoryHttpClient(_FakeHttpClient):
    async def get(self, url, headers=None):
        if url.endswith('/type/getType'):
            raise OSError('temporary category service failure')
        return await super().get(url, headers)


def test_category_lookup_failure_never_posts_an_unverified_model_choice(monkeypatch):
    http_client = _UnavailableCategoryHttpClient()
    client = _FakeEasyAccountsClient(http_client)
    monkeypatch.setattr(easy_accounts, '_get_client', lambda context: client)
    result = asyncio.run(AddFlowTool().execute(
        {'money':'10','typeId':22,'actionId':31,'accountId':11},
        {'request_text':'滴滴10元'},
    ))
    assert result['success'] is False
    assert http_client.posted_payload is None


def test_explicit_account(monkeypatch):
    for text, expected in [("午饭20元", None), ("微信午饭20元", 12), ("支付宝午饭20元", 11)]:
        http = _FakeHttpClient()
        client = _FakeEasyAccountsClient(http)
        monkeypatch.setattr(easy_accounts, "_get_client", lambda context: client)
        asyncio.run(AddFlowTool().execute({"money": "20", "accountId": 11}, {"request_text": text}))
        assert http.posted_payload["accountId"] == expected


def test_preordered_lunch_uses_meal_date(monkeypatch):
    http = _MealHttpClient()
    monkeypatch.setattr(easy_accounts, "_get_client", lambda context: _FakeEasyAccountsClient(http))
    today = datetime.date.today()
    result = asyncio.run(AddFlowTool().execute(
        {"money": "11.5", "fDate": today.isoformat()},
        {"user_id": "user-1", "request_text": "今天预订后天午餐11.5元"},
    ))
    assert result["success"] is True
    meal_date = (today + datetime.timedelta(days=2)).isoformat()
    assert http.posted_payload["fDate"] == meal_date
    assert http.posted_payload["occurredAt"] == f"{meal_date} 12:00:00"
    assert http.posted_payload["typeId"] == 23
