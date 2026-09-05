package net.herhoffer.wing.osc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OscTypeTest
{
	@ParameterizedTest
	@CsvSource({ "i,INT32", "f,FLOAT32", "s,STRING", "b,BLOB" })
	void mapsSupportedTags(char tag, OscType expected)
	{
		assertEquals(expected, OscType.ofTag(tag));
		assertEquals(tag, expected.tag());
	}

	@ParameterizedTest
	@CsvSource({ "T", "F", "N", "I", "d", "h", "t", "x" })
	void rejectsTagsThisCodecDoesNotImplement(char tag)
	{
		assertThrows(OscException.class, () -> OscType.ofTag(tag));
	}

	@Test
	void mapsJavaValuesToTheirOscType()
	{
		assertEquals(OscType.INT32, OscType.ofValue(1));
		assertEquals(OscType.FLOAT32, OscType.ofValue(1f));
		assertEquals(OscType.STRING, OscType.ofValue("x"));
		assertEquals(OscType.BLOB, OscType.ofValue(new byte[0]));
	}

	@Test
	void rejectsUnsupportedJavaTypes()
	{
		assertThrows(OscException.class, () -> OscType.ofValue(1L));
		assertThrows(OscException.class, () -> OscType.ofValue(1.0d));
		assertThrows(OscException.class, () -> OscType.ofValue(true));
		assertThrows(OscException.class, () -> OscType.ofValue(null));
	}
}
