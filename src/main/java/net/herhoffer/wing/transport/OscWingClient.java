package net.herhoffer.wing.transport;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;

import org.jboss.logging.Logger;

import net.herhoffer.wing.osc.OscCodec;
import net.herhoffer.wing.osc.OscException;
import net.herhoffer.wing.osc.OscMessage;

/**
 * {@link WingClient} over OSC/UDP — the v1 transport.
 * <p>
 * Request/reply correlation: OSC is stateless, so a reply is matched by its
 * address. Packets that arrive while we wait but carry a different address are
 * unsolicited — subscription events, or a late reply to a request that already
 * timed out — and are skipped rather than mistaken for the answer.
 * <p>
 * Because UDP may drop either direction (spec C3), a read is sent up to
 * {@code attempts} times, each with its own timeout. Writes are sent once and
 * never awaited: the console acknowledges nothing, so read back with
 * {@link #get(String)} when a write must be confirmed.
 * <p>
 * Exchanges are serialised on one socket. The console answers on the port it
 * was asked from, and one in-flight exchange keeps correlation unambiguous; a
 * LAN round trip is well under a millisecond, so this is not the bottleneck.
 */
public final class OscWingClient implements WingClient
{
	/** The console's OSC port (spec C1). */
	public static final int DEFAULT_OSC_PORT = 2223;

	public static final Duration DEFAULT_TIMEOUT = Duration.ofMillis(500);

	/** One retry on top of the initial send (spec 4.1). */
	public static final int DEFAULT_ATTEMPTS = 2;

	/**
	 * Large enough for a node dump, which the console sends as a single
	 * datagram.
	 */
	/** The console reports errors here, not on the address that failed. */
	private static final String ERROR_ADDRESS = "/*";

	/**
	 * What the console says on {@link #ERROR_ADDRESS} when a node command
	 * succeeded.
	 */
	private static final String ACKNOWLEDGEMENT = "OK";

	private static final int RECEIVE_BUFFER_BYTES = 64 * 1024;

	private static final Logger LOG = Logger.getLogger(OscWingClient.class);

	private final InetSocketAddress console;

	private final Duration timeout;

	private final int attempts;

	private final DatagramSocket socket;

	private final Object exchangeLock = new Object();

	/**
	 * @param console
	 *            the console's OSC endpoint, e.g. {@code 192.168.1.10:2223}
	 * @param timeout
	 *            how long to wait for a reply, per attempt
	 * @param attempts
	 *            how many times to send a read before giving up; at least 1
	 * @throws WingException
	 *             if the local socket cannot be opened
	 */
	public OscWingClient(InetSocketAddress console, Duration timeout, int attempts)
	{
		this.console = Objects.requireNonNull(console, "console");
		this.timeout = Objects.requireNonNull(timeout, "timeout");
		if (timeout.isNegative() || timeout.isZero())
		{
			throw new IllegalArgumentException("timeout must be positive, got " + timeout);
		}
		if (attempts < 1)
		{
			throw new IllegalArgumentException("attempts must be at least 1, got " + attempts);
		}
		this.attempts = attempts;
		try
		{
			this.socket = new DatagramSocket();
			this.socket.setSoTimeout((int)timeout.toMillis());
		}
		catch (SocketException e)
		{
			throw new WingException("Could not open a UDP socket for " + console, e);
		}
		LOG.debugf("OSC client bound to %s, talking to %s (timeout %s, %d attempt(s))",
			socket.getLocalSocketAddress(), console, timeout, attempts);
	}

	/** Uses {@link #DEFAULT_TIMEOUT} and {@link #DEFAULT_ATTEMPTS}. */
	public OscWingClient(InetSocketAddress console)
	{
		this(console, DEFAULT_TIMEOUT, DEFAULT_ATTEMPTS);
	}

	@Override
	public WingReading get(String address)
	{
		OscMessage reply = exchange(OscMessage.of(address));
		// The console answers ,s for strings and enums, ,sff for floats and
		// ,sfi for ints, always
		// leading with its own display text (protocol v3.1, "Reading (Get)
		// Parameter and Node data").
		return switch (reply.typeTags())
		{
			case ",s" -> new WingReading(address, reply.stringAt(0), WingValue.of(reply.stringAt(0)), null);
			case ",sff" -> new WingReading(address, reply.stringAt(0), WingValue.of(reply.floatAt(2)),
				reply.floatAt(1));
			case ",sfi" -> new WingReading(address, reply.stringAt(0),
				WingValue.of(intValueOf(reply.stringAt(0), reply.intAt(2))), reply.floatAt(1));
			default -> throw new WingException("Unexpected reply shape for " + address + ": " + reply
				+ "; expected ,s or ,sff or ,sfi");
		};
	}

	@Override
	public void set(String address, WingValue value)
	{
		Objects.requireNonNull(value, "value");
		send(OscMessage.of(address, toOscArgument(value)));
	}

	@Override
	public String dump(String node)
	{
		return textOf(exchange(OscMessage.of(node, "*")), node);
	}

	@Override
	public String describe(String node)
	{
		return textOf(exchange(OscMessage.of(node, "?")), node);
	}

	@Override
	public void close()
	{
		socket.close();
	}

	/** Node replies carry one payload, as a string or as a blob of UTF-8. */
	private static String textOf(OscMessage reply, String node)
	{
		if (reply.size() != 1)
		{
			throw new WingException("Expected a single payload for " + node + " but got " + reply);
		}
		Object payload = reply.arguments().get(0);
		return payload instanceof byte[] blob ? new String(blob, StandardCharsets.UTF_8) : reply.stringAt(0);
	}

	/** The local port replies are expected on; for diagnostics and tests. */
	public int localPort()
	{
		return socket.getLocalPort();
	}

	@Override
	public String toString()
	{
		return "OscWingClient[" + console + ", timeout=" + timeout + ", attempts=" + attempts + "]";
	}

	/**
	 * Sends a request and waits for the reply carrying the same address,
	 * retrying on timeout.
	 */
	private OscMessage exchange(OscMessage request)
	{
		synchronized (exchangeLock)
		{
			for (int attempt = 1; attempt <= attempts; attempt++)
			{
				send(request);
				OscMessage reply = awaitReply(request.address());
				if (reply != null)
				{
					return reply;
				}
				LOG.debugf("No reply to %s within %s (attempt %d of %d)", request.address(), timeout, attempt,
					attempts);
			}
			throw new WingTimeoutException(request.address(), attempts, timeout.toMillis());
		}
	}

	/**
	 * Receives until a packet for {@code address} arrives or the per-attempt
	 * deadline passes. Packets for other addresses and undecodable packets are
	 * dropped without ending the wait.
	 *
	 * @return the matching reply, or {@code null} if the deadline passed
	 */
	private OscMessage awaitReply(String address)
	{
		long deadline = System.nanoTime() + timeout.toNanos();
		while (true)
		{
			long remainingNanos = deadline - System.nanoTime();
			if (remainingNanos <= 0)
			{
				return null;
			}
			// Round up: a 500 ms timeout must wait at least 500 ms, never 499.
			long remainingMillis = (remainingNanos + 999_999L) / 1_000_000L;

			DatagramPacket packet = new DatagramPacket(new byte[RECEIVE_BUFFER_BYTES], RECEIVE_BUFFER_BYTES);
			try
			{
				socket.setSoTimeout((int)Math.min(Integer.MAX_VALUE, remainingMillis));
				socket.receive(packet);
			}
			catch (SocketTimeoutException e)
			{
				return null;
			}
			catch (IOException e)
			{
				throw new WingException("Failed to receive from " + console, e);
			}

			OscMessage reply;
			try
			{
				reply = OscCodec.decode(Arrays.copyOf(packet.getData(), packet.getLength()));
			}
			catch (OscException e)
			{
				LOG.warnf("Discarding undecodable packet of %d bytes from %s: %s", packet.getLength(),
					packet.getSocketAddress(), e.getMessage());
				continue;
			}

			if (reply.address().equals(address))
			{
				return reply;
			}
			if (reply.address().equals(ERROR_ADDRESS))
			{
				String consoleMessage = consoleMessageOf(reply);
				// "OK" acknowledges a node write; only a real complaint ends
				// the exchange.
				if (!ACKNOWLEDGEMENT.equals(consoleMessage))
				{
					throw new WingConsoleException(address, consoleMessage);
				}
				continue;
			}
			LOG.tracef("Skipping unrelated packet %s while waiting for %s", reply.address(), address);
		}
	}

	/**
	 * The actual value of an {@code ,sfi} parameter.
	 * <p>
	 * The third element is not the value: it is a zero-based ordinal within the
	 * parameter's range. Verified on hardware — {@code /ch/1/in/conn/in} of
	 * socket 1 reports 0, {@code col} of colour 1 reports 0, while {@code mute}
	 * and {@code icon}, whose ranges start at zero, happen to agree. The
	 * display text carries the real value, so trust that and keep the ordinal
	 * only as a fallback for a text we cannot parse.
	 */
	private static int intValueOf(String text, int ordinal)
	{
		try
		{
			return Integer.parseInt(text.trim());
		}
		catch (NumberFormatException notANumber)
		{
			return ordinal;
		}
	}

	private static String consoleMessageOf(OscMessage error)
	{
		return error.size() == 1 && error.arguments().get(0) instanceof String message ? message
			: "unreadable error reply " + error;
	}

	private void send(OscMessage message)
	{
		byte[] payload = OscCodec.encode(message);
		try
		{
			socket.send(new DatagramPacket(payload, payload.length, console));
		}
		catch (IOException e)
		{
			throw new WingException("Failed to send " + message.address() + " to " + console, e);
		}
	}

	private static Object toOscArgument(WingValue value)
	{
		return switch (value)
		{
			case WingValue.IntValue v -> v.value();
			case WingValue.FloatValue v -> v.value();
			case WingValue.TextValue v -> v.value();
		};
	}

}
