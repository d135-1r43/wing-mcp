/**
 * Talking to the console: the {@link de.markus.wing.transport.WingClient}
 * contract, its OSC/UDP implementation, and the neutral
 * {@link de.markus.wing.transport.WingValue} currency the layers above speak.
 * <p>
 * This layer owns the socket, the timeouts, the retries and the request/reply
 * correlation. It is the <em>only</em> place that turns a console address into
 * wire bytes: it uses {@code de.markus.wing.osc} inward and exposes nothing of
 * it outward, so a v2 {@code NativeWingClient} on TCP :2222 can replace
 * {@link de.markus.wing.transport.OscWingClient} without a single tool class
 * changing.
 */
package de.markus.wing.transport;
