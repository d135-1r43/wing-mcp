package net.herhoffer.wing.mcp.raw;

import net.herhoffer.wing.mcp.console.ScriptedWingClient;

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
	private ScriptedWingClient console;

	private WingTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new WingTools(console);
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

		// The display text already is the value here, so repeating it would be
		// noise.
		assertEquals("/ch/1/fdr = -10.5 (raw 0.5975)", tools.wingGet("/ch/1/fdr"));
	}

	@Test
	@DisplayName("the typed value is shown when the console's display form hides it, like -oo for -144 dB")
	void showsTheValueBehindADisplayForm()
	{
		console.state.put("/ch/1/fdr", new WingReading("/ch/1/fdr", "-oo", WingValue.of(-144.0f), 0.0f));

		assertEquals("/ch/1/fdr = -oo (value -144.0, raw 0.0000)", tools.wingGet("/ch/1/fdr"));
	}

	@Test
	void writeReportsTheChangeItConfirmedByReadingBack()
	{
		console.state.put("/ch/40/name", ScriptedWingClient.reading("/ch/40/name", ""));

		String result = tools.wingSet("/ch/40/name", "Talkback", null, null);

		assertEquals("/ch/40/name: \"\" -> \"Talkback\"", result);
		assertEquals(List.of("/ch/40/name=Talkback"), console.writes);
	}

	@Test
	@DisplayName("a write the console silently ignored is reported as not applied, not as success")
	void writeThatDidNotLandIsReportedHonestly()
	{
		console.state.put("/ch/40/name", ScriptedWingClient.reading("/ch/40/name", "Unchanged"));
		console.ignoreWrites = true;

		String result = tools.wingSet("/ch/40/name", "Talkback", null, null);

		assertTrue(result.contains("still \"Unchanged\""), result);
		assertTrue(result.contains("did not take"), result);
	}

	@Test
	@DisplayName("writing the value a parameter already holds is success, not a failed write")
	void noOpWriteIsReportedAsSuchNotAsAFailure()
	{
		console.state.put("/ch/1/clink", ScriptedWingClient.reading("/ch/1/clink", "1"));
		console.ignoreWrites = true;

		String result = tools.wingSet("/ch/1/clink", "1", null, null);

		assertTrue(result.contains("already"), result);
		assertTrue(!result.contains("did not take"), result);
	}

	@Test
	@DisplayName("the console's own formatting does not turn a no-op into a false failure")
	void noOpIsRecognisedAcrossNumericFormatting()
	{
		console.state.put("/ch/1/fdr", ScriptedWingClient.reading("/ch/1/fdr", "-10.0"));
		console.ignoreWrites = true;

		assertTrue(tools.wingSet("/ch/1/fdr", "-10", null, null).contains("already"));
	}

	@Test
	@DisplayName("a display form that is not a number, like -oo for -144 dB, is still recognised")
	void noOpIsRecognisedThroughTheConsolesDisplayForm()
	{
		console.state.put("/ch/1/fdr", new WingReading("/ch/1/fdr", "-oo", WingValue.of(-144.0f), 0.0f));
		console.ignoreWrites = true;

		assertTrue(tools.wingSet("/ch/1/fdr", "-144", null, null).contains("already"));
	}

	@Test
	@DisplayName("a genuinely rejected write is still reported as rejected")
	void aRejectedWriteIsNotExcusedAsANoOp()
	{
		console.state.put("/ch/1/fdr", new WingReading("/ch/1/fdr", "-oo", WingValue.of(-144.0f), 0.0f));
		console.ignoreWrites = true;

		assertTrue(tools.wingSet("/ch/1/fdr", "-10", null, null).contains("did not take"));
	}

	@Test
	void refusesToCommitConsoleStateToFlash()
	{
		ToolCallException thrown = assertThrows(ToolCallException.class,
			() -> tools.wingSet("/$ctl/lib/$savenow", "1", true, null));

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
				() -> tools.wingSet(address, "0", null, null), address + " should be guarded");
			assertTrue(thrown.getMessage().contains("confirm=true"), thrown.getMessage());
		}
		assertEquals(List.of(), console.writes, "nothing may reach the console before confirmation");
	}

	@Test
	void guardedAddressesGoThroughOnceConfirmed()
	{
		console.state.put("/main/1/fdr", ScriptedWingClient.reading("/main/1/fdr", "-oo"));

		tools.wingSet("/main/1/fdr", "-10", true, null);

		assertEquals(List.of("/main/1/fdr=-10"), console.writes);
	}

	@Test
	void channelWritesNeedNoConfirmation()
	{
		console.state.put("/ch/1/fdr", ScriptedWingClient.reading("/ch/1/fdr", "-oo"));

		tools.wingSet("/ch/1/fdr", "-10", null, null);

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
		assertThrows(ToolCallException.class, () -> tools.wingSet("/ch/1/name", null, null, null));
	}
}
