"""Interactive CLI for running the ReAct Agent with live HITL approval."""

from __future__ import annotations

import asyncio
import json
import sys

from .agent_core import ReActAgent
from .config import AgentConfig
from .llm_client import OpenAICompatibleClient
from .memory_store import MemoryStore
from .portal_client import PortalClient
from .tools import build_default_registry


def _prompt_approval(tool_name: str, args: dict) -> bool:
    print(f"\n[APPROVAL REQUIRED] Tool: {tool_name}")
    print(f"Arguments: {json.dumps(args, ensure_ascii=False)}")
    answer = input("Approve execution? [y/N]: ").strip().lower()
    return answer in {"y", "yes"}


async def _run_interactive() -> None:
    cfg = AgentConfig.from_env()
    memory = MemoryStore(cfg.memory_db_path)
    portal = (
        PortalClient(cfg.portal_base_url, cfg.portal_token, cfg.portal_timeout)
        if cfg.portal_base_url
        else None
    )
    registry = build_default_registry(memory=memory, portal=portal)
    llm = OpenAICompatibleClient(
        base_url=cfg.llm_base_url,
        api_key=cfg.llm_api_key,
        model=cfg.llm_model,
        timeout=cfg.llm_timeout,
    )
    agent = ReActAgent(llm=llm, tools=registry, config=cfg)

    print(f"Agentic AI Studio CLI — model={cfg.llm_model} | tools={registry.list_names()}")
    print("Type a goal and press Enter (or 'exit' to quit).\n")

    history: list[dict[str, str]] = []
    while True:
        try:
            goal = input("You> ").strip()
        except (EOFError, KeyboardInterrupt):
            print("\nExiting.")
            break
        if not goal or goal.lower() in {"exit", "quit"}:
            break

        def _on_event(ev: dict) -> None:
            if ev["type"] == "tool_call":
                print(f"  [step {ev['step']}] -> {ev['tool']}({json.dumps(ev['arguments'])})")
            elif ev["type"] == "tool_result":
                snippet = str(ev["observation"])[:180]
                print(f"  [step {ev['step']}] <- {snippet}")

        result = await agent.run(
            user_goal=goal,
            history=history,
            on_approval=_prompt_approval,
            on_event=_on_event,
        )
        print(f"\nAgent> {result.answer}\n")
        history.append({"role": "user", "content": goal})
        history.append({"role": "assistant", "content": result.answer})


def main() -> None:
    try:
        asyncio.run(_run_interactive())
    except KeyboardInterrupt:
        sys.exit(0)


if __name__ == "__main__":
    main()
