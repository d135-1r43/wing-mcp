package net.herhoffer.wing.osc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * An immutable OSC message: an address pattern plus zero or more arguments.
 * <p>
 * Arguments are carried as {@link Integer}, {@link Float}, {@link String} or
 * {@code byte[]} — see {@link OscType}. Blobs are defensively copied in and
 * out, so a message never shares mutable state with its caller and can safely
 * be reused across retries.
 * <p>
 * This is a value object with no behaviour beyond validation and typed access;
 * it deliberately knows nothing about the WING address tree. Semantic meaning
 * of an address belongs a layer up.
 */
public final class OscMessage
{
	private final String address;

	private final List<Object> arguments;

	/**
	 * @throws OscException
	 *             if the address is not a valid OSC address pattern, or an
	 *             argument has an unsupported type
	 */
	public OscMessage(String address, List<?> arguments)
	{
		this.address = validateAddress(address);
		Objects.requireNonNull(arguments, "arguments");
		List<Object> copy = new ArrayList<>(arguments.size());
		for (Object argument : arguments)
		{
			OscType.ofValue(argument); // validates; throws OscException for
										// unsupported types
			copy.add(copyIfBlob(argument));
		}
		this.arguments = Collections.unmodifiableList(copy);
	}

	/** Convenience factory: {@code OscMessage.of("/ch/1/name", "Kick")}. */
	public static OscMessage of(String address, Object... arguments)
	{
		return new OscMessage(address, Arrays.asList(arguments));
	}

	public String address()
	{
		return address;
	}

	/**
	 * Unmodifiable; blobs in the list are the message's own copies — do not
	 * mutate them.
	 */
	public List<Object> arguments()
	{
		return arguments;
	}

	public int size()
	{
		return arguments.size();
	}

	/**
	 * The OSC type tag string, including the leading comma, e.g.
	 * {@code ",sif"}.
	 */
	public String typeTags()
	{
		StringBuilder tags = new StringBuilder(",");
		for (Object argument : arguments)
		{
			tags.append(OscType.ofValue(argument).tag());
		}
		return tags.toString();
	}

	/**
	 * @throws OscException
	 *             if there is no argument at that index, or it is not an
	 *             {@code int}
	 */
	public int intAt(int index)
	{
		return (Integer)argumentAt(index, OscType.INT32);
	}

	/**
	 * @throws OscException
	 *             if there is no argument at that index, or it is not a
	 *             {@code float}
	 */
	public float floatAt(int index)
	{
		return (Float)argumentAt(index, OscType.FLOAT32);
	}

	/**
	 * @throws OscException
	 *             if there is no argument at that index, or it is not a string
	 */
	public String stringAt(int index)
	{
		return (String)argumentAt(index, OscType.STRING);
	}

	/**
	 * @return a copy of the blob, safe to mutate
	 * @throws OscException
	 *             if there is no argument at that index, or it is not a blob
	 */
	public byte[] blobAt(int index)
	{
		return ((byte[])argumentAt(index, OscType.BLOB)).clone();
	}

	private Object argumentAt(int index, OscType expected)
	{
		if (index < 0 || index >= arguments.size())
		{
			throw new OscException(
				"No argument at index " + index + " in " + address + " (" + arguments.size() + " argument(s))");
		}
		Object argument = arguments.get(index);
		OscType actual = OscType.ofValue(argument);
		if (actual != expected)
		{
			throw new OscException("Argument " + index + " of " + address + " is " + actual + ", not " + expected);
		}
		return argument;
	}

	private static String validateAddress(String address)
	{
		Objects.requireNonNull(address, "address");
		if (!address.startsWith("/"))
		{
			throw new OscException("OSC address must start with '/', got: " + address);
		}
		if (address.indexOf(0) >= 0)
		{
			throw new OscException("OSC address must not contain a null character: " + address);
		}
		return address;
	}

	private static Object copyIfBlob(Object argument)
	{
		return argument instanceof byte[] blob ? blob.clone() : argument;
	}

	@Override
	public boolean equals(Object other)
	{
		if (this == other)
		{
			return true;
		}
		if (!(other instanceof OscMessage that) || !address.equals(that.address)
			|| arguments.size() != that.arguments.size())
		{
			return false;
		}
		for (int i = 0; i < arguments.size(); i++)
		{
			if (!argumentEquals(arguments.get(i), that.arguments.get(i)))
			{
				return false;
			}
		}
		return true;
	}

	@Override
	public int hashCode()
	{
		int result = address.hashCode();
		for (Object argument : arguments)
		{
			result = 31 * result + (argument instanceof byte[] blob ? Arrays.hashCode(blob) : argument.hashCode());
		}
		return result;
	}

	/**
	 * Human-readable form used in logs and error messages, e.g.
	 * {@code /ch/1/fdr ,f [-10.0]}.
	 */
	@Override
	public String toString()
	{
		StringJoiner values = new StringJoiner(", ", "[", "]");
		for (Object argument : arguments)
		{
			values.add(argument instanceof byte[] blob ? "blob(" + blob.length + " bytes)" : String.valueOf(argument));
		}
		return address + " " + typeTags() + " " + values;
	}

	private static boolean argumentEquals(Object left, Object right)
	{
		if (left instanceof byte[] leftBlob && right instanceof byte[] rightBlob)
		{
			return Arrays.equals(leftBlob, rightBlob);
		}
		return left.equals(right);
	}
}
