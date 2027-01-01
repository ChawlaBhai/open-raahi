// Raahi convoy relay.
// Riders in a group connect to the same room and every message one sends is passed to the others.
// The relay never sees a group code, a name, a location or a voice: the room name is a hash of the
// group code, and every message is encrypted on the phones with a key made from that code.

const MAX_RIDERS = 16;
const MAX_BYTES = 1400;
// Keeps usage, and so any bill, small. A phone sends about 25 messages a second while its rider talks;
// one that keeps sending far faster than that is not Raahi, so its connection is closed.
const PER_SECOND = 40;
const BURST = 120;
const STRIKES = 400;

export class Room {
  constructor(state) { this.state = state; this.budget = new WeakMap(); }

  allowed(ws) {
    const now = Date.now();
    const b = this.budget.get(ws) || { left: BURST, at: now, over: 0 };
    b.left = Math.min(BURST, b.left + ((now - b.at) / 1000) * PER_SECOND);
    b.at = now;
    this.budget.set(ws, b);
    if (b.left >= 1) { b.left -= 1; return true; }
    if (++b.over > STRIKES) { try { ws.close(1008, "too fast"); } catch { /* already gone */ } }
    return false;
  }

  async fetch(request) {
    if (request.headers.get("Upgrade") !== "websocket") return new Response("Expected a WebSocket", { status: 426 });
    // A phone that lost signal leaves its old connection behind. When the same phone comes back,
    // that one is closed, so dead connections do not fill up the group.
    const tag = new URL(request.url).searchParams.get("c") || "";
    const mine = /^[a-f0-9]{12}$/.test(tag);
    if (mine) for (const old of this.state.getWebSockets(tag)) { try { old.close(1000, "replaced"); } catch { /* already gone */ } }
    const open = this.state.getWebSockets().filter((w) => w.readyState === 1).length;
    if (open >= MAX_RIDERS) return new Response("This group is full", { status: 503 });
    const pair = new WebSocketPair();
    this.state.acceptWebSocket(pair[1], mine ? [tag] : []);
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  webSocketMessage(from, message) {
    if (!this.allowed(from) || typeof message === "string" || message.byteLength > MAX_BYTES) return;
    for (const other of this.state.getWebSockets()) {
      if (other === from) continue;
      try { other.send(message); } catch { /* that rider has dropped; their socket closes itself */ }
    }
  }

  webSocketClose(ws, code) { try { ws.close(code === 1005 || code === 1006 ? 1000 : code); } catch { /* already closed */ } }
  webSocketError(ws) { try { ws.close(1011); } catch { /* already closed */ } }
}

// The page behind an invite link. The group code sits after the # in the link, which a browser
// never sends to the server, so the relay does not learn it from this page either.
const JOIN_PAGE = `<!doctype html>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="no-referrer">
<title>Join a Raahi ride</title>
<style>body{margin:0;background:#08090a;color:#f2efe6;font:17px/1.5 system-ui,sans-serif;padding:32px 20px;max-width:28rem;margin:auto}
a{display:block;text-align:center;background:#ff9d1f;color:#08090a;font-weight:700;padding:18px;border-radius:14px;text-decoration:none}
code{display:block;font-size:28px;text-align:center;margin:20px 0;letter-spacing:.06em}p{color:#8d8a80}</style>
<h1>Join the ride</h1>
<a id="open" href="#">Open in Raahi</a>
<code id="code"></code>
<p>Raahi has to be installed on this Android phone. If the button does nothing, open Raahi, go to Convoy, and paste this code.</p>
<script>
const h = location.hash.slice(1);
if (/^[A-Za-z0-9]{4}-[A-Za-z0-9]{4}-[A-Za-z0-9]{4}(\\.[0-9a-fA-F]{16})?$/.test(h)) {
  document.getElementById("code").textContent = h.split(".")[0];
  document.getElementById("open").href = "raahi://join/" + h;
} else document.getElementById("code").textContent = "This link is incomplete";
</script>`;

export default {
  async fetch(request, env) {
    const path = new URL(request.url).pathname;
    if (path === "/j") return new Response(JOIN_PAGE, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=300" } });
    const room = path.match(/^\/r\/([a-f0-9]{24})$/);
    if (!room) return new Response("Raahi convoy relay is up.\n");
    return env.ROOM.get(env.ROOM.idFromName(room[1])).fetch(request);
  },
};
