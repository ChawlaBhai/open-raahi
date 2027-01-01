# Raahi convoy relay

A small Cloudflare Worker that passes messages between riders in the same group when they are too far apart for Wi-Fi, and serves the page behind an invite link (`/j`).

It cannot read what passes through. The room name is derived from the group code, and every message (position, name, voice) is encrypted on the phones with a key made from that code. The code is 12 random characters. The relay does see IP addresses, when phones connect and how much they send.

## Run it on your own computer

```bash
npx wrangler dev --port 8787
```

To run the app's unit tests against it too:

```bash
RAAHI_RELAY=ws://127.0.0.1:8787 ./gradlew :app:testDebugUnitTest
```

## Put it online

```bash
npx wrangler login
npx wrangler deploy
```

Wrangler prints the address, such as `https://raahi-convoy.<you>.workers.dev`. Use it with `wss://` in front, in one of two ways:

- put it in `Services.RELAY` (`app/src/main/java/app/raahi/core/Services.kt`) and build, so every phone with your build has it;
- or type it on the Convoy page while on air, under **Your relay**. Each rider in the group types the same address.

## What it costs

It runs on the Workers Free plan. Cloudflare's published free limits for Durable Objects are 100,000 requests and 13,000 GB-s a day, with 20 incoming WebSocket messages counted as one request and outgoing ones free. Raahi sends 25 messages a second while a rider talks and one every 2 seconds per rider otherwise, so the free plan covers roughly 20 hours of talking, or about 28 hours of a group being on air, per day across all groups. Past the limit the relay stops answering until midnight UTC; nothing is charged. These are estimates from the published limits, not measurements.

## Limits

- 16 riders in a group.
- A connection sending more than 40 messages a second is throttled, then closed.
- Voice travels over TCP, so on a weak signal it arrives late or is dropped. Expect a delay of a fraction of a second or more on mobile data.
