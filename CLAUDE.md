# wing-mcp

MCP server exposing the Behringer WING Compact console over OSC/UDP. See `spec.md` for the full design.

## Conventions

### Layering — keep the concerns apart

Dependencies point one way only. Never mix these layers:

```
net.herhoffer.wing.mcp        tools, resources, prompts — MCP surface only
  ├── channel, preamp,        one capability each; siblings never depend on each other
  │   processing, send,
  │   patch, raw
  └── console                 Desk, Change, Outcome, InputSource, WingColour — shared
        ↓
net.herhoffer.wing.schema     what the console says its parameters are — types, ranges, options
        ↓
net.herhoffer.wing.transport  WingClient, sockets, retries, subscription keepalive
        ↓
net.herhoffer.wing.osc        wire format: OscMessage, OscCodec, OscType — plain Java
```

Rules:

- **`osc` is pure.** No Quarkus, no CDI, no Jackson, no `java.net`. Encoding bytes and moving bytes
  are separate concerns. Everything in it is testable with `new`, no container start-up.
- **The MCP layer never speaks OSC.** Tools express intent against the `WingClient` interface; only
  the transport encodes and decodes. Swapping `OscWingClient` for `NativeWingClient` (v2, TCP :2222)
  must not touch a single tool class.
- **No console semantics in `osc`.** The codec does not know what `/ch/1/fdr` means.

A capability package holds its tool class and the records that tool takes, and depends only on
`console`. When a second capability needs something, it moves down into `console` rather than sideways.

`ArchitectureTest` enforces all of this with ArchUnit, so a violation fails the build rather than a
review. When you add a layer, add its rule.

Test the transport against `FakeWing` (a real UDP responder on loopback, test scope), not a mocked
`WingClient`: the transport's job *is* datagrams — drops, timeouts, stale and unsolicited packets —
and mocking its own methods would test nothing. Mock `WingClient` when testing the layers above it.

Test the MCP surface end to end with `McpStdioIT`, which is the extension's own `McpAssured` stdio
client driving the packaged jar against a `FakeWing` on loopback. It runs under failsafe on `verify`
and needs no hardware; a hand-rolled JSON-RPC shell script is not a substitute, and neither is a unit
test of a tool class — only the integration test covers schema generation, CDI wiring and config.

Prefer plain JUnit over `@QuarkusTest` wherever the code under test is framework-free — it is faster,
and needing a container is a sign the layering slipped.

### Whitespace — no blank line after an opening brace

The first member follows `{` directly, in classes, records, enums and methods alike:

```java
public final class OscCodec
{
	private static final int ALIGNMENT = 4;
```

The Eclipse profile already says so (`blank_lines_before_first_class_body_declaration=0`,
`number_of_blank_lines_at_beginning_of_method_body=0`), but `number_of_empty_lines_to_preserve=1`
means `formatter:format` *preserves* a blank line you wrote there rather than deleting it — the build
will not catch this one for you. Don't write it in the first place.

### Commit messages — always gitmoji

Every commit message starts with a [gitmoji](https://gitmoji.dev) emoji, followed by a short imperative subject:

```
✨ Add set_channel tool
🐛 Fix OSC padding for odd-length addresses
♻️ Extract OSC codec into its own class
📝 Document the scene-recall limitation
✅ Add codec round-trip tests
🔧 Bump OSC timeout to 500ms
```

Common ones: ✨ feature · 🐛 bugfix · ♻️ refactor · 📝 docs · ✅ tests · 🔧 config · ⚡️ performance · 🔥 remove code · 🚚 move/rename · ⬆️ upgrade deps · 🎉 initial commit.

Use the emoji character itself, not the `:shortcode:` form.

### Code formatting — enforced by the build

`formatter-maven-plugin` runs `validate` in the `validate` phase, so an unformatted file fails
`./mvnw package` (and CI). The Eclipse profile lives in `formatter/java.xml`, copied from the
sn0rt project so both repos share one style.

Reformat before committing:

```
./mvnw formatter:format
```

## Working with the console

### The desk is the source of truth, not the manual and not your assumptions

Every assumption about the WING that was not checked against hardware turned out wrong. Reads do not
return a bare value; errors come back on a different address; an int on the wire is not the value;
a name written to a channel is invisible; every channel is patched out of the box; gain is stepped,
not continuous. All of it is in `spec.md` as C9-C18 — read those before designing anything new.

So: **probe the desk first, read the manual second, write code third.** The cost of a probe is
seconds; the cost of building on a wrong assumption is a layer.

### Getting answers out of the console and the manual

```
pdftotext -layout doc/WING_Remote-Protocols-3.1-03.pdf /tmp/wing.txt
```

The parameter tables (search for `^/ch/1/` or `^/io/in/LCL/1/`) list every address with its type and
range, and are the authoritative source for what exists.

The console also describes itself — send a node address with a `,s ?` argument and it answers with
each parameter's type, range and enum values:

```
/io/in/LCL/1 ,s ?   ->   g  lin [-2.5 .. 45.0 dB], 20 steps
                         vph  int [0 .. 1]
```

That is per-desk truth, better than the manual where they disagree. It is also the basis for the
schema cache when that gets built.

### Validate against the desk, not against the manual

`SchemaCache` reads the console's own `?` descriptions and `Desk` checks every write against them, so
an out-of-range value or the wrong wire type is refused with the desk's wording rather than silently
clamped or ignored. It found a real one: the manual gives a channel preamp as -3..45.5 dB, and this
Compact's local inputs describe themselves as -2.5..45.0.

**No hardcoded ranges.** Not a range, not an enumerated list, not a wire type, not a text limit — if
the console describes it, the console owns it. A constant copied from the manual is a claim about
every WING ever built; the description is a fact about the one in front of us, and where they
disagree the manual has been wrong.

What stays in the code is what the console does not describe: how many channels and buses exist
(structure, not a parameter), retry counts and tolerances (behaviour), and the guarded-address list
(our safety policy, not the desk's).

Tools plan every write first, check the whole batch with `Desk.check`, and only then send, so a bad
line late in a list cannot leave the desk half-changed. When the console will not describe something,
nothing is checked; validation is a courtesy, and a courtesy that fails must not stop the work.

### Ask the node what it has before writing to it

A node's parameter set is not fixed. `/ch/N/dyn` offers threshold, ratio, attack and release under a
`COMP` model and none of them under `LA`, and the console does not report an error for a parameter
that no longer exists — it just never answers. So a timeout is not always a network problem.

The `?` description also gives the **wire type**: `int` means send an OSC int, `lin`/`log` mean send a
float, `list` means send a string. Sending the wrong type is silently ignored, which looks exactly
like a lost write.

### Some things are not where the parameter tree suggests

Mute group membership is not under `/mgrp` and is not a channel parameter — it is written in the
channel's `tags` string as `#M1` (C21). The parameter tree said membership was unreachable and that
was wrong; what found it was assigning a channel on the surface and reading back what changed.

When something looks unreachable, do that before concluding it is: change it by hand on the desk, then
diff. It costs one message and it has been right where the tree was not.

### Confirm on what the surface shows

Read back the `$`-prefixed mirrors — `/ch/N/$name`, `$col`, `$icon` — never the writable field. They
are what the strip actually renders. A write to `/ch/N/name` succeeds and stays invisible while the
channel is linked to its source, which is the normal case.

### Every write needs a read-back

Roughly 10-25% of writes are lost on a quiet LAN. Read back, resend, and say when a datagram went
missing. When the read-back disagrees with what was asked for, distinguish the three cases:

- **changed, but not to the requested value** — the console snapped it to a step or clamped it to a
  range. Report what it settled on; do not call it a failure.
- **unchanged after several attempts** — a genuinely lost or refused write.
- **already the requested value** — success, not a failure. Compare against what was *asked for*, not
  against the value before the write.

### Ask the operator, do not trust a flag

A guard a caller can satisfy by setting `confirm=true` guards nothing against the caller. Writes that
can silence or blast a room use MCP elicitation, which reaches the person at the desk; the flag stays
only as the fallback for clients that cannot ask.

### Nothing that makes sound, unless asked

Labels, colours and icons are free to write. Gain changes level; 48V can destroy a ribbon mic; main
and matrix faders can silence or blast a room. Tools touch those only for channels named explicitly,
and `wing_set` refuses `$savenow` and guards `/main/*`, `/mtx/*` and `/io/altsw` behind a confirmation.

## Editing this repo

- **Anchor scripted edits on code, not on comments.** `formatter:format` reflows javadoc and line
  comments, so a `sed`/python replacement anchored on comment text matches nothing after the first
  format and fails silently. Assert that your replacement applied.
- **Test doubles must preserve `WingValue` types.** Flattening an int to text in the fake client
  produced two bogus failures that looked like tool bugs. The console reports an int as an int.
- **Talk in capabilities, not layers.** When reporting progress, say what the user can now do with
  the desk. Package names and OSC addresses are implementation detail and were explicitly unwelcome.

## Notes

- `doc/*.pdf` (the WING Remote Protocols reference) is git-ignored — keep it local, never commit it.
- The console at `wing.ip` is a real desk on a real LAN. Anything written to it is heard or seen by
  whoever is standing at it; put it back the way you found it unless asked to leave a change.
