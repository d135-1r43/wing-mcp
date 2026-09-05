/**
 * The shared vocabulary for talking to the desk:
 * {@link net.herhoffer.wing.mcp.console.Desk} for reads and verified writes,
 * {@link net.herhoffer.wing.mcp.console.Change} and
 * {@link net.herhoffer.wing.mcp.console.Outcome} for what was asked and what
 * landed, plus the console facts every capability needs — which input a channel
 * is fed from, and what its colours are called.
 * <p>
 * The capability packages depend on this one and never on each other.
 */
package net.herhoffer.wing.mcp.console;
