package net.herhoffer.wing.transport;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import net.herhoffer.wing.osc.OscCodec;
import net.herhoffer.wing.osc.OscMessage;

/**
 * A stand-in for the console: a real UDP socket on loopback that decodes OSC
 * requests, records them, and answers from a configured script.
 * <p>
 * Deliberately a real socket rather than a mock. The transport's job
 * <em>is</em> datagrams — timeouts, drops, out-of-order and unsolicited packets
 * — and none of that is exercised by stubbing the client's own methods.
 * Everything here is loopback and ephemeral ports, so the tests stay hermetic
 * and fast.
 * <p>
 * Not thread-safe to configure while a test is running; configure first, then
 * exercise the client.
 */
public final class FakeWing implements AutoCloseable
{
	private final DatagramSocket socket;

	private final Thread responder;

	private final Map<String, OscMessage> replies = new ConcurrentHashMap<>();

	private final List<OscMessage> received = new CopyOnWriteArrayList<>();

	private final List<byte[]> rawGarbage = new CopyOnWriteArrayList<>();

	/** Number of upcoming requests to swallow, simulating packet loss. */
	private final AtomicInteger requestsToDrop = new AtomicInteger();

	/** Messages to push out unsolicited before the next real reply. */
	private final List<OscMessage> unsolicited = new CopyOnWriteArrayList<>();

	private final AtomicInteger repliesSent = new AtomicInteger();

	private volatile long replyDelayMillis;

	private volatile boolean running = true;

	private FakeWing(DatagramSocket socket)
	{
		this.socket = socket;
		this.responder = new Thread(this::serve, "fake-wing");
		this.responder.setDaemon(true);
		this.responder.start();
	}

	/** Starts a console on an ephemeral loopback port. */
	public static FakeWing start()
	{
		try
		{
			return new FakeWing(new DatagramSocket(0, InetAddress.getLoopbackAddress()));
		}
		catch (IOException e)
		{
			throw new IllegalStateException("Could not start the fake WING", e);
		}
	}

	public InetSocketAddress endpoint()
	{
		return new InetSocketAddress(InetAddress.getLoopbackAddress(), socket.getLocalPort());
	}

	/**
	 * Answers a read the way the console does for a string or enum: {@code ,s}
	 * with its display text.
	 */
	public FakeWing replyWithText(String address, String text)
	{
		return replyTo(address, text);
	}

	/**
	 * Answers a read the way the console does for a float: {@code ,sff} of
	 * display text, raw 0..1 position and value.
	 */
	public FakeWing replyWithFloat(String address, String text, float raw, float value)
	{
		return replyTo(address, text, raw, value);
	}

	/**
	 * Answers a read the way the console does for an int: {@code ,sfi} of
	 * display text, raw 0..1 position and value.
	 */
	public FakeWing replyWithInt(String address, String text, float raw, int value)
	{
		return replyTo(address, text, raw, value);
	}

	/**
	 * Answers a request with a fault on the /* address, the way the console
	 * reports one.
	 */
	public FakeWing failWith(String address, String consoleMessage)
	{
		replies.put(address, OscMessage.of("/*", consoleMessage));
		return this;
	}

	/**
	 * Answers requests for {@code address} with that address and these
	 * arguments.
	 */
	public FakeWing replyTo(String address, Object... arguments)
	{
		replies.put(address, OscMessage.of(address, arguments));
		return this;
	}

	/**
	 * Answers requests for {@code address} with a completely different message.
	 */
	public FakeWing replyWith(String address, OscMessage reply)
	{
		replies.put(address, reply);
		return this;
	}

	/**
	 * Silently swallows the next {@code count} requests, as if the datagrams
	 * were lost.
	 */
	public FakeWing dropNext(int count)
	{
		requestsToDrop.set(count);
		return this;
	}

	/**
	 * Waits this long before answering, to drive the client past its timeout.
	 */
	public FakeWing replyAfter(long millis)
	{
		this.replyDelayMillis = millis;
		return this;
	}

	/**
	 * Sends these before the next scripted reply, imitating subscription
	 * events.
	 */
	public FakeWing pushBeforeReply(OscMessage... messages)
	{
		unsolicited.addAll(Arrays.asList(messages));
		return this;
	}

	/**
	 * Sends these bytes before the next scripted reply, imitating a corrupt
	 * packet.
	 */
	public FakeWing pushGarbageBeforeReply(byte[] bytes)
	{
		rawGarbage.add(bytes);
		return this;
	}

	/**
	 * Blocks until the console has sent at least {@code count} scripted
	 * replies, so a test can line up a packet in the client's receive buffer
	 * instead of racing it.
	 */
	public void awaitRepliesSent(int count)
	{
		long deadline = System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos();
		while (repliesSent.get() < count)
		{
			if (System.nanoTime() > deadline)
			{
				throw new AssertionError("Fake WING sent only " + repliesSent.get() + " of " + count + " replies");
			}
			Thread.onSpinWait();
		}
	}

	/** Every request the console decoded, in arrival order. */
	public List<OscMessage> received()
	{
		return new ArrayList<>(received);
	}

	@Override
	public void close()
	{
		running = false;
		socket.close();
		responder.interrupt();
	}

	private void serve()
	{
		while (running)
		{
			DatagramPacket packet = new DatagramPacket(new byte[64 * 1024], 64 * 1024);
			try
			{
				socket.receive(packet);
				OscMessage request = OscCodec.decode(Arrays.copyOf(packet.getData(), packet.getLength()));
				received.add(request);

				if (requestsToDrop.getAndUpdate(remaining -> Math.max(0, remaining - 1)) > 0)
				{
					continue;
				}
				respond(request, packet.getSocketAddress());
			}
			catch (IOException e)
			{
				if (running)
				{
					throw new IllegalStateException("Fake WING failed while serving", e);
				}
				return; // socket closed by close(), expected
			}
		}
	}

	private void respond(OscMessage request, SocketAddress client) throws IOException
	{
		for (byte[] garbage : rawGarbage)
		{
			socket.send(new DatagramPacket(garbage, garbage.length, client));
		}
		rawGarbage.clear();

		for (OscMessage event : unsolicited)
		{
			send(event, client);
		}
		unsolicited.clear();

		if (replyDelayMillis > 0)
		{
			try
			{
				Thread.sleep(replyDelayMillis);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return;
			}
		}

		OscMessage reply = replies.get(request.address());
		if (reply != null)
		{
			send(reply, client);
			repliesSent.incrementAndGet();
		}
	}

	private void send(OscMessage message, SocketAddress client) throws IOException
	{
		byte[] payload = OscCodec.encode(message);
		socket.send(new DatagramPacket(payload, payload.length, client));
	}
}
