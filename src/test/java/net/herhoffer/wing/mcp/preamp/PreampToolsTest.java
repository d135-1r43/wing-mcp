package net.herhoffer.wing.mcp.preamp;

import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.schema.SchemaCache;
import net.herhoffer.wing.mcp.console.ScriptedWingClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

class PreampToolsTest
{
	private ScriptedWingClient console;

	private PreampTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new PreampTools(new Desk(console, new SchemaCache(console)));
	}

	private void patch(int channel, String group, int socket)
	{
		console.state.put("/ch/" + channel + "/in/conn/grp",
			ScriptedWingClient.reading("/ch/" + channel + "/in/conn/grp", group));
		console.putInt("/ch/" + channel + "/in/conn/in", socket);
		console.putFloat("/io/in/" + group + "/" + socket + "/g", 0.0f);
		console.putInt("/io/in/" + group + "/" + socket + "/vph", 0);
		// Word for word what a WING Compact says about a local input.
		console.describes("/io/in/" + group + "/" + socket, "  g              lin [-2.5 .. 45.0 dB], 20 steps",
			"  vph            int [0 .. 1]");
	}

	@Test
	void setsGainOnTheInputTheChannelIsPatchedTo()
	{
		patch(1, "LCL", 1);

		String report = tools.setPreamp(List.of(new PreampSetting(1, 17.5, null)), false, null);

		assertEquals(List.of("/io/in/LCL/1/g=17.5"), console.writes);
		assertTrue(report.contains("gain 17.5 dB"), report);
	}

	@Test
	void setsPhantomOnTheInput()
	{
		patch(3, "A", 7);

		String report = tools.setPreamp(List.of(new PreampSetting(3, null, true)), false, null);

		assertEquals(List.of("/io/in/A/7/vph=1"), console.writes);
		assertTrue(report.contains("48V ON"), report);
	}

	@Test
	void switchesPhantomOffAgain()
	{
		patch(1, "LCL", 1);
		console.putInt("/io/in/LCL/1/vph", 1);

		String report = tools.setPreamp(List.of(new PreampSetting(1, null, false)), false, null);

		assertEquals(List.of("/io/in/LCL/1/vph=0"), console.writes);
		assertTrue(report.contains("48V off"), report);
	}

	@Test
	@DisplayName("omitting a setting leaves it alone")
	void writesOnlyWhatWasAskedFor()
	{
		patch(1, "LCL", 1);

		tools.setPreamp(List.of(new PreampSetting(1, 12.5, null)), false, null);

		assertTrue(console.writes.stream().noneMatch(write -> write.contains("vph")), console.writes.toString());
	}

	@Test
	void setsAWholeListInOneCall()
	{
		patch(1, "LCL", 1);
		patch(2, "LCL", 2);

		tools.setPreamp(List.of(new PreampSetting(1, 10.0, true), new PreampSetting(2, 15.0, false)), false, null);

		assertEquals(List.of("/io/in/LCL/1/g=10.0", "/io/in/LCL/1/vph=1", "/io/in/LCL/2/g=15.0",
			"/io/in/LCL/2/vph=0"), console.writes);
	}

	@Test
	@DisplayName("a gain the console snapped to its step grid is reported as settled, not as a failure")
	void reportsTheStepTheConsoleSettledOn()
	{
		patch(1, "LCL", 1);
		console.snapFloatsTo(2.5f);

		String report = tools.setPreamp(List.of(new PreampSetting(1, 18.5, null)), false, null);

		assertTrue(report.contains("gain 17.5 dB"), report);
		assertTrue(report.contains("settled on its nearest step"), report);
		assertTrue(!report.contains("did not take"), report);
	}

	@Test
	@DisplayName("a lost datagram is retried")
	void retriesAWriteThatDidNotArrive()
	{
		patch(1, "LCL", 1);
		console.dropWrites = 1;

		String report = tools.setPreamp(List.of(new PreampSetting(1, 10.0, null)), false, null);

		assertTrue(report.contains("gain 10.0 dB"), report);
		assertTrue(!report.contains("settled"), report);
	}

	@Test
	@DisplayName("48V that never arrives is called out, because it is not a step-grid problem")
	void reportsPhantomThatDidNotTake()
	{
		patch(1, "LCL", 1);
		console.ignoreWrites = true;

		String report = tools.setPreamp(List.of(new PreampSetting(1, null, true)), false, null);

		assertTrue(report.contains("48V did not take"), report);
	}

	@Test
	void dryRunTouchesNothing()
	{
		patch(1, "LCL", 1);

		String report = tools.setPreamp(List.of(new PreampSetting(1, 18.5, true)), true, null);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("would set gain 18.5 dB, 48V on"), report);
	}

	@Test
	void saysSoWhenThereIsNoInputToSet()
	{
		patch(9, "OFF", 0);

		String report = tools.setPreamp(List.of(new PreampSetting(9, 10.0, null)), false, null);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("nothing patched"), report);
	}

	@Test
	@DisplayName("out-of-range gain is refused rather than silently clamped by the console")
	void refusesGainOutsideWhatAnyPreampAccepts()
	{
		patch(1, "LCL", 1);

		ToolCallException thrown = assertThrows(ToolCallException.class,
			() -> tools.setPreamp(List.of(new PreampSetting(1, 60.0, null)), false, null));

		assertTrue(thrown.getMessage().contains("silently clamped"), thrown.getMessage());
		assertTrue(thrown.getMessage().contains("45"), thrown.getMessage());
		assertEquals(List.of(), console.writes);
	}

	@Test
	void refusesNonsensicalRequests()
	{
		assertThrows(ToolCallException.class, () -> tools.setPreamp(List.of(), false, null));
		assertThrows(ToolCallException.class, () -> tools.setPreamp(null, false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setPreamp(List.of(new PreampSetting(41, 10.0, null)), false, null));
		patch(1, "LCL", 1);
		assertThrows(ToolCallException.class,
			() -> tools.setPreamp(List.of(new PreampSetting(1, -20.0, null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setPreamp(List.of(new PreampSetting(1, null, null)), false, null));
	}

	@Test
	@DisplayName("the whole list is checked before anything is written")
	void validatesEverythingFirst()
	{
		patch(1, "LCL", 1);

		assertThrows(ToolCallException.class, () -> tools.setPreamp(
			List.of(new PreampSetting(1, 10.0, null), new PreampSetting(1, 99.0, null)), false, null));

		assertEquals(List.of(), console.writes, "a bad line must not leave half the preamps set");
	}
}
