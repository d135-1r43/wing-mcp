/**
 * What the console says about itself.
 * <p>
 * The desk can describe every parameter it has — its wire type, its range, its
 * enumerated values — and does so more accurately than the manual: the manual
 * gives a channel preamp as -3..45.5 dB, while a WING Compact's own description
 * of its local inputs says -2.5..45.0 in twenty steps. This package reads that
 * description and caches it, so validation comes from the hardware in front of
 * us rather than from constants typed out of a PDF.
 * <p>
 * It sits between the transport and the MCP tools: it uses {@code WingClient}
 * and knows nothing about tools. It describes parameters; it does not hold
 * their values. The console owns those.
 */
package net.herhoffer.wing.schema;
