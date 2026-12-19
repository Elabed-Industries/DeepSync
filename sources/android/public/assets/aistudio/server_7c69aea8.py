"""FastAPI server exposing the Agentic AI Orchestrator via REST and SSE."""

from __future__ import annotations

import asyncio
import json
from typing import Any, AsyncGenerator

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from .agent_core import ReActAgent
from .config import AgentConfig
from .llm_client import OpenAICompatibleClient
from .memory_store import MemoryStore
from .portal_client import PortalClient
from .tools import build_default_registry


class HistoryItem(BaseModel):
    role: str
    content: str


class AgentRunRequest(BaseModel):
    goal: str = Field(..., min_length=1, max_length=16000)
    history: list[HistoryItem] = Field(default_factory=list)
    approve_device_actions: bool = Field(
        default=False,
        description="Explicitly allow device-mutating Portal actions for this run.",
    )
    max_steps: int | None = Field(default=None, ge=1, le=30)


def create_app(
    config: AgentConfig | None = None,
    llm_client: OpenAICompatibleClient | None = None,
) -> FastAPI:
    cfg = config or AgentConfig.from_env()
    memory = MemoryStore(cfg.memory_db_path)
    portal = (
        PortalClient(cfg.portal_base_url, cfg.portal_token, cfg.portal_timeout)
        if cfg.portal_base_url
        else None
    )
    registry = build_default_registry(memory=memory, portal=portal)
    llm = llm_client or OpenAICompatibleClient(
        base_url=cfg.llm_base_url,
        api_key=cfg.llm_api_key,
        model=cfg.llm_model,
        timeout=cfg.llm_timeout,
    )

    app = FastAPI(title="Agentic AI Studio Server", version="3.0.0")
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_methods=["*"],
        allow_headers=["*"],
    )

    @app.get("/health")
    async def health() -> dict[str, Any]:
        return {
            "status": "ok",
            "model": cfg.llm_model,
            "portal_configured": portal is not None,
            "tools": registry.list_names(),
        }

    @app.get("/v1/tools")
    async def list_tools() -> dict[str, Any]:
        return {"tools": registry.schemas()}

    @app.post("/v1/agent/run")
    async def run_agent(req: AgentRunRequest) -> dict[str, Any]:
        if not cfg.llm_api_key and llm_client is None and "localhost" not in cfg.llm_base_url and "127.0.0.1" not in cfg.llm_base_url:
            raise HTTPException(
                status_code=400,
                detail="LLM_API_KEY is required for remote providers.",
            )
        run_cfg = AgentConfig(
            **{
                **cfg.__dict__,
                "max_steps": req.max_steps or cfg.max_steps,
            }
        )
        agent = ReActAgent(llm=llm, tools=registry, config=run_cfg)
        result = await agent.run(
            user_goal=req.goal,
            history=[item.model_dump() for item in req.history],
            on_approval=lambda _tool, _args: req.approve_device_actions,
        )
        return result.to_dict()

    @app.post("/v1/agent/stream")
    async def stream_agent(req: AgentRunRequest) -> StreamingResponse:
        queue: asyncio.Queue[dict[str, Any] | None] = asyncio.Queue()

        async def _producer() -> None:
            try:
                run_cfg = AgentConfig(
                    **{
                        **cfg.__dict__,
                        "max_steps": req.max_steps or cfg.max_steps,
                    }
                )
                agent = ReActAgent(llm=llm, tools=registry, config=run_cfg)
                await agent.run(
                    user_goal=req.goal,
                    history=[item.model_dump() for item in req.history],
                    on_approval=lambda _tool, _args: req.approve_device_actions,
                    on_event=lambda ev: queue.put(ev),
                )
            except Exception as exc:
                await queue.put({"type": "error", "message": str(exc)})
            finally:
                await queue.put(None)

        async def _sse_generator() -> AsyncGenerator[str, None]:
            task = asyncio.create_task(_producer())
            try:
                while True:
                    event = await queue.get()
                    if event is None:
                        yield "data: [DONE]\n\n"
                        break
                    yield f"data: {json.dumps(event, ensure_ascii=False)}\n\n"
            finally:
                if not task.done():
                    task.cancel()

        return StreamingResponse(_sse_generator(), media_type="text/event-stream")

    return app


app = create_app()
