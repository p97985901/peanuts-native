#!/usr/bin/env python3
"""Async JSON WebSocket room relay; loopback-only, TLS terminates at reverse proxy."""
import asyncio, json, os, secrets, time
from aiohttp import web

HOST = os.getenv('PEANUTS_LISTEN', '127.0.0.1')
PORT = int(os.getenv('PEANUTS_PORT', '8765'))
HEARTBEAT_TIMEOUT = int(os.getenv('PEANUTS_HEARTBEAT_TIMEOUT', '35'))
MAX_ROOMS = int(os.getenv('PEANUTS_MAX_ROOMS', '2000'))
MAX_MESSAGES_PER_SECOND = 30
ROOMS = {}

class Room:
    def __init__(self): self.members = {}

def code():
    alphabet = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ'
    value = ''.join(secrets.choice(alphabet) for _ in range(8))
    return value[:4] + '-' + value[4:]

async def send(ws, obj):
    await ws.send_json(obj, dumps=lambda v: json.dumps(v, separators=(',', ':')))

async def broadcast(room, obj, exclude=None):
    await asyncio.gather(*(send(ws, obj) for ws in list(room.members) if ws is not exclude), return_exceptions=True)

async def leave(ws, room):
    if room is None: return
    room.members.pop(ws, None)
    if not room.members:
        for rid, current in list(ROOMS.items()):
            if current is room: del ROOMS[rid]; break
    else:
        await broadcast(room, {'type':'members', 'members':list(room.members.values())})

async def healthz(_request):
    return web.json_response({'status':'ok'})

async def websocket_handler(request):
    ws = web.WebSocketResponse(heartbeat=10, max_msg_size=65536, timeout=HEARTBEAT_TIMEOUT)
    await ws.prepare(request)
    room = None; identity = None; window_start = time.monotonic(); count = 0
    try:
        async for frame in ws:
            if frame.type != web.WSMsgType.TEXT:
                if frame.type in (web.WSMsgType.ERROR, web.WSMsgType.CLOSE): break
                continue
            now = time.monotonic()
            if now - window_start >= 1: window_start, count = now, 0
            count += 1
            if count > MAX_MESSAGES_PER_SECOND:
                await send(ws, {'type':'error','message':'消息过于频繁'})
                await ws.close(code=1013, message='rate limited'.encode()); break
            try: msg = json.loads(frame.data)
            except (ValueError, TypeError): await send(ws, {'type':'error','message':'消息格式错误'}); continue
            kind = msg.get('type')
            if kind == 'ping': await send(ws, {'type':'pong'}); continue
            if kind == 'create':
                if room: await send(ws, {'type':'error','message':'已在房间中'}); continue
                if len(ROOMS) >= MAX_ROOMS: await send(ws, {'type':'error','message':'服务器房间已满'}); continue
                identity = str(msg.get('name','玩家'))[:32] or '玩家'
                rid = code()
                while rid in ROOMS: rid = code()
                room = ROOMS[rid] = Room(); room.members[ws] = identity
                await send(ws, {'type':'created','room':rid,'members':[identity]})
            elif kind == 'join':
                rid = str(msg.get('room','')).upper().replace(' ','')
                target = ROOMS.get(rid)
                if not target: await send(ws, {'type':'error','message':'房间不存在或已关闭'}); continue
                if len(target.members) >= 8: await send(ws, {'type':'error','message':'房间已满'}); continue
                identity = str(msg.get('name','玩家'))[:32] or '玩家'
                room = target; room.members[ws] = identity
                await send(ws, {'type':'joined','room':rid,'members':list(room.members.values())})
                await broadcast(room, {'type':'members','members':list(room.members.values())}, ws)
            elif kind == 'leave':
                await leave(ws, room); room = None; identity = None
            elif kind in ('state','data'):
                if room is None: await send(ws, {'type':'error','message':'尚未加入房间'}); continue
                await broadcast(room, {'type':kind,'from':identity,'payload':msg.get('payload')}, ws)
            else: await send(ws, {'type':'error','message':'不支持的操作'})
    finally:
        await leave(ws, room)
    return ws

async def main():
    app = web.Application(client_max_size=65536)
    app.router.add_get('/healthz', healthz)
    app.router.add_get('/ws', websocket_handler)
    runner = web.AppRunner(app, access_log=None)
    await runner.setup()
    site = web.TCPSite(runner, HOST, PORT)
    await site.start()
    print(f'Peanuts relay listening on {HOST}:{PORT}; WebSocket /ws, health /healthz', flush=True)
    try: await asyncio.Future()
    finally: await runner.cleanup()

if __name__ == '__main__': asyncio.run(main())
