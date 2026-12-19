"""SQLite WAL persistent key-value memory store for the agent."""

from __future__ import annotations

import sqlite3
from datetime import datetime, timezone
from pathlib import Path


class MemoryStore:
    """Lightweight offline-first SQLite memory store using WAL mode."""

    def __init__(self, db_path: str | Path = "agent_memory.db") -> None:
        self.db_path = str(db_path)
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path)
        conn.execute("PRAGMA journal_mode=WAL;")
        return conn

    def _init_db(self) -> None:
        with self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS agent_memory (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                )
                """
            )
            conn.commit()

    def set(self, key: str, value: str) -> dict[str, str]:
        now = datetime.now(timezone.utc).isoformat()
        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO agent_memory (key, value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET
                    value = excluded.value,
                    updated_at = excluded.updated_at
                """,
                (key.strip(), value, now),
            )
            conn.commit()
        return {"key": key.strip(), "value": value, "updated_at": now}

    def get(self, key: str) -> dict[str, str] | None:
        with self._connect() as conn:
            row = conn.execute(
                "SELECT key, value, updated_at FROM agent_memory WHERE key = ?",
                (key.strip(),),
            ).fetchone()
        if not row:
            return None
        return {"key": row[0], "value": row[1], "updated_at": row[2]}

    def search(self, query: str = "", limit: int = 20) -> list[dict[str, str]]:
        pattern = f"%{query.strip()}%"
        with self._connect() as conn:
            rows = conn.execute(
                """
                SELECT key, value, updated_at
                FROM agent_memory
                WHERE key LIKE ? OR value LIKE ?
                ORDER BY updated_at DESC
                LIMIT ?
                """,
                (pattern, pattern, max(1, min(100, limit))),
            ).fetchall()
        return [
            {"key": r[0], "value": r[1], "updated_at": r[2]}
            for r in rows
        ]

    def delete(self, key: str) -> bool:
        with self._connect() as conn:
            cur = conn.execute(
                "DELETE FROM agent_memory WHERE key = ?",
                (key.strip(),),
            )
            conn.commit()
            return cur.rowcount > 0
