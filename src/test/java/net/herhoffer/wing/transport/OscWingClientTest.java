package net.herhoffer.wing.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import net.herhoffer.wing.osc.OscMessage;

@Timeout(value = 20, unit = TimeUnit.SECONDS)
class OscWingClientTest
{
	private static final Duration SHORT_TIMEOUT = Duration.ofMillis(200);

	private FakeWing console;

	private OscWingClient client;

	@BeforeEach
	void startConsole()
	{
		console = FakeWing.start();
		client = new OscWingClient(console.endpoint(), SHORT_TIMEOUT, 2);
	}

	@AfterEach
	void stopConsole()
	{
		client.close();
		console.close();
	}

	@Test
	void readsAnIntegerParameter()
	{
		console.replyWithInt("/ch/1/mute", "1", 1.0f, 1);

		WingReading reading = client.get("/ch/1/mute");

		assertEquals(1, reading.asInt());
		assertEquals("1", reading.text());
		assertEquals(1.0f, reading.normalised().orElseThrow());
	}

	@Test
	void readsAFloatParameter()
	{
		// The shape the console really sends: ,sff of display text, raw 0..1,
		// dB value.
		console.replyWithFloat("/ch/1/fdr", "-10.5", 0.5975f, -10.5f);

		WingReading reading = client.get("/ch/1/fdr");

		assertEquals(-10.5f, reading.asFloat());
		assertEquals("-10.5", reading.text());
		assertEquals(0.5975f, reading.normalised().orElseThrow());
	}

	@Test
	void readsAStringParameter()
	{
		console.replyWithText("/ch/1/name", "Kick In");

		WingReading reading = client.get("/ch/1/name");

		assertEquals("Kick In", reading.asText());
		assertEquals("Kick In", reading.text());
		assertTrue(reading.normalised().isEmpty(), "strings and enums have no raw position");
	}

	@Test
	@DisplayName("a read sends the bare address, with no arguments")
	void readSendsABareAddress()
	{
		console.replyWithText("/ch/1/name", "Kick In");

		client.get("/ch/1/name");

		assertEquals(List.of(OscMessage.of("/ch/1/name")), console.received());
	}

	@Test
	void writeSendsTheValueAndDoesNotWaitForAnAcknowledgement()
	{
		client.set("/ch/1/name", WingValue.of("Snare"));
		client.set("/ch/1/fdr", WingValue.of(-6.0f));
		client.set("/ch/1/mute", WingValue.of(1));

		assertEquals(List.of(OscMessage.of("/ch/1/name", "Snare"), OscMessage.of("/ch/1/fdr", -6.0f),
			OscMessage.of("/ch/1/mute", 1)), eventually(() -> console.received(), 3));
	}

	@Test
	@DisplayName("a dump asks with ,s * and hands the payload back untouched")
	void dumpRequestsTheNodeAndReturnsRawText()
	{
		String payload = "/ch/1 %....... name=\"Kick In\" fdr=-10.5";
		console.replyWithText("/ch/1", payload);

		assertEquals(payload, client.dump("/ch/1"));
		assertEquals(List.of(OscMessage.of("/ch/1", "*")), console.received());
	}

	@Test
	void dumpAlsoAcceptsABlobPayload()
	{
		console.replyWith("/ch/1", OscMessage.of("/ch/1", "node dump".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

		assertEquals("node dump", client.dump("/ch/1"));
	}

	@Test
	@DisplayName("a dropped request is retried, so a single lost datagram is invisible")
	void retriesOnceWhenTheRequestIsLost()
	{
		console.replyWithText("/ch/1/name", "Kick In").dropNext(1);

		assertEquals("Kick In", client.get("/ch/1/name").asText());
		assertEquals(2, console.received().size(), "the request should have been sent twice");
	}

	@Test
	void givesUpAfterTheConfiguredNumberOfAttempts()
	{
		console.replyWithText("/ch/1/name", "Kick In").dropNext(5);

		WingTimeoutException thrown = assertThrows(WingTimeoutException.class, () -> client.get("/ch/1/name"));

		assertEquals("/ch/1/name", thrown.address());
		assertEquals(2, thrown.attempts());
		assertEquals(2, console.received().size());
		assertTrue(thrown.getMessage().contains("/ch/1/name"), thrown.getMessage());
	}

	@Test
	void honoursTheConfiguredTimeoutBudget()
	{
		console.replyWithText("/ch/1/name", "Kick In").replyAfter(SHORT_TIMEOUT.toMillis() * 4);

		long startedAt = System.nanoTime();
		assertThrows(WingTimeoutException.class, () -> client.get("/ch/1/name"));
		Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

		// A few ms of grace for OS timer granularity; the point is that both
		// attempts were waited out.
		assertTrue(elapsed.compareTo(SHORT_TIMEOUT.multipliedBy(2).minusMillis(5)) >= 0,
			"should have waited both attempts out, but took " + elapsed);
		assertTrue(elapsed.compareTo(SHORT_TIMEOUT.multipliedBy(8)) < 0, "should not have waited far beyond that");
	}

	@Test
	@DisplayName("unsolicited events arriving mid-exchange are skipped, not mistaken for the reply")
	void ignoresPacketsForOtherAddresses()
	{
		console.replyWithText("/ch/1/name", "Kick In").pushBeforeReply(OscMessage.of("/$stat/solo", 1),
			OscMessage.of("/ch/2/fdr", -3.0f));

		assertEquals("Kick In", client.get("/ch/1/name").asText());
	}

	@Test
	void survivesAnUndecodablePacketWhileWaiting()
	{
		console.replyWithText("/ch/1/name", "Kick In").pushGarbageBeforeReply(new byte[] { 'n', 'o', 'p', 'e' });

		assertEquals("Kick In", client.get("/ch/1/name").asText());
	}

	@Test
	@DisplayName("a late reply to a timed-out read is not returned as the answer to the next one")
	void doesNotConfuseAStaleReplyWithTheNextAnswer()
	{
		// One attempt only: a retry would leave a second slow request queued at
		// the console, which
		// would still be sleeping when the next read arrives and starve it.
		try (OscWingClient single = new OscWingClient(console.endpoint(), SHORT_TIMEOUT, 1))
		{
			// The first read times out; its answer arrives afterwards and sits
			// in the receive buffer.
			console.replyWithText("/ch/1/name", "Late").replyAfter(SHORT_TIMEOUT.toMillis() * 3);
			assertThrows(WingTimeoutException.class, () -> single.get("/ch/1/name"));
			console.awaitRepliesSent(1);

			console.replyAfter(0).replyWithText("/ch/2/name", "Fresh");

			assertEquals("Fresh", single.get("/ch/2/name").asText());
		}
	}

	@Test
	@DisplayName("an int's value comes from the display text, not the zero-based ordinal on the wire")
	void readsIntegersFromTheDisplayTextNotTheOrdinal()
	{
		// The console sends colour 1 as ordinal 0: the third element counts
		// from the range's start.
		console.replyWithInt("/ch/1/col", "1", 0.0f, 0);

		WingReading reading = client.get("/ch/1/col");

		assertEquals(1, reading.asInt(), "colour 1 must not read back as 0");
		assertEquals("1", reading.text());
	}

	@Test
	@DisplayName("an unparseable display text falls back to the wire value")
	void fallsBackToTheWireValueWhenTheTextIsNotANumber()
	{
		console.replyWithInt("/ch/1/odd", "n/a", 0.0f, 7);

		assertEquals(7, client.get("/ch/1/odd").asInt());
	}

	@Test
	@DisplayName("a node can be asked to describe its own parameters")
	void describesANode()
	{
		console.replyWithText("/ch/1/dyn", "  on    int [0 .. 1]\n  thr   lin [-60.0 .. 0.0 dB]");

		String description = client.describe("/ch/1/dyn");

		assertTrue(description.contains("thr"), description);
		assertEquals(List.of(OscMessage.of("/ch/1/dyn", "?")), console.received());
	}

	@Test
	@DisplayName("a reply shape the protocol does not define is refused, not guessed at")
	void rejectsUnknownReplyShapes()
	{
		console.replyWith("/ch/1/name", OscMessage.of("/ch/1/name", 1, 2));

		WingException thrown = assertThrows(WingException.class, () -> client.get("/ch/1/name"));

		assertTrue(thrown.getMessage().contains("Unexpected reply shape"), thrown.getMessage());
	}

	@Test
	@DisplayName("console faults arrive on /*, not on the address that failed")
	void surfacesConsoleErrorsInsteadOfTimingOut()
	{
		console.failWith("/ch/1/nme", "NODE NOT FOUND");

		WingConsoleException thrown = assertThrows(WingConsoleException.class, () -> client.get("/ch/1/nme"));

		assertEquals("NODE NOT FOUND", thrown.consoleMessage());
		assertTrue(thrown.getMessage().contains("/ch/1/nme"), thrown.getMessage());
		assertEquals(1, console.received().size(), "an error is an answer; it must not be retried");
	}

	@Test
	@DisplayName("an OK on /* acknowledges a write and is not mistaken for a fault")
	void ignoresAcknowledgementsWhileWaiting()
	{
		console.replyWithText("/ch/1/name", "Kick In").pushBeforeReply(OscMessage.of("/*", "OK"));

		assertEquals("Kick In", client.get("/ch/1/name").asText());
	}

	@Test
	void serialisesConcurrentExchangesWithoutCrossingReplies() throws Exception
	{
		console.replyWithText("/ch/1/name", "One").replyWithText("/ch/2/name", "Two")
			.replyWithText("/ch/3/name", "Three");

		ExecutorService threads = Executors.newFixedThreadPool(3);
		try
		{
			List<Callable<String>> reads = List.of(() -> client.get("/ch/1/name").asText(),
				() -> client.get("/ch/2/name").asText(), () -> client.get("/ch/3/name").asText());

			List<Future<String>> results = threads.invokeAll(reads);

			assertEquals("One", results.get(0).get());
			assertEquals("Two", results.get(1).get());
			assertEquals("Three", results.get(2).get());
		}
		finally
		{
			threads.shutdownNow();
		}
	}

	@Test
	void usingAClosedClientFails()
	{
		client.close();

		assertThrows(WingException.class, () -> client.set("/ch/1/mute", WingValue.of(1)));
	}

	@Test
	void closeIsIdempotent()
	{
		client.close();
		client.close();
	}

	@Test
	void rejectsNonsensicalConfiguration()
	{
		InetSocketAddress endpoint = new InetSocketAddress(InetAddress.getLoopbackAddress(), 12345);

		assertThrows(IllegalArgumentException.class, () -> new OscWingClient(endpoint, Duration.ZERO, 1));
		assertThrows(IllegalArgumentException.class, () -> new OscWingClient(endpoint, SHORT_TIMEOUT, 0));
	}

	@Test
	void defaultsMatchTheSpec()
	{
		assertEquals(2223, OscWingClient.DEFAULT_OSC_PORT);
		assertEquals(Duration.ofMillis(500), OscWingClient.DEFAULT_TIMEOUT);
		assertEquals(2, OscWingClient.DEFAULT_ATTEMPTS);
	}

	/**
	 * Writes are fire-and-forget, so give the console a moment to record them
	 * all.
	 */
	private static List<OscMessage> eventually(java.util.function.Supplier<List<OscMessage>> received, int count)
	{
		long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
		List<OscMessage> messages = received.get();
		while (messages.size() < count && System.nanoTime() < deadline)
		{
			Thread.onSpinWait();
			messages = received.get();
		}
		return messages;
	}
}
