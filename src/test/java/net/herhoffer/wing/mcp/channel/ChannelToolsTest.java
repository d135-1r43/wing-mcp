package net.herhoffer.wing.mcp.channel;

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

class ChannelToolsTest
{
	private ScriptedWingClient console;

	private ChannelTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new ChannelTools(new Desk(console, new SchemaCache(console)));
	}

	/**
	 * Wires up a channel patched to a source, the way a console with inputs
	 * connected looks.
	 */
	private void patch(int channel, String group, int socket)
	{
		console.state.put("/ch/" + channel + "/in/conn/grp",
			ScriptedWingClient.reading("/ch/" + channel + "/in/conn/grp", group));
		console.putInt("/ch/" + channel + "/in/conn/in", socket);
		console.state.put("/ch/" + channel + "/$name",
			ScriptedWingClient.reading("/ch/" + channel + "/$name", ""));
		console.putInt("/ch/" + channel + "/$col", 1);
	}

	/**
	 * The strip mirrors the source, so a source write shows up in $name and
	 * $col.
	 */
	private void linkStripToSource(int channel, String group, int socket)
	{
		String source = "/io/in/" + group + "/" + socket;
		console.state.put(source + "/name", ScriptedWingClient.reading(source + "/name", ""));
		console.state.put(source + "/col", ScriptedWingClient.reading(source + "/col", "1"));
		console.mirror("/ch/" + channel + "/$name", source + "/name");
		console.mirror("/ch/" + channel + "/$col", source + "/col");
		console.describes(source, "  col            int [1 .. 18]", "  name           string [16]",
			"  icon           int [0 .. 999]");
	}

	@Test
	@DisplayName("a name lands on the patched source, not on the channel")
	void labelsTheSource()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);

		String report = tools.labelChannels(List.of(new ChannelLabel(1, "Kick", null, null)), false, null);

		assertEquals(List.of("/io/in/LCL/1/name=Kick"), console.writes);
		assertTrue(report.contains("\"Kick\""), report);
	}

	@Test
	void labelsAWholeListInOneCall()
	{
		for (int channel = 1; channel <= 3; channel++)
		{
			patch(channel, "LCL", channel);
			linkStripToSource(channel, "LCL", channel);
		}

		String report = tools.labelChannels(List.of(new ChannelLabel(1, "Kick", "green", null),
			new ChannelLabel(2, "Snare", "green", null), new ChannelLabel(3, "HiHat", "green", null)), false, null);

		assertEquals(List.of("/io/in/LCL/1/name=Kick", "/io/in/LCL/1/col=5", "/io/in/LCL/2/name=Snare",
			"/io/in/LCL/2/col=5", "/io/in/LCL/3/name=HiHat", "/io/in/LCL/3/col=5"), console.writes);
		assertEquals(3, report.lines().count());
	}

	@Test
	@DisplayName("a source patched from a stage box is addressed in its own group")
	void followsTheChannelToWhereverItIsPatched()
	{
		patch(12, "A", 7);
		linkStripToSource(12, "A", 7);

		tools.labelChannels(List.of(new ChannelLabel(12, "Bass", null, null)), false, null);

		assertEquals(List.of("/io/in/A/7/name=Bass"), console.writes);
	}

	@Test
	@DisplayName("an unpatched channel is labelled on the channel and says so")
	void labelsUnpatchedChannelsOnTheChannelItself()
	{
		patch(9, "OFF", 0);
		console.state.put("/ch/9/name", ScriptedWingClient.reading("/ch/9/name", ""));
		console.putInt("/ch/9/col", 1);

		String report = tools.labelChannels(List.of(new ChannelLabel(9, "Spare", null, null)), false, null);

		assertEquals(List.of("/ch/9/name=Spare"), console.writes);
		assertTrue(report.contains("nothing patched"), report);
	}

	@Test
	@DisplayName("a label that did not reach the strip is reported, not glossed over")
	void reportsALabelThatDidNotLand()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);
		console.ignoreWrites = true;

		String report = tools.labelChannels(List.of(new ChannelLabel(1, "Kick", null, null)), false, null);

		assertTrue(report.contains("not taking the write"), report);
		assertEquals(3, console.writes.size(), "it should have retried before giving up");
	}

	@Test
	@DisplayName("the console truncates at 16 characters, and the read-back is compared against that")
	void comparesAgainstWhatTheConsoleWillKeep()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);

		String report = tools.labelChannels(
			List.of(new ChannelLabel(1, "A very long channel name", null, null)), false, null);

		assertTrue(!report.contains("not taking"), report);
	}

	@Test
	@DisplayName("a lost datagram is retried until the strip shows the label")
	void retriesAWriteThatDidNotArrive()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);
		console.dropWrites = 1;

		String report = tools.labelChannels(List.of(new ChannelLabel(1, "Kick", null, null)), false, null);

		assertTrue(report.contains("\"Kick\""), report);
		assertTrue(report.contains("took 2 attempts"), report);
	}

	@Test
	void dryRunTouchesNothing()
	{
		patch(1, "LCL", 1);

		String report = tools.labelChannels(List.of(new ChannelLabel(1, "Kick", "green", null)), true, null);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("would set /io/in/LCL/1/name = \"Kick\""), report);
		assertTrue(report.contains("green (5)"), report);
	}

	@Test
	@DisplayName("out-of-range colours are refused rather than sent, because the console clamps silently")
	void refusesValuesTheConsoleWouldSilentlyClamp()
	{
		ToolCallException thrown = assertThrows(ToolCallException.class,
			() -> tools.labelChannels(List.of(new ChannelLabel(1, "Kick", "puce", null)), false, null));

		assertTrue(thrown.getMessage().contains("9 red"), thrown.getMessage());
		assertEquals(List.of(), console.writes);
	}

	@Test
	@DisplayName("a colour can be named or given as its index")
	void acceptsColoursByNameOrIndex()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);
		patch(2, "LCL", 2);
		linkStripToSource(2, "LCL", 2);

		tools.labelChannels(List.of(new ChannelLabel(1, "Kick", "red", null),
			new ChannelLabel(2, "Snare", "9", null)), false, null);

		assertTrue(console.writes.contains("/io/in/LCL/1/col=9"), console.writes.toString());
		assertTrue(console.writes.contains("/io/in/LCL/2/col=9"), console.writes.toString());
	}

	@Test
	@DisplayName("colour names are reported back, not bare indices")
	void reportsColoursByName()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);

		String report = tools.labelChannels(List.of(new ChannelLabel(1, "Kick", "light blue", null)), false, null);

		assertTrue(report.contains("sky (14)"), report);
	}

	@Test
	void refusesChannelsAndIconsOutOfRange()
	{
		assertThrows(ToolCallException.class,
			() -> tools.labelChannels(List.of(new ChannelLabel(41, "Kick", null, null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.labelChannels(List.of(new ChannelLabel(0, "Kick", null, null)), false, null));
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);
		assertThrows(ToolCallException.class,
			() -> tools.labelChannels(List.of(new ChannelLabel(1, "Kick", null, 1000)), false, null),
			"the console describes icons as 0-999");
	}

	@Test
	@DisplayName("the whole list is validated before anything is written")
	void validatesTheWholeListFirst()
	{
		patch(1, "LCL", 1);
		linkStripToSource(1, "LCL", 1);

		assertThrows(ToolCallException.class, () -> tools.labelChannels(
			List.of(new ChannelLabel(1, "Kick", null, null), new ChannelLabel(99, "Snare", null, null)),
			false, null));

		assertEquals(List.of(), console.writes, "a bad line must not leave the desk half-labelled");
	}

	/**
	 * A channel as the console reports it: patched, named, coloured, with a
	 * fader and a mute.
	 */
	private void channelInUse(int channel, String group, int socket, String name, int colour, String fader,
		int mute)
	{
		patch(channel, group, socket);
		console.state.put("/ch/" + channel + "/$name",
			ScriptedWingClient.reading("/ch/" + channel + "/$name", name));
		console.putInt("/ch/" + channel + "/$col", colour);
		console.putInt("/ch/" + channel + "/$icon", 0);
		console.state.put("/ch/" + channel + "/fdr",
			ScriptedWingClient.reading("/ch/" + channel + "/fdr", fader));
		console.putInt("/ch/" + channel + "/mute", mute);
		console.putFloat("/io/in/" + group + "/" + socket + "/g", 0.0f);
		console.putInt("/io/in/" + group + "/" + socket + "/vph", 0);
	}

	@Test
	@DisplayName("the input list reports what each strip shows, not the per-channel override")
	void readsTheInputList()
	{
		channelInUse(1, "LCL", 1, "Kick", 9, "-10.5", 0);
		channelInUse(2, "LCL", 2, "Snare", 9, "-oo", 1);

		String report = tools.readChannels(1, 2, false, null);

		assertTrue(report.contains("2 of 2 channels named"), report);
		assertTrue(report.contains("LCL 1"), report);
		assertTrue(report.contains("\"Kick\""), report);
		assertTrue(report.contains("red (9)"), report);
		assertTrue(report.contains("-10.5 dB"), report);
		assertTrue(report.contains("MUTED"), report);
	}

	@Test
	@DisplayName("unnamed channels are left out, because a WING patches every channel by default")
	void skipsUnnamedChannelsEvenWhenTheyArePatched()
	{
		channelInUse(1, "LCL", 1, "Kick", 9, "-10.5", 0);
		channelInUse(2, "LCL", 2, "", 1, "-oo", 0);

		String report = tools.readChannels(1, 2, false, null);

		assertTrue(report.contains("1 of 2 channels named"), report);
		assertTrue(!report.contains("ch  2"), report);
		assertTrue(report.contains("1 unnamed channel(s) not listed"), report);
	}

	@Test
	void showsEmptyChannelsWhenAsked()
	{
		channelInUse(1, "OFF", 0, "", 1, "-oo", 0);

		String report = tools.readChannels(1, 1, true, null);

		assertTrue(report.contains("ch  1"), report);
	}

	@Test
	@DisplayName("an unpatched but named channel still belongs in the list")
	void keepsNamedChannelsWithNothingPatched()
	{
		channelInUse(7, "OFF", 0, "Spare", 1, "-oo", 0);

		String report = tools.readChannels(7, 7, false, null);

		assertTrue(report.contains("\"Spare\""), report);
		assertTrue(report.contains("1 of 1"), report);
	}

	@Test
	void saysSoWhenTheWholeRangeIsEmpty()
	{
		channelInUse(1, "OFF", 0, "", 1, "-oo", 0);

		assertTrue(tools.readChannels(1, 1, false, null).contains("No channels are named"));
	}

	@Test
	void answersAboutASingleChannel()
	{
		channelInUse(12, "A", 7, "Lead Vox", 12, "-3.0", 0);

		String report = tools.readChannels(12, 12, false, null);

		assertTrue(report.contains("A 7"), report);
		assertTrue(report.contains("magenta (12)"), report);
	}

	@Test
	void defaultsToTheWholeDesk()
	{
		for (int channel = 1; channel <= 40; channel++)
		{
			channelInUse(channel, "OFF", 0, "", 1, "-oo", 0);
		}
		channelInUse(40, "LCL", 16, "Talkback", 1, "-oo", 0);

		String report = tools.readChannels(null, null, false, null);

		assertTrue(report.contains("1 of 40 channels named"), report);
		assertTrue(report.contains("\"Talkback\""), report);
	}

	@Test
	void refusesRangesOutsideTheDesk()
	{
		assertThrows(ToolCallException.class, () -> tools.readChannels(0, 5, false, null));
		assertThrows(ToolCallException.class, () -> tools.readChannels(1, 41, false, null));
		assertThrows(ToolCallException.class, () -> tools.readChannels(10, 5, false, null));
	}

	@Test
	void refusesAnEmptyList()
	{
		assertThrows(ToolCallException.class, () -> tools.labelChannels(List.of(), false, null));
		assertThrows(ToolCallException.class, () -> tools.labelChannels(null, false, null));
	}
}
