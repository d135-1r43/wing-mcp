package net.herhoffer.wing.osc;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Encodes and decodes OSC 1.0 messages — the only place in the codebase that
 * knows the wire format.
 * <p>
 * Layout of an encoded message: OSC-string address, OSC-string type tags
 * (leading comma), then the arguments in tag order. An OSC-string is the bytes
 * followed by at least one null terminator and padded with nulls to a multiple
 * of four; a blob is a 32-bit size followed by that many bytes, padded to a
 * multiple of four (the padding is not counted in the size). All integers and
 * floats are big-endian, which is what {@link ByteBuffer} gives us by default.
 * <p>
 * Strings are read and written as UTF-8. OSC 1.0 says ASCII, but WING channel
 * names can carry non-ASCII characters and UTF-8 is a superset, so nothing
 * valid is lost.
 * <p>
 * Stateless and thread-safe.
 */
public final class OscCodec
{
	private static final int ALIGNMENT = 4;

	private static final String BUNDLE_PREFIX = "#bundle";

	private OscCodec()
	{
	}

	/**
	 * @return the message as a UDP payload
	 * @throws OscException
	 *             if an argument has an unsupported type
	 */
	public static byte[] encode(OscMessage message)
	{
		Objects.requireNonNull(message, "message");

		byte[] address = message.address().getBytes(StandardCharsets.UTF_8);
		byte[] typeTags = message.typeTags().getBytes(StandardCharsets.UTF_8);

		int size = paddedStringLength(address.length) + paddedStringLength(typeTags.length);
		for (Object argument : message.arguments())
		{
			size += encodedLength(argument);
		}

		ByteBuffer buffer = ByteBuffer.allocate(size);
		writeString(buffer, address);
		writeString(buffer, typeTags);
		for (Object argument : message.arguments())
		{
			writeArgument(buffer, argument);
		}
		return buffer.array();
	}

	/**
	 * @param packet
	 *            a complete UDP payload
	 * @throws OscException
	 *             if the packet is not a well-formed OSC message
	 */
	public static OscMessage decode(byte[] packet)
	{
		Objects.requireNonNull(packet, "packet");
		if (packet.length == 0)
		{
			throw new OscException("Empty OSC packet");
		}
		if (packet.length % ALIGNMENT != 0)
		{
			throw new OscException("OSC packet length must be a multiple of 4, got " + packet.length);
		}

		ByteBuffer buffer = ByteBuffer.wrap(packet);
		try
		{
			String address = readString(buffer);
			if (address.startsWith(BUNDLE_PREFIX))
			{
				throw new OscException("OSC bundles are not supported; the WING sends plain messages");
			}
			if (!address.startsWith("/"))
			{
				throw new OscException("OSC address must start with '/', got: " + address);
			}

			// A bare address with no type tag string is legal OSC 1.0 and the
			// WING uses it for queries.
			if (!buffer.hasRemaining())
			{
				return new OscMessage(address, List.of());
			}

			String typeTags = readString(buffer);
			if (!typeTags.startsWith(","))
			{
				throw new OscException("OSC type tag string must start with ',', got: " + typeTags);
			}

			List<Object> arguments = new ArrayList<>(typeTags.length() - 1);
			for (int i = 1; i < typeTags.length(); i++)
			{
				arguments.add(readArgument(buffer, OscType.ofTag(typeTags.charAt(i))));
			}
			return new OscMessage(address, arguments);
		}
		catch (BufferUnderflowException e)
		{
			throw new OscException("Truncated OSC packet (" + packet.length + " bytes)", e);
		}
	}

	private static void writeArgument(ByteBuffer buffer, Object argument)
	{
		switch (OscType.ofValue(argument))
		{
			case INT32 -> buffer.putInt((Integer)argument);
			case FLOAT32 -> buffer.putFloat((Float)argument);
			case STRING -> writeString(buffer, ((String)argument).getBytes(StandardCharsets.UTF_8));
			case BLOB -> writeBlob(buffer, (byte[])argument);
		}
	}

	private static Object readArgument(ByteBuffer buffer, OscType type)
	{
		return switch (type)
		{
			case INT32 -> buffer.getInt();
			case FLOAT32 -> buffer.getFloat();
			case STRING -> readString(buffer);
			case BLOB -> readBlob(buffer);
		};
	}

	/**
	 * Writes the bytes, a null terminator, and null padding up to the next
	 * 4-byte boundary.
	 */
	private static void writeString(ByteBuffer buffer, byte[] value)
	{
		buffer.put(value);
		for (int i = value.length; i < paddedStringLength(value.length); i++)
		{
			buffer.put((byte)0);
		}
	}

	private static String readString(ByteBuffer buffer)
	{
		int start = buffer.position();
		int end = start;
		while (end < buffer.limit() && buffer.get(end) != 0)
		{
			end++;
		}
		if (end == buffer.limit())
		{
			throw new OscException("Unterminated OSC string at offset " + start);
		}
		byte[] value = new byte[end - start];
		buffer.get(value);
		buffer.position(Math.min(buffer.limit(), start + paddedStringLength(value.length)));
		return new String(value, StandardCharsets.UTF_8);
	}

	private static void writeBlob(ByteBuffer buffer, byte[] blob)
	{
		buffer.putInt(blob.length);
		buffer.put(blob);
		for (int i = blob.length; i < padded(blob.length); i++)
		{
			buffer.put((byte)0);
		}
	}

	private static byte[] readBlob(ByteBuffer buffer)
	{
		int length = buffer.getInt();
		if (length < 0 || length > buffer.remaining())
		{
			throw new OscException("Blob claims " + length + " bytes but only " + buffer.remaining() + " remain");
		}
		byte[] blob = new byte[length];
		buffer.get(blob);
		buffer.position(Math.min(buffer.limit(), buffer.position() + padded(length) - length));
		return blob;
	}

	private static int encodedLength(Object argument)
	{
		return switch (OscType.ofValue(argument))
		{
			case INT32, FLOAT32 -> 4;
			case STRING -> paddedStringLength(((String)argument).getBytes(StandardCharsets.UTF_8).length);
			case BLOB -> 4 + padded(((byte[])argument).length);
		};
	}

	/**
	 * Length of an OSC string on the wire: the bytes plus at least one null,
	 * padded to 4.
	 */
	private static int paddedStringLength(int length)
	{
		return padded(length + 1);
	}

	/** {@code length} rounded up to the next multiple of 4. */
	private static int padded(int length)
	{
		return (length + ALIGNMENT - 1) / ALIGNMENT * ALIGNMENT;
	}
}
