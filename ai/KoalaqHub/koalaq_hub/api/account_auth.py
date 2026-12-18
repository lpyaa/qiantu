"""Bind AI HTTP/WebSocket identities to the verified EasyAccounts login token."""
import datetime
from urllib.parse import parse_qs, urlencode

import httpx
from fastapi.responses import JSONResponse
from koalaq_hub.config.settings import config
from koalaq_hub.models.data_models import User


class AccountAuthMiddleware:
    def __init__(self, app, user_manager):
        self.app = app
        self.users = user_manager

    async def __call__(self, scope, receive, send):
        kind = scope.get("type")
        path = scope.get("path", "")
        if kind not in ("http", "websocket") or not (
            path.startswith("/api/v1/") or path.startswith("/ws/")
            or path.startswith(("/mcp", "/sse", "/messages"))
        ) or scope.get("method") == "OPTIONS":
            return await self.app(scope, receive, send)
        headers = dict(scope.get("headers", []))
        query = parse_qs(scope.get("query_string", b"").decode())
        token = headers.get(b"authorization", b"").decode() or query.get("token", [""])[0]
        if not token and kind == "websocket":
            pairs = query.get("tool_tokens", [""])[0].split("|")
            token = dict(p.split("=", 1) for p in pairs if "=" in p).get("Authorization", "")
        try:
            if not token:
                raise ValueError("missing token")
            async with httpx.AsyncClient(timeout=5, trust_env=False) as client:
                response = await client.get(config.easyaccounts_url.rstrip("/") + "/auth/me", headers={"Authorization": token})
                response.raise_for_status()
                result = response.json()
            if result.get("code") != 0:
                raise ValueError("invalid token")
            identity = result["data"]
            user_id = identity["userId"]
            if not self.users.get_user(user_id):
                self.users.storage.add_user(User(user_id=user_id, username=identity["username"],
                    created_at=datetime.datetime.now().isoformat(), extra_data=None))
        except Exception:
            if kind == "websocket":
                await send({"type": "websocket.close", "code": 4401, "reason": "请重新登录"})
            else:
                await JSONResponse({"code": 401, "message": "请重新登录"}, status_code=401)(scope, receive, send)
            return
        if path.startswith("/api/v1/users/") and path not in ("/api/v1/users/profile/me", "/api/v1/users/" + user_id):
            await JSONResponse({"code": 403, "message": "只能访问自己的账户"}, status_code=403)(scope, receive, send)
            return
        headers[b"user_id"] = user_id.encode()
        scope["headers"] = list(headers.items())
        if kind == "websocket":
            query["user_id"] = [user_id]
            # A client cannot supply another account's tool token.
            query["tool_tokens"] = ["Authorization=" + token]
            scope["query_string"] = urlencode(query, doseq=True).encode()
        await self.app(scope, receive, send)
