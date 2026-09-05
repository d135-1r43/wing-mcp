/**
 * The MCP surface: the tools, resources and prompts an LLM client sees.
 * <p>
 * Everything here expresses intent against
 * {@link net.herhoffer.wing.transport.WingClient} and speaks only addresses and
 * {@link net.herhoffer.wing.transport.WingValue}s. No OSC types cross this
 * boundary, so the v2 native transport can replace the OSC one without touching
 * a tool.
 * <p>
 * Tool descriptions are the primary lever on how reliably a model uses this
 * server, so they carry explicit units, ranges, examples and — where it matters
 * — the console's hard limitations.
 */
package net.herhoffer.wing.mcp;
