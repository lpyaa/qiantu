"""Deterministic routing for common Chinese financial questions."""


def insight_topic_for_request(request_text: str):
    text = str(request_text or "").lower()
    if not text:
        return None
    if any(word in text for word in ("预算", "还能花", "还可以花", "日均可用", "超预算", "预算使用")):
        return "budget"
    if any(word in text for word in ("花在哪", "分类排行", "分类占比", "哪类", "餐饮占比", "购物占比")):
        return "categories"
    if any(word in text for word in ("上个月", "上周期", "相比", "同比", "环比", "多花", "少花")):
        return "comparison"
    if any(word in text for word in ("大额", "异常消费", "异常支出", "超出平时")):
        return "anomalies"
    if any(word in text for word in (
        "本月花了", "这个月花了", "本月支出", "这个月支出",
        "本月一共", "这个月一共", "本月总共", "这个月总共",
        "本月消费", "这个月消费", "本月花费", "这个月花费",
        "周期花费", "月度花费", "收支概览", "财务概览",
    )):
        return "summary"
    return None
