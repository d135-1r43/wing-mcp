package net.herhoffer.wing.mcp.console;

import net.herhoffer.wing.transport.WingClient;

/**
 * The input a channel is patched to, e.g. local socket 1 or AES50-A socket 12.
 * <p>
 * Labelling a channel means labelling this, not the channel: while
 * {@code /ch/N/clink} is 1 — the default and the usual workflow — the surface
 * strip renders the linked source's name, colour and icon, and anything written
 * to {@code /ch/N/name} stays invisible (spec C12/C13).
 *
 * @param group
 *            connection group: {@code LCL}, {@code AUX}, {@code A}, {@code B},
 *            {@code C}, {@code SC}, {@code USB}, {@code CRD}, or {@code OFF}
 *            when nothing is patched
 * @param number
 *            socket number within that group
 */
public record InputSource(String group, int number)
{
	/** The group the console reports when a channel has no input patched. */
	public static final String UNPATCHED = "OFF";

	/** Reads which input a channel is currently fed from. */
	public static InputSource of(WingClient wing, int channel)
	{
		String group = wing.get("/ch/" + channel + "/in/conn/grp").asText();
		if (UNPATCHED.equalsIgnoreCase(group))
		{
			return new InputSource(UNPATCHED, 0);
		}
		return new InputSource(group, wing.get("/ch/" + channel + "/in/conn/in").asInt());
	}

	public boolean isPatched()
	{
		return !UNPATCHED.equalsIgnoreCase(group);
	}

	/**
	 * Address of one of this source's parameters, e.g.
	 * {@code /io/in/LCL/1/name}.
	 */
	public String address(String parameter)
	{
		if (!isPatched())
		{
			throw new IllegalStateException("no input is patched; there is no source to address");
		}
		return "/io/in/" + group + "/" + number + "/" + parameter;
	}

	@Override
	public String toString()
	{
		return isPatched() ? group + " " + number : "unpatched";
	}
}
