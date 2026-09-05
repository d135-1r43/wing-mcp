package net.herhoffer.wing.mcp.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WingColourTest
{
	@ParameterizedTest
	@CsvSource({ "blue,1", "azure,2", "purple,3", "cyan,4", "green,5", "lime,6", "yellow,7", "orange,8",
		"red,9", "salmon,10", "pink,11", "magenta,12", "gold,13", "sky,14", "tangerine,15", "mint,16",
		"rose,17", "white,18" })
	void resolvesEveryColourByName(String name, int index)
	{
		assertEquals(index, WingColour.index(name));
		assertEquals(name, WingColour.nameOf(index));
	}

	@ParameterizedTest
	@CsvSource({ "violet,3", "lavender,3", "turquoise,4", "yellow-green,6", "coral,10", "light blue,14",
		"light green,16", "pale pink,17", "dark orange,15", "bright blue,2", "dark yellow,13" })
	void acceptsTheSynonymsPeopleActuallySay(String alias, int index)
	{
		assertEquals(index, WingColour.index(alias));
	}

	@Test
	void acceptsTheIndexItself()
	{
		assertEquals(9, WingColour.index("9"));
		assertEquals(1, WingColour.index("1"));
		assertEquals(18, WingColour.index("18"));
	}

	@Test
	@DisplayName("case and stray whitespace do not matter")
	void isForgivingAboutFormatting()
	{
		assertEquals(9, WingColour.index("  RED "));
		assertEquals(14, WingColour.index("Light Blue"));
	}

	@Test
	void refusesWhatIsNotAColour()
	{
		assertNull(WingColour.index("puce"));
		assertNull(WingColour.index("0"));
		assertNull(WingColour.index("19"));
		assertNull(WingColour.index(""));
	}

	@Test
	void namesAnIndexTheConsoleReportedBack()
	{
		assertEquals("red", WingColour.nameOf(9));
		assertEquals("colour 99", WingColour.nameOf(99));
	}
}
