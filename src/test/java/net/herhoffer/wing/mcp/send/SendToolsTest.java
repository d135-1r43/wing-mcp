package net.herhoffer.wing.mcp.send;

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

class SendToolsTest
{
	private ScriptedWingClient console;

	private SendTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new SendTools(new Desk(console, new SchemaCache(console)));
	}

	private void send(int channel, int bus, boolean on, String level, String mode)
	{
		String node = "/ch/" + channel + "/send/" + bus + "/";
		console.putInt(node + "on", on ? 1 : 0);
		console.putFloat(node + "lvl", "-oo".equals(level) ? -144.0f : Float.parseFloat(level));
		console.state.put(node + "lvl", new net.herhoffer.wing.transport.WingReading(node + "lvl", level,
			net.herhoffer.wing.transport.WingValue.of("-oo".equals(level) ? -144.0f : Float.parseFloat(level)),
			0.0f));
		console.state.put(node + "mode", ScriptedWingClient.reading(node + "mode", mode));
		console.putFloat(node + "pan", 0.0f);
		console.describes(node.substring(0, node.length() - 1), "  on             int [0 .. 1]",
			"  lvl            fader [-oo .. 10.0 dB], 1024 steps", "  mode           list [PRE, POST, GRP]",
			"  pan            lin [-100 .. +100], 201 steps");
	}

	private void named(int channel, String name)
	{
		console.state.put("/ch/" + channel + "/$name",
			ScriptedWingClient.reading("/ch/" + channel + "/$name", name));
	}

	private void emptyDesk()
	{
		for (int channel = 1; channel <= 40; channel++)
		{
			named(channel, "");
		}
	}

	@Test
	@DisplayName("a wedge mix is several channels sent to one bus")
	void putsChannelsIntoAWedge()
	{
		send(1, 3, false, "-oo", "POST");
		send(2, 3, false, "-oo", "POST");

		String report = tools.setSends(List.of(new SendSetting(1, 3, -8.0, true, "PRE", null),
			new SendSetting(2, 3, -12.0, true, "PRE", null)), false, null);

		assertEquals(List.of("/ch/1/send/3/on=1", "/ch/1/send/3/mode=PRE", "/ch/1/send/3/lvl=-8.0",
			"/ch/2/send/3/on=1", "/ch/2/send/3/mode=PRE", "/ch/2/send/3/lvl=-12.0"), console.writes);
		assertTrue(report.contains("ch 1 -> bus 3"), report);
	}

	@Test
	@DisplayName("what is left out is left alone")
	void writesOnlyWhatWasAskedFor()
	{
		send(1, 3, true, "-8.0", "PRE");

		tools.setSends(List.of(new SendSetting(1, 3, -6.0, null, null, null)), false, null);

		assertEquals(List.of("/ch/1/send/3/lvl=-6.0"), console.writes);
	}

	@Test
	void readsWhatIsInAWedge()
	{
		emptyDesk();
		named(1, "Kick");
		named(2, "Snare");
		named(3, "HiHat");
		send(1, 3, true, "-8.0", "PRE");
		send(2, 3, true, "-12.0", "PRE");
		send(3, 3, false, "-oo", "PRE");

		String report = tools.readSends(3, false);

		assertTrue(report.contains("bus 3, from 2 of 3 named channels"), report);
		assertTrue(report.contains("\"Kick\""), report);
		assertTrue(report.contains("-8.0 dB"), report);
		assertTrue(!report.contains("HiHat"), report);
	}

	@Test
	void showsSwitchedOffSendsWhenAsked()
	{
		emptyDesk();
		named(3, "HiHat");
		send(3, 3, false, "-oo", "PRE");

		String report = tools.readSends(3, true);

		assertTrue(report.contains("HiHat"), report);
		assertTrue(report.contains("(off)"), report);
	}

	@Test
	void saysSoWhenNothingIsInTheWedge()
	{
		emptyDesk();
		named(1, "Kick");
		send(1, 3, false, "-oo", "PRE");

		assertTrue(tools.readSends(3, false).contains("Nothing is going to bus 3"));
	}

	@Test
	void dryRunTouchesNothing()
	{
		send(1, 3, false, "-oo", "POST");

		String report = tools.setSends(List.of(new SendSetting(1, 3, -8.0, true, "PRE", null)), true, null);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("would set"), report);
	}

	@Test
	void retriesALostWrite()
	{
		send(1, 3, false, "-oo", "POST");
		console.dropWrites = 1;

		String report = tools.setSends(List.of(new SendSetting(1, 3, null, true, null, null)), false, null);

		assertTrue(report.contains("a datagram was lost and resent"), report);
	}

	@Test
	void refusesWhatTheConsoleWouldClampOrRejects()
	{
		send(1, 3, false, "-oo", "POST");
		assertThrows(ToolCallException.class,
			() -> tools.setSends(List.of(new SendSetting(1, 3, 20.0, null, null, null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setSends(List.of(new SendSetting(1, 17, -8.0, null, null, null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setSends(List.of(new SendSetting(41, 3, -8.0, null, null, null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setSends(List.of(new SendSetting(1, 3, -8.0, null, "SIDEWAYS", null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setSends(List.of(new SendSetting(1, 3, null, null, null, null)), false, null));
		assertThrows(ToolCallException.class, () -> tools.setSends(List.of(), false, null));
		assertThrows(ToolCallException.class, () -> tools.readSends(0, false));
		assertEquals(List.of(), console.writes);
	}
}
