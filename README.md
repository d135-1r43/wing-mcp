# wing-mcp

An MCP server that exposes a Behringer WING Compact to LLM clients over OSC/UDP, so a console can be
set up by asking for it. See [`spec.md`](spec.md) for the design and [`CLAUDE.md`](CLAUDE.md) for the
conventions this repo follows.

Status: labelling, patching, preamps, filters, EQ, compression, monitor sends and reading it all back
work against real hardware, on top of the protocol layer, the transport and the tier-1 escape-hatch
tools. Scene recall and the schema cache are not built yet.

This server configures the live console. Saving and recalling setups is the desk's job — scenes and
SAVE — not this server's.

## Build

```
./mvnw package
```

Runs the formatter check, the unit tests, the architecture rules and the fake-console integration
tests. No hardware needed.

## Configure

`src/main/resources/application.properties`:

```properties
wing.ip=192.168.178.84   # the console; a DHCP reservation or static IP is strongly preferred
wing.osc.port=2223       # fixed by the protocol
wing.timeout=PT0.5S      # per attempt, ISO-8601
wing.attempts=2          # one retry, because UDP drops
```

Only `wing.ip` differs between the home LAN and a venue's isolated console network. Override without
editing the file:

```
java -Dwing.ip=192.168.1.10 -jar target/quarkus-app/quarkus-run.jar
```

## Use it from Claude Desktop

Build the jar first — Desktop runs the packaged application, not the sources:

```
./mvnw package
```

Then add the server to `claude_desktop_config.json`. On macOS that is
`~/Library/Application Support/Claude/claude_desktop_config.json`; on Windows,
`%APPDATA%\Claude\claude_desktop_config.json`. Create the file if it is not there, and merge with
whatever `mcpServers` it already has rather than replacing them:

```json
{
  "mcpServers": {
    "wing": {
      "command": "/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java",
      "args": [
        "-Dwing.ip=192.168.178.84",
        "-jar",
        "/Users/markus/git/wing-mcp/target/quarkus-app/quarkus-run.jar"
      ]
    }
  }
}
```

Then quit Claude Desktop completely and reopen it — it only reads this file at startup, and closing
the window is not enough.

Three things that catch people out:

- **Use an absolute path to `java`.** A desktop app is not launched from your shell, so it does not
  have your `PATH`: `"command": "java"` fails, and so does anything behind a version-manager shim
  (jenv, sdkman, asdf). `/usr/libexec/java_home -v 25` prints the right JDK home on macOS; append
  `/bin/java`.
- **Both paths must be absolute**, the jar included. There is no working directory to be relative to.
- **`-Dwing.ip` goes before `-jar`.** Anything after the jar is an argument to the application, not to
  the JVM. Setting it here means you can point at a different console without rebuilding.

Check it worked by asking Claude to *"read me the input list"*. If the server does not appear, the
logs are in `~/Library/Logs/Claude/` (`mcp.log` and `mcp-server-wing.log`); a failure to start shows
up there rather than in the app.

Claude Desktop supports both the confirmation prompts and the progress reporting this server sends,
so a write to a main output will ask you before it happens.

## Use it from Claude Code

```
claude mcp add wing -- /Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java \
  -Dwing.ip=192.168.178.84 -jar /Users/markus/git/wing-mcp/target/quarkus-app/quarkus-run.jar
```

Then ask for what you want:

> channels 1-8 are Kick, Snare, HiHat, Tom 1, Tom 2, OH L, OH R, Bass — drums in red, bass in yellow
> read me the input list
> what's patched to channel 12?
> is anything muted?
> gain 22 on the hats and overheads, 48V on those three
> high-pass everything except kick and bass
> give the lead vocal a starting EQ and a gentle compressor
> give the drummer his kit and the bass in wedge 3, pre-fader
> what's in wedge 3?
> channels 1-8 come from stage box A
> mute group 1 is the band, channels 1 to 8
> mute the band

## Starting points, not mixes

`set_filters`, `set_eq` and `set_compressor` hold no opinions about what a kick or a vocal wants —
they expose the console's parameters and report what landed. The judgement comes from whoever calls
them. A stored "vocal preset" here would be a worse, frozen copy of what the console's own library
already does.

Two things the console does that the reports reflect:

- **Frequencies snap to a log grid** and are reported in WING notation: ask for 400 Hz and it says
  399.1; ask for 3000 and it says `2k99`. Same setting, different spelling.
- **A dynamics model decides which parameters exist.** `COMP` has threshold, ratio, attack and
  release; `LA`, being an optical compressor, has none of them and the console stops answering for
  them entirely. `set_compressor` sets the model first, asks what it now offers, and reports what it
  could not set instead of hanging on a parameter that no longer exists.

## Mute groups live in the tag field

A channel has no mute-group parameter and `/mgrp/N` holds only a name and a mute state. Membership is
written in the channel's **tags**: `#M1`, or `#M2,#M3` for several. Nothing in the manual says so — it
describes tags as being "for grouping and filtering" — and it was found by assigning a channel on the
console and reading back what changed.

That field is shared with any other tags an operator writes, so `set_mute_groups` edits only the
`#Mn` entries and leaves the rest alone.

DCA membership is a different matter: no channel carries a DCA tag and the DCA node has no member
list, so assigning DCAs looks like a surface-only job.

## Icons

Icon `0` removes the icon from the strip, and the name is then rendered larger — worth doing on a busy
desk where the names matter more than the pictures. Any other index draws that icon; `1` is the XLR
plug most channels ship with.

## Patching moves the labels with it

A channel's name, colour and icon come from the input it is patched to, so patching to a fresh socket
shows that socket's labels rather than the ones that were there before — on a real desk, often
something a previous show left behind. Label after patching, not before. `set_patch` reports what the
strip shows once it has moved.

## The console validates itself

Every write is checked against the console's own description of the parameter before it is sent — the
desk can be asked what it accepts, and it is more accurate than the manual:

```
/io/in/LCL/1/g: g runs -2.50 to 45 dB on this console, so -3 would be silently clamped
/ch/2/dyn/mdl: mdl accepts GATE, DUCK, E88, ... — not "WOBBLE"
```

The manual gives that preamp as -3..45.5 dB. This Compact's local inputs say -2.5..45.0. Without the
check, -3 dB is accepted, clamped in silence, and nobody finds out.

There are no hardcoded ranges left. Every range, enumerated list, wire type and text limit comes from
the desk that is plugged in:

```
/ch/2/flt/lcf: lcf runs 20 to 2000 Hz on this console, so 5000 would be silently clamped
/ch/1/send/3/mode: mode accepts PRE, POST, GRP — not "SIDEWAYS"
/ch/12/eq/2eq does not exist. /ch/12/eq has: on, mdl, mix, lg, lf, lq, leq, 1g, 1f, 1q, ...
```

That last one matters more than it looks: only the low and high bands have a shelf parameter, and a
dynamics model decides which parameters exist at all. Asking for something that is not there used to
be a timeout; now it is a sentence naming what is.

## Preamp gain

Gain is stepped and clamped by the console, and each input type differs. A WING Compact's local
preamps move in **2.5 dB steps from -2.5 to 45.0 dB**: ask for 18.5 and the desk settles on 17.5.
`set_preamp` reports what actually landed rather than what was requested.

48V can damage ribbon microphones and some unbalanced sources. `set_preamp` only switches phantom on
for channels explicitly asked for, and leaves it alone when the setting is omitted.

## Colours

The console describes `col` only as `int [1..18]` and the manual prints the palette as a picture, so
these names come from photographing a desk with 1-18 painted across its strips. Either a name or an
index works.

| | | | |
|---|---|---|---|
| 1 blue | 2 azure | 3 purple | 4 cyan |
| 5 green | 6 lime | 7 yellow | 8 orange |
| 9 red | 10 salmon | 11 pink | 12 magenta |
| 13 gold | 14 sky | 15 tangerine | 16 mint |
| 17 rose | 18 white | | |

Synonyms that also work: violet/lavender (3), turquoise (4), yellow-green (6), coral (10),
bright blue (2), dark yellow (13), light blue (14), dark orange (15), light green (16),
pale pink (17).

## What a client is told

At `initialize` the server sends a title, a description and **instructions** — the rules that hold for
the whole desk, rather than being repeated in every tool description: reading is safe, writing is
heard by an audience, labels come from the patched source, 48V damages ribbon mics, and nothing
persists without pressing SAVE on the console.

Every tool also carries MCP annotations, so a client knows what it is calling before it calls it:
`read_channels`, `read_sends` and `wing_get` are marked read-only; every write is marked
non-destructive and idempotent, because they all set a parameter to a stated value — nothing is
deleted, and calling one twice changes nothing further.

## Asking the operator, and saying how far along it is

Writes to main outputs and matrices are confirmed by **asking the person at the desk**, through MCP
elicitation, rather than by trusting a flag:

```
server asks:      Write /main/1/fdr? This is a main output or matrix — it can silence or blast the room.
operator declines: The operator did not confirm the write to /main/1/fdr, so nothing was sent.
```

A model can always set `confirm=true` for itself; it cannot answer this. Clients that cannot ask fall
back to the `confirm` argument, which is what the guard was before.

Long jobs report **progress** when the client asks for it by sending a progress token — reading forty
channels is a few seconds of round trips, and going quiet for that long tells nobody anything:

```
progress: channel 1 of 12 (1/12)
progress: channel 2 of 12 (2/12)
```

## Tools

| Tool | What it does |
|------|--------------|
| `wing_get` | Reads one parameter. Returns the console's display text, the typed value, and the raw 0-1 position for numbers. Always safe. |
| `wing_set` | Writes one parameter as text (the console converts), then reads it back to confirm. Refuses `$savenow`; needs `confirm=true` for `/main/*`, `/mtx/*` and `/io/altsw`. |
| `set_preamp` | Sets preamp gain and 48V for a list of channels, on the input each is patched to. Verified per channel; reports the step the console settled on. Does not touch faders, mutes or patching. |
| `set_filters` | Low cut and high cut for a list of channels — "high-pass everything except kick and bass at 80". |
| `set_eq` | The six-band parametric EQ: gain, frequency, Q and shelf/peak per band. Bands not listed are left alone. |
| `set_compressor` | Threshold, ratio, attack, release, makeup and model. Asks the console which parameters the loaded model has, and says which it does not. |
| `set_sends` | Sets what each channel sends to a bus — a monitor wedge or an effect. Level, on, PRE/POST, pan. |
| `read_sends` | Reads a bus back: which named channels are in it, at what level and mode. Read-only. |
| `set_patch` | Patches channels to inputs — local sockets, AES50 stage boxes, StageConnect, or OFF. Writes the group before the socket. |
| `set_mute_groups` | Names the eight mute groups and chooses who is in them. Membership lives in each channel's tag field, so other tags on a channel are preserved. |
| `mute_group` | Mutes or unmutes a group by number or by name — "mute the band". |
| `read_mute_groups` | Which groups exist, who is in them, and which are muted. Read-only. |
| `read_channels` | Reads the input list back: what is patched, what each strip shows, colour, fader, gain, 48V, mute. Lists the named channels by default, since a WING patches every channel out of the box. Read-only. |
| `label_channels` | Names and colours a whole channel list in one call, colours by name. Writes to each channel's patched *source* — what the strip actually shows — verifies against the console's own `$name`, and resends anything a lost datagram ate. `dryRun` shows the plan without touching the desk. |

These are the escape hatch, not the ergonomic surface — semantic tools (`set_channel`,
`recall_scene`, preamp gain and phantom) come next.

Neither tool can save a scene or a show: the remote protocol only recalls them. To keep a change,
press SAVE on the console.

## Testing

```
./mvnw verify
```

Unit tests, the architecture rules, the fake-console transport tests, and one end-to-end integration
test — `McpStdioIT` — that launches the packaged application as a subprocess, speaks real JSON-RPC to
its stdin, and points it at a UDP responder on loopback instead of a desk. That last one is the only
test that exercises what an MCP client actually gets: schema generation, CDI wiring, configuration,
the codec and the retry loop, all of it real. No hardware needed.

It uses `McpAssured` from `quarkus-mcp-server-test`, which is the extension's own testing API:

```java
McpStdioTestClient client = McpAssured.newStdioClient()
    .setCommand("java", "-Dwing.ip=127.0.0.1", "-Dwing.osc.port=" + fake.getPort(),
        "-jar", "target/quarkus-app/quarkus-run.jar")
    .build().connect();

client.when()
    .toolsCall("wing_get", Map.of("address", "/ch/1/name"),
        response -> assertEquals("/ch/1/name = Kick", response.firstContent().asText().text()))
    .thenAssertResults();
```

### Dev UI

```
./mvnw quarkus:dev
```

Then http://localhost:8080/q/dev-ui — the **MCP Server - HTTP** card lists every tool with its
description and argument count, and lets you invoke one from the browser.

The Dev UI cannot see a stdio server, so dev mode runs the HTTP transport instead: stdio is switched
off there (it would fight the dev console for stdin) and CORS is enabled (the card calls `/mcp` from
the browser). The packaged application is the other way round — stdio only, HTTP off, no port bound —
so how a desktop client runs it does not change.

## Poke at it by hand

```
npx @modelcontextprotocol/inspector java -jar target/quarkus-app/quarkus-run.jar
```

Or drive it with raw JSON-RPC on stdin:

```
printf '%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"cli","version":"1"}}}' \
  '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"wing_get","arguments":{"address":"/ch/40/name"}}}' \
  | java -jar target/quarkus-app/quarkus-run.jar
```

Channel 40 is the safe channel for smoke tests: nothing is patched to it.
