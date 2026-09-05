package net.herhoffer.wing.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import net.herhoffer.wing.template.ChannelTemplate;
import net.herhoffer.wing.template.TemplateStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkiverse.mcp.server.ToolCallException;

class TemplateToolsTest
{
	@TempDir
	Path directory;

	private ScriptedWingClient console;

	private TemplateTools tools;

	private TemplateStore store;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		store = new TemplateStore(directory);
		ChannelTools channels = new ChannelTools();
		channels.wing = console;
		tools = new TemplateTools();
		tools.templates = store;
		tools.channels = channels;
	}

	/**
	 * A channel as the console reports it, with its strip mirroring the patched
	 * source.
	 */
	private void channel(int number, String group, int socket, String name, int colour, int icon)
	{
		String source = "/io/in/" + group + "/" + socket;
		console.state.put("/ch/" + number + "/in/conn/grp",
			ScriptedWingClient.reading("/ch/" + number + "/in/conn/grp", group));
		console.putInt("/ch/" + number + "/in/conn/in", socket);
		console.state.put(source + "/name", ScriptedWingClient.reading(source + "/name", name));
		console.putInt(source + "/col", colour);
		console.putInt(source + "/icon", icon);
		console.mirror("/ch/" + number + "/$name", source + "/name");
		console.mirror("/ch/" + number + "/$col", source + "/col");
		console.mirror("/ch/" + number + "/$icon", source + "/icon");
		console.state.put("/ch/" + number + "/fdr", ScriptedWingClient.reading("/ch/" + number + "/fdr", "-oo"));
		console.putInt("/ch/" + number + "/mute", 0);
	}

	private void emptyChannels(int from, int to)
	{
		for (int number = from; number <= to; number++)
		{
			channel(number, "LCL", number, "", 1, 0);
		}
	}

	@Test
	void savesTheNamedChannelsOnTheDesk()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 12);
		channel(2, "LCL", 2, "Snare", 9, 0);

		String report = tools.saveTemplate("rockband b");

		ChannelTemplate saved = store.load("rockband b");
		assertEquals(2, saved.channels().size());
		assertEquals(new ChannelTemplate.Channel(1, "Kick", 9, 12, "LCL 1"), saved.channels().get(0));
		assertTrue(report.contains("Saved"), report);
		assertTrue(report.contains("Kick, Snare"), report);
	}

	@Test
	@DisplayName("saving writes nothing to the console")
	void savingIsReadOnly()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);

		tools.saveTemplate("band");

		assertEquals(List.of(), console.writes);
	}

	@Test
	void refusesToSaveAnUnlabelledDesk()
	{
		emptyChannels(1, 40);

		ToolCallException thrown = assertThrows(ToolCallException.class, () -> tools.saveTemplate("band"));

		assertTrue(thrown.getMessage().contains("Label the channels first"), thrown.getMessage());
	}

	@Test
	void savingOverAnExistingTemplateSaysSo()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);
		tools.saveTemplate("band");

		assertTrue(tools.saveTemplate("band").contains("Replaced"));
	}

	@Test
	void appliesASavedListBackToTheDesk()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 12);
		channel(2, "LCL", 2, "Snare", 9, 0);
		tools.saveTemplate("rockband b");
		channel(1, "LCL", 1, "", 1, 0);
		channel(2, "LCL", 2, "", 1, 0);
		console.writes.clear();

		String report = tools.applyTemplate("rockband b", false);

		assertTrue(console.writes.contains("/io/in/LCL/1/name=Kick"), console.writes.toString());
		assertTrue(console.writes.contains("/io/in/LCL/1/col=9"), console.writes.toString());
		assertTrue(console.writes.contains("/io/in/LCL/1/icon=12"), console.writes.toString());
		assertTrue(report.contains("rockband b"), report);
		assertTrue(report.contains("Kick"), report);
	}

	@Test
	@DisplayName("applying never repatches, so nothing that makes sound moves")
	void applyingTouchesOnlyLabels()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);
		tools.saveTemplate("band");
		console.writes.clear();

		tools.applyTemplate("band", false);

		assertTrue(console.writes.stream().noneMatch(write -> write.contains("/conn/")), console.writes.toString());
		assertTrue(console.writes.stream().noneMatch(write -> write.contains("/fdr")), console.writes.toString());
		assertTrue(console.writes.stream().noneMatch(write -> write.contains("/mute")), console.writes.toString());
	}

	@Test
	void dryRunAppliesNothing()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);
		tools.saveTemplate("band");
		console.writes.clear();

		String report = tools.applyTemplate("band", true);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("would set"), report);
	}

	@Test
	@DisplayName("asking for a template that is not there says which ones are")
	void explainsAMissingTemplate()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);
		tools.saveTemplate("rockband b");

		ToolCallException thrown = assertThrows(ToolCallException.class,
			() -> tools.applyTemplate("rockband c", false));

		assertTrue(thrown.getMessage().contains("rockband b"), thrown.getMessage());
	}

	@Test
	void refusesTemplateNamesThatCouldEscapeTheDirectory()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);

		assertThrows(ToolCallException.class, () -> tools.saveTemplate("../escape"));
		assertThrows(ToolCallException.class, () -> tools.applyTemplate("/etc/passwd", false));
	}

	@Test
	void listsWhatHasBeenSaved()
	{
		emptyChannels(1, 40);
		channel(1, "LCL", 1, "Kick", 9, 0);
		tools.saveTemplate("rockband b");
		tools.saveTemplate("support act");

		String report = tools.listTemplates();

		assertTrue(report.contains("rockband b"), report);
		assertTrue(report.contains("support act"), report);
	}

	@Test
	void saysWhenNothingIsSavedYet()
	{
		assertTrue(tools.listTemplates().contains("No templates saved yet"));
	}
}
