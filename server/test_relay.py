import asyncio
import json
import unittest
from unittest.mock import patch
from aiohttp import ClientSession, web
import relay

class RelayRoomTests(unittest.TestCase):
    def setUp(self): relay.ROOMS.clear()
    def test_room_codes_are_human_readable(self):
        with patch.object(relay.secrets, 'choice', side_effect=list('ABCDEFGH')):
            self.assertEqual(relay.code(), 'ABCD-EFGH')
    def test_room_member_limit_and_cleanup_model(self):
        room = relay.Room()
        clients = [object() for _ in range(8)]
        for i, ws in enumerate(clients): room.members[ws] = f'p{i}'
        self.assertEqual(len(room.members), 8)
        room.members.pop(clients[0])
        self.assertEqual(list(room.members.values()), [f'p{i}' for i in range(1,8)])
    def test_default_endpoint_is_loopback_tls_proxy_target(self):
        self.assertEqual(relay.HOST, '127.0.0.1')
        self.assertEqual(relay.PORT, 8765)

class RelaySmoke(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        relay.ROOMS.clear()
        app = web.Application()
        app.router.add_get('/healthz', relay.healthz)
        app.router.add_get('/ws', relay.websocket_handler)
        self.runner = web.AppRunner(app)
        await self.runner.setup()
        self.site = web.TCPSite(self.runner, '127.0.0.1', 0)
        await self.site.start()
        self.port = self.site._server.sockets[0].getsockname()[1]
        self.session = ClientSession()
    async def asyncTearDown(self):
        await self.session.close()
        await self.runner.cleanup()
    async def test_healthz_and_create_join_relay_disconnect_cleanup(self):
        async with self.session.get(f'http://127.0.0.1:{self.port}/healthz') as response:
            self.assertEqual(response.status, 200)
            self.assertEqual(await response.json(), {'status':'ok'})
        host = await self.session.ws_connect(f'http://127.0.0.1:{self.port}/ws')
        guest = await self.session.ws_connect(f'http://127.0.0.1:{self.port}/ws')
        await host.send_json({'type':'create','name':'host'})
        created = await host.receive_json()
        self.assertEqual(created['type'], 'created')
        await guest.send_json({'type':'join','room':created['room'],'name':'guest'})
        joined = await guest.receive_json()
        self.assertEqual(joined['members'], ['host','guest'])
        self.assertEqual((await host.receive_json())['type'], 'members')
        await guest.send_json({'type':'state','payload':{'x':2}})
        relayed = await host.receive_json()
        self.assertEqual(relayed['payload'], {'x':2})
        await guest.close()
        removed = await host.receive_json()
        self.assertEqual(removed['members'], ['host'])
        await host.close()
        for _ in range(20):
            if not relay.ROOMS: break
            await asyncio.sleep(.01)
        self.assertEqual(relay.ROOMS, {})

if __name__ == '__main__': unittest.main()
