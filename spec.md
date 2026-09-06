# wing-mcp — MCP Server for Behringer WING Compact

## 1. Purpose

MCP server exposing the Behringer WING Compact to LLM clients (Claude Desktop/Code) for AI-driven console configuration: channel setup, routing, sends, scene recall. Primary use case: setting the desk up by describing it — "channels 1-8 are Kick, Snare, HiHat, ... drums in red" — instead of touching forty screens at a changeover.

The server configures the **live console**. Saving and recalling setups is the console's job: scenes and shows live on the desk, created and saved there by the operator. This server does not keep a shadow copy of anyone's show.

## 2. Scope

### In scope (v1)
- Read/write access to the full WING parameter tree via OSC/UDP
- Semantic tools for channel setup, routing, sends, mute groups
- Scene *recall* and show state (read-only + navigation)
- Schema discovery and validation
- Reading live state back, so a setup can be checked without walking to the surface

### Out of scope
- Scene/show *creation* on the console — not supported by the remote protocol (recall only). Persisting a setup is done on the desk: press SAVE, or store a scene.
- Storing setups on this server. Saving and recalling belongs to the console; a server-side copy would be a second, weaker filing system that only works when this laptop is present.
- Metering (needs native TCP; v2)
- Audio, WING-LIVE, firmware management
- A public HTTP surface. The HTTP transport is enabled in **dev mode only**, for the Dev UI at `/q/dev-ui`, which cannot see a stdio server; the packaged application is stdio-only and binds no port

## 3. Constraints (protocol facts, WING Remote Protocols v3.1)

> Reference document: `doc/WING_Remote-Protocols-3.1-03.pdf` (38 MB, git-ignored — not in the repo).
> Obtain it from the Behringer/Music Tribe WING download page and drop it into `doc/` before working on
> protocol details; every constraint below is sourced from it.

| # | Constraint | Consequence |
|---|-----------|-------------|
| C1 | Console offers exactly 3 interfaces: native binary TCP :2222 (max 24 clients), OSC UDP :2223, MIDI. No HTTP/REST/WebSocket. | v1 = OSC/UDP; native TCP is v2 upgrade path |
| C2 | Only **one** OSC event subscription console-wide; renewal required <10 s | Scheduler-based renewal; degrade to polling if another OSC client (rare) steals it |
| C3 | UDP = no delivery guarantee | Verify-after-write for critical params; idempotent batches |
| C4 | Scene API: `/$ctl/lib` exposes `$scenes`, `$actidx`, `$active`, `$actshow`, `$actionidx`, `$action` (GO/NEXT/PREV/GONEXT/GOPREV/GOTAG) — recall only | No `save_scene` tool; expose limitation in tool descriptions |
| C5 | `$savenow` writes to flash | Never call in loops; guard rail in code |
| C6 | Node dumps: `,s *` = snapshot-equivalent data, `?` = parameter descriptions (type/range/enum), `#` = both | `?` crawl at startup → schema cache |
| C7 | Console applies each OSC message immediately | Order-sensitive batches (e.g. `conn/grp` before `conn/in`) sent back-to-back |
| C8 | Discovery: broadcast `WING?` to UDP :2222 → `WING,<ip>,<name>,<model>,<serial>,<fw>` | `discover_console` tool; static/reserved IP preferred |
| C9 | Reads never return a bare value: `,s` for strings/enums, `,sff` for floats, `,sfi` for ints — always (display text, raw 0..1, value). Verified on hardware: `/ch/1/fdr` → `-oo, 0.0, -144.0` | `WingReading` carries all three; the display text is what an LLM should be shown |
| C10 | The console reports faults on `/*`, not on the address that failed: `NODE NOT FOUND`, `VALUE ERROR`, `BUFFER OVERFLOW`, `NODE IS NOT PAR`, `INCOMPLETE DATA`, `STACK EMPTY` | Address-matched correlation must recognise `/*`, or a typo looks like a dead network. `OK` on `/*` is an acknowledgement, not a fault |
| C11 | Any value can be written as a string; the console converts (`/ch/2/fdr ,s -2`). Writes are never echoed | `wing_set` sends text and confirms by reading back |
| C12 | The surface strip shows the **source**, not the channel, while `/ch/N/clink` is 1 (the default). `/ch/N/{$name,$col,$icon}` are read-only and reflect what the strip actually renders; `/ch/N/{name,col,icon}` are per-channel overrides that stay invisible while linked | Confirm channel appearance on `$name`, never on `name` |
| C13 | Building a channel list therefore means writing `/io/in/<grp>/<n>/{name,col,icon}`, with `<grp>`/`<n>` read from `/ch/N/in/conn/{grp,in}` | `set_channel` edits the source by default; `/ch/N/name` only on an explicit override request |
| C15 | In a `,sfi` reply the third element is a **zero-based ordinal within the parameter's range**, not the value: socket 1 of `/ch/N/in/conn/in` reports 0, colour 1 reports 0, while `mute` and `icon` (ranges from 0) happen to agree. The display text carries the real value | `OscWingClient` derives ints from the display text; trusting the wire int silently addressed `/io/in/LCL/0` |
| C21 | Mute group **membership** is not under `/mgrp` and not a channel parameter: it is written in the channel's `tags` string as `#M1`, comma-separated for several (`#M2,#M3`). The manual only ever calls tags "console or user defined tags for grouping and filtering" and never connects them to mute groups. Found by assigning a channel on the surface and reading back what changed | `set_mute_groups` edits only the `#Mn` entries and preserves whatever else shares that field |
| C22 | DCA membership was **not** found anywhere: no channel carries a DCA tag and `/dca/N` exposes only name, colour, icon, led, mute, fader, solo and monitor | Treat DCA assignment as surface-only until proven otherwise |
| C19 | A node's parameters depend on what is loaded into it: `/ch/N/dyn` exposes `thr`, `ratio`, `att`, `rel` under a `COMP` model and **none of them** under `LA`. The console does not error for a missing parameter — it simply never answers | Set the model first, then ask the node what it has (`,s ?`) before writing. A timeout is not always a network problem |
| C20 | The `?` description gives the **wire type**: `int` means an OSC int, `lin`/`log` mean a float, `list` means a string. Writing the wrong type is silently ignored — attack and release, described as `lin`/`log`, would not move when sent as ints | Take the type from the description, not from how the value reads |
| C18 | Preamp gain is **stepped as well as clamped**, and the grid differs per input type. A Compact's local preamps step 2.5 dB over -2.5..45.0: asking 18.5 gives 17.5, asking 12 gives 12.5, asking 60 gives 45.0 | Read-back must distinguish "the console snapped it" from "the write was lost" — three retries then report the value it settled on |
| C17 | Every channel is patched to an input out of the box, so "is it patched" says nothing about whether a channel is in use. The **name** is the signal | `read_channels` filters on name, not on patching |
| C16 | Writes are genuinely lost on a quiet LAN: labelling 8 channels dropped 2 of 16 messages on one run, and a repeat landed them | Semantic tools verify by read-back and resend; writes are idempotent so retrying is free |
| C14 | Out-of-range values are **clamped, not rejected**: `/io/in/LCL/1/col = 99` silently became 18 (range 1..18) | Never treat a successful write as proof the value was accepted; the read-back is the truth. Pre-validate against the schema cache once it exists |

## 4. Architecture

```
Claude (MCP client)
   │ stdio (JSON-RPC)
┌──▼───────────────────────────────┐
│ wing-mcp (Quarkus)               │
│  @Tool layer, split by capability │
│  ├─ Semantic tools (validated)   │
│  ├─ Low-level escape hatch       │
│  ├─ SchemaCache (from ? crawl)   │
│  └─ WingClient (interface)       │
│      └─ OscWingClient (v1)       │
│      └─ NativeWingClient (v2)    │
└──┬───────────────────────────────┘
   │ OSC / UDP :2223
┌──▼──────────┐
│ WING Compact│
└─────────────┘
```

### 4.1 Transport layer (`WingClient`)
- Interface abstracting transport; OSC/UDP implementation in v1, native TCP binary (:2222) as drop-in v2.
- OSC codec hand-written (~100 LOC): padded addresses, type tags `,s ,i ,f`, big-endian payloads, blob replies. No external OSC library.
- Request/response: OSC is stateless → per-address correlation map, configurable timeout (default 500 ms), single retry.
- `DatagramSocket` with `setSoTimeout` per attempt — blocking NIO's `DatagramChannel` has no receive
  timeout without a `Selector`, and a per-attempt deadline is the whole point here. Implemented as a
  plain POJO (`OscWingClient`); the CDI producer that reads `wing.*` config lands with the MCP layer.
- Exchanges are serialised on one socket: the console answers on the port it was asked from, and one
  in-flight exchange keeps address correlation unambiguous.

### 4.2 Schema cache
- **Built.** Lazy per node, on first use: a `,s ?` request → wire type, range, unit, enum options, read-only flag. Cached in memory; `forget(node)` for when a node's shape changes (C19: a dynamics model decides which parameters exist).
- **The only source of ranges.** No tool holds a range, an enumerated list, a wire type or a text limit any more; a constant copied from the manual is a claim about every WING, the description is a fact about this one.
- A parameter the console did not list, on a node it did describe, is refused by name rather than left to time out — which covers both a typo and a model that dropped it (C19).
- Used for pre-send validation in `Desk`: an out-of-range value or a wrong wire type is refused with the console's own wording rather than silently clamped (C14) or ignored (C20).
- The desk beats the manual where they disagree, and they do: the manual gives a channel preamp as -3..45.5 dB, a Compact's local inputs describe -2.5..45.0 in 20 steps.
- A console that will not describe a node is not an error — nothing is validated and the work proceeds.
- Not yet: persistence to JSON, invalidation on firmware change, a `wing://schema` resource.

### 4.3 Subscription/keepalive
- `@Scheduled(every = "8s")` renewal of OSC subscription (`/*S~`) while any watch is active.
- If events stop arriving (C2 conflict): log, fall back to on-demand polling. No hard failure.

## 5. MCP Surface

### 5.1 Tools — Tier 1: escape hatch
| Tool | Args | Behavior |
|------|------|----------|
| `wing_get` | `address` | Single parameter read |
| `wing_set` | `address`, `value` | Validated write (type/range from schema cache); refuses read-only and `$savenow` |
| `wing_dump` | `node` | `,s *` subtree dump as JSON |

### 5.2 Tools — Tier 2: semantic
All validate against schema cache, support `dry_run` (returns OSC messages without sending), return applied values (read-back).

| Tool | Purpose |
|------|---------|
| `set_sends` / `read_sends` | **Built.** `/ch/N/send/1..16/{on,lvl,mode,pan}`; `read_sends` lists a bus by named channel, so a wedge mix can be checked before the band walks on |
| `set_patch` | **Built.** `/ch/N/in/conn/{grp,in}`, group written first (C7). Reports what the strip shows afterwards, since the labels follow the source |
| `set_filters` / `set_eq` / `set_compressor` | **Built.** Parameters exposed, opinions left to the caller. Model written first, then the node is asked what it offers, so a model without threshold is reported rather than written into a timeout |
| `set_preamp` | **Built.** Gain and 48V on `/io/in/<grp>/<n>/{g,vph}`, resolved via `/ch/N/in/conn`; verified per channel, distinguishing a step-snap from a lost write. Refuses gain outside -3..45.5 rather than letting the console clamp it |
| `read_channels` | **Built.** Reads the input list back — source, `$name`, `$col`, fader, mute — filtered to named channels, since every channel ships patched. Reads the name first so a skipped channel costs one round trip, not five |
| `label_channels` | **Built.** Names and colours a whole channel list in one call; writes to each channel's patched source, verifies against `/ch/N/$name`, retries lost datagrams, `dry_run` shows the plan. Touches nothing audible |
| `set_channel` | Name, color, icon → written to the **source** (`/io/in/<grp>/<n>/…`, resolved via `/ch/N/in/conn`) so the linked strip shows them (C12/C13); plus source patch (`grp` + `in`, ordered), trim, fader, mute, pan, main assign |
| `set_preamp` | SD16/local gain, phantom, mode via `/io/in/<grp>/<n>/...` |
| `set_bus_send` | `/ch/N/send/M/{on,lvl,mode,pre}` |
| `set_output` | `/io/out/<grp>/<n>/{grp,in}` output patching |
| `set_mute_groups` / `mute_group` / `read_mute_groups` | **Built.** Names and membership (via channel tags, C21), mute by number or name, and a read-back of who is in what and what is currently muted |
| `recall_scene` | Set `$actionidx`, then `$action GO`; also `next`/`prev`/`go_tag` variants |
| `discover_console` | `WING?` broadcast; returns ip/name/model/serial/fw |

Confirmation required for writes to `/main/*`, `/mtx/*` and `/io/altsw`: **MCP elicitation** asks the operator directly, with the `confirm` argument as the fallback for clients that cannot ask. A model can set a flag for itself; it cannot answer an elicitation on the operator's behalf.

Progress notifications on the tools that loop over channels, sent only when the client supplies a progress token.

### 5.3 Resources
| URI | Content |
|-----|---------|
| `wing://schema` | Cached parameter tree with types/ranges/enums |
| `wing://state/{node}` | Live dump of a node (ch/bus/mtx/io) |
| `wing://show` | Current show, scene list, active scene index |

### 5.4 Prompts
- `changeover` — guided flow: describe the input list → apply → read back to verify → remind to press SAVE on the console, or recall the scene that belongs to this act.

## 6. Tool design rules
- `@ToolArg` descriptions carry explicit value ranges, units, and examples (primary lever for LLM reliability).
- Every tool carries MCP annotations: a title, `readOnlyHint` for the read tools, and `destructiveHint=false` / `idempotentHint=true` for the writes. The defaults are the opposite and would overstate the risk — these tools set parameters, they do not delete anything, and repeating a call changes nothing further.
- Rules that hold for the whole console live in `quarkus.mcp.server.server-info.instructions`, sent to every client at `initialize`, rather than being repeated in each tool description.
- Few, capable tools over many micro-tools.
- Every tool description states hard limitations where relevant (e.g. "cannot create scenes on the console").
- Errors returned as structured, actionable messages (address, sent value, allowed range).

## 7. Configuration

```properties
# application.properties
wing.ip=192.168.1.10        # or "auto" → discovery broadcast
wing.osc.port=2223
wing.timeout=PT0.5S
```

Dev: console on home LAN with DHCP reservation. Venue: isolated console LAN (TP-Link TL-WR902AC), Mac Ethernet static w/o gateway, WiFi for internet. Config difference = `wing.ip` only.

## 8. Tech stack
- Java 21, Quarkus (current platform BOM at create time)
- Extensions: `quarkus-mcp-server-stdio` (Quarkiverse), `quarkus-mcp-server-http` (dev only, for the Dev UI), `quarkus-jackson`, `quarkus-scheduler`
- No REST, no langchain4j, no OSC library
- stdio rule: no writes to stdout outside MCP framing (Quarkus logging → stderr)

## 9. Testing
- Unit: OSC codec (encode/decode round-trips, padding, blob parsing)
- Integration: `FakeWing` — a real UDP responder on loopback (test scope) that records requests and
  replies from a script; can drop datagrams, delay replies, push unsolicited events and emit garbage,
  which is how the retry, timeout, correlation and resilience paths are covered
- End-to-end: `McpStdioIT` — `McpAssured` stdio client launching the packaged jar against `FakeWing` on loopback, under failsafe on `verify`. Covers schema generation, CDI wiring and configuration, which no unit test does
- Manual: MCP Inspector (`npx @modelcontextprotocol/inspector ./mvnw quarkus:run`); live console smoke tests on a safe channel (e.g. ch 40)

## 10. Roadmap
- **v1**: OSC/UDP, tiers 1+2, schema cache, scene recall
- **v1.1**: watch/subscribe resources (fader/mute state push), schema cache from the `?` crawl
- **v2**: `NativeWingClient` — TCP :2222, channel framing (escape `0xdf`), token dictionary built from definition-request crawl; enables metering and reliable transport, coexists with 24-client limit
- **v2.x**: HTTP transport in production too (it is already present for dev), for an always-on server

## 11. Open questions
- `/$ctl/$globals/$savenow` ("Save console data now") commits the console's working state to flash, so it survives a power cycle — but it creates no scene and no show; `/$ctl/lib/$scenes` is read-only. Worth deciding whether to expose it as an explicit `persist_to_console` tool, given the manual's flash-wear warning against looping it.
- A *read* of a non-existent address gets no reply at all (verified: `/ch/40/nonsense` times out) rather than `NODE NOT FOUND`. So the `/*` error path is reachable for writes and node commands but not for bad reads — worth confirming what does trigger it before relying on it for validation.
- `/ch/1/clink` returned to 1 on its own after the channel's own `name`/`col`/`icon` were reset to defaults. Pin down what re-links a channel before `set_channel` relies on the link staying put.
- Colour names 1-18 were recovered by painting the palette across the strips and photographing the desk (see README); the console itself only reports `int [1..18]`. If Behringer ever reorders the palette, that table is the thing to re-check.
