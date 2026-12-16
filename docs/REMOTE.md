# Optional: remote access (phone off home WiFi)

Local-only setups need nothing beyond the main README. This is only for
when you want the agent link to keep working while the phone is away from
home WiFi.

## 1. Expose `/ws` only, never `/mcp`

Use a tunnel that lets you expose a single path/port, e.g. a
[Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/)
(free). Point the public hostname at `http://127.0.0.1:8790` and, if your
tunnel software supports path-based rules, restrict the public route to
`/ws`. If it can't restrict by path, rely on `bridge.py`'s own check: it
already rejects `/mcp` whenever a `CF-Connecting-IP` header is present,
so a tunnel-only client can never reach the control endpoint — but keeping
`/mcp` off the tunnel entirely is still the safer default.

## 2. (Optional) Add Cloudflare Access in front of the tunnel

Cloudflare Access adds a second authentication layer (a service-token
Client-Id/Secret) in front of your tunnel hostname, so even someone who
learns your `PHONE_TOKEN` can't connect without also passing Access.

1. Cloudflare dashboard → Zero Trust → Access → Service Auth → create a
   Service Token. You'll get a Client-Id and Client-Secret.
2. Create an Access Application for your tunnel hostname, with a policy
   that allows requests presenting that Service Token.
3. In the phone app's setup screen, fill in CF-Access-Client-Id and
   CF-Access-Client-Secret with those values.

If you skip this, just leave those two fields blank — everything still
works, you simply rely on `PHONE_TOKEN` alone plus whatever your tunnel
provider offers.

## 3. Point the phone app at the public URL

Server URL becomes your tunnel's `wss://your-tunnel-hostname/ws` instead of
the local `ws://PC-IP:8790/ws`.
