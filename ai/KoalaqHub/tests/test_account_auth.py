import asyncio
import unittest
from types import SimpleNamespace
from unittest.mock import patch
from urllib.parse import parse_qs

from koalaq_hub.api.account_auth import AccountAuthMiddleware


class AccountAuthTests(unittest.IsolatedAsyncioTestCase):
    async def run_guard(self, scope, identity=None):
        sent, forwarded = [], []
        async def app(scope, receive, send): forwarded.append(scope)
        async def send(message): sent.append(message)
        class Client:
            def __init__(self, **kwargs): pass
            async def __aenter__(self): return self
            async def __aexit__(self, *args): pass
            async def get(self, *args, **kwargs):
                if identity is None: raise ValueError("invalid token")
                return SimpleNamespace(raise_for_status=lambda: None, json=lambda: {"code": 0, "data": identity})
        users = SimpleNamespace(get_user=lambda _: object())
        with patch("koalaq_hub.api.account_auth.httpx.AsyncClient", Client):
            await AccountAuthMiddleware(app, users)(scope, None, send)
        return sent, forwarded

    async def test_forged_user_header_is_replaced(self):
        scope = {"type": "http", "path": "/api/v1/conversations", "method": "GET",
                 "headers": [(b"authorization", b"valid-a"), (b"user_id", b"account-b")]}
        _, forwarded = await self.run_guard(scope, {"userId": "account-a", "username": "Alice"})
        self.assertEqual(dict(forwarded[0]["headers"])[b"user_id"], b"account-a")

    async def test_user_id_alone_does_not_authenticate(self):
        sent, forwarded = await self.run_guard({"type": "http", "method": "GET", "path": "/api/v1/conversations",
                "headers": [(b"user_id", b"account-b")]})
        self.assertFalse(forwarded)
        self.assertEqual(sent[0]["status"], 401)

    async def test_websocket_uses_verified_identity_and_tool_token(self):
        scope = {"type": "websocket", "path": "/ws/chat", "headers": [],
                 "query_string": b"user_id=account-b&tool_tokens=Authorization%3Dvalid-a"}
        _, forwarded = await self.run_guard(scope, {"userId": "account-a", "username": "Alice"})
        query = parse_qs(forwarded[0]["query_string"].decode())
        self.assertEqual(query["user_id"], ["account-a"])
        self.assertEqual(query["tool_tokens"], ["Authorization=valid-a"])

    async def test_cannot_enumerate_other_users(self):
        sent, forwarded = await self.run_guard({"type": "http", "method": "GET", "path": "/api/v1/users/list",
                 "headers": [(b"authorization", b"valid-a")]}, {"userId": "account-a", "username": "Alice"})
        self.assertFalse(forwarded)
        self.assertEqual(sent[0]["status"], 403)


if __name__ == "__main__": unittest.main()
