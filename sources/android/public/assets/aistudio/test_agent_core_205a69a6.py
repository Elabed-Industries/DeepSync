"""Unit tests for ReActAgent, safe calculator, SQLite memory, HITL gate, and FastAPI."""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path
from typing import Any

from fastapi.testclient import TestClient

from agentic_studio.agent_core import ReActAgent
from agentic_studio.config import AgentConfig
from agentic_studio.llm_client import LLMResponse, ToolCall
from agentic_studio.memory_store import MemoryStore
from agentic_studio.portal_client import PortalClient
from agentic_studio.server import create_app
from agentic_studio.tools import build_default_registry, safe_calculate


class ScriptedLLM:
    """Deterministic mock LLM returning queued responses for testing."""

    def __init__(self, responses: list[LLMResponse]) -> None:
        self._responses = list(responses)
        self.calls: list[list[dict[str, Any]]] = []

    async def complete(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        temperature: float = 0.2,
    ) -> LLMResponse:
        self.calls.append(list(messages))
        if not self._responses:
            return LLMResponse(content="Done.")
        return self._responses.pop(0)


class TestAgenticStudio(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "test_memory.db"
        self.memory = MemoryStore(self.db_path)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_safe_calculate(self) -> None:
        self.assertAlmostEqual(safe_calculate("(1250 * 0.15) + sqrt(144)"), 199.5)
        with self.assertRaises(ValueError):
            safe_calculate("__import__('os').system('echo bad')")

    async def test_react_multi_step_tool_loop(self) -> None:
        llm = ScriptedLLM(
            [
                LLMResponse(
                    content="Let me calculate and store this.",
                    tool_calls=[
                        ToolCall(
                            id="call_1",
                            name="calculate",
                            arguments_json=json.dumps({"expression": "42 * 10"}),
                        )
                    ],
                ),
                LLMResponse(
                    content="",
                    tool_calls=[
                        ToolCall(
                            id="call_2",
                            name="memory_save",
                            arguments_json=json.dumps({"key": "budget", "value": "420"}),
                        )
                    ],
                ),
                LLMResponse(content="Calculated 420 and saved it under budget."),
            ]
        )
        registry = build_default_registry(self.memory)
        agent = ReActAgent(llm=llm, tools=registry, config=AgentConfig(max_steps=5))

        events: list[dict[str, Any]] = []
        result = await agent.run("Compute 42 * 10 and remember it.", on_event=events.append)

        self.assertEqual(result.stopped_reason, "completed")
        self.assertIn("420", result.answer)
        self.assertEqual(len(result.steps), 2)
        self.assertEqual(self.memory.get("budget")["value"], "420")
        self.assertTrue(any(e["type"] == "final" for e in events))

    async def test_hitl_approval_blocks_unapproved_portal_action(self) -> None:
        llm = ScriptedLLM(
            [
                LLMResponse(
                    tool_calls=[
                        ToolCall(
                            id="call_tap",
                            name="portal_tap",
                            arguments_json=json.dumps({"x": 100, "y": 200}),
                        )
                    ]
                ),
                LLMResponse(content="Tap was denied by the user."),
            ]
        )
        portal = PortalClient("http://127.0.0.1:8080", token="test")
        registry = build_default_registry(self.memory, portal=portal)
        agent = ReActAgent(
            llm=llm,
            tools=registry,
            config=AgentConfig(require_approval=True),
        )

        result = await agent.run("Tap the button.", on_approval=lambda _t, _a: False)
        self.assertEqual(len(result.steps), 1)
        self.assertFalse(result.steps[0].approved)
        self.assertIn("denied", result.steps[0].observation)

    def test_fastapi_endpoints(self) -> None:
        llm = ScriptedLLM(
            [
                LLMResponse(
                    tool_calls=[
                        ToolCall(
                            id="c1",
                            name="calculate",
                            arguments_json=json.dumps({"expression": "7 * 8"}),
                        )
                    ]
                ),
                LLMResponse(content="7 * 8 is 56."),
            ]
        )
        cfg = AgentConfig(
            llm_api_key="test-key",
            memory_db_path=str(self.db_path),
        )
        app = create_app(config=cfg, llm_client=llm)
        client = TestClient(app)

        health = client.get("/health")
        self.assertEqual(health.status_code, 200)
        self.assertEqual(health.json()["status"], "ok")

        tools_resp = client.get("/v1/tools")
        self.assertEqual(tools_resp.status_code, 200)
        self.assertGreaterEqual(len(tools_resp.json()["tools"]), 4)

        run_resp = client.post("/v1/agent/run", json={"goal": "What is 7 * 8?"})
        self.assertEqual(run_resp.status_code, 200)
        body = run_resp.json()
        self.assertIn("56", body["answer"])
        self.assertEqual(len(body["steps"]), 1)


if __name__ == "__main__":
    unittest.main()
