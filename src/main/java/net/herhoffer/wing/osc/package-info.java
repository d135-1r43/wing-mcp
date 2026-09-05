/**
 * Open Sound Control wire format: message value objects and the codec that
 * turns them into (and back out of) UDP payload bytes.
 * <p>
 * This package is deliberately <em>pure</em>: plain Java, no CDI, no Quarkus,
 * no MCP, no networking. It knows the OSC 1.0 encoding and nothing about the
 * WING console, the transport that carries the bytes, or the tools that ask for
 * them. Everything here is constructible and testable with {@code new}.
 * <p>
 * Dependencies point inward — the transport layer uses this package, never the
 * other way round. See {@code net.herhoffer.wing.ArchitectureTest} for the
 * enforced version of that rule.
 */
package net.herhoffer.wing.osc;
