package net.herhoffer.wing.mcp.mutegroup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.ScriptedWingClient;
import net.herhoffer.wing.schema.SchemaCache;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

class MuteGroupToolsTest
{
	private ScriptedWingClient console;

	private MuteGroupTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new MuteGroupTools(new Desk(console, new SchemaCache(console)));
		for (int group = 1; group <= 8; group++)
		{
			console.state.put("/mgrp/" + group + "/name",
				ScriptedWingClient.reading("/mgrp/" + group + "/name", "MGRP." + group));
			console.putInt("/mgrp/" + group + "/mute", 0);
		}
		for (int channel = 1; channel <= 40; channel++)
		{
			console.state.put("/ch/" + channel + "/tags",
				ScriptedWingClient.reading("/ch/" + channel + "/tags", ""));
		}
	}

	private void tagged(int channel, String tags)
	{
		console.state.put("/ch/" + channel + "/tags",
			ScriptedWingClient.reading("/ch/" + channel + "/tags", tags));
	}

	@Test
	@DisplayName("membership is written to the channels, since that is where the console keeps it")
	void putsChannelsIntoAGroup()
	{
		tools.setMuteGroups(List.of(new MuteGroupSetting(1, "Band", List.of(1, 2, 3))), false, null);

		assertTrue(console.writes.contains("/mgrp/1/name=Band"), console.writes.toString());
		assertTrue(console.writes.contains("/ch/1/tags=#M1"), console.writes.toString());
		assertTrue(console.writes.contains("/ch/2/tags=#M1"), console.writes.toString());
		assertTrue(console.writes.contains("/ch/3/tags=#M1"), console.writes.toString());
	}

	@Test
	@DisplayName("a channel left off the list is taken out of the group")
	void removesChannelsThatAreNoLongerListed()
	{
		tagged(1, "#M1");
		tagged(2, "#M1");

		tools.setMuteGroups(List.of(new MuteGroupSetting(1, null, List.of(1))), false, null);

		assertTrue(console.writes.contains("/ch/2/tags="), console.writes.toString());
		assertTrue(console.writes.stream().noneMatch(w -> w.startsWith("/ch/1/tags")),
			"channel 1 was already right and should not be rewritten");
	}

	@Test
	@DisplayName("somebody else's tags survive a membership change")
	void keepsOtherTags()
	{
		tagged(1, "drums,#M2");

		tools.setMuteGroups(List.of(new MuteGroupSetting(1, null, List.of(1))), false, null);

		assertTrue(console.writes.contains("/ch/1/tags=drums,#M1,#M2"), console.writes.toString());
	}

	@Test
	@DisplayName("another group's membership is left alone")
	void touchesOnlyTheGroupsGiven()
	{
		tagged(5, "#M4");

		tools.setMuteGroups(List.of(new MuteGroupSetting(1, null, List.of(1))), false, null);

		assertTrue(console.writes.stream().noneMatch(w -> w.startsWith("/ch/5/tags")),
			console.writes.toString());
	}

	@Test
	void renamesWithoutTouchingMembership()
	{
		tagged(1, "#M1");

		tools.setMuteGroups(List.of(new MuteGroupSetting(1, "Band", null)), false, null);

		assertEquals(List.of("/mgrp/1/name=Band"), console.writes);
	}

	@Test
	void dryRunTouchesNothing()
	{
		String report = tools.setMuteGroups(List.of(new MuteGroupSetting(1, "Band", List.of(1))), true, null);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("would set"), report);
	}

	@Test
	void saysSoWhenEverythingIsAlreadyRight()
	{
		tagged(1, "#M1");
		console.state.put("/mgrp/1/name", ScriptedWingClient.reading("/mgrp/1/name", "Band"));

		String report = tools.setMuteGroups(List.of(new MuteGroupSetting(1, null, List.of(1))), false, null);

		assertTrue(report.contains("Nothing to change"), report);
	}

	@Test
	void mutesByNumber()
	{
		tagged(1, "#M1");

		String report = tools.muteGroup("1", true);

		assertTrue(console.writes.contains("/mgrp/1/mute=1"), console.writes.toString());
		assertTrue(report.contains("MUTED"), report);
		assertTrue(report.contains("ch 1"), report);
	}

	@Test
	@DisplayName("a group can be muted by the name it carries on the console")
	void mutesByName()
	{
		console.state.put("/mgrp/3/name", ScriptedWingClient.reading("/mgrp/3/name", "Support Act"));
		tagged(7, "#M3");

		tools.muteGroup("support act", true);

		assertTrue(console.writes.contains("/mgrp/3/mute=1"), console.writes.toString());
	}

	@Test
	@DisplayName("unmuting releases channels rather than silencing them")
	void saysWhatUnmutingDoes()
	{
		tagged(1, "#M1");

		assertTrue(tools.muteGroup("1", false).contains("releasing ch 1"));
	}

	@Test
	@DisplayName("muting an empty group says so, rather than looking like it did something")
	void warnsWhenTheGroupHasNoChannels()
	{
		assertTrue(tools.muteGroup("2", true).contains("no channels are in it"));
	}

	@Test
	void readsBackWhatIsSetUp()
	{
		console.state.put("/mgrp/1/name", ScriptedWingClient.reading("/mgrp/1/name", "Band"));
		console.putInt("/mgrp/1/mute", 1);
		tagged(1, "#M1");
		tagged(2, "#M1");

		String report = tools.readMuteGroups(null);

		assertTrue(report.contains("\"Band\""), report);
		assertTrue(report.contains("MUTED"), report);
		assertTrue(report.contains("ch 1, 2"), report);
	}

	@Test
	void saysSoWhenNoGroupIsUsed()
	{
		assertTrue(tools.readMuteGroups(null).contains("No mute group has any channels"));
	}

	@Test
	void refusesNonsense()
	{
		assertThrows(ToolCallException.class, () -> tools.setMuteGroups(List.of(), false, null));
		assertThrows(ToolCallException.class, () -> tools.setMuteGroups(null, false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setMuteGroups(List.of(new MuteGroupSetting(9, "x", null)), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setMuteGroups(List.of(new MuteGroupSetting(1, null, List.of(41))), false, null));
		assertThrows(ToolCallException.class,
			() -> tools.setMuteGroups(List.of(new MuteGroupSetting(1, null, null)), false, null));
		assertThrows(ToolCallException.class, () -> tools.muteGroup("Nobody", true));
		assertThrows(ToolCallException.class, () -> tools.muteGroup("", true));
		assertEquals(List.of(), console.writes);
	}
}
