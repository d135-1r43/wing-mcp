package net.herhoffer.wing.mcp.mutegroup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import net.herhoffer.wing.mcp.console.Change;
import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.Outcome;
import net.herhoffer.wing.mcp.console.Steps;
import net.herhoffer.wing.transport.WingValue;

import io.quarkiverse.mcp.server.Progress;
import io.quarkiverse.mcp.server.ProgressTracker;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.Tool.Annotations;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Mute groups: one button that silences a whole band, or the support act's
 * inputs.
 * <p>
 * Membership is written to each channel's tag string rather than to anything
 * under {@code /mgrp}, which is the only place the console records it. Tags are
 * shared with whatever else an operator writes there, so the other tags on a
 * channel are always preserved.
 */
@ApplicationScoped
public class MuteGroupTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	private static final int FIRST_GROUP = 1;

	private static final int LAST_GROUP = 8;

	private final Desk desk;

	@Inject
	public MuteGroupTools(Desk desk)
	{
		this.desk = desk;
	}

	@Tool(name = "read_mute_groups", annotations = @Annotations(title = "Read the mute groups", readOnlyHint = true, destructiveHint = false, idempotentHint = true), description = """
		Read the Behringer WING's eight mute groups: what each is called, which channels are in it, and \
		whether it is currently muted.

		Worth checking before a band plays. A mute group left engaged is a quiet way to lose channels — \
		the channels look fine on their own strips, and nothing on the surface says why they are silent.

		Reads only; changes nothing.""")
	public String readMuteGroups(Progress progress)
	{
		Map<Integer, Set<Integer>> members = membership(progress);
		List<String> rows = new ArrayList<>();
		for (int group = FIRST_GROUP; group <= LAST_GROUP; group++)
		{
			String name = desk.read(node(group) + "name").text();
			boolean muted = desk.read(node(group) + "mute").asInt() == 1;
			Set<Integer> channels = members.getOrDefault(group, Set.of());
			if (channels.isEmpty() && !muted)
			{
				continue;
			}
			rows.add("  %d %-16s %-9s %s".formatted(group, "\"" + name + "\"", muted ? "MUTED" : "open",
				channels.isEmpty() ? "no channels" : "ch " + join(channels)));
		}
		return rows.isEmpty() ? "No mute group has any channels in it, and none is muted."
			: "mute groups in use:%n%s".formatted(String.join("\n", rows));
	}

	@Tool(name = "mute_group", annotations = @Annotations(title = "Mute or unmute a group", destructiveHint = false, idempotentHint = true), description = """
		Mute or unmute one of the Behringer WING's eight mute groups — "mute the band".

		The group can be given by number, 1-8, or by the name it carries on the console. Muting silences \
		every channel in the group at once; it does not touch the channels' own mute buttons, so \
		unmuting the group puts everything back exactly as it was.

		This changes what an audience hears.""")
	public String muteGroup(
		@ToolArg(description = "Mute group number 1-8, or its name") String group,
		@ToolArg(description = "true to mute, false to unmute") boolean muted)
	{
		int number = resolve(group);
		String name = desk.read(node(number) + "name").text();
		desk.apply(List.of(Change.of(node(number) + "mute", WingValue.of(muted ? 1 : 0), "mute group", "")));

		Set<Integer> channels = membership(null).getOrDefault(number, Set.of());
		String covering = channels.isEmpty() ? " — but no channels are in it"
			: (muted ? ", silencing ch " : ", releasing ch ") + join(channels);
		return "mute group %d \"%s\" is now %s%s".formatted(number, name, muted ? "MUTED" : "open",
			covering);
	}

	@Tool(name = "set_mute_groups", annotations = @Annotations(title = "Set up mute groups", destructiveHint = false, idempotentHint = true), description = """
		Name the Behringer WING's mute groups and choose which channels are in them — "mute group 1 is \
		the band, channels 1 to 12".

		Groups are 1-8. The channels given are exactly who ends up in that group: a channel already in it \
		and not listed is taken out. Leave channels out entirely to rename a group without touching its \
		membership, and leave the name out to change membership without renaming.

		Membership is recorded in each channel's tag field, which it shares with any other tags an \
		operator has written there; those are preserved. This does not mute anything — use mute_group \
		for that.

		Use dry_run to see the plan first.""")
	public String setMuteGroups(
		@ToolArg(description = "Groups to set up: group number, optional name, optional list of channels") //
		List<MuteGroupSetting> groups,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun, Progress progress)
	{
		if (groups == null || groups.isEmpty())
		{
			throw new ToolCallException("Nothing to set up. Pass a list like "
				+ "[{\"group\":1,\"name\":\"Band\",\"channels\":[1,2,3]}]");
		}
		groups.forEach(MuteGroupTools::validate);

		List<Change> changes = new ArrayList<>();
		for (MuteGroupSetting group : groups)
		{
			if (group.name() != null)
			{
				changes.add(Change.of(node(group.group()) + "name", WingValue.of(group.name()), "name", ""));
			}
		}
		changes.addAll(membershipChanges(groups, progress));

		if (changes.isEmpty())
		{
			return "Nothing to change: every group already has that name and those channels.";
		}
		if (Boolean.TRUE.equals(dryRun))
		{
			return "would set:%n%s".formatted(changes.stream()
				.map(change -> "  " + change.address() + " = \"" + change.value() + "\"")
				.collect(Collectors.joining("\n")));
		}

		List<Outcome> outcomes = desk.apply(changes);
		String retried = outcomes.stream().anyMatch(outcome -> outcome.attempts() > 1)
			? " (a datagram was lost and resent)"
			: "";
		Map<Integer, Set<Integer>> after = membership(null);
		return "%s%n%s".formatted(groups.stream().map(group -> describe(group.group(), after)).collect(
			Collectors.joining("\n")), "changed " + outcomes.size() + " parameter(s)" + retried);
	}

	/**
	 * Works out the tag string each channel should carry.
	 * <p>
	 * Every channel's tags are read once, because membership of one group is
	 * written on the channels, not on the group: a channel leaving group 1 is
	 * an edit to that channel.
	 */
	private List<Change> membershipChanges(List<MuteGroupSetting> groups, Progress progress)
	{
		List<MuteGroupSetting> withMembership = groups.stream().filter(group -> group.channels() != null)
			.toList();
		if (withMembership.isEmpty())
		{
			return List.of();
		}

		ProgressTracker read = Steps.over(progress, LAST_CHANNEL, "channel");
		List<Change> changes = new ArrayList<>();
		for (int channel = FIRST_CHANNEL; channel <= LAST_CHANNEL; channel++)
		{
			Steps.advance(read);
			String tags = desk.read(tagsOf(channel)).text();
			Set<Integer> current = MuteGroupTags.groupsIn(tags);
			Set<Integer> wanted = new TreeSet<>(current);
			for (MuteGroupSetting group : withMembership)
			{
				if (group.channels().contains(channel))
				{
					wanted.add(group.group());
				}
				else
				{
					wanted.remove(group.group());
				}
			}
			if (!wanted.equals(current))
			{
				changes.add(Change.of(tagsOf(channel), WingValue.of(MuteGroupTags.forGroups(tags, wanted)),
					"ch " + channel + " tags", ""));
			}
		}
		return changes;
	}

	/** Which channels are in which group, read from the channels' tags. */
	private Map<Integer, Set<Integer>> membership(Progress progress)
	{
		ProgressTracker read = Steps.over(progress, LAST_CHANNEL, "channel");
		Map<Integer, Set<Integer>> members = new LinkedHashMap<>();
		for (int channel = FIRST_CHANNEL; channel <= LAST_CHANNEL; channel++)
		{
			Steps.advance(read);
			for (Integer group : MuteGroupTags.groupsIn(desk.read(tagsOf(channel)).text()))
			{
				members.computeIfAbsent(group, any -> new TreeSet<>()).add(channel);
			}
		}
		return members;
	}

	private String describe(int group, Map<Integer, Set<Integer>> members)
	{
		Set<Integer> channels = members.getOrDefault(group, Set.of());
		return "group %d \"%s\": %s".formatted(group, desk.read(node(group) + "name").text(),
			channels.isEmpty() ? "no channels" : "ch " + join(channels));
	}

	/** Accepts a number or the name the group carries on the console. */
	private int resolve(String group)
	{
		if (group == null || group.isBlank())
		{
			throw new ToolCallException("Which mute group? Give a number 1-8 or the name it has on the "
				+ "console; read_mute_groups lists them.");
		}
		try
		{
			int number = Integer.parseInt(group.trim());
			validateGroup(number);
			return number;
		}
		catch (NumberFormatException byName)
		{
			for (int number = FIRST_GROUP; number <= LAST_GROUP; number++)
			{
				if (desk.read(node(number) + "name").text().trim().equalsIgnoreCase(group.trim()))
				{
					return number;
				}
			}
			throw new ToolCallException("No mute group is called \"" + group
				+ "\". Use a number 1-8, or read_mute_groups to see what they are called.");
		}
	}

	private static String node(int group)
	{
		return "/mgrp/" + group + "/";
	}

	private static String tagsOf(int channel)
	{
		return "/ch/" + channel + "/tags";
	}

	private static String join(Set<Integer> channels)
	{
		return channels.stream().map(String::valueOf).collect(Collectors.joining(", "));
	}

	private static void validate(MuteGroupSetting group)
	{
		validateGroup(group.group());
		if (group.name() == null && group.channels() == null)
		{
			throw new ToolCallException("Mute group " + group.group()
				+ " has neither a name nor a channel list; there is nothing to do for it.");
		}
		if (group.channels() != null)
		{
			for (Integer channel : group.channels())
			{
				if (channel == null || channel < FIRST_CHANNEL || channel > LAST_CHANNEL)
				{
					throw new ToolCallException("Channel " + channel + " does not exist; channels are "
						+ FIRST_CHANNEL + "-" + LAST_CHANNEL + ".");
				}
			}
		}
	}

	private static void validateGroup(int group)
	{
		if (group < FIRST_GROUP || group > LAST_GROUP)
		{
			throw new ToolCallException("Mute group " + group + " does not exist; there are "
				+ FIRST_GROUP + "-" + LAST_GROUP + ".");
		}
	}
}
