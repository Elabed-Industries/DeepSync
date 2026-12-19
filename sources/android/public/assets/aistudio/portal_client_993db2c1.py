"""Async HTTP client for DroidRun Portal Android automation server."""

from __future__ import annotations

import base64
from typing import Any

import httpx


class PortalClient:
    """Client matching DroidRun Portal HTTP API endpoints."""

    def __init__(
        self,
        base_url: str,
        token: str = "",
        timeout: float = 20.0,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.token = token
        self.timeout = timeout

    def _headers(self, auth: bool = True) -> dict[str, str]:
        if auth and self.token:
            return {"Authorization": f"Bearer {self.token}"}
        return {}

    async def _get(
        self,
        path: str,
        *,
        params: dict[str, Any] | None = None,
        auth: bool = True,
    ) -> Any:
        async with httpx.AsyncClient(timeout=self.timeout) as client:
            resp = await client.get(
                f"{self.base_url}{path}",
                params=params,
                headers=self._headers(auth=auth),
            )
            resp.raise_for_status()
            return resp.json()

    async def _post(self, path: str, data: dict[str, Any]) -> Any:
        async with httpx.AsyncClient(timeout=self.timeout) as client:
            resp = await client.post(
                f"{self.base_url}{path}",
                data=data,
                headers=self._headers(auth=True),
            )
            resp.raise_for_status()
            return resp.json()

    async def ping(self) -> Any:
        return await self._get("/ping", auth=False)

    async def get_state_full(self, *, filtered: bool = True) -> Any:
        return await self._get(
            "/state_full",
            params={"filter": "true" if filtered else "false"},
        )

    async def get_packages(self) -> Any:
        return await self._get("/packages")

    async def take_screenshot_b64(self, *, hide_overlay: bool = True) -> str:
        async with httpx.AsyncClient(timeout=self.timeout) as client:
            resp = await client.get(
                f"{self.base_url}/screenshot",
                params={"hideOverlay": "true" if hide_overlay else "false"},
                headers=self._headers(auth=True),
            )
            resp.raise_for_status()
            return base64.b64encode(resp.content).decode("ascii")

    async def tap(self, x: int, y: int) -> Any:
        return await self._post("/tap", {"x": int(x), "y": int(y)})

    async def swipe(
        self,
        start_x: int,
        start_y: int,
        end_x: int,
        end_y: int,
        duration_ms: int = 300,
    ) -> Any:
        return await self._post(
            "/swipe",
            {
                "startX": int(start_x),
                "startY": int(start_y),
                "endX": int(end_x),
                "endY": int(end_y),
                "duration": int(duration_ms),
            },
        )

    async def input_text(self, text: str, *, clear: bool = True) -> Any:
        return await self._post(
            "/keyboard/input",
            {"text": text, "clear": "true" if clear else "false"},
        )

    async def start_app(self, package: str, activity: str = "") -> Any:
        payload: dict[str, Any] = {"package": package}
        if activity:
            payload["activity"] = activity
        return await self._post("/app", payload)

    async def global_action(self, action: int) -> Any:
        return await self._post("/global", {"action": int(action)})
