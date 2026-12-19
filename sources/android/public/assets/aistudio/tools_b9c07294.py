"""Tool definitions and safe execution registry for the ReAct agent."""

from __future__ import annotations

import ast
import inspect
import json
import math
import operator
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any, Awaitable, Callable

from .memory_store import MemoryStore
from .portal_client import PortalClient

ToolHandler = Callable[[dict[str, Any]], Awaitable[Any] | Any]

_SAFE_BIN_OPS: dict[type[ast.operator], Callable[[float, float], float]] = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
    ast.FloorDiv: operator.floordiv,
    ast.Mod: operator.mod,
    ast.Pow: operator.pow,
}

_SAFE_UNARY_OPS: dict[type[ast.unaryop], Callable[[float], float]] = {
    ast.UAdd: operator.pos,
    ast.USub: operator.neg,
}

_SAFE_FUNCS: dict[str, Callable[..., float]] = {
    "abs": abs,
    "round": round,
    "sqrt": math.sqrt,
    "log": math.log,
    "log10": math.log10,
    "sin": math.sin,
    "cos": math.cos,
    "tan": math.tan,
    "min": min,
    "max": max,
}

_SAFE_CONSTS: dict[str, float] = {"pi": math.pi, "e": math.e}


def safe_calculate(expression: str) -> float:
    """Safely evaluate an arithmetic expression via Python AST without eval()."""
    tree = ast.parse(expression, mode="eval")

    def _eval(node: ast.AST) -> float:
        if isinstance(node, ast.Expression):
            return _eval(node.body)
        if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
            return float(node.value)
        if isinstance(node, ast.Name) and node.id in _SAFE_CONSTS:
            return _SAFE_CONSTS[node.id]
        if isinstance(node, ast.UnaryOp) and type(node.op) in _SAFE_UNARY_OPS:
            return _SAFE_UNARY_OPS[type(node.op)](_eval(node.operand))
        if isinstance(node, ast.BinOp) and type(node.op) in _SAFE_BIN_OPS:
            left = _eval(node.left)
            right = _eval(node.right)
            if isinstance(node.op, ast.Pow) and abs(right) > 100:
                raise ValueError("Exponent too large")
            return _SAFE_BIN_OPS[type(node.op)](left, right)
        if isinstance(node, ast.Call) and isinstance(node.func, ast.Name):
            fn = _SAFE_FUNCS.get(node.func.id)
            if fn is None:
                raise ValueError(f"Unsupported function: {node.func.id}")
            args = [_eval(arg) for arg in node.args]
            return float(fn(*args))
        raise ValueError(f"Unsupported expression element: {type(node).__name__}")

    return _eval(tree)


@dataclass
class ToolSpec:
    """OpenAI-compatible function tool specification."""

    name: str
    description: str
    parameters: dict[str, Any]
    handler: ToolHandler
    requires_approval: bool = False

    def to_openai_schema(self) -> dict[str, Any]:
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": self.parameters,
            },
        }


class ToolRegistry:
    """Registry holding built-in local tools and optional DroidRun Portal tools."""

    def __init__(self) -> None:
        self._tools: dict[str, ToolSpec] = {}

    def register(self, spec: ToolSpec) -> None:
        self._tools[spec.name] = spec

    def get(self, name: str) -> ToolSpec | None:
        return self._tools.get(name)

    def schemas(self) -> list[dict[str, Any]]:
        return [spec.to_openai_schema() for spec in self._tools.values()]

    def list_names(self) -> list[str]:
        return list(self._tools.keys())

    async def execute(self, name: str, arguments: dict[str, Any]) -> str:
        spec = self._tools.get(name)
        if spec is None:
            return json.dumps({"error": f"Unknown tool: {name}"})
        try:
            result = spec.handler(arguments)
            if inspect.isawaitable(result):
                result = await result
            if isinstance(result, str):
                return result
            return json.dumps(result, ensure_ascii=False, default=str)[:8000]
        except Exception as exc:
            return json.dumps({"error": str(exc)})


def build_default_registry(
    memory: MemoryStore,
    portal: PortalClient | None = None,
) -> ToolRegistry:
    """Create the default tool registry with local tools and optional Portal tools."""
    registry = ToolRegistry()

    registry.register(
        ToolSpec(
            name="calculate",
            description="Evaluate a mathematical expression safely (supports +, -, *, /, **, sqrt, log, sin, cos, pi, e).",
            parameters={
                "type": "object",
                "properties": {
                    "expression": {
                        "type": "string",
                        "description": "Arithmetic expression, e.g. '(1250 * 0.15) + sqrt(144)'",
                    }
                },
                "required": ["expression"],
            },
            handler=lambda args: {"result": safe_calculate(str(args["expression"]))},
        )
    )

    registry.register(
        ToolSpec(
            name="get_current_time",
            description="Return the current UTC timestamp in ISO-8601 format.",
            parameters={"type": "object", "properties": {}},
            handler=lambda _args: {
                "utc_iso": datetime.now(timezone.utc).isoformat()
            },
        )
    )

    registry.register(
        ToolSpec(
            name="memory_save",
            description="Save a persistent note or fact in local SQLite memory by key.",
            parameters={
                "type": "object",
                "properties": {
                    "key": {"type": "string", "description": "Short unique identifier"},
                    "value": {"type": "string", "description": "Fact or note to store"},
                },
                "required": ["key", "value"],
            },
            handler=lambda args: memory.set(str(args["key"]), str(args["value"])),
        )
    )

    registry.register(
        ToolSpec(
            name="memory_search",
            description="Search persistent local SQLite memory by keyword (empty query lists recent items).",
            parameters={
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "Keyword to match"},
                    "limit": {"type": "integer", "description": "Max items (1-50)"},
                },
            },
            handler=lambda args: {
                "items": memory.search(
                    str(args.get("query", "")),
                    int(args.get("limit", 10)),
                )
            },
        )
    )

    if portal is not None:
        registry.register(
            ToolSpec(
                name="portal_ping",
                description="Check connectivity to the DroidRun Portal server on the Android device.",
                parameters={"type": "object", "properties": {}},
                handler=lambda _args: portal.ping(),
            )
        )
        registry.register(
            ToolSpec(
                name="portal_get_state",
                description="Read the current Android UI accessibility tree and phone state from DroidRun Portal.",
                parameters={
                    "type": "object",
                    "properties": {
                        "filtered": {
                            "type": "boolean",
                            "description": "Filter tree to interactive/visible elements (default true).",
                        }
                    },
                },
                handler=lambda args: portal.get_state_full(
                    filtered=bool(args.get("filtered", True))
                ),
            )
        )
        registry.register(
            ToolSpec(
                name="portal_tap",
                description="Tap screen coordinates (x, y) on the connected Android device.",
                parameters={
                    "type": "object",
                    "properties": {
                        "x": {"type": "integer", "description": "X coordinate in pixels"},
                        "y": {"type": "integer", "description": "Y coordinate in pixels"},
                    },
                    "required": ["x", "y"],
                },
                handler=lambda args: portal.tap(int(args["x"]), int(args["y"])),
                requires_approval=True,
            )
        )
        registry.register(
            ToolSpec(
                name="portal_swipe",
                description="Swipe from (start_x, start_y) to (end_x, end_y) on the Android device.",
                parameters={
                    "type": "object",
                    "properties": {
                        "start_x": {"type": "integer"},
                        "start_y": {"type": "integer"},
                        "end_x": {"type": "integer"},
                        "end_y": {"type": "integer"},
                        "duration_ms": {"type": "integer"},
                    },
                    "required": ["start_x", "start_y", "end_x", "end_y"],
                },
                handler=lambda args: portal.swipe(
                    int(args["start_x"]),
                    int(args["start_y"]),
                    int(args["end_x"]),
                    int(args["end_y"]),
                    int(args.get("duration_ms", 300)),
                ),
                requires_approval=True,
            )
        )
        registry.register(
            ToolSpec(
                name="portal_input_text",
                description="Type text into the currently focused input field on the Android device.",
                parameters={
                    "type": "object",
                    "properties": {
                        "text": {"type": "string"},
                        "clear": {"type": "boolean"},
                    },
                    "required": ["text"],
                },
                handler=lambda args: portal.input_text(
                    str(args["text"]),
                    clear=bool(args.get("clear", True)),
                ),
                requires_approval=True,
            )
        )
        registry.register(
            ToolSpec(
                name="portal_start_app",
                description="Launch an Android application by package name.",
                parameters={
                    "type": "object",
                    "properties": {
                        "package": {"type": "string", "description": "Android package ID"},
                        "activity": {"type": "string", "description": "Optional activity class"},
                    },
                    "required": ["package"],
                },
                handler=lambda args: portal.start_app(
                    str(args["package"]),
                    str(args.get("activity", "")),
                ),
                requires_approval=True,
            )
        )
        registry.register(
            ToolSpec(
                name="portal_global_action",
                description="Trigger an Android global action (1=Back, 2=Home, 3=Recents, 4=Notifications).",
                parameters={
                    "type": "object",
                    "properties": {
                        "action": {"type": "integer"},
                    },
                    "required": ["action"],
                },
                handler=lambda args: portal.global_action(int(args["action"])),
                requires_approval=True,
            )
        )

    return registry
