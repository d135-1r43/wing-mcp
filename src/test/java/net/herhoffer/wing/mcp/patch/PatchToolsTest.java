package net.herhoffer.wing.mcp.patch;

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

class PatchToolsTest
{
	private ScriptedWingClient console;

	private PatchTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new PatchTools(new Desk(console, new SchemaCache(console)));
	}

	private void patched(int channel, String group, int socket)
	{
		console.state.put("/ch/" + channel + "/in/conn/grp",
			ScriptedWingClient.reading("/ch/" + channel + "/in/conn/grp", group));
		console.putInt("/ch/" + channel + "/in/conn/in", socket);
		console.state.put("/ch/" + channel + "/$name",
			ScriptedWingClient.reading("/ch/" + channel + "/$name", ""));
		console.describes("/ch/" + channel + "/in/conn",
			"  grp            list [OFF, LCL, AUX, A, B, C, SC, USB, CRD, MOD, PLAY, AES, USR, OSC, BUS, MAIN, MTX]",
			"  in             int [1 .. 64]");
	}

	@Test
	@DisplayName("the group is written before the socket, so the channel never points at the wrong one")
	void patchesGroupBeforeInput()
	{
		patched(1, "LCL", 1);

		String report = tools.setPatch(List.of(new PatchSetting(1, "A", 12)), false, null);

		assertEquals(List.of("/ch/1/in/conn/grp=A", "/ch/1/in/conn/in=12"), console.writes);
		assertTrue(report.contains("LCL 1 -> A 12"), report);
	}

	@Test
	void patchesAWholeBlockInOneCall()
	{
		for (int channel = 1; channel <= 3; channel++)
		{
			patched(channel, "LCL", channel);
		}

		tools.setPatch(List.of(new PatchSetting(1, "A", 1), new PatchSetting(2, "A", 2),
			new PatchSetting(3, "A", 3)), false, null);

		assertEquals(List.of("/ch/1/in/conn/grp=A", "/ch/1/in/conn/in=1", "/ch/2/in/conn/grp=A",
			"/ch/2/in/conn/in=2", "/ch/3/in/conn/grp=A", "/ch/3/in/conn/in=3"), console.writes);
	}

	@Test
	void unpatchesWithoutASocketNumber()
	{
		patched(9, "LCL", 9);

		String report = tools.setPatch(List.of(new PatchSetting(9, "OFF", null)), false, null);

		assertEquals(List.of("/ch/9/in/conn/grp=OFF"), console.writes);
		assertTrue(report.contains("unpatched"), report);
	}

	@Test
	@DisplayName("the report says what the strip shows now, since the labels come from the new source")
	void reportsWhatTheStripShowsAfterPatching()
	{
		patched(1, "LCL", 1);
		console.state.put("/ch/1/$name", ScriptedWingClient.reading("/ch/1/$name", "Stage Kick"));

		String report = tools.setPatch(List.of(new PatchSetting(1, "A", 1)), false, null);

		assertTrue(report.contains("strip now shows \"Stage Kick\""), report);
	}

	@Test
	void dryRunTouchesNothing()
	{
		patched(1, "LCL", 1);

		String report = tools.setPatch(List.of(new PatchSetting(1, "A", 12)), true, null);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("LCL 1 -> A 12"), report);
	}

	@Test
	void acceptsGroupsInAnyCase()
	{
		patched(1, "LCL", 1);

		tools.setPatch(List.of(new PatchSetting(1, "lcl", 4)), false, null);

		assertTrue(console.writes.contains("/ch/1/in/conn/grp=LCL"), console.writes.toString());
	}

	@Test
	void refusesWhatTheConsoleDoesNotHave()
	{
		patched(1, "LCL", 1);

		ToolCallException thrown = assertThrows(ToolCallException.class,
			() -> tools.setPatch(List.of(new PatchSetting(1, "DANTE", 1)), false, null));
		assertTrue(thrown.getMessage().contains("LCL"), thrown.getMessage());

		assertThrows(ToolCallException.class,
			() -> tools.setPatch(List.of(new PatchSetting(1, "A", 99)), false, null),
			"the console describes inputs as 1-64");
		assertThrows(ToolCallException.class,
			() -> tools.setPatch(List.of(new PatchSetting(41, "A", 1)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setPatch(List.of(new PatchSetting(1, "A", null)), false, null));
		assertThrows(ToolCallException.class, () -> tools.setPatch(List.of(), false, null));
		assertEquals(List.of(), console.writes);
	}
}
