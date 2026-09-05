package net.herhoffer.wing.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WingReadingTest
{
	@Test
	void carriesTextValueAndRawPosition()
	{
		WingReading reading = new WingReading("/ch/1/fdr", "-10.5", WingValue.of(-10.5f), 0.5975f);

		assertEquals("/ch/1/fdr", reading.address());
		assertEquals("-10.5", reading.text());
		assertEquals(-10.5f, reading.asFloat());
		assertEquals(0.5975f, reading.normalised().orElseThrow());
	}

	@Test
	void stringsAndEnumsHaveNoRawPosition()
	{
		WingReading reading = new WingReading("/ch/1/name", "Kick", WingValue.of("Kick"), null);

		assertTrue(reading.normalised().isEmpty());
		assertEquals("Kick", reading.asText());
		assertThrows(WingException.class, reading::asFloat);
	}

	@Test
	void printsAddressAndDisplayText()
	{
		assertEquals("/ch/1/name = Kick", new WingReading("/ch/1/name", "Kick", WingValue.of("Kick"), null).toString());
		assertEquals("/ch/1/fdr = -oo (raw 0.0)",
			new WingReading("/ch/1/fdr", "-oo", WingValue.of(-144.0f), 0.0f).toString());
	}

	@Test
	void hasValueEquality()
	{
		WingReading one = new WingReading("/ch/1/name", "Kick", WingValue.of("Kick"), null);
		WingReading same = new WingReading("/ch/1/name", "Kick", WingValue.of("Kick"), null);

		assertEquals(one, same);
		assertEquals(one.hashCode(), same.hashCode());
	}
}
