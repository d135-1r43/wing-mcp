package net.herhoffer.wing.mcp.channel;

import net.herhoffer.wing.mcp.console.InputSource;

/**
 * What one channel looks like right now, as the surface shows it.
 *
 * @param channel
 *            channel number, 1-40
 * @param source
 *            the input it is patched to
 * @param name
 *            the name on the strip — the linked source's, not any per-channel
 *            override
 * @param colour
 *            WING colour index 1-18, as displayed
 * @param icon
 *            WING icon index, as displayed
 * @param fader
 *            the console's own rendering of the fader, e.g. {@code -10.5} or
 *            {@code -oo}
 * @param muted
 *            whether the channel is muted
 */
public record ChannelState(int channel, InputSource source, String name, int colour, int icon, String fader,
	boolean muted, Double gain, Boolean phantom)
{
	public boolean isNamed()
	{
		return !name.isBlank();
	}
}
