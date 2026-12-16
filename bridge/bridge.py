"""Phone bridge: phone dials out via WebSocket (/ws); Hermes talks MCP (HTTP JSON-RPC) on /mcp."""
import asyncio, json, os, secrets, hmac, logging
from aiohttp import web, WSMsgType

PHONE_TOKEN = os.environ["PHONE_TOKEN"]
MCP_TOKEN = os.environ["MCP_TOKEN"]
PORT = int(os.environ.get("PORT", "8790"))
log = logging.getLogger("bridge")
logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")

state = {"ws": None, "tools": [], "info": {}, "pending": {}, "seq": 0}

def ok(a, b): return hmac.compare_digest(a.encode(), b.encode())

async def ws_handler(req):
    tok = req.headers.get("Authorization", "").removeprefix("Bearer ") or req.query.get("token", "")
    if not ok(tok, PHONE_TOKEN): return web.Response(status=401)
    ws = web.WebSocketResponse(heartbeat=20)
    await ws.prepare(req)
    if state["ws"] is not None and not state["ws"].closed: await state["ws"].close()
    state["ws"] = ws
    log.info("phone connected")
    try:
        async for m in ws:
            if m.type != WSMsgType.TEXT: continue
            d = json.loads(m.data)
            if d.get("type") == "hello":
                state["tools"] = d.get("tools", []); state["info"] = d.get("info", {})
                log.info("hello: %d tools, %s", len(state["tools"]), state["info"])
            elif d.get("type") == "result":
                f = state["pending"].pop(d["id"], None)
                if f and not f.done(): f.set_result(d["result"])
    finally:
        if state["ws"] is ws: state["ws"] = None
        for f in state["pending"].values():
            if not f.done(): f.set_exception(ConnectionError("phone disconnected"))
        state["pending"].clear()
        log.info("phone disconnected")
    return ws

async def call_phone(name, args, timeout=30):
    ws = state["ws"]
    if ws is None or ws.closed: raise ConnectionError("phone is offline")
    state["seq"] += 1; i = state["seq"]
    fut = asyncio.get_event_loop().create_future(); state["pending"][i] = fut
    await ws.send_str(json.dumps({"type": "call", "id": i, "name": name, "args": args}))
    try: return await asyncio.wait_for(fut, timeout)
    finally: state["pending"].pop(i, None)

def txt(s, err=False): return {"content": [{"type": "text", "text": s}], "isError": err}

async def mcp(req):
    if req.headers.get("CF-Connecting-IP"):  # came through the public tunnel: never allow
        return web.Response(status=403)
    if not ok(req.headers.get("Authorization", "").removeprefix("Bearer "), MCP_TOKEN): return web.Response(status=401)
    d = await req.json()
    m, rid, p = d.get("method"), d.get("id"), d.get("params") or {}
    if rid is None: return web.Response(status=202)
    if m == "initialize":
        res = {"protocolVersion": p.get("protocolVersion", "2025-03-26"), "capabilities": {"tools": {}},
               "serverInfo": {"name": "phone", "version": "1.0"}}
    elif m == "tools/list":
        extra = [{"name": "phone_status", "description": "Whether the phone is connected, plus device info.",
                  "inputSchema": {"type": "object", "properties": {}}}]
        res = {"tools": state["tools"] + extra}
    elif m == "tools/call":
        n, a = p.get("name"), p.get("arguments") or {}
        if n == "phone_status":
            on = state["ws"] is not None and not state["ws"].closed
            res = txt(json.dumps({"online": on, "info": state["info"]}))
        else:
            try: res = await call_phone(n, a)
            except Exception as e: res = txt(f"error: {e}", True)
    elif m == "ping": res = {}
    else: return web.json_response({"jsonrpc": "2.0", "id": rid, "error": {"code": -32601, "message": "no such method"}})
    return web.json_response({"jsonrpc": "2.0", "id": rid, "result": res})

app = web.Application()
app.add_routes([web.get("/ws", ws_handler), web.post("/mcp", mcp),
                web.get("/health", lambda r: web.json_response({"phone": state["ws"] is not None}))])
web.run_app(app, host="0.0.0.0", port=PORT, print=None)
