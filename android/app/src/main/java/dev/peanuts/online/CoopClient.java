package dev.peanuts.online;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Server-only co-op transport. Wire protocol matches server/relay.py: JSON create{name}, join{room,name}, leave, ping,
 * state{payload}; server replies created/joined{room,members}, members{members}, pong, error and relayed state{from,payload}.
 *
 * Native mailbox (app-private files/coop_state.json): {"room":string|null,"members":[string],"connected":boolean,
 * "probe_enabled":boolean,"local":{"x":float,"y":float,"z":float,"yaw":float,"anim":int,"timestamp":epochMs},
 * "remotes":[{"name":string,"x":float,"y":float,"z":float,"yaw":float,"anim":int,"timestamp":epochMs}]}.
 * Native writes `local`; Java reads it and publishes it. Java writes `remotes`, room/members/connection and probe flag.
 */
public final class CoopClient {
    public static final String DEFAULT_URL = "wss://hs.xzbbk.cn/ws";
    private static final long HEARTBEAT_MS = 10_000;
    private static final long STATE_MS = 100;
    private static final long RECONNECT_MAX_MS = 30_000;
    private static volatile CoopClient instance;

    public interface Listener { void changed(Snapshot snapshot); }
    public static final class Snapshot {
        public final String status, room, error;
        public final List<String> members;
        public final boolean connected;
        Snapshot(String status, String room, String error, List<String> members, boolean connected) {
            this.status=status; this.room=room; this.error=error; this.members=new ArrayList<>(members); this.connected=connected;
        }
    }

    private final Context app;
    private final File mailbox;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient http = new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(15, TimeUnit.SECONDS).build();
    private final Object lock = new Object();
    private WebSocket socket;
    private Listener listener;
    private String room, name="玩家", intent;
    private String status="未连接", error;
    private List<String> members = new ArrayList<>();
    private boolean connected, manuallyClosed, probe;
    private int retry;
    private long generation;

    public static CoopClient get(Context context) {
        CoopClient c=instance;
        if (c==null) synchronized (CoopClient.class) { c=instance; if (c==null) instance=c=new CoopClient(context); }
        return c;
    }
    private CoopClient(Context c) { app=c.getApplicationContext(); mailbox=new File(app.getFilesDir(), "coop_state.json"); readMailbox(); }
    public void listener(Listener l) { synchronized(lock) { listener=l; } publish(); }
    public Snapshot snapshot() { synchronized(lock) { return new Snapshot(status,room,error,members,connected); } }
    public void create(String playerName) { synchronized(lock) { name=clean(playerName); intent="create"; room=null; manuallyClosed=false; retry=0; error=null; } connect(false); }
    public void join(String codeOrLink, String playerName) {
        String code=normalizeRoom(codeOrLink);
        if (code.isEmpty()) { setError("请输入有效的房间码或邀请链接"); return; }
        synchronized(lock) { name=clean(playerName); intent="join"; room=code; manuallyClosed=false; retry=0; error=null; }
        connect(false);
    }
    public void disconnect() {
        synchronized(lock) { manuallyClosed=true; generation++; intent=null; connected=false; status="已断开"; error=null; WebSocket w=socket; socket=null; if(w!=null) { w.send("{\"type\":\"leave\"}"); w.close(1000,"leave"); } members.clear(); }
        writeMailbox(); publish();
    }
    public boolean probeEnabled() { synchronized(lock) { return probe; } }
    public void probeEnabled(boolean value) { synchronized(lock) { probe=value; } writeMailbox(); publish(); }
    public File mailbox() { return mailbox; }

    private void connect(boolean reconnect) {
        final long gen;
        synchronized(lock) {
            if (manuallyClosed || intent==null) return;
            gen=++generation; connected=false; status=reconnect?"正在重新连接":"正在连接"; error=null;
            Request req=new Request.Builder().url(DEFAULT_URL).build();
            socket=http.newWebSocket(req, new WebSocketListener() {
                @Override public void onOpen(WebSocket ws, Response response) {
                    synchronized(lock) { if(gen!=generation) { ws.close(1000,"stale"); return; } connected=true; retry=0; status="已连接"; error=null; }
                    try {
                        if ("create".equals(intent)) ws.send(json("create", new JSONObject().put("name",name)));
                        else if ("join".equals(intent)) ws.send(json("join", new JSONObject().put("room",room).put("name",name)));
                    } catch (JSONException e) { setError("无法准备联机请求"); }
                    main.postDelayed(() -> heartbeat(gen), HEARTBEAT_MS); main.postDelayed(() -> sendState(gen), STATE_MS); writeMailbox(); publish();
                }
                @Override public void onMessage(WebSocket ws, String text) { receive(gen,text); }
                @Override public void onFailure(WebSocket ws, Throwable t, Response response) { failed(gen,"联机服务器暂不可用，请检查网络或稍后重试"); }
                @Override public void onClosed(WebSocket ws,int code,String reason) { failed(gen,"与联机服务器的连接已断开"); }
            });
        }
        publish();
    }
    private void failed(long gen,String message) {
        long delay;
        synchronized(lock) {
            if(gen!=generation || manuallyClosed) return;
            socket=null; connected=false; status="连接中断"; error=message; delay=Math.min(RECONNECT_MAX_MS,1000L << Math.min(retry++,5));
        }
        writeMailbox(); publish(); main.postDelayed(() -> connect(true),delay);
    }
    private void heartbeat(long gen) {
        WebSocket w; synchronized(lock) { if(gen!=generation || !connected || socket==null) return; w=socket; }
        w.send("{\"type\":\"ping\"}"); main.postDelayed(() -> heartbeat(gen),HEARTBEAT_MS);
    }
    private void sendState(long gen) {
        WebSocket w; JSONObject local=null;
        synchronized(lock) { if(gen!=generation || !connected || socket==null) return; w=socket; }
        try { JSONObject root=readMailboxJson(); local=root.optJSONObject("local"); } catch(Exception ignored) {}
        if(local!=null) { JSONObject p=new JSONObject(); try { p.put("x",local.optDouble("x",0)); p.put("y",local.optDouble("y",0)); p.put("z",local.optDouble("z",0)); p.put("yaw",local.optDouble("yaw",0)); p.put("anim",local.optInt("anim",0)); p.put("timestamp",local.optLong("timestamp",System.currentTimeMillis())); w.send(json("state",new JSONObject().put("payload",p))); } catch(JSONException ignored) {} }
        main.postDelayed(() -> sendState(gen),STATE_MS);
    }
    private void receive(long gen,String raw) {
        try {
            JSONObject m=new JSONObject(raw); String type=m.optString("type");
            synchronized(lock) {
                if(gen!=generation) return;
                if("created".equals(type)||"joined".equals(type)) { room=m.optString("room",room); status="房间已连接"; members=names(m.optJSONArray("members")); error=null; }
                else if("members".equals(type)) members=names(m.optJSONArray("members"));
                else if("pong".equals(type)) { /* server heartbeat acknowledged */ }
                else if("error".equals(type)) { error=m.optString("message","服务器返回错误"); status="联机错误"; }
                else if("state".equals(type)) storeRemote(m.optString("from","玩家"),m.optJSONObject("payload"));
            }
            writeMailbox(); publish();
        } catch(Exception e) { setError("收到无法识别的联机数据"); }
    }
    private void storeRemote(String player,JSONObject payload) throws Exception {
        if(payload==null) return;
        JSONObject root=readMailboxJson(); JSONArray remotes=root.optJSONArray("remotes"); if(remotes==null) remotes=new JSONArray();
        JSONObject state=new JSONObject().put("name",player).put("x",payload.optDouble("x",0)).put("y",payload.optDouble("y",0)).put("z",payload.optDouble("z",0)).put("yaw",payload.optDouble("yaw",0)).put("anim",payload.optInt("anim",0)).put("timestamp",payload.optLong("timestamp",System.currentTimeMillis()));
        JSONArray next=new JSONArray(); boolean found=false;
        for(int i=0;i<remotes.length();i++) { JSONObject old=remotes.optJSONObject(i); if(old!=null && player.equals(old.optString("name"))) { if(!found) { next.put(state); found=true; } } else if(old!=null) next.put(old); }
        if(!found) next.put(state); root.put("remotes",next); writeJson(root);
    }
    private void writeMailbox() {
        try { synchronized(lock) { JSONObject root=readMailboxJson(); root.put("room",room==null?JSONObject.NULL:room).put("members",new JSONArray(members)).put("connected",connected).put("probe_enabled",probe).put("status",status).put("error",error==null?JSONObject.NULL:error).put("updated_at",System.currentTimeMillis()); writeJson(root); } } catch(Exception ignored) {}
    }
    private JSONObject readMailboxJson() throws Exception {
        if(!mailbox.isFile()) return new JSONObject(); byte[] b=java.nio.file.Files.readAllBytes(mailbox.toPath()); return new JSONObject(new String(b,StandardCharsets.UTF_8));
    }
    private void readMailbox() { try { JSONObject j=readMailboxJson(); probe=j.optBoolean("probe_enabled",false); } catch(Exception ignored) {} }
    private void writeJson(JSONObject j) throws Exception {
        File tmp=new File(mailbox.getPath()+".tmp"); byte[] bytes=j.toString().getBytes(StandardCharsets.UTF_8);
        try(FileOutputStream out=new FileOutputStream(tmp)) { out.write(bytes); out.getFD().sync(); }
        if(!tmp.renameTo(mailbox)) { try(FileOutputStream out=new FileOutputStream(mailbox)) { out.write(bytes); out.getFD().sync(); } tmp.delete(); }
    }
    private void publish() { Listener l; Snapshot s; synchronized(lock) { l=listener; s=new Snapshot(status,room,error,members,connected); } if(l!=null) main.post(() -> l.changed(s)); }
    private void setError(String e) { synchronized(lock) { error=e; status="联机错误"; } writeMailbox(); publish(); }
    private static List<String> names(JSONArray a) { List<String> r=new ArrayList<>(); if(a!=null) for(int i=0;i<a.length();i++) r.add(a.optString(i)); return r; }
    private static String json(String type,JSONObject fields) { try { fields.put("type",type); return fields.toString(); } catch(JSONException e) { return "{}"; } }
    private static String clean(String n) { n=n==null?"玩家":n.trim(); return n.isEmpty()?"玩家":n.substring(0,Math.min(n.length(),32)); }
    public static String normalizeRoom(String input) {
        if(input==null) return ""; String s=input.trim(); int q=s.toLowerCase(java.util.Locale.ROOT).lastIndexOf("room="); if(q>=0) s=s.substring(q+5); else { int i=s.lastIndexOf('/'); if(i>=0) s=s.substring(i+1); } if(s.startsWith("TOTK-")) s=s.substring(5);
        s=s.toUpperCase(java.util.Locale.ROOT).replace("-","").replace(" ",""); if(s.length()!=8 || !s.matches("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{8}")) return ""; return s.substring(0,4)+"-"+s.substring(4);
    }
}
