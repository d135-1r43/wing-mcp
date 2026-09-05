package net.herhoffer.wing.mcp.console;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The WING's 18 strip colours, by name.
 * <p>
 * The console describes {@code col} only as {@code int [1..18]} and the manual
 * prints the palette as a picture, so these names come from photographing a
 * console with colours 1-18 painted across its strips. They exist so a channel
 * list can be described the way an engineer would say it — "drums in red" —
 * instead of in indices nobody remembers.
 */
public enum WingColour
{
	BLUE(1, "blue"), AZURE(2, "azure", "bright blue"), PURPLE(3, "purple", "violet", "lavender"), CYAN(4, "cyan", "turquoise"), GREEN(5, "green"), LIME(6, "lime", "yellow-green"), YELLOW(7, "yellow"), ORANGE(8, "orange"), RED(9, "red"), SALMON(10, "salmon", "coral"), PINK(11, "pink"), MAGENTA(12, "magenta"), GOLD(13, "gold", "dark yellow"), SKY(14, "sky", "light blue"), TANGERINE(15, "tangerine", "dark orange"), MINT(16, "mint", "light green"), ROSE(17, "rose", "pale pink"), WHITE(18, "white");

	private final int index;

	private final List<String> names;

	WingColour(int index, String... names)
	{
		this.index = index;
		this.names = List.of(names);
	}

	/** The value the console wants, 1-18. */
	public int index()
	{
		return index;
	}

	public String colourName()
	{
		return names.get(0);
	}

	/**
	 * Resolves a colour written either as a name ({@code red},
	 * {@code light blue}) or as the index itself ({@code 9}).
	 *
	 * @return the console's index, or {@code null} if the text names no colour
	 */
	public static Integer index(String text)
	{
		String wanted = text.trim().toLowerCase(Locale.ROOT);
		try
		{
			int number = Integer.parseInt(wanted);
			return number >= BLUE.index && number <= WHITE.index ? number : null;
		}
		catch (NumberFormatException notANumber)
		{
			return Arrays.stream(values()).filter(colour -> colour.names.contains(wanted))
				.map(WingColour::index).findFirst().orElse(null);
		}
	}

	/**
	 * The name for an index the console reported back, for a report a human can
	 * read.
	 */
	public static String nameOf(int index)
	{
		return Arrays.stream(values()).filter(colour -> colour.index == index).map(WingColour::colourName)
			.findFirst().orElse("colour " + index);
	}

	/**
	 * Every name that can be used, for error messages and the tool description.
	 */
	public static String allNames()
	{
		return Arrays.stream(values()).map(colour -> colour.index + " " + colour.colourName())
			.collect(Collectors.joining(", "));
	}
}
