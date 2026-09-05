package net.herhoffer.wing.schema;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the console's own description of a node into something checkable.
 * <p>
 * What comes back from a {@code ,s ?} request looks like this, one parameter
 * per line:
 *
 * <pre>
 *   on             int [0 .. 1]
 *   thr            lin [-60.0 .. 0.0 dB], 121 steps
 *   lcf            log [20.0 .. 2k00 Hz], 641 steps
 *   fdr            fader [-oo .. 10.0 dB], 1024 steps
 *   ratio          list [1.1, 1.2, 1.3, 1.5, 2.0]
 *   name           string [16]
 * </pre>
 *
 * Anything it cannot make sense of is skipped rather than guessed at: a
 * parameter nobody can describe is better left unchecked than checked wrongly.
 */
final class DescriptionParser
{
	private static final Pattern LINE = Pattern
		.compile("\\s*(?<name>[$A-Za-z0-9_]+)\\s+(?<kind>int|lin|log|fader|list|string)\\s*\\[(?<body>[^\\]]*)\\].*");

	/**
	 * {@code [-60.0 .. 0.0 dB]} — the unit, when there is one, trails the upper
	 * bound.
	 */
	private static final Pattern RANGE = Pattern
		.compile("(?<low>\\S+)\\s*\\.\\.\\s*(?<high>\\S+)(?:\\s+(?<unit>\\S+))?");

	/**
	 * {@code 2k00} is 2 kHz, {@code 10k02} is 10.02 kHz — the console's own way
	 * of writing frequency.
	 */
	private static final Pattern KILO = Pattern.compile("(?<whole>-?\\d+)k(?<fraction>\\d{2})");

	/**
	 * The console prints a fader's floor as -oo; the protocol's number for it
	 * is -144 dB.
	 */
	private static final double MINUS_INFINITY = -144.0;

	private DescriptionParser()
	{
	}

	/**
	 * @return every parameter the console described, by name, in the order it
	 *         listed them
	 */
	static Map<String, ParameterDescription> parse(String description)
	{
		Map<String, ParameterDescription> parameters = new LinkedHashMap<>();
		for (String line : description.split("\n"))
		{
			Matcher matcher = LINE.matcher(line);
			if (!matcher.matches())
			{
				continue;
			}
			String name = matcher.group("name");
			WireType type = WireType.of(matcher.group("kind"));
			if (type == null)
			{
				continue;
			}
			parameters.put(name, describe(name, type, matcher.group("body")));
		}
		return parameters;
	}

	private static ParameterDescription describe(String name, WireType type, String body)
	{
		// Names beginning with $ are the console's read-only mirrors of
		// something else.
		boolean readOnly = name.startsWith("$");

		if (type == WireType.ENUMERATION)
		{
			List<String> options = Arrays.stream(body.split(",")).map(String::trim).filter(o -> !o.isEmpty())
				.toList();
			return new ParameterDescription(name, type, OptionalDouble.empty(), OptionalDouble.empty(), "",
				options, Optional.empty(), readOnly);
		}
		if (type == WireType.TEXT)
		{
			return new ParameterDescription(name, type, OptionalDouble.empty(), OptionalDouble.empty(), "",
				List.of(), length(body), readOnly);
		}

		Matcher range = RANGE.matcher(body.trim());
		if (!range.matches())
		{
			return new ParameterDescription(name, type, OptionalDouble.empty(), OptionalDouble.empty(), "",
				List.of(), Optional.empty(), readOnly);
		}
		String unit = range.group("unit") == null ? "" : range.group("unit");
		return new ParameterDescription(name, type, number(range.group("low")), number(range.group("high")),
			unit, List.of(), Optional.empty(), readOnly);
	}

	private static Optional<Integer> length(String body)
	{
		try
		{
			return Optional.of(Integer.parseInt(body.trim()));
		}
		catch (NumberFormatException notALength)
		{
			return Optional.empty();
		}
	}

	/**
	 * Handles plain numbers, the console's k-notation for frequencies, and -oo.
	 */
	static OptionalDouble number(String text)
	{
		String value = text.trim().replace("+", "");
		if (value.equalsIgnoreCase("-oo") || value.equalsIgnoreCase("oo"))
		{
			return OptionalDouble.of(MINUS_INFINITY);
		}
		Matcher kilo = KILO.matcher(value);
		if (kilo.matches())
		{
			double whole = Double.parseDouble(kilo.group("whole"));
			double fraction = Double.parseDouble(kilo.group("fraction")) / 100.0;
			return OptionalDouble.of((whole + Math.copySign(fraction, whole)) * 1000.0);
		}
		try
		{
			return OptionalDouble.of(Double.parseDouble(value));
		}
		catch (NumberFormatException notANumber)
		{
			return OptionalDouble.empty();
		}
	}

	/** Unused today, but the console's own wording is worth keeping legible. */
	static List<String> names(Map<String, ParameterDescription> parameters)
	{
		return new ArrayList<>(parameters.keySet()).stream().map(name -> name.toLowerCase(Locale.ROOT))
			.toList();
	}
}
