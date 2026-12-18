import asyncio
import base64
import io
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock
import httpx
import pytest
from koalaq_hub.core import image_service
from koalaq_hub.core.receipt_ocr import parse
from koalaq_hub.models.message import Attachment
from koalaq_hub.core.chat.base_chat_processor import BaseChatProcessor
from koalaq_hub.tools.builtin import easy_accounts
from test_ai_accounting_recovery import _FakeEasyAccountsClient, _FakeHttpClient


def test_auth_header(monkeypatch):
    def get(req):
        assert req.headers["Authorization"] == "fixture-token"
        return httpx.Response(200,content=b"image",headers={"Content-Type":"image/jpeg"})
    client = httpx.AsyncClient(transport=httpx.MockTransport(get))
    monkeypatch.setattr(image_service.httpx,"AsyncClient",lambda **kw:client)
    images = asyncio.run(image_service.convert_attachments([{"filename":"123_456.jpg"}],"fixture-token"))
    assert len(images)==1 and base64.b64decode(images[0].data)==b"image"


def test_ambiguous_and_incoming():
    assert parse(["微信收款成功","+100.50"])[:2] == ("收入","100.50")
    assert parse(["付款成功","实付金额¥12.80","优惠¥1.00"])[:2] == ("支出","12.80")
    for lines in [["交易关闭","-100.00"],["账单","-12.00","-15.00"],["退款","到账金额20元"],["余额","¥100"],[]]:
        assert parse(lines) is None


class Processor(BaseChatProcessor):
    async def call_llm(self,*args):
        raise AssertionError("图片不能交给纯文本模型")
    async def send_message(self,conversation_id,message):
        self.output.append(message)
    def get_result(self):
        return self.output
    def _get_websocket_handler(self):
        return None


def run_chat(images, message="识别图片并记账", image_time=None):
    easy_accounts.AddFlowTool._dedupe_cache = {}
    history=MagicMock()
    history.load_round.return_value="image-test"
    history.get_history.return_value=[]
    history.on_round_end=AsyncMock()
    processor=Processor(history,None,None)
    processor.output=[]
    agent=SimpleNamespace(tool_round=4,agent_id="easy-accounts-agent",tool_tokens={})
    return asyncio.run(processor.process_message(agent,message,"fixture","fixture",image_count=1,attachments=images,image_time=image_time))


def test_missing_image_no_write():
    messages=run_chat([], "午餐花了30元")
    assert "读取失败" in messages[0].text and messages[-1].type=="exit"


def test_image_chat(monkeypatch):
    from PIL import Image,ImageDraw,ImageFont
    font=Path("C:/Windows/Fonts/msyh.ttc")
    if not font.exists():
        pytest.skip("requires Chinese test font")
    im=Image.new("RGB",(680,700),"white")
    draw=ImageDraw.Draw(im)
    for i,text in enumerate(["支付成功","校园餐厅","-28.50","付款时间 2026-12-12 12:30","付款方式 微信零钱"]):
        draw.text((50,60+100*i),text,font=ImageFont.truetype(str(font),38),fill="black")
    buf=io.BytesIO()
    im.save(buf,"JPEG")
    image=Attachment("test.jpg",base64.b64encode(buf.getvalue()).decode(),"image/jpeg")
    http=_FakeHttpClient()
    monkeypatch.setattr(easy_accounts,"_get_client",lambda _: _FakeEasyAccountsClient(http))
    messages=run_chat([image])
    assert http.posted_payload, [m.text for m in messages]
    assert http.posted_payload["money"]=="28.50"
    assert http.posted_payload["accountId"] is None
    assert http.posted_payload["occurredAt"].startswith("2026-12-12 12:30")
    assert "校园餐厅" in http.posted_payload["note"]
    assert messages[-1].type=="exit"

def test_payment_card_at_send_time(monkeypatch):
    from test_ai_accounting_recovery import _AllCategoryHttpClient
    from test_accounting_routing import default_category_tree
    from koalaq_hub.core import receipt_ocr
    lines = ["拼多多", "使用零钱支付", "¥15.60", "交易详情>", "开启0元下单先用后付", "2025-01-01 01:23"]
    assert parse(lines + ["待付款"]) is None
    assert parse(lines + ["¥30.00"]) is None
    assert parse(["拼多多","¥15.60","交易详情"]) is None
    monkeypatch.setattr(receipt_ocr, "recognize", lambda _: lines)
    types = default_category_tree()
    http = _AllCategoryHttpClient(types)
    monkeypatch.setattr(easy_accounts,"_get_client",lambda _: _FakeEasyAccountsClient(http))
    timestamp = "2026-12-12 20:37:42"
    messages = run_chat([Attachment("123_456.jpg","fixture")],image_time=timestamp)
    data = http.posted_payload
    assert data, [m.text for m in messages]
    assert data["typeId"] == next(t["id"] for t in types if t["tname"]=="购物")
    assert data["actionId"] == 16 and data["money"] == "15.60"
    assert data["accountId"] is None and data["images"] == ["123_456.jpg"]
    assert data["note"] == "拼多多消费"
    assert data["occurredAt"] == timestamp and data["fDate"] == "2026-12-12"
    assert "购物" in messages[-2].text and "无账户" in messages[-2].text
