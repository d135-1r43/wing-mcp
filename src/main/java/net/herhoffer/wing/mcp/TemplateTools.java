package net.herhoffer.wing.mcp;

import java.time.Instant;
import java.util.List;

import net.herhoffer.wing.template.ChannelTemplate;
import net.herhoffer.wing.template.TemplateException;
import net.herhoffer.wing.template.TemplateStore;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Band templates: capture the input list that is on the desk, and put it back
 * later.
 * <p>
 * These exist because the console cannot be asked to save a scene remotely
 * (spec C4), so the "set it up the way it was last time" part of a changeover
 * has to be held here. Applying one goes through the same verified, retrying
 * path as {@code label_channels} — a template of forty channels is exactly
 * where a lost datagram would otherwise go unnoticed.
 */
@ApplicationScoped
public class TemplateTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	@Inject
	TemplateStore templates;

	@Inject
	ChannelTools channels;

	@Tool(name = "save_template", description = """
		Save the input list currently on the Behringer WING under a name, so it can be put back later \
		— "save this as Rockband B".

		Captures every named channel: its name, colour and icon, plus the input it is patched to for \
		reference. Reads only; the console is not changed.

		Templates are JSON files on the machine running this server, not console scenes — the remote \
		protocol cannot save a scene. Saving again under the same name overwrites it.""")
	public String saveTemplate(
		@ToolArg(description = "What to call it, e.g. \"rockband b\"; letters, digits, spaces, - and _") //
		String name)
	{
		List<ChannelState> desk = channels.read(FIRST_CHANNEL, LAST_CHANNEL, false);
		if (desk.isEmpty())
		{
			throw new ToolCallException("Nothing to save: no channel on the desk has a name. "
				+ "Label the channels first, then save.");
		}

		boolean overwrites = exists(name);
		ChannelTemplate template = new ChannelTemplate(name, Instant.now(),
			desk.stream().map(TemplateTools::toEntry).toList());
		store(template);

		return "%s \"%s\" with %d channel(s): %s.%nStored in %s".formatted(overwrites ? "Replaced" : "Saved",
			name, template.channels().size(), summarise(template), templates.directory());
	}

	@Tool(name = "apply_template", description = """
		Put a saved input list back on the Behringer WING — "set up for Rockband B".

		Writes each channel's name, colour and icon, then reads back what the strip actually shows and \
		resends anything a lost datagram ate. Changes nothing that makes sound: no gain, no fader, no \
		mute, and no repatching — the input each channel is patched to is left exactly as it is.

		Use dry_run to see what would change before touching the desk.

		The labels live in the console's working state: they survive until a scene is recalled over \
		them, and need SAVE pressed on the console to persist.""")
	public String applyTemplate(@ToolArg(description = "Which template to apply") String name,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun)
	{
		ChannelTemplate template = load(name);
		List<ChannelLabel> labels = template.channels().stream()
			.map(channel -> new ChannelLabel(channel.channel(), channel.name(),
				Integer.toString(channel.colour()), channel.icon()))
			.toList();

		String report = channels.labelChannels(labels, dryRun);
		return "\"%s\", saved %s, %d channel(s):%n%s".formatted(template.name(), template.savedAt(),
			labels.size(), report);
	}

	@Tool(name = "list_templates", description = """
		List the band templates saved on this machine, so one can be applied by name.""")
	public String listTemplates()
	{
		List<String> saved = templates.names();
		if (saved.isEmpty())
		{
			return "No templates saved yet. Label the desk, then say \"save this as <name>\". "
				+ "They will be kept in " + templates.directory() + ".";
		}
		return "%d template(s) in %s:%n%s".formatted(saved.size(), templates.directory(),
			String.join("\n", saved));
	}

	private static ChannelTemplate.Channel toEntry(ChannelState channel)
	{
		return new ChannelTemplate.Channel(channel.channel(), channel.name(), channel.colour(),
			channel.icon(), channel.source().toString());
	}

	/**
	 * The first few names, so the report says what was captured rather than
	 * just how many.
	 */
	private static String summarise(ChannelTemplate template)
	{
		List<String> names = template.channels().stream().map(ChannelTemplate.Channel::name).toList();
		return names.size() <= 6 ? String.join(", ", names)
			: String.join(", ", names.subList(0, 6)) + " and " + (names.size() - 6) + " more";
	}

	private boolean exists(String name)
	{
		try
		{
			return templates.exists(name);
		}
		catch (TemplateException e)
		{
			throw new ToolCallException(e.getMessage(), e);
		}
	}

	private void store(ChannelTemplate template)
	{
		try
		{
			templates.save(template);
		}
		catch (TemplateException e)
		{
			throw new ToolCallException(e.getMessage(), e);
		}
	}

	private ChannelTemplate load(String name)
	{
		try
		{
			return templates.load(name);
		}
		catch (TemplateException e)
		{
			throw new ToolCallException(e.getMessage(), e);
		}
	}
}
