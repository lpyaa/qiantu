"""
EasyAccounts 内部工具集
个人财务管理系统的工具接口
"""

import json
import datetime
import asyncio
import time
import re
from typing import Any, Dict, List, Optional

import httpx

from ..base import BaseTool, ToolParam, tool
from ..registry import register_tool
from ..error_codes import (
    E_FLOW_NOT_FOUND,
    E_PARAM_INVALID,
    E_PARAM_MISSING,
    ToolError,
    from_backend_response,
    from_exception,
    make_error,
)
from ...config.settings import config
from ...accounting_semantics import (
    accounting_date_for_request,
    accounting_handle_for_request,
    accounting_time_for_request,
    select_accounting_type,
    allows_multiple_accounting_entries,
)


# ==============================================================================
#                              参数定义
# ==============================================================================

# 年度统计参数
YEAR_STATISTICS_PARAMS = [
    ToolParam(
        name="year",
        param_type="integer",
        description="年份，必填。请先使用current_date工具获取当前年份",
        required=True
    )
]

# 流水查询参数
FLOWS_PARAMS = [
    ToolParam(
        name="title",
        param_type="string",
        description="操作标题，用于前端显示，如'查询12月支出'、'本月餐饮消费'",
        required=True
    ),
    ToolParam(
        name="handle",
        param_type="integer",
        description="收支类型：0=只看收入，1=只看支出，2=只看转账，3=全部。看全部必须传3，不是0。必填",
        required=True
    ),
    ToolParam(
        name="accountId",
        param_type="integer",
        description="账户ID，可选。使用accounts工具获取",
        required=False
    ),
    ToolParam(
        name="startDate",
        param_type="string",
        description="开始日期，格式严格yyyy-MM-dd（10位，如2026-04-09，不要写2026-4-9）",
        required=False
    ),
    ToolParam(
        name="endDate",
        param_type="string",
        description="结束日期，格式严格yyyy-MM-dd（10位）",
        required=False
    ),
    ToolParam(
        name="note",
        param_type="string",
        description="备注关键字，模糊匹配（LIKE）。只传单个关键字，尽量简短",
        required=False
    ),
    ToolParam(
        name="singleMonth",
        param_type="boolean",
        description="是否单月查询。设为true时只看startDate所在月（取yyyy-MM），endDate被忽略",
        required=False
    ),
    ToolParam(
        name="types",
        param_type="array",
        description="分类ID列表。组内OR；选父分类会自动包含其全部子分类。使用types工具获取分类ID",
        required=False,
        items={"type": "integer"}
    ),
    ToolParam(
        name="analysis",
        param_type="boolean",
        description="是否分析占比。设为true可查看每笔流水的收入/支出占比",
        required=False
    ),
    ToolParam(
        name="orderBy",
        param_type="integer",
        description="排序方式：0=金额升序，1=金额降序，2=时间排序",
        required=False
    )
]

# 对话式财务洞察参数
FINANCIAL_INSIGHTS_PARAMS = [
    ToolParam(
        name="topic",
        param_type="string",
        description="查询主题：summary=本周期概览，budget=预算剩余和日均可用，categories=支出分类排行，comparison=与上周期对比，anomalies=大额/异常消费。默认summary",
        required=False,
        enum=["summary", "budget", "categories", "comparison", "anomalies"]
    )
]

# 添加流水参数
ADD_FLOW_PARAMS = [
    ToolParam(
        name="title",
        param_type="string",
        description="操作标题，用于前端显示，如'记录午餐支出'、'添加工资收入'；省略时由系统根据用户原话生成",
        required=False
    ),
    ToolParam(
        name="accountId",
        param_type="integer",
        description="账户ID，可选。用户未说明支付账户时不要追问，留空表示未指定账户；使用accounts工具获取",
        required=False
    ),
    ToolParam(
        name="typeId",
        param_type="integer",
        description="分类ID。优先使用types工具获取；省略时系统会根据用户原话和服务端真实分类自动补齐",
        required=False
    ),
    ToolParam(
        name="actionId",
        param_type="integer",
        description="动作ID。优先从types返回的节点action.id字段获取；省略时系统会按收支语义自动补齐。actionId 不是 handle 值",
        required=False
    ),
    ToolParam(
        name="money",
        param_type="string",
        description="金额，必填。只传正数，2位小数（如'30.00'）。方向由action.handle决定，不要带负号；不要预判余额（v2.6.0起允许账户负余额）",
        required=True
    ),
    ToolParam(
        name="fDate",
        param_type="string",
        description="流水业务日期，允许提前记账，预订餐食按用户指定的用餐日记录，格式严格yyyy-MM-dd（10位，如2026-04-09，不要写2026-4-9）；省略时系统使用用户原话中的日期或当天",
        required=False
    ),
    ToolParam(
        name="occurredAt",
        param_type="string",
        description="实际发生时间，可选，格式yyyy-MM-dd HH:mm:ss。明确说出时间时按用户原话填写；早餐默认08:00、午饭12:00、下午茶15:00、晚饭18:00、夜宵21:00；没有时间语义时使用当前时分",
        required=False
    ),
    ToolParam(
        name="note",
        param_type="string",
        description="备注，可选。若用户没有说明用途，工具会自动使用 #AI记账 作为默认备注；有说明时简要描述用途或来源，如'公司午餐'、'12月工资'",
        required=False
    ),
    ToolParam(
        name="accountToId",
        param_type="integer",
        description="转入账户ID。仅当action.handle=2（内部转账）时必填，其他场景不要传。使用accounts工具获取",
        required=False
    ),
    ToolParam(
        name="collect",
        param_type="boolean",
        description="是否收藏，可选，默认false",
        required=False
    )
]

# 更新流水参数
UPDATE_FLOW_PARAMS = [
    ToolParam(
        name="title",
        param_type="string",
        description="操作标题，用于前端显示，如'修改午餐金额'、'更新备注信息'",
        required=True
    ),
    ToolParam(
        name="flowId",
        param_type="integer",
        description="流水ID，必填。通过flows工具查询获取",
        required=True
    ),
    # 复用添加流水的参数（跳过title，因为已经定义了）
    *[p for p in ADD_FLOW_PARAMS if p.name != "title"]
]

# 生成Excel参数
MAKE_EXCEL_PARAMS = [
    ToolParam(
        name="title",
        param_type="string",
        description="操作标题，用于前端显示，如'导出12月账单'、'生成年度报表'",
        required=True
    ),
    ToolParam(
        name="excelName",
        param_type="string",
        description="Excel文件名称，必填。不需要扩展名，如'2025年1月账单'",
        required=True
    ),
    ToolParam(
        name="handle",
        param_type="integer",
        description="收支类型：0=只看收入，1=只看支出，2=只看转账，3=全部。看全部必须传3。必填",
        required=True
    ),
    ToolParam(
        name="accountId",
        param_type="integer",
        description="账户ID，可选",
        required=False
    ),
    ToolParam(
        name="startDate",
        param_type="string",
        description="开始日期，格式严格yyyy-MM-dd（10位）",
        required=False
    ),
    ToolParam(
        name="endDate",
        param_type="string",
        description="结束日期，格式严格yyyy-MM-dd（10位）",
        required=False
    ),
    ToolParam(
        name="note",
        param_type="string",
        description="备注关键字，模糊匹配",
        required=False
    ),
    ToolParam(
        name="singleMonth",
        param_type="boolean",
        description="是否单月查询。true时只看startDate所在月，endDate被忽略",
        required=False
    ),
    ToolParam(
        name="types",
        param_type="array",
        description="分类ID列表。组内OR；选父分类会自动包含其全部子分类",
        required=False,
        items={"type": "integer"}
    ),
    ToolParam(
        name="collect",
        param_type="boolean",
        description="是否只导出收藏的流水",
        required=False
    )
]


# ==============================================================================
#                              工具描述
# ==============================================================================

ACTIONS_DESC = (
    "获取所有收支动作(action)列表。返回每个动作的ID、名称和收支类型(handle)。"
    "仅当 types 工具返回的分类节点上 action 为 null（通用分类）时才需要调用本工具。"
    "handle 含义：0=收入，1=支出，2=内部转账。按用户的收支语义选对应 handle 的 action。"
)

ACCOUNTS_DESC = (
    "查询用户的资金账户列表，返回每个账户的 id、name 和当前余额（money，字符串）。"
    "需要 accountId、查询特定账户、或查看余额时调用。"
    "余额可能为负数（信用卡等场景），不要做余额够不够的预判。"
)

TYPES_DESC = (
    "获取记账分类树，每个节点含 id、name、actionId、handle、handleName，并附标注'可用'/'不可用'。"
    "大类和子类都可记账；优先选择与原话用途匹配的具体子类。"
    "例如午饭选午餐、晚饭选晚餐；没有对应子类则选餐饮大类，不能随意选早餐。"
)

CURRENT_DATE_DESC = (
    "获取当前服务器日期。涉及日期、周期、时间段查询前必须先调用，拿到 yyyy-MM-dd 作为参考。"
)

YEAR_STATISTICS_DESC = (
    "获取指定年份的概览：年度总收入、总支出、盈余，以及各月份的收支盈余。"
    "用户问某年/某月概况时调用。统计口径不含转账（handle=2）。"
    "需要具体流水明细时改用 flows 工具。"
)

FLOWS_DESC = (
    "按条件查询具体流水明细。仅当用户要求列出某些账目、查看明细或搜索某笔记录时使用。"
    "不要用本工具回答‘预算还剩多少’、‘本月还能花多少’、‘预计支出’或预算使用率问题；这些问题必须使用 financial_insights。"
    "支持账户、日期范围、分类、动作、关键字、收藏等组合筛选。"
    "返回流水列表 + 收支汇总（totalIn/totalOut/totalEarn，不含转账）。"
    "关键规则：handle=3 表示全部（不是 0）；types 多选组内 OR、选父分类自动包含子分类；"
    "types 与 actions 同时传组间 AND；singleMonth=true 时只看 startDate 所在月。"
    "返回超 100 条会被截断，提示用户用 make_excel 导出完整报表。"
)

ADD_FLOW_DESC = (
    "添加一条流水。流程：1) 仅明确指定账户时查询 accounts，否则留空；"
    "2) types 拿 typeId（只能用'可用'的分类）和该节点的 action；"
    "3) 节点 action 不为 null → 直接用 action.id 作为 actionId；为 null → 调 actions 按收支语义选；"
    "4) current_date 拿日期（用户没指定时）。"
    "money 只传正数 2 位小数，方向由 action.handle 决定。"
    "普通收入/支出可以不填写 accountId，表示未指定账户；仅当 action.handle=2（内部转账）时需要 accountId 和 accountToId。"
)

UPDATE_FLOW_DESC = (
    "更新已有流水。需要先用 flows 或 get_flow 拿到流水 id 和原始 from 字段。"
    "分类只能使用'可用'的分类，actionId 来源同 add_flow。"
    "注意：from 字段不传会被后端置空，必须把 get_flow 拿到的 from 原样传回去。"
)

MAKE_EXCEL_DESC = (
    "仅当用户明确要求导出、生成或发送 Excel 报表时使用，不能用于回答预算、统计或‘花了多少钱’问题。"
    "按筛选条件生成 Excel 报表。注意：本工具不返回下载链接，"
    "实际是后端生成 Excel 文件后通过邮件发送到用户配置的邮箱。"
    "流水超过 100 条或用户明确要求导出时使用。"
    "若返回 hint 提示邮件未配置（E_MAIL_NOT_CONFIGURED），告诉用户去'系统设置 → 邮件'配 SMTP。"
)

GET_FLOW_DESC = (
    "根据流水 id 获取单条流水的完整信息：账户、转入账户（仅转账）、分类、动作、金额、日期、备注、from、images 等。"
    "更新流水前必须先用本工具拿到 from 字段。"
)

# 获取流水详情参数
GET_FLOW_PARAMS = [
    ToolParam(
        name="flowId",
        param_type="integer",
        description="流水ID，必填。通过flows工具查询获取，或从add_flow/update_flow返回值获取",
        required=True
    )
]


# ==============================================================================
#                              HTTP 客户端
# ==============================================================================

class EasyAccountsClient:
    """EasyAccounts API 客户端"""

    def __init__(self, auth_token: Optional[str] = None):
        self.base_url = config.easyaccounts_url
        self.auth_token = auth_token
        # 使用 tool_execution_timeout（默认 60s），httpx 默认 5s 太短，
        # 后端 JPA+MyBatis 混用 + OSIV 偶发 5+s，会被误报为 E_TIMEOUT
        self.timeout = config.tool_execution_timeout

    def _build_headers(self, content_type: Optional[str] = None) -> Dict[str, str]:
        headers = {}
        if self.auth_token:
            headers["authorization"] = self.auth_token
        if content_type:
            headers["Content-Type"] = content_type
        return headers

    def async_client(self) -> "httpx.AsyncClient":
        """返回配置好 timeout 的 httpx 客户端，调用方用 async with 包裹。

        trust_env=True（httpx 默认）：跟随系统代理。
        EasyAccounts 后端若配置为公网域名，需要走代理才能访问；
        本地 127.0.0.1 走代理由代理客户端的 noProxy 规则放行（Clash/V2Ray 默认放行本地）。
        """
        return httpx.AsyncClient(timeout=self.timeout)

    def _handle_auth_error(self, response_text: str) -> Dict[str, Any]:
        return {
            "error": "认证失败",
            "status": 401,
            "message": "钱途系统已开启登录鉴权",
            "guidance": "请先在钱途网页端登录，然后重新连接AI对话"
        }


def _get_client(context: Dict[str, Any]) -> EasyAccountsClient:
    """从上下文获取客户端

    token 查找优先级：
    1. authorization / Authorization
    2. auth_token
    3. token
    4. easyaccounts_token
    """
    auth_token = None
    agent = context.get("agent")
    if agent:
        tool_tokens = getattr(agent, "tool_tokens", {})
        if isinstance(tool_tokens, dict):
            # 按优先级查找 token
            auth_token = (
                tool_tokens.get("authorization") or
                tool_tokens.get("Authorization") or
                tool_tokens.get("auth_token") or
                tool_tokens.get("token") or
                tool_tokens.get("easyaccounts_token")
            )
    return EasyAccountsClient(auth_token=auth_token)


def _check_response(response: httpx.Response) -> Optional[ToolError]:
    """统一的后端响应错误识别。返回 ToolError 表示需要报错；返回 None 表示成功。

    覆盖：
      - HTTP 4xx/5xx
      - HTTP 200 + BaseDto.code != 0（业务错误）
    """
    backend_code = None
    backend_msg = None
    try:
        body = response.json()
        if isinstance(body, dict):
            backend_code = body.get("code")
            backend_msg = body.get("msg")
    except Exception:
        pass

    if response.status_code != 200:
        return from_backend_response(response.status_code, backend_code, backend_msg)
    if backend_code is not None and backend_code != 0:
        return from_backend_response(response.status_code, backend_code, backend_msg)
    return None


# ==============================================================================
#                              工具实现
# ==============================================================================

@register_tool
@tool(name="actions", description=ACTIONS_DESC, parameters=[])
class ActionsTool(BaseTool):
    """获取收支动作列表"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            client = _get_client(context)
            url = f"{client.base_url}/action/getAction"

            async with client.async_client() as http_client:
                response = await http_client.get(url, headers=client._build_headers())

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                raw = response.json()
                data = raw.get("data", []) if isinstance(raw, dict) else raw

                # 格式化：只返回关键信息
                result = []
                for action in data:
                    if action.get("disable"):
                        continue
                    result.append(
                        f"actionId={action.get('id')},name={action.get('hname')},handle={action.get('handle')}"
                    )

                return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="accounts", description=ACCOUNTS_DESC, parameters=[])
class AccountsTool(BaseTool):
    """查询账户列表"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            client = _get_client(context)
            url = f"{client.base_url}/account/getAccount"

            async with client.async_client() as http_client:
                response = await http_client.get(url, headers=client._build_headers())

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                return self._success(result=json.dumps(response.json(), ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="types", description=TYPES_DESC, parameters=[])
class TypesTool(BaseTool):
    """获取分类信息"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            client = _get_client(context)
            url = f"{client.base_url}/type/getType"

            async with client.async_client() as http_client:
                response = await http_client.get(url, headers=client._build_headers())

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                raw = response.json()
                data = raw.get("data", []) if isinstance(raw, dict) and "data" in raw else (raw if isinstance(raw, list) else [])

                def format_desc(cat, usable: bool):
                    action = cat.get("action")
                    usable_str = "可用" if usable else "不可用"
                    if action:
                        return f"id={cat.get('id')},name={cat.get('tname')},actionId={action.get('id')},handle={action.get('handle')},handleName={action.get('hname')},{usable_str}"
                    return f"id={cat.get('id')},name={cat.get('tname')},actionId=null,{usable_str}"

                result = []
                for cat in data:
                    children_data = cat.get("childrenTypes") or []
                    has_children = len(children_data) > 0
                    # 后端支持直接记入大类，具体用途仍优先选子类。
                    parent_usable = True
                    # 子分类（二级）一律按叶子处理
                    children = [format_desc(child, usable=True) for child in children_data]
                    result.append({"description": format_desc(cat, usable=parent_usable), "children": children})

                return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="current_date", description=CURRENT_DATE_DESC, parameters=[])
class CurrentDateTool(BaseTool):
    """获取当前日期"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            now = datetime.datetime.now()
            result = {
                "today": now.strftime("%Y-%m-%d"),
                "year": now.strftime("%Y"),
                "month": now.strftime("%m"),
                "day": now.strftime("%d"),
                "week": now.strftime("%w")
            }
            return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(
    name="ledger_summary",
    description="只读查询真实账本的收入、支出、结余、分类、日均及同期变化。分析消费习惯、入不敷出、收入趋势时先调用，禁止猜测金额。最近默认近7天。",
    parameters=[
        ToolParam("period", "string", "统计周期，原话明确的时间优先", required=False,
                  enum=["today","yesterday","this_week","last_week","this_month","last_month","last_7_days","last_30_days","this_year"]),
        ToolParam("category", "string", "仅在明确要求某个分类时填写具体分类名，综合分析留空", required=False)
    ])
class LedgerSummaryTool(BaseTool):
    async def execute(self, arguments, context):
        from ...ledger import query_ledger, for_model
        try:
            text = context.get("request_text") or ""
            category = arguments.get("category") or ""
            report = await query_ledger(_get_client(context), text, arguments.get("period"),
                                        category if category in text else "")
            return self._success(result=json.dumps(for_model(report), ensure_ascii=False))
        except Exception as exc:
            return self._error(error_obj=from_exception(exc))


@register_tool
@tool(
    name="financial_insights",
    description=(
        "查询账本生成对话式财务洞察，用于预算及异常检测，收支结余分析使用ledger_summary。只读工具，不修改预算或账目。"
        "只要用户提到预算、预算剩余、还能花多少、日均可用、预计支出或预算使用率，必须调用本工具，禁止调用flows或make_excel。"
        "根据用户问题选择 topic：本月/本周期花了多少用summary，预算还剩多少用budget，"
        "钱花在哪用categories，比上月多多少用comparison，找大额消费用anomalies。"
        "金额、预测和异常阈值均由后端规则计算，回答时必须引用返回的依据。"
    ),
    parameters=FINANCIAL_INSIGHTS_PARAMS,
)
class FinancialInsightsTool(BaseTool):
    """对话式财务洞察只读查询。"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            client = _get_client(context)
            async with client.async_client() as http_client:
                response = await http_client.get(
                    f"{client.base_url}/budget/insights",
                    headers=client._build_headers(),
                )
                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)
                body = response.json()
                data = body.get("data", body) if isinstance(body, dict) else body
                topic = arguments.get("topic") or "summary"
                if topic == "budget":
                    result = {k: data.get(k) for k in (
                        "cycleStart", "cycleEnd", "budget", "spent", "forecast", "remaining", "dailyAverage", "overBudget"
                    )}
                elif topic == "categories":
                    result = {"cycleStart": data.get("cycleStart"), "spent": data.get("spent"), "categories": data.get("categories", [])}
                elif topic == "comparison":
                    result = {k: data.get(k) for k in ("cycleStart", "cycleEnd", "spent", "previousSpent", "monthOverMonthRate")}
                elif topic == "anomalies":
                    result = {"cycleStart": data.get("cycleStart"), "anomalyCount": data.get("anomalyCount"),
                              "insights": [item for item in data.get("insights", []) if item.get("type") == "ANOMALY"]}
                else:
                    result = {k: data.get(k) for k in (
                        "cycleStart", "cycleEnd", "budget", "spent", "forecast", "remaining", "dailyAverage",
                        "previousSpent", "monthOverMonthRate", "overBudget", "anomalyCount", "categories", "insights"
                    )}
                if topic not in ("categories", "comparison", "anomalies"):
                    summary_response = await http_client.get(
                        f"{client.base_url}/budget/summary", headers=client._build_headers(),
                    )
                    err = _check_response(summary_response)
                    if err:
                        return self._error(error_obj=err)
                    summary = summary_response.json()["data"]
                    configured = bool(summary.get("configured"))
                    result.update({
                        "configured": configured,
                        "budget": summary["budget"] if configured else None,
                        "remaining": summary["remaining"] if configured else None,
                        "planned": summary["planned"],
                        "projectedRemaining": summary["projectedRemaining"] if configured else None,
                        "dailyAvailable": summary["dailyAvailable"] if configured else None,
                        "overBudget": float(summary["remaining"]) < 0 if configured else None,
                        "forecastOverBudget": data.get("overBudget") if configured else None,
                        "说明": "预算仅衡量预算内支出，remaining为预算减已花，projectedRemaining另扣待付。未设置预算不判断超支。收入减实际支出才是结余，不能从预算推算收入或账户余额。",
                    })
                result["topic"] = topic
                return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="year_statistics", description=YEAR_STATISTICS_DESC, parameters=YEAR_STATISTICS_PARAMS)
class YearStatisticsTool(BaseTool):
    """获取年度统计"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            year = arguments.get("year")
            if not year:
                return self._error(code=E_PARAM_MISSING, message="缺少必要参数: year")

            client = _get_client(context)
            url = f"{client.base_url}/home/getHomeInfoV2/{year}"

            async with client.async_client() as http_client:
                response = await http_client.get(url, headers=client._build_headers())

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                return self._success(result=json.dumps(response.json(), ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="flows", description=FLOWS_DESC, parameters=FLOWS_PARAMS)
class FlowsTool(BaseTool):
    """查询流水"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            handle = arguments.get("handle")
            if handle is None:
                return self._error(code=E_PARAM_MISSING, message="缺少必要参数: handle")
            if int(handle) > 3 or int(handle) < 0:
                return self._error(code=E_PARAM_INVALID, message="handle 取值非法，仅允许 0/1/2/3")

            client = _get_client(context)
            url = f"{client.base_url}/screen/getFlowByScreen"

            payload = {
                "accountId": arguments.get("accountId"),
                "actions": [],
                "chooseHandle": handle,
                "collect": "false",
                "endDate": arguments.get("endDate"),
                "note": arguments.get("note"),
                "singleMonth": arguments.get("singleMonth"),
                "startDate": arguments.get("startDate"),
                "types": arguments.get("types"),
            }
            payload = {k: v for k, v in payload.items() if v is not None}

            async with client.async_client() as http_client:
                response = await http_client.post(
                    url,
                    headers=client._build_headers(content_type="application/json"),
                    json=payload
                )

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                flows_data = response.json()
                data = flows_data.get("data", {})
                totalIn, totalOut, totalEarn = data.get("totalIn", "0"), data.get("totalOut", "0"), data.get("totalEarn", "0")
                flows = data.get("flows", [])
                total_count = len(flows)

                # 排序
                orderBy = arguments.get("orderBy")
                if orderBy == 0:
                    flows.sort(key=lambda x: float(x.get("money", 0)))
                elif orderBy == 1:
                    flows.sort(key=lambda x: float(x.get("money", 0)), reverse=True)

                # 截断
                MAX_FLOWS = 100
                is_truncated = total_count > MAX_FLOWS
                if is_truncated:
                    flows = flows[:MAX_FLOWS]

                # 格式化
                analysis = arguments.get("analysis", False)
                flows_list = []
                for flow in flows:
                    parts = [
                        f"流水ID:{flow.get('id')}", f"收支:{flow.get('hname')}", f"金额:{flow.get('money')}",
                        f"账户:{flow.get('aname')}", f"分类:{flow.get('tname')}", f"时间:{flow.get('fdate')}"
                    ]
                    if analysis:
                        money = float(flow.get("money", 0))
                        if handle == 0 and float(totalIn) > 0:
                            parts.append(f"占比:{money/float(totalIn)*100:.2f}%")
                        elif handle == 1 and float(totalOut) > 0:
                            parts.append(f"占比:{money/float(totalOut)*100:.2f}%")
                    if flow.get('toAName'):
                        parts.append(f"转到:{flow.get('toAName')}")
                    if flow.get('note'):
                        parts.append(f"备注:{flow.get('note')}")
                    flows_list.append(";".join(parts))

                # 构建前端可直接使用的查询参数（与前端调用接口一致）
                query_params = {
                    "accountId": arguments.get("accountId"),
                    "actions": [],
                    "chooseHandle": handle,
                    "collect": "false",
                    "endDate": arguments.get("endDate"),
                    "note": arguments.get("note"),
                    "singleMonth": arguments.get("singleMonth"),
                    "startDate": arguments.get("startDate"),
                    "types": arguments.get("types"),
                }
                # 移除 None 值
                query_params = {k: v for k, v in query_params.items() if v is not None}

                result = {
                    "summary": f"收入={totalIn},支出={totalOut},盈余={totalEarn}",
                    "flows": flows_list,
                    "total_count": total_count,
                    "returned_count": len(flows_list),
                    "is_truncated": is_truncated,
                    "queryParams": query_params  # 前端可直接用于调用筛选接口
                }
                if is_truncated:
                    result["notice"] = f"共{total_count}条，仅返回前{MAX_FLOWS}条，建议使用make_excel导出完整报表"

                return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="add_flow", description=ADD_FLOW_DESC, parameters=ADD_FLOW_PARAMS)
class AddFlowTool(BaseTool):
    """添加流水"""

    # 一轮用户消息只允许写入一笔。模型可能把同一笔账改写成不同备注，
    # 因此不能按流水参数去重。
    _dedupe_cache: Dict[str, tuple[float, Dict[str, Any]]] = {}
    _dedupe_lock: Optional[asyncio.Lock] = None
    _dedupe_ttl_seconds = 300

    @staticmethod
    def _normalize_occurred_at(arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        normalized = dict(arguments)
        text = str(context.get("request_text") or "")

        # request_text 为空时通常是内部调用；保留调用方明确传入的时间。
        if not text and normalized.get("occurredAt"):
            return normalized
        date = normalized.get("fDate") or accounting_date_for_request(text)
        normalized["occurredAt"] = f"{date} {accounting_time_for_request(text)}"
        return normalized

    # 分类名称由用户自行维护，不能依赖固定的数据库 id。这里保留一组
    # 常见中文表达，用于在模型把“购物”误选成“餐饮”等有效分类时纠正
    # typeId；真正的候选名称仍以服务端 types 接口返回值为准。
    _TYPE_KEYWORDS = {
        "购物": ("购物", "买", "购买", "采购", "淘宝", "京东", "拼多多", "超市", "商场", "日用品", "衣服", "鞋", "化妆", "数码", "家居", "家具", "礼物", "网购"),
        "餐饮": ("午饭", "午餐", "晚饭", "晚餐", "早餐", "早饭", "吃饭", "餐饮", "饭", "菜", "外卖", "咖啡", "奶茶", "零食", "餐厅", "火锅", "烧烤"),
        "交通": ("交通", "打车", "出租车", "滴滴", "地铁", "公交", "公交车", "高铁", "火车", "机票", "加油", "停车", "过路费"),
        "住房": ("房租", "租房", "住宿", "酒店", "水费", "电费", "燃气", "物业"),
        "医疗": ("看病", "医疗", "医院", "买药", "药品", "挂号"),
    }

    @classmethod
    def _semantic_type(cls, text: str, types: list[dict], wanted_handle: int = 1,
                       allow_fallback: bool = True) -> Optional[dict]:
        """Find the best usable type whose name matches the user wording."""
        return select_accounting_type(text, types, wanted_handle, allow_fallback)

    @classmethod
    def _dedupe_key(cls, context: Dict[str, Any]) -> Optional[str]:
        """Return the idempotency key for one user turn.

        The round id is intentionally part of the key: two separate user
        requests in the same conversation may legitimately contain identical
        amounts/notes, while repeated model tool calls for one turn must not
        create multiple rows.  Returning ``None`` when the round is unknown
        keeps standalone tool executions backwards compatible.
        """
        conversation_id = context.get("conversation_id")
        round_id = context.get("round_id")
        if not conversation_id or not round_id:
            return None
        return json.dumps(
            [context.get("user_id"), conversation_id, round_id],
            ensure_ascii=False,
            separators=(",", ":"),
        )

    @staticmethod
    def _normalize_request_date(arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        """Normalize the business date from the original user request.

        Small local models occasionally swap ``10.11`` into ``2023-11-10``
        or invent a year.  The tool layer has the original user text, so it
        can deterministically preserve an explicit date and otherwise use
        today's Asia/Shanghai date instead of trusting an hallucinated value.
        """
        normalized = dict(arguments)
        text = str(context.get("request_text") or "")
        try:
            normalized["fDate"] = accounting_date_for_request(text)
        except ValueError:
            # Keep the model value so the normal parameter/backend validation
            # can return a structured error for genuinely invalid dates.
            pass
        return normalized

    async def _repair_references(
        self,
        client: EasyAccountsClient,
        http_client: httpx.AsyncClient,
        arguments: Dict[str, Any],
        context: Dict[str, Any],
    ) -> Dict[str, Any]:
        """校正模型偶尔生成的过期 ID，并按用户语义纠正有效但错误的分类。

        本地 EasyAccounts 的账户、分类和动作 ID 由数据库初始化数据决定，
        不同安装实例可能不同。模型如果跳过查询工具，常会沿用示例中的
        1/2/1，导致后端以 50001 结束请求。这里仅在 ID 不存在时修正，
        有效 ID 在没有明显语义线索时保持不变；若用户明确说购物、餐饮等，
        则优先选服务端分类树中名称匹配的可用分类。
        """
        repaired = dict(arguments)
        try:
            accounts_resp, types_resp, actions_resp = await __import__("asyncio").gather(
                http_client.get(f"{client.base_url}/account/getAccount", headers=client._build_headers()),
                http_client.get(f"{client.base_url}/type/getType", headers=client._build_headers()),
                http_client.get(f"{client.base_url}/action/getAction", headers=client._build_headers()),
            )
            accounts = accounts_resp.json().get("data", []) if accounts_resp.status_code == 200 else []
            types = types_resp.json().get("data", []) if types_resp.status_code == 200 else []
            actions = actions_resp.json().get("data", []) if actions_resp.status_code == 200 else []
            action_ids = {item.get("id") for item in actions}

            original_text = str(context.get("request_text") or "").strip()
            # 原话未提及账户时，即使模型猜中了有效 ID 也不关联。
            if accounting_handle_for_request(original_text) != 2:
                names = {a["id"]: a["name"] for a in accounts or []
                         if a.get("name") and a["name"] in original_text and not a.get("disable")}
                ids = [key for key, name in names.items()
                       if not any(name != other and name in other for other in names.values())]
                chosen = repaired.get("accountId")
                if "无账户" in original_text or "不指定账户" in original_text:
                    chosen = None
                elif len(ids) == 1 and not allows_multiple_accounting_entries(original_text):
                    chosen = ids[0]
                elif chosen not in ids:
                    chosen = None
                repaired["accountId"] = chosen
                repaired.pop("accountToId", None)

            entry_text = " ".join(str(repaired.get(k) or "") for k in ("title", "note")).strip()
            # 单笔以原话为准，不能让模型错误生成的“早餐”备注覆盖“午餐”。
            # 多笔请求则按本次工具调用的条目用途匹配，避免每笔都选同一餐次。
            request_text = entry_text if allows_multiple_accounting_entries(original_text) and entry_text else original_text or entry_text
            wanted_handle = 0 if original_text.startswith("收入 ") else accounting_handle_for_request(request_text)
            semantic_type = self._semantic_type(
                request_text, types, wanted_handle, allow_fallback=False
            )
            if semantic_type is not None:
                # Correct even a valid-but-wrong model choice (the original
                # bug was shopping being persisted as dining).
                repaired["typeId"] = semantic_type.get("id")
                semantic_action = semantic_type.get("action")
                if semantic_action and semantic_action.get("id") in action_ids:
                    repaired["actionId"] = semantic_action.get("id")
            else:
                # 没有用途依据时不保留模型碰巧选中的首个子类。
                # 只回退到真实配置中的“其他”，没有安全候选则提示补充分类。
                fallback_type = self._semantic_type(request_text, types, wanted_handle, allow_fallback=True)
                repaired["typeId"] = fallback_type.get("id") if fallback_type else None

            selected_type = semantic_type if semantic_type is not None else fallback_type
            if selected_type:
                repaired["resolvedCategory"] = selected_type.get("tname") or selected_type.get("name")

            # 收支方向同样由用户原话强制校正，不能保留模型给出的“有效但
            # 方向错误”的 actionId。
            current_action = next(
                (item for item in actions if item.get("id") == repaired.get("actionId")),
                None,
            )
            if actions and (not current_action or current_action.get("handle") != wanted_handle):
                matching = [item for item in actions if item.get("handle") == wanted_handle and not item.get("disable")]
                repaired["actionId"] = matching[0].get("id") if matching else None
        except Exception:
            # 无法取得真实分类时也不能保留模型猜测的首个子类。
            repaired["typeId"] = None
            return repaired
        return repaired

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            # 金额无法可靠推断，仍然必须由模型提供。分类、收支动作和日期
            # 则可以依据用户原话及服务端真实数据确定性补齐，不能因为本地
            # 小模型偶发漏参就在同一轮反复调用 add_flow。
            if "money" not in arguments:
                return self._error(code=E_PARAM_MISSING, message="缺少必要参数: money")

            client = _get_client(context)
            url = f"{client.base_url}/flow/addFlow"

            # Correct model date hallucinations before constructing the HTTP
            # payload.  This is intentionally limited to add_flow; historical
            # update_flow requests must preserve their supplied business date.
            arguments = self._normalize_request_date(arguments, context)
            arguments = self._normalize_occurred_at(arguments, context)

            # 处理备注，自动追加 #AI记账 标记
            note = arguments.get("note", "")
            if note and not context.get("receipt_image") and "#AI记账" not in note:
                note = f"{note} #AI记账"
            elif not note:
                note = "#AI记账"

            # 金额修正：去掉负号，系统根据收支类型自动处理正负
            money = str(arguments["money"]).strip()
            if money.startswith("-"):
                money = money[1:]

            async with client.async_client() as http_client:
                original_arguments = dict(arguments)
                arguments = await self._repair_references(client, http_client, arguments, context)
                required = ["typeId", "actionId", "fDate"]
                if accounting_handle_for_request(context.get("request_text") or "") == 2:
                    required.extend(["accountId", "accountToId"])
                for param in required:
                    if arguments.get(param) is None:
                        return self._error(
                            code=E_PARAM_MISSING,
                            message="无法确定账单分类，请补充具体用途或选择分类。" if param == "typeId" else f"无法自动确定必要参数: {param}",
                            hint="本轮未保存账单；请说明用途，或设置一个适用的大类、子类或其他分类。" if param == "typeId" else "本轮已停止重复尝试，请先检查账户和分类配置后重试。",
                            retryable=False,
                        )

                payload = {
                    "accountId": arguments.get("accountId"),
                    "typeId": arguments["typeId"],
                    "actionId": arguments["actionId"],
                    "money": money,
                    "fDate": arguments["fDate"],
                    "occurredAt": arguments.get("occurredAt"),
                    "note": note,
                    "collect": arguments.get("collect", False),
                    "createDate": datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
                    "from": "ai"
                }
                if arguments.get("accountToId") is not None:
                    payload["accountToId"] = arguments["accountToId"]
                if context.get("receipt_image"):
                    payload["images"] = [context["receipt_image"]]
                    if context.get("image_time"):
                        payload["occurredAt"] = context["image_time"]
                        payload["fDate"] = context["image_time"][:10]
                dedupe_key = self._dedupe_key(context)

                # 检查和写入放在同一把锁中，防止同一批并发 tool call 穿透去重缓存。
                if self.__class__._dedupe_lock is None:
                    self.__class__._dedupe_lock = asyncio.Lock()
                async with self.__class__._dedupe_lock:
                    now = time.monotonic()
                    # 清理过期轮次，避免常驻服务的缓存无限增长。
                    self.__class__._dedupe_cache = {
                        key: value for key, value in self.__class__._dedupe_cache.items()
                        if now - value[0] < self._dedupe_ttl_seconds
                    }
                    cached = self.__class__._dedupe_cache.get(dedupe_key) if dedupe_key else None
                    if cached and now - cached[0] < self._dedupe_ttl_seconds:
                        duplicate_result = dict(cached[1])
                        duplicate_result["duplicate"] = True
                        return self._success(result=json.dumps(duplicate_result, ensure_ascii=False))

                    response = await http_client.post(
                        url,
                        headers=client._build_headers(content_type="application/json"),
                        json=payload
                    )

                    err = _check_response(response)
                    if err:
                        return self._error(error_obj=err)

                    resp_data = response.json()
                    # 成功：data 是对象 {"id": 123}
                    flow_id = None
                    if isinstance(resp_data.get("data"), dict):
                        flow_id = resp_data["data"].get("id")

                    result = {
                        "success": True,
                        "message": "流水添加成功",
                        "flowId": flow_id,  # 前端可直接用于查看详情
                        "money": money,
                        "fDate": payload["fDate"],
                        "occurredAt": payload.get("occurredAt"),
                        "accountId": payload.get("accountId"),
                        "note": note,
                        "category": arguments.get("resolvedCategory"),
                        "referencesRepaired": any(
                            original_arguments.get(k) != arguments.get(k)
                            for k in ("accountId", "typeId", "actionId")
                        )
                    }
                    if dedupe_key:
                        self.__class__._dedupe_cache[dedupe_key] = (now, result)
                    return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="update_flow", description=UPDATE_FLOW_DESC, parameters=UPDATE_FLOW_PARAMS)
class UpdateFlowTool(BaseTool):
    """更新流水"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            required = ["flowId", "typeId", "actionId", "money", "fDate"]
            for param in required:
                if param not in arguments:
                    return self._error(code=E_PARAM_MISSING, message=f"缺少必要参数: {param}")

            flow_id = arguments["flowId"]
            client = _get_client(context)
            url = f"{client.base_url}/flow/updateFlow/{flow_id}"

            # 处理备注，自动追加 #AI更新 标记
            note = arguments.get("note", "")
            if note and "#AI更新" not in note:
                note = f"{note} #AI更新"
            elif not note:
                note = "#AI更新"

            # 金额修正：去掉负号，系统根据收支类型自动处理正负
            money = str(arguments["money"]).strip()
            if money.startswith("-"):
                money = money[1:]

            payload = {
                "accountId": arguments.get("accountId"),
                "typeId": arguments["typeId"],
                "actionId": arguments["actionId"],
                "money": money,
                "fDate": arguments["fDate"],
                "note": note,
                "collect": arguments.get("collect", False),
                "createDate": datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
                "from": "ai"
            }
            if arguments.get("accountToId") is not None:
                payload["accountToId"] = arguments["accountToId"]

            async with client.async_client() as http_client:
                response = await http_client.put(
                    url,
                    headers=client._build_headers(content_type="application/json"),
                    json=payload
                )

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                return self._success(result=json.dumps({
                    "success": True,
                    "message": f"流水ID={flow_id}更新成功",
                    "flowId": flow_id  # 前端可直接用于查看详情
                }, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="make_excel", description=MAKE_EXCEL_DESC, parameters=MAKE_EXCEL_PARAMS)
class MakeExcelTool(BaseTool):
    """生成Excel报表"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            excel_name = arguments.get("excelName")
            handle = arguments.get("handle")
            if not excel_name:
                return self._error(code=E_PARAM_MISSING, message="缺少必要参数: excelName")
            if handle is None:
                return self._error(code=E_PARAM_MISSING, message="缺少必要参数: handle")
            if int(handle) > 3 or int(handle) < 0:
                return self._error(code=E_PARAM_INVALID, message="handle 取值非法，仅允许 0/1/2/3")

            client = _get_client(context)
            url = f"{client.base_url}/screen/makeExcel?excelName={excel_name}"

            payload = {
                "accountId": arguments.get("accountId"),
                "actions": [],
                "chooseHandle": handle,
                "endDate": arguments.get("endDate"),
                "note": arguments.get("note"),
                "singleMonth": arguments.get("singleMonth"),
                "startDate": arguments.get("startDate"),
                "types": arguments.get("types"),
                "collect": str(arguments.get("collect", False)).lower()
            }
            payload = {k: v for k, v in payload.items() if v is not None}

            async with client.async_client() as http_client:
                response = await http_client.post(
                    url,
                    headers=client._build_headers(content_type="application/json"),
                    json=payload
                )

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                # 后端返回 {success, log}，不含下载链接（实际是发邮件）
                result = response.json()
                data = result.get("data", {}) if isinstance(result, dict) else {}
                return self._success(result=json.dumps({
                    "success": data.get("success", True),
                    "message": "Excel 报表已生成（通过邮件发送到用户邮箱）",
                    "log": data.get("log", "")
                }, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))


@register_tool
@tool(name="get_flow", description=GET_FLOW_DESC, parameters=GET_FLOW_PARAMS)
class GetFlowTool(BaseTool):
    """根据ID获取流水详情"""

    async def execute(self, arguments: Dict[str, Any], context: Dict[str, Any]) -> Dict[str, Any]:
        try:
            flow_id = arguments.get("flowId")
            if flow_id is None:
                return self._error(code=E_PARAM_MISSING, message="缺少必要参数: flowId")

            client = _get_client(context)
            url = f"{client.base_url}/flow/getFlow/{flow_id}"

            async with client.async_client() as http_client:
                response = await http_client.get(url, headers=client._build_headers())

                # 特殊：getFlow 不存在的 id 用了 code=403, msg="未查询到该条记录"
                # 直接映射为 E_FLOW_NOT_FOUND，不交给通用 _check_response
                try:
                    resp_data = response.json() if response.status_code == 200 else None
                except Exception:
                    resp_data = None
                if isinstance(resp_data, dict) and resp_data.get("code") == 403:
                    return self._error(
                        error_obj=make_error(
                            E_FLOW_NOT_FOUND,
                            metadata={"flowId": flow_id, "backend_msg": resp_data.get("msg")},
                        )
                    )

                err = _check_response(response)
                if err:
                    return self._error(error_obj=err)

                resp_data = response.json()
                data = resp_data.get("data", {})
                if not data:
                    return self._error(
                        error_obj=make_error(E_FLOW_NOT_FOUND, metadata={"flowId": flow_id})
                    )

                # 格式化返回结果
                result = {
                    "flowId": data.get("id"),
                    "money": data.get("money"),
                    "date": data.get("fdate"),
                    "note": data.get("note"),
                    "collect": data.get("collect"),
                    "from": data.get("from"),
                    "images": data.get("images", []),
                    # 账户信息
                    "account": {
                        "id": data.get("account", {}).get("id"),
                        "name": data.get("account", {}).get("aname"),
                        "balance": data.get("account", {}).get("money")
                    } if data.get("account") else None,
                    # 转入账户（内部转账时）
                    "accountTo": {
                        "id": data.get("accountTo", {}).get("id"),
                        "name": data.get("accountTo", {}).get("aname"),
                        "balance": data.get("accountTo", {}).get("money")
                    } if data.get("accountTo") else None,
                    # 收支动作
                    "action": {
                        "id": data.get("action", {}).get("id"),
                        "handle": data.get("action", {}).get("handle"),
                        "name": data.get("action", {}).get("hname")
                    } if data.get("action") else None,
                    # 分类信息
                    "type": {
                        "id": data.get("type", {}).get("id"),
                        "name": data.get("type", {}).get("tname"),
                        "parent": data.get("type", {}).get("parent")
                    } if data.get("type") else None
                }

                return self._success(result=json.dumps(result, ensure_ascii=False))
        except Exception as e:
            return self._error(error_obj=from_exception(e))
