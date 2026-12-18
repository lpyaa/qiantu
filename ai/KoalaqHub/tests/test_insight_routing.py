from koalaq_hub.core.chat.insight_routing import insight_topic_for_request


def test_budget_phrases_route_to_budget_insights():
    assert insight_topic_for_request("这个月每天还能花多少钱") == "budget"
    assert insight_topic_for_request("预算还剩多少") == "budget"


def test_monthly_spending_variants_route_to_summary_insights():
    assert insight_topic_for_request("这个月一共花了多少钱") == "summary"
    assert insight_topic_for_request("本月总共支出多少") == "summary"
