package net.herhoffer.wing.transport;

/**
 * A single console parameter value, independent of how it travels over the
 * wire.
 * <p>
 * This is the currency between the transport and everything above it. It exists
 * so the MCP layer never has to import {@code net.herhoffer.wing.osc}: OSC type
 * tags are an encoding detail, and the v2 native protocol encodes the same
 * three value shapes differently.
 */
public sealed interface WingValue
{
	/** An integer parameter, e.g. a mute state or an enum ordinal. */
	record IntValue(int value) implements WingValue
	{
		@Override
		public int asInt()
		{
			return value;
		}

		@Override
		public String toString()
		{
			return Integer.toString(value);
		}
	}

	/** A float parameter, e.g. a fader position in dB or a pan position. */
	record FloatValue(float value) implements WingValue
	{
		@Override
		public float asFloat()
		{
			return value;
		}

		@Override
		public String toString()
		{
			return Float.toString(value);
		}
	}

	/** A string parameter, e.g. a channel name, a colour or an enum label. */
	record TextValue(String value) implements WingValue
	{
		public TextValue
		{
			if (value == null)
			{
				throw new IllegalArgumentException("text value must not be null");
			}
		}

		@Override
		public String asText()
		{
			return value;
		}

		@Override
		public String toString()
		{
			return value;
		}
	}

	static WingValue of(int value)
	{
		return new IntValue(value);
	}

	static WingValue of(float value)
	{
		return new FloatValue(value);
	}

	static WingValue of(String value)
	{
		return new TextValue(value);
	}

	/**
	 * @throws WingException
	 *             if this value is not an integer
	 */
	default int asInt()
	{
		throw new WingException("Expected an int value but got " + describe());
	}

	/**
	 * @throws WingException
	 *             if this value is not a float
	 */
	default float asFloat()
	{
		throw new WingException("Expected a float value but got " + describe());
	}

	/**
	 * @throws WingException
	 *             if this value is not a string
	 */
	default String asText()
	{
		throw new WingException("Expected a text value but got " + describe());
	}

	private String describe()
	{
		return getClass().getSimpleName() + " " + this;
	}
}
