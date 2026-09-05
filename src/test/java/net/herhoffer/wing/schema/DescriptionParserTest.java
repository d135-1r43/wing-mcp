package net.herhoffer.wing.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import net.herhoffer.wing.transport.WingValue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Parsed against output copied from the console itself, not from an invented
 * shape.
 */
class DescriptionParserTest
{
	/**
	 * Exactly what /ch/1/dyn answers under a COMP model, trimmed to the
	 * interesting lines.
	 */
	private static final String DYNAMICS = """
		  on             int [0 .. 1]
		  mdl            list [GATE, DUCK, E88, COMP, LA, 76LA]
		  gain           lin [-6.0 .. 12.0 dB], 37 steps
		  thr            lin [-60.0 .. 0.0 dB], 121 steps
		  ratio          list [1.1, 1.2, 1.3, 1.5, 2.0, 100]
		  att            lin [0 .. 120 ms], 121 steps
		  rel            log [4 .. 4000 ms], 121 steps
		""";

	private static final String FILTERS = """
		  lc             int [0 .. 1]
		  lcf            log [20.0 .. 2k00 Hz], 641 steps
		  hcf            log [50.0 .. 20k00 Hz], 833 steps
		  tilt           lin [-6.00 .. +6.00 dB], 49 steps
		""";

	private static final String SOURCE = """
		  g              lin [-2.5 .. 45.0 dB], 20 steps
		  vph            int [0 .. 1]
		  name           string [16]
		  $ha            int [0 .. 6]
		""";

	@Test
	void readsEveryParameterOfANode()
	{
		Map<String, ParameterDescription> parameters = DescriptionParser.parse(DYNAMICS);

		assertEquals(List.of("on", "mdl", "gain", "thr", "ratio", "att", "rel"),
			List.copyOf(parameters.keySet()));
	}

	@Test
	@DisplayName("the kind decides the wire type, which is the whole point")
	void mapsKindsToWireTypes()
	{
		Map<String, ParameterDescription> dynamics = DescriptionParser.parse(DYNAMICS);

		assertEquals(WireType.INTEGER, dynamics.get("on").type());
		assertEquals(WireType.NUMBER, dynamics.get("thr").type(), "lin is a float");
		assertEquals(WireType.NUMBER, dynamics.get("rel").type(), "log is a float");
		assertEquals(WireType.ENUMERATION, dynamics.get("mdl").type());
		assertEquals(WireType.TEXT, DescriptionParser.parse(SOURCE).get("name").type());
	}

	@Test
	void readsRangesAndUnits()
	{
		ParameterDescription threshold = DescriptionParser.parse(DYNAMICS).get("thr");

		assertEquals(-60.0, threshold.lowest().getAsDouble());
		assertEquals(0.0, threshold.highest().getAsDouble());
		assertEquals("dB", threshold.unit());
	}

	@Test
	@DisplayName("the console writes frequencies as 2k00, meaning 2 kHz")
	void readsTheConsolesKiloNotation()
	{
		Map<String, ParameterDescription> filters = DescriptionParser.parse(FILTERS);

		assertEquals(2000.0, filters.get("lcf").highest().getAsDouble());
		assertEquals(20000.0, filters.get("hcf").highest().getAsDouble());
		assertEquals(20.0, filters.get("lcf").lowest().getAsDouble());
	}

	@ParameterizedTest
	@CsvSource({ "2k00,2000", "1k00,1000", "10k02,10020", "2k99,2990", "20k00,20000", "-oo,-144",
		"45.0,45", "-2.5,-2.5", "+6.00,6" })
	void readsEveryNumberTheConsoleWrites(String written, double expected)
	{
		assertEquals(expected, DescriptionParser.number(written).getAsDouble(), 0.001);
	}

	@Test
	void readsEnumeratedOptions()
	{
		ParameterDescription model = DescriptionParser.parse(DYNAMICS).get("mdl");

		assertEquals(List.of("GATE", "DUCK", "E88", "COMP", "LA", "76LA"), model.options());
		assertTrue(model.lowest().isEmpty());
	}

	@Test
	void readsTextLengths()
	{
		assertEquals(16, DescriptionParser.parse(SOURCE).get("name").maxLength().orElseThrow());
	}

	@Test
	@DisplayName("a $ name is the console's read-only mirror of something else")
	void marksMirrorsReadOnly()
	{
		assertTrue(DescriptionParser.parse(SOURCE).get("$ha").readOnly());
		assertFalse(DescriptionParser.parse(SOURCE).get("g").readOnly());
	}

	@Test
	@DisplayName("a line nobody can make sense of is skipped, not guessed at")
	void skipsWhatItCannotRead()
	{
		Map<String, ParameterDescription> parameters = DescriptionParser
			.parse("  weird          quantum [??]\n  on             int [0 .. 1]\n\n");

		assertEquals(List.of("on"), List.copyOf(parameters.keySet()));
	}

	@Test
	void survivesAnEmptyDescription()
	{
		assertEquals(Map.of(), DescriptionParser.parse(""));
	}

	@Test
	@DisplayName("this desk's preamp range is narrower than the manual's, and the desk wins")
	void refusesWhatTheConsoleWouldClamp()
	{
		ParameterDescription gain = DescriptionParser.parse(SOURCE).get("g");

		assertTrue(gain.reject(WingValue.of(45.5f)).orElseThrow().contains("would be silently clamped"));
		assertTrue(gain.reject(WingValue.of(-3.0f)).isPresent(), "the manual says -3, this desk says -2.5");
		assertTrue(gain.reject(WingValue.of(20.0f)).isEmpty());
	}

	@Test
	@DisplayName("a value of the wrong wire type is refused, since the console would ignore it silently")
	void refusesTheWrongWireType()
	{
		ParameterDescription attack = DescriptionParser.parse(DYNAMICS).get("att");

		String complaint = attack.reject(WingValue.of(15)).orElseThrow();

		assertTrue(complaint.contains("a decimal number"), complaint);
		assertTrue(attack.reject(WingValue.of(15.0f)).isEmpty());
	}

	@Test
	void refusesAValueThatIsNotOneOfTheOptions()
	{
		ParameterDescription model = DescriptionParser.parse(DYNAMICS).get("mdl");

		assertTrue(model.reject(WingValue.of("WOBBLE")).orElseThrow().contains("COMP"));
		assertTrue(model.reject(WingValue.of("comp")).isEmpty(), "case should not matter");
	}

	@Test
	void refusesWritesToAReadOnlyMirror()
	{
		assertTrue(DescriptionParser.parse(SOURCE).get("$ha").reject(WingValue.of(1)).orElseThrow()
			.contains("read-only"));
	}
}
