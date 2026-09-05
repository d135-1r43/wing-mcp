package de.markus.wing.osc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OscCodecTest
{

	@Nested
	@DisplayName("encode")
	class Encode
	{

		@Test
		void writesAddressTypeTagsAndArgumentsInOrder()
		{
			byte[] packet = OscCodec.encode(OscMessage.of("/ch/1/fdr", 3, 1.5f));

			assertArrayEquals(concat(oscString("/ch/1/fdr"), oscString(",if"), int32(3), float32(1.5f)), packet);
		}

		@Test
		void writesBareAddressWithEmptyTypeTagStringWhenThereAreNoArguments()
		{
			byte[] packet = OscCodec.encode(OscMessage.of("/ch/1/name"));

			assertArrayEquals(concat(oscString("/ch/1/name"), oscString(",")), packet);
		}

		@ParameterizedTest(name = "address of {0} characters pads to a 4-byte boundary")
		@ValueSource(strings = { "/a", "/ab", "/abc", "/abcd", "/abcde", "/abcdef" })
		void padsEveryPacketToAMultipleOfFour(String address)
		{
			byte[] packet = OscCodec.encode(OscMessage.of(address, "x"));

			assertEquals(0, packet.length % 4, "packet length must be a multiple of 4");
		}

		@Test
		@DisplayName("a string whose length is already a multiple of 4 still gets a full pad word")
		void alwaysWritesAtLeastOneNullTerminator()
		{
			// "/abc" is 4 bytes; the terminator forces a second 4-byte word.
			byte[] packet = OscCodec.encode(OscMessage.of("/abc"));

			assertEquals(12, packet.length);
			assertEquals(0, packet[4], "the byte after the address must be a null terminator");
		}

		@Test
		void blobIsSizePrefixedAndPaddedWithoutCountingThePaddingInTheSize()
		{
			byte[] packet = OscCodec.encode(OscMessage.of("/x", new byte[] { 1, 2, 3, 4, 5 }));

			ByteBuffer buffer = ByteBuffer.wrap(packet);
			buffer.position(oscString("/x").length + oscString(",b").length);
			assertEquals(5, buffer.getInt(), "size field counts payload bytes only");
			assertEquals(8, buffer.remaining(), "5 payload bytes padded up to 8");
		}

		@Test
		void rejectsUnsupportedArgumentTypes()
		{
			OscException thrown = assertThrows(OscException.class, () -> OscMessage.of("/x", 42L));

			assertTrue(thrown.getMessage().contains("Long"), thrown.getMessage());
		}
	}

	@Nested
	@DisplayName("decode")
	class Decode
	{

		@Test
		void readsAddressAndArguments()
		{
			byte[] packet = concat(oscString("/ch/1/fdr"), oscString(",if"), int32(3), float32(1.5f));

			OscMessage message = OscCodec.decode(packet);

			assertEquals("/ch/1/fdr", message.address());
			assertEquals(3, message.intAt(0));
			assertEquals(1.5f, message.floatAt(1));
		}

		@Test
		void readsAddressOnlyPacketWithNoTypeTagString()
		{
			OscMessage message = OscCodec.decode(oscString("/ch/1/name"));

			assertEquals("/ch/1/name", message.address());
			assertEquals(List.of(), message.arguments());
		}

		@Test
		void readsEmptyTypeTagStringAsNoArguments()
		{
			OscMessage message = OscCodec.decode(concat(oscString("/ch/1/name"), oscString(",")));

			assertEquals(List.of(), message.arguments());
		}

		@Test
		void rejectsPacketsThatAreNotFourByteAligned()
		{
			OscException thrown = assertThrows(OscException.class, () -> OscCodec.decode(new byte[] { 1, 2, 3 }));

			assertTrue(thrown.getMessage().contains("multiple of 4"), thrown.getMessage());
		}

		@Test
		void rejectsEmptyPackets()
		{
			assertThrows(OscException.class, () -> OscCodec.decode(new byte[0]));
		}

		@Test
		void rejectsUnterminatedStrings()
		{
			byte[] packet = "/abc".getBytes(StandardCharsets.UTF_8);

			assertThrows(OscException.class, () -> OscCodec.decode(packet));
		}

		@Test
		void rejectsAddressesWithoutLeadingSlash()
		{
			OscException thrown = assertThrows(OscException.class, () -> OscCodec.decode(oscString("ch/1")));

			assertTrue(thrown.getMessage().contains("must start with '/'"), thrown.getMessage());
		}

		@Test
		void rejectsBundlesWithAnExplicitMessage()
		{
			OscException thrown = assertThrows(OscException.class, () -> OscCodec.decode(oscString("#bundle")));

			assertTrue(thrown.getMessage().contains("bundles are not supported"), thrown.getMessage());
		}

		@Test
		void rejectsUnknownTypeTags()
		{
			byte[] packet = concat(oscString("/x"), oscString(",T"));

			OscException thrown = assertThrows(OscException.class, () -> OscCodec.decode(packet));

			assertTrue(thrown.getMessage().contains("type tag 'T'"), thrown.getMessage());
		}

		@Test
		void rejectsTypeTagStringWithoutLeadingComma()
		{
			byte[] packet = concat(oscString("/x"), oscString("if"), int32(1), float32(1f));

			assertThrows(OscException.class, () -> OscCodec.decode(packet));
		}

		@Test
		void rejectsTruncatedArguments()
		{
			// Type tags promise two ints, only one follows.
			byte[] packet = concat(oscString("/x"), oscString(",ii"), int32(1));

			OscException thrown = assertThrows(OscException.class, () -> OscCodec.decode(packet));

			assertTrue(thrown.getMessage().contains("Truncated"), thrown.getMessage());
		}

		@Test
		void rejectsBlobsClaimingMoreBytesThanRemain()
		{
			byte[] packet = concat(oscString("/x"), oscString(",b"), int32(64), int32(0));

			OscException thrown = assertThrows(OscException.class, () -> OscCodec.decode(packet));

			assertTrue(thrown.getMessage().contains("Blob claims 64 bytes"), thrown.getMessage());
		}

		@Test
		void rejectsBlobsWithNegativeSize()
		{
			byte[] packet = concat(oscString("/x"), oscString(",b"), int32(-1), int32(0));

			assertThrows(OscException.class, () -> OscCodec.decode(packet));
		}
	}

	@Nested
	@DisplayName("round trip")
	class RoundTrip
	{

		@Test
		void preservesEveryArgumentType()
		{
			OscMessage original = OscMessage.of("/ch/1/name", 42, -0.5f, "Kick In", new byte[] { 0x0a, 0x0b, 0x0c });

			OscMessage decoded = OscCodec.decode(OscCodec.encode(original));

			assertEquals(original, decoded);
			assertEquals(",ifsb", decoded.typeTags());
			assertArrayEquals(new byte[] { 0x0a, 0x0b, 0x0c }, decoded.blobAt(3));
		}

		@ParameterizedTest(name = "blob of {0} bytes")
		@ValueSource(ints = { 0, 1, 3, 4, 5, 7, 8, 1024 })
		void preservesBlobsOfEveryPaddingAlignment(int length)
		{
			byte[] blob = new byte[length];
			for (int i = 0; i < length; i++)
			{
				blob[i] = (byte)i;
			}
			OscMessage original = OscMessage.of("/dump", blob, 7);

			OscMessage decoded = OscCodec.decode(OscCodec.encode(original));

			assertArrayEquals(blob, decoded.blobAt(0));
			assertEquals(7, decoded.intAt(1), "the argument after the blob must still be aligned");
		}

		@ParameterizedTest(name = "string \"{0}\"")
		@ValueSource(strings = { "", "a", "ab", "abc", "abcd", "abcde", "Bühne Mitte", "*" })
		void preservesStringsOfEveryPaddingAlignmentIncludingNonAscii(String value)
		{
			OscMessage original = OscMessage.of("/ch/1/name", value, 7);

			OscMessage decoded = OscCodec.decode(OscCodec.encode(original));

			assertEquals(value, decoded.stringAt(0));
			assertEquals(7, decoded.intAt(1), "the argument after the string must still be aligned");
		}

		@ParameterizedTest(name = "int {0}")
		@ValueSource(ints = { Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE })
		void preservesIntegerExtremes(int value)
		{
			assertEquals(value, OscCodec.decode(OscCodec.encode(OscMessage.of("/x", value))).intAt(0));
		}

		@ParameterizedTest(name = "float {0}")
		@ValueSource(floats = { -Float.MAX_VALUE, -144.0f, -0.0f, 0.0f, 10.0f, Float.MAX_VALUE })
		void preservesFloatExtremes(float value)
		{
			assertEquals(value, OscCodec.decode(OscCodec.encode(OscMessage.of("/x", value))).floatAt(0));
		}

		@Test
		@DisplayName("survives the node-dump request shape the WING actually uses")
		void preservesNodeDumpRequest()
		{
			OscMessage original = OscMessage.of("/ch/1/*", "*");

			assertEquals(original, OscCodec.decode(OscCodec.encode(original)));
		}
	}

	// --- helpers: independent, hand-rolled encoders so the tests do not verify
	// the codec against itself ---

	private static byte[] oscString(String value)
	{
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		byte[] padded = new byte[(bytes.length / 4 + 1) * 4];
		System.arraycopy(bytes, 0, padded, 0, bytes.length);
		return padded;
	}

	private static byte[] int32(int value)
	{
		return ByteBuffer.allocate(4).putInt(value).array();
	}

	private static byte[] float32(float value)
	{
		return ByteBuffer.allocate(4).putFloat(value).array();
	}

	private static byte[] concat(byte[]... parts)
	{
		int size = 0;
		for (byte[] part : parts)
		{
			size += part.length;
		}
		ByteBuffer buffer = ByteBuffer.allocate(size);
		for (byte[] part : parts)
		{
			buffer.put(part);
		}
		return buffer.array();
	}
}
