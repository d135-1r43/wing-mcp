package net.herhoffer.wing.mcp.preamp;

import net.herhoffer.wing.mcp.console.Change;
import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.InputSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
 * Setting preamps: the part of a changeover that actually takes time.
 * <p>
 * Gain and 48V belong to the input, not the channel, so these write to
 * {@code /io/in/<grp>/<n>/g} and {@code /vph} — the same place a channel's name
 * comes from. Everything is read back, because the console both steps and
 * clamps gain and will happily accept a value it has no intention of using.
 */
@ApplicationScoped
public class PreampTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	/**
	 * Gain is stepped, so "landed" means within half a step, not exactly equal.
	 */
	private static final double TOLERANCE = 0.05;

	private static final int WRITE_ATTEMPTS = 3;

	private final Desk desk;

	@Inject
	public PreampTools(Desk desk)
	{
		this.desk = desk;
	}

	@Tool(name = "set_preamp", annotations = @Annotations(title = "Set preamp gain and 48V", destructiveHint = false, idempotentHint = true), description = """
		Set preamp gain and 48V phantom power on the Behringer WING's inputs, for a list of channels \
		at once — the part of a changeover that actually takes time.

		Gain is in dB. The console steps and clamps it: a WING Compact's local preamps move in 2.5 dB \
		between -2.5 and 45.0, and a stage box may differ, so ask for what you want and read what the \
		report says landed.

		48V CAN DAMAGE EQUIPMENT. Ribbon microphones and some unbalanced sources are harmed by \
		phantom power. Only switch it on for channels the operator has said carry condenser mics, \
		never as a blanket default, and leave phantom out entirely when unsure — omitting it leaves \
		each channel as it is.

		This does change audio: gain affects level everywhere the channel goes. It does not touch \
		faders, mutes or patching. Use dry_run to see the plan first.

		Settings are written to the input the channel is patched to, and every one is read back and \
		resent if a datagram was lost.""")
	public String setPreamp(
		@ToolArg(description = "Channels to set, each with gain in dB and/or phantom true/false") //
		List<PreampSetting> preamps,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun, Progress progress)
	{
		if (preamps == null || preamps.isEmpty())
		{
			throw new ToolCallException("Nothing to set. Pass a list like "
				+ "[{\"channel\":1,\"gain\":18.5,\"phantom\":true}]");
		}
		preamps.forEach(PreampTools::validate);

		// Check every write against the console before sending any of them: a
		// bad line late in the list
		// must not leave the earlier channels already changed.
		if (!Boolean.TRUE.equals(dryRun))
		{
			desk.check(preamps.stream().flatMap(preamp -> plannedChanges(preamp).stream()).toList());
		}

		List<String> report = new ArrayList<>(preamps.size());
		ProgressTracker done = Steps.over(progress, preamps.size(), "channel");
		for (PreampSetting preamp : preamps)
		{
			Steps.advance(done);
			report.add(Boolean.TRUE.equals(dryRun) ? plan(preamp) : apply(preamp));
		}
		return String.join("\n", report);
	}

	/** What this setting would write, for checking before anything is sent. */
	private List<Change> plannedChanges(PreampSetting preamp)
	{
		InputSource source = desk.sourceOf(preamp.channel());
		if (!source.isPatched())
		{
			return List.of();
		}
		List<Change> changes = new ArrayList<>(2);
		if (preamp.gain() != null)
		{
			changes.add(Change.of(source.address("g"), WingValue.of(preamp.gain().floatValue()), "gain",
				"dB"));
		}
		if (preamp.phantom() != null)
		{
			changes.add(Change.of(source.address("vph"), WingValue.of(preamp.phantom() ? 1 : 0), "48V", ""));
		}
		return changes;
	}

	private String plan(PreampSetting preamp)
	{
		InputSource source = desk.sourceOf(preamp.channel());
		if (!source.isPatched())
		{
			return "ch %d: nothing patched, so there is no preamp to set".formatted(preamp.channel());
		}
		List<String> changes = new ArrayList<>();
		if (preamp.gain() != null)
		{
			changes.add(String.format(Locale.ROOT, "gain %.1f dB", preamp.gain()));
		}
		if (preamp.phantom() != null)
		{
			changes.add("48V " + (preamp.phantom() ? "on" : "off"));
		}
		return "ch %d (%s): would set %s".formatted(preamp.channel(), source, String.join(", ", changes));
	}

	private String apply(PreampSetting preamp)
	{
		int channel = preamp.channel();
		InputSource source = desk.sourceOf(channel);
		if (!source.isPatched())
		{
			return "ch %d: nothing patched, so there is no preamp to set".formatted(channel);
		}

		double gain = 0;
		boolean phantom = false;
		for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++)
		{
			if (preamp.gain() != null)
			{
				desk.write(source.address("g"), WingValue.of(preamp.gain().floatValue()));
			}
			if (preamp.phantom() != null)
			{
				desk.write(source.address("vph"), WingValue.of(preamp.phantom() ? 1 : 0));
			}

			gain = desk.read(source.address("g")).asFloat();
			phantom = desk.read(source.address("vph")).asInt() == 1;

			boolean gainLanded = preamp.gain() == null || Math.abs(gain - preamp.gain()) < TOLERANCE;
			boolean phantomLanded = preamp.phantom() == null || phantom == preamp.phantom();
			if (gainLanded && phantomLanded)
			{
				return report(channel, source, gain, phantom, "");
			}
		}

		// Still not what was asked for. For 48V that is a failed write; for
		// gain it is almost always the
		// console's step grid, since three lost datagrams in a row is far less
		// likely than a snap.
		String note = "";
		if (preamp.phantom() != null && phantom != preamp.phantom())
		{
			note = " — 48V did not take after %d attempts".formatted(WRITE_ATTEMPTS);
		}
		else if (preamp.gain() != null)
		{
			note = String.format(Locale.ROOT, " — asked %.1f dB; the console settled on its nearest step",
				preamp.gain());
		}
		return report(channel, source, gain, phantom, note);
	}

	private static String report(int channel, InputSource source, double gain, boolean phantom, String note)
	{
		return String.format(Locale.ROOT, "ch %d (%s): gain %.1f dB, 48V %s%s", channel, source, gain,
			phantom ? "ON" : "off", note);
	}

	private static void validate(PreampSetting preamp)
	{
		if (preamp.channel() < FIRST_CHANNEL || preamp.channel() > LAST_CHANNEL)
		{
			throw new ToolCallException("Channel " + preamp.channel() + " does not exist; channels are "
				+ FIRST_CHANNEL + "-" + LAST_CHANNEL + ".");
		}
		if (preamp.gain() == null && preamp.phantom() == null)
		{
			throw new ToolCallException("Channel " + preamp.channel()
				+ " has neither a gain nor a phantom setting; there is nothing to do for it.");
		}
	}
}
