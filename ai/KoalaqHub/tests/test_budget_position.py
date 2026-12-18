import asyncio
import json
from types import SimpleNamespace
from unittest.mock import patch

import httpx
import pytest
from koalaq_hub.tools.builtin import easy_accounts


@pytest.mark.parametrize("configured", [True, False])
def test_budget_status_not_forecast(configured):
    def respond(request):
        if request.url.path == "/budget/insights":
            data = dict(spent=3500, budget=4000, remaining=-100, overBudget=True, forecast=4100)
        else:
            assert request.url.path == "/budget/summary"
            data = dict(configured=configured, budget=4000, spent=3500, remaining=500,
                        planned=600, projectedRemaining=-100, dailyAvailable=0)
        return httpx.Response(200, json={"code": 0, "data": data})

    client = SimpleNamespace(base_url="http://example.test", _build_headers=lambda: {},
                             async_client=lambda: httpx.AsyncClient(transport=httpx.MockTransport(respond)))
    with patch.object(easy_accounts, "_get_client", return_value=client):
        result = asyncio.run(easy_accounts.FinancialInsightsTool().execute({"topic": "budget"}, {}))
    assert result["success"], result
    data = json.loads(result["result"])
    assert data["remaining"] == (500 if configured else None)
    assert data["projectedRemaining"] == (-100 if configured else None)
    assert data["overBudget"] is (False if configured else None)
    assert data["forecastOverBudget"] is (True if configured else None)
