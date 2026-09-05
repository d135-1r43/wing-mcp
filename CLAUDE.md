# wing-mcp

MCP server exposing the Behringer WING Compact console over OSC/UDP. See `spec.md` for the full design.

## Conventions

### Layering — keep the concerns apart

Dependencies point one way only. Never mix these layers:

```
net.herhoffer.wing.mcp        tools, resources, prompts — MCP surface only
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

`ArchitectureTest` enforces all of this with ArchUnit, so a violation fails the build rather than a
review. When you add a layer, add its rule.

Test the transport against `FakeWing` (a real UDP responder on loopback, test scope), not a mocked
`WingClient`: the transport's job *is* datagrams — drops, timeouts, stale and unsolicited packets —
and mocking its own methods would test nothing. Mock `WingClient` when testing the layers above it.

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

## Notes

- `doc/*.pdf` (the WING Remote Protocols reference) is git-ignored — keep it local, never commit it.
