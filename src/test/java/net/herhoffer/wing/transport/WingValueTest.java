package net.herhoffer.wing.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WingValueTest
{
	@Test
	void carriesTheValueItWasGiven()
	{
		assertEquals(3, WingValue.of(3).asInt());
		assertEquals(-6.5f, WingValue.of(-6.5f).asFloat());
		assertEquals("Kick", WingValue.of("Kick").asText());
	}

	@Test
	void accessorsRejectTheWrongType()
	{
		WingException thrown = assertThrows(WingException.class, () -> WingValue.of("Kick").asInt());

		assertTrue(thrown.getMessage().contains("Expected an int"), thrown.getMessage());
		assertThrows(WingException.class, () -> WingValue.of(1).asText());
		assertThrows(WingException.class, () -> WingValue.of(1).asFloat());
		assertThrows(WingException.class, () -> WingValue.of(1.0f).asInt());
	}

	@Test
	void hasValueEquality()
	{
		assertEquals(WingValue.of(3), WingValue.of(3));
		assertEquals(WingValue.of("a"), WingValue.of("a"));
		assertEquals(WingValue.of(3).hashCode(), WingValue.of(3).hashCode());
	}

	@Test
	void printsTheBareValue()
	{
		assertEquals("3", WingValue.of(3).toString());
		assertEquals("Kick", WingValue.of("Kick").toString());
		assertEquals("-6.5", WingValue.of(-6.5f).toString());
	}

	@Test
	void rejectsNullText()
	{
		assertThrows(IllegalArgumentException.class, () -> WingValue.of((String)null));
	}
}
