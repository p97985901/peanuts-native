# Peanuts room client contract

The in-game **玩家** tab always exposes **服务器联机…**. The client is `android/app/src/main/java/dev/peanuts/online/CoopClient.java`; controls are `dev/peanuts/ingame/CoopMenu.java`. It uses OkHttp 4.12.0 WebSocket support and connects only to `wss://hs.xzbbk.cn/ws`.

## Wire protocol

UTF-8 JSON frames follow `server/relay.py`: client commands `create{name}`, `join{room,name}`, `leave`, `ping`, and `state{payload}`. Server responses are `created{room,members}`, `joined{room,members}`, `members{members}`, `pong`, `error{message}`, and relayed `state{from,payload}`. Room codes are eight Crockford-style symbols shown as `XXXX-XXXX`. The client reconnects with exponential backoff up to 30 seconds; a disconnected host re-creates its room, while a joining client retries its room code. Transport failures display Chinese status and do not crash the game.

## Native mailbox contract

File: app-private `files/coop_state.json` (not shared storage). Java writes via a sibling temporary file + rename. The next native step can read/write this single mailbox; no native hook is added in this client/menu change.

```json
{
  "room": "ABCD-EFGH",
  "members": ["玩家A", "玩家B"],
  "connected": true,
  "probe_enabled": false,
  "status": "房间已连接",
  "error": null,
  "updated_at": 0,
  "local": {"x":0.0,"y":0.0,"z":0.0,"yaw":0.0,"anim":0,"timestamp":0},
  "remotes": [{"name":"玩家B","x":0.0,"y":0.0,"z":0.0,"yaw":0.0,"anim":0,"timestamp":0}]
}
```

`local` is native-owned input: position in meters (x/y/z), body yaw in degrees, basic animation integer, and Unix epoch milliseconds. Java reads it every 100 ms and relays it. `remotes` is Java-owned output with the same fields plus player name. Java updates remote entries by name and timestamps missing from network payloads on receipt. `probe_enabled` is the menu toggle for the next native integration; it does not invoke game code in this release. Writes should preserve the other side's fields and treat absent/malformed JSON as an empty mailbox.

## Legacy LAN shutdown

The game-page/Home `PlayTogether.offered` gate now always returns false; `LocalStart.arm` refuses LAN sessions; `CardRooms.browse` immediately cancels any pending local scan; and the Players tab is always present for the server menu instead of depending on the legacy LAN/Nextendo gates. Old Local/LDN sources and docs remain for compatibility/history, but these Android entry points do not start or discover LAN rooms.
