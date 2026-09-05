package net.herhoffer.wing.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.herhoffer.wing.transport.WingClient;
import net.herhoffer.wing.transport.WingConsoleException;
import net.herhoffer.wing.transport.WingReading;
import net.herhoffer.wing.transport.WingTimeoutException;
import net.herhoffer.wing.transport.WingValue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The tools are tested against a scripted {@link WingClient}, not a socket: at
 * this layer the question is what the model is told and what it is stopped from
 * doing. The datagram behaviour underneath has its own tests against a real
 * fake console.
 */
class WingToolsTest
{
	private ScriptedClient console;

	private WingTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedClient();
		tools = new WingTools();
		tools.wing = console;
	}

	@Test
	void readsAStringParameter()
	{
		console.state.put("/ch/1/name", new WingReading("/ch/1/name", "Kick In", WingValue.of("Kick In"), null));

		assertEquals("/ch/1/name = Kick In", tools.wingGet("/ch/1/name"));
	}

	@Test
	@DisplayName("a numeric read reports the display text, the value and the raw position")
	void readsANumericParameter()
	{
		console.state.put("/ch/1/fdr", new WingReading("/ch/1/fdr", "-10.5", WingValue.of(-10.5f), 0.5975f));

		assertEquals("/ch/1/fdr = -10.5 (value -10.5, raw 0.5975)", tools.wingGet("/ch/1/fdr"));
	}

	@Test
	void writeReportsTheChangeItConfirmedByReadingBack()
	{
		console.state.put("/ch/40/name", reading("/ch/40/name", ""));

		String result = tools.wingSet("/ch/40/name", "Talkback", null);

		assertEquals("/ch/40/name: \"\" -> \"Talkback\"", result);
		assertEquals(List.of("/ch/40/name=Talkback"), console.writes);
	}

	@Test
	@DisplayName("a write the console silently ignored is reported as not applied, not as success")
	void writeThatDidNotLandIsReportedHonestly()
	{
		console.state.put("/ch/40/name", reading("/ch/40/name", "Unchanged"));
		console.ignoreWrites = true;

		String result = tools.wingSet("/ch/40/name", "Talkback", null);

		assertTrue(result.contains("still \"Unchanged\""), result);
		assertTrue(result.contains("did not take"), result);
	}

	@Test
	@DisplayName("writing the value a parameter already holds is success, not a failed write")
	void noOpWriteIsReportedAsSuchNotAsAFailure()
	{
		console.state.put("/ch/1/clink", reading("/ch/1/clink", "1"));
		console.ignoreWrites = true;

		String result = tools.wingSet("/ch/1/clink", "1", null);

		assertTrue(result.contains("already"), result);
		assertTrue(!result.contains("did not take"), result);
	}

	@Test
	@DisplayName("the console's own formatting does not turn a no-op into a false failure")
	void noOpIsRecognisedAcrossNumericFormatting()
	{
		console.state.put("/ch/1/fdr", reading("/ch/1/fdr", "-10.0"));
		console.ignoreWrites = true;

		assertTrue(tools.wingSet("/ch/1/fdr", "-10", null).contains("already"));
	}

	@Test
	@DisplayName("a display form that is not a number, like -oo for -144 dB, is still recognised")
	void noOpIsRecognisedThroughTheConsolesDisplayForm()
	{
		console.state.put("/ch/1/fdr", new WingReading("/ch/1/fdr", "-oo", WingValue.of(-144.0f), 0.0f));
		console.ignoreWrites = true;

		assertTrue(tools.wingSet("/ch/1/fdr", "-144", null).contains("already"));
	}

	@Test
	@DisplayName("a genuinely rejected write is still reported as rejected")
	void aRejectedWriteIsNotExcusedAsANoOp()
	{
		console.state.put("/ch/1/fdr", new WingReading("/ch/1/fdr", "-oo", WingValue.of(-144.0f), 0.0f));
		console.ignoreWrites = true;

		assertTrue(tools.wingSet("/ch/1/fdr", "-10", null).contains("did not take"));
	}

	@Test
	void refusesToCommitConsoleStateToFlash()
	{
		ToolCallException thrown = assertThrows(ToolCallException.class,
			() -> tools.wingSet("/$ctl/lib/$savenow", "1", true));

		assertTrue(thrown.getMessage().contains("flash"), thrown.getMessage());
		assertEquals(List.of(), console.writes);
	}

	@Test
	@DisplayName("main and matrix writes need an explicit confirmation")
	void guardsTheAddressesThatCanSilenceARoom()
	{
		for (String address : List.of("/main/1/fdr", "/main/1/mute", "/mtx/1/fdr", "/io/altsw"))
		{
			ToolCallException thrown = assertThrows(ToolCallException.class,
				() -> tools.wingSet(address, "0", null), address + " should be guarded");
			assertTrue(thrown.getMessage().contains("confirm=true"), thrown.getMessage());
		}
		assertEquals(List.of(), console.writes, "nothing may reach the console before confirmation");
	}

	@Test
	void guardedAddressesGoThroughOnceConfirmed()
	{
		console.state.put("/main/1/fdr", reading("/main/1/fdr", "-oo"));

		tools.wingSet("/main/1/fdr", "-10", true);

		assertEquals(List.of("/main/1/fdr=-10"), console.writes);
	}

	@Test
	void channelWritesNeedNoConfirmation()
	{
		console.state.put("/ch/1/fdr", reading("/ch/1/fdr", "-oo"));

		tools.wingSet("/ch/1/fdr", "-10", null);

		assertEquals(List.of("/ch/1/fdr=-10"), console.writes);
	}

	@Test
	@DisplayName("a silent console is explained as a network or address problem")
	void turnsATimeoutIntoAnActionableMessage()
	{
		console.timeout = true;

		ToolCallException thrown = assertThrows(ToolCallException.class, () -> tools.wingGet("/ch/1/name"));

		assertTrue(thrown.getMessage().contains("did not answer"), thrown.getMessage());
	}

	@Test
	void passesTheConsoleSOwnComplaintThrough()
	{
		console.fault = "NODE NOT FOUND";

		ToolCallException thrown = assertThrows(ToolCallException.class, () -> tools.wingGet("/ch/1/nme"));

		assertTrue(thrown.getMessage().contains("NODE NOT FOUND"), thrown.getMessage());
	}

	@Test
	void rejectsMalformedArguments()
	{
		assertThrows(ToolCallException.class, () -> tools.wingGet(null));
		assertThrows(ToolCallException.class, () -> tools.wingGet(""));
		assertThrows(ToolCallException.class, () -> tools.wingGet("ch/1/name"));
		assertThrows(ToolCallException.class, () -> tools.wingSet("/ch/1/name", null, null));
	}

	private static WingReading reading(String address, String text)
	{
		return new WingReading(address, text, WingValue.of(text), null);
	}

	/**
	 * A WingClient that remembers what it was told, so a test can assert on it.
	 */
	private static final class ScriptedClient implements WingClient
	{
		private final Map<String, WingReading> state = new HashMap<>();

		private final List<String> writes = new ArrayList<>();

		private boolean ignoreWrites;

		private boolean timeout;

		private String fault;

		@Override
		public WingReading get(String address)
		{
			if (timeout)
			{
				throw new WingTimeoutException(address, 2, 500);
			}
			if (fault != null)
			{
				throw new WingConsoleException(address, fault);
			}
			WingReading reading = state.get(address);
			if (reading == null)
			{
				throw new WingConsoleException(address, "NODE NOT FOUND");
			}
			return reading;
		}

		@Override
		public void set(String address, WingValue value)
		{
			writes.add(address + "=" + value);
			if (!ignoreWrites)
			{
				state.put(address, reading(address, value.asText()));
			}
		}

		@Override
		public String dump(String node)
		{
			throw new UnsupportedOperationException("not used by these tools yet");
		}

		@Override
		public void close()
		{
		}
	}
}
