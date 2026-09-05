package net.herhoffer.wing.schema;

import net.herhoffer.wing.transport.WingValue;

/**
 * How a parameter must be sent, which is not always how it reads.
 * <p>
 * The console's description names the kind — {@code int}, {@code lin},
 * {@code log}, {@code fader}, {@code list}, {@code string} — and the kind
 * decides the OSC type. Sending the wrong one is not an error: the console
 * ignores it and the value simply does not move, which looks exactly like a
 * lost datagram. Attack and release, described as {@code lin} and {@code log},
 * were sent as ints for precisely this reason and never budged (spec C20).
 */
public enum WireType
{
	/** Whole numbers: send an OSC int. */
	INTEGER,

	/**
	 * Continuous controls — {@code lin}, {@code log}, {@code fader}: send an
	 * OSC float.
	 */
	NUMBER,

	/** An enumerated choice: send the option as an OSC string. */
	ENUMERATION,

	/** Free text: send an OSC string. */
	TEXT;

	/**
	 * Whether a value is of the right kind to go on the wire for this
	 * parameter.
	 */
	public boolean accepts(WingValue value)
	{
		return switch (this)
		{
			case INTEGER -> value instanceof WingValue.IntValue;
			case NUMBER -> value instanceof WingValue.FloatValue;
			case ENUMERATION, TEXT -> value instanceof WingValue.TextValue;
		};
	}

	/** What to send instead, for an error message worth reading. */
	public String describe()
	{
		return switch (this)
		{
			case INTEGER -> "a whole number";
			case NUMBER -> "a decimal number";
			case ENUMERATION -> "one of its listed values";
			case TEXT -> "text";
		};
	}

	static WireType of(String kind)
	{
		return switch (kind)
		{
			case "int" -> INTEGER;
			case "lin", "log", "fader" -> NUMBER;
			case "list" -> ENUMERATION;
			case "string" -> TEXT;
			default -> null;
		};
	}
}
