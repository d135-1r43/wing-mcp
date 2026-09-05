# wing-mcp

MCP server exposing the Behringer WING Compact console over OSC/UDP. See `spec.md` for the full design.

## Conventions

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
