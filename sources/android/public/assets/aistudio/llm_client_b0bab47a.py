"""Async OpenAI-compatible LLM client supporting tool/function calling."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

import httpx


@dataclass
class ToolCall:
    """Normalized LLM tool call."""

    id: str
    name: str
    arguments_json: str


@dataclass
class LLMResponse:
    """Normalized response from a chat completions call."""

    content: str = ""
    tool_calls: list[ToolCall] = field(default_factory=list)
    finish_reason: str = "stop"
    usage: dict[str, Any] = field(default_factory=dict)


class OpenAICompatibleClient:
    """Minimal async client for any OpenAI-compatible /chat/completions endpoint."""

    def __init__(
        self,
        base_url: str,
        api_key: str,
        model: str,
        timeout: float = 60.0,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model = model
        self.timeout = timeout

    async def complete(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        temperature: float = 0.2,
    ) -> LLMResponse:
        """Send a chat completion request and return normalized content + tool calls."""
        headers: dict[str, str] = {"Content-Type": "application/json"}
        if self.api_key:
            headers["Authorization"] = f"Bearer {self.api_key}"

        payload: dict[str, Any] = {
            "model": self.model,
            "messages": messages,
            "temperature": temperature,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            resp = await client.post(
                f"{self.base_url}/chat/completions",
                headers=headers,
                json=payload,
            )
            resp.raise_for_status()
            data = resp.json()

        choices = data.get("choices") or []
        if not choices:
            raise RuntimeError("LLM returned no choices")

        choice = choices[0]
        message = choice.get("message") or {}
        raw_calls = message.get("tool_calls") or []
        tool_calls = [
            ToolCall(
                id=str(tc.get("id", f"call_{idx}")),
                name=str((tc.get("function") or {}).get("name", "")),
                arguments_json=str((tc.get("function") or {}).get("arguments", "{}")),
            )
            for idx, tc in enumerate(raw_calls)
            if (tc.get("function") or {}).get("name")
        ]

        return LLMResponse(
            content=str(message.get("content") or ""),
            tool_calls=tool_calls,
            finish_reason=str(choice.get("finish_reason") or "stop"),
            usage=dict(data.get("usage") or {}),
        )
