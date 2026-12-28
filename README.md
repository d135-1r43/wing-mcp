# wing-mcp

Turn a band's rider into a preset on your Behringer WING Compact.

wing-mcp is an [MCP](https://modelcontextprotocol.io) server. It connects an AI harness such as Claude
Code or Claude Desktop to the console over your network. You give the harness a rider, an input list or
a plain description. It patches, labels and colours the channels, sets preamps, filters and monitor
sends, and reads the result back. You check it and store it on the desk.

**This is a tool for preparing a show, not for mixing one.** Use it in the warehouse, at rehearsal or
before soundcheck, with the PA muted or off. Once the band is playing, mix on the console.

## From rider to preset

1. **Connect.** Put your computer and the console on the same network. The server configures a real
   desk, so the desk has to be switched on, even to preview a plan.
2. **Hand over the rider.** The harness reads the document; wing-mcp gives it the tools to set the desk.

   > Here is the rider for Friday: rider.pdf. Our stage box is on AES50 A. Set up the input list, drums
   > in red, vocals in blue. 48V only where the rider lists a condenser or an active DI. Show me the
   > plan before you write anything.

3. **Check the plan.** The setup tools have a dry run that lists what would be written and sends no
   changes. Correct anything the rider got wrong, then let it go ahead.
4. **Read it back.** Ask for the input list and each wedge, and compare them with the rider.
5. **Store it on the console.** Save a scene, or press SAVE. wing-mcp cannot do this for you: until
   you store it, the setup is only in the desk's working state.

You can also skip the rider and describe what you want:

> channels 1-8 are Kick, Snare, HiHat, Tom 1, Tom 2, OH L, OH R, Bass; drums in red, bass in yellow
>
> channels 1-8 come from stage box A
>
> high-pass everything except kick and bass
>
> give the drummer his kit and the bass in wedge 3, pre-fader
>
> mute group 1 is the band, channels 1 to 8
>
> read me the input list

## Quick start

You need a Behringer WING Compact with a static IP address or a DHCP reservation, and an MCP client
such as Claude Desktop or Claude Code. wing-mcp has been tested on a WING Compact only. Other WING
models are untested.

All downloads are on the [latest release](https://github.com/d135-1r43/wing-mcp/releases/latest).

### Claude Desktop

For Windows and for Macs with Apple silicon (macOS 13 or newer). On an Intel Mac, use the
[jar](#with-java).

1. Download the `.mcpb` file.
2. In Claude Desktop, open **Settings → Extensions → Advanced settings → Install Extension** and
   choose the file.
3. Enter your console's IP address.

### Claude Code

Download the archive for your system and unpack it. Then, with the path to the `wing-mcp` file inside
and your console's address:

```
claude mcp add wing -- /absolute/path/to/wing-mcp -Dwing.ip=192.168.1.10
```

There are builds for macOS (Apple silicon), Windows (x64) and Linux (x64 and arm64). None of them
needs Java.

The files are not signed with a paid certificate, so your system may refuse to open them at first. On
macOS, `xattr -d com.apple.quarantine /absolute/path/to/wing-mcp` clears that for this one file.
`SHA256SUMS` on the release lets you check what you downloaded.

### With Java

The `.jar` file runs on any system with Java 21 or newer, including Intel Macs:

```
claude mcp add wing -- java -Dwing.ip=192.168.1.10 -jar /absolute/path/to/wing-mcp-1.0.0.jar
```

To use it in Claude Desktop, add it to `claude_desktop_config.json`, next to any `mcpServers` already
there, then quit Claude Desktop completely and open it again:

```json
{
  "mcpServers": {
    "wing": {
      "command": "/absolute/path/to/java",
      "args": ["-Dwing.ip=192.168.1.10", "-jar", "/absolute/path/to/wing-mcp-1.0.0.jar"]
    }
  }
}
```

- **Use absolute paths for both `java` and the jar.** Desktop apps do not get your shell's `PATH`, so
  plain `java` and version-manager shims (jenv, sdkman, asdf) fail. On macOS,
  `/usr/libexec/java_home -v 21` prints the JDK directory; append `/bin/java`.
- **Keep `-Dwing.ip` before `-jar`.** Anything after the jar goes to the application, not the JVM.

### Check the connection

Ask *"read me the input list"*. This changes nothing on the desk. If the server does not appear in
Claude Desktop on macOS, look at `mcp.log` and `mcp-server-wing.log` in `~/Library/Logs/Claude/`.

## What it can set

| Tool | What it does |
|------|--------------|
| `set_patch` | Patches channels to local sockets, AES50 stage boxes, StageConnect and other inputs, or unpatches them |
| `label_channels` | Names and colours a whole channel list, with optional icons |
| `set_preamp` | Gain and 48V per channel |
| `set_filters` | Low cut and high cut |
| `set_eq` | Six-band parametric EQ; bands you do not mention are left alone |
| `set_compressor` | Compressor model, threshold, ratio, attack, release and makeup gain |
| `set_sends` | What each channel sends to a bus: level, on/off, PRE/POST and pan |
| `set_mute_groups` | Names the eight mute groups and sets their members |
| `mute_group` | Mutes or unmutes a group, by number or name |
| `read_channels` | Reads back the input list: patch, name, colour, fader, gain, 48V and mute |
| `read_sends` | Reads back what is in a wedge or effects bus |
| `read_mute_groups` | Reads back the groups, their members and which are muted |
| `wing_get`, `wing_set` | Read or write any single console parameter that has no tool of its own |

`mute_group` and `wing_set` have no dry run.

The EQ and compressor tools have no built-in presets. The values come from you or from the model, so
treat them as starting points for soundcheck.

### What it cannot do

- **Save or recall scenes.** The console's remote protocol does not allow creating them, and recall is
  not built yet.
- **Assign DCAs.** No way to do this remotely has been found.
- **Meter or listen.** It cannot hear the room and cannot set gain by ear.

## Safety

This writes to a real console. Rider text and model output can both be wrong, so check the plan.

- **Changes take effect immediately.** Gain, sends, patching and mutes are audible if the PA is on.
- **48V can damage ribbon microphones and some unbalanced sources.** `set_preamp` leaves phantom power
  alone on any channel where it is not explicitly set.
- **Main outputs, matrices and the alternative-source switch need confirmation.** The server asks you
  directly if your client supports it. Otherwise the model has to pass `confirm=true`, which is a
  weaker guard: it can do that without you.
- **Writes are read back.** The console is reached over UDP, which loses messages. The setup tools
  resend what did not arrive and report what the desk ended up with. `wing_set` reads back but does not
  resend.
- **Values are checked against your desk.** The setup tools refuse a value outside the range the console
  reports for it. Patching, preamps, filters, EQ and sends check the whole list before sending anything;
  labels and compressors are checked channel by channel, so an error can leave earlier channels changed.
  `wing_set` does not check, so the console may clamp a value; its report shows where it landed.

## How the console behaves

A few things explain most surprises:

- **Labels belong to the input, not the channel.** Repatching a channel changes the name, colour and
  icon on its strip. Patch first, then label.
- **Gain moves in steps.** A WING Compact's local preamps go from -2.5 to 45 dB in 2.5 dB steps. Ask for
  18.5 dB and you get 17.5; the report says so.
- **Frequencies snap too.** Ask for 400 Hz and the console reports 399.1. It writes 3000 Hz as `2k99`.
- **The compressor model decides which controls exist.** `COMP` has threshold, ratio, attack and
  release; `LA` has none of them. The report lists what could not be set.
- **Mute group membership is stored in channel tags**, as `#M1`, `#M2` and so on. Other tags on the
  channel are kept.
- **Icon `0` removes the icon**, which makes the name larger on the strip.

<details>
<summary>Colour names</summary>

Use a name or a number.

| | | | |
|---|---|---|---|
| 1 blue | 2 azure | 3 purple | 4 cyan |
| 5 green | 6 lime | 7 yellow | 8 orange |
| 9 red | 10 salmon | 11 pink | 12 magenta |
| 13 gold | 14 sky | 15 tangerine | 16 mint |
| 17 rose | 18 white | | |

These also work: violet or lavender (3), turquoise (4), yellow-green (6), coral (10), bright blue (2),
dark yellow (13), light blue (14), dark orange (15), light green (16), pale pink (17).

</details>

## Configuration

Set these as `-D` options, before `-jar` if you use the jar:

| Property | Default | Meaning |
|----------|---------|---------|
| `wing.ip` | none | Your console's IP address. The server does not start without it |
| `wing.osc.port` | `2223` | Fixed by the console's protocol |
| `wing.timeout` | `PT0.5S` | How long to wait for each attempt |
| `wing.attempts` | `2` | Attempts per request |

## Development

You need Java 21 or newer. No console is needed to build or test.

```
git clone https://github.com/d135-1r43/wing-mcp.git && cd wing-mcp
./mvnw verify              # everything CI runs; no console needed
./mvnw formatter:format    # fix formatting, which the build checks
./mvnw quarkus:dev         # Dev UI at http://localhost:8080/q/dev-ui
```

`verify` runs the unit tests, the architecture rules and an end-to-end test that drives the packaged
server against a fake console on loopback. Dev mode uses HTTP so the Dev UI can call the tools; the
packaged server uses stdio only and opens no HTTP port.

`verify` leaves the server in `target/quarkus-app/quarkus-run.jar`. To call it by hand:

```
npx @modelcontextprotocol/inspector java -Dwing.ip=192.168.1.10 -jar target/quarkus-app/quarkus-run.jar
```

A `v*` tag builds every download and leaves a draft release.

[`spec.md`](spec.md) has the design and everything learned about the console's protocol.
[`CLAUDE.md`](CLAUDE.md) has the conventions for contributors, human or not. Issues and pull requests
are welcome, and so are reports from other WING models.

## License

[MIT](LICENSE). The project page bundles the Familjen Grotesk typeface under the
[SIL Open Font License](docs/fonts/OFL.txt).

This is an independent project. It is not affiliated with or endorsed by Behringer or Music Tribe.
Behringer and WING are trademarks of their respective owners.
