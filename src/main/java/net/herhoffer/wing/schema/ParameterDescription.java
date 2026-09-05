package net.herhoffer.wing.schema;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

import net.herhoffer.wing.transport.WingValue;

/**
 * One parameter, as the console describes it.
 *
 * @param name
 *            the parameter's own name, e.g. {@code thr}
 * @param type
 *            how it must be sent
 * @param lowest
 *            lowest accepted value, empty for text and enumerations
 * @param highest
 *            highest accepted value, empty for text and enumerations
 * @param unit
 *            the unit the console prints, e.g. {@code dB} or {@code Hz}; empty
 *            when it has none
 * @param options
 *            the accepted values for an enumeration, empty otherwise
 * @param maxLength
 *            the character limit for text, empty otherwise
 * @param readOnly
 *            whether the console refuses to be written here
 */
public record ParameterDescription(String name, WireType type, OptionalDouble lowest, OptionalDouble highest,
	String unit, List<String> options, Optional<Integer> maxLength, boolean readOnly)
{
	/**
	 * Why this value cannot be sent to this parameter, if it cannot.
	 * <p>
	 * Out-of-range values are refused rather than sent, because the console
	 * clamps them silently: ask for 60 dB of gain and it gives you 45 without a
	 * word (spec C14).
	 */
	public Optional<String> reject(WingValue value)
	{
		if (readOnly)
		{
			return Optional.of("%s is read-only; the console reports it but will not be told it".formatted(name));
		}
		if (!type.accepts(value))
		{
			return Optional.of("%s wants %s, not %s".formatted(name, type.describe(), describe(value)));
		}
		if (type == WireType.ENUMERATION && !containsIgnoringCase(value.asText()))
		{
			return Optional.of("%s accepts %s — not \"%s\"".formatted(name, String.join(", ", options),
				value.asText()));
		}
		if (type == WireType.TEXT || type == WireType.ENUMERATION)
		{
			return Optional.empty();
		}
		double number = value instanceof WingValue.IntValue whole ? whole.value()
			: ((WingValue.FloatValue)value).value();
		if (lowest.isPresent() && number < lowest.getAsDouble()
			|| highest.isPresent() && number > highest.getAsDouble())
		{
			return Optional.of(String.format(Locale.ROOT,
				"%s runs %s to %s%s on this console, so %s would be silently clamped", name,
				format(lowest), format(highest), unit.isEmpty() ? "" : " " + unit, format(number)));
		}
		return Optional.empty();
	}

	private boolean containsIgnoringCase(String wanted)
	{
		return options.stream().anyMatch(option -> option.equalsIgnoreCase(wanted));
	}

	private static String describe(WingValue value)
	{
		return switch (value)
		{
			case WingValue.IntValue whole -> "the whole number " + whole.value();
			case WingValue.FloatValue number -> "the decimal " + number.value();
			case WingValue.TextValue text -> "the text \"" + text.value() + "\"";
		};
	}

	private static String format(OptionalDouble value)
	{
		return value.isPresent() ? format(value.getAsDouble()) : "?";
	}

	private static String format(double value)
	{
		return value == Math.rint(value) ? String.valueOf((long)value)
			: String.format(Locale.ROOT, "%.2f", value);
	}
}
