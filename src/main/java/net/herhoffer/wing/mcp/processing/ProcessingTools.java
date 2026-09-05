package net.herhoffer.wing.mcp.processing;

import net.herhoffer.wing.mcp.console.Change;
import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.mcp.console.Outcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import net.herhoffer.wing.transport.WingValue;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Filters, EQ and compression — laying in a starting point, not mixing.
 * <p>
 * These tools hold no opinions about what a vocal or a kick drum wants: they
 * expose the console's parameters and report exactly what landed. The judgement
 * comes from whoever is calling them, which is the point — a stored "vocal
 * preset" here would be a worse, frozen copy of what the console's own library
 * already does.
 * <p>
 * Everything is per-channel-list, verified and retried like the rest, because
 * the console snaps frequencies to a log grid and picks the nearest of its
 * fixed ratios. What the report says is what the desk is actually doing.
 */
@ApplicationScoped
public class ProcessingTools
{
	private static final int FIRST_CHANNEL = 1;

	private static final int LAST_CHANNEL = 40;

	/**
	 * Ranges as this console describes them; a node request with "?" is where
	 * these come from.
	 */
	private static final double LOW_CUT_MIN_HZ = 20.0;

	private static final double LOW_CUT_MAX_HZ = 2000.0;

	private static final double HIGH_CUT_MIN_HZ = 50.0;

	private static final double HIGH_CUT_MAX_HZ = 20000.0;

	private static final double EQ_MIN_HZ = 20.0;

	private static final double EQ_MAX_HZ = 20000.0;

	private static final double EQ_MIN_GAIN = -15.0;

	private static final double EQ_MAX_GAIN = 15.0;

	private static final double EQ_MIN_Q = 0.44;

	private static final double EQ_MAX_Q = 10.0;

	/** The console's band names mapped to the address prefixes it uses. */
	private static final Map<String, String> BANDS = Map.of("low", "l", "1", "1", "2", "2", "3", "3", "4",
		"4", "high", "h");

	private static final List<String> SHELVABLE = List.of("low", "high");

	/** The compressor offers these ratios and nothing between them. */
	private static final List<Double> RATIOS = List.of(1.1, 1.2, 1.3, 1.5, 1.7, 2.0, 2.5, 3.0, 3.5, 4.0, 5.0,
		6.0, 8.0, 10.0, 20.0, 50.0, 100.0);

	private final Desk desk;

	@Inject
	public ProcessingTools(Desk desk)
	{
		this.desk = desk;
	}

	@Tool(name = "set_filters", description = """
		Set the low-cut and high-cut filters on a list of channels — "high-pass everything except kick \
		and bass at 80".

		The most useful starting point on any desk: a low cut around 80-120 Hz on vocals, guitars and \
		most sources, higher on thin sources, off on kick and bass. Frequencies are in Hz; the low cut \
		runs 20-2000 and the high cut 50-20000. The console snaps to its own log grid, so ask for 80 \
		and it will report the 80.2 it actually uses.

		Switching a filter on changes what is heard. Nothing else is touched: not gain, not EQ, not \
		fader. Omit a field to leave it as it is, and use dry_run to see the plan first.""")
	public String setFilters(
		@ToolArg(description = "Channels with low_cut/low_cut_hz and/or high_cut/high_cut_hz") //
		List<FilterSetting> filters,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun)
	{
		require(filters != null && !filters.isEmpty(), "Nothing to set. Pass a list like "
			+ "[{\"channel\":12,\"lowCut\":true,\"lowCutHz\":100}]");
		filters.forEach(ProcessingTools::validate);
		return run(filters, ProcessingTools::changesFor, FilterSetting::channel, dryRun);
	}

	@Tool(name = "set_eq", description = """
		Set the six-band parametric EQ on a list of channels — a starting curve, not a mix.

		Bands are named low, 1, 2, 3, 4 and high. Each takes a gain in dB (-15 to +15), a frequency in \
		Hz (20-20000) and a Q (0.44-10). The low and high bands can also be a shelf: shape PEQ or SHV. \
		Bands not listed are left alone, so a single band can be nudged without disturbing the rest.

		Set on to engage the EQ; a curve written while the EQ is bypassed changes nothing audible until \
		it is.

		The console snaps frequencies to a log grid and reports them in its own notation — 1000 Hz \
		reads back as 1k00 — so the report shows what it actually settled on.""")
	public String setEq(
		@ToolArg(description = "Channels, each with on and/or a list of bands to change") //
		List<EqSetting> eqs,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun)
	{
		require(eqs != null && !eqs.isEmpty(), "Nothing to set. Pass a list like [{\"channel\":12,"
			+ "\"on\":true,\"bands\":[{\"band\":\"1\",\"gainDb\":-3,\"frequencyHz\":400,\"q\":2}]}]");
		eqs.forEach(ProcessingTools::validate);
		return run(eqs, ProcessingTools::changesFor, EqSetting::channel, dryRun);
	}

	@Tool(name = "set_compressor", description = """
		Set the compressor on a list of channels — threshold, ratio, attack, release, makeup gain and \
		which emulation to use.

		Threshold is -60 to 0 dB, attack 0-120 ms, release 4-4000 ms, makeup -6 to +12 dB. Ratio is \
		chosen from the console's fixed set (1.1, 1.2, 1.3, 1.5, 1.7, 2, 2.5, 3, 3.5, 4, 5, 6, 8, 10, \
		20, 50, 100) — ask for anything else and the nearest one is used, which the report will say.

		Models include COMP, LA, 76LA, RED3, E88C, WARM, LMT and others; leave the model out to keep \
		whatever is loaded.

		Set on to engage it. Compression changes what is heard; nothing else here is touched.""")
	public String setCompressor(
		@ToolArg(description = "Channels with any of on, threshold_db, ratio, attack_ms, release_ms, makeup_db, model") //
		List<CompressorSetting> compressors,
		@ToolArg(description = "Report what would be written without sending anything", required = false) //
		Boolean dryRun)
	{
		require(compressors != null && !compressors.isEmpty(), "Nothing to set. Pass a list like "
			+ "[{\"channel\":12,\"on\":true,\"thresholdDb\":-18,\"ratio\":3}]");
		compressors.forEach(ProcessingTools::validate);
		if (Boolean.TRUE.equals(dryRun))
		{
			return run(compressors, ProcessingTools::changesFor, CompressorSetting::channel, dryRun);
		}

		List<String> report = new ArrayList<>(compressors.size());
		for (CompressorSetting comp : compressors)
		{
			report.add(applyCompressor(comp));
		}
		return String.join("\n", report);
	}

	/**
	 * A dynamics model decides which parameters exist: COMP has threshold,
	 * ratio, attack and release; LA, being an optical compressor, has none of
	 * them and the console simply stops answering for them. So the model is set
	 * first, then the console is asked what it now offers, and anything the
	 * model does not have is reported rather than written into a timeout.
	 */
	private String applyCompressor(CompressorSetting comp)
	{
		String node = "/ch/" + comp.channel() + "/dyn";
		List<Outcome> outcomes = new ArrayList<>();
		if (comp.model() != null)
		{
			outcomes.addAll(desk.apply(List.of(Change.of(node + "/mdl",
				WingValue.of(comp.model().toUpperCase(Locale.ROOT)), "model", ""))));
		}

		Set<String> available = desk.parametersOf(node);
		List<Change> wanted = changesFor(comp).stream()
			.filter(change -> !change.address().endsWith("/mdl")).toList();
		List<Change> supported = wanted.stream()
			.filter(change -> available.contains(parameterOf(change))).toList();
		List<String> unsupported = wanted.stream().filter(change -> !available.contains(parameterOf(change)))
			.map(Change::label).toList();

		outcomes.addAll(desk.apply(supported));

		String landed = outcomes.stream().map(Outcome::describe).collect(Collectors.joining(", "));
		String retried = outcomes.stream().anyMatch(outcome -> outcome.attempts() > 1)
			? " (a datagram was lost and resent)"
			: "";
		String skipped = unsupported.isEmpty() ? ""
			: " — this model has no %s, so %s left unset".formatted(String.join(", ", unsupported),
				unsupported.size() == 1 ? "it was" : "they were");
		return "ch %d: %s%s%s".formatted(comp.channel(), landed, retried, skipped);
	}

	private static String parameterOf(Change change)
	{
		return change.address().substring(change.address().lastIndexOf('/') + 1);
	}

	/**
	 * Shared shape: turn each setting into writes, then either plan them or
	 * apply and verify them.
	 */
	private <T> String run(List<T> settings, java.util.function.Function<T, List<Change>> toChanges,
		java.util.function.ToIntFunction<T> channelOf, Boolean dryRun)
	{
		List<String> report = new ArrayList<>(settings.size());
		for (T setting : settings)
		{
			int channel = channelOf.applyAsInt(setting);
			List<Change> changes = toChanges.apply(setting);
			if (changes.isEmpty())
			{
				report.add("ch %d: nothing to change".formatted(channel));
				continue;
			}
			if (Boolean.TRUE.equals(dryRun))
			{
				report.add("ch %d: would set %s".formatted(channel, changes.stream()
					.map(change -> change.label() + " " + change.value() + describeUnit(change))
					.collect(Collectors.joining(", "))));
				continue;
			}
			List<Outcome> outcomes = desk.apply(changes);
			String landed = outcomes.stream().map(Outcome::describe).collect(Collectors.joining(", "));
			String retried = outcomes.stream().anyMatch(outcome -> outcome.attempts() > 1)
				? " (a datagram was lost and resent)"
				: "";
			report.add("ch %d: %s%s".formatted(channel, landed, retried));
		}
		return String.join("\n", report);
	}

	private static String describeUnit(Change change)
	{
		return change.unit().isEmpty() ? "" : " " + change.unit();
	}

	private static List<Change> changesFor(FilterSetting filter)
	{
		String node = "/ch/" + filter.channel() + "/flt/";
		List<Change> changes = new ArrayList<>(4);
		if (filter.lowCut() != null)
		{
			changes.add(Change.of(node + "lc", WingValue.of(filter.lowCut() ? 1 : 0), "low cut", ""));
		}
		if (filter.lowCutHz() != null)
		{
			changes.add(Change.of(node + "lcf", WingValue.of(filter.lowCutHz().floatValue()),
				"low cut at", "Hz"));
		}
		if (filter.highCut() != null)
		{
			changes.add(Change.of(node + "hc", WingValue.of(filter.highCut() ? 1 : 0), "high cut", ""));
		}
		if (filter.highCutHz() != null)
		{
			changes.add(Change.of(node + "hcf", WingValue.of(filter.highCutHz().floatValue()),
				"high cut at", "Hz"));
		}
		return changes;
	}

	private static List<Change> changesFor(EqSetting eq)
	{
		String node = "/ch/" + eq.channel() + "/eq/";
		List<Change> changes = new ArrayList<>();
		if (eq.on() != null)
		{
			changes.add(Change.of(node + "on", WingValue.of(eq.on() ? 1 : 0), "eq", ""));
		}
		for (EqBand band : eq.bands() == null ? List.<EqBand> of() : eq.bands())
		{
			String prefix = node + BANDS.get(band.band().toLowerCase(Locale.ROOT));
			String name = band.band().toLowerCase(Locale.ROOT);
			if (band.gainDb() != null)
			{
				changes.add(Change.of(prefix + "g", WingValue.of(band.gainDb().floatValue()),
					name + " gain", "dB"));
			}
			if (band.frequencyHz() != null)
			{
				changes.add(Change.of(prefix + "f", WingValue.of(band.frequencyHz().floatValue()),
					name + " at", "Hz"));
			}
			if (band.q() != null)
			{
				changes.add(Change.of(prefix + "q", WingValue.of(band.q().floatValue()), name + " Q", ""));
			}
			if (band.shape() != null)
			{
				changes.add(Change.of(prefix + "eq", WingValue.of(band.shape().toUpperCase(Locale.ROOT)),
					name + " shape", ""));
			}
		}
		return changes;
	}

	private static List<Change> changesFor(CompressorSetting comp)
	{
		String node = "/ch/" + comp.channel() + "/dyn/";
		List<Change> changes = new ArrayList<>();
		if (comp.on() != null)
		{
			changes.add(Change.of(node + "on", WingValue.of(comp.on() ? 1 : 0), "compressor", ""));
		}
		if (comp.model() != null)
		{
			changes.add(Change.of(node + "mdl", WingValue.of(comp.model().toUpperCase(Locale.ROOT)),
				"model", ""));
		}
		if (comp.thresholdDb() != null)
		{
			changes.add(Change.of(node + "thr", WingValue.of(comp.thresholdDb().floatValue()),
				"threshold", "dB"));
		}
		if (comp.ratio() != null)
		{
			changes.add(Change.of(node + "ratio", WingValue.of(format(nearestRatio(comp.ratio()))),
				"ratio", ""));
		}
		if (comp.attackMs() != null)
		{
			// The console describes att and rel as lin/log, so they are floats
			// on the wire. Sending an
			// int here is silently ignored: the value simply does not move.
			changes.add(Change.of(node + "att", WingValue.of(comp.attackMs().floatValue()), "attack", "ms"));
		}
		if (comp.releaseMs() != null)
		{
			changes.add(Change.of(node + "rel", WingValue.of(comp.releaseMs().floatValue()), "release", "ms"));
		}
		if (comp.makeupDb() != null)
		{
			changes.add(Change.of(node + "gain", WingValue.of(comp.makeupDb().floatValue()), "makeup",
				"dB"));
		}
		return changes;
	}

	/** The console offers fixed ratios; asking for 4.2 means asking for 4.0. */
	static double nearestRatio(double asked)
	{
		return RATIOS.stream().min((a, b) -> Double.compare(Math.abs(a - asked), Math.abs(b - asked)))
			.orElseThrow();
	}

	/**
	 * Ratios are an enumerated list, so they go over the wire as the console
	 * spells them.
	 */
	private static String format(double ratio)
	{
		return ratio == Math.rint(ratio) ? String.format(Locale.ROOT, "%.1f", ratio)
			: String.format(Locale.ROOT, "%.1f", ratio);
	}

	private static void validate(FilterSetting filter)
	{
		channel(filter.channel());
		require(filter.lowCut() != null || filter.lowCutHz() != null || filter.highCut() != null
			|| filter.highCutHz() != null,
			"Channel " + filter.channel() + " has no filter setting; there is nothing to do for it.");
		range(filter.lowCutHz(), LOW_CUT_MIN_HZ, LOW_CUT_MAX_HZ, "Low cut frequency", "Hz",
			filter.channel());
		range(filter.highCutHz(), HIGH_CUT_MIN_HZ, HIGH_CUT_MAX_HZ, "High cut frequency", "Hz",
			filter.channel());
	}

	private static void validate(EqSetting eq)
	{
		channel(eq.channel());
		require(eq.on() != null || (eq.bands() != null && !eq.bands().isEmpty()),
			"Channel " + eq.channel() + " has no EQ setting; there is nothing to do for it.");
		for (EqBand band : eq.bands() == null ? List.<EqBand> of() : eq.bands())
		{
			require(band.band() != null && BANDS.containsKey(band.band().toLowerCase(Locale.ROOT)),
				"\"" + band.band() + "\" is not an EQ band on channel " + eq.channel()
					+ ". The bands are low, 1, 2, 3, 4, high.");
			range(band.gainDb(), EQ_MIN_GAIN, EQ_MAX_GAIN, "EQ gain", "dB", eq.channel());
			range(band.frequencyHz(), EQ_MIN_HZ, EQ_MAX_HZ, "EQ frequency", "Hz", eq.channel());
			range(band.q(), EQ_MIN_Q, EQ_MAX_Q, "Q", "", eq.channel());
			if (band.shape() != null)
			{
				String shape = band.shape().toUpperCase(Locale.ROOT);
				require(shape.equals("PEQ") || shape.equals("SHV"),
					"EQ shape is PEQ or SHV, not \"" + band.shape() + "\".");
				require(SHELVABLE.contains(band.band().toLowerCase(Locale.ROOT)),
					"Only the low and high bands can be a shelf; band " + band.band() + " cannot.");
			}
		}
	}

	private static void validate(CompressorSetting comp)
	{
		channel(comp.channel());
		require(comp.on() != null || comp.thresholdDb() != null || comp.ratio() != null
			|| comp.attackMs() != null || comp.releaseMs() != null || comp.makeupDb() != null
			|| comp.model() != null,
			"Channel " + comp.channel() + " has no compressor setting; there is nothing to do for it.");
		range(comp.thresholdDb(), -60.0, 0.0, "Threshold", "dB", comp.channel());
		range(comp.makeupDb(), -6.0, 12.0, "Makeup gain", "dB", comp.channel());
		range(comp.attackMs(), 0.0, 120.0, "Attack", "ms", comp.channel());
		range(comp.releaseMs(), 4.0, 4000.0, "Release", "ms", comp.channel());
		if (comp.ratio() != null)
		{
			require(comp.ratio() >= 1.1 && comp.ratio() <= 100.0, String.format(Locale.ROOT,
				"Ratio %.1f is outside what the console offers on channel %d; ratios run 1.1 to 100.",
				comp.ratio(), comp.channel()));
		}
	}

	private static void channel(int channel)
	{
		require(channel >= FIRST_CHANNEL && channel <= LAST_CHANNEL, "Channel " + channel
			+ " does not exist; channels are " + FIRST_CHANNEL + "-" + LAST_CHANNEL + ".");
	}

	/**
	 * Refuses an out-of-range value rather than sending it: the console clamps
	 * silently, so a value it cannot use would come back as something nobody
	 * asked for.
	 */
	private static void range(Double value, double lowest, double highest, String what, String unit,
		int channel)
	{
		if (value != null && (value < lowest || value > highest))
		{
			throw new ToolCallException(String.format(Locale.ROOT,
				"%s %.1f%s is out of range for channel %d; it runs %.1f to %.1f%s. The console silently "
					+ "clamps out-of-range values, so this is refused rather than sent.",
				what, value, unit.isEmpty() ? "" : " " + unit, channel, lowest, highest,
				unit.isEmpty() ? "" : " " + unit));
		}
	}

	private static void require(boolean condition, String message)
	{
		if (!condition)
		{
			throw new ToolCallException(message);
		}
	}
}
