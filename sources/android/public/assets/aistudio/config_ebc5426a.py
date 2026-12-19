"""Configuration management for Agentic AI Studio."""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class AgentConfig:
    """Runtime settings for the LLM provider, DroidRun Portal, and agent loop."""

    llm_base_url: str = "https://api.openai.com/v1"
    llm_api_key: str = ""
    llm_model: str = "gpt-4o-mini"
    llm_timeout: float = 60.0
    portal_base_url: str = ""
    portal_token: str = ""
    portal_timeout: float = 20.0
    max_steps: int = 10
    require_approval: bool = True
    memory_db_path: str = "agent_memory.db"
    system_prompt: str = (
        "You are an autonomous, helpful AI agent. Use the provided tools when "
        "needed to calculate, remember facts, inspect or control a connected "
        "Android device via DroidRun Portal, and verify results before answering. "
        "Be concise, accurate, and transparent about actions taken."
    )

    @classmethod
    def from_env(cls) -> AgentConfig:
        """Load configuration from environment variables."""
        raw_approval = os.getenv("AGENT_REQUIRE_APPROVAL", "true").strip().lower()
        return cls(
            llm_base_url=os.getenv("LLM_BASE_URL", "https://api.openai.com/v1").strip(),
            llm_api_key=os.getenv("LLM_API_KEY", "").strip(),
            llm_model=os.getenv("LLM_MODEL", "gpt-4o-mini").strip(),
            llm_timeout=float(os.getenv("LLM_TIMEOUT", "60")),
            portal_base_url=os.getenv("PORTAL_BASE_URL", "").strip(),
            portal_token=os.getenv("PORTAL_TOKEN", "").strip(),
            portal_timeout=float(os.getenv("PORTAL_TIMEOUT", "20")),
            max_steps=max(1, min(30, int(os.getenv("AGENT_MAX_STEPS", "10")))),
            require_approval=raw_approval not in {"0", "false", "no"},
            memory_db_path=os.getenv("MEMORY_DB_PATH", "agent_memory.db").strip(),
        )
