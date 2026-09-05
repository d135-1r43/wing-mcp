package net.herhoffer.wing.osc;

/**
 * The OSC argument types this codec supports, and their mapping to Java types.
 * <p>
 * The WING remote protocol only ever uses {@code i}, {@code f}, {@code s} and
 * {@code b} (blob replies for node dumps), so the exotic corners of OSC 1.0
 * (time tags, doubles, RGBA, MIDI, {@code T}/{@code F} /{@code N}/{@code I})
 * are intentionally left out rather than half-implemented.
 */
public enum OscType
{
	/**
	 * 32-bit big-endian signed integer, tag {@code i}, carried as
	 * {@link Integer}.
	 */
	INT32('i', Integer.class),

	/**
	 * 32-bit big-endian IEEE 754 float, tag {@code f}, carried as
	 * {@link Float}.
	 */
	FLOAT32('f', Float.class),

	/**
	 * Null-terminated, 4-byte-padded string, tag {@code s}, carried as
	 * {@link String}.
	 */
	STRING('s', String.class),

	/**
	 * Size-prefixed, 4-byte-padded byte array, tag {@code b}, carried as
	 * {@code byte[]}.
	 */
	BLOB('b', byte[].class);

	private final char tag;

	private final Class<?> javaType;

	OscType(char tag, Class<?> javaType)
	{
		this.tag = tag;
		this.javaType = javaType;
	}

	/** The type tag character as it appears in the OSC type tag string. */
	public char tag()
	{
		return tag;
	}

	/**
	 * The Java type used to carry values of this OSC type in an
	 * {@link OscMessage}.
	 */
	public Class<?> javaType()
	{
		return javaType;
	}

	/**
	 * @throws OscException
	 *             if the tag is not one of the supported types
	 */
	public static OscType ofTag(char tag)
	{
		for (OscType type : values())
		{
			if (type.tag == tag)
			{
				return type;
			}
		}
		throw new OscException("Unsupported OSC type tag '" + tag + "'; supported tags are i, f, s, b");
	}

	/**
	 * @throws OscException
	 *             if the value's Java type has no OSC counterpart here
	 */
	public static OscType ofValue(Object value)
	{
		if (value == null)
		{
			throw new OscException("null is not a valid OSC argument");
		}
		for (OscType type : values())
		{
			if (type.javaType.isInstance(value))
			{
				return type;
			}
		}
		throw new OscException("Unsupported OSC argument type " + value.getClass().getName()
			+ "; supported types are Integer, Float, String, byte[]");
	}
}
