"""Read receipt text locally. Only a single unambiguous payment may be posted."""
import base64
import io
import re
import threading
from datetime import date
from decimal import Decimal
from functools import lru_cache

_lock = threading.Lock()


@lru_cache(maxsize=1)
def _engine():
    from rapidocr_onnxruntime import RapidOCR
    return RapidOCR()


def recognize(data):
    from PIL import Image, ImageOps
    import numpy as np
    with Image.open(io.BytesIO(base64.b64decode(data))) as image:
        if image.width * image.height > 24000000:
            raise ValueError("图片过大")
        image = ImageOps.exif_transpose(image).convert("RGB")
        image.thumbnail((1800, 2600))
        with _lock:
            lines, _ = _engine()(np.asarray(image)[:, :, ::-1].copy())
    return [re.sub(r"\s+", "", text).replace("￥","¥").replace("−","-").replace("＋","+")
            for _,text,score in lines or [] if float(score) >= 0.55]


_AMOUNT = re.compile(r"([+-]?)¥?([+-]?)(\d{1,8}(?:\.\d{1,2})?)元?")
_LABEL = re.compile(r"^(?:实付(?:金额)?|实际支付|支付金额|付款金额|合计(?:金额)?|收款金额|到账金额|订单金额|金额|消费总计)[:：]?")
_DATE = re.compile(r"(20\d\d)[年./-](\d{1,2})[月./-](\d{1,2})日?(?:([01]?\d|2[0-3])[:：](\d\d))?")


def parse(lines, image_time=None):
    text = "\n".join(lines)
    payment_card = any(re.fullmatch(r'使用.{1,18}(?:支付|付款)', line) for line in lines) and '交易详情' in text
    values = []
    for i,line in enumerate(lines):
        if re.search(r'优惠|折扣|余额|积分|红包抵扣|服务费|手续费',line):
            continue
        value = _LABEL.sub("",line)
        if re.fullmatch(r"[¥+\-]*\d{1,3}(,\d{3})+(\.\d{1,2})?元?",value):
            value = value.replace(",","")
        match = _AMOUNT.fullmatch(value)
        if not match or not (re.search(r"[¥元+-]",value) or value!=line or
                             (i and _LABEL.fullmatch(lines[i-1])) or
                             ("." in value and (payment_card or re.search("支付成功|付款成功|收款成功|交易成功",text)))):
            continue
        amount = Decimal(match[3])
        if amount>0:
            values.append((match[1] or match[2],format(amount,'.2f')))
    if len(values)!=1 or re.search(r'付款失败|交易失败|订单关闭|支付失败|交易关闭|已取消|待支付|待付款|未支付|退款|转账|支付中|待收款',text):
        return None
    sign, money = values[0]
    if not re.search(r'支付|付款|收款|收入|支出|交易|实付|到账|消费|商户|商品说明|账单',text):
        return None
    incoming = bool(re.search(r'收款成功|已收款|到账金额|收入|收款金额|已到账',text))
    outgoing = payment_card or bool(re.search(r'支付成功|付款成功|支付金额|付款方式|付款时间|支出|实付|消费总计|已支付',text))
    if sign == '+' and outgoing or sign == '-' and incoming or not sign and incoming == outgoing:
        return None
    handle = '收入' if sign=='+' or (not sign and incoming) else '支出'
    when = image_time or ''
    match = None if image_time else _DATE.search(text)
    if match:
        try:
            when = date(*map(int,match.groups()[:3])).isoformat()
        except ValueError:
            return None
        if match[4] and int(match[5])<60:
            when += f" {int(match[4]):02d}:{match[5]}"
    merchant = ''
    if payment_card:
        # 支付卡片上平台名在支付方式上方，底部的营销文案不是商户。
        header = lines[:next(i for i,line in enumerate(lines) if re.fullmatch(r'使用.{1,18}(?:支付|付款)',line))]
        merchant = next((brand for brand in ('拼多多','京东','淘宝','天猫','美团外卖','饿了么','滴滴出行','瑞幸咖啡')
                         if any(brand in line for line in header)), '')
    for i,line in enumerate(lines):
        if merchant:
            break
        m = re.match(r'^(?:商品说明|商品名称|商户全称|商户名称|交易对方|收款方(?!式)|付款方(?!式))[:：]?(.*)',line)
        if m:
            merchant = m[1] or (lines[i+1] if i+1<len(lines) else '')
            break
    if not merchant:
        merchant = next((line for line in lines[:7] if re.fullmatch(r'[\w·()（）]{2,28}',line)
                         and re.search('[一-龥]',line) and not re.search(r'支付|付款|收款|成功|账单|详情|时间|金额|交易|方式|订单|收入|支出|微信|支付宝|返回|完成|服务|通知|零钱|银行卡',line)), '')
    merchant = re.sub(r'[^\w·()（）]', '', merchant)[:32]
    return handle,money,when,merchant


def read_receipts(attachments, instruction, image_time=None):
    batches = [recognize(a.data) for a in attachments]
    result = [parse(lines, image_time) for lines in batches]
    summaries = []
    for lines,entry in zip(batches,result):
        if entry:
            direction,money,when,merchant = entry
            summaries.append(f"{when} {merchant} {direction} {money} 元".strip())
        else:
            amounts = [v for v in lines if re.search(r'[¥+-]\d|\d+\.\d{2}元?',v) and len(v)<32]
            summaries.append("未找到唯一明确的已完成交易" + ("，可见金额："+"、".join(amounts[:5]) if amounts else ""))
    summary = "；".join(summaries)
    if len(result)!=1 or not result[0] or re.search(r'不要|不用|别记|仅|只识别|识别一下|多少|分析|核对|查看|[?？]|取消|不记|先看|转账',instruction):
        return None, '', summary+"。未记账，请补充单笔金额和用途，或单独发送一张交易详情。"
    direction,money,when,merchant = result[0]
    note = merchant or "图片记账"
    if merchant and direction == '支出' and not merchant.endswith('消费'):
        note += '消费'
    # Receipt branding is not evidence that the user selected a ledger account.
    if re.search(r'预算|修改|删除|撤销|查询|统计|对比|分类排行|上个月|别保存|不保存|只看|仅识别|先识别',instruction):
        return None, '', summary + "。未记账。"
    account = '' if re.search(r'支付宝|微信|银行卡|现金|账户',instruction) else '无账户'
    request = f"{direction} {when} {instruction} {merchant} {account}"
    return dict(money=money,title=note,note=note), request, summary
