"""Multi-step ReAct agent loop with tool execution and human-in-the-loop approval."""

from __future__ import annotations

import inspect
import json
from dataclasses import asdict, dataclass, field
from typing import Any, Awaitable, Callable

from .config import AgentConfig
from .llm_client import LLMResponse, OpenAICompatibleClient
from .tools import ToolRegistry

ApprovalCallback = Callable[[str, dict[str, Any]], Awaitable[bool] | bool]
EventCallback = Callable[[dict[str, Any]], Awaitable[None] | None]


@dataclass
class AgentStep:
    """Trace record for one tool invocation inside an agent run."""

    step: int
    tool_name: str
    arguments: dict[str, Any]
    observation: str
    approved: bool = True


@dataclass
class AgentResult:
    """Final output and full execution trace of a ReAct agent run."""

    answer: str
    steps: list[AgentStep] = field(default_factory=list)
    stopped_reason: str = "completed"

    def to_dict(self) -> dict[str, Any]:
        return {
            "answer": self.answer,
            "stopped_reason": self.stopped_reason,
            "steps": [asdict(s) for s in self.steps],
        }


async def _emit(callback: EventCallback | None, event: dict[str, Any]) -> None:
    if callback is None:
        return
    res = callback(event)
    if inspect.isawaitable(res):
        await res


class ReActAgent:
    """Tool-calling ReAct agent connected to any OpenAI-compatible LLM."""

    def __init__(
        self,
        llm: OpenAICompatibleClient,
        tools: ToolRegistry,
        config: AgentConfig,
    ) -> None:
        self.llm = llm
        self.tools = tools
        self.config = config

    async def run(
        self,
        user_goal: str,
        history: list[dict[str, Any]] | None = None,
        *,
        on_approval: ApprovalCallback | None = None,
        on_event: EventCallback | None = None,
    ) -> AgentResult:
        messages: list[dict[str, Any]] = [
            {"role": "system", "content": self.config.system_prompt}
        ]
        if history:
            for item in history:
                role = item.get("role")
                content = item.get("content")
                if role in {"user", "assistant"} and isinstance(content, str):
                    messages.append({"role": role, "content": content})
        messages.append({"role": "user", "content": user_goal})

        trace: list[AgentStep] = []
        tool_schemas = self.tools.schemas()

        for step_idx in range(1, self.config.max_steps + 1):
            await _emit(on_event, {"type": "thinking", "step": step_idx})
            response: LLMResponse = await self.llm.complete(
                messages=messages,
                tools=tool_schemas or None,
            )

            if not response.tool_calls:
                answer = response.content.strip() or "Task finished."
                await _emit(on_event, {"type": "final", "answer": answer})
                return AgentResult(
                    answer=answer,
                    steps=trace,
                    stopped_reason="completed",
                )

            messages.append(
                {
                    "role": "assistant",
                    "content": response.content or None,
                    "tool_calls": [
                        {
                            "id": tc.id,
                            "type": "function",
                            "function": {
                                "name": tc.name,
                                "arguments": tc.arguments_json,
                            },
                        }
                        for tc in response.tool_calls
                    ],
                }
            )

            for tc in response.tool_calls:
                try:
                    parsed_args = json.loads(tc.arguments_json or "{}")
                    if not isinstance(parsed_args, dict):
                        parsed_args = {}
                except json.JSONDecodeError:
                    parsed_args = {}

                spec = self.tools.get(tc.name)
                approved = True
                if (
                    spec is not None
                    and spec.requires_approval
                    and self.config.require_approval
                ):
                    if on_approval is None:
                        approved = False
                    else:
                        decision = on_approval(tc.name, parsed_args)
                        approved = bool(
                            await decision if inspect.isawaitable(decision) else decision
                        )

                await _emit(
                    on_event,
                    {
                        "type": "tool_call",
                        "step": step_idx,
                        "tool": tc.name,
                        "arguments": parsed_args,
                        "approved": approved,
                    },
                )

                if approved:
                    observation = await self.tools.execute(tc.name, parsed_args)
                else:
                    observation = json.dumps(
                        {
                            "denied": True,
                            "reason": "Action requires explicit user approval and was not approved.",
                        }
                    )

                step_record = AgentStep(
                    step=step_idx,
                    tool_name=tc.name,
                    arguments=parsed_args,
                    observation=observation,
                    approved=approved,
                )
                trace.append(step_record)
                await _emit(
                    on_event,
                    {
                        "type": "tool_result",
                        "step": step_idx,
                        "tool": tc.name,
                        "observation": observation,
                    },
                )

                messages.append(
                    {
                        "role": "tool",
                        "tool_call_id": tc.id,
                        "name": tc.name,
                        "content": observation,
                    }
                )

        fallback = (
            f"Reached maximum step limit ({self.config.max_steps}) before finishing."
        )
        await _emit(on_event, {"type": "final", "answer": fallback})
        return AgentResult(
            answer=fallback,
            steps=trace,
            stopped_reason="max_steps",
        )
