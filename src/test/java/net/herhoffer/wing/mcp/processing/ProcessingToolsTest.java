package net.herhoffer.wing.mcp.processing;

import net.herhoffer.wing.mcp.console.Desk;
import net.herhoffer.wing.schema.SchemaCache;
import net.herhoffer.wing.mcp.console.ScriptedWingClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

class ProcessingToolsTest
{
	private ScriptedWingClient console;

	private ProcessingTools tools;

	@BeforeEach
	void setUp()
	{
		console = new ScriptedWingClient();
		tools = new ProcessingTools(new Desk(console, new SchemaCache(console)));
	}

	private void filters(int channel)
	{
		console.putInt("/ch/" + channel + "/flt/lc", 0);
		console.putFloat("/ch/" + channel + "/flt/lcf", 100.0f);
		console.putInt("/ch/" + channel + "/flt/hc", 0);
		console.putFloat("/ch/" + channel + "/flt/hcf", 10000.0f);
		console.describes("/ch/" + channel + "/flt", "  lc             int [0 .. 1]",
			"  lcf            log [20.0 .. 2k00 Hz], 641 steps", "  hc             int [0 .. 1]",
			"  hcf            log [50.0 .. 20k00 Hz], 833 steps");
	}

	private void eq(int channel)
	{
		console.putInt("/ch/" + channel + "/eq/on", 0);
		for (String band : List.of("l", "1", "2", "3", "4", "h"))
		{
			console.putFloat("/ch/" + channel + "/eq/" + band + "g", 0.0f);
			console.putFloat("/ch/" + channel + "/eq/" + band + "f", 1000.0f);
			console.putFloat("/ch/" + channel + "/eq/" + band + "q", 1.0f);
			console.state.put("/ch/" + channel + "/eq/" + band + "eq",
				ScriptedWingClient.reading("/ch/" + channel + "/eq/" + band + "eq", "PEQ"));
		}
		// Only the low and high bands have a shelf parameter; the middle ones
		// simply do not exist.
		List<String> described = new java.util.ArrayList<>(List.of("  on             int [0 .. 1]",
			"  leq            list [PEQ, SHV]", "  heq            list [PEQ, SHV]"));
		for (String band : List.of("l", "1", "2", "3", "4", "h"))
		{
			described.add("  " + band + "g             lin [-15.0 .. +15.0 dB], 301 steps");
			described.add("  " + band + "f             log [20.0 .. 20k00 Hz], 961 steps");
			described.add("  " + band + "q             log [0.44 .. 10.00], 181 steps");
		}
		console.describes("/ch/" + channel + "/eq", described.toArray(String[]::new));
	}

	private void compressor(int channel)
	{
		console.putInt("/ch/" + channel + "/dyn/on", 0);
		console.state.put("/ch/" + channel + "/dyn/mdl",
			ScriptedWingClient.reading("/ch/" + channel + "/dyn/mdl", "COMP"));
		console.putFloat("/ch/" + channel + "/dyn/thr", -20.0f);
		console.state.put("/ch/" + channel + "/dyn/ratio",
			ScriptedWingClient.reading("/ch/" + channel + "/dyn/ratio", "2.0"));
		console.putFloat("/ch/" + channel + "/dyn/att", 10.0f);
		console.putFloat("/ch/" + channel + "/dyn/rel", 100.0f);
		console.putFloat("/ch/" + channel + "/dyn/gain", 0.0f);
		console.describes("/ch/" + channel + "/dyn", "  on             int [0 .. 1]",
			"  mdl            list [GATE, DUCK, COMP, LA, 76LA]",
			"  gain           lin [-6.0 .. 12.0 dB], 37 steps",
			"  thr            lin [-60.0 .. 0.0 dB], 121 steps",
			"  ratio          list [1.1, 1.2, 1.3, 1.5, 1.7, 2.0, 2.5, 3.0, 3.5, 4.0, 5.0, 6.0, 8.0, 10, 20, 50, 100]",
			"  att            lin [0 .. 120 ms], 121 steps", "  rel            log [4 .. 4000 ms], 121 steps");
	}

	@Test
	@DisplayName("a high-pass is the starting point for most sources")
	void setsLowCutAcrossSeveralChannels()
	{
		filters(9);
		filters(12);

		String report = tools.setFilters(List.of(new FilterSetting(9, true, 80.0, null, null),
			new FilterSetting(12, true, 100.0, null, null)), false);

		assertEquals(List.of("/ch/9/flt/lc=1", "/ch/9/flt/lcf=80.0", "/ch/12/flt/lc=1",
			"/ch/12/flt/lcf=100.0"), console.writes);
		assertTrue(report.contains("low cut 1"), report);
		assertTrue(report.contains("80.0 Hz"), report);
	}

	@Test
	void setsHighCutToo()
	{
		filters(1);

		tools.setFilters(List.of(new FilterSetting(1, null, null, true, 12000.0)), false);

		assertEquals(List.of("/ch/1/flt/hc=1", "/ch/1/flt/hcf=12000.0"), console.writes);
	}

	@Test
	@DisplayName("what is left out is left alone")
	void writesOnlyWhatWasAskedFor()
	{
		filters(1);

		tools.setFilters(List.of(new FilterSetting(1, true, null, null, null)), false);

		assertEquals(List.of("/ch/1/flt/lc=1"), console.writes);
	}

	@Test
	void setsAnEqBand()
	{
		eq(12);

		String report = tools.setEq(
			List.of(new EqSetting(12, true, List.of(new EqBand("1", -3.0, 400.0, 2.0, null)))), false);

		assertEquals(List.of("/ch/12/eq/on=1", "/ch/12/eq/1g=-3.0", "/ch/12/eq/1f=400.0",
			"/ch/12/eq/1q=2.0"), console.writes);
		assertTrue(report.contains("1 gain -3.0 dB"), report);
	}

	@Test
	@DisplayName("the low and high bands can be shelves")
	void setsAShelf()
	{
		eq(12);

		tools.setEq(List.of(new EqSetting(12, null, List.of(new EqBand("high", 2.0, 8000.0, null, "shv")))),
			false);

		assertTrue(console.writes.contains("/ch/12/eq/heq=SHV"), console.writes.toString());
	}

	@Test
	void refusesAShelfOnAMiddleBand()
	{
		eq(12);

		ToolCallException thrown = assertThrows(ToolCallException.class, () -> tools.setEq(
			List.of(new EqSetting(12, null, List.of(new EqBand("2", null, null, null, "SHV")))), false));

		assertTrue(thrown.getMessage().contains("does not exist"), thrown.getMessage());
	}

	@Test
	void refusesABandThatDoesNotExist()
	{
		assertThrows(ToolCallException.class, () -> tools.setEq(
			List.of(new EqSetting(12, null, List.of(new EqBand("7", 1.0, null, null, null)))), false));
	}

	@Test
	void setsACompressor()
	{
		compressor(12);

		String report = tools.setCompressor(
			List.of(new CompressorSetting(12, true, -18.0, 3.0, 20.0, 150.0, 2.0, "LA")), false);

		// The model goes first: it decides which of the other parameters exist
		// at all.
		assertEquals(List.of("/ch/12/dyn/mdl=LA", "/ch/12/dyn/on=1", "/ch/12/dyn/thr=-18.0",
			"/ch/12/dyn/ratio=3.0", "/ch/12/dyn/att=20.0", "/ch/12/dyn/rel=150.0", "/ch/12/dyn/gain=2.0"),
			console.writes);
		assertTrue(report.contains("threshold -18.0 dB"), report);
	}

	@Test
	@DisplayName("a model without threshold and ratio is reported, not written into a timeout")
	void skipsParametersTheLoadedModelDoesNotHave()
	{
		compressor(12);
		// An optical compressor has no threshold, ratio, attack or release; the
		// console stops
		// answering for them entirely once that model is loaded.
		console.describes("/ch/12/dyn", "on", "mdl", "mix", "gain");

		String report = tools.setCompressor(
			List.of(new CompressorSetting(12, true, -18.0, 3.0, 15.0, 150.0, 2.0, "LA")), false);

		assertTrue(console.writes.contains("/ch/12/dyn/mdl=LA"), console.writes.toString());
		assertTrue(console.writes.stream().noneMatch(write -> write.contains("/thr")),
			console.writes.toString());
		assertTrue(report.contains("this model has no threshold, ratio, attack, release"), report);
		assertTrue(report.contains("makeup"), report);
	}

	@Test
	@DisplayName("the console publishes its fixed ratios, and a value between them becomes the nearest")
	void snapsRatioToWhatTheConsoleOffers()
	{
		compressor(12);

		assertEquals(4.0, tools.nearestRatio("/ch/12/dyn/ratio", 4.2));
		assertEquals(3.5, tools.nearestRatio("/ch/12/dyn/ratio", 3.4));
		assertEquals(100.0, tools.nearestRatio("/ch/12/dyn/ratio", 90.0));
		assertEquals(1.1, tools.nearestRatio("/ch/12/dyn/ratio", 1.0));
	}

	@Test
	@DisplayName("a console that will not describe its ratios gets the value as asked")
	void leavesTheRatioAloneWhenTheConsoleWillNotSay()
	{
		assertEquals(4.2, tools.nearestRatio("/ch/12/dyn/ratio", 4.2));
	}

	@Test
	void reportsWhatTheConsoleSettledOnRatherThanWhatWasAsked()
	{
		filters(1);
		console.snapFloatsTo(10.0f);

		String report = tools.setFilters(List.of(new FilterSetting(1, null, 85.0, null, null)), false);

		assertTrue(report.contains("(asked 85.0)"), report);
		assertTrue(report.contains("80.0"), report);
	}

	@Test
	void retriesALostWrite()
	{
		filters(1);
		console.dropWrites = 1;

		String report = tools.setFilters(List.of(new FilterSetting(1, true, null, null, null)), false);

		assertTrue(report.contains("a datagram was lost and resent"), report);
		assertTrue(report.contains("low cut 1"), report);
	}

	@Test
	void dryRunTouchesNothing()
	{
		filters(1);

		String report = tools.setFilters(List.of(new FilterSetting(1, true, 80.0, null, null)), true);

		assertEquals(List.of(), console.writes);
		assertTrue(report.contains("would set low cut 1, low cut at 80.0 Hz"), report);
	}

	@Test
	@DisplayName("out-of-range values are refused, because the console clamps them silently")
	void refusesValuesTheConsoleWouldClamp()
	{
		filters(1);
		eq(1);
		compressor(1);
		assertThrows(ToolCallException.class,
			() -> tools.setFilters(List.of(new FilterSetting(1, true, 5000.0, null, null)), false),
			"the low cut stops at 2 kHz on this console");
		assertThrows(ToolCallException.class, () -> tools.setEq(
			List.of(new EqSetting(1, null, List.of(new EqBand("1", 30.0, null, null, null)))), false));
		assertThrows(ToolCallException.class, () -> tools.setEq(
			List.of(new EqSetting(1, null, List.of(new EqBand("1", null, null, 20.0, null)))), false));
		assertThrows(ToolCallException.class, () -> tools.setCompressor(
			List.of(new CompressorSetting(1, null, -80.0, null, null, null, null, null)), false));
		assertThrows(ToolCallException.class, () -> tools.setCompressor(
			List.of(new CompressorSetting(1, null, null, null, 500.0, null, null, null)), false));
		assertEquals(List.of(), console.writes);
	}

	@Test
	void refusesRequestsWithNothingInThem()
	{
		assertThrows(ToolCallException.class, () -> tools.setFilters(List.of(), false));
		assertThrows(ToolCallException.class, () -> tools.setEq(null, false));
		assertThrows(ToolCallException.class, () -> tools.setCompressor(
			List.of(new CompressorSetting(1, null, null, null, null, null, null, null)), false));
		assertThrows(ToolCallException.class,
			() -> tools.setFilters(List.of(new FilterSetting(41, true, null, null, null)), false));
	}

	@Test
	@DisplayName("the whole list is checked before anything is written")
	void validatesEverythingFirst()
	{
		filters(1);

		filters(2);
		assertThrows(ToolCallException.class, () -> tools.setFilters(List.of(
			new FilterSetting(1, true, 80.0, null, null), new FilterSetting(2, true, 9000.0, null, null)),
			false));

		assertEquals(List.of(), console.writes, "a bad line must not leave half the desk changed");
	}
}
