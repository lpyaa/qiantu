"""
基础聊天处理器 - 包含公共业务逻辑
"""

from abc import ABC, abstractmethod
import asyncio
from ..receipt_ocr import read_receipts
import json
from typing import Any, Dict, List, Optional

from ...config.settings import config
from ...models.agent import Agent
from ..executor import SubAgentExecutor
from ..executor import ToolExecutor as MCPToolExecutor  # MCP工具执行器
from ..history_manager import HistoryManager
from ..llm.enhanced_llm_client import LLMResponse, TokenUsage, ToolCall
from ..logging_utils import ManagerLogger
from ..summary_manager import SummaryManager
from ..tool.mcp.mcp_tool_manager import ToolManager
from ..websocket_handler import MessageBuilder, WebSocketMessage
from ...tools import tool_executor as inner_tool_executor  # 内部工具执行器
from ...accounting_semantics import (
    allows_multiple_accounting_entries,
    single_accounting_arguments_for_request,
)
from copy import copy
from ...ledger import ledger_question
from .insight_routing import insight_topic_for_request


class BaseChatProcessor(ABC):
    """聊天处理器基类 - 包含公共业务逻辑"""

    def __init__(self, history_manager: HistoryManager, tool_manager: ToolManager,  summary_manager: SummaryManager):
        """初始化基础聊天处理器

        Args:
            history_manager: 历史记录管理器
            tool_manager: 工具管理器
            llm_client: LLM客户端
            summary_manager: 总结管理器
        """
        self.history_manager = history_manager
        self.tool_manager = tool_manager
        self.summary_manager = summary_manager

        # 初始化日志记录器
        self.logger = ManagerLogger(f"{self.__class__.__name__}")

        # 初始化执行器（需要在子类中完成，因为需要额外的依赖）
        self.mcp_tool_executor: MCPToolExecutor = None  # MCP工具执行器
        self.agent_executor: SubAgentExecutor = None  # Agent执行器

        # 内部工具执行器（使用全局单例）
        self.inner_tool_executor = inner_tool_executor

        # 存储当前处理的Agent实例
        self.agent = None

        # 停止机制：保存当前 LLM 客户端引用
        self.current_llm_client = None

    @abstractmethod
    async def call_llm(self, agent: Agent, messages: list, conversation_id: str):
        """调用LLM - 子类必须实现"""
        pass

    @abstractmethod
    async def send_message(self, conversation_id: str, message: WebSocketMessage):
        """发送消息 - 子类必须实现"""
        pass

    @abstractmethod
    def get_result(self):
        """获取处理结果 - 子类必须实现"""
        pass

    async def process_message(self, agent: Agent,
                              message: str, 
                              user_id: str, 
                              conversation_id: str, 
                              round_id: str = None,
                              recursion_depth: int = None, 
                              is_call_tool: bool = False, 
                              **kwargs) -> Any:  # fmt: skip
        """处理消息的公共逻辑

        Args:
            agent: Agent实例
            message: 用户消息
            user_id: 用户ID
            conversation_id: 会话ID
            round_id: 当前轮次ID（可选）
            recursion_depth: 当前递归深度（可选，默认用self.recursion_depth）
            is_call_tool: 是否为工具调用响应
            **kwargs: 其他参数

        Returns:
            处理结果（HTTP返回内容，WebSocket返回None）
        """
        # 保存agent引用
        self.agent = agent
        
        try:
            if recursion_depth is None:
                recursion_depth = agent.tool_round

            # 1. 加载历史记录,如果会话不存在，则创建会话
            self.history_manager.load_history(agent=agent,user_id=user_id, conversation_id=conversation_id)
            round_id = self.history_manager.load_round(
                agent=agent,
                user_id=user_id, 
                conversation_id=conversation_id, 
                round_id=round_id)

            receipt = None
            if not is_call_tool and kwargs.get('image_count'):
                images = kwargs.get('attachments') or []
                if len(images) != kwargs['image_count']:
                    receipt = (None, '', '图片读取失败，未记账。请重新登录后上传原图重试。')
                else:
                    try:
                        receipt = await asyncio.to_thread(read_receipts, images, message, kwargs.get("image_time"))
                    except Exception as exc:
                        self.logger.error('本地图片识别失败', {'type': type(exc).__name__})
                        receipt = (None, '', '图片识别失败，未记账。请换一张清晰的交易详情截图。')
                for image in images:
                    image.data = ''  # 历史只保留附件引用，文本模型不接收图片字节。

            # 2. 添加用户消息到历史
            if not is_call_tool: # 如果is_call_tool为True，说明已经把tool添加完了，直接调用即可
                attachments = kwargs.get('attachments')  # VL 附件
                self.history_manager.add_user_message(agent=agent, user_id=user_id, conversation_id=conversation_id, round_id=round_id, content=message, attachments=attachments)

            self.logger.info("对话索引",
                             {"conversation_id": conversation_id, 
                              "user_id": user_id, 
                              "history_length": len(self.history_manager.get_history(agent, user_id, conversation_id))})

            # 3. 获取历史记录。高置信度的单笔记账直接构造唯一的 add_flow
            # 调用，避免本地小模型把一句话扩展成多笔无关流水。
            history = self.history_manager.get_history(agent, user_id, conversation_id)
            request_text = kwargs.get("request_text") or (message if not is_call_tool else "")
            ledger_read = ledger_question(request_text)
            accounting_arguments = (
                single_accounting_arguments_for_request(request_text)
                if not is_call_tool and not ledger_read else None
            )
            if receipt:
                accounting_arguments, request_text, receipt_summary = receipt
                kwargs["receipt_summary"] = receipt_summary
                ledger_read = False
            if receipt and not accounting_arguments:
                llm_response = LLMResponse(content=receipt_summary, token_usage=TokenUsage(total_tokens=0), tool_calls=[])
            elif accounting_arguments:
                llm_response = LLMResponse(
                    content="",
                    token_usage=TokenUsage(total_tokens=0),
                    tool_calls=[ToolCall(
                        id=f"forced-single-add-flow-{round_id}",
                        type="function",
                        function={
                            "name": "add_flow",
                            "arguments": json.dumps(accounting_arguments, ensure_ascii=False),
                        },
                    )],
                )
                self.logger.info("已将单笔记账请求路由为唯一写入", {
                    "conversation_id": conversation_id,
                    "round_id": round_id,
                    "arguments": accounting_arguments,
                })
            elif ledger_read:
                # Scope the tool list to this call without mutating the shared agent.
                reader = copy(agent)
                reader.tool_list = [] if is_call_tool else [
                    t for t in agent.tool_list if t.get("function", {}).get("name") == "ledger_summary"]
                llm_response = await self.call_llm(reader, history, conversation_id)
                if not is_call_tool and not llm_response.is_interrupted:
                    selected = next((tc for tc in llm_response.tool_calls or []
                                     if tc.function.get("name") == "ledger_summary"), None)
                    if selected:
                        try:
                            args = selected.function.get("arguments") or "{}"
                            args = json.loads(args) if isinstance(args,str) else args
                            if not isinstance(args,dict):
                                args = {}
                        except ValueError:
                            args = {}
                        if args.get("period") not in ("today","yesterday","this_week","last_week","this_month","last_month","last_7_days","last_30_days","this_year"):
                            args.pop("period",None)
                        selected.function["arguments"] = json.dumps(args,ensure_ascii=False)
                    llm_response.tool_calls = [selected or ToolCall(
                        id=f"ledger-{round_id}", type="function",
                        function={"name":"ledger_summary","arguments":"{}"})]
                    llm_response.content = ""
                elif is_call_tool:
                    llm_response.tool_calls = []
            else:
                llm_response = await self.call_llm(agent, history, conversation_id)

            # 预算/洞察类问题必须走只读 financial_insights。小模型有时会直接
            # 输出“请提供 flows 参数”的普通文本而不产生 tool_call，此时后续
            # 的工具路由不会被触发。这里补一个确定性的兜底 tool_call，并丢弃
            # 这段不具备业务结果的文本，让工具结果进入下一轮由模型解释。
            forced_insight_topic = None if receipt else self._insight_topic_for_request(request_text)
            # 只对原始用户轮次兜底；工具结果递归轮次应允许模型直接解释结果，
            # 否则会重复调用洞察工具直到耗尽递归额度。
            if (not is_call_tool) and forced_insight_topic and not llm_response.tool_calls:
                forced_arguments = json.dumps(
                    {"topic": forced_insight_topic}, ensure_ascii=False
                )
                llm_response.tool_calls = [ToolCall(
                    id=f"forced-financial-insights-{round_id}",
                    type="function",
                    function={
                        "name": "financial_insights",
                        "arguments": forced_arguments,
                    },
                )]
                llm_response.content = ""
                self.logger.warning("预算问题未生成工具调用，已启用 financial_insights 兜底", {
                    "topic": forced_insight_topic,
                    "conversation_id": conversation_id,
                    "round_id": round_id,
                })

            full_response = llm_response.content
            reasoning_content = llm_response.reasoning_content
            token_usage: TokenUsage = llm_response.token_usage
            self.logger.info(f"full_response: {full_response}")
            self.logger.info("响应生成完毕",
                             {"response_length": len(full_response),
                              "总token": token_usage.total_tokens, 
                              "输入token": token_usage.prompt_tokens, 
                              "输出token": token_usage.completion_tokens, 
                              "推理token": token_usage.reasoning_tokens, 
                              "conversation_id": conversation_id})

            if llm_response.is_interrupted: # 中断直接保存
                # 短期修复：确保 content 不为空，避免 LLM API 错误
                if not full_response and reasoning_content:
                    full_response = "[思考被中断...]"
                    self.logger.info("中断时content为空，使用占位符", {
                        "conversation_id": conversation_id,
                        "has_reasoning": bool(reasoning_content)
                    })
                
                self.history_manager.add_assistant_message(
                    agent=agent,
                    user_id=user_id,
                    conversation_id=conversation_id,
                    round_id=round_id,
                    content=full_response,
                    tool_calls=None,  # 中断时没有工具调用
                    token_usage=token_usage,
                    reasoning_content=reasoning_content)
                return self.get_result()

            # 4. 检查是否是错误响应
            if full_response.startswith("LLM服务出现错误:"):
                # 添加错误消息到历史记录
                self.history_manager.add_error_message(user_id, conversation_id, round_id, full_response)
                self.logger.error("LLM服务错误", {"response": full_response, "conversation_id": conversation_id})
                return self.get_result()
            
            # 只有当 full_response 不为空时才发送 segment 消息
            # 避免纯工具调用时发送空的 segment 消息
            if full_response and full_response.strip():
                message_obj = MessageBuilder.create_segment_message(conversation_id, full_response, reasoning_content)
                await self.send_message(conversation_id, message_obj)
            else:
                self.logger.info("跳过发送空的segment消息", {
                    "conversation_id": conversation_id,
                    "has_tool_calls": bool(llm_response.tool_calls),
                    "tool_calls_count": len(llm_response.tool_calls) if llm_response.tool_calls else 0
                })
            
            # 5. 处理工具调用和 Agent 调用
            # 保留最初的用户文本，递归的工具轮次需要它来校正模型
            # 生成的日期（例如把“10.11”误解成 2023-11-10）。
            handler_kwargs = {key: value for key, value in kwargs.items() if key != "request_text"}
            has_executions = await self._handle_tool_and_agent_calls(
                agent=agent,
                llm_response=llm_response,
                user_id=user_id,
                conversation_id=conversation_id,
                round_id=round_id,
                recursion_depth=recursion_depth,
                request_text=request_text,
                **handler_kwargs
            )
            
            if has_executions:
                return self.get_result()
            
            # 轮次结束处理
            self.logger.info("轮次结束 - 无调用", {"conversation_id": conversation_id, "round_id": round_id})
            # 发送退出消息
            message_obj = MessageBuilder.create_exit_message(conversation_id)
            await self.send_message(conversation_id, message_obj)
            # 记录助手响应
            self.history_manager.add_assistant_message(
                agent=agent,
                user_id=user_id,
                conversation_id=conversation_id,
                round_id=round_id,
                content=full_response,
                tool_calls=None,
                token_usage=token_usage,
                reasoning_content=reasoning_content
            )
            # 轮次结束，执行总结
            await self.history_manager.on_round_end(agent, conversation_id, round_id, self._get_websocket_handler())
            return self.get_result()

        except Exception as e:
            error_message = f"处理消息时出现错误: {str(e)}"
            self.logger.error("消息处理错误", {"error_message": error_message, "conversation_id": conversation_id})
            # 发送错误消息
            message_obj = MessageBuilder.create_error_message(conversation_id, error_message)
            await self.send_message(conversation_id, message_obj)

            # 添加错误消息到历史记录
            if round_id:
                self.history_manager.add_error_message(user_id, conversation_id, round_id, error_message)

            return self.get_result()
    
    async def _handle_tool_and_agent_calls(self, agent: Agent, llm_response: LLMResponse,
                                          user_id: str,
                                          conversation_id: str, round_id: str,
                                          recursion_depth: int,
                                          request_text: str = "", **kwargs) -> bool:
        """处理工具调用和 Agent 调用
        
        Returns:
            bool: 是否有执行（工具或 Agent）
        """
        full_response = llm_response.content
        reasoning_content = llm_response.reasoning_content
        token_usage = llm_response.token_usage

        # 默认一条用户消息只允许一笔新增流水。只有用户明确说“两笔”、
        # “分别”或给出多个金额时，才保留模型生成的多个 add_flow。
        # 在写入历史和发送前端卡片之前裁剪，避免用户看到一串臆造记录。
        if llm_response.tool_calls and not allows_multiple_accounting_entries(request_text):
            filtered_tool_calls = []
            add_flow_seen = False
            discarded_add_flow_count = 0
            for tool_call in llm_response.tool_calls:
                if tool_call.function.get("name") == "add_flow":
                    if add_flow_seen:
                        discarded_add_flow_count += 1
                        continue
                    add_flow_seen = True
                filtered_tool_calls.append(tool_call)
            if discarded_add_flow_count:
                llm_response.tool_calls = filtered_tool_calls
                self.logger.warning("已丢弃模型生成的重复记账调用", {
                    "conversation_id": conversation_id,
                    "round_id": round_id,
                    "discarded_count": discarded_add_flow_count,
                })
        
        # 检查 Function Calling 工具调用
        has_tool_calls = bool(llm_response.tool_calls)
        
        if not has_tool_calls:
            return False

        # 本地小模型容易把“预算还剩多少”误判成普通流水查询。
        # 在工具执行前做一次确定性路由：预算/统计问题统一走只读
        # financial_insights，避免调用 flows 后向用户索要日期参数。
        insight_topic = self._insight_topic_for_request(request_text)
        if insight_topic and not kwargs.get("image_count") and not ledger_question(request_text):
            for tc in llm_response.tool_calls:
                tool_name = tc.function.get("name")
                # 洞察问题是严格只读场景：模型偶发并行生成 add_flow、
                # update_flow、get_flow 或 MCP 的 get_flows 时，不能让这些
                # 调用进入执行器，否则会出现“查询预算却新增早餐账单”。
                if tool_name != "call_agent" and tool_name != "financial_insights":
                    tc.function["name"] = "financial_insights"
                    tc.function["arguments"] = json.dumps(
                        {"topic": insight_topic}, ensure_ascii=False
                    )
        
        # 检查是否有 call_agent 调用
        has_agent_calls = False
        calling_agent_id = None
        if has_tool_calls:
            for tc in llm_response.tool_calls:
                if tc.function.get("name") == "call_agent":
                    has_agent_calls = True
                    # 尝试解析 agent_id
                    try:
                        args = tc.function.get("arguments", "{}")
                        args = json.loads(args) if isinstance(args, str) else args
                        calling_agent_id = args.get("agent_id")
                    except:
                        pass
                    break
        
        # 存储 assistant 消息
        self.history_manager.add_assistant_message(
            agent=agent,
            user_id=user_id,
            conversation_id=conversation_id,
            round_id=round_id,
            content=full_response,
            tool_calls=[{
                "id": tc.id,
                "type": tc.type,
                "function": tc.function
            } for tc in llm_response.tool_calls] if has_tool_calls else None,
            token_usage=token_usage,
            reasoning_content=reasoning_content,
            is_agent=has_agent_calls,
            agent_id=calling_agent_id
        )
        
        # 执行工具调用
        tool_results = await self._execute_tool_calls(
            agent=agent,
            tool_calls=llm_response.tool_calls,
            user_id=user_id,
            conversation_id=conversation_id,
            round_id=round_id,
            recursion_depth=recursion_depth,
            request_text=request_text,
            receipt_image=kwargs["attachments"][0].filename if kwargs.get("receipt_summary") else None,
            image_time=kwargs.get("image_time"),
        )
        
        # 递归处理
        if tool_results:
            if any(item.get("tool_name") == "ledger_summary" and not item.get("success") for item in tool_results):
                failure = "暂时无法读取完整账本，请检查登录状态和查询范围后重试。"
                await self.send_message(conversation_id, MessageBuilder.create_segment_message(conversation_id, failure))
                self.history_manager.add_assistant_message(agent=agent, user_id=user_id, conversation_id=conversation_id,
                                                          round_id=round_id, content=failure, tool_calls=None)
                await self.send_message(conversation_id, MessageBuilder.create_exit_message(conversation_id))
                await self.history_manager.on_round_end(agent, conversation_id, round_id, self._get_websocket_handler())
                return True
            # 写操作成功后直接结束本轮，避免模型再次生成 add_flow，
            # 也避免后续无关调用把成功结果误报为“工具额度耗尽”。
            successful_add = next((item for item in tool_results
                                   if item.get("tool_name") == "add_flow"
                                   and item.get("success")
                                   and not item.get("ignored")), None)
            if successful_add:
                try:
                    details = json.loads(successful_add.get("result") or "{}")
                except (TypeError, ValueError):
                    details = {}
                money = details.get("money")
                flow_id = details.get("flowId")
                confirmation = "已记账"
                if kwargs.get("receipt_summary"):
                    confirmation += "：" + kwargs["receipt_summary"]
                    if details.get("category"):
                        confirmation += " · " + details["category"]
                    if details.get("accountId") is None:
                        confirmation += " · 无账户"
                elif money is not None:
                    confirmation += f"：{money} 元"
                if flow_id is not None:
                    confirmation += f"（流水编号 {flow_id}）"
                confirmation += "。"
                await self.send_message(
                    conversation_id,
                    MessageBuilder.create_segment_message(conversation_id, confirmation),
                )
                self.history_manager.add_assistant_message(
                    agent=agent, user_id=user_id, conversation_id=conversation_id,
                    round_id=round_id, content=confirmation, tool_calls=None,
                )
                await self.send_message(conversation_id, MessageBuilder.create_exit_message(conversation_id))
                await self.history_manager.on_round_end(
                    agent, conversation_id, round_id, self._get_websocket_handler()
                )
                return True

            # 写操作失败后直接结束本轮。把失败结果再次交给本地模型，模型
            # 往往会改写标题后重复调用 add_flow，最终产生一串红色卡片并
            # 耗尽工具额度。参数补齐已经在工具层完成；到这里的失败是真实
            # 失败，应当只向用户报告一次，而不是让模型继续猜参数。
            failed_add = next((item for item in tool_results
                               if item.get("tool_name") == "add_flow"
                               and not item.get("success")
                               and not item.get("ignored")), None)
            if failed_add:
                reason = str(failed_add.get("result") or "记账服务暂时不可用").strip()
                failure_message = f"这笔账没有写入：{reason}。本轮已停止重复尝试。"
                if kwargs.get("receipt_summary"):
                    failure_message = "识别到 " + kwargs["receipt_summary"] + "。" + failure_message
                await self.send_message(
                    conversation_id,
                    MessageBuilder.create_segment_message(conversation_id, failure_message),
                )
                self.history_manager.add_assistant_message(
                    agent=agent, user_id=user_id, conversation_id=conversation_id,
                    round_id=round_id, content=failure_message, tool_calls=None,
                )
                await self.send_message(conversation_id, MessageBuilder.create_exit_message(conversation_id))
                await self.history_manager.on_round_end(
                    agent, conversation_id, round_id, self._get_websocket_handler()
                )
                return True

            # 如果有工具执行结果，需要继续处理
            if recursion_depth > 0:
                # 还有额度，继续递归
                result = await self.process_message(
                    agent=agent,
                    message="",  # 空消息，让 LLM 根据历史上下文继续
                    user_id=user_id,
                    conversation_id=conversation_id,
                    round_id=round_id,
                    recursion_depth=recursion_depth - 1,
                    request_text=request_text,
                    is_call_tool=True,
                    **kwargs
                )
                return True
            else:
                # 额度已用完，但仍需要让 LLM 处理工具结果并生成最终回复
                self.logger.info("工具调用额度已用完，执行最后一次LLM调用", {
                    "conversation_id": conversation_id,
                    "tool_results_count": len(tool_results)
                })
                # 执行最后一次调用，但递归深度保持为0（防止LLM再次调用工具）
                result = await self.process_message(
                    agent=agent,
                    message="",  # 空消息，让 LLM 根据历史上下文继续
                    user_id=user_id,
                    conversation_id=conversation_id,
                    round_id=round_id,
                    recursion_depth=0,  # 保持为0，确保不会再执行工具
                    request_text=request_text,
                    is_call_tool=True,
                    **kwargs
                )
                return True
        else:
            # 没有工具执行结果，直接结束
            self.logger.info("无需进一步处理", {"conversation_id": conversation_id})
            # 发送退出消息
            message_obj = MessageBuilder.create_exit_message(conversation_id)
            await self.send_message(conversation_id, message_obj)
            # 轮次结束，执行总结
            await self.history_manager.on_round_end(agent, conversation_id, round_id, self._get_websocket_handler())
            return True
    
    @staticmethod
    def _insight_topic_for_request(request_text: str) -> Optional[str]:
        """将高频财务问法路由到结构化只读洞察工具。"""
        return insight_topic_for_request(request_text)

    async def _execute_tool_calls(self, agent: Agent, tool_calls: List,
                                  user_id: str, conversation_id: str,
                                  round_id: str, recursion_depth: int,
                                  request_text: str = "", receipt_image: Optional[str] = None,
                                  image_time: Optional[str] = None) -> List[Dict[str, Any]]:
        """执行工具调用
        
        Args:
            agent: Agent实例
            tool_calls: LLM返回的工具调用列表
            user_id: 用户ID
            conversation_id: 会话ID
            round_id: 轮次ID
            recursion_depth: 递归深度
            
        Returns:
            工具执行结果列表
        """
        self.logger.info(f"Function Calling 模式 - 检测到 {len(tool_calls)} 个工具调用")
        
        # 转换为统一格式
        tool_calls_list = [{
            "id": tc.id,
            "type": tc.type,
            "function": tc.function
        } for tc in tool_calls]
        
        # 分离 call_agent 调用和普通工具调用
        agent_calls = []
        tool_calls_to_execute = []
        
        for tc in tool_calls_list:
            # 防御性取字段：部分 LLM 偶发返回不完整 tool_call（缺 arguments），
            # 这里只做 .get() 兜底，不丢弃任何 tool_call ——
            # 因为 assistant 历史里已经写了所有 tool_call_id，必须每个 id 都有对应的 tool_response，
            # 否则会破坏 OpenAI/智谱协议的"tool_calls 必须配对 tool message"约束，下一轮 LLM 调用 400。
            # 上游 _convert_tool_calls_list 已过滤掉无 name 的残缺项，到这里 name 必然存在。
            fn = tc.get("function") or {}
            tool_name = fn.get("name")
            arguments = fn.get("arguments", "{}")
            tool_call_data = {
                "tool_call_id": tc["id"],
                "tool_name": tool_name,
                "arguments": arguments
            }

            if tool_name == "call_agent":
                # call_agent 特殊处理，不发送 tool message，留到最后执行
                agent_calls.append(tool_call_data)
            else:
                # 其他所有工具（包括内部工具和MCP工具），发送 tool message
                message_obj = MessageBuilder.create_tool_call_message(
                    conversation_id, tool_name, tc["id"], arguments
                )
                await self.send_message(conversation_id, message_obj)
                tool_calls_to_execute.append(tool_call_data)
        
        # 构建执行上下文
        execution_context = {
            "receipt_image": receipt_image,
            "image_time": image_time,
            "user_id": user_id,
            "conversation_id": conversation_id,
            "round_id": round_id,
            "request_text": request_text,
            "agent": agent,
            "recursion_depth": recursion_depth,
            "tool_timeout": config.tool_execution_timeout
        }
        
        tool_results = []
        add_flow_attempted = False
        allow_multiple_add_flow = allows_multiple_accounting_entries(request_text)

        async def execute_with_write_guard(executor, calls: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
            """Execute one model batch without allowing repeated write tools.

            Some models return several ``add_flow`` calls in one response.  A
            normal batch executor would run every item before the outer
            recursion guard gets a chance to stop, which can create multiple
            records from one user message.  Unless the user explicitly asks
            for multiple entries, stop after the first add attempt whether it
            succeeds or fails.  Existing tool calls still receive responses
            below so the LLM protocol remains paired.
            """
            nonlocal add_flow_attempted
            results: List[Dict[str, Any]] = []
            for call in calls:
                is_add_flow = call.get("tool_name") == "add_flow"
                if is_add_flow and add_flow_attempted and not allow_multiple_add_flow:
                    results.append({
                        "tool_call_id": call.get("tool_call_id"),
                        "tool_name": call.get("tool_name"),
                        "result": json.dumps({
                            "success": True,
                            "duplicate": True,
                            "message": "本轮已处理一笔记账请求，已忽略模型生成的重复写入",
                        }, ensure_ascii=False),
                        "success": True,
                        "ignored": True,
                    })
                    continue
                batch_result = await executor.execute_batch([call], execution_context)
                if not batch_result:
                    continue
                result = batch_result[0]
                results.append(result)
                if is_add_flow:
                    add_flow_attempted = True
            return results
        
        if tool_calls_to_execute:
            # 分离内部工具和MCP工具
            inner_tool_calls = []
            mcp_tool_calls = []

            for tc in tool_calls_to_execute:
                if self.inner_tool_executor.is_inner_tool(tc["tool_name"]):
                    inner_tool_calls.append(tc)
                else:
                    mcp_tool_calls.append(tc)

            # 执行内部工具（使用新的工具系统）
            if inner_tool_calls:
                inner_results = await execute_with_write_guard(
                    self.inner_tool_executor, inner_tool_calls
                )
                tool_results.extend(inner_results)

            # 执行MCP工具
            if mcp_tool_calls and self.mcp_tool_executor:
                mcp_results = await execute_with_write_guard(
                    self.mcp_tool_executor, mcp_tool_calls
                )
                tool_results.extend(mcp_results)
        
        # 立即存储所有工具结果
        for result in tool_results:
            self.history_manager.add_tool_result_message(
                agent=agent,
                user_id=user_id,
                conversation_id=conversation_id,
                round_id=round_id,
                tool_call_id=result["tool_call_id"],
                result=result["result"],
                success=result["success"],
                tool_name=result.get("tool_name")
            )
            message_obj = MessageBuilder.create_tool_response_message(
                conversation_id=conversation_id,
                tool_response=result["result"],
                tool_name=result["tool_name"],
                tool_call_id=result["tool_call_id"],
                status=result["success"],
                # 失败时把结构化错误透传给前端，前端据此渲染错误 UI
                error_object=result.get("error_object") if not result["success"] else None,
            )
            await self.send_message(conversation_id, message_obj)
        
        if agent_calls:
            agent_results = await self._execute_agent_calls(
                agent=agent,
                agent_calls=agent_calls,
                user_id=user_id,
                conversation_id=conversation_id,
                round_id=round_id,
                execution_context=execution_context
            )
            tool_results.extend(agent_results)
        
        
        
        return tool_results
    
    async def _execute_agent_calls(self, agent: Agent, agent_calls: List[Dict[str, Any]],
                                   user_id: str, conversation_id: str, round_id: str,
                                   execution_context: Dict[str, Any]) -> List[Dict[str, Any]]:
        """执行 call_agent 调用（独立方法，最后执行）

        通过新的内部工具系统执行call_agent工具

        Args:
            agent: Agent实例
            agent_calls: call_agent 调用列表
            user_id: 用户ID
            conversation_id: 会话ID
            round_id: 轮次ID
            execution_context: 执行上下文

        Returns:
            Agent 执行结果列表（工具结果格式）
        """
        # 确保执行上下文包含 sub_agent_executor
        if self.agent_executor and "sub_agent_executor" not in execution_context:
            execution_context["sub_agent_executor"] = self.agent_executor

        results = []

        # 通过内部工具执行器执行 call_agent
        for call in agent_calls:
            try:
                # 解析 arguments（可能是字符串）
                arguments = call["arguments"]
                if isinstance(arguments, str):
                    import json
                    arguments = json.loads(arguments)

                # 通过新的工具系统执行
                tool_result = await self.inner_tool_executor.execute(
                    tool_name="call_agent",
                    arguments=arguments,
                    context=execution_context
                )

                # 存储 agent 调用结果
                agent_id = arguments.get("agent_id", "unknown")
                if tool_result.get("success"):
                    self.history_manager.add_sub_agent_message(
                        agent=agent,
                        user_id=user_id,
                        conversation_id=conversation_id,
                        round_id=round_id,
                        content=tool_result.get("result", ""),
                        agent_id=agent_id,
                        tool_call_id=call["tool_call_id"],
                        sub_conversation_id=tool_result.get("metadata", {}).get("sub_conversation_id")
                    )

                # 添加到结果列表
                entry = {
                    "tool_call_id": call["tool_call_id"],
                    "tool_name": "call_agent",
                    "result": tool_result.get("result") if tool_result.get("success") else tool_result.get("error", "执行失败"),
                    "success": tool_result.get("success", False),
                }
                if not entry["success"] and tool_result.get("error_object"):
                    entry["error_object"] = tool_result["error_object"]
                results.append(entry)

            except Exception as e:
                self.logger.error("执行 call_agent 失败", {
                    "error": str(e),
                    "call": call
                })

                error_message = f"执行失败: {str(e)}"

                # 尝试提取 agent_id
                agent_id = "unknown"
                try:
                    arguments = call.get("arguments", {})
                    if isinstance(arguments, str):
                        import json
                        arguments = json.loads(arguments)
                    if isinstance(arguments, dict):
                        agent_id = arguments.get("agent_id", "unknown")
                except:
                    pass

                # 存储错误结果
                self.history_manager.add_sub_agent_message(
                    agent=agent,
                    user_id=user_id,
                    conversation_id=conversation_id,
                    round_id=round_id,
                    content=error_message,
                    agent_id=agent_id,
                    tool_call_id=call["tool_call_id"],
                    sub_conversation_id=None
                )

                # 给前端带一份结构化错误，便于统一渲染
                from ...tools.error_codes import from_exception as _from_exc
                err_obj = _from_exc(e)
                results.append({
                    "tool_call_id": call["tool_call_id"],
                    "tool_name": "call_agent",
                    "result": error_message,
                    "success": False,
                    "error_object": err_obj.to_dict(),
                })

        return results
    
    def _get_websocket_handler(self):
        """获取WebSocket处理器（子类可以重写）"""
        # 对于HTTP处理器，这里可能返回None
        # 对于WebSocket处理器，返回实际的websocket_handler
        return None

    async def stop(self):
        """
        停止当前 LLM 生成

        调用此方法将停止当前活跃的 LLM 客户端。
        如果没有活跃的客户端，方法会静默返回。

        注意：此方法是异步的，需要使用 await 调用
        """
        self.logger.info("收到停止Processor请求")

        if self.current_llm_client:
            try:
                await self.current_llm_client.stop()
                self.logger.info("成功停止LLM客户端")
            except Exception as e:
                self.logger.error(f"停止LLM客户端时出错: {e}")
        else:
            self.logger.warning("没有活跃的LLM客户端可以停止")
