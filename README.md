# PocketAgent

Control your Android phone from an AI agent (Claude, Hermes, or any
[MCP](https://modelcontextprotocol.io) client) — tap, swipe, type, read the
screen, launch apps, read notifications — through Android's Accessibility
API, wired into [Lawnchair](https://github.com/LawnchairLauncher/lawnchair)
as a small, self-contained overlay.

You bring your own Lawnchair checkout (any version that fits your phone /
Android release). PocketAgent never forks or vendors Lawnchair itself — it's
a handful of new files + three small patches you apply on top, so it stays
compatible with old and new phones alike and upgrades with upstream.

## Who this is for, and why

Right now most AI agents stop at your PC. Your phone is where a lot of real
life actually happens — WhatsApp, delivery apps, banking apps, OTPs, random
mobile-only forms — and none of it has an API. PocketAgent gives an agent
eyes and hands on your phone the same way it already has on your desktop.

- **Automate phone-only chores** — reorder from a food app, check a price,
  fill in a form, tap through a flow that has no API — by describing the
  task instead of doing the taps yourself.
- **Accessibility** — if tapping/swiping precisely is hard (motor
  impairment, low vision, shaky hands, age), you can drive the phone by
  describing what you want instead of hitting small targets.
- **Personal assistant workflows** — "read my notifications and tell me
  what's urgent," "open the banking app and check my balance," "mute this
  app for an hour" — handled by whatever agent you already use on your PC.
- **QA / app testing** — script and replay taps, swipes and screen reads on
  a real device without a full Appium/UIAutomator rig.
- **Builders & tinkerers** — a ready-made Accessibility-Service + MCP bridge
  to build your own phone-automation project on, instead of writing one
  from scratch.
- **Full control, not a black box** — it's a thin layer over a launcher you
  already trust the source of, with a kill switch always within reach and
  nothing enabled until you turn it on.

## What you get

- **Phone side** — an Accessibility Service + Notification Listener exposed
  as MCP tools: `tap`, `swipe`, `type_text`, `screenshot`, `read_screen`,
  `launch_app`, `list_apps`, notifications, and workspace/app-group helpers.
- **Kill switch** — a Quick Settings tile that instantly stops the agent
  link and can lock the screen. Agent is **off by default** on every
  fresh install/rebuild; you opt in explicitly.
- **Background-only mode** — optionally block interactive tools (tap/swipe/
  type/screenshot/read_screen) and only allow passive stuff like reading
  notifications.
- **PC side** — `bridge.py`, a tiny aiohttp server: the phone dials out over
  WebSocket (`/ws`), your MCP client talks JSON-RPC over HTTP (`/mcp`).
- **No secrets baked into the APK.** The built app ships empty; you pair it
  once per device from a settings screen, and credentials live only in that
  app's private storage. The APK itself is safe to share/forward.

## Two ways to run it

**1. Local network only (recommended, no extra setup)**
Phone and PC on the same WiFi. Point the app at `ws://<your-PC-LAN-IP>:8790/ws`.
That's it — no Cloudflare, no public exposure, no extra account needed.

**2. Remote (phone leaves the house)**
If you want the agent link to keep working off your home WiFi, put the
bridge's `/ws` endpoint behind a tunnel (e.g. a free
[Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/))
and optionally add Cloudflare Access in front of it for a second auth layer.
See [`docs/REMOTE.md`](docs/REMOTE.md). This is entirely optional — the
CF-Access fields in the phone app can be left blank.

Either way, the **`/mcp` control endpoint should stay on localhost/LAN only**
— never expose it to the public internet. `bridge.py` already refuses `/mcp`
requests that arrive via the tunnel's `CF-Connecting-IP` header, by design.

## Setup

### 1. Get a Lawnchair source tree

Clone [LawnchairLauncher/lawnchair](https://github.com/LawnchairLauncher/lawnchair)
— pick whatever branch/release matches your phone's Android version and
Lawnchair preference. Nothing here depends on a specific Lawnchair version;
if a patch fails to apply cleanly on a very different tree, open the 3 files
below and add the few lines by hand (they're short).

### 2. Drop in the overlay

Copy everything under [`overlay/`](overlay/) into your Lawnchair checkout,
preserving paths:

```
cp -r overlay/lawnchair/src/app/lawnchair/agent  <your-lawnchair>/lawnchair/src/app/lawnchair/
cp overlay/lawnchair/res/drawable/*.xml          <your-lawnchair>/lawnchair/res/drawable/
cp overlay/lawnchair/res/xml/*.xml               <your-lawnchair>/lawnchair/res/xml/
```

### 3. Apply the patches

From the root of your Lawnchair checkout:

```
git apply /path/to/pocketagent/patches/01-build.gradle.patch
git apply /path/to/pocketagent/patches/02-AndroidManifest.xml.patch
git apply /path/to/pocketagent/patches/03-LawnchairApp.kt.patch
```

`01-build.gradle.patch` just renames the app label — skip it or edit the
string if you want to keep the Lawnchair name.

### 4. Build & install the APK

Build exactly as you would stock Lawnchair (Android Studio or
`./gradlew assembleRelease` / `assembleDebug`). Install on the phone.

### 5. Run the bridge on your PC

```
cd bridge
pip install -r requirements.txt
cp .env.example .env
python3 -c "import secrets; print(secrets.token_hex(32))"   # run twice, fill PHONE_TOKEN + MCP_TOKEN in .env
python3 bridge.py
```

Or install it as a systemd service — see
[`bridge/pocketagent-bridge.service`](bridge/pocketagent-bridge.service).

### 6. Pair the phone

Open the "Hermes Agent" app (installed alongside Lawnchair), and fill in:
- **Server URL**: `ws://<your-PC-LAN-IP>:8790/ws` (local) or your tunnel URL (remote)
- **Bearer token**: the `PHONE_TOKEN` from your `.env`
- CF-Access fields: leave blank unless you set up remote access

Save, then grant **Accessibility** and **Notification access** via the two
buttons on that screen, then flip the enable switch.

### 7. Point your MCP client at the bridge

Configure Claude / Hermes / your MCP client to call `http://<PC-IP>:8790/mcp`
with `Authorization: Bearer <MCP_TOKEN>`.

## Not tied to Lawnchair — porting to another launcher (or any app)

The agent itself (`overlay/agent/`) is plain Android: an `AccessibilityService`,
a `NotificationListenerService`, a background `Service` holding the WebSocket
link, a boot receiver, a QS tile, and a setup Activity. None of it calls into
Lawnchair internals — Android's Accessibility API already works system-wide
no matter which installed app hosts the service, so taps/swipes/screen-reads
work across the whole device either way.

Lawnchair is just the reference host used here because it's open source and
actively maintained. Only the 3 patch files are Lawnchair-specific, and
they're small:

1. `01-build.gradle.patch` — app label rename (cosmetic, optional)
2. `02-AndroidManifest.xml.patch` — registers the new components/permissions
3. `03-LawnchairApp.kt.patch` — **one line**: `AgentService.start(this)`
   called from `Application.onCreate()`

To port to Nova Launcher, an AOSP launcher fork, or even a non-launcher app:
- Copy `overlay/lawnchair/src/app/lawnchair/agent/` (and the `res/` files)
  into that project, same relative structure.
- Add the equivalent manifest entries from `02-AndroidManifest.xml.patch`
  (service/receiver/tile declarations + permissions) adapted to that app's
  manifest.
- Call `AgentService.start(this)` once from that app's own
  `Application.onCreate()` (or any Activity's `onCreate()` — it doesn't have
  to be a launcher at all).

PRs adding a ready-made patch set for another launcher are welcome.

**Tested status:** everything in this repo — the overlay, all 3 patches, the
setup flow — is only actually built and tested against Lawnchair. Porting to
another launcher is expected to work given how these Android APIs behave,
but it hasn't been verified on anything else yet. Treat other-launcher ports
as untested until someone confirms one.

## Security notes

- Generate your own random tokens — never reuse the examples.
- `.env` is gitignored; never commit real secrets.
- Keep `/mcp` on localhost/LAN. Only `/ws` (phone link) should ever be
  tunneled, and only if you need off-WiFi access.
- The kill-switch QS tile and background-only mode are there so you (or
  anyone using your build) always has a fast, physical way to cut access.

## License

Apache License 2.0 — see [`LICENSE`](LICENSE). This project includes small
patches/additions on top of Lawnchair (also Apache-2.0); see
[`NOTICE`](NOTICE) for attribution.

## Support this project

If PocketAgent is useful to you, there's no paywall and no required payment
— it's free and open source. If you want to chip in:

- UPI (India): *link added soon*
- Ko-fi (international): *link added soon*

Starring the repo and sharing it with others helps just as much.
