package net.herhoffer.wing.mcp.patch;

import net.herhoffer.wing.mcp.console.Change;
import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.InputSource;
import net.herhoffer.wing.mcp.console.Outcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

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
 * Patching: which socket feeds which channel.
 * <p>
 * Order matters here. The console applies each message the moment it arrives,
 * so the group is written before the socket number; the other way round would
 * briefly point a channel at socket 12 of whatever it was patched to before.
 */
@ApplicationScoped
public class PatchTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	private final Desk desk;

	@Inject
	public PatchTools(Desk desk)
	{
		this.desk = desk;
	}

	@Tool(name = "set_patch", annotations = @Annotations(title = "Patch channels to inputs", destructiveHint = false, idempotentHint = true), description = """
		Patch channels to inputs — "channels 1-8 come from stage box A, 9-16 local".

		Groups are LCL (the console's own sockets), A, B and C (AES50 stage boxes), SC \
		(StageConnect), AUX, USB, CRD and a few more; OFF unpatches a channel. Input numbers are 1-64 \
		within the group.

		This changes what each channel hears — the whole point — so it is worth reading back with \
		read_channels afterwards. It also changes what the strips show: a channel's name, colour and \
		icon come from the input it is patched to, so patching to a fresh socket shows that socket's \
		labels, not the ones that were there before. Label after patching, not before.

		Use dry_run to see the plan first.""")
	public String setPatch(
		@ToolArg(description = "Channels to patch: channel, group (LCL, A, B, C, SC, ... or OFF) and input number") //
		List<PatchSetting> patches,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun, Progress progress)
	{
		if (patches == null || patches.isEmpty())
		{
			throw new ToolCallException("Nothing to patch. Pass a list like "
				+ "[{\"channel\":1,\"group\":\"A\",\"input\":1}]");
		}
		patches.forEach(PatchTools::validate);

		// Check the whole call against the console before sending any of it.
		if (!Boolean.TRUE.equals(dryRun))
		{
			desk.check(patches.stream().flatMap(setting -> changesFor(setting).stream()).toList());
		}

		List<String> report = new ArrayList<>(patches.size());
		ProgressTracker done = Steps.over(progress, patches.size(), "channel");
		for (PatchSetting patch : patches)
		{
			Steps.advance(done);
			InputSource before = desk.sourceOf(patch.channel());
			List<Change> changes = changesFor(patch);
			if (Boolean.TRUE.equals(dryRun))
			{
				report.add("ch %d: %s -> %s".formatted(patch.channel(), before,
					describe(patch)));
				continue;
			}
			List<Outcome> outcomes = desk.apply(changes);
			InputSource after = desk.sourceOf(patch.channel());
			String retried = outcomes.stream().anyMatch(outcome -> outcome.attempts() > 1)
				? " (a datagram was lost and resent)"
				: "";
			String shows = after.isPatched()
				? ", strip now shows \"%s\"".formatted(desk.read("/ch/" + patch.channel() + "/$name").text())
				: "";
			report.add("ch %d: %s -> %s%s%s".formatted(patch.channel(), before, after, shows, retried));
		}
		return String.join("\n", report);
	}

	/**
	 * Group first, then socket. The console acts on each message as it arrives,
	 * so writing the number first would momentarily point the channel at that
	 * socket of the <em>old</em> group.
	 */
	private static List<Change> changesFor(PatchSetting patch)
	{
		String node = "/ch/" + patch.channel() + "/in/conn/";
		String group = patch.group().toUpperCase(Locale.ROOT);
		List<Change> changes = new ArrayList<>(2);
		changes.add(Change.of(node + "grp", WingValue.of(group), "group", ""));
		if (!"OFF".equals(group) && patch.input() != null)
		{
			changes.add(Change.of(node + "in", WingValue.of(patch.input()), "input", ""));
		}
		return changes;
	}

	private static String describe(PatchSetting patch)
	{
		String group = patch.group().toUpperCase(Locale.ROOT);
		return "OFF".equals(group) ? "unpatched" : group + " " + patch.input();
	}

	private static void validate(PatchSetting patch)
	{
		if (patch.channel() < FIRST_CHANNEL || patch.channel() > LAST_CHANNEL)
		{
			throw new ToolCallException("Channel " + patch.channel() + " does not exist; channels are "
				+ FIRST_CHANNEL + "-" + LAST_CHANNEL + ".");
		}
		if (patch.group() == null || patch.group().isBlank())
		{
			throw new ToolCallException("Channel " + patch.channel() + " needs an input group, e.g. LCL "
				+ "for the console's own sockets or A for an AES50 stage box. The console will say which "
				+ "groups it accepts if one is wrong.");
		}
		if (!"OFF".equalsIgnoreCase(patch.group()) && patch.input() == null)
		{
			throw new ToolCallException("Channel " + patch.channel() + " needs an input number for group "
				+ patch.group().toUpperCase(Locale.ROOT) + ".");
		}
	}
}
