package net.herhoffer.wing.osc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OscMessageTest
{
	@Test
	void rejectsAddressesWithoutLeadingSlash()
	{
		assertThrows(OscException.class, () -> OscMessage.of("ch/1/name"));
	}

	@Test
	void rejectsNullArguments()
	{
		assertThrows(OscException.class, () -> OscMessage.of("/x", (Object)null));
	}

	@Test
	void buildsTypeTagsInArgumentOrder()
	{
		assertEquals(",sifb", OscMessage.of("/x", "a", 1, 2f, new byte[0]).typeTags());
		assertEquals(",", OscMessage.of("/x").typeTags());
	}

	@Test
	void typedAccessorsRejectTheWrongType()
	{
		OscMessage message = OscMessage.of("/ch/1/fdr", 1.5f);

		OscException thrown = assertThrows(OscException.class, () -> message.intAt(0));

		assertTrue(thrown.getMessage().contains("FLOAT32"), thrown.getMessage());
	}

	@Test
	void typedAccessorsRejectOutOfRangeIndexes()
	{
		OscMessage message = OscMessage.of("/x", 1);

		assertThrows(OscException.class, () -> message.intAt(1));
		assertThrows(OscException.class, () -> message.intAt(-1));
	}

	@Test
	@DisplayName("blobs are copied in and out, so callers cannot mutate a message")
	void defensivelyCopiesBlobs()
	{
		byte[] source = { 1, 2, 3 };
		OscMessage message = OscMessage.of("/x", source);

		source[0] = 9;
		byte[] read = message.blobAt(0);
		read[1] = 9;

		assertArrayEquals(new byte[] { 1, 2, 3 }, message.blobAt(0));
	}

	@Test
	void argumentsAreUnmodifiable()
	{
		List<Object> arguments = OscMessage.of("/x", 1).arguments();

		assertThrows(UnsupportedOperationException.class, () -> arguments.add(2));
	}

	@Test
	@DisplayName("equality compares blob contents, not array identity")
	void hasValueEquality()
	{
		OscMessage one = OscMessage.of("/x", "a", 1, new byte[] { 7, 8 });
		OscMessage same = OscMessage.of("/x", "a", 1, new byte[] { 7, 8 });
		OscMessage otherBlob = OscMessage.of("/x", "a", 1, new byte[] { 7, 9 });
		OscMessage otherAddress = OscMessage.of("/y", "a", 1, new byte[] { 7, 8 });

		assertEquals(one, same);
		assertEquals(one.hashCode(), same.hashCode());
		assertNotEquals(one, otherBlob);
		assertNotEquals(one, otherAddress);
		assertNotEquals(one, OscMessage.of("/x", "a", 1));
	}

	@Test
	void toStringIsReadableAndDoesNotDumpBlobContents()
	{
		assertEquals("/ch/1/fdr ,f [-10.0]", OscMessage.of("/ch/1/fdr", -10.0f).toString());
		assertEquals("/dump ,b [blob(3 bytes)]", OscMessage.of("/dump", new byte[3]).toString());
	}
}
