package net.herhoffer.wing.mcp.channel;

import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.InputSource;
import net.herhoffer.wing.mcp.console.WingColour;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import net.herhoffer.wing.schema.ParameterDescription;
import net.herhoffer.wing.transport.WingValue;

import net.herhoffer.wing.mcp.console.Steps;

import io.quarkiverse.mcp.server.Progress;
import io.quarkiverse.mcp.server.ProgressTracker;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.Tool.Annotations;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Labelling a channel list — the first thing anyone does at a changeover.
 * <p>
 * Writes go to each channel's patched <em>source</em>, because that is what the
 * surface strip shows (spec C12/C13), and every channel is confirmed by reading
 * back the console's own {@code /ch/N/$name}, which is the field the strip
 * actually renders. A write that lands somewhere invisible is not a success.
 */
@ApplicationScoped
public class ChannelTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	/**
	 * How many times to write a label before giving up. Writes are
	 * fire-and-forget over UDP and are genuinely lost now and then — labelling
	 * eight channels dropped two on one run here — so the read-back drives a
	 * retry rather than just a complaint. The writes are idempotent, so
	 * resending is free.
	 */
	private static final int WRITE_ATTEMPTS = 3;

	private final Desk desk;

	@Inject
	public ChannelTools(Desk desk)
	{
		this.desk = desk;
	}

	@Tool(name = "label_channels", annotations = @Annotations(title = "Label channels", destructiveHint = false, idempotentHint = true), description = """
		Name and colour a list of input channels on the Behringer WING — the labelling pass of a \
		changeover. Takes the whole list at once: "channels 1-8 are Kick, Snare, HiHat, Tom 1, Tom 2, \
		OH L, OH R, Bass".

		Names go onto each channel's patched input source, which is what the console's scribble strip \
		actually displays, so the labels show up on the surface. A channel with nothing patched is \
		labelled on the channel itself and reported as unpatched.

		Colours can be named — red, blue, green, yellow, orange, purple, cyan, lime, pink, magenta, \
		salmon, azure, gold, sky, tangerine, mint, rose, white — or given as the index 1-18.

		Icons are 0-999, and icon 0 removes the icon altogether, which makes the name render larger on \
		the strip; that is usually what a busy desk wants. Leave a colour or icon out to keep what is \
		there. Names are truncated by the console at 16 characters.

		Changes nothing that makes sound — no gain, no fader, no mute, no patching. Every channel is \
		read back afterwards and reported with what the console actually shows, so anything that did \
		not land is visible. Use dry_run to see the plan without touching the desk.

		Labels live in the console's working state: they survive until a scene is recalled over them, \
		and need SAVE pressed on the console to persist.""")
	public String labelChannels(
		@ToolArg(description = "The channel list: channel number, name, and optional color (1-18) and icon (0-999)") //
		List<ChannelLabel> labels,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun, Progress progress)
	{
		if (labels == null || labels.isEmpty())
		{
			throw new ToolCallException("Nothing to label. Pass a list like "
				+ "[{\"channel\":1,\"name\":\"Kick\",\"color\":3}]");
		}
		labels.forEach(ChannelTools::validate);

		ProgressTracker labelled = Steps.over(progress, labels.size(), "channel");
		List<String> report = new ArrayList<>(labels.size());
		for (ChannelLabel label : labels)
		{
			Steps.advance(labelled);
			report.add(Boolean.TRUE.equals(dryRun) ? plan(label) : apply(label));
		}
		return String.join("\n", report);
	}

	@Tool(name = "read_channels", annotations = @Annotations(title = "Read the input list", readOnlyHint = true, destructiveHint = false, idempotentHint = true), description = """
		Read what is actually on the Behringer WING's input channels: what is patched, what each strip \
		is called and coloured, where its fader sits, its preamp gain and 48V, and whether it is muted.

		Answers "read me the input list", "what's patched to channel 12?" and "is anything muted?" \
		without walking to the console. Reads only — it changes nothing.

		Defaults to channels 1-40 and skips channels with nothing patched and no name, so the answer is \
		the input list rather than forty mostly-empty rows. Pass include_empty to see them all, or a \
		from/to range to look at one channel or one block.

		Names and colours reported are what the strips actually display, which is the linked source's \
		name when a channel is linked (the normal case), not any per-channel override.""")
	public String readChannels(
		@ToolArg(description = "First channel to read, 1-40; defaults to 1", required = false) Integer from,
		@ToolArg(description = "Last channel to read, 1-40; defaults to 40", required = false) Integer to,
		@ToolArg(description = "List unnamed channels too, not just the input list", required = false) //
		Boolean includeEmpty, Progress progress)
	{
		int first = from == null ? FIRST_CHANNEL : from;
		int last = to == null ? LAST_CHANNEL : to;
		if (first < FIRST_CHANNEL || last > LAST_CHANNEL || first > last)
		{
			throw new ToolCallException("Channels are " + FIRST_CHANNEL + "-" + LAST_CHANNEL + " and the "
				+ "range must not run backwards; got " + first + "-" + last + ".");
		}

		List<ChannelState> channels = read(first, last, Boolean.TRUE.equals(includeEmpty), progress);
		int inspected = last - first + 1;
		int skipped = inspected - channels.size();

		if (channels.isEmpty())
		{
			return "No channels are named in %d-%d. Ask again with include_empty to see them anyway."
				.formatted(first, last);
		}
		String rows = channels.stream().map(ChannelTools::describeChannel).collect(Collectors.joining("\n"));
		String footer = skipped == 0 ? ""
			: "%n%d unnamed channel(s) not listed; ask with include_empty to see them.".formatted(skipped);
		return "%d of %d channels named:%n%s%s".formatted(channels.size(), inspected, rows, footer);
	}

	/**
	 * Reads a range of channels as data.
	 * <p>
	 * The name is fetched first so an unnamed channel — which a WING has plenty
	 * of, since every channel ships patched to an input — costs one round trip
	 * instead of six.
	 */
	List<ChannelState> read(int first, int last, boolean includeUnnamed, Progress progress)
	{
		// Reading the whole desk is a few seconds of round trips. Say where it
		// has got to rather than
		// going quiet, when the client asked to be told.
		ProgressTracker walked = Steps.over(progress, last - first + 1, "channel");

		List<ChannelState> channels = new ArrayList<>();
		for (int channel = first; channel <= last; channel++)
		{
			Steps.advance(walked);
			String name = desk.read("/ch/" + channel + "/$name").text();
			if (name.isBlank() && !includeUnnamed)
			{
				continue;
			}
			InputSource source = desk.sourceOf(channel);
			channels.add(new ChannelState(channel, source, name, desk.read("/ch/" + channel + "/$col").asInt(),
				desk.read("/ch/" + channel + "/$icon").asInt(), desk.read("/ch/" + channel + "/fdr").text(),
				desk.read("/ch/" + channel + "/mute").asInt() == 1,
				source.isPatched() ? (double)desk.read(source.address("g")).asFloat() : null,
				source.isPatched() ? desk.read(source.address("vph")).asInt() == 1 : null));
		}
		return channels;
	}

	private static String describeChannel(ChannelState channel)
	{
		String gain = channel.gain() == null ? "" : String.format(Locale.ROOT, "  gain %5.1f dB", channel.gain());
		String phantom = Boolean.TRUE.equals(channel.phantom()) ? "  48V" : "";
		return "ch %2d  %-8s %-18s %-14s %6s%s%s%s".formatted(channel.channel(),
			channel.source().isPatched() ? channel.source() : "-", "\"" + channel.name() + "\"",
			describe(channel.colour()), "-oo".equals(channel.fader()) ? "-oo" : channel.fader() + " dB", gain,
			phantom, channel.muted() ? "  MUTED" : "");
	}

	private String plan(ChannelLabel label)
	{
		InputSource source = desk.sourceOf(label.channel());
		String target = source.isPatched() ? source.address("name") : "/ch/" + label.channel() + "/name";
		StringBuilder line = new StringBuilder(
			"ch %d (%s): would set %s = \"%s\"".formatted(label.channel(), source, target, label.name()));
		if (label.color() != null)
		{
			line.append(", colour ").append(describe(WingColour.index(label.color())));
		}
		if (label.icon() != null)
		{
			line.append(", icon ").append(label.icon());
		}
		return line.toString();
	}

	private String apply(ChannelLabel label)
	{
		int channel = label.channel();
		InputSource source = desk.sourceOf(channel);

		// An unpatched channel has no source to label, so fall back to the
		// channel's own fields, and
		// verify there too — $name mirrors the source and would never show it.
		boolean patched = source.isPatched();
		String namePath = patched ? source.address("name") : "/ch/" + channel + "/name";
		String colourPath = patched ? source.address("col") : "/ch/" + channel + "/col";
		String iconPath = patched ? source.address("icon") : "/ch/" + channel + "/icon";
		String shownNamePath = patched ? "/ch/" + channel + "/$name" : namePath;
		String shownColourPath = patched ? "/ch/" + channel + "/$col" : colourPath;

		String wanted = truncated(namePath, label.name());
		String shownName = "";
		String shownColour = "";

		for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++)
		{
			desk.write(namePath, WingValue.of(label.name()));
			Integer colour = label.color() == null ? null : WingColour.index(label.color());
			if (colour != null)
			{
				desk.write(colourPath, WingValue.of(colour));
			}
			if (label.icon() != null)
			{
				desk.write(iconPath, WingValue.of(label.icon()));
			}

			shownName = desk.read(shownNamePath).text();
			shownColour = desk.read(shownColourPath).text();

			if (landed(shownName, wanted, shownColour, colour))
			{
				String line = "ch %d (%s): \"%s\", %s".formatted(channel, source, shownName,
					describe(shownColour));
				if (attempt > 1)
				{
					line += " (took %d attempts; a datagram was lost)".formatted(attempt);
				}
				return patched ? line
					: line + " — nothing patched, so this labelled the channel itself; it stays hidden "
						+ "while the strip is linked to a source";
			}
		}

		return "ch %d (%s): still shows \"%s\", %s after %d attempts — expected \"%s\". The console is not taking the write."
			.formatted(channel, source, shownName, describe(shownColour), WRITE_ATTEMPTS, wanted);
	}

	/** Renders a colour the way an engineer reads it: "red (9)". */
	private static String describe(Object colour)
	{
		try
		{
			int index = Integer.parseInt(colour.toString().trim());
			return WingColour.nameOf(index) + " (" + index + ")";
		}
		catch (NumberFormatException notAnIndex)
		{
			return "colour " + colour;
		}
	}

	private static boolean landed(String shownName, String wantedName, String shownColour, Integer wantedColour)
	{
		return shownName.equals(wantedName)
			&& (wantedColour == null || shownColour.equals(Integer.toString(wantedColour)));
	}

	private static void validate(ChannelLabel label)
	{
		if (label.channel() < FIRST_CHANNEL || label.channel() > LAST_CHANNEL)
		{
			throw new ToolCallException("Channel " + label.channel() + " does not exist; channels are "
				+ FIRST_CHANNEL + "-" + LAST_CHANNEL + ".");
		}
		if (label.name() == null)
		{
			throw new ToolCallException("Channel " + label.channel() + " has no name. Pass an empty string "
				+ "to clear a label.");
		}
		if (label.color() != null && WingColour.index(label.color()) == null)
		{
			throw new ToolCallException("\"" + label.color() + "\" is not a WING colour for channel "
				+ label.channel() + ". Use a name or an index: " + WingColour.allNames() + ". "
				+ "The console silently clamps out-of-range values, so this is refused rather than sent.");
		}
	}

	/**
	 * What the console will keep of a name, so the read-back can be compared
	 * honestly.
	 */
	private String truncated(String address, String name)
	{
		int limit = desk.describe(address).flatMap(ParameterDescription::maxLength).orElse(name.length());
		return name.length() <= limit ? name : name.substring(0, limit);
	}
}
